# Feature Specification: Future iOS Native Interoperability (Milestone 8)

**Domain:** `.kiro/specs/ios-interoperability/`  
**Normative design:** [docs/IOS_INTEROPERABILITY.md](../../../docs/IOS_INTEROPERABILITY.md), [docs/AFTERNET_PROTOCOL.md](../../../docs/AFTERNET_PROTOCOL.md)  
**Status:** `IMPLEMENTED (Protocol + Swift Package authored against golden vectors; Xcode compile & physical iPhone BLE validation BLOCKED pending macOS/Xcode/iPhone hardware; immediate zero-install Safari Citizen access ready via Gateway PWA Portal /?mode=sos)`

## Constraints

- Native Swift implementation using Apple CoreBluetooth (`CBCentralManager`, `CBPeripheralManager`) and Apple `CryptoKit` lives under [`ios/AfternetIOS/`](../../../ios/AfternetIOS/).
- Implements the exact wire protocol verified by [`docs/protocol-test-vectors-v1.json`](../../../docs/protocol-test-vectors-v1.json): 128-bit GATT service & characteristic UUIDs, 6-byte frame headers, SHA-256 envelope, JSON bodies, ECDSA P-256 (`SHA256withECDSA`) verification, HELLO negotiation, `ACK STORED` post-commit semantics, and binary-spray routing.
- Current Android APK does NOT run directly on iPhones; native iOS BLE requires macOS/Xcode + physical iPhone testing. Never claim Xcode build pass or physical iPhone BLE validation until executed on Apple hardware. *(Immediate zero-install browser path: iPhone Safari on a gateway's local Wi-Fi hotspot uses the gateway's Citizen SOS Web Portal `/?mode=sos`.)*

## Linked Tasks

| ID | Task | Status | Blocker |
|---|---|---|---|
| IOS-1 | Interoperability specification (`docs/IOS_INTEROPERABILITY.md`) | `IMPLEMENTED` | — |
| IOS-2 | Cross-platform JSON/frame/ECDSA test vectors (`docs/protocol-test-vectors-v1.json`, verified in `:protocol:test` & `pytest`) | `AUTOMATED_TESTED` | — |
| IOS-3 | Swift Package (`ios/AfternetIOS/`): `AfternetProtocol.swift`, `CoreBluetoothTransport.swift`, `AfternetProtocolTests.swift` | `IMPLEMENTED` *(source authored)* | Xcode compile / `swift test` requires macOS/Xcode toolchain |
| IOS-4 | Physical iPhone ↔ iPhone and Android ↔ iPhone validation | `BLOCKED` | Needs physical iPhone + macOS *(iPhone Safari supported today via `CitizenSosPortal.tsx` `?mode=sos` + offline Service Worker + QR outbox fallback)* |
