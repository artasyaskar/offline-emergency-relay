# AFTERNET POC - Testing Guide

## Objective

Validate two Android phones can communicate via Google Nearby Connections without internet.

**Test Duration**: ~15-20 minutes per trial

---

## Pre-Test Setup

### 1. Device Preparation

**On each phone**:
- [ ] Fully charge both phones or ensure >80% battery
- [ ] Close all background apps (Settings > Apps > Running)
- [ ] Ensure Bluetooth is enabled (Settings > Bluetooth)
- [ ] Ensure Wi-Fi is enabled (Settings > Wi-Fi)
- [ ] Disable mobile data (Settings > Mobile Network > Data)
- [ ] Verify no internet connection (try opening browser, should fail)
- [ ] Enable Developer Options (Settings > About > tap Build Number 7 times)
- [ ] Enable USB Debugging (Settings > Developer Options > USB Debugging)

### 2. Install APK

Using ADB:
```bash
adb devices  # Verify both phones listed

# Install on Phone A
adb -s <DEVICE_A_SERIAL> install app/build/outputs/apk/debug/app-debug.apk

# Install on Phone B
adb -s <DEVICE_B_SERIAL> install app/build/outputs/apk/debug/app-debug.apk
```

Verify installation:
```bash
adb shell pm list packages | grep afternet
# Should show: com.afternet.poc
```

### 3. Record Device Information

**Phone A (Advertiser)**:
- [ ] Manufacturer: _______________
- [ ] Model: _______________
- [ ] Android Version: _______________
- [ ] API Level: _______________
- [ ] Google Play Services Version: _______________

**Phone B (Discoverer)**:
- [ ] Manufacturer: _______________
- [ ] Model: _______________
- [ ] Android Version: _______________
- [ ] API Level: _______________
- [ ] Google Play Services Version: _______________

### 4. Network Configuration

**Option A: Local WiFi without internet**
- Connect both phones to same WiFi network
- Verify no internet: `ping 8.8.8.8` should fail (or try browser, should fail)
- Bluetooth remains enabled

**Option B: Bluetooth only**
- Disable WiFi on both phones
- Keep Bluetooth enabled
- Ensure both phones visible in Bluetooth settings

---

## Test Procedure

### Phase 1: Start Application

1. **Phone A**:
   - Launch AFTERNET app
   - Select "Phone A: Advertiser" role
   - Tap "Start Advertising"
   - Verify status shows "Advertising..."

2. **Phone B**:
   - Launch AFTERNET app
   - Select "Phone B: Discoverer" role
   - Tap "Start Discovery"
   - Verify status shows "Discovering..."

### Phase 2: Discovery

1. **Phone B**:
   - Wait for discovery (timeout: 30 seconds)
   - Look for "Discovered AFTERNET_A" in device list
   - Record discovery time: **_____ seconds**

2. **Phone A**:
   - Observe that app is still advertising
   - No user action required yet

### Phase 3: Connection & Authentication

1. **Phone B**:
   - Tap "Connect to AFTERNET_A"

2. **Both phones** (simultaneously):
   - Authentication dialog appears
   - Compare codes displayed on both screens
   - **Verify codes are IDENTICAL**
   - If identical: both tap "Accept"
   - If different: both tap "Reject" and retry discovery
   - Record connection time: **_____ seconds**

3. **Verify connection established**:
   - Both phones show "Connected" status
   - "Send HELLO" button enabled on Phone A

### Phase 4: Send HELLO

1. **Phone A**:
   - Tap "Send HELLO"
   - Observe a message like "HELLO:a7d3f9k2" displayed
   - Record nonce shown: **_____________**
   - Record send time: **_____ seconds**

2. **Phone B**:
   - Wait for message to arrive
   - Verify exact message displayed: "HELLO:_____________"
   - **Confirm nonce matches Phone A's nonce**
   - Record receive time: **_____ seconds**
   - Record latency (receive time - send time): **_____ ms**

### Phase 5: Send ACK

1. **Phone B**:
   - Tap "Send ACK" (becomes enabled after HELLO received)
   - Observe ACK message like "ACK:a7d3f9k2" sent

2. **Phone A**:
   - Wait for ACK to arrive
   - Verify status shows "ACK received"
   - **Confirm nonce in ACK matches original HELLO nonce**
   - Record ACK receive time: **_____ seconds**
   - Record latency (ACK receive time - ACK send time): **_____ ms**

### Phase 6: Cleanup

1. Both phones:
   - Tap "Stop Advertising" / "Stop Discovery"
   - Observe status changes to disconnected
   - Close app

---

## Measurement Recording

### Trial Template

Fill in one form per trial. Run minimum 5 consecutive trials after first successful connection.

| Measurement | Value | Unit | Notes |
|-------------|-------|------|-------|
| Discovery Latency | _____ | seconds | Time from "Start Discovery" to device found |
| Connection Latency | _____ | seconds | Time from "Connect" to "Connected" status |
| HELLO Transfer Latency | _____ | milliseconds | Time from send to receive |
| ACK Transfer Latency | _____ | milliseconds | Time from send to receive |
| Total Round-Trip | _____ | milliseconds | HELLO + ACK time combined |
| Nonce Match (HELLO) | YES / NO | - | Nonce received matches nonce sent |
| Nonce Match (ACK) | YES / NO | - | Nonce in ACK matches HELLO nonce |
| Connection Stability | Stable / Dropped | - | Any disconnections during trial |
| Errors Encountered | None / [list] | - | Any error messages displayed |

### Results Summary

After 5 trials, calculate averages:

| Metric | Trial 1 | Trial 2 | Trial 3 | Trial 4 | Trial 5 | Average |
|--------|---------|---------|---------|---------|---------|---------|
| Discovery (sec) | | | | | | |
| Connection (sec) | | | | | | |
| HELLO Transfer (ms) | | | | | | |
| ACK Transfer (ms) | | | | | | |
| Total (ms) | | | | | | |

---

## Success Criteria Verification

✅ **Test is PASSED if ALL of the following are true**:

- [ ] APK installed and launched on both phones without errors
- [ ] Phone A successfully advertised (status: "Advertising...")
- [ ] Phone B successfully discovered Phone A (within 30 seconds)
- [ ] Connection authentication codes displayed and matched on both devices
- [ ] Both devices explicitly accepted connection
- [ ] Connection established (status: "Connected")
- [ ] Phone A sent HELLO with random nonce
- [ ] Phone B received exact HELLO message (verified nonce)
- [ ] Phone B sent ACK with matching nonce
- [ ] Phone A received ACK (verified nonce match)
- [ ] All measurements recorded (no fabricated data)
- [ ] Test completed without internet connectivity
- [ ] Test repeatable (success on at least 1 trial)

**Test is FAILED if ANY of the following occur**:

- [ ] APK crashes or fails to launch
- [ ] Discovery times out (>30 seconds)
- [ ] Connection codes don't match
- [ ] Connection rejected by either device
- [ ] Message corrupted or garbled
- [ ] Nonce mismatch
- [ ] Internet connectivity detected during test
- [ ] Errors logged in Logcat
- [ ] Test cannot be repeated

---

## Troubleshooting

### Problem: Phone B Cannot Discover Phone A

**Causes**:
- Bluetooth off on either device
- Wi-Fi off (if using Wi-Fi transport)
- Google Play Services not installed or outdated
- App not granted Bluetooth/location permissions
- Phones too far apart (>20 meters line of sight)

**Solutions**:
1. Verify Bluetooth enabled on both: Settings > Bluetooth
2. Verify Wi-Fi enabled: Settings > Wi-Fi
3. Verify permissions granted: App > Permissions > Bluetooth + Location
4. Verify Google Play Services: Settings > Apps > Google Play Services (should show green)
5. Move phones closer (within 10 meters)
6. Uninstall app, clear cache, reinstall
7. Restart both phones

### Problem: Authentication Codes Don't Match

**Causes**:
- Connection corrupted
- Timing issue in authentication flow

**Solution**:
- Tap "Reject" on both devices
- Retry discovery and connection

### Problem: HELLO Message Corrupted

**Causes**:
- Bluetooth interference
- Network packet loss
- Transport switching mid-transfer

**Solutions**:
1. Retry test
2. Move phones closer
3. Ensure Wi-Fi has no internet (avoid switching to mobile data)

### Problem: App Crashes

**Cause**:
- Missing permissions
- Null pointer in Nearby Connections callback

**Solution**:
1. Check Logcat for stack trace: `adb logcat | grep afternet`
2. Verify all permissions in AndroidManifest.xml are granted at runtime
3. Verify Google Play Services installed

### Problem: "Google Play Services Not Available"

**Cause**:
- Google Play Services not installed
- Google Play Services outdated

**Solution**:
1. Install from Play Store: https://play.google.com/store/apps/details?id=com.google.android.gms
2. Or install manually via Android Studio SDK Manager: Tools > SDK Manager > Google Play Services

---

## Logcat Monitoring

To capture detailed logs during test:

```bash
# Clear logcat
adb logcat -c

# Start logging to file
adb logcat -v time *:S com.afternet.poc:V > test_log.txt

# Or monitor in real-time
adb logcat -v time com.afternet.poc
```

Search logs for errors:
```bash
grep -i "error\|failed\|exception" test_log.txt
```

---

## After Test

1. Record all measurements in template above
2. Capture screenshots of both phones at completion
3. Export logs: `adb logcat -d > logcat_dump.txt`
4. Save results to GIT: `git add EXPERIMENT_RESULTS.md && git commit`
5. If FAILED: Investigate error, fix code, rebuild, and retest
6. If PASSED: Proceed to next milestone (three-phone relay)
