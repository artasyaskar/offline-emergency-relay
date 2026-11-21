# AFTERNET

An offline-first, peer-to-peer emergency communication and store-carry-forward networking **prototype** for participating Android devices and an internet-independent local emergency gateway. Built on native Bluetooth Low Energy (BLE GATT), transactional Room SQLite persistence, binary spray-and-wait multi-hop routing, and a local FastAPI + React responder console.

> **The emergency report must survive even when the network fails.**

**Current release:** `v0.5.0-rc` (`versionCode = 5`, `com.afternet`) — **67 / 67 automated tests passing** (`21` protocol, `37` Android Room/routing/gateway/UI, `9` FastAPI pytest), `0` Android Lint errors/fatal, debug APK (`17.29 MB`) and R8-minified unsigned release APK (`2.16 MB`) built and verified. Adds **nearest-peer BLE RSSI routing** & proximity badges, graceful **Central-Only BLE fallback**, Android 13–16 (API 33–36) non-deprecated GATT APIs, 25-second `BALANCED` adaptive discovery bursts, **cross-platform golden wire vectors (`docs/protocol-test-vectors-v1.json`)**, an authored **native Swift CoreBluetooth package (`ios/AfternetIOS/`)**, and a zero-install **Universal Citizen SOS Web Portal (`/?mode=sos`)** allowing any iPhone or Android browser on a gateway's local Wi-Fi to submit SOS reports and watch live responder confirmation (alongside `v0.4.0-rc` ECDSA P-256 signatures, closed-loop BLE `RECEIPT` propagation, UDP `8766` LAN auto-discovery, `RelayService`, and the offline SVG `TacticalMapPanel` console). Baseline **`2026-11-21` two-phone physical validation** (`v0.3.0-beta`: `Realme Note 50 → Itel A50C` over wireless BLE + `Itel A50C → Laptop Gateway` over USB ADB TCP bridge) is recorded under [`docs/validation/2026-11-21-two-phone-offline-gateway/`](docs/validation/2026-11-21-two-phone-offline-gateway/README.md). Physical `v0.5.0-rc` re-test, isolated wireless Wi-Fi LAN gateway validation, macOS/Xcode iPhone BLE testing, three-phone hardware routing, and maintainer keystore signing remain pending. See [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md) and [docs/DEMO_AND_SUBMISSION_GUIDE.md](docs/DEMO_AND_SUBMISSION_GUIDE.md).

---

## What AFTERNET Is — and Is Not

- **Local-first:** Creating and saving an SOS writes to local Room SQLite immediately and never depends on internet, mobile data, servers, or nearby peers.
- **Nearest-peer opportunistic BLE relay:** Participating Android phones running AFTERNET discover each other over native BLE GATT (with graceful Central-Only fallback on scan-only chipsets and adaptive high-duty discovery bursts), prioritize strongest-signal nearest peers via measured RSSI, exchange paginated message inventories (`INVENTORY` / `INVENTORY_REQUEST`), persist reports transactionally before sending `ACK STORED`, and carry reports onward using binary spray-and-wait copy conservation.
- **Internet-independent local gateway + universal iPhone/Android browser access:** When a carrying phone reaches a laptop running the AFTERNET local gateway on an isolated Wi-Fi or hotspot (no internet required), Android apps discover and sync over private RFC 1918 LAN HTTP, and **any iPhone (Safari) or Android phone** on that Wi-Fi can open `http://<lan-ip>:8765/?mode=sos` with zero App Store install to send SOS reports and track responder confirmations. Native CoreBluetooth Swift sources live under [`ios/AfternetIOS/`](ios/AfternetIOS/) (awaiting macOS/Xcode + iPhone hardware).
- **Honest status semantics:** Saving locally, reaching a nearby peer (`RECEIVED_BY_PEER`), forwarding (`FORWARDED`), or reaching a local gateway (`RECEIVED_BY_GATEWAY`) is **never** presented as rescue confirmation. Only an explicit responder action sets `ACKNOWLEDGED_BY_RESPONDER`.
- **Not a public alert system:** AFTERNET communicates only between participating apps (or browsers on the local gateway hotspot); it does not replace carrier Cell Broadcast or emergency 911/112 infrastructure.

---

## System Architecture

```mermaid
flowchart TB
    L3["Layer 3 — Product UI & Universal Web Access\nAndroid Jetpack Compose (Material 3, offline Manrope/Inter/Roboto Mono, Urdu RTL)\nRoom SQLite v5 + ECDSA P-256 Key | Universal Browser Citizen SOS Portal (?mode=sos) for iOS/Android"]
    L2["Layer 2 — Cross-Platform Protocol Core (protocol/ Kotlin + ios/AfternetIOS Swift + gateway/backend Python)\nGolden Vectors (docs/protocol-test-vectors-v1.json) · Envelope (SHA-256) · ECDSA P-256 · BLE RECEIPT · Spray Routing"]
    L1["Layer 1 — Adaptive Native Transports & Background Service\nAndroid BLE GATT (RSSI nearest-peer + Central-Only + API 33+ + RelayService FGS)\niOS CoreBluetoothTransport (Swift) · LocalGatewayClient (UDP 8766 discovery + HTTP)"]
    L0["Layer 0 — Platform & Local Emergency Gateway\nAndroid BLE APIs (minSdk 26, targetSdk 36) · Room SQLite v5\nLaptop Gateway: FastAPI v0.5.0-rc + WAL SQLite + SSE + Offline React/SVG Console + Citizen Portal"]

    L3 --> L2 --> L1 --> L0
```

---

## Honest Verification Matrix

AFTERNET keeps **Physical-Device Validation**, **Automated Software Simulation**, **Automated Unit/UI Tests**, and **Blocked/Deferred** work strictly separated.

| Capability | Verification Tier | Evidence |
|---|---|---|
| Platform-independent wire protocol (`protocol/`): framing, SHA-256 envelopes, ECDSA P-256 (`MessageCrypto`), golden cross-platform vectors (`docs/protocol-test-vectors-v1.json`), `RECEIPT`, `INVENTORY`, budgets, `OutgoingConnectionPolicy` | `AUTOMATED_TESTED` (`21/21`) | [`ProtocolCoreTest.kt`](protocol/src/test/kotlin/com/afternet/protocol/ProtocolCoreTest.kt), [`OutgoingConnectionPolicyTest.kt`](protocol/src/test/kotlin/com/afternet/protocol/OutgoingConnectionPolicyTest.kt), [`protocol-test-vectors-v1.json`](docs/protocol-test-vectors-v1.json) |
| Direct Android-to-Android native BLE GATT transfer, Room commit before `ACK STORED`, `DUPLICATE_STORED`, binary spray split *(plus `v0.5.0-rc` RSSI nearest-peer sorting, Central-Only fallback, API 33+ GATT, 25s adaptive burst)* | `PHYSICALLY_VALIDATED` *(two-phone `v0.3.0-beta` on `2026-11-21` + earlier `v0.1.0-alpha` pairs; `v0.5.0-rc` radio upgrades `IMPLEMENTED` / awaiting re-test)* | [`2026-11-21`](docs/validation/2026-11-21-two-phone-offline-gateway/README.md) (`realme Note 50 ↔ itel A50C`), [`NativeBleTransport.kt`](android-app/app/src/main/java/com/afternet/transport/NativeBleTransport.kt) |
| Room v1 → v2 → v3 → v4 → v5 additive persistence (`relay_events`, `senderPublicKey`/`signatureVerified`, TTL wiring, responder acks) | `AUTOMATED_TESTED` (`9/9`) & `PHYSICALLY_VALIDATED` (`v2 -> v4` on `2026-11-21`; `v4 -> v5` automated) | [`ReportRepositoryRoomTest.kt`](android-app/app/src/test/java/com/afternet/storage/ReportRepositoryRoomTest.kt), [`2026-11-21` DB summary](docs/validation/2026-11-21-two-phone-offline-gateway/db-verification-summary.txt) |
| Multi-hop `A → B → C` routing & closed-loop `A → B → Gateway → B → A` BLE `RECEIPT` return (21 scenarios on 3 persistent Room SQLite DBs) | `AUTOMATED_TESTED` (**SOFTWARE SIMULATION**; physical 3-phone test pending) | [`ThreeNodeRoutingSimulationTest.kt`](android-app/app/src/test/java/com/afternet/routing/ThreeNodeRoutingSimulationTest.kt), [`ADR 0002`](docs/adr/0002-multi-hop-routing-and-budget-conservation.md) |
| Android product UI (Onboarding, Home hero relay toggle, 1-tap SOS templates, Search/Filter Reports, Receipt/Crypto Badge Detail, Nearby RSSI proximity + LAN Discovery, Settings, Urdu RTL, debug Diagnostics) | `AUTOMATED_TESTED` (`16/16`, `0` Lint errors) & `PHYSICALLY_VALIDATED` (`v0.3.0-beta` two-phone capture) | [`AfternetUiAndScreenshotTest.kt`](android-app/app/src/test/java/com/afternet/ui/AfternetUiAndScreenshotTest.kt), [`UiStateFormattersTest.kt`](android-app/app/src/test/java/com/afternet/ui/UiStateFormattersTest.kt), [`docs/validation/2026-11-21-two-phone-offline-gateway/`](docs/validation/2026-11-21-two-phone-offline-gateway/README.md) |
| Local Emergency Gateway (FastAPI + SQLite + ECDSA verify + UDP `8766` + SSE + `/api/v1/receipts` + mesh/category analytics), Offline React Responder Console + Universal Citizen SOS Web Portal (`?mode=sos`), and `LocalGatewayClient` | `AUTOMATED_TESTED` (`9/9` + `4/4` + React Vite `32` modules) & `PHYSICALLY_VALIDATED` *(live `v0.3.0-beta` Itel upload via USB ADB `adb reverse tcp:8765`; wireless hotspot + Citizen Portal phone test pending)* | [`test_gateway.py`](gateway/backend/tests/test_gateway.py), [`LocalGatewayClientTest.kt`](android-app/app/src/test/java/com/afternet/gateway/LocalGatewayClientTest.kt), [`CitizenSosPortal.tsx`](gateway/dashboard/src/components/CitizenSosPortal.tsx) |
| R8-minified & resource-shrunk release packaging (`2.16 MB`, `versionCode = 5`, debug diagnostics stripped) | `AUTOMATED_TESTED` *(unsigned; signed release awaits maintainer's external keystore)* | [`scripts/build-signed-release.ps1`](scripts/build-signed-release.ps1), [`docs/RELEASE_AND_INSTALLATION_GUIDE.md`](docs/RELEASE_AND_INSTALLATION_GUIDE.md) |
| Background BLE `RelayService` (`connectedDevice` foreground service with live peer/report notification & Pause action) | `IMPLEMENTED` *(compiled in `v0.5.0-rc`; physical background-relay test pending)* | [`RelayService.kt`](android-app/app/src/main/java/com/afternet/service/RelayService.kt) |
| Native iOS CoreBluetooth package (`ios/AfternetIOS/`) + `IOS-2` golden vectors *(immediate zero-install iPhone access available via `/?mode=sos`)* | `IMPLEMENTED` (`ios/AfternetIOS/` Swift source authored) & `AUTOMATED_TESTED` (`docs/protocol-test-vectors-v1.json`) · Xcode compile & physical iPhone BLE `BLOCKED` pending macOS/Xcode/iPhone | [`ios/AfternetIOS/`](ios/AfternetIOS/), [`docs/IOS_INTEROPERABILITY.md`](docs/IOS_INTEROPERABILITY.md) |

---

## Physical Hardware Screenshots (`2026-11-21`, `v0.3.0-beta`, Synthetic Test Data)

Captured on real Android hardware during the [`2026-11-21`](docs/validation/2026-11-21-two-phone-offline-gateway/README.md) two-phone validation (`Realme Note 50 → Itel A50C` over wireless native BLE GATT; `Itel A50C → Laptop FastAPI Gateway` over USB ADB TCP bridge `adb reverse tcp:8765`, phone radios OFF):

| Realme: Offline Save (`SAVED_LOCALLY`) | Realme: Peer Confirmed (`ACK STORED`) | Itel: Carried BLE Copy (`hops=7, copies=8`) | Itel: Gateway Sync Confirmed | Itel: Incident Detail (`At local gateway`) |
|---|---|---|---|---|
| ![Realme SOS Saved](docs/validation/2026-11-21-two-phone-offline-gateway/realme-01-sos-saved.png) | ![Realme Peer Stored](docs/validation/2026-11-21-two-phone-offline-gateway/realme-02-peer-stored.png) | ![Itel BLE Received](docs/validation/2026-11-21-two-phone-offline-gateway/itel-01-received-ble.png) | ![Itel Gateway Synced](docs/validation/2026-11-21-two-phone-offline-gateway/itel-02-gateway-synced.png) | ![Itel Detail Gateway](docs/validation/2026-11-21-two-phone-offline-gateway/itel-03-detail-at-gateway.png) |

## Automated UI Pixel Renders (`v0.5.0-rc`, Synthetic Test Data)

Rendered directly from the production Jetpack Compose UI via automated pixel capture (`AfternetUiAndScreenshotTest`, synthetic data only):

| Onboarding | Home (Light) | Create SOS | Nearby & Relay (Dark) | Urdu RTL |
|---|---|---|---|---|
| ![Onboarding](docs/screenshots/android/01-onboarding-light.png) | ![Home Light](docs/screenshots/android/02-home-light.png) | ![Create SOS](docs/screenshots/android/04-create-sos-light.png) | ![Nearby Dark](docs/screenshots/android/06-nearby-active-dark.png) | ![Urdu RTL](docs/screenshots/android/09-home-urdu-rtl.png) |

Live local React responder command console views (`Responder Console` + `Citizen SOS Web Portal ?mode=sos`, `RECEIVED_BY_GATEWAY`, `ACKNOWLEDGED_BY_RESPONDER`, offline pure-SVG `TacticalMapPanel`, End-to-End Delivery Path Chain, live SSE feed, and dark/light themes) are served at `http://127.0.0.1:8765` from the offline FastAPI bundle when running the demo locally (see [`docs/DEMO_AND_SUBMISSION_GUIDE.md`](docs/DEMO_AND_SUBMISSION_GUIDE.md)).

---

## Quickstart

### 1. Run Automated Verification Suites (Windows PowerShell)

```powershell
# Pure Kotlin protocol core + cross-platform golden vectors (21 tests)
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\run-protocol-tests.ps1

# Android Room, 3-node software simulation, gateway client, Compose UI, Lint & APKs (37 tests)
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.21.9-hotspot'
$env:ANDROID_HOME = "$env:USERPROFILE\Android\Sdk"
Set-Location android-app
.\gradlew.bat :protocol:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease --no-daemon

# FastAPI + SQLite Local Emergency Gateway + golden vector parity (9 tests)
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

# Start FastAPI on 0.0.0.0:8765 (UDP 8766 LAN discovery enabled by default; prints Citizen ?mode=sos LAN URLs)
powershell -NoProfile -ExecutionPolicy Bypass -File ..\backend\run_gateway.ps1 -PromptResponderToken
```

---

## Security Disclosure & Known Limitations (`v0.5.0-rc`, Protocol v1)

- **Use synthetic data for demonstrations:** AFTERNET is an early-stage engineering product, not certified public emergency infrastructure.
- **Unencrypted local storage:** Room SQLite (Android) and SQLite (laptop gateway) are currently unencrypted at rest (Android databases and `afternet_prefs` containing the local ECDSA keypair are excluded from OS cloud backups via `backup_rules.xml` / `data_extraction_rules.xml`).
- **Plaintext wireless/LAN payloads & WebCrypto scope:** BLE GATT characteristics and private-LAN HTTP sync carry plaintext JSON; opt-in local gateway uploads restrict cleartext HTTP strictly to private RFC 1918 / link-local / `.local` Wi-Fi networks (`LocalGatewayClient` blocks public cleartext HTTP URLs). In the browser Citizen SOS Portal, WebCrypto ECDSA P-256 runs automatically on HTTPS/localhost, falling back cleanly to unsigned Protocol v1 + SHA-256 integrity over cleartext LAN HTTP.
- **Per-device ECDSA P-256 sender authentication & legacy compatibility:** Signed Protocol v1 reports use `SHA256withECDSA` over the lowercase hex `immutableDigest`, giving carriers and responders cryptographic tamper-resistance and key-fingerprint verification (`keyFingerprint`), without a public PKI or government identity anchor. Unsigned legacy Protocol v1 packets remain accepted and are explicitly labeled unverified.
- **Background BLE (`RelayService`):** The user-controlled `connectedDevice` Foreground Service keeps scanning and relaying beyond foreground activity, subject to aggressive OEM battery schedulers disclosed in Onboarding and Settings (`v0.5.0-rc` physical OEM background endurance test pending).

See [`docs/SECURITY_THREAT_MODEL.md`](docs/SECURITY_THREAT_MODEL.md) for the complete trust-boundary analysis.

---

## Repository Layout

| Path | Responsibility |
|---|---|
| [`android-app/`](android-app/) | Canonical Android Gradle root (`com.afternet`, Kotlin, Compose, Room v5, Native BLE GATT, `RelayService`, `LocalGatewayClient`). |
| [`protocol/`](protocol/) | Platform-independent Kotlin/JVM wire protocol (`:protocol`) + ECDSA P-256. Zero Android dependencies. |
| [`ios/AfternetIOS/`](ios/AfternetIOS/) | Native Swift Package (`Package.swift`, `AfternetProtocol.swift`, `CoreBluetoothTransport.swift`, XCTests) aligned with [`protocol-test-vectors-v1.json`](docs/protocol-test-vectors-v1.json). |
| [`gateway/backend/`](gateway/backend/) | Internet-independent FastAPI + WAL SQLite local gateway, UDP `8766` discovery, `run_gateway.ps1`, and `pytest` acceptance suite. |
| [`gateway/dashboard/`](gateway/dashboard/) | Offline-capable React + TypeScript responder command console & Citizen SOS Web Portal (`?mode=sos`) served by FastAPI at `/`. |
| [`scripts/`](scripts/) | Verified automation (`run-protocol-tests.ps1`, `build-signed-release.ps1`, and hook guards). |
| [`docs/`](docs/) | Normative specs (`AFTERNET_PROTOCOL.md`, `NETWORKING_ARCHITECTURE.md`, `IOS_INTEROPERABILITY.md`, `SECURITY_THREAT_MODEL.md`), [`protocol-test-vectors-v1.json`](docs/protocol-test-vectors-v1.json), ADRs, [`RELEASE_AND_INSTALLATION_GUIDE.md`](docs/RELEASE_AND_INSTALLATION_GUIDE.md), [`DEMO_AND_SUBMISSION_GUIDE.md`](docs/DEMO_AND_SUBMISSION_GUIDE.md), [`screenshots/`](docs/screenshots/android/), and [`validation/`](docs/validation/README.md). |
| [`.kiro/`](.kiro/) & [`.agents/`](.agents/) | Synchronized Kiro feature specifications/steering and Antigravity engineering rules, skills, and hooks. |
| [`android-poc/`](android-poc/) | Legacy two-phone Google Nearby PoC (reference only; excluded from product build). |

## License

See [LICENSE](LICENSE). Bundled typography (Manrope, Inter, Roboto Mono) is included offline under the SIL Open Font License 1.1 (`android-app/app/src/main/assets/licenses/`).
