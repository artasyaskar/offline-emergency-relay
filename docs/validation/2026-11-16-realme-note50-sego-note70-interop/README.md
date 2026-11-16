# Interoperability: Realme Note 50 and SEGO Note 70 (2026-11-16)

Scope: one device pair, both GATT role configurations, direct messages only. No multi-hop routing. No failure injection on this pair. This is not a claim of universal Android compatibility.

## Devices

| Role in test | Serial | Manufacturer / brand | Model (`ro.product.model`) | Device name | Android | SDK | Build fingerprint | AFTERNET device ID |
|---|---|---|---|---|---|---|---|---|
| Realme (A: client, B: server) | `<realme-note50-serial>` | realme | RMX3834 | RE5C9F | 15 | 35 | `realme/RMX3834/RE5C9F:15/AP3A.240905.015.A2/T.R4T2.1789398476:user/release-keys` | `2c624cab` |
| SEGO (A: server, B: client) | `<sego-note70-serial>` | SEGO | Note 70 | Note_70 | 14 | 34 | `SEGO/Note_70/Note_70:14/UP1A.231005.007/1760410399:user/release-keys` | `91b4f5ce` |

The SEGO model matches the expected "SEGO Note 70" from `ro.product.model`, `ro.product.brand` and `ro.build.display.id` (`SEGO_Note_70_1.0_V3.01_MP_14_10`). The itel A50C (`<itel-a50c-serial>`) was not connected during this run and was not used.

Both phones: arm64-v8a. Bluetooth LE feature present (`android.hardware.bluetooth_le`). Realme had Bluetooth off at the start; it was turned on with `svc bluetooth enable`. SEGO had Bluetooth on.

## Build

- Source: working tree under `android-app/` and `protocol/`. Git HEAD is `0275eb6 Initial commit`. Those directories are untracked, so no commit identifies this build. Re-built on 2026-11-16 from the current tree.
- Debug APK SHA-256: `31BFF51A5D1DB130E5BEB375A78BF05B791DCFDAD1306666D28A5B1F07C9994F`. This matches the previous round's final build, so the source did not change.
- Installed with `adb -s <serial> install -r` on both phones. No uninstall, no data clear.
- Installed APK pulled back with `pm path` and hashed on both phones: same SHA-256 on both.
- Realme already had AFTERNET data (Room DB kept; it holds 15 rows at the end of Test B). SEGO had no prior AFTERNET install; its first launch created a fresh database.

## Phase 2: runtime state before testing

Wi-Fi off on both (`dumpsys wifi`: "Wi-Fi is disabled"). Mobile data off on both (`mDataConnectionState=0`); realme's mobile data was restored to its original state after the run. Bluetooth on on both. Screens kept awake while charging (`svc power stayon usb`, reset afterwards). Keyguard not showing.

Capability report from the app's Bluetooth diagnostics screen:

| Item | Realme | SEGO |
|---|---|---|
| Bluetooth LE hardware | yes | yes |
| Bluetooth turned on | yes | yes |
| Can scan | yes | yes after permission grant (see note) |
| Can advertise | yes | yes |
| GATT server role | yes | yes |
| GATT client role | yes | yes |
| Permissions granted | yes | yes after permission grant (see note) |
| Native BLE transport: available / advertising / scanning | yes / yes / yes | yes / yes / yes |

Note: SEGO was a fresh install and first showed `Can scan: no`, `Permissions granted: no`. The app's own "Grant Bluetooth permissions" button and the system dialog were used. No `pm grant` shortcut. After the grant, `canScan` became `yes`.

Start-up logs on SEGO (from logcat, native BLE only): `GATT server initialized: AFTERNET service registered`, `Scanner initialized: filtering on AFTERNET service UUID`, `Advertiser initialized: started, service UUID only` (logged from the advertiser's success callback). Realme logs the same sequence before the test.

No Wi-Fi, LAN or Nearby transport was used. The Nearby Connections path is not implemented in this build.

## Test A: Realme GATT client, SEGO GATT server

Roles: Realme outgoing ON (initiator). SEGO outgoing OFF (server only).

| Stage | Realme (client) | SEGO (server) | Result |
|---|---|---|---|
| 1. Advertising started | Advertiser started | Advertiser started | Pass |
| 2. Peer discovered | `AFTERNET advertisement seen: ble-addr-0057` | `AFTERNET advertisement seen: ble-addr-0058` | Pass (mutual) |
| 3. GATT connected | `GATT client out:ble-addr-0057: connected` | `GATT server peer in:ble-addr-0059: connected reason=0 SUCCESS` | Pass |
| 4. Service and characteristic discovery | `services discovered status=0 afternetService=true tx=true control=true rx=true` | (server side) | Pass |
| 5. CCCD subscription | CCC writes on `a1f70e03` (TX) and `a1f70e04` (CONTROL), both `status=0` | `CCC write from in:... enables=true` on both | Pass |
| 6. HELLO and protocol version | Sent, received (290 B), `Link ESTABLISHED ... protocol v1` | Sent, received (290 B), `Link ESTABLISHED ... protocol v1` | Pass |
| 7. Session ID match | `session=673f39109ff8` | `session=673f39109ff8` | Pass |

Heartbeat negotiated on both sides (`heartbeat=true`). Heartbeat PING/PONG is not used as evidence of MESSAGE delivery below.

### A1: Small durable message

Message ID `13eab9ad-e5e5-43db-809a-f7dd7751b116`, 21-byte description, created on realme with the production `ReportRepository` path (dev control "Create test report (small)"). Two frames at MTU 517, frame payload 247.

| Stage | Result | Evidence |
|---|---|---|
| 8a. Message transmitted | Pass | Realme `Queued 2 frame(s) for MESSAGE`, `SENT 13eab9ad... attempt=1`, 12:20:43.262 |
| 8b. Message validated | Pass | SEGO `Received MESSAGE (311 bytes)` at 12:20:41.861 (SEGO clock) |
| 8c. Message persisted | Pass | SEGO `PERSISTED 13eab9ad... from 2c624cab session=673f39109ff8` at 12:20:41.928 |
| 8d. ACK_STORED sent after commit | Pass | SEGO `ACK STORED ... sent ok=true` at 12:20:41.937 |
| 8e. ACK_STORED received | Pass | Realme `Received ACK_NACK (83 bytes)` at 12:20:43.306 |
| Sender state | Pass | Realme `STORED_BY_PEER 13eab9ad... by 91b4f5ce (STORED) session=673f39109ff8` |

### A2: Large message (900-byte description)

Message ID `e4576a9e-65a2-4857-a40b-f8d8358248ae`. Six frames: five of 244 bytes and one of 38 bytes (envelope 1222 bytes). Realme `Queued 6 frame(s)`, `SENT attempt=1`.

| Stage | Result | Evidence |
|---|---|---|
| Fragmentation | Pass | Six `Frame n/6 MESSAGE ... started=true` lines |
| Reassembly and integrity | Pass | SEGO `Received MESSAGE (1190 bytes)` (1190-byte body; the envelope check passed) |
| Persistence | Pass | SEGO `PERSISTED e4576a9e... session=673f39109ff8` at 12:21:43.744 |
| ACK_STORED | Pass | SEGO `ACK STORED ... ok=true`; realme `STORED_BY_PEER ... (STORED)` at 12:21:45.188 |

### A3: Restart and duplicate

1. SEGO app force-stopped (`am force-stop`), then relaunched. Process changed. Data not cleared.
2. Both received reports still listed on SEGO after relaunch (`AFTERNET_TEST_SMALL 1` and `AFTERNET_TEST_LARGE`, both "Received from another phone and saved on this phone").
3. SEGO database before the restart: 2 rows (`13eab9ad` and `e4576a9e`). Pull folder `db-interop-sego-prerestart-*`.
4. Reconnect after the restart, new session `81af5f162778` on both sides (realme client reconnected automatically; SEGO outgoing OFF). `heartbeat=true`.
5. Resend of the identical message ID `e4576a9e`: realme dev control "Resend last test report (same ID)", which reads the latest test report from Room.
6. SEGO: `DUPLICATE e4576a9e... already stored, no new record`, then `ACK DUPLICATE_STORED ... ok=true` at 12:26:39.901.
7. Realme: `STORED_BY_PEER e4576a9e... by 91b4f5ce (DUPLICATE_STORED) session=81af5f162778`.
8. SEGO database after the duplicate: still 2 rows, `13eab9ad` and `e4576a9e`, same digests. Pull folder `db-interop-sego-postdup-*`.

## Test B: Realme GATT server, SEGO GATT client

Roles: Realme outgoing OFF (server only). SEGO outgoing ON (initiator). Realme's BLE was stopped and started so that no leftover client link from Test A remained.

| Stage | Realme (server) | SEGO (client) | Result |
|---|---|---|---|
| Connected | `GATT server peer in:ble-addr-0050: connected reason=0 SUCCESS` | `GATT client out:ble-addr-0055: connected reason=0 SUCCESS` | Pass |
| CCCD subscription | `CCC write from in:... enables=true` on `a1f70e03` and `a1f70e04` | CCC writes on `a1f70e03` and `a1f70e04`, both `status=0` | Pass |
| HELLO | Sent, received (290 B) | Sent, received (290 B) | Pass |
| Session | `Link ESTABLISHED ... session=a0f6f69cd621 heartbeat=true` | `Link ESTABLISHED ... session=a0f6f69cd621 heartbeat=true` | Pass |

### B1: Small message, SEGO to Realme

Message `407e8653-9b5f-4f35-8e14-33584d55fbd1`. SEGO sent (`SENT attempt=1`), realme `Received MESSAGE (311 bytes)`, `PERSISTED`, `ACK STORED ... ok=true`. SEGO `STORED_BY_PEER ... (STORED) session=a0f6f69cd621`. Pass.

### B2: Large message, SEGO to Realme

Message `7776da47-0c05-4bef-88f8-b30d555b67e8`. Six frames from SEGO (`Queued 6 frame(s) ... envelope=1222B`). Realme `Received MESSAGE (1190 bytes)`, `PERSISTED`, `ACK STORED ok=true`. SEGO `STORED_BY_PEER (STORED)`. Pass.

### B3: Small message, Realme to SEGO through server-side notifications

This is the path that failed in the earlier itel test (realme as server, MESSAGE via TX notification). Message `89d21991-070d-4d5e-ad88-d5520040fdcb`.

| Stage | Evidence | Result |
|---|---|---|
| Queued and submitted | Realme `Queued 2 frame(s) for MESSAGE on in:...`, `Frame 1/2`, `Frame 2/2 ... started=true` | Pass |
| Notification submission result | Realme `Notification callback ... status=0` for each frame (`onNotificationSent`) | Pass |
| Client reception | SEGO `Notification from peer ... characteristic=a1f70e03 bytes=244`, then `bytes=111` | Pass |
| Reassembly and integrity | SEGO `Received MESSAGE (311 bytes)` | Pass |
| Persistence | SEGO (receiver) `PERSISTED 89d21991... from 2c624cab session=a0f6f69cd621` at 12:37:27.571 | Pass |
| ACK_STORED after commit | SEGO `ACK STORED ... sent ok=true`; realme `Received ACK_NACK (83 bytes)` and `STORED_BY_PEER ... (STORED)` at 12:37:28.983 | Pass |

Note: PERSISTED and ACK STORED are logged on SEGO, the receiver. SENT and STORED_BY_PEER are logged on realme, the sender.

### B4: Large message, Realme to SEGO through server-side notifications

Message `97ad37da-fefb-40d1-8e5f-293ee3f47bf0`. Realme `Queued 6 frame(s)`, six `Frame n/6 MESSAGE` lines, six `Notification callback ... status=0`. SEGO received six notifications (`bytes=244` five times, `bytes=38` once), `Received MESSAGE (1190 bytes)`, `PERSISTED`, `ACK STORED ok=true`. Realme `STORED_BY_PEER ... (STORED)` at 12:38:33.780. Pass.

### Database verification (Test B)

Pulled from both phones after the tests. `dbcount` output in `dbcount-db-interop-sego-testB-*.txt` and `dbcount-db-interop-realme-testB-*.txt`.

| Message ID | SEGO rows | Realme rows | Digest equal on both | Origin |
|---|---|---|---|---|
| `13eab9ad` (A1) | 1 | 1 | yes (`dba6a6ed36a36326`) | Realme |
| `e4576a9e` (A2) | 1 | 1 | yes (`1cd768ffb8efbac9`) | Realme |
| `407e8653` (B1) | 1 | 1 | yes (`d12186587c00e044`) | SEGO |
| `89d21991` (B3) | 1 | 1 | yes (`ce156df157c951ca`) | Realme |
| `97ad37da` (B4) | 1 | 1 | yes (`1350c86fe49b1268`) | Realme |
| `7776da47` (B2) | 1 | 1 | yes (`f901b49828591fea`) | SEGO |

SEGO total rows: 6. Realme total rows: 15 (its own history plus the received copies).

## The eight stages, per direction

Each test above is recorded per stage. A stage is marked only when its log line or database row is shown.

| Stage | Test A small (realme to SEGO) | Test A large | Test B small (SEGO to realme) | Test B large | Test B3 (realme to SEGO, server notify) | Test B4 (realme to SEGO, server notify, large) |
|---|---|---|---|---|---|---|
| 1. Advertising started | Pass | Pass | Pass | Pass | Pass | Pass |
| 2. Peer discovered | Pass | Pass | Pass | Pass | Pass | Pass |
| 3. GATT connected | Pass | Pass | Pass | Pass | Pass | Pass |
| 4. HELLO negotiated | Pass | Pass | Pass | Pass | Pass | Pass |
| 5. MESSAGE transmitted | Pass | Pass | Pass | Pass | Pass | Pass |
| 6. MESSAGE validated | Pass | Pass | Pass | Pass | Pass | Pass |
| 7. MESSAGE persisted | Pass | Pass | Pass | Pass | Pass | Pass |
| 8. ACK_STORED received | Pass | Pass | Pass | Pass | Pass | Pass |

Test A restart and duplicate (A3): duplicate `ACK DUPLICATE_STORED` received on realme; row count unchanged at 2.

## Observations and open items

1. Heartbeat exchange was active on both links (PING/PONG). Not used as evidence of MESSAGE success.
2. A duplicate incoming connection from realme's address `ble-addr-0055` was logged on SEGO at 12:34:05.825 and ignored (`Duplicate incoming connection ... ignored; a link already exists`). It arrived within 14 ms of SEGO's own client connection to the same address. I have not explained it. Realme outgoing was OFF at that point. The realme side of the same instant was not checked.
3. The earlier realme-server to itel-client MESSAGE failure (20:55, 2026-11-14) was not reproduced on this pair. Its root cause is still unknown. This pair had the same MTU (517 negotiated) on the server link. The difference is not identified.
4. Realme's stale `DISCONNECTED` history entry (`reason: transport stopped`) appears correctly in the link list after Stop BLE.
5. The SEGO scanner start is evidenced by `Scanner initialized` (logged after `startScan`), and by SEGO receiving realme advertisements. No `onScanFailed` callback was logged.

## Not tested on this pair

- Interrupted transfer (cut after a fragment), commit failure, lost ACK, conflicting duplicate. These were tested on the realme-itel pair only.
- Heartbeat stale detection on either phone with this pair.
- Background operation, screen-off, Bluetooth off during a session, and battery-optimised behaviour.
- Multi-hop routing (not started, as required).
- The itel A50C on this pair (not attached in this run).
- Samsung Galaxy A21s (not available).

## Evidence in this folder

- `key-events-realme.txt`, `key-events-sego.txt`: filtered logcat (BLE, delivery and persistence lines) from the run.
- `dbcount-db-interop-realme-testB-*.txt`, `dbcount-db-interop-sego-testB-*.txt`: row counts and digests after Test B.
- `realme-final-screen.png`, `sego-final-screen.png`: final screens after the run.
- `realme-launch-before-test.png`, `sego-launch-before-permission.png`: screens before the permission grant and before the test.
- Raw logs, Room database copies and the APK copy are in `C:\Users\DELL\afternet-device-test\interop\` and `...\apk\`.

Logcat note: the continuous capture for SEGO and realme started during Test B. Test A lines come from the logcat buffer and may be partial. Test A's stage evidence in this README is from the logs read during the run.
