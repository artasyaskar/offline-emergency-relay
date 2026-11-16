# AFTERNET POC - Troubleshooting Guide

## Build Issues

### Issue: Gradle Sync Failed

**Error Message**: "Failed to sync Gradle project"

**Causes**:
- Missing Android SDK
- Incompatible Gradle version
- Network error downloading dependencies

**Solutions**:
```bash
# Clean cache and retry
./gradlew clean

# Update Gradle wrapper
./gradlew wrapper --gradle-version=8.0

# Force dependency download
./gradlew build --refresh-dependencies
```

**If still failing**:
1. File > Invalidate Caches > Invalidate and Restart
2. Delete .gradle folder: `rm -rf ~/.gradle`
3. Retry sync

---

### Issue: Could Not Find com.google.android.gms:play-services-nearby

**Cause**: Google Play Services not available in configured repositories

**Solution**:
1. Open Android Studio SDK Manager: Tools > SDK Manager
2. Go to SDK Tools tab
3. Enable "Google Play Services"
4. Download and install
5. Retry Gradle sync

---

### Issue: Compilation Error: "Cannot Find Symbol"

**Common Symbols**:
- `NearbyConnectionsManager`
- `Strategy`
- `AdvertisingOptions`

**Cause**: Kotlin compiler cache issue

**Solution**:
```bash
# Clean Kotlin cache
./gradlew clean

# Delete build directory
rm -rf app/build

# Rebuild
./gradlew build
```

---

## Installation Issues

### Issue: "adb: command not found"

**Cause**: Android Debug Bridge not in PATH

**Solution** (Windows):
```bash
# Locate adb
find /c/android -name adb.exe

# Add to PATH or use full path
C:\Android\Sdk\platform-tools\adb.exe devices
```

---

### Issue: "Device Not Found" (adb devices shows empty)

**Causes**:
- Phone not connected via USB
- USB debugging not enabled
- USB cable issue

**Solutions**:
1. Verify USB cable works (try another USB port)
2. Enable USB Debugging:
   - Settings > About Phone > Build Number (tap 7 times)
   - Settings > Developer Options > USB Debugging
3. Grant USB permission popup on phone
4. Try different USB port
5. Restart phone

---

### Issue: "Failure \[INSTALL_FAILED_INSUFFICIENT_STORAGE\]"

**Cause**: Phone doesn't have enough free space

**Solutions**:
```bash
# Check device storage
adb shell df /data

# Clear app cache
adb shell pm trim-caches 1000M

# Uninstall app if already exists
adb uninstall com.afternet.poc

# Reinstall
adb install app/build/outputs/apk/debug/app-debug.apk
```

---

## Runtime Issues

### Issue: App Crashes on Launch

**Symptom**: App starts, then immediately closes

**Causes**:
- Missing permissions
- Null pointer in onCreate
- Google Play Services not available

**Diagnosis**:
```bash
# Check Logcat for stack trace
adb logcat com.afternet.poc:V

# Look for:
# - SecurityException (permissions)
# - NullPointerException
# - GooglePlayServicesNotAvailableException
```

**Solutions**:

If SecurityException:
```bash
# Manually grant permissions
adb shell pm grant com.afternet.poc android.permission.BLUETOOTH_SCAN
adb shell pm grant com.afternet.poc android.permission.BLUETOOTH_ADVERTISE
adb shell pm grant com.afternet.poc android.permission.BLUETOOTH_CONNECT
adb shell pm grant com.afternet.poc android.permission.NEARBY_WIFI_DEVICES
```

If GooglePlayServicesNotAvailableException:
- Phone doesn't have Google Play Services
- Cannot use Nearby Connections on this device
- Choose different phone

---

### Issue: "Google Play Services is Outdated"

**Message**: "Google Play Services is outdated. Please update from Play Store."

**Solution**:
1. Open Play Store app
2. Search for "Google Play Services"
3. Tap "Update"
4. Wait for update to complete
5. Restart AFTERNET app

---

### Issue: Button "Send HELLO" Remains Disabled

**Cause**: Connection not established

**Symptoms**:
- Button grayed out even after connection shows "Connected"
- No HELLO send possible

**Debug**:
```bash
# Check connection state in logcat
adb logcat | grep "Connected\|connection"

# Should see: "Connection successful" or similar
```

**Solution**:
1. Check connection status on UI (should show "Connected to...")
2. If status shows "No connection":
   - Retry connection discovery
   - Check both phones are in discovery/advertising states
3. If button still disabled but status shows connected:
   - App bug; close and relaunch app

---

### Issue: Discovery Times Out (No Devices Found)

**Symptom**: Phone B discovers nothing after 30+ seconds

**Causes**:
- Phone A not advertising (still in role selection)
- Bluetooth disabled on either phone
- Wi-Fi disabled (if using Wi-Fi P2P)
- Too far apart (>50 meters)
- Phones on different transports (one Bluetooth, one Wi-Fi)
- Radio interference from other devices

**Solutions**:

1. **Verify Phone A is advertising**:
   ```bash
   adb -s <PHONE_A_SERIAL> logcat | grep "Advertising started"
   ```
   Should see: "Advertising started"

2. **Verify Bluetooth enabled on both**:
   ```bash
   adb shell dumpsys bluetooth_manager | grep "mAdapterProperties"
   ```

3. **Move phones closer** (within 10 meters, line of sight)

4. **Reduce radio interference**:
   - Turn off other Bluetooth devices nearby
   - Move away from WiFi router
   - Use different room

5. **Force restart Nearby Connections**:
   - Phone A: Tap "Stop Advertising" then "Start Advertising"
   - Phone B: Tap "Stop Discovery" then "Start Discovery"

6. **Check for Google Play Services issues**:
   ```bash
   adb shell ps | grep "gms"
   ```
   Should see Google Play Services process running

---

### Issue: Connection Codes Don't Match

**Symptom**: Authentication codes different on Phone A and Phone B

**Cause**:
- Connection corrupted during authentication flow
- Timing issue in code generation
- Transport switching mid-connection

**Solution**:
- Tap "Reject" on both phones
- Retry: Discoverer requests connection again
- If codes still don't match, restart both phones and try again

---

### Issue: HELLO Message Corrupted

**Symptom**: Received message is garbled or truncated (e.g., "HELLO:a7d3" instead of "HELLO:a7d3f9k2")

**Causes**:
- Network interference
- Bluetooth packet loss
- Payload size too large

**Solutions**:
1. Retry sending HELLO
2. Reduce message size (nonce length is 8 chars; should be sufficient)
3. Check Logcat for "Payload transfer failed"
4. Move phones closer
5. Restart phones

---

### Issue: ACK Nonce Mismatch

**Symptom**: Error "ACK nonce mismatch (expected X, got Y)"

**Cause**: Phone B sent ACK with wrong nonce

**Debug**:
```bash
# Check logcat for nonce values
adb logcat | grep "nonce"
```

**Solution**:
- This indicates a bug in Phone B's ACK logic
- Restart both phones
- Try again
- If persistent, check code for bugs

---

## Permission Issues

### Issue: "Bluetooth Permission Denied"

**Message**: "Bluetooth permission required. Please grant in Settings > Apps > Permissions."

**Solution**:
1. Go to Settings
2. Apps > AFTERNET POC
3. Permissions > Bluetooth
4. Toggle all Bluetooth permissions ON:
   - BLUETOOTH_SCAN
   - BLUETOOTH_ADVERTISE
   - BLUETOOTH_CONNECT

---

### Issue: "Location Permission Denied"

**Note**: Location permission is required for Bluetooth discovery on Android 11 and below

**Solution**:
1. Settings > Apps > AFTERNET POC
2. Permissions > Location
3. Select "Allow only while using the app"

---

## Network Issues

### Issue: WiFi Disconnected During Test

**Symptom**: "No internet" but also "WiFi disconnected"

**Cause**: WiFi lost connection during test

**Solutions**:
1. Ensure both phones still connected to same network
2. Check WiFi signal strength (should be >-70dBm)
3. Move closer to WiFi router
4. Check WiFi network name (SSID) matches on both phones

---

### Issue: Internet Connected (Test Not Offline)

**Symptom**: Test conditions not met; internet detected

**Verification**:
```bash
# On phone, try to reach external IP
adb shell ping -c 1 8.8.8.8

# Should timeout or fail (no internet)
# If succeeds, phone has internet
```

**Solutions**:
1. Disable mobile data: Settings > Mobile Network > Data
2. Disconnect from WiFi with internet
3. Use local WiFi without internet
4. Verify with browser: try google.com, should fail

---

## Logcat Debugging

### How to Capture Logs

```bash
# Real-time monitoring
adb logcat com.afternet.poc

# Save to file
adb logcat -v time com.afternet.poc > logcat_$(date +%s).txt

# Filter for errors only
adb logcat com.afternet.poc:E

# Filter for specific keyword
adb logcat com.afternet.poc | grep "nonce"
```

### Common Log Patterns

**Success indicators**:
- "Advertising started"
- "Endpoint found"
- "Connection successful"
- "Payload received"

**Error indicators**:
- "ERROR\|EXCEPTION\|Failed"
- "SecurityException"
- "GooglePlayServicesNotAvailableException"

---

## Device-Specific Issues

### Samsung Phones

- May require "Allow" tap on connection request popup
- USB Debugging may require additional Samsung authorization

### Realme Phones

- Ensure "ColorOS" apps aren't blocking Bluetooth
- Settings > Apps > Permissions > Bluetooth (grant for AFTERNET)

### Infinix Phones

- May have limited Bluetooth range due to budget hardware
- Test within 10 meters

---

## Still Not Working?

### Debug Checklist

- [ ] Logcat output shows clear error message (search for "ERROR\|Exception")
- [ ] Both phones on same WiFi network (or both on Bluetooth)
- [ ] Permissions granted: Bluetooth, WiFi, Location (if required)
- [ ] Google Play Services installed and up-to-date
- [ ] Both phones have sufficient battery (>50%)
- [ ] Phones within 10 meters line-of-sight
- [ ] No other Bluetooth devices interfering nearby
- [ ] App reinstalled (clean uninstall + reinstall)
- [ ] Phones restarted
- [ ] Different phone pair tested (if available)

### Escalation

If still not working after above:

1. **Export full diagnostic logs**:
   ```bash
   adb logcat -d > diagnostic_logs.txt
   adb shell dumpsys | grep -A 20 "bluetooth" >> diagnostic_logs.txt
   ```

2. **Share diagnostics**:
   - Device model and Android version
   - Full Logcat output
   - Steps to reproduce
   - Error screenshot

3. **Consider alternative**:
   - If Nearby Connections fundamentally unavailable on phone
   - Fall back to local WiFi hotspot approach (simpler but different)

---

## Version Information

**Build Tool Versions**:
- Android SDK: 36
- Gradle: 8.0+
- Kotlin: 1.9.x
- Compose: 1.5.x
- Nearby Connections: 18.9.0

**Tested On**:
- Android 8.0 (API 26) - minimal
- Android 11 (API 30) - typical
- Android 14 (API 34) - recent

---

**Last Updated**: October 31, 2026
**Status**: Development
