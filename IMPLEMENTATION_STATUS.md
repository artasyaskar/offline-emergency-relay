# AFTERNET Implementation Status

**Date:** 2026-11-14
**Current milestone:** Offline SOS (Phase 4) is built and tested on one phone. Native BLE initialization is validated on one phone. The two-phone BLE handshake is not yet tested.

Every claim below names its evidence. "Compiles" means the Gradle build succeeded. "Validated" means a test on a physical phone with a record under `docs/validation/`.

## 1. Status by area

| Area | Implemented | Validated on hardware |
|---|---|---|
| Protocol core (`protocol/`): frames, envelope, bodies, validation, budgets | Yes. Compiles. 17 JVM checks passed (scratch project, not committed). | No |
| Native BLE transport: capability detection, GATT server, advertiser, scanner, GATT client, HELLO handshake | Yes. Compiles. | Two phones (realme Note 50, itel A669L): discovery, GATT connection and HELLO with protocol v1 logged in both directions. The realme-initiated link stalls at MTU negotiation. Message exchange not tested. |
| Offline SOS: creation, validation, Room storage, history, detail, cancel | Yes. Compiles. | Yes (one phone, see record) |
| Persistence across force-stop | Yes | Yes (one phone) |
| Location consent and runtime permission for a report | Yes | Permission prompt and grant flow validated. A fix attached to a report was not (no fix available). |
| Routing (ACK, inventory, forwarding loop) | No | No |
| Background relay | No | No |
| iOS | Design only (`docs/IOS_INTEROPERABILITY.md`) | No |

## 2. Physical device test (single phone)

Record: `docs/validation/2026-11-14-realme-note50-single-device/README.md`

- Phone: realme RMX3834 (Note 50), Android 15, adb `device`.
- APK installed, launched (COLD start), no crash found in logs.
- BLE scanner, advertiser and GATT server initialized (logged). Capability snapshot correct.
- GATT client was not exercised. No second device was present.
- SOS created, persisted across force-stop, cancelled. Location permission prompt shown and granted.

## 3. Known issues

1. The "Include my location" text does not toggle the switch. Only the switch control does.
2. (Fixed) A GATT client that did not receive the MTU callback used to stall. It now falls back to ATT MTU 23 after 3 seconds. Validated by simulation.
2a. Single writes of 514 bytes hung on this pair. Frames are now capped at 247 bytes. Validated for this pair only.
2b. Server-side `in:` links that time out after 30 seconds appear on both phones. Their effect on the shared connection is not yet understood.
3. Itel scan registration failed once (`platform error 2`). Itel Bluetooth turned off unexpectedly twice during testing. Causes unknown.
4. BLE does not restart on its own after the app restarts. The user taps Start BLE.
5. No encryption at rest. The database is plain SQLite, excluded from backup.
6. Reports are not forwarded to any other phone. Every report stays `SAVED_LOCALLY`.
7. A deprecation warning for `LocalLifecycleOwner` (moved to `lifecycle-runtime-compose`). Works today.

## 4. Files changed in this milestone

- `android-app/app/src/main/java/com/afternet/storage/` (`models.kt`, `Daos.kt`, `AfternettDatabase.kt`, `ReportRepository.kt`): Room entities aligned to the protocol, DAOs, repository with validation and one transaction.
- `android-app/app/src/main/java/com/afternet/location/LastKnownLocation.kt`: last known fix, read only when the user consents and permission is granted.
- `android-app/app/src/main/java/com/afternet/ui/`: `MainActivity` (navigation root), `ReportScreens.kt` (history, SOS form, detail), `DiagnosticsScreen.kt` (now with back button).
- `android-app/app/src/main/java/com/afternet/transport/NativeBleTransport.kt`: init logging added.
- `android-app/app/src/main/AndroidManifest.xml`: fine and coarse location permissions for the optional location field.
- `docs/validation/`: first physical record.

## 5. Corrections to earlier reports

- Earlier reports said the Room draft did not match the protocol. That is now fixed.
- Earlier reports listed the Phase 4 items as not started. They are built, and most are validated on one phone.
- "Realme 12 Pro+" appeared in earlier notes as the test device. It was never confirmed. The test device is now the realme RMX3834 (Note 50), confirmed by adb.

## 6. Next steps

1. Fix the location switch label (known issue 1).
2. Second AFTERNET device, then test the BLE handshake and GATT client path. Record the result in `docs/validation/`.
3. Build the ACK loop and inventory exchange on top of the transport (Phase 5).
