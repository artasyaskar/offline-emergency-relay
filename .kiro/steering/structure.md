# Repository structure

| Path | Purpose |
|---|---|
| `protocol/src/main/kotlin/com/afternet/protocol/` | Pure Kotlin/JVM core: wire constants, frames, SHA-256 envelope, ECDSA `MessageCrypto`, `OfflineRelayPacket`, ISO/IEC 18004 `QrMatrix`, `EmergencyIntelligence`, routing budgets, `OutgoingConnectionPolicy`. |
| `protocol/src/test/kotlin/com/afternet/protocol/` | JVM unit tests & golden vector verification (`ProtocolCoreTest`, `OutgoingConnectionPolicyTest`, `OfflineRelayAndQrTest`). |
| `android-app/` | Canonical Android Gradle root (`:app`, includes `../protocol`). |
| `android-app/app/src/main/java/com/afternet/transport/` | Native BLE transport (`NativeBleTransport`, `BleRadioLifecyclePolicy`, `GattOperationQueue`, `BleCapabilities`, `TransportManager`, debug-only `DevTransferFaults`). |
| `android-app/app/src/main/java/com/afternet/messaging/` | Routing state machines (`OutgoingDelivery`, `IncomingMessageHandler`) & air-gap packet verifier (`AirGapPacketImporter`). |
| `android-app/app/src/main/java/com/afternet/storage/` | Room v5 database (`AfternettDatabase`, entities, DAOs, `ReportRepository`), `AppPreferences` (`MedicalProfile`, `CachedAdvisory`, auto-relay/alert toggles), `DeviceSigningKey`. |
| `android-app/app/src/main/java/com/afternet/gateway/` | Local LAN HTTP client (`LocalGatewayClient`) & UDP `8766` station auto-discovery. |
| `android-app/app/src/main/java/com/afternet/service/` | User-controlled `RelayService` (`connectedDevice` foreground service). |
| `android-app/app/src/main/java/com/afternet/util/` | Physical survival (`EmergencyBeacon`), power health (`PowerHealth`), and incoming alerts + wake lock (`IncomingSosAlertNotifier` + `BriefWakeLock` + `res/raw/sos_alert_3khz.wav`). |
| `android-app/app/src/main/java/com/afternet/ui/` | Jetpack Compose Material 3 product UI, Urdu RTL, `QrCodeCanvas`, `RescueBeaconDialog`, and debug-only `DiagnosticsScreen`. |
| `gateway/backend/` | FastAPI + WAL SQLite gateway (`app/`), `mcp_server.py` (Kiro stdio MCP server), UDP `8766` responder, offline APK distribution endpoint, `run_gateway.ps1`, and `tests/test_gateway.py`. |
| `gateway/dashboard/` | Offline-capable React + TypeScript PWA (`src/`, `public/sw.js`, `public/manifest.webmanifest`): Responder Console (Light/Dark/Blackout OLED, SVG `TacticalMapPanel`, `QrCodeSvg`, `MobileAppModal.tsx`, `SITREP`) & Citizen SOS Portal (`?mode=sos`) with offline QR outbox + `[SAFE CHECK-IN]` lookup. |
| `LAUNCH-AFTERNET.bat` / `launch-afternet.sh` | 1-click zero-cloud station launchers (Windows / macOS & Linux) starting FastAPI + React PWA (`scripts/launch-station.ps1`). |
| `ios/AfternetIOS/` | Authored native Swift CoreBluetooth + CryptoKit package aligned with `docs/protocol-test-vectors-v1.json` (awaits macOS/Xcode + iPhone hardware). |
| `docs/` | Normative specs, ADRs, `protocol-test-vectors-v1.json`, `KIROWEEN_SUBMISSION.md`, `RELEASE_AND_INSTALLATION_GUIDE.md`, `DEMO_AND_SUBMISSION_GUIDE.md`, screenshots, and sanitized `validation/`. |
| `.kiro/` | Synchronized Kiro master/domain `specs/`, `steering/`, automated `hooks/`, and `settings/mcp.json`. |
| `.agents/` | Antigravity-native project rules, skills, and verified lifecycle hooks synchronized with `.kiro/`. |
| `scripts/` | Verified test, release signing, offline verification (`verify-all-offline.ps1`), and hook automation scripts. |
| `.github/workflows/` | CI workflow verifying Android tests/lint/debug/release + FastAPI pytest + Vite dashboard build. |
| `android-poc/` | Legacy two-phone Nearby Connections proof of concept (reference only; excluded from product build). |

Files that must never be committed: keystores, `local.properties`, `*.db`, `*.apk`, raw captures, and personal notes listed in `.gitignore`.
