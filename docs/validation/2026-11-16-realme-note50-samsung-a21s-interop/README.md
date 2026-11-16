# Interoperability: Realme Note 50 and Samsung Galaxy A21s (2026-11-16)

Scope: one device pair, both GATT role configurations, direct durable messages (small and 900-byte), ACK_STORED, one restart and one duplicate resend. No multi-hop routing. No failure injection, no background operation, no Bluetooth-off-during-session tests on this pair.

This is a pair-level result. It does not establish universal Android compatibility.

## Devices

| Role | Serial | Manufacturer / brand | Model (`ro.product.model`) | Device name | Android | SDK | Build fingerprint | AFTERNET device ID |
|---|---|---|---|---|---|---|---|---|
| Realme | `<realme-note50-serial>` | realme | RMX3834 | RE5C9F | 15 | 35 | `realme/RMX3834/RE5C9F:15/AP3A.240905.015.A2/T.R4T2.1789398476:user/release-keys` | `2c624cab` |
| Samsung | `<samsung-a21s-serial>` | samsung | SM-A217F | a21s | 12 | 31 | `samsung/a21snnxx/a21s:12/SP1A.210812.016/A217FXXSCDXE2:user/release-keys` | `2a5efc55` |

Both: arm64-v8a. Bluetooth LE hardware feature present (`android.hardware.bluetooth_le`). The Samsung was not AFTERNET-installed before (fresh install). The Realme had existing AFTERNET data, kept.

## Build

- Source: working tree under `android-app/` and `protocol/`, untracked in git (HEAD `0275eb6 Initial commit`). Rebuilt on 2026-11-16 from the current tree.
- Debug APK SHA-256: `31BFF51A5D1DB130E5BEB375A78BF05B791DCFDAD1306666D28A5B1F07C9994F`. Same hash as the 2026-11-16 Realme-SEGO build.
- `adb -s <serial> install -r` on both phones. Installed APK pulled with `pm path` and hashed on each phone: match on both.

## Phase 3: network and screen state

| Item | Before test | During test | After test (restored) |
|---|---|---|---|
| Realme Wi-Fi | ON | OFF (`svc wifi disable`, dumpsys "Wi-Fi is disabled") | ON |
| Realme mobile data | ON | OFF (`mDataConnectionState=0`) | ON (`mDataConnectionState=2`) |
| Realme Bluetooth | ON | ON | ON |
| Samsung Wi-Fi | ON | OFF | ON |
| Samsung mobile data | OFF | OFF | OFF |
| Samsung Bluetooth | OFF | turned ON for the test | OFF |

Screens kept awake while charging (`svc power stayon usb`), reset to off afterward. Keyguard not showing in either phone during the test.

## Runtime Bluetooth capability (from the app's diagnostics screen and startup logs)

| Item | Realme (Android 15) | Samsung (Android 12) |
|---|---|---|
| Bluetooth LE hardware | yes | yes |
| Bluetooth turned on | yes | yes |
| Can scan | yes | no before the permission, yes after |
| Can advertise | yes | yes |
| GATT server role | yes | yes |
| GATT client role | yes | yes |
| Permissions granted | yes | no before, yes after |
| Native BLE transport | available, advertising, scanning | available, advertising, scanning |

Samsung permission: the app's "Grant Bluetooth permissions" button, then the Android dialog "Allow AFTERNET to find, connect to and determine the relative position of nearby devices?" tapped Allow. No `pm grant`.

Startup logs (both phones): `GATT server initialized: AFTERNET service registered`, `Scanner initialized: filtering on AFTERNET service UUID`, `Advertiser initialized: started, service UUID only` (logged from the advertiser's success callback).

## Phase 1 step 1: environment check

- Only the Realme and Samsung were attached and used. SEGO (device ID `91b4f5ce`) and the itel were not present.
- `91b4f5ce` appears zero times in the Test A and Test B logs on either phone. Only `2a5efc55` (Samsung) and `2c624cab` (Realme) completed ESTABLISHED links in these runs.
- Unexpected advertisers: the Realme changes its advertising address often. Samsung's scanner logged several addresses over the session (for example `ble-addr-0039` until 14:19:35, `ble-addr-0040` until 14:23:05, and `ble-addr-0041` from 14:23:40). Two addresses (`ble-addr-0044` and `ble-addr-0043`) appeared on Samsung after 14:31. The address `ble-addr-0048` was later proven to be the Realme: a link to it on Samsung carried peer `2c624cab` (Realme) and session `92e33a02bdd1`, matching the Realme side.
- Scanner stall on the Realme: from about 14:14 until 14:31 the Realme logged no advertisement at all, while the Samsung logged the Realme's advertisements. Restarting the Realme's app did not help. A Bluetooth power-cycle on the Realme only (`svc bluetooth disable` then `enable`) restored scanning. Not root-caused.
- The 2026-11-16 logs were cleared before Test A and again before Test B. Test A logs were saved to `raw-logs/testA-*` before clearing.

## Phase 4: Test A, Realme GATT client, Samsung GATT server

Roles: Realme outgoing ON (initiator). Samsung outgoing OFF (server only).

Session `278353da0cc9`. Realme: `Link ESTABLISHED: out:ble-addr-0035, ... peer 2a5efc55, session=278353da0cc9, heartbeat=true`. Samsung: `Link ESTABLISHED: in:ble-addr-0042, ... peer 2c624cab, session=278353da0cc9, heartbeat=true`.

| Stage | Realme (client) | Samsung (server) | Result |
|---|---|---|---|
| Advertising started | Advertiser initialized | Advertiser initialized | Pass |
| Peer discovered | `advertisement seen: ble-addr-0035` (Samsung) | `advertisement seen` for Realme | Pass |
| GATT connected | `GATT client out:53:D5...: connected reason=0` | `GATT server peer in:50:9A...: connected reason=0` | Pass |
| Service and characteristic discovery | `services discovered status=0 afternetService=true tx=true control=true rx=true` | (server) | Pass |
| CCCD subscription | CCC writes on `a1f70e03` (TX) and `a1f70e04` (CONTROL), `status=0` | `CCC write from in:50:9A... enables=true` on both | Pass |
| HELLO and protocol negotiation | Received HELLO (290 B), `protocol v1` | Received HELLO, `protocol v1` | Pass |
| Session ID match | `278353da0cc9` | `278353da0cc9` | Pass |

### A1: small message

Message `d99f3cb7-cc83-46e1-b820-518d02273a9e`, 21-byte description, created on the Realme with the production report path. Two frames at MTU 517 (frame payload 247).

| Stage | Result | Evidence |
|---|---|---|
| 5. MESSAGE transmitted | Pass | Realme `Queued 2 frame(s) for MESSAGE`, `SENT ... attempt=1` at 14:38:08.426 |
| 6. MESSAGE validated | Pass | Samsung `Received MESSAGE (311 bytes)` at 14:38:10.728 |
| 7. MESSAGE persisted | Pass | Samsung `PERSISTED d99f3cb7... from 2c624cab session=278353da0cc9` at 14:38:10.751 |
| 8. ACK_STORED sent after commit | Pass | Samsung `ACK STORED ... sent to 2c624cab ok=true` at 14:38:10.758 |
| 8. ACK_STORED received | Pass | Realme `Received ACK_NACK (83 bytes)`, `STORED_BY_PEER ... by 2a5efc55 (STORED)` at 14:38:08.432 |

### A2: 900-byte fragmented message

Message `60c2dd0f-6dd8-4fd1-9680-ccf9ad95a40a`. Realme `Queued 6 frame(s) ... envelope=1222B`, six frames: five of 244 bytes and one of 38 bytes. Samsung `Received MESSAGE (1190 bytes)` (reassembled body), `PERSISTED` at 14:39:30.542, `ACK STORED ok=true` at 14:39:30.550. Realme `STORED_BY_PEER ... (STORED)` at 14:39:28.220.

Note: in Test A's first link, the Realme also pushed older Realme-origin reports to the Samsung. These were accepted and acknowledged (for example `97ad37da-fefb-40d1-8e5f-293ee3f47bf0` 900 bytes, `ACK STORED` at 14:30:59). This is the expected behaviour for a newly established peer. Those extra rows are part of the Samsung DB, not part of the A1 or A2 counts.

## Phase 5: Test B, Samsung GATT client, Realme GATT server

Roles: Samsung outgoing ON (initiator). Realme outgoing OFF (server only). Realme BLE was stopped and restarted so no Test A link remained.

Session `102acb0251df`. Samsung: `Link ESTABLISHED: out:ble-addr-0047, ... peer 2c624cab, session=102acb0251df, heartbeat=true`. Realme: `Link ESTABLISHED: in:ble-addr-0036, ... peer 2a5efc55, session=102acb0251df, heartbeat=true`.

| Stage | Samsung (client) | Realme (server) | Result |
|---|---|---|---|
| GATT connected | `GATT client out:7B:BE...: connected` | `GATT server peer in:66:1C...: connected` | Pass |
| CCCD subscription | CCC writes on TX and CONTROL, `status=0` | `CCC write from in:66:1C... enables=true` on both | Pass |
| HELLO | Sent and received | Sent and received | Pass |

Realme logged `Duplicate incoming connection from 7B:BE...` on Samsung's server side at the same instant as Samsung's own client connected (same pattern as earlier realme-SEGO runs). Ignored, link not cancelled.

### B1: small message, Samsung to Realme (client writes)

Message `29670b53-db81-4149-bf56-7544dc994cdb`. Samsung `Queued 2 frame(s)`, `SENT attempt=1`. Realme `Received MESSAGE (311 bytes)` at 14:51:01.204, `PERSISTED ... from 2a5efc55` at 14:51:01.217, `ACK STORED ok=true` at 14:51:01.221. Samsung `STORED_BY_PEER ... by 2c624cab (STORED)` at 14:51:03.655.

### B2: 900-byte message, Samsung to Realme (client writes)

Message `7c2bc1c4-5733-4228-ad74-9006546c6d3c`. Samsung `Queued 6 frame(s)`, envelope 1222 bytes. Realme `Received MESSAGE (1190 bytes)` at 14:52:18.153, `PERSISTED` at 14:52:18.166, `ACK STORED ok=true` at 14:52:18.169. Samsung `STORED_BY_PEER (STORED)` at 14:52:20.566.

### B3: small message, Realme to Samsung (server TX notifications)

This is the path that failed on the earlier realme-itel pair. Message `b9fc1441-91a4-4ee3-8601-2f7a7909d04f`.

| Stage | Evidence | Result |
|---|---|---|
| Submitted | Realme `Queued 2 frame(s) for MESSAGE on in:66:1C...`, `Frame 1/2`, `Frame 2/2 ... started=true` | Pass |
| Notification submission result | Realme `Notification callback ... status=0` for each frame (`onNotificationSent`) | Pass |
| Client reception | Samsung `Notification from peer ... characteristic=a1f70e03 bytes=244`, then `bytes=111` | Pass |
| Reassembly and integrity | Samsung `Received MESSAGE (311 bytes)` at 14:53:52.305 | Pass |
| Persistence | Samsung `PERSISTED b9fc1441... from 2c624cab` at 14:53:52.332 | Pass |
| ACK_STORED sent after commit | Samsung `ACK STORED ... ok=true` at 14:53:52.438 | Pass |
| ACK_STORED received | Realme `Received ACK_NACK (83 bytes)`, `STORED_BY_PEER ... by 2a5efc55 (STORED)` at 14:53:50.006 | Pass |

### B4: 900-byte message, Realme to Samsung (server TX notifications)

Message `2e750675-848f-4341-9ed5-785b2061f805`. Realme six `Frame n/6 MESSAGE ... started=true` lines and six `Notification callback ... status=0`. Samsung notifications: `bytes=244` five times and `bytes=38` once on `a1f70e03`. Samsung `Received MESSAGE (1190 bytes)`, `PERSISTED` at 14:55:58.646, `ACK STORED ok=true` at 14:55:58.706. Realme `STORED_BY_PEER ... (STORED)` at 14:55:56.317.

## Duplicate handling observed during Test B

Samsung created a second client link to the Realme under a rotated address (`ble-addr-0045`) at 14:54:25. HELLO identified the same device ID `2c624cab`. The duplicate-resolution rule kept `7B:BE...` and closed `6A:6E...` with `duplicate link to the same device; not preferred`. No `cancelConnection` was called on the kept link. This is identity-based resolution (HELLO device ID), not address-based.

## Step 4: restart and duplicate check

1. Samsung DB before the restart: 12 rows. Pull `db-samsung-prerestart-145747`.
2. Samsung app force-stopped (`am force-stop`) and relaunched. Reports still listed ("Received from another phone and saved on this phone"). Data not cleared.
3. Samsung BLE started again. Outgoing default ON (Samsung remained the initiator). Session `b724ceb0ac9a` on both sides.
4. Realme "Resend last test report (same ID)" was pressed while the link was down. Realme logged `resending 2e750675 with the same ID`, but no ESTABLISHED link existed at that moment, so nothing was sent. This is not a duplicate result.
5. After a new link (session `92e33a02bdd1`, Samsung `out:ble-addr-0048`, Realme `in:ble-addr-0037`, both sides matched): resend of `2e750675`. Realme `SENT ... session=92e33a02bdd1 attempt=1`. Samsung `DUPLICATE ... already stored, no new record` and `ACK DUPLICATE_STORED ok=true` at 15:07:59.897. Realme `STORED_BY_PEER ... (DUPLICATE_STORED)` at 15:07:57.609.
6. Samsung DB after the duplicate: 12 rows. Digests equal to the pre-restart snapshot (`2e750675` digest `654facc88d7fadca`). Pull `db-samsung-postdup-150915`.

## Database evidence

Row counts and digests from the Samsung Room database, `dbcount` output saved next to this README:

| Snapshot | Total rows | Notes |
|---|---|---|
| `dbcount-db-samsung-testA-144131.txt` | see file | After Test A |
| `dbcount-db-samsung-prerestart-145747.txt` | 12 | Before restart, after Test B |
| `dbcount-db-samsung-postdup-150915.txt` | 12 | After restart and duplicate resend |

Each Test message ID exactly one row on Samsung. Sender digests on the Realme match the Samsung digests for the same IDs (checked for every Test A and Test B ID at the end of Test B).

## Eight stages, per test

| Stage | Test A small | Test A 900 B | Test B1 | Test B2 | Test B3 (notify) | Test B4 (notify) |
|---|---|---|---|---|---|---|
| 1. Advertising started | Pass | Pass | Pass | Pass | Pass | Pass |
| 2. Peer discovered | Pass | Pass | Pass | Pass | Pass | Pass |
| 3. GATT connected | Pass | Pass | Pass | Pass | Pass | Pass |
| 4. HELLO negotiated | Pass | Pass | Pass | Pass | Pass | Pass |
| 5. MESSAGE transmitted | Pass | Pass | Pass | Pass | Pass | Pass |
| 6. MESSAGE validated | Pass | Pass | Pass | Pass | Pass | Pass |
| 7. MESSAGE persisted | Pass | Pass | Pass | Pass | Pass | Pass |
| 8. ACK_STORED received | Pass | Pass | Pass | Pass | Pass | Pass |

Restart and duplicate: duplicate `DUPLICATE_STORED` received on the Realme; row count unchanged at 12.

## Observations and open items

1. **Link churn with rotating addresses.** After the test, the Samsung kept reconnecting to the Realme under changing advertising addresses (`6A:6E`, `51:27`, and others). Many ESTABLISHED links to the same device ID (`2c624cab`) were created and then closed by duplicate resolution, roughly every one to two minutes. The outgoing guard checks the Bluetooth address, not the peer identity, so it cannot prevent this before HELLO. This is a stability issue for the product. Not fixed; no networking change was made for this test.
2. **Stalled client handshakes.** Samsung's client to `6A:6E` timed out at 30 seconds (`handshake timed out after 30 s`) at 14:49, and a client to `51:27` failed service discovery (`afternetService=false`) at 15:00. Both were closed and cleaned up.
3. **Realme scanner stall** (see Step 1). Recovered only with a Bluetooth power-cycle on the Realme.
4. **Pumped older reports.** On each new peer link, the Realme sends its eligible older local reports too. The Samsung DB therefore holds more than the test IDs. Intended behaviour, not a bug, but it increases traffic on each reconnect.
5. **Resend control with no link** sent nothing. The UI does not say so. Logged only as `resending ...` in dev-test logs.

## Failed or untested

- Interrupted transfer (cut after a fragment), commit failure, lost ACK, and conflicting duplicate on this pair: not run.
- Heartbeat stale detection on this pair: not run.
- Background operation, screen off, Bluetooth off during a session: not run.
- Samsung app restart while a message is in flight: not run.
- Multi-hop routing: not started.
- SEGO and itel: not used in this run.

## Evidence in this folder

- `final-realme.png`, `final-samsung.png`: final screens.
- `key-events-realme.txt`, `key-events-samsung.txt`: filtered logcat lines (BLE, delivery, persistence), Test A lines prefixed `TEST-A` and Test B lines prefixed `TEST-B`.
- `dbcount-*.txt`: Samsung database row counts and digests per snapshot.
- Raw logcat (`testA-*`, `testB-*`) and database copies: `C:\Users\DELL\afternet-device-test\samsung-interop\` and `...\db-samsung-*`.
- APK SHA-256 is recorded above. The APK file itself is kept at `C:\Users\DELL\afternet-device-test\samsung-interop\afternet-debug-31BFF51A.apk`, not in the repository.
