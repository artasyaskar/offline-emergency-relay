import CryptoKit
import Foundation

/// Normative constants matching `com.afternet.protocol.AfternetProtocol` and `docs/AFTERNET_PROTOCOL.md`.
public enum AfternetConstants {
    public static let protocolVersion: Int = 1
    public static let supportedVersions: [Int] = [1]

    public static let serviceUUID = "a1f70e00-7a0b-4c6e-9b00-000000000001"
    public static let characteristicDeviceInfoUUID = "a1f70e01-7a0b-4c6e-9b00-000000000001"
    public static let characteristicMessageRxUUID = "a1f70e02-7a0b-4c6e-9b00-000000000001"
    public static let characteristicMessageTxUUID = "a1f70e03-7a0b-4c6e-9b00-000000000001"
    public static let characteristicControlUUID = "a1f70e04-7a0b-4c6e-9b00-000000000001"
    public static let clientConfigDescriptorUUID = "00002902-0000-1000-8000-00805f9b34fb"

    public static let attMinMtu: Int = 23
    public static let attOverhead: Int = 3
    public static let frameHeaderBytes: Int = 6
    public static let maxWriteAttMtu: Int = 247
    public static let maxFragments: Int = 0xFFFF
    public static let digestBytes: Int = 32
    public static let maxBodyBytes: Int = 16 * 1024
    public static let reassemblyTimeoutMs: Int64 = 10_000
    public static let maxContentBytes: Int = 1_000
    public static let maxHops: Int = 16
    public static let defaultHops: Int = 8
    public static let maxReplication: Int = 32
    public static let defaultReplication: Int = 16
    public static let defaultTtlMs: Int64 = 24 * 60 * 60 * 1_000
    public static let maxTtlMs: Int64 = 72 * 60 * 60 * 1_000
    public static let maxClockSkewMs: Int64 = 10 * 60 * 1_000
    public static let maxInventoryIds: Int = 200
    public static let ackTimeoutMs: Int64 = 10_000
    public static let maxSendAttempts: Int = 3
}

public enum FrameKind: UInt8, CaseIterable, Hashable, Sendable {
    case hello = 0x01
    case message = 0x02
    case ackNack = 0x03
    case inventory = 0x04
    case ping = 0x05
    case pong = 0x06
}

public enum AfternetProtocolError: Error, Equatable {
    case frameTooShort
    case unknownFrameKind(UInt8)
    case invalidFragmentBounds
    case attMtuTooSmall(Int)
    case tooManyFragments
    case envelopeTooShort
    case bodyTooLarge
    case digestMismatch
    case invalidUtf8
    case invalidJsonSchema(String)
}

public enum DeliveryState: String, Codable, Sendable {
    case savedLocally = "SAVED_LOCALLY"
    case queued = "QUEUED"
    case sentToPeer = "SENT_TO_PEER"
    case receivedByPeer = "RECEIVED_BY_PEER"
    case forwarded = "FORWARDED"
    case receivedByGateway = "RECEIVED_BY_GATEWAY"
    case acknowledgedByResponder = "ACKNOWLEDGED_BY_RESPONDER"
    case expired = "EXPIRED"
    case failed = "FAILED"
}

public enum NackReason: String, Codable, Sendable {
    case versionUnsupported = "VERSION_UNSUPPORTED"
    case invalidDigest = "INVALID_DIGEST"
    case invalidSchema = "INVALID_SCHEMA"
    case expired = "EXPIRED"
    case tooLarge = "TOO_LARGE"
    case storageFailed = "STORAGE_FAILED"
    case conflictingDuplicate = "CONFLICTING_DUPLICATE"
    case invalidSignature = "INVALID_SIGNATURE"
}

public struct Frame: Equatable, Sendable {
    public let kind: FrameKind
    public let transferId: UInt8
    public let index: UInt16
    public let count: UInt16
    public let payload: Data

    public init(kind: FrameKind, transferId: UInt8, index: UInt16, count: UInt16, payload: Data) throws {
        guard count >= 1, Int(index) < Int(count) else {
            throw AfternetProtocolError.invalidFragmentBounds
        }
        self.kind = kind
        self.transferId = transferId
        self.index = index
        self.count = count
        self.payload = payload
    }

    public func encode() -> Data {
        var out = Data(capacity: AfternetConstants.frameHeaderBytes + payload.count)
        out.append(kind.rawValue)
        out.append(transferId)
        var idxBE = index.bigEndian
        var cntBE = count.bigEndian
        withUnsafeBytes(of: &idxBE) { out.append(contentsOf: $0) }
        withUnsafeBytes(of: &cntBE) { out.append(contentsOf: $0) }
        out.append(payload)
        return out
    }

    public static func decode(_ data: Data) throws -> Frame {
        guard data.count >= AfternetConstants.frameHeaderBytes else {
            throw AfternetProtocolError.frameTooShort
        }
        let kindByte = data[data.startIndex]
        guard let kind = FrameKind(rawValue: kindByte) else {
            throw AfternetProtocolError.unknownFrameKind(kindByte)
        }
        let tid = data[data.startIndex + 1]
        let index = (UInt16(data[data.startIndex + 2]) << 8) | UInt16(data[data.startIndex + 3])
        let count = (UInt16(data[data.startIndex + 4]) << 8) | UInt16(data[data.startIndex + 5])
        guard count >= 1, index < count else {
            throw AfternetProtocolError.invalidFragmentBounds
        }
        let payload = data.subdata(in: (data.startIndex + AfternetConstants.frameHeaderBytes)..<data.endIndex)
        return try Frame(kind: kind, transferId: tid, index: index, count: count, payload: payload)
    }
}

public enum Fragmenter {
    public static func payloadCapacity(attMtu: Int) throws -> Int {
        let capacity = attMtu - AfternetConstants.attOverhead - AfternetConstants.frameHeaderBytes
        guard capacity > 0 else {
            throw AfternetProtocolError.attMtuTooSmall(attMtu)
        }
        return capacity
    }

    public static func split(kind: FrameKind, transferId: UInt8, envelope: Data, attMtu: Int) throws -> [Frame] {
        let capacity = try payloadCapacity(attMtu: attMtu)
        let count = max(1, (envelope.count + capacity - 1) / capacity)
        guard count <= AfternetConstants.maxFragments else {
            throw AfternetProtocolError.tooManyFragments
        }
        return try (0..<count).map { idx in
            let from = idx * capacity
            let to = min(envelope.count, from + capacity)
            return try Frame(
                kind: kind,
                transferId: transferId,
                index: UInt16(idx),
                count: UInt16(count),
                payload: envelope.subdata(in: from..<to)
            )
        }
    }
}

public final class Reassembler {
    private struct Key: Hashable {
        let kind: FrameKind
        let transferId: UInt8
    }

    private final class Pending {
        let count: Int
        var parts: [Data?]
        var lastSeenMs: Int64

        init(count: Int, lastSeenMs: Int64) {
            self.count = count
            self.parts = Array(repeating: nil, count: count)
            self.lastSeenMs = lastSeenMs
        }
    }

    private let clockMs: () -> Int64
    private var pending: [Key: Pending] = [:]

    public init(clockMs: @escaping () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000.0) }) {
        self.clockMs = clockMs
    }

    public func accept(_ frame: Frame) -> Data? {
        expire()
        let key = Key(kind: frame.kind, transferId: frame.transferId)
        let now = clockMs()
        var entry = pending[key]
        if let existingEntry = entry, existingEntry.count != Int(frame.count) {
            pending.removeValue(forKey: key)
            entry = nil
        }
        if entry == nil {
            let created = Pending(count: Int(frame.count), lastSeenMs: now)
            pending[key] = created
            entry = created
        }
        guard let active = entry else { return nil }
        active.lastSeenMs = now

        let idx = Int(frame.index)
        if let existingPart = active.parts[idx] {
            if existingPart == frame.payload {
                return nil
            }
            pending.removeValue(forKey: key)
            return accept(frame)
        }
        active.parts[idx] = frame.payload
        if active.parts.contains(where: { $0 == nil }) {
            return nil
        }
        pending.removeValue(forKey: key)
        var out = Data()
        for part in active.parts {
            if let chunk = part {
                out.append(chunk)
            }
        }
        return out
    }

    public func expire() {
        let now = clockMs()
        pending = pending.filter { now - $0.value.lastSeenMs <= AfternetConstants.reassemblyTimeoutMs }
    }

    public func clear() {
        pending.removeAll()
    }
}

public enum Envelope {
    public static func digest(_ body: Data) -> Data {
        Data(SHA256.hash(data: body))
    }

    public static func seal(_ body: Data) throws -> Data {
        guard body.count <= AfternetConstants.maxBodyBytes else {
            throw AfternetProtocolError.bodyTooLarge
        }
        var out = Data(capacity: AfternetConstants.digestBytes + body.count)
        out.append(digest(body))
        out.append(body)
        return out
    }

    public static func open(_ envelope: Data) throws -> Data {
        guard envelope.count >= AfternetConstants.digestBytes else {
            throw AfternetProtocolError.envelopeTooShort
        }
        let expected = envelope.subdata(in: 0..<AfternetConstants.digestBytes)
        let body = envelope.subdata(in: AfternetConstants.digestBytes..<envelope.count)
        guard body.count <= AfternetConstants.maxBodyBytes else {
            throw AfternetProtocolError.bodyTooLarge
        }
        guard digest(body) == expected else {
            throw AfternetProtocolError.digestMismatch
        }
        return body
    }
}

public struct Roles: Codable, Equatable, Sendable {
    public let scan: Bool
    public let advertise: Bool
    public let gattClient: Bool
    public let gattServer: Bool

    public init(scan: Bool, advertise: Bool, gattClient: Bool, gattServer: Bool) {
        self.scan = scan
        self.advertise = advertise
        self.gattClient = gattClient
        self.gattServer = gattServer
    }
}

public struct HelloBody: Codable, Equatable, Sendable {
    public var type: String = "HELLO"
    public let protocolVersions: [Int]
    public let deviceId: String
    public let roles: Roles
    public let backgroundRelay: String
    public var gateway: Bool = false
    public var maxBodyBytes: Int = AfternetConstants.maxBodyBytes
    public var linkNonce: String? = nil
    public var heartbeat: Bool = false

    public init(
        type: String = "HELLO",
        protocolVersions: [Int],
        deviceId: String,
        roles: Roles,
        backgroundRelay: String,
        gateway: Bool = false,
        maxBodyBytes: Int = AfternetConstants.maxBodyBytes,
        linkNonce: String? = nil,
        heartbeat: Bool = false
    ) {
        self.type = type
        self.protocolVersions = protocolVersions
        self.deviceId = deviceId
        self.roles = roles
        self.backgroundRelay = backgroundRelay
        self.gateway = gateway
        self.maxBodyBytes = maxBodyBytes
        self.linkNonce = linkNonce
        self.heartbeat = heartbeat
    }
}

public struct LivenessBody: Codable, Equatable, Sendable {
    public let type: String
    public let nonce: String

    public init(type: String, nonce: String) {
        self.type = type
        self.nonce = nonce
    }
}

public struct LocationPayload: Codable, Equatable, Sendable {
    public let lat: Double
    public let lon: Double
    public var accuracyM: Double?
    public var capturedAtMs: Int64?

    public init(lat: Double, lon: Double, accuracyM: Double? = nil, capturedAtMs: Int64? = nil) {
        self.lat = lat
        self.lon = lon
        self.accuracyM = accuracyM
        self.capturedAtMs = capturedAtMs
    }
}

public struct EmergencyBody: Codable, Equatable, Sendable {
    public var type: String = "MESSAGE"
    public let protocolVersion: Int
    public let messageId: String
    public let originDeviceId: String
    public let createdAtMs: Int64
    public let expiresAtMs: Int64
    public let category: String
    public let priority: Int
    public let content: String
    public var location: LocationPayload? = nil
    public var affectedPeople: Int? = nil
    public let hopsRemaining: Int
    public let replicationRemaining: Int
    public var senderPublicKey: String? = nil
    public var signature: String? = nil

    public init(
        type: String = "MESSAGE",
        protocolVersion: Int = AfternetConstants.protocolVersion,
        messageId: String,
        originDeviceId: String,
        createdAtMs: Int64,
        expiresAtMs: Int64,
        category: String,
        priority: Int,
        content: String,
        location: LocationPayload? = nil,
        affectedPeople: Int? = nil,
        hopsRemaining: Int = AfternetConstants.defaultHops,
        replicationRemaining: Int = AfternetConstants.defaultReplication,
        senderPublicKey: String? = nil,
        signature: String? = nil
    ) {
        self.type = type
        self.protocolVersion = protocolVersion
        self.messageId = messageId
        self.originDeviceId = originDeviceId
        self.createdAtMs = createdAtMs
        self.expiresAtMs = expiresAtMs
        self.category = category
        self.priority = priority
        self.content = content
        self.location = location
        self.affectedPeople = affectedPeople
        self.hopsRemaining = hopsRemaining
        self.replicationRemaining = replicationRemaining
        self.senderPublicKey = senderPublicKey
        self.signature = signature
    }

    /// SHA-256 lowercase hex matching Kotlin `MessagePolicy.immutableDigest` and Python `immutable_digest`.
    public func immutableDigestHex() -> String {
        let posix = Locale(identifier: "en_US_POSIX")
        let locString: String
        if let loc = location {
            let latStr = String(format: "%.7f", locale: posix, loc.lat)
            let lonStr = String(format: "%.7f", locale: posix, loc.lon)
            let accStr = loc.accuracyM.map { String(format: "%.2f", locale: posix, $0) } ?? "-"
            locString = "\(latStr)|\(lonStr)|\(accStr)"
        } else {
            locString = "-"
        }
        var fields: [String] = [
            messageId,
            originDeviceId,
            String(createdAtMs),
            String(expiresAtMs),
            category,
            String(priority),
            content,
            locString,
            String(protocolVersion),
        ]
        if affectedPeople != nil || location?.capturedAtMs != nil {
            fields.append("affectedPeople=\(affectedPeople.map(String.init) ?? "-")")
            fields.append("locationCapturedAtMs=\(location?.capturedAtMs.map(String.init) ?? "-")")
        }
        let canonical = fields.joined(separator: "\n")
        return SHA256.hash(data: Data(canonical.utf8)).map { String(format: "%02x", $0) }.joined()
    }
}

public struct ReceiptBody: Codable, Equatable, Sendable {
    public var type: String = "RECEIPT"
    public let messageId: String
    public let deliveryState: String
    public let gatewayId: String
    public let responderName: String
    public var note: String? = nil
    public let acknowledgedAtMs: Int64
}

public struct InventoryBody: Codable, Equatable, Sendable {
    public var type: String = "INVENTORY"
    public let messageIds: [String]
    public var chunkIndex: Int = 0
    public var chunkCount: Int = 1
    public var digests: [String: String]? = nil
}

public struct InventoryRequestBody: Codable, Equatable, Sendable {
    public var type: String = "INVENTORY_REQUEST"
    public let messageIds: [String]
}

public struct AckBody: Codable, Equatable, Sendable {
    public var type: String = "ACK"
    public let messageId: String
    public let status: String
}

public struct NackBody: Codable, Equatable, Sendable {
    public var type: String = "NACK"
    public var messageId: String? = nil
    public let reason: String
}

public enum WireCodec {
    private static let encoder: JSONEncoder = {
        let e = JSONEncoder()
        return e
    }()

    private static let decoder = JSONDecoder()

    public static func encode<T: Encodable>(_ value: T) throws -> Data {
        try encoder.encode(value)
    }

    public static func decode<T: Decodable>(_ type: T.Type, from data: Data) throws -> T {
        guard String(data: data, encoding: .utf8) != nil else {
            throw AfternetProtocolError.invalidUtf8
        }
        do {
            return try decoder.decode(T.self, from: data)
        } catch {
            throw AfternetProtocolError.invalidJsonSchema(String(describing: error))
        }
    }

    public static func typeOf(_ data: Data) throws -> String {
        guard String(data: data, encoding: .utf8) != nil else {
            throw AfternetProtocolError.invalidUtf8
        }
        guard
            let raw = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
            let type = raw["type"] as? String
        else {
            throw AfternetProtocolError.invalidJsonSchema("missing type discriminator")
        }
        return type
    }
}

public enum MessageCrypto {
    public static let maxPublicKeyB64Len = 256
    public static let maxSignatureB64Len = 256

    public static func generateKeyPair() -> P256.Signing.PrivateKey {
        P256.Signing.PrivateKey()
    }

    public static func encodePublicKey(_ privateKey: P256.Signing.PrivateKey) -> String {
        privateKey.publicKey.derRepresentation.base64EncodedString()
    }

    public static func signDigest(privateKey: P256.Signing.PrivateKey, immutableDigestHex: String) throws -> String {
        let sig = try privateKey.signature(for: Data(immutableDigestHex.utf8))
        return sig.derRepresentation.base64EncodedString()
    }

    public static func verifySignature(
        publicKeyBase64: String,
        immutableDigestHex: String,
        signatureBase64: String
    ) -> Bool {
        let pubTrim = publicKeyBase64.trimmingCharacters(in: .whitespacesAndNewlines)
        let sigTrim = signatureBase64.trimmingCharacters(in: .whitespacesAndNewlines)
        guard
            !pubTrim.isEmpty,
            !sigTrim.isEmpty,
            pubTrim.count <= maxPublicKeyB64Len,
            sigTrim.count <= maxSignatureB64Len,
            let pubData = Data(base64Encoded: pubTrim),
            let sigData = Data(base64Encoded: sigTrim),
            let pubKey = try? P256.Signing.PublicKey(derRepresentation: pubData),
            let signature = try? P256.Signing.ECDSASignature(derRepresentation: sigData)
        else {
            return false
        }
        return pubKey.isValidSignature(signature, for: Data(immutableDigestHex.utf8))
    }

    public static func keyFingerprint(publicKeyBase64: String) -> String? {
        let pubTrim = publicKeyBase64.trimmingCharacters(in: .whitespacesAndNewlines)
        guard
            !pubTrim.isEmpty,
            pubTrim.count <= maxPublicKeyB64Len,
            let pubData = Data(base64Encoded: pubTrim),
            (try? P256.Signing.PublicKey(derRepresentation: pubData)) != nil
        else {
            return nil
        }
        let hashHex = SHA256.hash(data: pubData).map { String(format: "%02x", $0) }.joined()
        return String(hashHex.prefix(16))
    }
}

public enum MessagePolicy {
    public static let acceptedCategories: Set<String> = [
        "MEDICAL", "FIRE", "RESCUE", "FLOOD", "VIOLENCE", "INFRASTRUCTURE", "OTHER",
        "STRUCTURAL", "SECURITY", "UTILITIES",
    ]
    public static let maxAffectedPeople = 100_000

    public static func isValidUuid(_ value: String) -> Bool {
        let pattern = "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$"
        return value.range(of: pattern, options: .regularExpression) != nil
    }

    public static func validate(_ message: EmergencyBody, nowMs: Int64) -> NackReason? {
        guard AfternetConstants.supportedVersions.contains(message.protocolVersion) else {
            return .versionUnsupported
        }
        guard isValidUuid(message.messageId), isValidUuid(message.originDeviceId) else {
            return .invalidSchema
        }
        guard acceptedCategories.contains(message.category), (1...5).contains(message.priority) else {
            return .invalidSchema
        }
        let contentTrimmed = message.content.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !contentTrimmed.isEmpty else {
            return .invalidSchema
        }
        guard message.content.utf8.count <= AfternetConstants.maxContentBytes else {
            return .tooLarge
        }
        if let affected = message.affectedPeople, !(1...maxAffectedPeople).contains(affected) {
            return .invalidSchema
        }
        guard (0...AfternetConstants.maxHops).contains(message.hopsRemaining),
              (0...AfternetConstants.maxReplication).contains(message.replicationRemaining) else {
            return .invalidSchema
        }
        let ttl = message.expiresAtMs - message.createdAtMs
        guard ttl > 0, ttl <= AfternetConstants.maxTtlMs,
              message.createdAtMs <= nowMs + AfternetConstants.maxClockSkewMs else {
            return .invalidSchema
        }
        if let loc = message.location {
            guard (-90.0...90.0).contains(loc.lat), (-180.0...180.0).contains(loc.lon) else {
                return .invalidSchema
            }
            if let captured = loc.capturedAtMs, (captured <= 0 || captured > nowMs + AfternetConstants.maxClockSkewMs) {
                return .invalidSchema
            }
        }
        guard message.expiresAtMs > nowMs else {
            return .expired
        }
        let hasKey = !(message.senderPublicKey?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        let hasSig = !(message.signature?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        if hasKey != hasSig {
            return .invalidSignature
        }
        if hasKey, hasSig {
            guard let pub = message.senderPublicKey,
                  let sig = message.signature,
                  MessageCrypto.verifySignature(
                      publicKeyBase64: pub,
                      immutableDigestHex: message.immutableDigestHex(),
                      signatureBase64: sig
                  ) else {
                return .invalidSignature
            }
        }
        return nil
    }
}

public struct CopyBudget: Equatable, Sendable {
    public let copyHops: Int
    public let copyReplication: Int
    public let keptReplication: Int

    public init(copyHops: Int, copyReplication: Int, keptReplication: Int) {
        self.copyHops = copyHops
        self.copyReplication = copyReplication
        self.keptReplication = keptReplication
    }
}

public enum Routing {
    public static func planPeerCopy(hops: Int, replication: Int, expiresAtMs: Int64, nowMs: Int64) -> CopyBudget? {
        guard nowMs < expiresAtMs, hops >= 1, replication >= 2 else { return nil }
        let give = replication / 2
        return CopyBudget(copyHops: hops - 1, copyReplication: give, keptReplication: replication - give)
    }

    public static func planGatewayCopy(hops: Int, replication: Int, expiresAtMs: Int64, nowMs: Int64) -> CopyBudget? {
        guard nowMs < expiresAtMs, hops >= 1 else { return nil }
        return CopyBudget(copyHops: hops - 1, copyReplication: 0, keptReplication: replication)
    }

    public static func nextDeliveryStateOnAck(
        current: DeliveryState,
        isLocalOrigin: Bool,
        peerIsGateway: Bool
    ) -> DeliveryState {
        if current == .acknowledgedByResponder { return current }
        if peerIsGateway { return .receivedByGateway }
        if current == .receivedByGateway { return current }
        return isLocalOrigin ? .receivedByPeer : .forwarded
    }
}

public final class OutgoingConnectionPolicy {
    private let baseBackoffMs: Int64
    private let maxBackoffMs: Int64
    private let addressCooldownMs: Int64
    private var lastAttemptByAddress: [String: Int64] = [:]
    private var nextAllowedAtMs: Int64 = 0
    private var failureStreak: Int = 0

    public init(baseBackoffMs: Int64 = 30_000, maxBackoffMs: Int64 = 600_000, addressCooldownMs: Int64 = 20_000) {
        self.baseBackoffMs = baseBackoffMs
        self.maxBackoffMs = maxBackoffMs
        self.addressCooldownMs = addressCooldownMs
    }

    public func allowAttempt(address: String, nowMs: Int64) -> Bool {
        if nowMs < nextAllowedAtMs { return false }
        guard let last = lastAttemptByAddress[address] else { return true }
        return nowMs - last >= addressCooldownMs
    }

    public func recordAttempt(address: String, nowMs: Int64) {
        lastAttemptByAddress[address] = nowMs
        if lastAttemptByAddress.count > 256 {
            let cutoff = nowMs - 3_600_000
            lastAttemptByAddress = lastAttemptByAddress.filter { $0.value >= cutoff }
        }
    }

    public func onFailure(nowMs: Int64) {
        failureStreak += 1
        let exp = min(failureStreak - 1, 20)
        let wait = min(maxBackoffMs, baseBackoffMs << exp)
        nextAllowedAtMs = nowMs + wait
    }

    public func onEstablished() {
        failureStreak = 0
        nextAllowedAtMs = 0
    }
}
