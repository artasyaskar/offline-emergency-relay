# AFTERNET

An open, cross-platform, internet-independent emergency communication protocol for participating Android and iOS devices. It uses native Bluetooth LE GATT and store-carry-forward routing.

> The emergency report must survive even when the network fails.

**Status:** active development (`v0.3.0-beta`). The Android app, platform-independent Kotlin protocol core, multi-hop store-carry-forward routing engine, and internet-independent local emergency gateway (FastAPI/SQLite + offline React/TypeScript dashboard) build and pass `53/53` automated tests (including a 20-scenario 3-node `A → B → C` **SOFTWARE SIMULATION**). Direct native BLE GATT message transfer, Room persistence, and `ACK_STORED` have been physically validated on specific Android pairs (`docs/validation/`); physical 3-phone multi-hop and phone-to-laptop LAN validation remain pending. Background relay and iOS are deferred. See [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md) and [docs/RELEASE_AND_INSTALLATION_GUIDE.md](docs/RELEASE_AND_INSTALLATION_GUIDE.md).

## What AFTERNET is and is not

- It is a protocol and an app. Two devices can exchange data only when both run a compatible AFTERNET app.
- It works without internet or mobile data, within Bluetooth range, through phones that carry reports for each other.
- It does not reach phones without AFTERNET. Universal public alerts need carrier-level Cell Broadcast, which is outside this project.
- A message reaching another phone is not rescue. Only an acknowledgement from an authorized responder means that.

## Repository layout

| Path | What it is |
|---|---|
| `android-app/` | Android application (Gradle root, `com.afternet`, `v0.3.0-beta`). Module `:app`. |
| `protocol/` | Platform-independent protocol core in Kotlin (envelope, frames, bodies, rules, routing). |
| `gateway/backend/` | Internet-independent local emergency gateway (Python FastAPI + SQLite + pytest). |
| `gateway/dashboard/` | Offline-capable responder incident dashboard (React + TypeScript + Vite, zero external CDNs). |
| `docs/AFTERNET_PROTOCOL.md` | Wire format and rules any implementation must follow. |
| `docs/NETWORKING_ARCHITECTURE.md` | Layers, transports, compatibility claims, validation matrix. |
| `docs/IOS_INTEROPERABILITY.md` | iOS CoreBluetooth design, permissions, background limits. |
| `docs/SECURITY_THREAT_MODEL.md` | Trust boundaries, threat analysis, and honest v1 security disclosures. |
| `docs/RELEASE_AND_INSTALLATION_GUIDE.md` | Ordinary-user APK install guide, externalized release signing, local gateway runbook, and sanitized Git export strategy. |
| `docs/validation/` | Sanitised physical-device validation records. |
| `.kiro/` | Kiro project specs, steering, and IDE hooks (synchronized with `.agents/`). |
| `AGENTS.md` & `.agents/` | Antigravity-native project guide, engineering rules, reusable skills, and verified hooks. |
| `android-poc/` | Original two-phone Google Nearby PoC. Kept as reference. Not part of the main app. |
| `POC_SPECIFICATION.md` | Acceptance criteria for the original PoC. |
| `.github/workflows/build-apk.yml` | CI verification for Android tests, lint, debug/release APKs, FastAPI pytest, and React build. |

## Build

See [BUILD_INSTRUCTIONS.md](BUILD_INSTRUCTIONS.md). Short form (Windows PowerShell, JDK 17 and Android SDK installed):

```powershell
cd android-app
.\gradlew.bat :app:assembleDebug --no-daemon
```

Output: `android-app\app\build\outputs\apk\debug\app-debug.apk`.

## Compatibility status

Three statuses are kept separate. Physical validation applies strictly to the specific pairs documented in `docs/validation/` and never implies universal compatibility.

| Pair | Designed | Implemented | Physically validated |
|---|---|---|---|
| Android to Android (native BLE GATT, direct) | Yes | Yes | Pair-level only: realme Note 50 ↔ itel A50C/A669L, realme Note 50 ↔ SEGO Note 70, realme Note 50 ↔ Samsung Galaxy A21s (`docs/validation/`). Rotating-address mitigation physical re-test pending. |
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
