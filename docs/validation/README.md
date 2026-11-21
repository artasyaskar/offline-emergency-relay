# Validation evidence

This folder holds physical-device test records. A feature is marked **Physically validated** only when a dated record here shows the result.

## Record format

Create one file per test session, named `YYYY-MM-DD-<short-description>.md`, with:

1. **Devices:** model, Android version, Bluetooth and Google Play services version if known, APK version (`versionName` and commit).
2. **Protocol steps:** one row per step with the observed result. Steps come from `AFTERNET_PROTOCOL.md` section 3.3 (link establishment), plus any later message steps.
3. **Measured capabilities:** the values shown on the diagnostics screen, for each device.
4. **Failures:** what was observed and the reason shown in the app.
5. **Conclusion:** only what the rows above support.

Do not record estimates or expected results as observations. Leave a step blank when it was not run.

## Recorded validation sessions (sanitised)

All records below are pair-level or single-device historical physical evidence. They do **not** claim universal Android compatibility, background relay, or multi-hop mesh delivery.

| Date | Folder | Scope |
|---|---|---|
| 2026-11-14 | `2026-11-14-realme-note50-single-device/` | Single-device launch, BLE init, offline SOS save, persistence across force-stop, cancel, location permission prompt. |
| 2026-11-14 | `2026-11-14-realme-note50-itel-a669l-pair/` | Initial two-phone BLE discovery, GATT connection, and HELLO v1 negotiation. |
| 2026-11-14 | `2026-11-14-realme-note50-itel-a669l-message-transfer/` | Small & 900-byte fragmented MESSAGE transfer, 247-byte cap, simulated MTU-23 fallback. |
| 2026-11-14 | `2026-11-14-realme-note50-itel-a669l-persistence-acceptance/` | Incoming persistence to Room and `ACK STORED` after commit. |
| 2026-11-14 | `2026-11-14-reliability-hardening-acceptance/` | Heartbeat PING/PONG stale detection (client), commit rollback without ACK, lost-ACK retry, mid-transfer disconnect recovery, conflicting duplicate NACK, BT off/on auto-restart. |
| 2026-11-16 | `2026-11-16-realme-note50-sego-note70-interop/` | Both GATT role configurations, small & 900-byte durable transfers, Room persistence, `ACK STORED`, force-stop restart + `DUPLICATE_STORED`. |
| 2026-11-16 | `2026-11-16-realme-note50-samsung-a21s-interop/` | Both GATT role configurations, small & 900-byte durable transfers, Room persistence, `ACK STORED`, restart + `DUPLICATE_STORED`; rotating-address churn observed. |
| 2026-11-21 | `2026-11-21-two-phone-offline-gateway/` | `v0.3.0-beta` (`app-debug.apk`): in-place Room `v2 -> v4` migration preserving 21 Realme + 8 Itel rows, spontaneous Itel BT-off recovery, BLE `HELLO` v1 + `INVENTORY` + `MESSAGE` + `ACK STORED` (`8+8=16` spray conservation), Itel force-stop retention, physical `LocalGatewayClient` upload to FastAPI/SQLite via USB ADB TCP bridge (`adb reverse tcp:8765`, radios off), idempotency, responder `403`/`200` auth, and gateway restart persistence. |
| 2026-11-21 | `2026-11-21-v050-two-phone-acceptance/` | `v0.5.0-rc` (`app-debug.apk`): in-place Room `v4 -> v5` migration (Realme 25 rows, Itel 12 live rows), hardware-backed `AndroidKeyStore` ECDSA P-256 signing & prefs hygiene, signed `55907b75` wireless BLE GATT transfer (`8+8=16`), live `"Strong signal (-49 dBm)"` RSSI UI & rotating-MAC dedup, Itel force-stop persistence, Transsion `batterylab` BT-drop recovery, USB-bridged FastAPI sync (`adb reverse tcp:8765`), `403`/`200` responder auth, `/api/v1/receipts` pull, and wireless BLE `RECEIPT` return back to Realme. |

Privacy audit of tracked images: [SCREENSHOT_REVIEW.md](SCREENSHOT_REVIEW.md).
