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
| Native BLE GATT | Primary. Cross-platform. | Android (Kotlin), iOS (Swift authored in `ios/AfternetIOS/`) | Android: `v0.3.0-beta` & `v0.5.0-rc` two-phone BLE (`RSSI -49 dBm`, `RelayService`, `AndroidKeyStore`, BLE `RECEIPT` return) physically validated (`2026-11-21`); Central-Only chipset pending; 3-phone multi-hop routing `AUTOMATED_TESTED` via **SOFTWARE SIMULATION**. iOS Swift package authored against golden vectors (`BLOCKED` pending macOS/Xcode/iPhone). |
| Google Nearby Connections | Optional on Android when Google Play services are present. High throughput. | Android only | Excluded from canonical build. `android-poc/` is kept for reference only. |
| Local Wi-Fi/LAN & Universal Web PWA | Opt-in local gateway sync for Android + zero-install Safari/Chrome browser Citizen SOS (`?mode=sos`) + offline browser outbox/Service Worker. | Android (`LocalGatewayClient` + UDP `8766`), Laptop Gateway (`gateway/backend/` + `gateway/dashboard/` PWA + Kiro MCP) | `AUTOMATED_TESTED` (`14/14` FastAPI + `4/4` Android + Vite `35` modules) & `PHYSICALLY_VALIDATED` (`v0.3.0-beta` & `v0.5.0-rc` Itel upload via USB ADB TCP bridge `adb reverse tcp:8765`); standalone wireless hotspot + phone browser pending off `eduroam`. Public cleartext HTTP URLs are rejected on Android. |
| Air-Gap QR / Compact Packets | Zero-radio visual/SMS transfer (`AFTERNET:V1:` / `AFTERNET:ACK:`). | Android (`QrMatrix`/`QrCodeCanvas`/`AirGapPacketImporter`), Gateway (`QrCodeSvg`, `/api/v1/relay-packet`, `relayPacket.ts`) | `AUTOMATED_TESTED` across Kotlin, Python, and TypeScript (`16 KB` zip-bomb cap + ECDSA/TOFU preserved); hardware camera/screen re-test pending. |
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
| Android to Android over native BLE GATT (direct) | Yes | Yes (code compiles, APK builds, JVM/Room/UI tests) | **Pair-level validated (`v0.3.0-beta` & `v0.5.0-rc` on `2026-11-21` + `v0.1.0-alpha` pairs):** realme Note 50 ↔ itel A50C/A669L, realme Note 50 ↔ SEGO Note 70, realme Note 50 ↔ Samsung Galaxy A21s (`docs/validation/`). |
| Android to iPhone over native BLE GATT | Yes | `ios/AfternetIOS/` Swift Package authored against `protocol-test-vectors-v1.json` | No (`BLOCKED` pending macOS/Xcode/iPhone; Safari `?mode=sos` works today over gateway Wi-Fi) |
| iPhone to iPhone over native BLE GATT | Yes | `ios/AfternetIOS/` Swift Package authored | No (`BLOCKED` pending macOS/Xcode/iPhone) |
| Store-carry-forward across three or more phones | Yes | Yes (production routing engine + paginated INVENTORY/INVENTORY_REQUEST + binary spray-and-wait + Room v5 `relay_events`, verified by 21-scenario 3-node **SOFTWARE SIMULATION**) | 2-phone `v0.5.0-rc` `A → B → Gateway → B → A` loop verified (`2026-11-21`); physical 3-phone `A → B → C` pending |
| Background relay (`RelayService`) | Yes | Yes (`connectedDevice` foreground service with Pause notification + runtime `PowerHealth`) | **Pair-level validated (`v0.5.0-rc` `2026-11-21`):** FGS stayed active across transfers, noting `com.transsion.batterylab` stops BT after ~10 min idle on Itel |
| Local Wi-Fi/LAN & Citizen Web PWA (phone to laptop gateway) | Yes (opt-in local LAN) | Yes (`LocalGatewayClient`, UDP `8766`, FastAPI/SQLite `v0.7.0-rc`, offline React/TS PWA `gateway/dashboard/`, Kiro MCP `mcp_server.py`, `14` gateway automated tests passing) | **USB ADB TCP bridge (`2026-11-21` `v0.3.0-beta` & `v0.5.0-rc`):** live Itel `LocalGatewayClient` upload + responder `403`/`200` + `/api/v1/receipts` validated; standalone wireless hotspot + `v0.6–v0.7` browser/SITREP/federation capture pending. |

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

## 8. Background relay & runtime power awareness

Background behaviour is constrained by Android OS limits:

- The user turns relay mode on explicitly. `RelayService` (`connectedDevice` foreground service) displays a persistent notification with a Pause control while scanning and relaying.
- `PowerHealth` inspects runtime `BatteryManager` capacity and `PowerManager.isIgnoringBatteryOptimizations` with zero manufacturer/model branches and surfaces actionable warnings without adding `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
- Process restarts recover persisted settings and Room forwarding state cleanly without promising unbroken links under force-stop or aggressive OEM battery managers (such as `com.transsion.batterylab` observed on Itel A50C).

## 9. Security boundaries (`v0.7.0-rc`, Protocol v1)

- BLE advertisements carry strictly the 128-bit AFTERNET service UUID (zero content, location, or permanent ID).
- Message integrity uses SHA-256 `immutableDigest`; authenticity uses per-install `AndroidKeyStore` ECDSA P-256 (`SHA256withECDSA`) + TOFU `originDeviceId` key pinning (rejecting swaps and signature-stripping downgrades).
- Compact air-gap `AFTERNET:V1:`/`ACK:` packets cap decompressed payloads at `16,384` bytes and verify `MessagePolicy` + ECDSA/TOFU identically.
- GATT characteristics, private-LAN HTTP, Room SQLite, and Gateway SQLite remain unencrypted v1 storage/wire layers (Android DBs & `afternet_prefs` are excluded from OS cloud backups). See [`SECURITY_THREAT_MODEL.md`](SECURITY_THREAT_MODEL.md).

## 10. Known open questions

1. The minimum Android API for the native BLE GATT server (`openGattServer`) on each real device in the matrix.
2. Whether a given Android device reliably scans iOS background advertisements (overflow area, section 7 of the iOS design).
3. The achievable MTU in practice on each device, and its effect on transfer time for a 1000-byte message.
4. Connection stability and retry behaviour when devices are moving, and when two devices are in range of more than one peer.
