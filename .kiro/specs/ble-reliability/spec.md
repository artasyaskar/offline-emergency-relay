# Feature Specification: BLE Reliability & Transport Hardening

**Domain:** `.kiro/specs/ble-reliability/`  
**Updated:** 2026-12-04 (`v0.7.0-rc`)  
**Normative references:** [docs/AFTERNET_PROTOCOL.md](../../../docs/AFTERNET_PROTOCOL.md), [docs/ADDRESS_ROTATION_AND_IDENTITY.md](../../../docs/ADDRESS_ROTATION_AND_IDENTITY.md), [docs/adr/0001-advertisement-token.md](../../../docs/adr/0001-advertisement-token.md)

## Implemented & Verified Foundations

- **Native BLE GATT (`NativeBleTransport.kt`, `BleRadioLifecyclePolicy.kt` & `TransportManager.kt`):** Dual central/peripheral roles, **strongest-RSSI nearest-peer link prioritization**, graceful **Central-Only Mode** fallback on scan-only chipsets, Android 13–16 (API 33+) value-passing GATT APIs with `< API 33` compatibility, steady `BALANCED` lifecycle with `350 ms` scan-start stagger, `600 ms` watchdog restart cooldown, `advertisePending` + `radioGeneration` guards, bounded exponential scan-retry backoff (`2s -> 4s -> 8s -> 15s`), `4s` reconnect policy + `45s` recent-peer cache, throttled bounded `BriefWakeLock` (`8s`), `GattOperationQueue`, 247-byte ATT frame cap, 3 s MTU fallback to ATT MTU 23, 5 s per-write timeout, 30 s handshake timeout, HELLO version & sessionId negotiation, duplicate link resolution by lower `deviceId` without calling `cancelConnection` on the kept link, and `RelayService` (`connectedDevice` foreground service).
- **Physical Interop History (`docs/validation/`):**
  - Realme Note 50 ↔ Itel A50C (`v0.5.0-rc`, `2026-11-21`): `PHYSICALLY_VALIDATED` (`AndroidKeyStore` signed transfer, RSSI `-49 dBm` UI / `-50..-58 dBm`, `RelayService` FGS, 25s adaptive burst, rotating MAC dedup, `RECEIPT` return, Transsion `com.transsion.batterylab` BT-drop recovery).
  - Realme Note 50 ↔ Itel A50C / A669L (`v0.1.0-alpha` / `v0.3.0-beta`): `PHYSICALLY_VALIDATED` (direct transfer, persistence, `ACK_STORED`, failure injection, heartbeat stale detection, USB-bridged gateway).
  - Realme Note 50 ↔ SEGO Note 70: `PHYSICALLY_VALIDATED` (both GATT roles, small & 900-byte messages, Room persistence, `ACK_STORED`, duplicate after restart).
  - Realme Note 50 ↔ Samsung Galaxy A21s: `PHYSICALLY_VALIDATED` (both GATT roles, small & 900-byte messages, Room persistence, `ACK_STORED`, duplicate resend).

## Active Mitigations & Known Limitations

| ID | Item | Status | Notes / Limitations |
|---|---|---|---|
| BLE-1 | `OutgoingConnectionPolicy` (20 s per-address cooldown + exponential backoff 30 s → 10 min, reset on ESTABLISHED) | `AUTOMATED_TESTED` & `PHYSICALLY_VALIDATED` (MAC rotation) | 9 JVM tests pass (`OutgoingConnectionPolicyTest`); `v0.5.0-rc` rotating-MAC dedup observed cleanly on physical pair. |
| BLE-2 | Scanner watchdog (restarts BLE scan after 5 min silence) & runtime `PowerHealth` optimizer disclosure | `AUTOMATED_TESTED` & `PHYSICALLY_VALIDATED` | Triggered cleanly on `v0.3.0-beta` / `v0.5.0-rc`; `PowerHealth` zero-OEM-branch warning automated in `SurvivalFeaturesTest`. |
| BLE-3 | Advertisement privacy & token evaluation (ADR 0001) | `DEFERRED` | Decision: keep service-UUID-only advertisements (Options A & E). No permanent ID in advertisements. |
| BLE-4 | Unexpected Itel Bluetooth adapter shutdowns (`com.transsion.batterylab`) | `PHYSICALLY_VALIDATED` (recovery) / `BLOCKED` (OEM daemon) | `onAdapterOff` / `onAdapterOn` recovers cleanly; OEM battery daemon disables BT after ~10 min idle unless exempted by user. |
| BLE-5 | Central-Only scan-only chipset test & failure injection on SEGO/Samsung | `IN_PROGRESS` | Central-Only code implemented via `BleCapabilityDetector`; physical scan-only handset test pending. |
| BLE-6 | Foreground-only heartbeat PING/PONG + `RelayService` (`connectedDevice` FGS) | `PHYSICALLY_VALIDATED` | Validated on realme-itel (`v0.1.0-alpha` heartbeat, `v0.5.0-rc` `RelayService` FGS). |
| BLE-7 | `BleRadioLifecyclePolicy` (`350 ms` scan stagger, `600 ms` cooldown, `advertisePending`/`radioGeneration` guards, bounded retry backoff, `BriefWakeLock`) eliminating `platform error 2` | `AUTOMATED_TESTED` & `PHYSICALLY_VALIDATED` | `BleRadioLifecyclePolicyTest` (`4/4` pass); `2026-12-03` Itel A50C live run confirmed `67.6+` s continuous scan/advertise, positive `Advertising ID: 1`, `0` `app_if: 0` leaks, and `0` `platform error 2`. |
