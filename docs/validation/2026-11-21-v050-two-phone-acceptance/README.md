# Physical Acceptance Record — AFTERNET `v0.5.0-rc` Two-Phone + USB-Bridged Gateway + BLE Receipt Loop

- **Date:** `2026-11-21`
- **APK Tested:** `app-debug.apk` (`com.afternet`, `versionCode = 5`, `versionName = 0.5.0-rc`)
- **Debug APK SHA-256:** `BC004663849511AB5BB07F5B54B638D969B71243E916E5FA3C707A1FCAD82966` (`18,133,661` B / `17.29 MB`)
- **Test Data Policy:** Synthetic test messages only, location sharing disabled (`latitude = null`, `longitude = null`, `Location: Not included`).
- **Privacy Sanitization:** All ADB serial numbers, Bluetooth MAC addresses, local campus Wi-Fi IPs (`lanUrls`), and ephemeral responder tokens have been redacted or withheld. Raw signing keys remain hardware-bound inside `AndroidKeyStore` (`device_sign_priv_b64` absent from preferences).

---

## 1. Devices & Environment

| Role | Device Model | OS / SDK | App `deviceId` Prefix | ECDSA Key Fingerprint | Transport Scope in This Run |
|---|---|---|---|---|---|
| Phone A (Origin) | realme Note 50 (`RMX3834`) | Android 15 (SDK 35) | `2c624cab` | `e4cb5106a1c284bf` (`AndroidKeyStore`) | Native BLE GATT (`MTU 517`) + `RelayService` FGS |
| Phone B (Carrier) | itel A50C (`itel A669L`) | Android 14 (SDK 34) | `37f85c7a` | `5cfddae38d581d12` (`AndroidKeyStore`) | Native BLE GATT (`MTU 517`) -> USB-bridged FastAPI (`adb reverse tcp:8765`, isolated temp SQLite DB) |
| Laptop Gateway | Windows Laptop | Python 3.11 / FastAPI `v0.5.0-rc` / WAL SQLite | Gateway `336fd8ee` | Verified `e4cb5106a1c284bf` (`signatureVerified=true`) | Localhost loopback bridged via USB `adb reverse tcp:8765` |

> **Honest Transport Boundary Disclosure:** Gateway upload and responder acknowledgement pulling ran over a **USB-bridged local HTTP tunnel** (`adb reverse tcp:8765`, `http://127.0.0.1:8765`), because the laptop remained on shared university `eduroam` (`Public` firewall profile). Wireless LAN / personal hotspot sync (`UDP 8766` + `HTTP 8765` over Wi-Fi) and browser Citizen SOS Portal submission over Wi-Fi were **not** run in this session.

---

## 2. Observed Acceptance Results (`v0.5.0-rc`)

| Check | Observed Hardware Evidence | Result |
|---|---|---|
| **In-place Upgrade & Room `v4 → v5` Migration** | Installed via `adb install -r` over `v0.3.0-beta` on both phones without clearing app data. `PRAGMA user_version = 5`, v5 ECDSA & responder receipt columns added; Realme preserved `25 → 25` prior rows (`21` peer_delivery, `35` relay_events); Itel preserved all `12` live prior rows (`2` peer_delivery, `24` relay_events incl. live startup row); `0` crashes (`AndroidRuntime:E` empty). | `PASS` |
| **On-Device `AndroidKeyStore` ECDSA P-256 Key Hygiene** | Verified `afternet_prefs.xml` on both physical phones: `device_sign_hw_keystore = "true"`, `device_sign_pub_b64` present (`e4cb5106a1c284bf` on Realme, `5cfddae38d581d12` on Itel), `device_sign_priv_b64` **absent**. | `PASS` |
| **Offline Signed SOS Creation (Realme)** | Created synthetic signed report `55907b75-d75b-4ff4-acb1-4cd0f4fe9936` (`MEDICAL`, `P2 High`, `"Injured person needs urgent medical aid — Children / elderly"`). Stored atomically in Room with `signatureVerified = 1`, `hopsRemaining = 8`, `replicationRemaining = 16`, and UI badge `ECDSA P-256 verified · Key e4cb5106a1c284bf`. | `PASS` |
| **Wireless BLE GATT Transfer + Signed Validation + Binary Spray (`Realme → Itel`)** | Both phones running `RelayService` FGS (`targetSdk 36`, `connectedDevice`) with API 35/34 GATT stacks negotiated `MTU 517` (`frameMtu = 247`), swapped `INVENTORY`, transmitted `55907b75` in `3` frames (`609 B`), validated ECDSA signature on Itel (`signatureVerified = 1`, `senderKeyFingerprint = e4cb5106a1c284bf`), persisted atomically (`hopsRemaining = 7`, `replicationRemaining = 8`), and returned `ACK STORED` (`121 B`). Realme updated to `RECEIVED_BY_PEER` (`replicationRemaining = 8`; **`8 + 8 = 16` copy conservation**). | `PASS` |
| **Live RSSI Proximity & Adaptive Boost Behavior** | Observed live RSSI readouts (`-58 dBm` / `-50 dBm` in logs; `"Strong signal (-49 dBm)"` on Itel UI), 25-second discovery boost step-down (`boosted=true` -> `boosted=false`), and rotating-MAC duplicate link deduplication anchored on `deviceId` (`2c624cab`). | `PASS` |
| **Process Death (`force-stop`) Recovery (Itel)** | Executed `am force-stop com.afternet`, verified empty PID, relaunched `MainActivity` (`pid 20457`), pulled Room DB: all `14` messages (including `55907b75`, `signatureVerified = 1`) remained intact. | `PASS` |
| **OEM Battery Saver (`com.transsion.batterylab`) Interruption & Auto-Recovery (Itel)** | `dumpsys bluetooth_manager` showed Itel's OEM service `com.transsion.batterylab` disabling Bluetooth after ~10 min (`20:32:42`, `21:33:38`). `NativeBleTransport` cleanly closed active links without crashing (`onAdapterOff`), and automatically reconnected (`1 peer connected · 5 active report(s)`) when Bluetooth was re-enabled (`onAdapterOn`). | `PASS` *(with real-world OEM constraint documented)* |
| **USB-Bridged Gateway Sync & Legacy + Signed Coexistence (`Itel → FastAPI`)** | With `adb reverse tcp:8765`, Itel `LocalGatewayClient` connected (`Test`: `Gateway online (AFTERNET Acceptance Test Station · 336fd8ee...) · 0 stored`) and uploaded `4` active carried/local reports (`Gateway confirmed 4 of 4 report(s).`): `55907b75` recorded `RECEIVED_BY_GATEWAY`, `signatureVerified = true`, `senderKeyFingerprint = e4cb5106a1c284bf`, `submittedByDeviceId = 37f85c7a...`, `originDeviceId = 2c624cab...`; legacy `v0.3.0-beta` unsigned record `94e35384` (uploaded prior to TOFU pinning of `2c624cab`) recorded with `signatureVerified = false`. | `PASS` *(USB-bridged)* |
| **Responder Token Auth & Gateway Restart Persistence** | `POST /api/v1/incidents/55907b75-.../acknowledge` returned `HTTP 403` without token and `HTTP 403` with wrong token; returned `HTTP 200` (`ACKNOWLEDGED_BY_RESPONDER`, `responderAckBy = Rescue Unit 4`) with ephemeral valid token. Gateway restart preserved `incidentCount = 4`, `acknowledgedCount = 1`, `relayedCount = 2`, `directCount = 2`. | `PASS` |
| **Gateway Receipt Pull & Wireless BLE `RECEIPT` Return (`Gateway → Itel → Realme`)** | Second **Sync Reports** tap on Itel pulled `/api/v1/receipts`, updated Itel Room DB to `ACKNOWLEDGED_BY_RESPONDER` (`RESPONDER_ACKNOWLEDGED`), and propagated the `288 B` BLE `RECEIPT` frame back to Realme on reconnect. Realme Room DB & UI transitioned `55907b75` to `ACKNOWLEDGED_BY_RESPONDER` (`RECEIPT_PROPAGATED via peer 37f85c7a`, Detail UI showing `Responder confirmed`, `Rescue Unit 4`, `336fd8ee…`). | `PASS` |

---

## 3. Sanitized Evidence Artifacts

- [`db-verification-summary.txt`](db-verification-summary.txt) — Complete JSON audit across pre-upgrade v4, post-upgrade v5 migration + `AndroidKeyStore` prefs flags, post-BLE transfer, post-force-stop, and post-BLE `RECEIPT` return.
- [`gateway-incidents-sanitized.json`](gateway-incidents-sanitized.json) — USB-bridged FastAPI `/api/v1/health`, `/api/v1/incidents`, `/api/v1/receipts`, and `403`/`200` auth checks (`lanUrls` redacted).
- [`key-events-realme.txt`](key-events-realme.txt) & [`key-events-itel.txt`](key-events-itel.txt) — Redacted BLE transfer, adaptive boost, Transsion `batterylab` BT-drop recovery, heartbeat RTT (`128 ms`), rotating-MAC link dedup, and `288 B` `RECEIPT` return logs.
- [`realme-detail-confirmed.png`](realme-detail-confirmed.png) — Realme Note 50 `Incident Details` showing `Responder confirmed`, `Rescue Unit 4`, `Gateway Station 336fd8ee…`, and `ECDSA P-256 verified · Key e4cb5106a1c284bf`.
- [`itel-nearby-gateway.png`](itel-nearby-gateway.png) — Itel A50C `Nearby & Relay` showing live peer `2c624cab` (`Connected & ready`), `http://127.0.0.1:8765`, and `All reports already synced · 1 responder confirmation(s) received.`.

---

## 4. Not Tested / Blocked in This Session

- **Wireless Wi-Fi LAN / Personal Hotspot Gateway Upload (`UDP 8766` + `HTTP 8765`)** — `NOT_TESTED` (laptop on shared university `eduroam`).
- **Citizen SOS Web Portal (`/?mode=sos`) on physical mobile browser (iPhone Safari / Android Chrome)** — `NOT_TESTED` (requires wireless LAN hotspot).
- **Central-Only BLE Fallback on a scan-only chipset** — `NOT_TESTED` physically (both Realme and Itel support hardware peripheral advertising + GATT server).
- **Multi-Hop 3+ Physical Phone BLE Relay (`A → B → C`)** — `NOT_TESTED` physically (only 2 phones available; verified via 21-scenario software simulation).
- **Signed Release APK physical installation & iOS CoreBluetooth hardware testing** — `NOT_TESTED` / `BLOCKED` (awaiting maintainer keystore and macOS/Xcode/iPhone hardware).
