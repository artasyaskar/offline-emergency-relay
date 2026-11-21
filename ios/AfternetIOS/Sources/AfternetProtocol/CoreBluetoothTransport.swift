import Foundation

#if canImport(CoreBluetooth)
import CoreBluetooth
import Security

/// Runtime BLE readiness summary reported honestly from `CBManager.state` and `CBManager.authorization`.
public struct IosBleAvailability: Equatable, Sendable {
    public let isAvailable: Bool
    public let reason: String?
    public let canScan: Bool
    public let canAdvertise: Bool
}

/// Snapshot of one CoreBluetooth peer link, matching Android `PeerLink`.
public struct IosPeerLink: Equatable, Sendable {
    public let linkId: String
    public let peerIdentifier: String
    public let outgoing: Bool
    public let state: String
    public let remoteDeviceId: String?
    public let protocolVersion: Int?
    public let sessionId: String?
    public let rssi: Int?
}

/// Persistent non-identifying UUID v4 Keychain identity helper (`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`).
public enum AfternetKeychainIdentity {
    private static let service = "com.afternet.ios.identity"
    private static let account = "localDeviceId"

    public static func loadOrCreateDeviceId() -> String {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var result: AnyObject?
        if SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
           let data = result as? Data,
           let existing = String(data: data, encoding: .utf8),
           MessagePolicy.isValidUuid(existing) {
            return existing
        }
        let fresh = UUID().uuidString.lowercased()
        let attrs: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecValueData as String: Data(fresh.utf8),
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        SecItemAdd(attrs as CFDictionary, nil)
        return fresh
    }
}

/// Native iOS CoreBluetooth central + peripheral transport speaking AFTERNET Wire Protocol v1.
/// Requires macOS + Xcode to compile and physical iPhone + Android hardware for physical validation.
public final class CoreBluetoothTransport: NSObject {
    public static let centralRestoreId = "afternet.central"
    public static let peripheralRestoreId = "afternet.peripheral"

    private let serviceUUID = CBUUID(string: AfternetConstants.serviceUUID)
    private let deviceInfoUUID = CBUUID(string: AfternetConstants.characteristicDeviceInfoUUID)
    private let messageRxUUID = CBUUID(string: AfternetConstants.characteristicMessageRxUUID)
    private let messageTxUUID = CBUUID(string: AfternetConstants.characteristicMessageTxUUID)
    private let controlUUID = CBUUID(string: AfternetConstants.characteristicControlUUID)

    private let localDeviceId: String
    private let queue = DispatchQueue(label: "com.afternet.ios.ble")
    private var centralManager: CBCentralManager?
    private var peripheralManager: CBPeripheralManager?

    private var txCharacteristic: CBMutableCharacteristic?
    private var controlCharacteristic: CBMutableCharacteristic?
    private var pendingNotifications: [(CBMutableCharacteristic, [CBCentral], Data)] = []

    private final class LinkContext {
        let linkId: String
        let peerUuid: String
        let outgoing: Bool
        var peripheral: CBPeripheral?
        var central: CBCentral?
        var rxChar: CBCharacteristic?
        var txChar: CBCharacteristic?
        var controlChar: CBCharacteristic?
        var attMtu: Int = AfternetConstants.attMinMtu
        var state: String = "CONNECTING"
        var remoteDeviceId: String?
        var remoteVersion: Int?
        var localNonce: String = UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()
        var remoteNonce: String?
        var sessionId: String?
        var rssi: Int?
        var helloSent = false
        var transferCounter: UInt8 = 0
        let reassembler = Reassembler()

        init(linkId: String, peerUuid: String, outgoing: Bool) {
            self.linkId = linkId
            self.peerUuid = peerUuid
            self.outgoing = outgoing
        }

        func nextTransferId() -> UInt8 {
            let current = transferCounter
            transferCounter &+= 1
            return current
        }
    }

    private var linksById: [String: LinkContext] = [:]
    private var outgoingPolicy = OutgoingConnectionPolicy()
    private var wantedRunning = false

    public var onInboundBody: ((_ peerDeviceId: String, _ kind: FrameKind, _ body: Data) -> Void)?
    public var onLinksChanged: (([IosPeerLink]) -> Void)?
    public var onAvailabilityChanged: ((IosBleAvailability) -> Void)?

    public init(localDeviceId: String = AfternetKeychainIdentity.loadOrCreateDeviceId()) {
        self.localDeviceId = localDeviceId
        super.init()
    }

    public func start() {
        queue.async { [weak self] in
            guard let self else { return }
            self.wantedRunning = true
            if self.centralManager == nil {
                self.centralManager = CBCentralManager(
                    delegate: self,
                    queue: self.queue,
                    options: [
                        CBCentralManagerOptionRestoreIdentifierKey: Self.centralRestoreId,
                        CBCentralManagerOptionShowPowerAlertKey: true,
                    ]
                )
            }
            if self.peripheralManager == nil {
                self.peripheralManager = CBPeripheralManager(
                    delegate: self,
                    queue: self.queue,
                    options: [
                        CBPeripheralManagerOptionRestoreIdentifierKey: Self.peripheralRestoreId,
                        CBPeripheralManagerOptionShowPowerAlertKey: true,
                    ]
                )
            }
            self.refreshServicesAndRadio()
        }
    }

    public func stop() {
        queue.async { [weak self] in
            guard let self else { return }
            self.wantedRunning = false
            self.centralManager?.stopScan()
            self.peripheralManager?.stopAdvertising()
            self.pendingNotifications.removeAll()
            for ctx in self.linksById.values {
                if let p = ctx.peripheral {
                    self.centralManager?.cancelPeripheralConnection(p)
                }
            }
            self.linksById.removeAll()
            self.publishLinks()
            self.publishAvailability()
        }
    }

    public func send(peerDeviceId: String, kind: FrameKind, body: Data) -> Bool {
        var result = false
        queue.sync {
            guard let ctx = linksById.values.first(where: { $0.remoteDeviceId == peerDeviceId && $0.state == "ESTABLISHED" }),
                  let envelope = try? Envelope.seal(body) else {
                result = false
                return
            }
            let effectiveMtu = max(AfternetConstants.attMinMtu, min(ctx.attMtu, AfternetConstants.maxWriteAttMtu))
            guard let frames = try? Fragmenter.split(
                kind: kind,
                transferId: ctx.nextTransferId(),
                envelope: envelope,
                attMtu: effectiveMtu
            ) else {
                result = false
                return
            }
            for frame in frames {
                writeFrame(frame, on: ctx)
            }
            result = true
        }
        return result
    }

    private func refreshServicesAndRadio() {
        guard wantedRunning else { return }
        if let central = centralManager, central.state == .poweredOn {
            // CoreBluetooth background scanning requires explicit service UUID filtering.
            central.scanForPeripherals(
                withServices: [serviceUUID],
                options: [CBCentralManagerScanOptionAllowDuplicatesKey: false]
            )
        }
        if let peripheral = peripheralManager, peripheral.state == .poweredOn {
            if txCharacteristic == nil || controlCharacteristic == nil {
                registerGattService(on: peripheral)
            }
            if !peripheral.isAdvertising {
                peripheral.startAdvertising([
                    CBAdvertisementDataServiceUUIDsKey: [serviceUUID],
                ])
            }
        }
        publishAvailability()
    }

    private func registerGattService(on manager: CBPeripheralManager) {
        let infoChar = CBMutableCharacteristic(
            type: deviceInfoUUID,
            properties: [.read],
            value: nil,
            permissions: [.readable]
        )
        let rxChar = CBMutableCharacteristic(
            type: messageRxUUID,
            properties: [.write, .writeWithoutResponse],
            value: nil,
            permissions: [.writeable]
        )
        let txChar = CBMutableCharacteristic(
            type: messageTxUUID,
            properties: [.notify],
            value: nil,
            permissions: [.readable]
        )
        let ctrlChar = CBMutableCharacteristic(
            type: controlUUID,
            properties: [.write, .notify],
            value: nil,
            permissions: [.writeable, .readable]
        )
        let service = CBMutableService(type: serviceUUID, primary: true)
        service.characteristics = [infoChar, rxChar, txChar, ctrlChar]
        txCharacteristic = txChar
        controlCharacteristic = ctrlChar
        manager.removeAllServices()
        manager.add(service)
    }

    private func writeFrame(_ frame: Frame, on ctx: LinkContext) {
        let data = frame.encode()
        if ctx.outgoing {
            guard let p = ctx.peripheral else { return }
            let char = (frame.kind == .message) ? ctx.rxChar : ctx.controlChar
            guard let target = char else { return }
            p.writeValue(data, for: target, type: .withResponse)
        } else {
            guard let central = ctx.central,
                  let target = (frame.kind == .message) ? txCharacteristic : controlCharacteristic else {
                return
            }
            pendingNotifications.append((target, [central], data))
            flushPendingNotifications()
        }
    }

    private func flushPendingNotifications() {
        guard let pm = peripheralManager else { return }
        while !pendingNotifications.isEmpty {
            let (char, centrals, payload) = pendingNotifications[0]
            if pm.updateValue(payload, for: char, onSubscribedCentrals: centrals) {
                pendingNotifications.removeFirst()
            } else {
                // CoreBluetooth buffer full: wait for peripheralManagerIsReady(toUpdateSubscribers:).
                break
            }
        }
    }

    private func sendHello(on ctx: LinkContext) {
        guard !ctx.helloSent else { return }
        ctx.helloSent = true
        let hello = HelloBody(
            protocolVersions: AfternetConstants.supportedVersions,
            deviceId: localDeviceId,
            roles: Roles(scan: true, advertise: true, gattClient: true, gattServer: true),
            backgroundRelay: "LIMITED",
            gateway: false,
            maxBodyBytes: AfternetConstants.maxBodyBytes,
            linkNonce: ctx.localNonce,
            heartbeat: true
        )
        guard let body = try? WireCodec.encode(hello),
              let env = try? Envelope.seal(body),
              let frames = try? Fragmenter.split(
                  kind: .hello,
                  transferId: ctx.nextTransferId(),
                  envelope: env,
                  attMtu: AfternetConstants.attMinMtu
              ) else {
            return
        }
        frames.forEach { writeFrame($0, on: ctx) }
    }

    private func handleInbound(_ data: Data, on ctx: LinkContext) {
        guard let frame = try? Frame.decode(data),
              let envelope = ctx.reassembler.accept(frame),
              let body = try? Envelope.open(envelope) else {
            return
        }
        if frame.kind == .hello {
            guard ctx.state != "ESTABLISHED",
                  let hello = try? WireCodec.decode(HelloBody.self, from: body),
                  MessagePolicy.isValidUuid(hello.deviceId),
                  hello.deviceId != localDeviceId,
                  hello.protocolVersions.contains(AfternetConstants.protocolVersion) else {
                return
            }
            ctx.remoteDeviceId = hello.deviceId
            ctx.remoteVersion = AfternetConstants.protocolVersion
            ctx.remoteNonce = hello.linkNonce
            if let rn = hello.linkNonce {
                let sorted = [ctx.localNonce, rn].sorted().joined(separator: "|")
                ctx.sessionId = Envelope.digest(Data(sorted.utf8)).prefix(6).map { String(format: "%02x", $0) }.joined()
            }
            ctx.state = "ESTABLISHED"
            outgoingPolicy.onEstablished()
            publishLinks()
            return
        }
        if frame.kind == .ping {
            if let ping = try? WireCodec.decode(LivenessBody.self, from: body),
               let pongBody = try? WireCodec.encode(LivenessBody(type: "PONG", nonce: ping.nonce)),
               let env = try? Envelope.seal(pongBody),
               let frames = try? Fragmenter.split(
                   kind: .pong,
                   transferId: ctx.nextTransferId(),
                   envelope: env,
                   attMtu: AfternetConstants.attMinMtu
               ) {
                frames.forEach { writeFrame($0, on: ctx) }
            }
            return
        }
        guard ctx.state == "ESTABLISHED", let remoteId = ctx.remoteDeviceId else { return }
        onInboundBody?(remoteId, frame.kind, body)
    }

    private func publishLinks() {
        let snapshots = linksById.values.map {
            IosPeerLink(
                linkId: $0.linkId,
                peerIdentifier: $0.peerUuid,
                outgoing: $0.outgoing,
                state: $0.state,
                remoteDeviceId: $0.remoteDeviceId,
                protocolVersion: $0.remoteVersion,
                sessionId: $0.sessionId,
                rssi: $0.rssi
            )
        }
        onLinksChanged?(snapshots)
    }

    private func publishAvailability() {
        let auth = CBManager.authorization
        let state = centralManager?.state ?? .unknown
        let reason: String?
        let available: Bool
        if auth == .denied || auth == .restricted {
            available = false
            reason = "Bluetooth permission is denied or restricted"
        } else {
            switch state {
            case .poweredOn:
                available = true
                reason = nil
            case .poweredOff:
                available = false
                reason = "Bluetooth is turned off"
            case .unsupported:
                available = false
                reason = "Bluetooth Low Energy is unsupported on this device"
            case .unauthorized:
                available = false
                reason = "Bluetooth authorization is missing"
            default:
                available = false
                reason = "Waiting for Bluetooth radio readiness"
            }
        }
        let canAdvertise = (peripheralManager?.state == .poweredOn)
        onAvailabilityChanged?(
            IosBleAvailability(
                isAvailable: available,
                reason: reason,
                canScan: available,
                canAdvertise: available && canAdvertise
            )
        )
    }
}

extension CoreBluetoothTransport: CBCentralManagerDelegate, CBPeripheralDelegate, CBPeripheralManagerDelegate {
    public func centralManagerDidUpdateState(_ central: CBCentralManager) {
        if central.state == .poweredOn {
            refreshServicesAndRadio()
        } else {
            publishAvailability()
        }
    }

    public func centralManager(_ central: CBCentralManager, willRestoreState dict: [String: Any]) {
        // Re-handshake happens naturally when restored peripherals are re-verified after relaunch.
    }

    public func centralManager(
        _ central: CBCentralManager,
        didDiscover peripheral: CBPeripheral,
        advertisementData: [String: Any],
        rssi RSSI: NSNumber
    ) {
        let key = "out:\(peripheral.identifier.uuidString)"
        if let existing = linksById[key] {
            existing.rssi = RSSI.intValue
            publishLinks()
            return
        }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000.0)
        guard outgoingPolicy.allowAttempt(address: peripheral.identifier.uuidString, nowMs: nowMs) else {
            return
        }
        outgoingPolicy.recordAttempt(address: peripheral.identifier.uuidString, nowMs: nowMs)
        let ctx = LinkContext(linkId: key, peerUuid: peripheral.identifier.uuidString, outgoing: true)
        ctx.peripheral = peripheral
        ctx.rssi = RSSI.intValue
        linksById[key] = ctx
        peripheral.delegate = self
        central.connect(peripheral, options: nil)
        publishLinks()
    }

    public func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        let key = "out:\(peripheral.identifier.uuidString)"
        guard let ctx = linksById[key] else { return }
        ctx.state = "CONNECTED"
        let maxWrite = peripheral.maximumWriteValueLength(for: .withResponse)
        ctx.attMtu = max(AfternetConstants.attMinMtu, min(maxWrite + AfternetConstants.attOverhead, AfternetConstants.maxWriteAttMtu))
        peripheral.discoverServices([serviceUUID])
        publishLinks()
    }

    public func centralManager(_ central: CBCentralManager, didDisconnectPeripheral peripheral: CBPeripheral, error: Error?) {
        let key = "out:\(peripheral.identifier.uuidString)"
        if let ctx = linksById.removeValue(forKey: key), ctx.state != "ESTABLISHED" {
            outgoingPolicy.onFailure(nowMs: Int64(Date().timeIntervalSince1970 * 1000.0))
        }
        publishLinks()
    }

    public func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: Error?) {
        guard error == nil,
              let service = peripheral.services?.first(where: { $0.uuid == serviceUUID }) else {
            return
        }
        peripheral.discoverCharacteristics([messageRxUUID, messageTxUUID, controlUUID], for: service)
    }

    public func peripheral(_ peripheral: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        let key = "out:\(peripheral.identifier.uuidString)"
        guard error == nil, let ctx = linksById[key], let chars = service.characteristics else { return }
        ctx.rxChar = chars.first(where: { $0.uuid == messageRxUUID })
        ctx.txChar = chars.first(where: { $0.uuid == messageTxUUID })
        ctx.controlChar = chars.first(where: { $0.uuid == controlUUID })
        if let tx = ctx.txChar { peripheral.setNotifyValue(true, for: tx) }
        if let ctrl = ctx.controlChar { peripheral.setNotifyValue(true, for: ctrl) }
        ctx.state = "HANDSHAKING"
        publishLinks()
        sendHello(on: ctx)
    }

    public func peripheral(_ peripheral: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: Error?) {
        let key = "out:\(peripheral.identifier.uuidString)"
        guard error == nil, let ctx = linksById[key], let data = characteristic.value else { return }
        handleInbound(data, on: ctx)
    }

    public func peripheralManagerDidUpdateState(_ peripheral: CBPeripheralManager) {
        if peripheral.state == .poweredOn {
            refreshServicesAndRadio()
        } else {
            publishAvailability()
        }
    }

    public func peripheralManager(_ peripheral: CBPeripheralManager, willRestoreState dict: [String: Any]) {
    }

    public func peripheralManager(_ peripheral: CBPeripheralManager, central: CBCentral, didSubscribeTo characteristic: CBCharacteristic) {
        let key = "in:\(central.identifier.uuidString)"
        let ctx = linksById[key] ?? {
            let c = LinkContext(linkId: key, peerUuid: central.identifier.uuidString, outgoing: false)
            c.central = central
            c.state = "HANDSHAKING"
            c.attMtu = max(AfternetConstants.attMinMtu, min(central.maximumUpdateValueLength + AfternetConstants.attOverhead, AfternetConstants.maxWriteAttMtu))
            linksById[key] = c
            return c
        }()
        if characteristic.uuid == controlUUID {
            sendHello(on: ctx)
        }
        publishLinks()
    }

    public func peripheralManager(_ peripheral: CBPeripheralManager, didReceiveWrite requests: [CBATTRequest]) {
        for req in requests {
            let key = "in:\(req.central.identifier.uuidString)"
            if let ctx = linksById[key], let data = req.value {
                handleInbound(data, on: ctx)
            }
            peripheral.respond(to: req, withResult: .success)
        }
    }

    public func peripheralManagerIsReady(toUpdateSubscribers peripheral: CBPeripheralManager) {
        flushPendingNotifications()
    }
}
#endif
