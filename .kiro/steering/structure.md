# Repository structure

| Path | Purpose |
|---|---|
| `android-app/` | Gradle project for the Android application. Module `:app`, plus `:protocol` included from `../protocol`. |
| `android-app/app/src/main/java/com/afternet/transport/` | BLE transport: `NativeBleTransport`, `OutgoingConnectionPolicy` is in protocol, `GattOperationQueue`, `TransportManager`, `BleCapabilities`, debug-only `DevTransferFaults`. |
| `android-app/app/src/main/java/com/afternet/messaging/` | Receiver (`IncomingMessageHandler`) and sender (`OutgoingDelivery`) state machines. |
| `android-app/app/src/main/java/com/afternet/storage/` | Room database, entities, DAOs, `ReportRepository`. |
| `android-app/app/src/main/java/com/afternet/ui/` | Compose screens. The diagnostics screen is developer-facing and must move to debug builds. |
| `android-app/app/src/main/java/com/afternet/devtest/` | Developer test driver. Debug-only. |
| `protocol/src/main/kotlin/com/afternet/protocol/` | Wire format, envelope, frames, policy, routing planning, delivery states, outgoing connection policy. |
| `protocol/src/test/kotlin/` | JVM unit tests for the protocol module. |
| `docs/` | Protocol specification, networking architecture, iOS interoperability design, threat model (`SECURITY_THREAT_MODEL.md`), ADRs in `docs/adr/`. |
| `docs/validation/` | Physical-device evidence. One folder per test date and device pair. Sanitised. `SCREENSHOT_REVIEW.md` records the privacy review of images. |
| `.kiro/specs/` | Master spec (`afternet/`) plus domain specs (`android-application/`, `ble-reliability/`, `emergency-messaging/`, `offline-routing/`, `local-gateway/`, `android-release/`, `ios-interoperability/`). Keep synchronised with evidence. |
| `.kiro/steering/` | Product, technical and structural guidance for Kiro sessions. |
| `.kiro/hooks/` | Kiro IDE hook (`protocol-tests-on-save.json`). |
| `AGENTS.md` and `.agents/` | Antigravity-native project guide, rules (`.agents/rules/`), reusable skills (`.agents/skills/`), and verified lifecycle hooks (`.agents/hooks.json`). Synchronized with `.kiro/`. |
| `scripts/` | Verified test and hook automation scripts (`run-protocol-tests.ps1`, `hooks/`). |
| `.github/workflows/` | CI workflow for the debug APK. Not yet run on GitHub. |
| `android-poc/` | Earlier Nearby Connections proof of concept. Reference only. |

Files that must not be committed: keystores, `local.properties`, `*.db`, `*.apk`, raw `continuous-*.txt` captures, and the personal notes file listed in `.gitignore`.
