# Feature Specification: BLE Reliability & Transport Hardening

**Domain:** `.kiro/specs/ble-reliability/`  
**Normative references:** [docs/AFTERNET_PROTOCOL.md](../../../docs/AFTERNET_PROTOCOL.md), [docs/ADDRESS_ROTATION_AND_IDENTITY.md](../../../docs/ADDRESS_ROTATION_AND_IDENTITY.md), [docs/adr/0001-advertisement-token.md](../../../docs/adr/0001-advertisement-token.md)

## Implemented & Verified Foundations

- **Native BLE GATT (`NativeBleTransport.kt`):** Dual central/peripheral roles, `GattOperationQueue`, 247-byte ATT frame cap, 3 s MTU fallback to ATT MTU 23, 5 s per-write timeout, 30 s handshake timeout, HELLO version & sessionId negotiation, duplicate link resolution by lower `deviceId` without calling `cancelConnection` on the kept link.
- **Physical Interop History:**
  - Realme Note 50 ↔ Itel A50C / A669L: `PHYSICALLY_VALIDATED` (direct transfer, persistence, ACK_STORED, failure injection, heartbeat stale detection).
  - Realme Note 50 ↔ SEGO Note 70: `PHYSICALLY_VALIDATED` (both GATT roles, small & 900-byte messages, Room persistence, ACK_STORED, duplicate after restart).
  - Realme Note 50 ↔ Samsung Galaxy A21s: `PHYSICALLY_VALIDATED` (both GATT roles, small & 900-byte messages, Room persistence, ACK_STORED, duplicate resend).

## Active Mitigations & Known Limitations

| ID | Item | Status | Notes / Limitations |
|---|---|---|---|
| BLE-1 | `OutgoingConnectionPolicy` (20 s per-address cooldown + exponential backoff 30 s → 10 min, reset on ESTABLISHED) | `AUTOMATED_TESTED` | 9 JVM tests pass (`OutgoingConnectionPolicyTest`). Physical validation on rotating-address hardware is **pending**. |
| BLE-2 | Scanner watchdog (restarts BLE scan after 5 min silence) | `IMPLEMENTED` | Mitigation for observed Realme scanner stall; underlying OEM/stack root cause unknown. Physical validation **pending**. |
| BLE-3 | Advertisement privacy & token evaluation (ADR 0001) | `DEFERRED` | Decision: keep service-UUID-only advertisements (Options A & E). No permanent ID in advertisements. |
| BLE-4 | Unexpected Itel Bluetooth adapter shutdowns | `BLOCKED` | App survives adapter-off/on cleanly without crash; stack-level cause on Itel unknown. |
| BLE-5 | Failure-injection & heartbeat stale tests on SEGO and Samsung pairs | `NOT_STARTED` | Completed on realme-itel only. |
| BLE-6 | Foreground-only heartbeat PING/PONG | `PHYSICALLY_VALIDATED` | Validated on realme-itel (foreground only). Background relay is a separate phase (Milestone 6). |
