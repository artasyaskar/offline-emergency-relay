# AFTERNET iOS Interoperability Design

**Status: Protocol & CoreBluetooth Swift package authored (`ios/AfternetIOS/`) + cross-platform golden wire vectors verified in Kotlin & Python. Not yet compiled with Xcode. Not built on macOS. Not physically validated on iPhone.**

Protocol wire vectors (`docs/protocol-test-vectors-v1.json`) are automated-tested byte-for-byte in `:protocol:test` and gateway `pytest`. Native iOS Swift sources and XCTests live in [`ios/AfternetIOS/`](../ios/AfternetIOS/) (`Package.swift`, `AfternetProtocol.swift`, `CoreBluetoothTransport.swift`, `AfternetProtocolTests.swift`). Compiling and testing them natively on iOS still requires a Mac with Xcode and a physical iPhone; in the meantime, any iPhone on a gateway's local Wi-Fi hotspot can submit SOS reports and track responder confirmations directly via Safari in the gateway's **Citizen SOS Web Portal** (`http://<lan-ip>:8765/?mode=sos`).

Wire format, GATT UUIDs, handshake, envelope and routing rules come from [AFTERNET_PROTOCOL.md](AFTERNET_PROTOCOL.md). This document covers only the iOS-specific parts.

---

## 1. Why native CoreBluetooth

Google Nearby Connections is not used for iOS interoperability. Google's supported-medium documentation lists Wi-Fi LAN for iOS and macOS, not BLE GATT. An Android device using Nearby cannot count on exchanging BLE GATT traffic with an iPhone. The cross-platform BLE path therefore uses the same native GATT service on both platforms.

## 2. Components

| Responsibility | Android (Kotlin) | iOS (Swift) |
|---|---|---|
| Scan for service UUID | `BluetoothLeScanner` | `CBCentralManager.scanForPeripherals(withServices:)` |
| Advertise service UUID | `BluetoothLeAdvertiser` | `CBPeripheralManager.startAdvertising` |
| GATT server | `BluetoothGattServer` | `CBPeripheralManager` services and characteristics |
| GATT client | `BluetoothGatt` | `CBCentralManager` and `CBPeripheral` |

Both platforms implement the same UUIDs, frame layout, envelope, bodies, retry rules and delivery states.

## 3. Scanning and advertising

- Scanning MUST pass the AFTERNET service UUID in `withServices`. iOS background scanning only works when services are named. Passing `nil` is not allowed for background scanning.
- Advertising MUST include only the service UUID in `CBAdvertisementDataServiceUUIDsKey`. Do not include a local name or any payload. iOS does not allow arbitrary manufacturer data in advertisements.
- When an app is in the background, iOS moves service UUIDs advertised by the app into an overflow area. Android scanners may not match that overflow area reliably. **This is an unvalidated interop risk.** It must be tested on real devices before iOS-to-Android discovery in background is claimed.

## 4. Connection and MTU

- The iOS central MUST use the same handshake as section 3.3 of the protocol: discover services, enable notifications on MESSAGE_TX and CONTROL, write HELLO on CONTROL, wait for the peer HELLO.
- iOS does not expose the negotiated ATT MTU to the application in the same way Android does. The implementation MUST read `CBPeripheral.maximumWriteValueLength(for: .withResponse)` and use `payloadCapacity = that value - 6` for frame size. If the value is smaller than 23 bytes, the link MUST be refused.
- The iOS peripheral MUST call `updateValue` for notifications and wait for `peripheralManagerIsReady(toUpdateSubscribers:)` when `updateValue` returns false. Frames are never dropped silently.
- Writes from the central MUST use write-with-response so a failed fragment can be detected.

## 5. Info.plist keys

| Key | Required | Purpose |
|---|---|---|
| `NSBluetoothAlwaysUsageDescription` | Yes (iOS 13+) | Explains Bluetooth use to the user. Example text: "AFTERNET uses Bluetooth to pass emergency reports to nearby AFTERNET devices. No internet is used." |
| `NSBluetoothPeripheralUsageDescription` | Yes for older deployment targets | Same purpose for peripheral role |
| `UIBackgroundModes` → `bluetooth-central` | Only if background scanning is offered | Allows background scan callbacks |
| `UIBackgroundModes` → `bluetooth-peripheral` | Only if background advertising is offered | Allows background advertising |

Do not add background modes unless the feature that needs them is implemented and documented.

## 6. State restoration

- Central: `CBCentralManagerOptionRestoreIdentifierKey` with a fixed identifier such as `afternet.central`. Handle `centralManager(_:willRestoreState:)` to recover peripherals and subscriptions after the system relaunches the app.
- Peripheral: `CBPeripheralManagerOptionRestoreIdentifierKey` with `afternet.peripheral`. Handle `peripheralManager(_:willRestoreState:)` to recover the service and advertising state.
- Restoration is best effort. The app MUST re-run the handshake after restoration instead of trusting restored link state.

## 7. Background limits (do not promise beyond these)

- iOS can suspend the app at any time. Background execution is not guaranteed.
- Background scanning results can be coalesced and delivered late.
- Background advertising is reduced and uses the overflow area (section 3).
- The system can terminate the app. Relaunch by Bluetooth events happens only when background modes and state restoration are configured, and is not guaranteed.
- A realistic iOS target is: the app is open and relay mode is active, so discovery and transfer work in the foreground. Opportunistic relay while the screen is locked is a limited target. Continuous 24/7 background mesh on every iPhone is not a supported promise.
- The app MUST show the real state to the user: foreground, background-limited or stopped.

## 8. Permissions and states

- `CBManager.authorization` MUST be checked. `.denied` or `.restricted` means the transport is unavailable. The app MUST show this instead of retrying silently.
- `CBManager.state` MUST be mapped to the same availability model as Android: `poweredOn` is available; `poweredOff`, `unsupported`, `unauthorized` and `resetting` are unavailable with a reason.
- Capability values (can scan, can advertise, can act as GATT server and client) MUST come from runtime checks. Device model names are not used.

## 9. Local identity

- Create a random UUID v4 `deviceId` on first launch.
- Store it in the Keychain with `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`. Reinstalling the app can keep the same identity. Document this behaviour in the privacy statement.
- Do not use the IDFV or advertising identifier. Both are tied to vendor or ad-platform identity.

## 10. Storage and reports

- Reports are stored locally, not in iCloud. Exclude the database from iCloud backup (`isExcludedFromBackup`).
- Persisted state must match the Android delivery rules: `ACK STORED` is sent only after the database transaction commits.

## 11. Build and validation requirements

| Step | Requirement | Status |
|---|---|---|
| Cross-platform golden wire vectors (`docs/protocol-test-vectors-v1.json`) | Kotlin + Python + Swift parity vectors | Automated-tested in Kotlin (`:protocol:test`) & Python (`pytest`) |
| Swift Protocol + CoreBluetooth package (`ios/AfternetIOS/`) | Native Swift sources & XCTests | Authored (`Package.swift`, `AfternetProtocol.swift`, `CoreBluetoothTransport.swift`, `AfternetProtocolTests.swift`) |
| Swift code compiles (`swift test` / Xcode build) | macOS with Xcode | Not done (requires macOS + Xcode) |
| Runs on a physical iPhone | Physical iPhone, developer signing | Not done |
| iPhone to iPhone exchange | Two iPhones | Not done |
| Android to iPhone exchange (foreground) | One Android phone from the matrix plus an iPhone | Not done |
| Background discovery across platforms | Tested on hardware | Not done. Expected to be limited (section 3). |
| Universal Browser Citizen SOS Portal (`?mode=sos`) | iPhone Safari / Android Chrome on gateway LAN | Implemented in offline React bundle (`v0.5.0`); hotspot test pending |

Until those rows are completed with real device evidence, no iOS interoperability claim is valid.

## 12. Test matrix for future validation

Android (first physical matrix, per the project plan): realme Note 50, SEGO Note 70, Samsung Galaxy A21s.
iOS: one iPhone model with a current iOS version, to be recorded when acquired.

Each test run records: device model, OS version, protocol version, roles reported in HELLO, MTU, whether the link reached ESTABLISHED, and the result of each step in the protocol. Results go in a dated file under `docs/validation/`. Estimates are not recorded as results.
