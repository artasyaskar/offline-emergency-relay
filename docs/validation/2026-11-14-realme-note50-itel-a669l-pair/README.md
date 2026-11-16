# Validation record: realme Note 50 (RMX3834) and itel A669L, two-phone BLE test, 2026-11-14

**Scope:** BLE discovery, GATT connection, HELLO exchange and protocol version negotiation between two different manufacturers, with the same AFTERNET debug APK on both phones.
**Not in scope:** message transfer and ACK. The current build has no UI path that sends MESSAGE frames, and routing is not built. Nothing here shows a report reaching another phone.

## Test setup

| Item | Realme | itel |
|---|---|---|
| Model (adb) | RMX3834 (Note 50), device RE5C9F | A669L-OP-F1 (marketed as itel A50C), device itel-A669L |
| Android | 15 (SDK 35) | 14 (SDK 34), Go edition (`UGo` build) |
| adb serial | <realme-note50-serial> | <itel-a50c-serial> |
| Device ID shown in app | 2c624cab | 37f85c7a |
| Connection to laptop | USB data cable | USB data cable |
| Wi-Fi / mobile data | Off | Off |
| Bluetooth | On | On |
| APK | `app-debug.apk`, SHA-256 `FE401D290127310DF2103AD7F958E4E44DA5926BFB0DDC41671C52D87C698B7E` (same file on both phones) | same |
| Distance | Same room, phones close together (not measured) | same |

## Results

| # | Check | Realme | itel | Evidence |
|---|---|---|---|---|
| 1 | Both phones detected by adb as `device` | Pass | Pass | `adb devices -l` |
| 2 | Same APK installed | Pass | Pass | `install -r` Success on both |
| 3 | Bluetooth LE capability and permissions | Pass | Pass | Capability log line on both: all `can*=true`, `missingPermissions=[]` |
| 4 | GATT server and advertiser start | Pass | Pass | `GATT server initialized`, `Advertiser initialized` on both |
| 5 | Scanner start | Pass | Pass | `Scanner initialized` on both. An itel scan start failed once (see issue 2). |
| 6 | Discovery: each phone sees the other's AFTERNET advertisement | Pass | Pass | `AFTERNET advertisement seen` on both (clean run: itel saw realme at -50 to -55 dBm, realme saw itel at -57 to -58 dBm) |
| 7 | GATT connection, itel as central to realme | Pass | Pass | Realme: `GATT server peer ... status=0 newState=2`. Itel: `GATT client out: status=0 newState=2` |
| 8 | MTU negotiation (itel as central) | Pass | Pass | Itel: `MTU callback mtu=517 status=0` |
| 9 | Service discovery on the AFTERNET service | Pass | Pass | Itel: `services discovered status=0 afternetService=true tx=true control=true rx=true` |
| 10 | HELLO exchange, itel to realme | Pass | Pass | Realme: `Received HELLO (226 bytes)`. Itel: `Sending HELLO`, `HELLO send ... ok=true` |
| 11 | HELLO exchange, realme to itel | Pass | Pass | Itel: `Received HELLO (226 bytes) on out`. Realme: `subscribed to CONTROL`, `HELLO send ... ok=true` |
| 12 | Protocol version negotiation (v1) | Pass | Pass | `Link ESTABLISHED: ... protocol v1, peer 37f85c7a` (realme). `Link ESTABLISHED: ... protocol v1, peer 2c624cab` (itel). |
| 13 | Connection from realme as central (realme's outgoing link) | **Fail** | n/a | Realme: `GATT client out: status=0 newState=2`, then no `MTU callback` line and no service discovery. The link closed after about 15 s with `status=22`. |
| 14 | Message transfer (MESSAGE frames) and ACK | Not tested | Not tested | No UI path or routing yet |

Both `ESTABLISHED` events come from the same run. They are on two separate links (realme's incoming link, itel's outgoing link). The BLE addresses differ because phones use rotating random addresses. The logs do not show that both events belong to a single physical link.

## Issues found

1. **Realme as GATT client does not get the MTU callback.** Realme connects (`status=0 newState=2`) but never logs `MTU callback`. The app then waits for it until the 30-second handshake timeout or the link drops. The itel as central works. Likely cause: the app waits for `onMtuChanged` with no fallback. Proposed fix (not applied yet): if the MTU callback does not arrive within a few seconds, start service discovery anyway, and log the `requestMtu()` return value. Must be tested before it is claimed to fix this.
2. **Itel scan failed once with `platform error 2` (SCAN_FAILED_APPLICATION_REGISTRATION_FAILED).** After a Stop/Start the scan registered again. Cause not known. The itel system log had no matching Bluetooth stack message.
3. **Itel Bluetooth turned off during testing.** The app reported `Bluetooth is turned off`. `settings get global bluetooth_on` returned 0 at that time. Re-enabled with `svc bluetooth enable`. Cause not known.
4. **Itel log buffer is small (64 KiB) by default.** Early captures lost the start lines. The main buffer was raised to 16 MiB with `logcat -G 16M` for these captures.
5. **Realme stay-awake setting.** Briefly set `stay_on_while_plugged_in` during the screenshot step. Reverted to 0 on both phones.

## Files in this folder

- `realme-logcat-ble.txt`, `itel-logcat-ble.txt`: clean run, logs cleared at start, 150 seconds of logs. Source of the results above.
- `realme-logcat-earlier-stall-run.txt`, `itel-logcat-earlier-stall-run.txt`: earlier run, same stall on the realme-initiated link. Partly lost to the small itel buffer.
- `realme-screen-final.png`, `itel-screen-final.png`: final screens. Realme shows `ESTABLISHED Â· incoming Â· peer 37f85c7a Â· protocol v1`.

## Conclusion

On two different manufacturers' phones, with the same APK, one direction of the native BLE link came up end to end. Both phones logged a HELLO exchange and negotiated protocol v1. The realme-initiated connection stalled before service discovery, so the two phones have not yet been shown to connect in both directions over a single link.

No message was sent. Nothing here claims message delivery, ACK or routing.
