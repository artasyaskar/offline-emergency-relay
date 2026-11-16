# Validation record: realme Note 50, single device, 2026-11-14

**Scope:** installation, launch, runtime permissions, native BLE initialization on one phone, and Phase 4 offline SOS workflow.
**Not in scope:** any peer-to-peer BLE handshake or message exchange. This test used one phone. No second AFTERNET device was available, so no claim about peer communication is made from this record.

## Test setup

| Item | Value |
|---|---|
| Phone | realme RMX3834 (Note 50), device `RE5C9F` |
| Android | 15 (SDK 35), build `RMX3834export_15_H.08`, security patch 2026-09-01 |
| Bluetooth LE hardware | reported `true` by `pm has-feature` |
| Google Play services | 26.43.30 |
| Connection | USB data cable, USB debugging enabled, adb serial `<realme-note50-serial>` |
| APK | `android-app/app/build/outputs/apk/debug/app-debug.apk`, versionName `0.1.0-alpha`, versionCode 1, minSdk 26, targetSdk 36 |
| APK SHA-256 | `29E96FAA085EE810B43FEC1EB3493C4D3D5FE4B628223A18F2EC810B69D3EFCC` (build modified 16:39:34, size 10 058 419 bytes). This is the build installed for all tests in this record, including the Phase 4 tests. |

Test 1 to 3 used an earlier build (16:02). That install was replaced by the 16:39 build with `install -r`, before the BLE test at 16:41. The earlier build is not the one behind the BLE log lines.

## Results

| # | Check | Result | Evidence |
|---|---|---|---|
| 1 | `adb devices` shows the phone as `device` | **Pass** | `<realme-note50-serial> device product:RMX3834` |
| 2 | Install `app-debug.apk` | **Pass** | `Performing Streamed Install` / `Success`; `pm list packages` shows `com.afternet` |
| 3 | Application launches | **Pass** | `am start -W`: `LaunchState: COLD`, `TotalTime 2928 ms`, `Activity: com.afternet/.ui.MainActivity`; process pid present; window focus on `MainActivity` |
| 4 | No crash at launch or during the tests | **Pass (as far as the logs show)** | `logcat -s AndroidRuntime:E` returned no lines; no `FATAL EXCEPTION` found |
| 5 | Runtime capability detection | **Pass** | Logged snapshot: `hasBleFeature=true, adapterPresent=true, bluetoothEnabled=true, canScan=true, canAdvertise=true, canGattServer=true, canGattClient=true, missingPermissions=[]` |
| 6 | Bluetooth permissions gate the transport | **Pass for gating** | Before the grant, the diagnostics screen showed `Permissions granted: no`, `Can scan: no`, and `Start BLE` disabled (`01-launch-permissions-not-granted.png`) |
| 7 | Bluetooth permissions granted | **Pass (system record); dialog not captured** | `dumpsys package`: `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT` `granted=true` with `USER_SET`. The Bluetooth dialog itself was not captured on screen. |
| 8 | BLE scanner initialization | **Pass** | `Scanner initialized: filtering on AFTERNET service UUID` |
| 9 | BLE advertiser initialization | **Pass** | `Advertiser initialized: started, service UUID only` (`onStartSuccess` callback) |
| 10 | GATT server initialization | **Pass** | `GATT server opened`, then `GATT server initialized: AFTERNET service registered` (`onServiceAdded` with success status) |
| 11 | GATT client initialization | **Not verified** | The client role is created only when a scan result leads to a connection. No peer was in range, so no client connection was attempted. The capability flag `canGattClient=true` is a runtime check, not a test of a client connection. |
| 12 | Peer HELLO handshake | **Not tested** | Needs a second AFTERNET device. |
| 13 | Message exchange over BLE | **Not tested** | Needs a second device and the ACK loop (not built yet). |
| 14 | Offline SOS creation | **Pass** | Report created from the phone UI with category Medical, priority 1 Critical, description `Two injured near the bridge road blocked`. Detail screen shows state `Saved on this phone. Not yet sent to any other phone.`, expiry 24 hours after creation, origin `This phone`, location `Not included`. |
| 15 | Report survives app restart | **Pass** | `am force-stop com.afternet`, then relaunch. Pid changed from 30468 to 31871. The report is still in the list after restart (`03-report-persists-after-force-stop.png`). |
| 16 | Cancel report | **Pass** | After confirmation, the detail screen shows `Cancelled on this phone. Not forwarded.` The report stays in the history. |
| 17 | Location permission prompt | **Pass** | Turning on "Include my location" opened the system dialog `Allow AFTERNET to access this device's location?` (`04-location-permission-prompt.png`). |
| 18 | Location granted, fix read | **Pass for the flow; no fix available** | Granted `While using the app`. `ACCESS_FINE_LOCATION: granted=true, USER_SET`. No recent location fix existed on the phone, so the form showed `No recent location fix on this phone. The report will be saved without location.` An attached fix was not tested. |

## Issues found

1. **Location switch label does not toggle.** Tapping the text "Include my location" did nothing. Only the switch control toggled. The row needs a click handler. Not fixed in this record. Logged as an open task.
2. **Bluetooth state is not restored after an app restart.** The app does not start BLE on its own (by design for now). After a restart, the user has to press Start BLE again. This matches the code, but the relay phase must address it.
3. **Logcat buffer rotated.** The 16:41 BLE lines were not in the buffer when this record was saved. The file `logcat-afternet-ble.txt` holds those lines copied verbatim from the earlier output.
4. **Bluetooth dialog not captured.** The Bluetooth permission flow was observed only through the granted state. The dialog itself was not seen on screen. Re-run with the app reinstalled and permissions reset to capture it.

## Files in this folder

- `device-properties.txt`: `getprop` values and Google Play services version
- `package-permissions.txt`: `dumpsys package com.afternet` at the time of capture
- `logcat-afternet-ble.txt`: BLE initialization log lines
- `01-launch-permissions-not-granted.png`: launch screen before permissions were granted
- `02-ble-started-permissions-granted.png`: BLE running with permissions granted
- `03-report-persists-after-force-stop.png`: report history after force-stop and relaunch
- `04-location-permission-prompt.png`: location permission dialog

## Conclusion

On this single phone, the APK installs and launches. The native BLE scanner, advertiser and GATT server initialize, and the runtime capability snapshot is correct. Offline SOS creation, Room persistence across force-stop, cancellation, and the location permission flow all work on the device.

Nothing here shows a working BLE connection between two phones, a GATT client connection, or message exchange. Those remain unvalidated and need a second AFTERNET device.
