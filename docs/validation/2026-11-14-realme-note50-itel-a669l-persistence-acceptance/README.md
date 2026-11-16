# Persistence and ACK_STORED acceptance: Realme Note 50 to itel A50C (2026-11-14)

Status: partial. Passed: (a) first durable delivery, (b) persistence after receiver restart, (c) same-ID resend, (d) 900-byte durable transfer. Not validated: (e) interrupted transfer. Not run: (f) commit failure, (g) lost ACK, (h) conflicting content.

This record is physical-device evidence only. Automated JVM checks are not counted here.

## Build and devices

- Debug APK SHA-256 `897EEAB4945FABD2FCC5C27D8BFAC053F2BD0852AAF358D2F16CE78B35B60B62`. It includes the duplicate incoming-connection guard described below. Installed with `install -r` on both phones. App data was kept.
- Sender: Realme Note 50, serial `<realme-note50-serial>`, device ID `2c624cab`.
- Receiver: itel A50C, serial `<itel-a50c-serial>`, device ID `37f85c7a`.
- Phone clocks differ by about 20 seconds. Timestamps across phones are approximate. Times below are each phone's own clock unless stated.

## Sessions observed

| Session | Link | Used for |
|---|---|---|
| `059b75d8b0d0` | realme client to itel server | Test (a), message `83da0206` |
| `c5ea342b5816` | itel client to realme server | Attempted sends of `1323ff24`, not received (see finding 2) |
| `87e25e2b22e4` | itel client to realme server | Link only, no test |
| `83cd6aa11228` | realme client to itel server | Tests (c), (d), (e) attempt |

Sessions matched on both phones at each link.

## Results

| Test | Result | Evidence |
|---|---|---|
| (a) First small durable delivery | Pass | Message `83da0206-9fa0-493d-92f5-c9a50b481856`. Itel `PERSISTED` at 19:52:25.202, then `ACK STORED ... ok=true` at 19:52:25.212. Realme `STORED_BY_PEER ... (STORED)` at 19:52:47.673, attempts=1. Receiver history screenshot: `itel-receiver-history-small.png`. |
| (b) Receiver force-stop and relaunch | Pass | Itel DB before the restart (`db-itel-195401`) and after relaunch (`db-itel-restart`) have the same SHA-256. One row, same digest. Raw files are in `afternet-device-test/evidence-persist-20261114-202942/`. |
| (c) Same message ID resent | Pass | Message `1323ff24-6f97-4d12-9e1a-e6839a4c6adc` stored first (realme `STORED_BY_PEER` at 21:01:14.836, session `83cd6aa11228`). Then "Resend last test report (same ID)". Itel: `DUPLICATE ... already stored, no new record`, then `ACK DUPLICATE_STORED ... ok=true`. Realme: `STORED_BY_PEER ... (DUPLICATE_STORED)` at 21:02:22.093. DB rows before resend: 2. After resend: 2. Digest of `1323ff24` unchanged (`eab9fd4a3899...`). |
| (d) 900-byte report | Pass | Message `6f24dc3b-4944-49ac-bd84-d429311dc418`. Realme sent 6 frames at MTU 517 negotiated, frame size 247. Itel `Received MESSAGE (1190 bytes)`, `PERSISTED`, `ACK STORED ... ok=true`. Realme `STORED_BY_PEER ... attempts=1`. DB row with `bytes=900`. |
| (e) Interrupted transfer and retry | Not validated | Itel Bluetooth was disabled about 0.9 s after the send was tapped. The 900-byte message `f353d077` had already completed and been stored at 21:04:02.307, so no transfer was interrupted. The disconnect did produce the expected cleanup: realme logged `disconnected reason=19 REMOTE_TERMINATED` and `Closing out:... state=ESTABLISHED`. Retry after a real mid-transfer drop is still unverified. |
| (f) Database commit failure | Not run | |
| (g) Lost ACK after commit | Not run | |
| (h) Different content with an existing ID | Not run | No device control creates a same-ID, different-content message. |

Itel DB at the end (`dbquery-db-itel-final.txt`): 4 rows: `83da0206` (small), `1323ff24` (small), `6f24dc3b` (900 bytes), `f353d077` (900 bytes). Realme DB: the same four reports, each with `peer_delivery` = `STORED_BY_PEER` for peer `37f85c7a`.

## Code change in this round

- `NativeBleTransport.kt`, server callback `onConnectionStateChange`: an incoming connection from an address that already has a link is ignored. It does not create a second link and does not call `cancelConnection`. Reason: an earlier duplicate incoming link timed out and was closed with `cancelConnection` at 19:53:16. The realme's ESTABLISHED client link `out:4D:77` then produced no disconnect callback and stayed ESTABLISHED. This is correlation from one case, not proof of cause.

## Findings not fixed

1. Stale ESTABLISHED state (not fixed). At 20:56:08 itel closed its client link `out:6B:29` with `closeGatt=true`. Realme never logged a disconnect for its server-side link `in:74:EC`, and its diagnostics screen kept showing `ESTABLISHED Â· incoming`. An explicit Stop BLE on realme cleared it. The app has no liveness check, so a link that goes silent without a callback stays ESTABLISHED. A fix needs a keepalive or idle timeout, which changes the protocol. Not implemented; needs approval.
2. Server-to-client notifications not received (not diagnosed). In the itel-client, realme-server roles (20:55 to 21:01), realme sent MESSAGE frames as notifications and logged `Notification callback ... status=0`. Itel logged no received frames, and the link showed ESTABLISHED on both sides. Test runs were moved back to realme as client, the path verified earlier in this session.
3. Rotating BLE addresses. Both phones advertise under changing addresses (for example itel `74:EC`, `64:D2`, `79:82`, `61:CD`, `5E:3D`). The outgoing guard checks the address, not the peer identity. While one link was ESTABLISHED, realme still started client connections to other addresses. Those timed out (`Handshake timed out`), and some produced duplicate incoming connections. Single-initiator roles prevent this for the tests. The guard needs a peer-level check.
4. Resend target lives only in memory. After the app restarts, "Resend last test report" shows "no test report yet". Test (c) therefore created a new report first, delivered it, and then resent its ID.
5. Report list label. A report with `STORED_BY_PEER` in the DB still shows "Saved on this phone. Not yet sent to any other phone." on the realme list. The per-peer state is not shown in the list.
6. Itel Bluetooth turned off three times during the session (`settings get global bluetooth_on` returned 0). After `svc bluetooth enable`, the app kept showing "Bluetooth is turned off" until it was force-stopped and relaunched.
7. The realme screen was locked, which blocked UI automation until it was unlocked by hand.

## Evidence files in this folder

- `key-events-realme.txt`, `key-events-itel.txt`: filtered logcat lines (link lifecycle, PERSISTED, ACK, DUPLICATE, STORED_BY_PEER, disconnects).
- `dbquery-db-itel-final.txt`, `dbquery-db-realme-final.txt`: schema, rows, copy state and per-peer delivery state, from the final pull.
- `itel-receiver-history-small.png`, `itel-diagnostics-0753.png`, `realme-diagnostics-0754.png`.

Full raw logs are in `C:\Users\DELL\afternet-device-test\` (`continuous-itel.txt`, `continuous-realme.txt`, still being appended). They are not copied here because they are about 19 MB. Hashes for the preserved pre-restart evidence are in `afternet-device-test/evidence-persist-20261114-202942/SHA256SUMS.txt`.

## Not claimed

- Full production reliability. Multi-hop routing has not been started.
- Tests (e) through (h) as passing.
