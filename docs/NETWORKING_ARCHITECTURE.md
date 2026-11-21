# AFTERNET Networking Architecture

**Version:** 2.0 (cross-platform revision)
**Protocol:** [AFTERNET_PROTOCOL.md](AFTERNET_PROTOCOL.md) (wire format and rules)
**iOS design:** [IOS_INTEROPERABILITY.md](IOS_INTEROPERABILITY.md)

## 1. Principle

> The emergency report must survive even when the network fails.

An SOS is saved on the phone that creates it before any networking happens. Networking extends where a report can travel. It is never required to create or keep a report.

AFTERNET is an internet-independent store-carry-forward network. Phones that run a compatible AFTERNET app keep reports and pass them to other compatible phones when the two are in Bluetooth range.

## 2. Layers

```
Layer 3  Emergency behaviour   SOS creation, storage, routing, priorities, expiry, delivery states
Layer 2  Protocol              Envelope, frames, HELLO, ACK/NACK, INVENTORY, budgets (protocol/)
Layer 1  Transports            Native BLE GATT (primary), optional Nearby, optional Wi-Fi/LAN
Layer 0  Platform              Android BLE APIs, iOS CoreBluetooth, OS background rules
```

- The protocol layer is pure code with no platform dependency. It lives in `protocol/` and is written in Kotlin. A Swift implementation of the same rules is planned.
- The transport layer moves envelopes and reports real link state. It does not know what an SOS is.
- Emergency behaviour decides what to send and what a delivery state means. It is built on the transport and protocol layers.

## 3. Transports

| Transport | Role | Platform | Status |
|---|---|---|---|
| Native BLE GATT | Primary. Cross-platform. | Android (Kotlin), iOS (Swift, planned) | Android: `v0.3.0-beta` two-phone BLE + Room v4 + 5-min watchdog trigger physically validated (`docs/validation/2026-11-21-two-phone-offline-gateway/`); 3-phone multi-hop routing `AUTOMATED_TESTED` via **SOFTWARE SIMULATION**. iOS: design only. |
| Google Nearby Connections | Optional on Android when Google Play services are present. High throughput. | Android only | Not implemented in the new app. The old PoC is kept at `android-poc/` for reference. It is not part of the cross-platform path. |
| Local Wi-Fi/LAN | Opt-in local gateway sync for phones and a laptop gateway on the same internet-independent Wi-Fi/hotspot. | Android (`LocalGatewayClient`), Laptop (`gateway/backend/` FastAPI + SQLite) | `AUTOMATED_TESTED` (`6/6` FastAPI + `3/3` Android loopback) & `PHYSICALLY_VALIDATED` via USB ADB TCP bridge (`adb reverse tcp:8765`) on `2026-11-21`; standalone wireless Wi-Fi/hotspot LAN upload pending off shared `eduroam`. Public cleartext HTTP URLs are rejected. |
| Wi-Fi Direct, Wi-Fi Aware | Future. Hardware and manufacturer support vary. | Android | Not implemented. Not planned for version 1. |

**Rules:**

- No fake or simulated fallback. A transport is used only when it reports an ESTABLISHED link to the peer.
- The transport manager (`TransportManager`) picks the first transport that has a live link to a given peer. It exposes each transport's availability and link list.
- Nothing about the SOS path depends on a transport being available.

## 4. Native BLE GATT (primary)

- Service and characteristic UUIDs are fixed by the protocol. The advertisement contains only the service UUID.
- Both devices can advertise, scan, act as GATT server and act as GATT client, depending on what the hardware and OS allow.
- Each device runs a handshake per link. A link is usable only after HELLO negotiation.
- Message bodies travel as fragmented envelopes with a SHA-256 integrity digest.
- A successful write is not a delivery. Only `ACK STORED` after the receiver commits to storage counts as storage on the peer.

## 5. Capability negotiation

Each device measures its own capabilities at runtime and reports them in HELLO:

| Capability | Source of the value |
|---|---|
| Can scan | Bluetooth LE feature, adapter enabled, scan permission |
| Can advertise | Adapter reports multiple-advertisement support |
| GATT server role | Bluetooth LE feature and adapter present. The server opens at start-up. |
| GATT client role | Bluetooth LE feature and adapter present |
| Protocol versions | Versions this build implements |
| Background relay | `NONE` today. `LIMITED` only when background relay is implemented and the OS allows it. |

Devices are never accepted or rejected by manufacturer or model name. A device that cannot advertise still takes part as a scanning central. A device that cannot scan still takes part as an advertising peripheral.

## 6. Compatibility claims

Three statuses are tracked separately. A feature is not promoted from one to the next without the evidence in the right-hand column.

| Claim | Designed for compatibility | Implemented | Physically validated |
|---|---|---|---|
| Android to Android over native BLE GATT (direct) | Yes | Yes (code compiles, APK builds, JVM/Room/UI tests) | **Pair-level validated (`v0.3.0-beta` on `2026-11-21` + `v0.1.0-alpha` pairs):** realme Note 50 ↔ itel A50C/A669L, realme Note 50 ↔ SEGO Note 70, realme Note 50 ↔ Samsung Galaxy A21s (`docs/validation/`). |
| Android to iPhone over native BLE GATT | Yes | No | No |
| iPhone to iPhone over native BLE GATT | Yes | No | No |
| Store-carry-forward across three or more phones | Yes | Yes (production routing engine + paginated INVENTORY/INVENTORY_REQUEST + binary spray-and-wait + Room v4 `relay_events`, verified by 20-scenario 3-node **SOFTWARE SIMULATION**) | **No** (physical 3-phone test pending) |
| Background relay | Partly (design only) | No (foreground-only today) | No |
| Local Wi-Fi/LAN (phone to laptop gateway) | Yes (opt-in local LAN) | Yes (`LocalGatewayClient`, FastAPI/SQLite `gateway/backend/`, offline React dashboard `gateway/dashboard/`, `9` gateway automated tests passing) | **USB ADB TCP bridge (`2026-11-21`):** live Itel `LocalGatewayClient` upload to FastAPI/SQLite + responder `403`/`200` validated (`docs/validation/2026-11-21-two-phone-offline-gateway/`); standalone offline Wi-Fi/hotspot LAN upload pending. |

No row claims universal compatibility. Compatibility depends on each pair of devices, their Bluetooth hardware, OS version and permission state.

## 7. Validation matrix

First physical matrix (Android). A row describes only the device pairs named in its status. It does not establish compatibility with any other device.

| Device | Model and build | Android version | Status |
|---|---|---|---|
| realme Note 50 | RMX3834 (device RE5C9F), SDK 35 | 15 | Tested with SEGO Note 70 in both GATT roles, 2026-11-16: small and 900-byte direct messages, persistence, ACK_STORED, duplicate after restart. Also tested with itel A50C on 2026-11-14 (failure injection cases). Record: `docs/validation/2026-11-16-realme-note50-sego-note70-interop/`. |
| SEGO Note 70 | Note_70, SDK 34, build `SEGO_Note_70_1.0_V3.01_MP_14_10` | 14 | Tested with realme Note 50 in both GATT roles, 2026-11-16. Bluetooth permissions granted through the app's own dialog. Record: as above. |
| itel A50C | Not recorded in the 2026-11-14 run | Not recorded | Tested with realme Note 50 on 2026-11-14 (persistence, ACK, duplicate, commit failure, lost ACK, mid-transfer cut, conflicting duplicate, heartbeat). Record: `docs/validation/2026-11-14-reliability-hardening-acceptance/`. |
| Samsung Galaxy A21s | SM-A217F, device `a21s` | 12 (SDK 31) | Tested with realme Note 50 in both GATT roles, 2026-11-16: small and 900-byte direct messages, Room persistence, ACK_STORED received, one restart and one duplicate resend (`DUPLICATE_STORED`, row count unchanged). Bluetooth permissions granted through the standard dialog. Not tested: failure injection, background, interrupted transfer on this pair. Record: `docs/validation/2026-11-16-realme-note50-samsung-a21s-interop/`. |

Pair results (not device results):

- realme Note 50 with SEGO Note 70: validated in both roles for direct messages. Failure-injection cases (commit failure, lost ACK, mid-transfer cut, conflicting duplicate) have not been run on this pair.
- realme Note 50 with itel A50C: validated for the cases listed above. Failure-injection cases on this pair are recorded in the 2026-11-14 folder.

The app records each device's measured capabilities and protocol results. A test is recorded as a pass only when the observed result matches the protocol step. Results go under `docs/validation/` with the date, device model, OS version and step results.

## 8. Background relay

Background behaviour is limited by the OS. The design is:

- The user turns relay mode on. A foreground service with a visible notification states that the phone is relaying.
- The service runs only while the OS allows it. The UI shows the real state (advertising, scanning, connected, or stopped by the OS).
- Restarting after process death recovers the user's setting and the message queue. It does not promise an unbroken connection.
- Android BLE PendingIntent scanning and CompanionDeviceManager are candidates to evaluate in the background phase. Neither is implemented.
- No claim is made about force-stopped apps, battery optimisation or manufacturer restrictions.

## 9. Security boundaries (version 1)

- BLE advertisements carry no content and no identifiers beyond the service UUID.
- Integrity is checked with SHA-256. Authenticity is not provided. Responders must treat content as unverified until signatures are added.
- Characteristic content is plaintext in version 1. Link encryption (bonding) is a later option.
- Reports are stored unencrypted in version 1. The app excludes them from OS backup. Encryption at rest is a later milestone.

## 10. Known open questions

1. The minimum Android API for the native BLE GATT server (`openGattServer`) on each real device in the matrix.
2. Whether a given Android device reliably scans iOS background advertisements (overflow area, section 7 of the iOS design).
3. The achievable MTU in practice on each device, and its effect on transfer time for a 1000-byte message.
4. Connection stability and retry behaviour when devices are moving, and when two devices are in range of more than one peer.
