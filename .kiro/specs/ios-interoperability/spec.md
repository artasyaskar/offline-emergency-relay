# Feature Specification: Future iOS Native Interoperability (Milestone 8)

**Domain:** `.kiro/specs/ios-interoperability/`  
**Normative design:** [docs/IOS_INTEROPERABILITY.md](../../../docs/IOS_INTEROPERABILITY.md), [docs/AFTERNET_PROTOCOL.md](../../../docs/AFTERNET_PROTOCOL.md)  
**Status:** `BLOCKED` (Design complete; Swift build and validation require macOS, Xcode, and physical iPhone hardware)

## Constraints

- Native Swift implementation using Apple CoreBluetooth (`CBCentralManager`, `CBPeripheralManager`).
- Must implement the exact wire protocol: 128-bit GATT service & characteristic UUIDs, 6-byte frame headers, SHA-256 envelope, JSON bodies, HELLO negotiation, `ACK STORED` post-commit semantics, and binary-spray routing.
- Current Android APK does NOT run on iPhones; never claim iOS availability or generate fake Xcode build results.

## Linked Tasks

| ID | Task | Status | Blocker |
|---|---|---|---|
| IOS-1 | Interoperability specification (`docs/IOS_INTEROPERABILITY.md`) | `IMPLEMENTED` | — |
| IOS-2 | Cross-platform JSON/frame test vectors exported from `:protocol` | `NOT_STARTED` | Scheduled with Milestone 4/8 |
| IOS-3 | Swift protocol core & CoreBluetooth transport | `BLOCKED` | Needs macOS + Xcode |
| IOS-4 | Physical iPhone ↔ iPhone and Android ↔ iPhone validation | `BLOCKED` | Needs physical iPhone + macOS |
