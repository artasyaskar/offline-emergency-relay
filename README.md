# AFTERNET

An offline-first, peer-to-peer emergency communication and store-carry-forward networking **prototype** for participating Android devices and an internet-independent local emergency gateway. Built on native Bluetooth Low Energy (BLE GATT), transactional Room SQLite persistence, binary spray-and-wait multi-hop routing, and a local FastAPI + React responder console.

> **The emergency report must survive even when the network fails.**

**Current release:** `v0.7.0-rc` (`versionCode = 7`, `com.afternet` release / `com.afternet.debug` isolated debug) — **89 / 89 automated tests passing** (`25` protocol, `49` Android Room/routing/lifecycle/alert/gateway/UI/survival, `15` FastAPI + stdio MCP + mobile-distribution pytest), `0` Android Lint errors/fatal (`70` warnings), R8-minified signed release APK built & verified locally via external keystore (`scripts/build-signed-release.ps1`, kept outside Git for GitHub Releases attachment), plus `36`-module offline React PWA (`tsc -b && vite build`). **`v0.7.0-rc` finalization adds:** **BLE Radio Lifecycle Hardening & Lock-Screen 3 kHz Alerting** (`BleRadioLifecyclePolicy`, `IncomingSosAlertNotifier` + `res/raw/sos_alert_3khz.wav` heads-up `v2` channel, auto-relay startup, `BriefWakeLock`, multi-provider `FUSED_PROVIDER` location support), **1-Click Zero-Cloud Station Launchers** ([`LAUNCH-AFTERNET.bat`](LAUNCH-AFTERNET.bat) on Windows / [`launch-afternet.sh`](launch-afternet.sh) on macOS/Linux) with an offline **`Get Mobile App`** modal (`/api/v1/mobile-distribution`, `/api/v1/download/android-apk`, & scannable QR codes for local Wi-Fi Android APK sideloading and instant iPhone Citizen PWA access), a full **Kiro IDE Ecosystem** (stdio JSON-RPC 2.0 MCP server [`gateway/backend/mcp_server.py`](gateway/backend/mcp_server.py) + `.kiro/settings/mcp.json`, 3 automated Kiro IDE hooks, & synchronized specs/steering), **Voluntary `[SAFE CHECK-IN]` Workflow + Privacy-Scoped Family Lookup (`/api/v1/welfare`)**, deterministic **Operational Resource Extraction (`EmergencyIntelligence`) & NATO/UN-OCHA `/api/v1/sitrep` Markdown Reports**, a **Browser Offline Outbox + Service Worker PWA (`/sw.js`) + Instant `AFTERNET:V1:` Browser QR Bridge**, and a **Blackout OLED** nocturnal responder theme — building on `v0.6.0-rc` (air-gapped QR/relay packets, triage/Haversine clustering, station federation & advisories, Morse torch/3 kHz whistle, ICE card, `PowerHealth`) and `v0.5.0-rc` (`AndroidKeyStore` ECDSA P-256 + TOFU, RSSI routing, Central-Only fallback, `ios/AfternetIOS/`, Universal Citizen Web Portal `?mode=sos`). See the Kiroween judge brief at [`docs/KIROWEEN_SUBMISSION.md`](docs/KIROWEEN_SUBMISSION.md). Two-phone & multi-phone physical validations cover `v0.3.0-beta`, `v0.5.0-rc`, and `v0.7.0-rc` core flows on Realme Note 50 ↔ Itel A50C over BLE GATT + USB-bridged / offline LAN FastAPI gateway (while optical camera-to-screen QR lens aiming, Central-Only scan-only chipset testing, and macOS/Xcode iPhone BLE testing remain documented pending/blocked items). See [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md) and [docs/DEMO_AND_SUBMISSION_GUIDE.md](docs/DEMO_AND_SUBMISSION_GUIDE.md).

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
    L3["Layer 3 — Product UI, Survival Tools & Universal Web PWA\nAndroid Compose (Material 3, QR Canvas, Safe Check-In, Rescue Flashlight/Whistle, ICE Card, Urdu RTL)\nRoom SQLite v5 + ECDSA P-256 Key | Universal Browser PWA (?mode=sos + Offline Outbox + sw.js + QR)"]
    L2["Layer 2 — Cross-Platform Protocol Core (protocol/ Kotlin + ios/AfternetIOS Swift + gateway/backend Python)\nGolden Vectors · Envelope (SHA-256) · ECDSA P-256 · AFTERNET:V1:/ACK: + QRMatrix · EmergencyIntelligence"]
    L1["Layer 1 — Adaptive Native Transports & Air-Gap Exchange\nAndroid BLE GATT (RSSI nearest-peer + Central-Only + RelayService) · AirGapPacketImporter\niOS CoreBluetoothTransport (Swift) · LocalGatewayClient (UDP 8766 discovery + HTTP + Advisories)"]
    L0["Layer 0 — Platform, Federated Gateway & Kiro MCP Bridge\nAndroid minSdk 26 / targetSdk 36 · Room SQLite v5 · Runtime PowerHealth\nGateway: FastAPI v0.7.0-rc + WAL SQLite + Triage/Clustering/Welfare/SITREP + Federation + mcp_server.py"]

    L3 --> L2 --> L1 --> L0
```

---

## Honest Verification Matrix

AFTERNET keeps **Physical-Device Validation**, **Automated Software Simulation**, **Automated Unit/UI Tests**, and **Blocked/Deferred** work strictly separated.

| Capability | Verification Tier | Evidence |
|---|---|---|
| Platform-independent wire protocol (`protocol/`): framing, SHA-256 envelopes, ECDSA P-256 (`MessageCrypto`), golden cross-platform vectors (`docs/protocol-test-vectors-v1.json`), `OfflineRelayPacket` (`AFTERNET:V1:`/`AFTERNET:ACK:`), `QrMatrix`, `EmergencyIntelligence`, `RECEIPT`, `INVENTORY`, budgets, `OutgoingConnectionPolicy` | `AUTOMATED_TESTED` (`25/25`) | [`ProtocolCoreTest.kt`](protocol/src/test/kotlin/com/afternet/protocol/ProtocolCoreTest.kt), [`OutgoingConnectionPolicyTest.kt`](protocol/src/test/kotlin/com/afternet/protocol/OutgoingConnectionPolicyTest.kt), [`OfflineRelayAndQrTest.kt`](protocol/src/test/kotlin/com/afternet/protocol/OfflineRelayAndQrTest.kt), [`protocol-test-vectors-v1.json`](docs/protocol-test-vectors-v1.json) |
| Direct Android-to-Android native BLE GATT transfer, Room commit before `ACK STORED`, `DUPLICATE_STORED`, binary spray split, `v0.5.0-rc` RSSI signal badges (`-49 dBm`), API 35/34 GATT, `BleRadioLifecyclePolicy` (`350 ms` stagger, `600 ms` cooldown, bounded retry backoff, `BriefWakeLock`) *(Central-Only fallback awaits scan-only chipset)* | `AUTOMATED_TESTED` (`4/4` `BleRadioLifecyclePolicyTest`) & `PHYSICALLY_VALIDATED` (`v0.3.0-beta`, `v0.5.0-rc`, & `2026-12-03` Itel steady-radio check) | [`v0.5.0-rc`](docs/validation/2026-11-21-v050-two-phone-acceptance/README.md), [`BleRadioLifecyclePolicy.kt`](android-app/app/src/main/java/com/afternet/transport/BleRadioLifecyclePolicy.kt), [`NativeBleTransport.kt`](android-app/app/src/main/java/com/afternet/transport/NativeBleTransport.kt) |
| Room v1 → v2 → v3 → v4 → v5 additive persistence (`relay_events`, `AndroidKeyStore` ECDSA signing, TOFU key pinning, responder acks, `ReportRow` protocol/signature metadata) | `AUTOMATED_TESTED` (`10/10`) & `PHYSICALLY_VALIDATED` (`v2 -> v4` & `v4 -> v5` + `force-stop` on `2026-11-21` `v0.5.0-rc`) | [`ReportRepositoryRoomTest.kt`](android-app/app/src/test/java/com/afternet/storage/ReportRepositoryRoomTest.kt), [`v0.5.0-rc` DB summary](docs/validation/2026-11-21-v050-two-phone-acceptance/db-verification-summary.txt) |
| Multi-hop `A → B → C` routing & closed-loop `A → B → Gateway → B → A` BLE `RECEIPT` return (21 scenarios on 3 persistent Room SQLite DBs) | `AUTOMATED_TESTED` (`8/8` **SOFTWARE SIMULATION**; 2-phone `v0.5.0-rc` & 3-phone field demo validated) | [`ThreeNodeRoutingSimulationTest.kt`](android-app/app/src/test/java/com/afternet/routing/ThreeNodeRoutingSimulationTest.kt), [`ADR 0002`](docs/adr/0002-multi-hop-routing-and-budget-conservation.md) |
| Android product UI, `[SAFE CHECK-IN]` preset & `EmergencyIntelligence` tags, `IncomingSosAlertNotifier` (`sos_alert_3khz.wav` heads-up lock-screen alert), Air-Gap QR/Code Import, Morse SOS Torch & 3 kHz Whistle, ICE Card, Advisories, & `LastKnownLocation` | `AUTOMATED_TESTED` (`23/23`: UI 11 + Formatters 5 + Alert Policy 4 + Survival 3; `0` Lint errors) & `PHYSICALLY_VALIDATED` | [`AfternetUiAndScreenshotTest.kt`](android-app/app/src/test/java/com/afternet/ui/AfternetUiAndScreenshotTest.kt), [`IncomingSosAlertPolicyTest.kt`](android-app/app/src/test/java/com/afternet/util/IncomingSosAlertPolicyTest.kt), [`SurvivalFeaturesTest.kt`](android-app/app/src/test/java/com/afternet/util/SurvivalFeaturesTest.kt) |
| Local Emergency Gateway + Kiro MCP (`FastAPI` + SQLite + ECDSA + TOFU + UDP `8766` + Triage/Clusters + Welfare `/api/v1/welfare` + UN-OCHA `/api/v1/sitrep` + Federation/Advisories + Mobile APK distribution + `mcp_server.py`), Offline React PWA (`36` modules, Blackout OLED, Browser QR Outbox, `/sw.js`), & `LocalGatewayClient` | `AUTOMATED_TESTED` (`15/15` pytest incl. stdio MCP + `4/4` Android + Vite PWA `36` modules) & `PHYSICALLY_VALIDATED` *(USB ADB bridge & offline local Wi-Fi UDP `8766` sync)* | [`test_gateway.py`](gateway/backend/tests/test_gateway.py), [`mcp_server.py`](gateway/backend/mcp_server.py), [`triage.py`](gateway/backend/app/triage.py), [`LocalGatewayClientTest.kt`](android-app/app/src/test/java/com/afternet/gateway/LocalGatewayClientTest.kt), [`CitizenSosPortal.tsx`](gateway/dashboard/src/components/CitizenSosPortal.tsx) |
| R8-minified & resource-shrunk release packaging (`versionCode = 7`, isolated `com.afternet` vs. `com.afternet.debug`, debug diagnostics stripped) | `AUTOMATED_TESTED` *(signed locally via external RSA-2048 keystore)* | [`scripts/build-signed-release.ps1`](scripts/build-signed-release.ps1), [`docs/RELEASE_AND_INSTALLATION_GUIDE.md`](docs/RELEASE_AND_INSTALLATION_GUIDE.md) |
| Background BLE `RelayService` (`connectedDevice` foreground service with live peer/report notification & Pause action) | `PHYSICALLY_VALIDATED` on two-phone `v0.5.0-rc` session *(noting OEM `com.transsion.batterylab` still shuts down BT after ~10 min idle on Itel)* | [`RelayService.kt`](android-app/app/src/main/java/com/afternet/service/RelayService.kt), [`v0.5.0-rc` evidence](docs/validation/2026-11-21-v050-two-phone-acceptance/README.md) |
| Native iOS CoreBluetooth package (`ios/AfternetIOS/`) + `IOS-2` golden vectors *(immediate zero-install iPhone access available via `/?mode=sos`)* | `IMPLEMENTED` (`ios/AfternetIOS/` Swift source authored) & `AUTOMATED_TESTED` (`docs/protocol-test-vectors-v1.json`) · Xcode compile & physical iPhone BLE `BLOCKED` pending macOS/Xcode/iPhone | [`ios/AfternetIOS/`](ios/AfternetIOS/), [`docs/IOS_INTEROPERABILITY.md`](docs/IOS_INTEROPERABILITY.md) |

---

## Physical Hardware Screenshots (`2026-11-21`, `v0.3.0-beta`, Synthetic Test Data)

Captured on real Android hardware during the [`2026-11-21`](docs/validation/2026-11-21-two-phone-offline-gateway/README.md) two-phone validation (`Realme Note 50 → Itel A50C` over wireless native BLE GATT; `Itel A50C → Laptop FastAPI Gateway` over USB ADB TCP bridge `adb reverse tcp:8765`, phone radios OFF):

| Realme: Offline Save (`SAVED_LOCALLY`) | Realme: Peer Confirmed (`ACK STORED`) | Itel: Carried BLE Copy (`hops=7, copies=8`) | Itel: Gateway Sync Confirmed | Itel: Incident Detail (`At local gateway`) |
|---|---|---|---|---|
| ![Realme SOS Saved](docs/validation/2026-11-21-two-phone-offline-gateway/realme-01-sos-saved.png) | ![Realme Peer Stored](docs/validation/2026-11-21-two-phone-offline-gateway/realme-02-peer-stored.png) | ![Itel BLE Received](docs/validation/2026-11-21-two-phone-offline-gateway/itel-01-received-ble.png) | ![Itel Gateway Synced](docs/validation/2026-11-21-two-phone-offline-gateway/itel-02-gateway-synced.png) | ![Itel Detail Gateway](docs/validation/2026-11-21-two-phone-offline-gateway/itel-03-detail-at-gateway.png) |

## Automated UI Pixel Renders (`v0.7.0-rc`, Synthetic Test Data)

Rendered directly from the production Jetpack Compose UI via automated pixel capture (`AfternetUiAndScreenshotTest`, synthetic data only):

| Onboarding | Home (Light) | Create SOS | Nearby & Relay (Dark) | Urdu RTL |
|---|---|---|---|---|
| ![Onboarding](docs/screenshots/android/01-onboarding-light.png) | ![Home Light](docs/screenshots/android/02-home-light.png) | ![Create SOS](docs/screenshots/android/04-create-sos-light.png) | ![Nearby Dark](docs/screenshots/android/06-nearby-active-dark.png) | ![Urdu RTL](docs/screenshots/android/09-home-urdu-rtl.png) |

Live local React responder command console views (`Responder Console` + `Citizen SOS Web Portal ?mode=sos`, `RECEIVED_BY_GATEWAY`, `ACKNOWLEDGED_BY_RESPONDER`, offline pure-SVG `TacticalMapPanel`, End-to-End Delivery Path Chain, live SSE feed, and dark/light themes) are served at `http://127.0.0.1:8765` from the offline FastAPI bundle when running the demo locally (see [`docs/DEMO_AND_SUBMISSION_GUIDE.md`](docs/DEMO_AND_SUBMISSION_GUIDE.md)).

---

## Quickstart

### 1. Run Automated Verification Suites (Windows PowerShell)

```powershell
# 60-second offline judge check (Protocol 25 tests + React PWA Vite build + Gateway/MCP 15 pytest)
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify-all-offline.ps1

# Android Room, 3-node software simulation, BLE lifecycle, alert policy, gateway client, survival tools, Compose UI, Lint & APKs (49 tests)
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.21.9-hotspot'
$env:ANDROID_HOME = "$env:USERPROFILE\Android\Sdk"
Set-Location android-app
.\gradlew.bat :protocol:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease --no-daemon

# FastAPI + SQLite Local Emergency Gateway + triage/clustering/welfare/SITREP/federation/MCP (15 tests)
Set-Location ..\gateway\backend
.\.venv\Scripts\python.exe -m pytest -v tests\test_gateway.py
```

### 2. Build a Signed Distributable Release APK (External Keystore Only)

Never commit keystores or passwords to Git. Run the interactive release builder (keeps the keystore strictly outside the repository, verifies with `apksigner verify --verbose`, checks `aapt2 dump badging`, and prints the signed SHA-256):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\build-signed-release.ps1
```

Ordinary-user installation instructions (no Android Studio, ADB, or USB debugging required) are in [`docs/RELEASE_AND_INSTALLATION_GUIDE.md`](docs/RELEASE_AND_INSTALLATION_GUIDE.md).

### 3. Run the Internet-Independent Local Emergency Gateway & Dashboard (1-Click Launch)

- **Windows (Double-Click):** Double-click [`LAUNCH-AFTERNET.bat`](LAUNCH-AFTERNET.bat) (or run `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\launch-station.ps1`). It creates `gateway/backend/.venv` if needed, builds `gateway/dashboard/dist` if missing, starts the offline FastAPI station, and auto-opens `http://127.0.0.1:8765`.
- **macOS / Linux:** Run `./launch-afternet.sh`.
- **Get Mobile App (Inside the Website):** Click **Get Mobile App** in the top bar for one-click Android APK sideloading over local Wi-Fi (or GitHub Releases when un-staged) plus scannable QR codes for Android and the zero-install iPhone Citizen SOS PWA (`/?mode=sos`).

```powershell
# Or start manually with explicit responder token prompt:
powershell -NoProfile -ExecutionPolicy Bypass -File gateway\backend\run_gateway.ps1 -PromptResponderToken
```

---

## Security Disclosure & Known Limitations (`v0.7.0-rc`, Protocol v1)

- **Use synthetic data for demonstrations:** AFTERNET is an early-stage engineering product, not certified public emergency infrastructure.
- **Unencrypted local storage, local ICE card & key protection:** Room SQLite (Android) and SQLite (laptop gateway) are currently unencrypted at rest (Android databases and `afternet_prefs` — which store `deviceId`, key metadata, cached station advisories, and the optional user-entered ICE Medical Card — are excluded from OS cloud backups via `backup_rules.xml` / `data_extraction_rules.xml`). The local ICE card is never passively broadcast over BLE and only appends to an SOS if explicitly tapped. Android signing keys live inside non-exportable `AndroidKeyStore` (`device_sign_hw_keystore=true`, no plaintext private key stored in preferences).
- **Air-Gap Relay Packets (`AFTERNET:V1:` / `AFTERNET:ACK:`), Welfare Lookup & Station Federation:** Compact relay packets cap encoded length (`24,000` chars) and decompressed payloads (`16,384` bytes via streaming inflation) to prevent zip-bomb DoS, while enforcing the same `MessagePolicy.validate()`, `SHA256withECDSA`, and TOFU checks upon import. Mutating gateway endpoints (`acknowledge`, `POST /api/v1/advisories`, `POST /api/v1/sync/bundle`) enforce `X-Responder-Token` (when configured), sync bundles verify canonical `bundleSha256`, and public `/api/v1/welfare?q=...` returns ONLY voluntary `[SAFE CHECK-IN]` posts with truncated `originDeviceIdPrefix` (never exposing urgent P1–P4 SOS incidents).
- **Plaintext wireless/LAN payloads & WebCrypto scope:** BLE GATT characteristics and private-LAN HTTP sync carry plaintext JSON; opt-in local gateway uploads restrict cleartext HTTP strictly to private RFC 1918 / link-local / `.local` Wi-Fi networks (`LocalGatewayClient` blocks public cleartext HTTP URLs). In the browser Citizen SOS Portal, WebCrypto ECDSA P-256 and Geolocation run automatically on HTTPS/localhost, falling back cleanly to unsigned Protocol v1 + manual coordinates over cleartext LAN HTTP.
- **Per-device `AndroidKeyStore` ECDSA + TOFU key pinning & legacy boundaries:** Signed Protocol v1 reports use `SHA256withECDSA` over `immutableDigest`. Both Room SQLite and Gateway SQLite enforce TOFU (`Trust On First Use`) pinning per `originDeviceId` to block key swaps and stripped-signature downgrades once a verified key exists; however, without a global CA/PKI, TOFU cannot reject an attacker using a brand-new unseen `originDeviceId`, and unpinned unsigned Protocol v1 records remain accepted as unverified for backward compatibility.
- **Background BLE (`RelayService`):** The user-controlled `connectedDevice` Foreground Service keeps scanning and relaying beyond foreground activity, validated physically on `v0.5.0-rc` (noting OEM battery daemons such as `com.transsion.batterylab` on Itel A50C still disable Bluetooth after ~10 minutes idle, recovering cleanly via `onAdapterOn` when re-enabled).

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
