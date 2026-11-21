# AFTERNET

An offline-first, peer-to-peer emergency communication and store-carry-forward networking **prototype** for participating Android devices and an internet-independent local emergency gateway. Built on native Bluetooth Low Energy (BLE GATT), transactional Room SQLite persistence, binary spray-and-wait multi-hop routing, and a local FastAPI + React responder console.

> **The emergency report must survive even when the network fails.**

**Current release:** `v0.3.0-beta` (`versionCode = 3`, `com.afternet`) — **54 / 54 automated tests passing** (`19` protocol, `29` Android Room/routing/gateway/UI, `6` FastAPI pytest), `0` Android Lint errors/fatal, debug APK (`17.22 MB`) and R8-minified unsigned release APK (`2.13 MB`) built and verified, plus the `2026-11-21` **two-phone physical validation (`Realme Note 50 → Itel A50C` over wireless native BLE GATT + `Itel A50C → Laptop FastAPI Gateway` over USB ADB TCP bridge `adb reverse tcp:8765`)** documented under [`docs/validation/2026-11-21-two-phone-offline-gateway/`](docs/validation/2026-11-21-two-phone-offline-gateway/README.md). Independent wireless Wi-Fi LAN gateway validation, three-phone hardware routing, and maintainer keystore signing remain pending. See [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md) and [docs/DEMO_AND_SUBMISSION_GUIDE.md](docs/DEMO_AND_SUBMISSION_GUIDE.md).

---

## What AFTERNET Is — and Is Not

- **Local-first:** Creating and saving an SOS writes to local Room SQLite immediately and never depends on internet, mobile data, servers, or nearby peers.
- **Opportunistic peer relay:** Participating Android phones running AFTERNET discover each other over native BLE GATT, exchange paginated message inventories (`INVENTORY` / `INVENTORY_REQUEST`), persist reports transactionally before sending `ACK STORED`, and carry reports onward using binary spray-and-wait copy conservation.
- **Internet-independent local gateway:** When a carrying phone reaches a laptop running the AFTERNET local gateway on an isolated Wi-Fi or hotspot (no internet required), it explicitly uploads stored reports over private RFC 1918 LAN HTTP to SQLite and a zero-CDN React/TypeScript responder dashboard.
- **Honest status semantics:** Saving locally, reaching a nearby peer (`RECEIVED_BY_PEER`), forwarding (`FORWARDED`), or reaching a local gateway (`RECEIVED_BY_GATEWAY`) is **never** presented as rescue confirmation. Only an explicit responder action sets `ACKNOWLEDGED_BY_RESPONDER`.
- **Not a public alert system:** AFTERNET communicates only between participating apps; it does not replace carrier Cell Broadcast or emergency 911/112 infrastructure.

---

## System Architecture

```mermaid
flowchart TB
    L3["Layer 3 — Product UI & App State\nJetpack Compose (Material 3, offline Manrope/Inter/Roboto Mono, Urdu RTL)\nRoom SQLite v4 (messages, copy_state, peer_deliveries, relay_events)"]
    L2["Layer 2 — Platform-Independent Protocol Core (protocol/, pure Kotlin/JVM)\nEnvelope (SHA-256) · Fragmenter/Reassembler · HELLO/MESSAGE/ACK/NACK/INVENTORY\nMessagePolicy · Binary Spray-and-Wait Routing · OutgoingConnectionPolicy"]
    L1["Layer 1 — Transports\nPrimary: Native Android BLE GATT (Client + Server + Advertiser + Scanner)\nOpt-in LAN Sync: LocalGatewayClient (RFC 1918 private LAN only)"]
    L0["Layer 0 — Platform & Local Gateway\nAndroid BLE APIs (minSdk 26, targetSdk 36) · Room SQLite\nLaptop Gateway: FastAPI + WAL SQLite + Offline React/TypeScript Dashboard"]

    L3 --> L2 --> L1 --> L0
```

---

## Honest Verification Matrix

AFTERNET keeps **Physical-Device Validation**, **Automated Software Simulation**, **Automated Unit/UI Tests**, and **Deferred** work strictly separated.

| Capability | Verification Tier | Evidence |
|---|---|---|
| Platform-independent wire protocol (`protocol/`): framing, SHA-256 envelopes, codecs, paginated `INVENTORY`/`INVENTORY_REQUEST`, budgets, `OutgoingConnectionPolicy` | `AUTOMATED_TESTED` (`19/19`) | [`ProtocolCoreTest.kt`](protocol/src/test/kotlin/com/afternet/protocol/ProtocolCoreTest.kt), [`OutgoingConnectionPolicyTest.kt`](protocol/src/test/kotlin/com/afternet/protocol/OutgoingConnectionPolicyTest.kt) |
| Direct Android-to-Android native BLE GATT transfer, Room commit before `ACK STORED`, `DUPLICATE_STORED`, binary spray split | `PHYSICALLY_VALIDATED` *(two-phone `v0.3.0-beta` on `2026-11-21` + earlier `v0.1.0-alpha` pairs)* | [`2026-11-21`](docs/validation/2026-11-21-two-phone-offline-gateway/README.md) (`realme Note 50 ↔ itel A50C`), [`docs/validation/`](docs/validation/README.md) (`realme ↔ SEGO Note 70`, `realme ↔ Samsung Galaxy A21s`) |
| Room v1 → v2 → v3 → v4 additive persistence (`relay_events`, atomic rollback, dedup, conflict protection) | `AUTOMATED_TESTED` (`7/7`) & `PHYSICALLY_VALIDATED` (`v2 -> v4` upgrade) | [`ReportRepositoryRoomTest.kt`](android-app/app/src/test/java/com/afternet/storage/ReportRepositoryRoomTest.kt), [`2026-11-21` DB summary](docs/validation/2026-11-21-two-phone-offline-gateway/db-verification-summary.txt) |
| Multi-hop `A → B → C` store-carry-forward routing (20 scenarios on 3 independent persistent Room SQLite DBs) | `AUTOMATED_TESTED` (**SOFTWARE SIMULATION**; physical 3-phone test pending) | [`ThreeNodeRoutingSimulationTest.kt`](android-app/app/src/test/java/com/afternet/routing/ThreeNodeRoutingSimulationTest.kt), [`ADR 0002`](docs/adr/0002-multi-hop-routing-and-budget-conservation.md) |
| Android product UI (Onboarding, Home, Create SOS, Reports, Incident Details, Nearby & Relay, Settings, Urdu RTL, debug-gated Diagnostics) | `AUTOMATED_TESTED` (`12/12`, `0` Lint errors) & `PHYSICALLY_VALIDATED` (`v0.3.0-beta` two-phone capture) | [`AfternetUiAndScreenshotTest.kt`](android-app/app/src/test/java/com/afternet/ui/AfternetUiAndScreenshotTest.kt), [`docs/validation/2026-11-21-two-phone-offline-gateway/`](docs/validation/2026-11-21-two-phone-offline-gateway/README.md) |
| Local Emergency Gateway (FastAPI + SQLite), Offline React/TypeScript Dashboard, and Android `LocalGatewayClient` | `AUTOMATED_TESTED` (`6/6` + `3/3`) & `PHYSICALLY_VALIDATED` *(live Itel upload via USB ADB TCP bridge `adb reverse tcp:8765`, radios off; isolated wireless hotspot test pending)* | [`test_gateway.py`](gateway/backend/tests/test_gateway.py), [`LocalGatewayClientTest.kt`](android-app/app/src/test/java/com/afternet/gateway/LocalGatewayClientTest.kt), [`2026-11-21`](docs/validation/2026-11-21-two-phone-offline-gateway/README.md) |
| R8-minified & resource-shrunk release packaging (`2.13 MB`, debug diagnostics stripped) | `AUTOMATED_TESTED` *(unsigned; signed release awaits maintainer's external keystore)* | [`scripts/build-signed-release.ps1`](scripts/build-signed-release.ps1), [`docs/RELEASE_AND_INSTALLATION_GUIDE.md`](docs/RELEASE_AND_INSTALLATION_GUIDE.md) |
| Background BLE foreground service (`RelayService`) | `DEFERRED` (foreground-only today) | Milestone 6 |
| Native iOS CoreBluetooth interoperability | `BLOCKED / DEFERRED` (design spec only; requires macOS, Xcode, iPhone) | [`docs/IOS_INTEROPERABILITY.md`](docs/IOS_INTEROPERABILITY.md) |

---

## Physical Hardware Screenshots (`2026-11-21`, `v0.3.0-beta`, Synthetic Test Data)

Captured on real Android hardware during the [`2026-11-21`](docs/validation/2026-11-21-two-phone-offline-gateway/README.md) two-phone validation (`Realme Note 50 → Itel A50C` over wireless native BLE GATT; `Itel A50C → Laptop FastAPI Gateway` over USB ADB TCP bridge `adb reverse tcp:8765`, phone radios OFF):

| Realme: Offline Save (`SAVED_LOCALLY`) | Realme: Peer Confirmed (`ACK STORED`) | Itel: Carried BLE Copy (`hops=7, copies=8`) | Itel: Gateway Sync Confirmed | Itel: Incident Detail (`At local gateway`) |
|---|---|---|---|---|
| ![Realme SOS Saved](docs/validation/2026-11-21-two-phone-offline-gateway/realme-01-sos-saved.png) | ![Realme Peer Stored](docs/validation/2026-11-21-two-phone-offline-gateway/realme-02-peer-stored.png) | ![Itel BLE Received](docs/validation/2026-11-21-two-phone-offline-gateway/itel-01-received-ble.png) | ![Itel Gateway Synced](docs/validation/2026-11-21-two-phone-offline-gateway/itel-02-gateway-synced.png) | ![Itel Detail Gateway](docs/validation/2026-11-21-two-phone-offline-gateway/itel-03-detail-at-gateway.png) |

## Automated UI Pixel Renders (`v0.3.0-beta`, Synthetic Test Data)

Rendered directly from the production Jetpack Compose UI via automated pixel capture (`AfternetUiAndScreenshotTest`, synthetic data only):

| Onboarding | Home (Light) | Create SOS | Nearby & Relay (Dark) | Urdu RTL |
|---|---|---|---|---|
| ![Onboarding](docs/screenshots/android/01-onboarding-light.png) | ![Home Light](docs/screenshots/android/02-home-light.png) | ![Create SOS](docs/screenshots/android/04-create-sos-light.png) | ![Nearby Dark](docs/screenshots/android/06-nearby-active-dark.png) | ![Urdu RTL](docs/screenshots/android/09-home-urdu-rtl.png) |

Live local React responder dashboard views (`Empty`, `RECEIVED_BY_GATEWAY`, and `ACKNOWLEDGED_BY_RESPONDER`) are served at `http://127.0.0.1:8765` from the offline FastAPI bundle when running the demo locally (see [`docs/DEMO_AND_SUBMISSION_GUIDE.md`](docs/DEMO_AND_SUBMISSION_GUIDE.md)).

---

## Quickstart

### 1. Run Automated Verification Suites (Windows PowerShell)

```powershell
# Pure Kotlin protocol core (19 tests)
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\run-protocol-tests.ps1

# Android Room, 3-node software simulation, gateway client, Compose UI, Lint & APKs
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.21.9-hotspot'
$env:ANDROID_HOME = "$env:USERPROFILE\Android\Sdk"
Set-Location android-app
.\gradlew.bat :protocol:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease --no-daemon

# FastAPI + SQLite Local Emergency Gateway (6 tests)
Set-Location ..\gateway\backend
.\.venv\Scripts\python.exe -m pytest -v tests\test_gateway.py
```

### 2. Build a Signed Distributable Release APK (External Keystore Only)

Never commit keystores or passwords to Git. Run the interactive release builder (keeps the keystore strictly outside the repository, verifies with `apksigner verify --verbose`, checks `aapt2 dump badging`, and prints the signed SHA-256):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\build-signed-release.ps1
```

Ordinary-user installation instructions (no Android Studio, ADB, or USB debugging required) are in [`docs/RELEASE_AND_INSTALLATION_GUIDE.md`](docs/RELEASE_AND_INSTALLATION_GUIDE.md).

### 3. Run the Internet-Independent Local Emergency Gateway & Dashboard

```powershell
# Build the zero-CDN offline React bundle (once, or after dashboard edits)
Set-Location gateway\dashboard
npm install
npm run build

# Start FastAPI on 0.0.0.0:8765 (prompts cleanly for optional responder token; prints 127.0.0.1, private LAN IPv4s & Firewall status)
powershell -NoProfile -ExecutionPolicy Bypass -File ..\backend\run_gateway.ps1 -PromptResponderToken
```

---

## Security Disclosure & Known Limitations (Protocol v1)

- **Use synthetic data for demonstrations:** Protocol v1 is an early-stage engineering product, not certified public emergency infrastructure.
- **Unencrypted local storage:** Room SQLite (Android) and SQLite (laptop gateway) are currently unencrypted at rest (Android databases and preferences are excluded from OS cloud backups via `backup_rules.xml` / `data_extraction_rules.xml`).
- **Plaintext wireless/LAN payloads:** BLE GATT characteristics carry plaintext JSON; opt-in local gateway uploads use cleartext HTTP strictly on private RFC 1918 / link-local / `.local` Wi-Fi networks (`LocalGatewayClient` blocks public cleartext HTTP URLs).
- **Integrity without sender authentication:** SHA-256 protects payload integrity and detects conflicting duplicates, but does not prove cryptographic sender identity. Responders must treat incoming reports as unverified until signatures are added.
- **Foreground-only BLE:** Discovery, heartbeats, and relay run while the app is open in the foreground.

See [`docs/SECURITY_THREAT_MODEL.md`](docs/SECURITY_THREAT_MODEL.md) for the complete trust-boundary analysis.

---

## Repository Layout

| Path | Responsibility |
|---|---|
| [`android-app/`](android-app/) | Canonical Android Gradle root (`com.afternet`, Kotlin, Compose, Room v4, Native BLE GATT, `LocalGatewayClient`). |
| [`protocol/`](protocol/) | Platform-independent Kotlin/JVM wire protocol (`:protocol`). Zero Android dependencies. |
| [`gateway/backend/`](gateway/backend/) | Internet-independent FastAPI + WAL SQLite local gateway, `run_gateway.ps1`, and `pytest` acceptance suite. |
| [`gateway/dashboard/`](gateway/dashboard/) | Offline-capable React + TypeScript responder dashboard (compiled static assets served by FastAPI at `/`). |
| [`scripts/`](scripts/) | Verified automation (`run-protocol-tests.ps1`, `build-signed-release.ps1`, and hook guards). |
| [`docs/`](docs/) | Normative specs (`AFTERNET_PROTOCOL.md`, `NETWORKING_ARCHITECTURE.md`, `IOS_INTEROPERABILITY.md`, `SECURITY_THREAT_MODEL.md`), ADRs, [`RELEASE_AND_INSTALLATION_GUIDE.md`](docs/RELEASE_AND_INSTALLATION_GUIDE.md), [`DEMO_AND_SUBMISSION_GUIDE.md`](docs/DEMO_AND_SUBMISSION_GUIDE.md), [`screenshots/`](docs/screenshots/android/), and [`validation/`](docs/validation/README.md). |
| [`.kiro/`](.kiro/) & [`.agents/`](.agents/) | Synchronized Kiro feature specifications/steering and Antigravity engineering rules, skills, and hooks. |
| [`android-poc/`](android-poc/) | Legacy two-phone Google Nearby PoC (reference only; excluded from product build). |

## License

See [LICENSE](LICENSE). Bundled typography (Manrope, Inter, Roboto Mono) is included offline under the SIL Open Font License 1.1 (`android-app/app/src/main/assets/licenses/`).
