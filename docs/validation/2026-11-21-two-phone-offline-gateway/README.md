# Physical Validation Record — Two-Phone BLE + Local Emergency Gateway (`v0.3.0-beta`)

- **Date:** `2026-11-21`
- **APK Tested:** `app-debug.apk` (`com.afternet`, `versionCode = 3`, `versionName = 0.3.0-beta`)
- **APK SHA-256:** `8D66E5C12A3EF8F1CAAE3C9C24AFACA21B3F1DE104D109EE5234D1FFF9C1632F`
- **Test Data Policy:** Synthetic emergency reports ONLY (`SYNTHETIC DEMO`), location sharing disabled so no real GPS coordinates or PII appear in logs/screenshots.
- **Privacy Sanitization:** All raw ADB serials, Bluetooth MAC addresses, shared campus Wi-Fi details, and ephemeral responder tokens have been redacted or omitted.

---

## 1. Devices & Environment

| Role | Device Model | OS / SDK | Screen | App `deviceId` Prefix | Transport in This Run |
|---|---|---|---|---|---|
| Phone A (Origin) | realme Note 50 (`RMX3834`) | Android 15 (SDK 35) | `720x1600` | `2c624cab` | Wi-Fi OFF during test; Native BLE GATT (`MTU 517`) |
| Phone B (Carrier) | itel A50C (`itel A669L`) | Android 14 (SDK 34) | `540x1208` | `37f85c7a` | Bluetooth + Wi-Fi + Mobile Data OFF during gateway sync; Native BLE GATT -> USB ADB TCP bridge (`adb reverse tcp:8765`) |
| Laptop Gateway | Windows Laptop | Python 3.11 / FastAPI / WAL SQLite | — | Gateway `364a0cf1` | `uvicorn` bound on `0.0.0.0:8765` |

### Honest Transport Disclosure (Why USB ADB TCP Bridge Was Used for Phone-to-Gateway)
During this validation session, the laptop was connected to a shared university `eduroam` network (`NetworkCategory = Public`), which must **never** be changed to `Private` and whose Windows Firewall must **never** be disabled. Therefore, to test Phone B's **production `LocalGatewayClient` HTTP stack** end-to-end against the live FastAPI server without altering shared network firewall rules or exposing plaintext reports over shared Wi-Fi, Phone B had Wi-Fi/Data/Bluetooth disabled and reached the live laptop FastAPI server (`0.0.0.0:8765`) via `adb -s <ITEL_SERIAL_REDACTED> reverse tcp:8765 tcp:8765` (`http://127.0.0.1:8765` on Phone B).
- **Verified physically in this session:** Real Android `LocalGatewayClient` JSON serialization, URL check, HTTP `GET /api/v1/health`, HTTP `POST /api/v1/incidents`, gateway schema + SHA-256 `immutableDigest` verification, WAL SQLite persistence, explicit `STORED` ACK, Room `RECEIVED_BY_GATEWAY` commit + `GATEWAY_RECEIVED` relay event, idempotent re-sync, UI updates on real Itel A50C hardware, responder `403`/`200` auth, and SQLite persistence across gateway restart.
- **Still pending separate verification:** Wireless local Wi-Fi/hotspot phone-to-laptop upload using an isolated personal hotspot/router off shared university Wi-Fi (`http://<current-laptop-private-ip>:8765`).

---

## 2. Phase-by-Phase Observed Results

### Phase 1 — Data-Preserving Upgrade & Additive Room Migration (`v2 -> v4`)
Both phones were upgraded in-place via `adb install -r app-debug.apk` from `v0.1.0-alpha` (`versionCode = 1`, Room `user_version = 2`) without uninstalling:

| Device | Pre-Upgrade (`v0.1.0-alpha`, DB v2) | Post-Upgrade (`v0.3.0-beta`, DB v4) | Observed Crashes |
|---|---|---|---|
| realme Note 50 | `user_version = 2`, `emergency_messages = 21`, `copy_state = 21`, `peer_delivery = 20` | `user_version = 4`, `relay_events` table present, all `21` prior messages preserved | `0` (`AndroidRuntime:E` empty) |
| itel A50C | `user_version = 2`, `emergency_messages = 8`, `copy_state = 8`, `peer_delivery = 0` | `user_version = 4`, `relay_events` table present, all `8` prior messages preserved | `0` (`AndroidRuntime:E` empty) |

All prior Nov 14/16 synthetic messages were naturally past their 24h–72h TTL and accurately excluded from live forwarding/gateway queues.

### Phase 4 — Physical Native BLE GATT Transfer (`Realme A -> Itel B`)
- **Synthetic report created offline on Realme:**
  - `messageId`: `15daaa06-2d82-4c55-a1e0-f3d16b00d3ac`
  - `category`: `MEDICAL`, `priority`: `1` (`P1 Critical`)
  - `content`: `SYNTHETIC DEMO - Physical BLE to Gateway acceptance test - two injured near Canal Bridge`
  - `immutableDigest`: `807cbef844f6f45101b571785bc5c70b696ae76d4f2fadc5479b6e3798a1450f`
  - Initial Room state on Realme: `deliveryState = SAVED_LOCALLY`, `hopsRemaining = 8`, `replicationRemaining = 16`.
- **Hardware resilience event (observed spontaneously):** At `13:42:18`, Itel's OEM Bluetooth stack unexpectedly turned off (`BluetoothAdapterService: Force exit to cleanup internal state in Bluetooth stack`). Realme preserved the report locally (`SAVED_LOCALLY`) while Itel switched cleanly to its `Bluetooth off` prompt.
- **Automatic recovery & transfer on Bluetooth re-enable (`13:47:39–13:47:40`):**
  - GATT connection established on Realme server / Itel client -> `MTU = 517` (`frameMtu = 247`) -> `HELLO` v1 (`session = 78b2de99c10b`).
  - `INVENTORY` exchanged (`INVENTORY_EXCHANGED`), 2-frame `MESSAGE` (`411 B` envelope) transmitted from Realme to Itel.
  - Itel validated SHA-256, persisted atomically (`hopsRemaining = 7`, `replicationRemaining = 8`, `isLocalOrigin = 0`, `receivedFromPeerId = 2c624cab...`, `MESSAGE_RECEIVED`, `MESSAGE_PERSISTED`, `QUEUED_FOR_FORWARDING`, `INVENTORY_EXCHANGED`), and returned `ACK STORED`.
  - Realme committed `PEER_STORED_COPY` (`deliveryState = RECEIVED_BY_PEER`, `replicationRemaining = 8`, `peer_delivery.state = STORED_BY_PEER`). **Binary spray copy conservation verified on physical hardware: `8` (Realme) + `8` (Itel) = `16`.**
  - Realme also logged its 5-minute scan stall recovery (`No scan results for 300 s: restarting the BLE scan`) cleanly without dropping the connected link.
- **Disconnect & process-death retention:** Turned Bluetooth OFF on Realme, force-stopped `com.afternet` on Itel, relaunched Itel, and verified `15daaa06-...` remained intact in Room (`hopsRemaining = 7`, `replicationRemaining = 8`).

### Phases 5 & 6 — Physical Carrier Upload to FastAPI Gateway & Responder Auth

| Step | Observed Output / State | Result |
|---|---|---|
| Gateway health & offline UI (`GET /api/v1/health`, `GET /`) | `status = ok`, `gatewayId = 364a0cf1-4bcf-49a5-8f66-110de7dcb4f5`, `incidentCount = 0`, `200 OK` (`429 B` static React `index.html`) | `PASS` |
| Itel `LocalGatewayClient` **Test** button (BT=0, WiFi=0, Data=0, `adb reverse tcp:8765`) | UI banner: `Gateway online (364a0cf1...) · 0 stored` | `PASS` |
| Itel **Sync Reports** (#1) | UI banner: `Gateway confirmed 1 of 1 report(s).` | `PASS` |
| Gateway validation & SQLite storage | Accepted `15daaa06-...` (`originDeviceId = 2c624cab...`, `submittedByDeviceId = 37f85c7a...`, `immutableDigest = 807cbef844f6f451...`), recorded `deliveryState = RECEIVED_BY_GATEWAY` + `GATEWAY_RECEIVED` | `PASS` |
| Itel Room DB & UI update after ACK | Room updated to `RECEIVED_BY_GATEWAY` + `GATEWAY_RECEIVED`; Incident Details UI shows `At local gateway` (`Stored by a local emergency gateway. Waiting for responder review.`) — strictly distinct from responder rescue | `PASS` |
| Itel **Sync Reports** (#2 idempotency) | UI banner: `All active reports are already recorded at the gateway.`; `incidentCount` remained `1` | `PASS` |
| Invalid `X-Responder-Token` (`POST .../acknowledge`) | Rejected cleanly with `HTTP 403`; delivery state remained `RECEIVED_BY_GATEWAY` | `PASS` |
| Valid ephemeral `X-Responder-Token` (`POST .../acknowledge`) | Accepted (`HTTP 200`), set `deliveryState = ACKNOWLEDGED_BY_RESPONDER` with `RESPONDER_ACKNOWLEDGED` audit event | `PASS` |
| Gateway process restart against same SQLite DB | Re-started `uvicorn` preserved `gatewayId = 364a0cf1-...`, `incidentCount = 1`, `acknowledgedCount = 1`, and `ACKNOWLEDGED_BY_RESPONDER` | `PASS` |

---

## 3. Attached Sanitized Evidence Files

- [realme-01-sos-saved.png](realme-01-sos-saved.png) — Realme offline SOS save confirmation (`Saved locally · P1 Critical`).
- [realme-02-peer-stored.png](realme-02-peer-stored.png) — Realme confirmation after Itel `ACK STORED` (`Stored by 1 peer · Peer 37f85c7a...`).
- [itel-01-received-ble.png](itel-01-received-ble.png) — Itel received carried SOS (`Received from peer · hops remaining: 7, copies: 8`).
- [itel-02-gateway-synced.png](itel-02-gateway-synced.png) — Itel `Nearby & Relay` gateway sync confirmation (`Gateway confirmed 1 of 1 report(s).`).
- [itel-03-detail-at-gateway.png](itel-03-detail-at-gateway.png) — Itel `Incident Details` showing honest `At local gateway` state (`Waiting for responder review`).
- [db-verification-summary.txt](db-verification-summary.txt) — Exact Room SQLite state across v2→v4 migration, BLE transfer, force-stop restart, and gateway sync.
- [gateway-incidents-sanitized.json](gateway-incidents-sanitized.json) — Gateway REST snapshots before and after explicit responder acknowledgement.
- [realme-note50-logcat-sanitized.txt](realme-note50-logcat-sanitized.txt) & [itel-a50c-logcat-sanitized.txt](itel-a50c-logcat-sanitized.txt) — Redacted BLE/lifecycle logcat excerpts.

---

## 4. Honest Remaining Scope

- **Not physically validated in this session:**
  - Wireless isolated Wi-Fi/hotspot phone-to-laptop upload (`http://<current-laptop-private-ip>:8765`) off shared university `eduroam`.
  - Live React dashboard browser screenshots alongside phone sync.
  - Three-phone physical `A -> B -> C` BLE mesh forwarding (verified via 20-scenario automated **SOFTWARE SIMULATION** in [`ThreeNodeRoutingSimulationTest.kt`](../../../android-app/app/src/test/java/com/afternet/routing/ThreeNodeRoutingSimulationTest.kt) only).
  - Signed release APK physical verification (`scripts/build-signed-release.ps1` awaits maintainer's external keystore).
