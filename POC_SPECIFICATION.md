# AFTERNET Proof-of-Concept Specification
## Two-Phone Google Nearby Connections (HELLO/ACK Exchange)

**Objective**: Validate that two Android phones can communicate peer-to-peer using Google Nearby Connections without internet access.

**Scope**: Minimal application demonstrating direct device-to-device communication only.

---

## 1. SUCCESS CRITERIA (Acceptance Conditions)

✅ **All of the following must be true**:

1. Application builds and installs on two Android phones without errors.
2. Phone A can start advertising as an AFTERNET endpoint.
3. Phone B can discover Phone A's advertisement within 30 seconds.
4. Both phones display authentication digits on connection initiation.
5. Both users verify codes match and explicitly accept the connection.
6. After explicit acceptance, devices establish a direct connection.
7. Phone A can send a HELLO message with a random nonce.
8. Phone B receives the complete HELLO message without corruption.
9. Phone B parses the message and extracts the nonce correctly.
10. Phone B displays the exact received content on screen.
11. Phone B sends an ACK with the same nonce.
12. Phone A receives the ACK and verifies the nonce matches.
13. Phone A displays "Application ACK received" on screen.
14. All of the above occur without internet access (verified: mobile data off, no Wi-Fi internet).
15. Latencies are measured for: discovery, connection, HELLO transfer, ACK transfer.
16. Test succeeds on at least one trial run with both phones.

**Failure Criteria**: Any of the above conditions not met = test FAILED. No fabricated results.

---

## 2. SCOPE (What IS Implemented)

- ✅ Minimal Kotlin Android application
- ✅ Jetpack Compose UI (simple, functional)
- ✅ Google Nearby Connections API (P2P_CLUSTER strategy)
- ✅ Advertising and discovery
- ✅ Connection authentication (digits display + explicit acceptance)
- ✅ Byte payload transmission (HELLO/ACK)
- ✅ Latency measurements (monotonic clock)
- ✅ Error handling and logging
- ✅ Connection status display
- ✅ Device compatibility recording

**NOT Implemented** (deferred to later milestones):
- ❌ SOS reporting UI
- ❌ Room database or persistence
- ❌ Message relay/forwarding logic
- ❌ Three-device communication
- ❌ FastAPI gateway or React dashboard
- ❌ Protobuf serialization
- ❌ Cryptographic signatures
- ❌ Cloud synchronization
- ❌ AI features
- ❌ External hardware (LoRa, SDR, etc.)

---

## 3. USER INTERFACE

**Single APK, selectable role**:

### Phone A (Advertiser Role)
```
┌─────────────────────────────┐
│   AFTERNET POC              │
│   Mode: ADVERTISER          │
├─────────────────────────────┤
│ Local ID: [device-uuid]     │
│ Remote ID: [pending]        │
│ Status: Ready               │
│                             │
│ [Start Advertising]         │
│ [Stop Advertising]          │
│                             │
│ Advertising Status:         │
│ Not started                 │
│                             │
│ Connection Status:          │
│ No connection               │
│                             │
│ [Send HELLO] (disabled)     │
│                             │
│ Last Event:                 │
│ [waiting for discovery]     │
│                             │
│ Errors: None                │
└─────────────────────────────┘
```

### Phone B (Discoverer Role)
```
┌─────────────────────────────┐
│   AFTERNET POC              │
│   Mode: DISCOVERER          │
├─────────────────────────────┤
│ Local ID: [device-uuid]     │
│ Remote ID: [pending]        │
│ Status: Ready               │
│                             │
│ [Start Discovery]           │
│ [Stop Discovery]            │
│                             │
│ Discovered Devices:         │
│ • AFTERNET_A (connect)      │
│                             │
│ Connection Status:          │
│ Not connected               │
│                             │
│ Received HELLO:             │
│ [none yet]                  │
│                             │
│ Last Event:                 │
│ [waiting for discovery]     │
│                             │
│ Errors: None                │
└─────────────────────────────┘
```

**Authentication Dialog** (both devices):
```
┌──────────────────────────────────┐
│ Verify Connection                │
├──────────────────────────────────┤
│ AFTERNET_A is requesting         │
│ connection.                      │
│                                  │
│ Compare codes:                   │
│                                  │
│ This device: [1 2 3 4 5 6]      │
│ Remote:      [1 2 3 4 5 6]      │
│                                  │
│ Do codes match?                  │
│                                  │
│ [Accept] [Reject]               │
└──────────────────────────────────┘
```

---

## 4. MESSAGE PROTOCOL

**Format**: ASCII text in byte array.

**Phone A sends**:
```
HELLO:<nonce>
Example: HELLO:a7d3f9k2
```

**Phone B parses**:
1. Receives raw bytes
2. Converts to String
3. Splits on ':'
4. Validates format: "HELLO" + ":" + nonce
5. Displays exact received string on UI
6. Validates nonce is non-empty

**Phone B sends ACK**:
```
ACK:<same_nonce>
Example: ACK:a7d3f9k2
```

**Phone A verifies**:
1. Receives raw bytes
2. Converts to String
3. Splits on ':'
4. Validates format: "ACK" + ":" + nonce
5. Compares nonce with original HELLO nonce
6. If match: Display "Application ACK received"
7. If mismatch: Display error and log

---

## 5. LATENCY MEASUREMENTS

Use `System.currentTimeMillis()` for monotonic time:

- **T_discover**: Time from "Start Discovery" button tap to "Discovered AFTERNET_A" event
- **T_connect**: Time from "Connect" button tap to authentication digits display OR explicit accept to connection established
- **T_hello**: Time from "Send HELLO" button tap to "HELLO received" on Phone B
- **T_ack**: Time from Phone B ACK send to "ACK received" on Phone A
- **T_total**: T_discover + T_connect + T_hello + T_ack (cumulative)

Record all five measurements for each trial.

---

## 6. AUTHENTICATION FLOW (Detailed)

**onConnectionInitiated (triggered on both devices)**:
1. System generates authentication token (handled by Nearby Connections API)
2. Display authentication digits on both phones
3. Wait for user to compare codes
4. User taps "Accept" only if codes match
5. User taps "Reject" if codes don't match

**onConnectionResult (callback after user decision)**:
- If accepted by both: Connection established, enable "Send HELLO" button on Phone A
- If rejected by either: Connection fails, display "Connection rejected"

**Disconnection handling**:
- If connection drops: Reset UI, re-enable "Discover" on Phone B, show error

---

## 7. OFFLINE TEST CONDITIONS

**Required state**:
- ✅ Mobile data: DISABLED (not just WiFi off)
- ✅ WiFi: ENABLED (needed by Nearby Connections)
- ✅ Bluetooth: ENABLED (needed by Nearby Connections)
- ✅ WiFi network connection: Either:
  - **Option 1**: Connected to local WiFi WITHOUT internet (confirmed: can't reach 8.8.8.8 or similar)
  - **Option 2**: Not connected to WiFi, relying on Bluetooth only
- ⚠️ **NOT**: Airplane mode alone (disables Bluetooth/WiFi)

**Verification** (before starting test):
```
Phone settings check:
□ WiFi enabled (show in status bar)
□ Bluetooth enabled (show in status bar)
□ Mobile data disabled (show in status bar or Network settings)
□ No internet detected (open browser, try google.com, confirm "no internet")
```

---

## 8. DEVICE COMPATIBILITY RECORDING

**Capture on first app launch** (populate once, store in SharedPreferences):

| Field | Example | How to Find |
|-------|---------|-----------|
| Manufacturer | Realme | Settings > About Phone > Manufacturer |
| Model | 12 Pro | Settings > About Phone > Model or Device name |
| Android Version | 14.0 | Settings > About Phone > Android version |
| API Level | 34 | Build.VERSION.SDK_INT (shown in app UI) |
| Google Play Services Version | 24.36.10 | Settings > Apps > Google Play Services > Version |
| Google Play Services Available | Yes | App checks at startup |
| Nearby Connections Available | Yes | App checks at startup |
| Bluetooth Hardware | Yes | App checks PackageManager |
| WiFi Hardware | Yes | App checks PackageManager |
| Test Result | PASSED / FAILED | After running experiment |

---

## 9. ERROR HANDLING (Explicit)

| Error | Cause | User Message | Recovery |
|-------|-------|--------------|----------|
| Google Play Services Not Installed | GMS missing | "Google Play Services is required. Please install from Google Play Store." | Prompt user to install |
| Google Play Services Outdated | Old version | "Google Play Services is outdated. Please update to version X or later." | Prompt user to update |
| Bluetooth Permission Denied | User rejected | "Bluetooth permission required. Please grant in Settings > Apps > Permissions." | Retry after user grants |
| Discovery Timeout | No peers found in 30 sec | "No AFTERNET devices discovered. Ensure other phone is advertising." | Show retry button |
| Connection Rejected | User tapped Reject | "Connection rejected by remote device." | Clear state, allow retry |
| Connection Disconnected | Network lost | "Connection lost. Try reconnecting." | Reset to discovery state |
| Payload Send Failed | API error | "Failed to send HELLO. Try again." | Retry button |
| Payload Receive Error | Malformed bytes | "Received malformed message." | Log, display error |
| ACK Nonce Mismatch | ACK nonce != HELLO nonce | "ACK nonce mismatch (expected X, got Y)." | Log, display error |

All errors logged to Logcat with full stack traces.

---

## 10. ACCEPTANCE CRITERIA CHECKLIST

Before claiming success:

- [ ] APK builds without warnings or errors
- [ ] APK installs on Phone A without errors
- [ ] APK installs on Phone B without errors
- [ ] App launches on both phones
- [ ] Phone A can select "Advertiser" role
- [ ] Phone B can select "Discoverer" role
- [ ] Phone A advertising starts (status shows "Advertising...")
- [ ] Phone B discovery starts (status shows "Searching...")
- [ ] Phone B discovers Phone A within 30 seconds
- [ ] Connection request appears on both phones with authentication digits
- [ ] Both users verify codes match
- [ ] Both users tap "Accept"
- [ ] Connection established (status changes to "Connected")
- [ ] "Send HELLO" button becomes enabled on Phone A
- [ ] Phone A sends HELLO message
- [ ] Phone B receives and displays exact HELLO content
- [ ] Phone B sends ACK
- [ ] Phone A receives ACK and verifies nonce
- [ ] Phone A displays "Application ACK received"
- [ ] All latencies are measured and recorded
- [ ] No internet connectivity used (verified offline)
- [ ] Test repeatable (success on multiple trials)
- [ ] Device info recorded for both phones
- [ ] No fabricated results in measurement table

---

## DELIVERABLES

1. ✅ Android project with complete source code
2. ✅ APK file (debug or signed release)
3. ✅ Build instructions (gradle commands)
4. ✅ Permissions manifest (exact list required)
5. ✅ Installation guide (ADB commands)
6. ✅ Testing procedure (step-by-step for two phones)
7. ✅ Device compatibility template (blank form)
8. ✅ Measurement results template (blank form with all fields)
9. ✅ Troubleshooting guide
10. ✅ Known limitations document

**No success claimed until**: APK is installed on two physical phones AND HELLO/ACK exchange is demonstrated with real measurements recorded.
