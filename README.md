# AFTERNET

An open, cross-platform, internet-independent emergency communication protocol for participating Android and iOS devices. It uses native Bluetooth LE GATT and store-carry-forward routing.

> The emergency report must survive even when the network fails.

**Status:** development. The Android app builds. Bluetooth communication between phones has not been tested yet. iOS is designed but not implemented. See [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md).

## What AFTERNET is and is not

- It is a protocol and an app. Two devices can exchange data only when both run a compatible AFTERNET app.
- It works without internet or mobile data, within Bluetooth range, through phones that carry reports for each other.
- It does not reach phones without AFTERNET. Universal public alerts need carrier-level Cell Broadcast, which is outside this project.
- A message reaching another phone is not rescue. Only an acknowledgement from an authorized responder means that.

## Repository layout

| Path | What it is |
|---|---|
| `android-app/` | Android application (Gradle root). Module `app/`. |
| `protocol/` | Platform-independent protocol core in Kotlin (envelope, frames, bodies, rules). |
| `docs/AFTERNET_PROTOCOL.md` | Wire format and rules any implementation must follow. |
| `docs/NETWORKING_ARCHITECTURE.md` | Layers, transports, compatibility claims, validation matrix. |
| `docs/IOS_INTEROPERABILITY.md` | iOS CoreBluetooth design, permissions, background limits. |
| `.kiro/specs/afternet/` | Kiro spec: requirements, design, tasks. |
| `android-poc/` | Original two-phone Google Nearby PoC. Kept as reference. Not part of the main app. |
| `POC_SPECIFICATION.md` | Acceptance criteria for the original PoC. |
| `.github/workflows/build-apk.yml` | Cloud debug APK build. |

## Build

See [BUILD_INSTRUCTIONS.md](BUILD_INSTRUCTIONS.md). Short form (Windows PowerShell, JDK 17 and Android SDK installed):

```powershell
cd android-app
.\gradlew.bat :app:assembleDebug --no-daemon
```

Output: `android-app\app\build\outputs\apk\debug\app-debug.apk`.

## Compatibility status

Three statuses are kept separate. None of the rows below is validated yet.

| Pair | Designed | Implemented | Physically validated |
|---|---|---|---|
| Android to Android (native BLE GATT) | Yes | Yes | No |
| Android to iPhone | Yes | No | No |
| iPhone to iPhone | Yes | No | No |

The first physical test matrix is realme Note 50, SEGO Note 70 and Samsung Galaxy A21s. Results will be recorded under `docs/validation/`.

## Design principles

1. **Local first.** An SOS is saved on the phone before any networking.
2. **No central server.** Core functions do not depend on the internet.
3. **Honest status.** Peer storage is not reported as rescue.
4. **Cross-platform by design.** Compatibility comes from protocol negotiation and runtime capability checks, never from manufacturer or model names.
5. **No hidden background claims.** Background relay is limited by the OS and shown as such.

## License

See [LICENSE](LICENSE).
