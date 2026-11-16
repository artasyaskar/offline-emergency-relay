# Reliability hardening and acceptance tests (f), (g), (e), (h): 2026-11-14

Devices: Realme Note 50 (serial `<realme-note50-serial>`, device ID `2c624cab`) and itel A50C (serial `<itel-a50c-serial>`, device ID `37f85c7a`). The Realme is the GATT client and initiator. The itel is the GATT server and receiver. Outgoing links on the itel were off in every run here.

This is physical-device evidence. A result is marked pass only when logcat or a database query shows it.

## Builds

| APK SHA-256 | Used for |
|---|---|
| `A99CF37DBC0EF9D687A1D66CA4A0410CAEB4DC0E1CA821FCCA96CB1F131368F8` | Heartbeat, state model, fault switches. First run showed the immediate-probe bug. |
| `6D369278BE25CC8C628BD02F75CC3D2B3A04D0D983D175D9B2C9FD0206C5A92F` | Immediate second probe fix. Heartbeat stale-link test and Bluetooth auto-restart test. |
| `31BFF51A5D1DB130E5BEB375A78BF05B791DCFDAD1306666D28A5B1F07C9994F` | Final. Peer-established fix in `AfternetApplication`. Tests (f) second run, (g), (e), (h). |

Tests (a) to (d) from the earlier round were run on an older build. They have not been re-run on the final build.

## Results

| Item | Result | Evidence |
|---|---|---|
| Accurate link states and timestamps | Pass (log level) | Close reasons appear in logcat (`reason="heartbeat: 2 probes unanswered (suspected stale)"`, `reason="dev fault: cut after fragment 2 of 6"`, `reason="Bluetooth turned off"`). Link list keeps DISCONNECTED entries with reason and time. No UI screenshot of that row was taken. |
| Heartbeat, normal exchange | Pass | Realme PING, PONG rtt 68 ms and 111 ms. Itel server-side PING, PONG rtt 60 ms and 144 ms, sent by notification on CONTROL. Both sides show `heartbeat=true` in the HELLO. |
| Heartbeat, stale detection (realme client side) | Pass | itel `suppressPong` on. Realme: PING at 22:08:38, missed 1 at 22:08:48, second PING sent immediately, missed 2 at 22:08:58, link closed with the heartbeat reason. Auto-reconnect 5 s later (new session `4971a33d5bed`). Repeated at 22:10. |
| Notification path, CONTROL | Pass | Itel server notifications on CONTROL delivered PONG frames to the realme. ACK_NACK over CONTROL worked in every test below. |
| Notification path, MESSAGE from the server side (TX) | Not re-tested | The 20:55 failure (realme server, itel client) is still unexplained. New logs are in place (CCC writes, subscription state, client notification reception, refused notify when not subscribed). Not exercised. |
| Duplicate and identity handling | Partly tested | Duplicate incoming links are ignored and logged. HELLO-based device ID resolution exists but no test forced a HELLO-level duplicate. Rotating Bluetooth addresses are visible in logs. |
| Bluetooth off and auto-restart (E3) | Pass | Itel adapter off, then `svc bluetooth enable`. Log: `Bluetooth turned on (wantedRunning=true)`, then advertiser and scanner restarted with no manual Start BLE. Diagnostics showed `Available: yes`. Cause of the spontaneous Bluetooth-off events is still unknown (seen at 21:48, 22:03). |
| Resend target after process restart (E2) | Pass | Realme app was killed by install at 22:15:53. Resend at 22:20:34 selected the newest test report from Room and sent it (`SENT c76e392f ... attempt=1`). |
| Delivery label from Room (E1) | Pass (UI text) | Report list text read from the UI: `Stored on 1 nearby phone(s). Not yet confirmed to any responder.` Screenshot not taken. |
| (f) Database commit failure | Pass (final build, `c76e392f`) | Itel: `Persistence failed ... rolled back, no ACK STORED`, then `NACK STORAGE_FAILED` sent. Realme: `QUEUED_FOR_TRANSFER`, no automatic retry (22:19:18 to 22:20:34). Resend at 22:20:34: itel `PERSISTED` (not DUPLICATE, so the failed attempt left no row), `ACK STORED`. Realme `STORED_BY_PEER`, attempts=1. Itel DB: 1 row for `c76e392f`. |
| (g) Lost ACK after commit | Pass (final build, `9eba962a`) | Itel `PERSISTED` at 22:21:05, `TEST: ACK STORED ... dropped on purpose`. Realme: no ACK, timeout at 22:21:38, `retry in 2000 ms`, `SENT attempt=2` at 22:21:40. Itel: `DUPLICATE ... no new record`, `ACK DUPLICATE_STORED ok=true`. Realme `STORED_BY_PEER` (DUPLICATE_STORED), attempts=2. Itel DB: 1 row, digest `6d5180fbf476d9e5` on both phones. |
| (e) Interrupted transfer | Pass (final build, `182f19d6`) | Cut after fragment 2 of 6 (`dev fault: cut after fragment 2 of 6`). Itel saw the link close with no MESSAGE, PERSISTED, or ACK for the partial transfer. Realme queued it. Reconnect on new session `4c4565a7937a`, full 1190-byte envelope received, `PERSISTED`, `ACK STORED`. Realme `STORED_BY_PEER`, attempts=1. Itel DB: 1 row, 900-byte content. |
| (h) Conflicting duplicate | Pass (final build, `182f19d6`) | Same ID, different content. Itel: `CONFLICT ... not merged`, `NACK CONFLICTING_DUPLICATE`. Realme: `NACK CONFLICTING_DUPLICATE ... ignored: already STORED_BY_PEER`. Itel row digest `10ffd80d09b60ccf` matches the sender's stored digest. No new row. |

## Database counts on the itel after all tests

Pulled at the end of the run (`dbcount` output in `itel-final-counts.txt`). Eight message IDs, each exactly once:

`83da0206`, `1323ff24`, `6f24dc3b` (900 bytes), `f353d077` (900 bytes), `174374ab`, `c76e392f`, `9eba962a`, `182f19d6` (900 bytes).

Realme `peer_delivery`: all eight are `STORED_BY_PEER`. Attempts: `174374ab`=2 (see caveat 1), `9eba962a`=2, others 1.

## Caveats

1. `174374ab` went through an automatic retry caused by a bug in the earlier build. `AfternetApplication` pushed pending reports on every link-state emission, not only on a new ESTABLISHED transition. Fixed in the final build. The `174374ab` run is not a clean (f) run. The clean (f) run is `c76e392f`.
2. Heartbeat stale detection was tested only on the Realme client side. The server-side (itel) detection path was not exercised.
3. The itel's Bluetooth turned off on its own at 21:48:39 and 22:03:27. Cause unknown. Recovery works (see E3).
4. After a one-shot fault fires, the diagnostics label still reads "on" until the user toggles it. The fault itself is cleared. This is a UI state mismatch and is not fixed.
5. The heartbeat runs only while the transport is started in the app process. Background behavior is not implemented.
6. Transfer and ACK timing uses two clocks. The phones differ by about 20 seconds, so timestamps across phones are approximate. Order within one phone is exact.

## Files in this folder

- `key-events-realme-sender.txt`: filtered logcat, realme (sender), since the last `logcat -c` at 22:16.
- `key-events-itel-receiver.txt`: filtered logcat, itel (receiver), same window.
- `itel-final-counts.txt`: database row counts and digests, itel.
- Raw logs and database copies are in `C:\Users\DELL\afternet-device-test\`.

## Not claimed

- Full production reliability. Background behavior, multi-hop routing and Samsung or SEGO testing are not covered here.
- A fix for the MESSAGE notification failure from the server side.
