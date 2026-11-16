# Validation record: BLE message transfer, realme Note 50 and itel A669L, 2026-11-14

**Scope:** GATT connection, HELLO, MESSAGE transfer, reverse-direction notification, developer receipt (ACK), large-payload fragmentation and the MTU fallback, between two phones from different manufacturers, Wi-Fi and mobile data off, Bluetooth on.

**Not in scope:** persistence. Received test messages are validated and then discarded. They are not written to Room. The receipt is a developer-only status (`DEV_TEST_VALIDATED_NOT_PERSISTED`), not a protocol `ACK STORED`. Nothing here proves production delivery or SOS forwarding.

## Test setup

| | Realme (RMX3834 Note 50) | itel (A669L, marketed A50C) |
|---|---|---|
| Android | 15 | 14 Go |
| Device ID in app | 2c624cab | 37f85c7a |
| Build | `app-debug.apk`, SHA-256 `8930FA9909656933270D472E88D0AF1900E70732E4C8B26CF4C68D7CAE908164` (the build with the MTU fallback, write timeouts and 247-byte frame cap). Earlier runs in this record used earlier builds, named in the file headers. | same APK |
| Role in the main test | GATT server (incoming link) | GATT client (outgoing link) |
| Role in the fallback test | GATT client, MTU callback simulated as missing | GATT server only |

Both phones were connected to the laptop by USB cable for logs. Developer switches are in memory and reset on app restart. Each test set them explicitly.

## Results, one line per claim

| # | Claim | Result | Evidence (session shown on both ends) |
|---|---|---|---|
| 1 | GATT connection successful | **Pass** | itel `Link ESTABLISHED: out:…` and realme `Link ESTABLISHED: in:…` with the same `session=` (main test: `5fba02b6504b`). |
| 2 | HELLO handshake successful | **Pass** | Both sides `Received HELLO (273 bytes)`, both `protocol v1`. |
| 3 | MESSAGE sent successfully | **Pass** | `SEND_WRITTEN ok=true` on itel: small 21 bytes (1 frame) and large 900 bytes (6 frames at 247 bytes). `SEND_WRITTEN ok=true` on realme: small and large at MTU 23 (88 frames). |
| 4 | MESSAGE received and validated | **Pass** | Realme `RECEIVED_VALID bytes=900`. Itel `RECEIVED_VALID bytes=900` (realme-originated). Protocol validation passed. |
| 5 | Reverse-direction notification successful | **Pass** | Realme `REPLY_WRITTEN ok=true` on the TX notification path. Itel `REPLY_RECEIVED`. Same link. |
| 6 | ACK received | **Pass, developer receipt only** | Itel `ACK_RECEIVED` on CONTROL for each test message. Realme `ACK_RECEIVED` for its own messages. Status `DEV_TEST_VALIDATED_NOT_PERSISTED`. Not a persistence proof. |
| 7 | Large payload fragmentation | **Pass** | Envelope 1222 bytes, `Queued 6 frame(s) … frameMtu=247` (itel to realme). Envelope 1222 bytes, 88 frames at MTU 23 (realme to itel). Both fully written and validated. |
| 8 | MTU fallback successful | **Pass, by simulation** | `EXPERIMENT requestMtu skipped` → `no MTU callback within 3000 ms; continuing with ATT MTU 23` → services discovered → HELLO → `ESTABLISHED`, session `2a2eb9edecf6`. The link was not closed. |

## Findings that changed the code

1. **Single writes of 514 bytes hang on this pair.** Itel (client, MTU 517 negotiated) sent `Frame 1/3 … bytes=514 started=true`, and no write callback came back. Writes of 20 bytes complete every time. A 305-byte write completed in the small test. The frame cap is now 247 (244-byte payload). It was verified only for this pair and this direction. It is not a verified maximum.
2. **Realme as client did not receive an MTU callback in one earlier run.** The link stalled for 15 seconds and closed. Now the MTU step times out after 3 seconds and the link continues at ATT MTU 23. The natural case did not recur in the later run (`mtu=517 status=0` arrived). The fallback was tested by simulating the missing callback.
3. **A stalled GATT write blocked the whole queue.** Before the fix, one write without a callback stopped all later sends on that link (the small message also stalled). Now each write has a 5-second timeout, and a timeout closes the link so the queue cannot stay blocked. The timeout was not triggered in these runs, because the 247-byte cap avoided the hang.

## Session identifier verification

Both ends now put a random 16-byte `linkNonce` into HELLO. Each end computes `SHA-256(sorted nonces)[0:6]` and logs it as `session=`. The same value on both ends shows that both log lines describe one physical connection. This is the test the protocol needed. Logs from the two phones match in every run listed (`dc6f99ef99e0`, `36081b205ecc`, `f55f118023e4`, `5fba02b6504b`, `200e492b39e8`, `2a2eb9edecf6`).

Note: phones have clocks ~20 seconds apart. Compare session IDs, not timestamps, across phones.

## Known open issues (not fixed in this record)

- Realme (as GATT server) and itel (as client) each log a second server-side `in:` link for the same peer, and that link times out after 30 seconds (`Handshake timed out on in:…`). Closing it may call `cancelConnection` on the shared device. Messages still worked, so the effect is unclear. Needs its own investigation.
- Itel turned its own Bluetooth off three times during testing (`bluetooth_on=0`). Cause unknown. The app shows `Bluetooth is turned off` and recovers when Bluetooth is turned on again.
- Itel once failed a scan registration (`platform error 2`).
- A realme link closed about 2 minutes into the fallback run (`Closing out … closeGatt=true`). No write timeout was logged. The close source was not identified.

## Files in this folder

- `msg-small-*.txt`: first small message test, MTU 517 link. Realme side and itel side.
- `msg-large-*.txt`: first large message test. This run stalled at the 514-byte write. Kept as the reproduction.
- `cap247-*.txt`: large message with the 247-byte frame cap. Source of results 3, 4, 5, 6, 7.
- `reverse-msg-*.txt`: small and large messages from realme (GATT client) to itel, MTU 23 fallback. Source of the reverse-direction results.
- `fallback-*.txt`: realme with the simulated missing MTU callback. Source of result 8.
- `reverse-*.txt`, `mtu-*.txt`: connection and MTU step logs from the reversed-role runs.

## Conclusion

Across two different manufacturers' phones, the native BLE link carried a HELLO, a 900-byte MESSAGE in each direction, a developer receipt and a reverse-direction reply. The large payload was fragmented and reassembled on both sides. The MTU fallback kept the link alive without a negotiated MTU.

This is a transport-level test. No report was persisted, and no message was routed further.
