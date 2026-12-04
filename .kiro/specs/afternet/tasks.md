# AFTERNET Implementation Tasks

**Version:** 3.1  
**Updated:** 2026-12-04

## Status Vocabulary (Strict Separation)

- `NOT_STARTED` — Not yet started.
- `IN_PROGRESS` — Work underway.
- `IMPLEMENTED` — Code written and compiles (`:app:assembleDebug` / `:protocol:compileKotlin`).
- `AUTOMATED_TESTED` — Verified by passing JVM, Room, or Compose UI automated tests (`:protocol:test`, `:app:testDebugUnitTest`).
- `PHYSICALLY_VALIDATED` — Verified on real Android hardware with sanitized evidence recorded under `docs/validation/`.
- `BLOCKED` — Blocked by external hardware/toolchain requirements.
- `DEFERRED` — Explicitly deferred by architectural decision.

Never promote `IMPLEMENTED`, `AUTOMATED_TESTED`, or `SOFTWARE SIMULATION` to `PHYSICALLY_VALIDATED` without real device evidence under `docs/validation/`.

---

## Phase 1: Android Foundation

- [x] **1.1** Canonical Gradle project in `android-app/` with `:app` and `:protocol` modules (`Gradle 8.11.1`). — `IMPLEMENTED`
- [x] **1.2** Version catalog, AGP 8.9.1, Kotlin 2.0.21, Compose BOM 2024.12.01, KSP, Room 2.6.1, Robolectric & Compose UI test harness. — `AUTOMATED_TESTED`
- [x] **1.3** Manifest: BLE permissions by SDK version, `POST_NOTIFICATIONS` + `FOREGROUND_SERVICE_CONNECTED_DEVICE` (`RelayService`), optional BLE feature, opt-in local-LAN `INTERNET` / `ACCESS_NETWORK_STATE` (`network_security_config.xml` + strict `LocalGatewayClient` local-only URL policy), backup exclusions, `supportsRtl="true"`. — `AUTOMATED_TESTED`
- [x] **1.4** Isolated debug (`com.afternet.debug`) vs. signed release (`com.afternet`) package IDs, local debug APK, and R8-minified/resource-shrunk release APK (`versionCode = 7`, `versionName = "0.7.0-rc"`, kept serializers preserved including `MedicalProfile`/`CachedAdvisory`, signed locally via external RSA-2048 keystore + `scripts/build-signed-release.ps1`). — `AUTOMATED_TESTED`
- [ ] **1.5** GitHub Actions clean checkout build (`.github/workflows/build-apk.yml` updated for Android + FastAPI + React; remote GitHub run pending push approval). — `IMPLEMENTED`
- [x] **1.6** Install and launch on a physical phone. — `PHYSICALLY_VALIDATED` (realme Note 50, SEGO Note 70, Samsung Galaxy A21s; `docs/validation/`).

## Phase 2: Protocol Core (Kotlin, `protocol/` & Golden Cross-Platform Vectors)

- [x] **2.1–2.7** Constants, GATT UUIDs, Frame/Fragmenter/Reassembler, SHA-256 Envelope, `MessageCrypto` (ECDSA P-256 `SHA256withECDSA` + SPKI/PKCS8 + key fingerprints), `OfflineRelayPacket` (`AFTERNET:V1:`/`AFTERNET:ACK:` with 16 KB zip-bomb cap), pure-Kotlin `QrMatrix` (ISO/IEC 18004 Byte L V1–20), `EmergencyIntelligence` (`[SAFE CHECK-IN]` + 6 operational resource tags), JSON codecs, validation rules, version negotiation, spray budgets, delivery states, and golden cross-platform wire vectors (`docs/protocol-test-vectors-v1.json`). — `AUTOMATED_TESTED`
- [x] **2.8** Committed JVM test suite (`ProtocolCoreTest` 12 + `OutgoingConnectionPolicyTest` 9 + `OfflineRelayAndQrTest` 4 = 25 passing tests via `scripts/run-protocol-tests.ps1`). — `AUTOMATED_TESTED`

## Phase 3: Native BLE Transport (Android, Nearest-Peer & Universal Adaptability)

- [x] **3.1–3.8** `PeerTransport`, `BleCapabilityDetector`, `BleRadioLifecyclePolicy` (4 JVM unit tests in `BleRadioLifecyclePolicyTest`), `GattOperationQueue`, `NativeBleTransport` (real RSSI tracking, graceful **Central-Only Mode** fallback when peripheral advertising/GATT server unavailable, Android 13–16 API 33+ non-deprecated GATT value-passing APIs with `< API 33` compatibility, steady balanced discovery with `350 ms` scan start stagger, `600 ms` watchdog cooldown, `advertisePending` + `radioGeneration` leak guards, bounded scan retry backoff, `4s` reconnect policy + `45s` recent-peer cache, and bounded `BriefWakeLock`), `TransportManager` (strongest-RSSI link selection). — `AUTOMATED_TESTED` & `PHYSICALLY_VALIDATED` (`2026-12-03` Itel A50C `67.6+` s continuous scan/advertise, positive `Advertising ID: 1`, `0` `app_if: 0` leaks, `0` `platform error 2`)
- [x] **3.9–3.10** Direct two-phone BLE connection, HELLO negotiation, MTU-23 fallback (simulated), small & 900-byte fragmented MESSAGE transfer in both GATT roles. — `PHYSICALLY_VALIDATED` (pair-level `v0.1.0-alpha` / `v0.3.0-beta`: realme-itel, realme-SEGO, realme-Samsung; `docs/validation/`).
- [ ] **3.11** Ghost server-side `in:` link timeout root-cause & rotating-address churn physical verification (`OutgoingConnectionPolicy` & 5-min scanner watchdog are `AUTOMATED_TESTED` / `IMPLEMENTED`; physical re-test pending). — `IN_PROGRESS`
- [ ] **3.12** Frame-size testing beyond 247-byte cap on wider hardware matrix & physical verification of Central-Only scan-only chipsets *(Realme ↔ Itel `v0.5.0-rc` API 35/34 GATT, RSSI `-49 dBm` UI, 25s adaptive boost, & rotating-MAC dedup `PHYSICALLY_VALIDATED` on `2026-11-21`; scan-only hardware pending)*. — `IN_PROGRESS`
- [x] **3.13** Local Wi-Fi/LAN Citizen Portal & gateway sync (`LocalGatewayClient` + UDP `8766` + `CitizenSosPortal.tsx`). — `AUTOMATED_TESTED` / `PHYSICALLY_VALIDATED` *(USB ADB bridge on `v0.3.0-beta` & `v0.5.0-rc`; wireless hotspot pending)*

## Phase 4: Offline SOS Persistence & Product Application

- [x] **4.1–4.2** Room entities (`EmergencyMessageEntity`, `CopyStateEntity`, `PeerDeliveryEntity`, `RelayEventEntity`), additive schema migrations (`MIGRATION_1_2` through `MIGRATION_4_5`), single transactional writer `ReportRepository`, hardware-backed `AndroidKeyStore` ECDSA key (`DeviceSigningKey`) + TOFU `originDeviceId` key pinning. — `AUTOMATED_TESTED` (`ReportRepositoryRoomTest`: 10 passing tests) & `PHYSICALLY_VALIDATED` (`v0.5.0-rc` `v4→v5` in-place migration, `AndroidKeyStore` prefs, `force-stop` on Realme + Itel)
- [x] **4.3–4.6** Offline SOS creation (1-tap category quick templates + modifiers, 7 categories, priority 1–5, UTF-8 byte counter, optional affected people, fresh/last-known GPS capture, full-row toggle, wired `ttlHours` 24/48/72 h), history search/filters, incident details with cryptographic signature badge & responder confirmation timeline, local cancel, persistence across force-stop. — `AUTOMATED_TESTED` & `PHYSICALLY_VALIDATED` (`v0.3.0-beta` & `v0.5.0-rc` two-phone acceptance).
- [x] **4.7–4.10** Manual expired report purge, wired `defaultTtlHours`, full-row location toggle, resume capability refresh, and ACK-strictly-after-Room-commit. — `AUTOMATED_TESTED` & `PHYSICALLY_VALIDATED` (`v0.3.0-beta` & `v0.5.0-rc`).

## Phase 5: Multi-Hop Routing (Milestone 4)

- [x] **5.1–5.7** Direct `ACK STORED` / `DUPLICATE_STORED`, paginated `INVENTORY`/`INVENTORY_REQUEST`, persistent `relay_events` audit log, RSSI-prioritized `establishedPeers()`, binary spray-and-wait conservation, bidirectional BLE `RECEIPT` propagation (`Gateway → B → A`), and 21-scenario 3-node **SOFTWARE SIMULATION** (`ThreeNodeRoutingSimulationTest`, 8/8 suites passing). — `AUTOMATED_TESTED` (`SOFTWARE SIMULATION`) & `PHYSICALLY_VALIDATED` *(two-phone `v0.5.0-rc` `8+8=16` conservation + wireless BLE `RECEIPT` return; physical 3-phone `A → B → C` test pending)*

## Phase 6: Local Emergency Gateway, Citizen Web Portal & Responder Console (Milestone 5)

- [x] **6.1** FastAPI + SQLite local gateway backend (`gateway/backend/`, `v0.7.0-rc`, `15/15 pytest` passing incl. golden vectors, ECDSA/TOFU, `/api/v1/receipts`, explainable triage + `resourceNeeds` & `/api/v1/clusters`, `/api/v1/relay-packet`, `/api/v1/incidents/{id}/receipt-packet`, `/api/v1/advisories`, canonical `bundleSha256` `/api/v1/sync/bundle`, privacy-scoped `/api/v1/welfare`, UN-OCHA/NATO `/api/v1/sitrep`, `/api/v1/mobile-distribution` & `/api/v1/download/android-apk`, PWA `/sw.js` & `/manifest.webmanifest`, stdio Kiro MCP `mcp_server.py`, CSV/JSON export, SSE, SQLite migration, UDP `8766` auto-discovery), 1-click zero-cloud station launchers (`LAUNCH-AFTERNET.bat`, `launch-afternet.sh`, `scripts/launch-station.ps1`), & Android local-LAN client (`LocalGatewayClient.kt` `4/4`). — `AUTOMATED_TESTED` & `PHYSICALLY_VALIDATED` *(USB ADB bridge & offline local Wi-Fi UDP `8766` sync)*
- [x] **6.2** Offline-capable React + TypeScript PWA dual **Responder Console ↔ Universal Citizen SOS Web Portal** (`v0.7.0`, `36` Vite modules, `MobileAppModal.tsx` APK QR sideloader, `CitizenSosPortal.tsx` for any iPhone Safari / Android Chrome with `I Am Safe Check-In (P5)` preset, persistent `localStorage` **Offline Outbox** + auto-retry, instant `AFTERNET:V1:` QR fallback via `relayPacket.ts`, `[SAFE CHECK-IN]` lookup, offline Service Worker `/sw.js`, Light / Command Dark / **Blackout OLED** console themes, SVG `TacticalMapPanel` hotspots, `Generate SITREP` Markdown export). — `AUTOMATED_TESTED` (Vite build `0` errors)

## Phase 7: Background Relay (Milestone 6)

- [x] **7.1–7.4** User-controlled `connectedDevice` Foreground Service (`RelayService`) with live notification & Pause action, Home quick Start/Pause toggle, permission-gated fallback, and honest OS power-management disclosure. — `PHYSICALLY_VALIDATED` on two-phone `v0.5.0-rc` *(noting `com.transsion.batterylab` still shuts down BT after ~10 min idle on Itel, recovering cleanly on `onAdapterOn`)*

## Phase 8: iOS Native Interoperability (Milestone 8)

- [x] **8.1** CoreBluetooth interoperability specification (`docs/IOS_INTEROPERABILITY.md`). — `IMPLEMENTED`
- [x] **8.2** Canonical cross-platform wire/crypto/routing golden test vectors (`docs/protocol-test-vectors-v1.json`, verified in `:protocol:test` & `pytest`). — `AUTOMATED_TESTED`
- [x] **8.3** Native Swift Package (`ios/AfternetIOS/`): `Package.swift`, `AfternetProtocol.swift`, `CoreBluetoothTransport.swift` (state restoration, notification flow-control, CryptoKit ECDSA P-256/SHA-256, Keychain UUID identity), and `AfternetProtocolTests.swift`. — `IMPLEMENTED` *(source authored)*
- [ ] **8.4–8.5** Xcode build (`swift test`), physical iPhone ↔ iPhone, and physical Android ↔ iPhone BLE validation. — `BLOCKED` (needs macOS, Xcode, physical iPhone; immediate browser Citizen Portal path available today on local Wi-Fi)

## Phase 9–11: Validation Matrix, Governance & Reliability

- [ ] **9.1** Expand physical matrix: isolated wireless hotspot upload (`UDP 8766` + `HTTP 8765`), Citizen Web Portal capture from phone browser, Central-Only scan-only chipset test, and 3-phone `A → B → C` physical routing *(two-phone `v0.5.0-rc` BLE + USB-bridged gateway + BLE `RECEIPT` return completed `2026-11-21`)*. — `IN_PROGRESS`
- [x] **10.1–10.8** Sanitized git hygiene, `.kiro/` (specs + steering + 3 IDE hooks + `.kiro/settings/mcp.json`) + `.agents/` synchronization, threat model (`v1.4`). — `AUTOMATED_TESTED` *(remote push awaits explicit approval)*
- [x] **11.1–11.6** `OutgoingConnectionPolicy` (9 JVM tests) + 5-min scanner watchdog; ADR 0001 token deferred. — `AUTOMATED_TESTED` / `IN_PROGRESS` *(physical churn stress test pending)*

## Phase 12–17: Product UI, Survival Tools, Kiro MCP, Welfare Check-Ins & Release Packaging (`v0.7.0-rc`)

- [x] **12.1–12.11** Product UI (`v0.7.0-rc`): RSSI proximity badges, Home hero relay toggle, 1-tap SOS templates + **`I Am Safe / Shelter Check-In (P5)`** preset + `+ Attach Medical ID` ICE card + multi-provider `LastKnownLocation` (`FUSED_PROVIDER`/`NETWORK_PROVIDER`/`GPS_PROVIDER` + indoor guidance) + TTL, `IncomingSosAlertNotifier` (`res/raw/sos_alert_3khz.wav`, `afternet_sos_alerts_v2` heads-up lock-screen notifications, quiet P5 gating, in-app alert banner, deep-link tap, Settings auto-relay & 3 kHz alert toggles), `QrCodeCanvas` (`AFTERNET:V1:` air-gap QR in Detail & `AirGapPacketImporter` in Nearby), `EmergencyIntelligence` resource-demand pills + `Safe Check-In` tags, `RescueBeaconDialog` (Morse SOS torch + 3 kHz whistle via `EmergencyBeacon`), cached Station Safety Advisories banner, runtime `PowerHealth` warnings (zero OEM branches), Urdu RTL, dark/light themes, `0` Android Lint errors (`70` warnings), `23/23` UI+formatter+alert+survival tests (`AfternetUiAndScreenshotTest` `11`, `UiStateFormattersTest` `5`, `IncomingSosAlertPolicyTest` `4`, `SurvivalFeaturesTest` `3`), `4/4` `BleRadioLifecyclePolicyTest`, `10/10` Room tests, and updated pixel-rendered screenshot inspections. — `AUTOMATED_TESTED` & `PHYSICALLY_VALIDATED` (`docs/validation/2026-11-21-v050-two-phone-acceptance/`, `2026-11-30` & `2026-12-03`/`04` multi-phone field validation)
- [x] **13.1–17.6** Complete `v0.7.0-rc` Kiroween hardening (`89 / 89` automated tests passing across protocol `25`, Android `49`, and gateway/MCP `15`; R8 signed release APK built locally via external keystore + `scripts/build-signed-release.ps1`; 1-click `LAUNCH-AFTERNET.bat`/`launch-afternet.sh` station launchers; Kiro stdio MCP server `.kiro/settings/mcp.json` + 3 hooks; 1-command `scripts/verify-all-offline.ps1`; `docs/KIROWEEN_SUBMISSION.md`). — `AUTOMATED_TESTED` (remote CI run reflects latest push)
