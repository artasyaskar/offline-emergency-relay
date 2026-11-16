# AFTERNET POC: Two-Phone Nearby Connections Proof-of-Concept

**Status**: Development / Proof-of-Concept (not production-ready)

**Objective**: Validate that two Android phones can communicate directly using Google Nearby Connections without internet access.

---

## Quick Start

### 1. Build the APK

```bash
cd android-poc
./gradlew clean build
```

Output: `app/build/outputs/apk/debug/app-debug.apk`

### 2. Install on Two Phones

```bash
# Phone A
adb -s <DEVICE_A> install app/build/outputs/apk/debug/app-debug.apk

# Phone B
adb -s <DEVICE_B> install app/build/outputs/apk/debug/app-debug.apk
```

### 3. Run Test

See: [TESTING_GUIDE.md](TESTING_GUIDE.md)

**Key steps**:
- Phone A: Select "Advertiser" role, start advertising
- Phone B: Select "Discoverer" role, start discovery
- Both: Verify authentication codes match, accept connection
- Phone A: Send HELLO
- Phone B: Receive HELLO, send ACK
- Phone A: Receive ACK

---

## Documentation

| Document | Purpose |
|----------|---------|
| [POC_SPECIFICATION.md](../POC_SPECIFICATION.md) | Detailed specification and acceptance criteria |
| [BUILD_INSTRUCTIONS.md](BUILD_INSTRUCTIONS.md) | How to build APK from source |
| [TESTING_GUIDE.md](TESTING_GUIDE.md) | Step-by-step testing procedure for two phones |
| [EXPERIMENT_RESULTS_TEMPLATE.md](EXPERIMENT_RESULTS_TEMPLATE.md) | Blank template for recording test results |
| [KNOWN_LIMITATIONS.md](KNOWN_LIMITATIONS.md) | What this POC does NOT include |
| [TROUBLESHOOTING.md](TROUBLESHOOTING.md) | Common issues and solutions |

---

## Project Structure

```
android-poc/
├── app/
│   └── src/main/
│       ├── java/com/afternet/poc/
│       │   ├── MainActivity.kt
│       │   ├── MainScreen.kt
│       │   ├── nearby/
│       │   │   └── NearbyConnectionsManager.kt
│       │   └── ui/theme/
│       │       ├── Theme.kt
│       │       └── Type.kt
│       └── AndroidManifest.xml
├── build.gradle.kts
├── settings.gradle.kts
├── README.md (this file)
├── BUILD_INSTRUCTIONS.md
├── TESTING_GUIDE.md
├── EXPERIMENT_RESULTS_TEMPLATE.md
├── KNOWN_LIMITATIONS.md
└── TROUBLESHOOTING.md
```

---

## Requirements

### Development Environment

- Android Studio 2023.1.0+
- Android SDK Platform 36 (Android 16)
- Android SDK Platform 26 (Android 8.0)
- Gradle 8.0+
- Java 17 JDK

### Target Devices

- **Minimum**: Android 8.0 (API 26)
- **Target**: Android 16 (API 36)
- **Required**: Google Play Services 18.9.0+
- **Required**: Bluetooth or Wi-Fi hardware
- **Tested on**: Realme, Samsung, Infinix (actual models pending verification)

---

## Key Features

✅ **Implemented**:
- Google Nearby Connections P2P_CLUSTER strategy
- Peer advertising and discovery
- Authentication with visual code comparison
- Explicit connection acceptance by both devices
- Byte payload transmission (HELLO/ACK protocol)
- Application-level message delivery verification
- Latency measurement with monotonic clock
- Error handling and logging
- Permission management
- Jetpack Compose UI

❌ **NOT Implemented** (deferred):
- Room database / message persistence
- Multi-hop relay logic
- Protobuf serialization
- Cryptographic signatures
- Emergency SOS UI
- Gateway integration
- Cloud sync
- AI features

---

## Architecture

### Transport Layer
- **Primary**: Google Nearby Connections (P2P_CLUSTER strategy)
- **Internal Transport**: Nearby Connections selects Bluetooth or Wi-Fi automatically
- **Range**: ~100m theoretical, 10-50m realistic (environment-dependent)

### Message Protocol
Simple ASCII format (not production-ready):
- HELLO format: `HELLO:<random_8_char_nonce>`
- ACK format: `ACK:<matching_nonce>`

### State Management
- Kotlin Flow-based status updates
- Jetpack Compose UI recomposition
- Shared StateFlow for bidirectional communication

---

## Building from Source

### Prerequisites

```bash
# Verify Java 17
java -version

# Verify Gradle
gradle --version

# Android SDK Platform 36 installed
$ANDROID_SDK/bin/sdkmanager --list | grep "android-36"
```

### Build Steps

```bash
cd android-poc

# Clean and build
./gradlew clean build

# Or build debug APK directly
./gradlew assembleDebug

# Check for warnings/errors
./gradlew lintDebug
```

### Output

- Debug APK: `app/build/outputs/apk/debug/app-debug.apk` (~5-8 MB)

---

## Testing

### Prerequisites

- Two Android phones with:
  - API 26+ (Android 8.0+)
  - Google Play Services installed
  - Bluetooth enabled
  - Wi-Fi enabled
  - USB debugging enabled
  - Permissions: Bluetooth, Wi-Fi, Location (for Android 11 and below)

### Test Procedure

1. **Install APK**:
   ```bash
   adb install app/build/outputs/apk/debug/app-debug.apk
   ```

2. **Disable internet** (test must be offline):
   - Disable mobile data
   - Disconnect WiFi with internet OR connect to local WiFi without internet

3. **Run test** (see [TESTING_GUIDE.md](TESTING_GUIDE.md)):
   - Phone A: Advertiser role
   - Phone B: Discoverer role
   - Exchange HELLO/ACK
   - Record measurements

4. **Record results** (see [EXPERIMENT_RESULTS_TEMPLATE.md](EXPERIMENT_RESULTS_TEMPLATE.md))

---

## Success Criteria

✅ **Test PASSES if**:
- Phone B discovers Phone A within 30 seconds
- Authentication codes match on both devices
- Both devices explicitly accept connection
- Phone A sends HELLO with random nonce
- Phone B receives message without corruption
- Phone B sends ACK with matching nonce
- Phone A receives ACK and verifies nonce
- **All of the above without internet connectivity**
- Test repeatable (at least 1 successful trial)

❌ **Test FAILS if**:
- Any required condition above not met
- Internet connectivity detected during test
- Latencies exceed targets by >50%
- Messages corrupted or garbled
- Authentication codes don't match

---

## Permissions Required

```xml
<!-- Android 12 and below -->
<uses-permission android:name="android.permission.BLUETOOTH" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.BLUETOOTH_ADMIN" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" android:maxSdkVersion="32" />
<uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" android:maxSdkVersion="32" />

<!-- Android 13+ -->
<uses-permission android:name="android.permission.BLUETOOTH_SCAN" />
<uses-permission android:name="android.permission.BLUETOOTH_ADVERTISE" />
<uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />
<uses-permission android:name="android.permission.NEARBY_WIFI_DEVICES" />

<!-- General -->
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.ACCESS_WIFI_STATE" android:maxSdkVersion="32" />
<uses-permission android:name="android.permission.CHANGE_WIFI_STATE" android:maxSdkVersion="32" />

<!-- Android 17+ (API 37) -->
<uses-permission android:name="android.permission.ACCESS_LOCAL_NETWORK" />
```

---

## Limitations

**See [KNOWN_LIMITATIONS.md](KNOWN_LIMITATIONS.md) for comprehensive list.**

**Key points**:
- **No persistence**: Messages lost if app closed
- **No relaying**: Cannot forward through third phone (direct P2P only)
- **No encryption**: Messages sent in plain text at app level
- **Offline only**: No internet-based fallback
- **Background limited**: Relay stops if app backgrounded
- **No signatures**: No cryptographic message verification

---

## Troubleshooting

For common issues, see [TROUBLESHOOTING.md](TROUBLESHOOTING.md):
- Build failures
- Installation issues
- Runtime crashes
- Permission errors
- Networking problems
- Logcat debugging

---

## Next Milestones (Post-POC)

1. **Three-Phone Relay** (add Phone C, test forwarding)
2. **Message Persistence** (add Room database)
3. **Laptop Gateway** (connect to FastAPI backend)
4. **Complete AFTERNET** (emergency SOS UI + dashboard)

---

## Project Status

| Milestone | Status | Completion |
|-----------|--------|-----------|
| Two-phone POC | In Progress | ~ 80% |
| Build & install | Complete | 100% |
| UI & controls | Complete | 100% |
| Nearby Connections integration | Complete | 100% |
| Authentication flow | Complete | 100% |
| Message protocol | Complete | 100% |
| Testing on real devices | **PENDING** | 0% |
| Three-phone relay | Planned | 0% |
| Gateway integration | Planned | 0% |

---

## Contributing

This is a research proof-of-concept. Contributions focused on:
- ✅ Bug fixes
- ✅ Documentation improvements
- ✅ Permission handling
- ✅ Error messages
- ❌ Feature additions (defer to main development)

---

## License

[Determined by parent AFTERNET project - see LICENSE](../LICENSE)

---

## Contact & Support

For issues or questions:
1. Check [TROUBLESHOOTING.md](TROUBLESHOOTING.md)
2. Review Logcat output: `adb logcat com.afternet.poc`
3. Verify device requirements and permissions
4. Report issue with device model, Android version, and full logcat dump

---

**Version**: 0.1.0-poc
**Last Updated**: October 31, 2026
**Status**: Development / Proof-of-Concept

⚠️ **NOT FOR PRODUCTION USE** - This is a research prototype for validating technology feasibility.
