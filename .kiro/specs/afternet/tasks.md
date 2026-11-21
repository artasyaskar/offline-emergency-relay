# AFTERNET Implementation Tasks

**Version:** 2.4  
**Updated:** 2026-11-21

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
- [x] **1.4** Local debug APK (`17.28 MB`) and R8-minified/resource-shrunk release APK (`2.16 MB`, `15` kept serializers, unsigned pending external keystore) build cleanly (`:app:assembleDebug`, `:app:assembleRelease`). — `AUTOMATED_TESTED`
- [ ] **1.5** GitHub Actions clean checkout build (`.github/workflows/build-apk.yml` updated for Android + FastAPI + React; remote GitHub run pending push approval). — `IMPLEMENTED`
- [x] **1.6** Install and launch on a physical phone. — `PHYSICALLY_VALIDATED` (realme Note 50, SEGO Note 70, Samsung Galaxy A21s; `docs/validation/`).

## Phase 2: Protocol Core (Kotlin, `protocol/`)

- [x] **2.1–2.7** Constants, GATT UUIDs, Frame/Fragmenter/Reassembler, SHA-256 Envelope, `MessageCrypto` (ECDSA P-256 `SHA256withECDSA` + SPKI/PKCS8 + key fingerprints), JSON codecs (`EmergencyBody` with optional `senderPublicKey`/`signature`, `ReceiptBody`, `INVENTORY`, `INVENTORY_REQUEST`, 7 product categories + legacy category acceptance), validation rules, version negotiation, spray budgets, delivery states. — `AUTOMATED_TESTED`
- [x] **2.8** Committed JVM test suite (`ProtocolCoreTest` 11 + `OutgoingConnectionPolicyTest` 9 = 20 passing tests via `scripts/run-protocol-tests.ps1`). — `AUTOMATED_TESTED`

## Phase 3: Native BLE Transport (Android)

- [x] **3.1–3.8** `PeerTransport`, `BleCapabilityDetector`, `GattOperationQueue`, `NativeBleTransport`, `TransportManager`. — `IMPLEMENTED`
- [x] **3.9–3.10** Direct two-phone BLE connection, HELLO negotiation, MTU-23 fallback (simulated), small & 900-byte fragmented MESSAGE transfer in both GATT roles. — `PHYSICALLY_VALIDATED` (pair-level: realme-itel, realme-SEGO, realme-Samsung; `docs/validation/`).
- [ ] **3.11** Ghost server-side `in:` link timeout root-cause & rotating-address churn physical verification (`OutgoingConnectionPolicy` & 5-min scanner watchdog are `AUTOMATED_TESTED` / `IMPLEMENTED`; physical re-test pending). — `IN_PROGRESS`
- [ ] **3.12** Frame-size testing beyond 247-byte cap on wider hardware matrix. — `NOT_STARTED`
- [ ] **3.13** Optional Nearby Connections / Local Wi-Fi transport. — `DEFERRED` (LAN gateway scheduled in Milestone 5)

## Phase 4: Offline SOS Persistence & Product Application

- [x] **4.1–4.2** Room entities (`EmergencyMessageEntity`, `CopyStateEntity`, `PeerDeliveryEntity`, `RelayEventEntity`), additive schema migrations (`MIGRATION_1_2` through `MIGRATION_4_5`), single transactional writer `ReportRepository`, ECDSA signing key (`DeviceSigningKey`). — `AUTOMATED_TESTED` (`ReportRepositoryRoomTest`: 9 passing tests incl. v4→v5 migration, TTL expiry calculation, ECDSA verification, idempotent responder receipts)
- [x] **4.3–4.6** Offline SOS creation (1-tap category quick templates + modifiers, 7 categories, priority 1–5, UTF-8 byte counter, optional affected people, fresh/last-known GPS capture, full-row toggle, wired `ttlHours` 24/48/72 h), history search/filters, incident details with cryptographic signature badge & responder confirmation timeline, local cancel, persistence across force-stop. — `AUTOMATED_TESTED` (`v0.4.0-rc`); earlier `v0.3.0-beta` / `v0.1.0-alpha` UI `PHYSICALLY_VALIDATED`.
- [x] **4.7** Safe manual expiry cleanup (`purgeExpiredReports` removes expired rows only) + working user-configured `defaultTtlHours`. — `AUTOMATED_TESTED`
- [x] **4.8** Fixed known UI bug: full-row `toggleable` switch for "Include my location". — `AUTOMATED_TESTED`
- [x] **4.9** Live capability refresh on resume & fixed `LocalLifecycleOwner` deprecation warning (`lifecycle-runtime-compose`). — `IMPLEMENTED`
- [x] **4.10** Incoming MESSAGE persistence & `ACK STORED` strictly after Room commit. — `PHYSICALLY_VALIDATED` (realme-itel, realme-SEGO, realme-Samsung).

## Phase 5: Multi-Hop Routing (Milestone 4)

- [x] **5.1 & 5.5** Direct `ACK STORED`, `DUPLICATE_STORED`, `NACK CONFLICTING_DUPLICATE`, and direct sender retries (`IncomingMessageHandler`, `OutgoingDelivery`). — `PHYSICALLY_VALIDATED` (`v0.3.0-beta` direct pair-level)
- [x] **5.2** Paginated `INVENTORY` & `INVENTORY_REQUEST` exchange with compact digest conflict screening on ESTABLISHED sessions (`ADR 0002`). — `AUTOMATED_TESTED`
- [x] **5.3** Persistent multi-hop forwarding queue (local + peer-received reports) & binary-spray budget conservation committed strictly after session-matched ACK. — `AUTOMATED_TESTED`
- [x] **5.4** Persistent `relay_events` audit table (`MIGRATION_3_4`), optional ECDSA P-256 + receipt columns (`MIGRATION_4_5`), sender/origin exclusion, and retry/interrupted-transfer recovery. — `AUTOMATED_TESTED`
- [x] **5.6** Monotonic delivery state updates (`RECEIVED_BY_PEER`, `FORWARDED`, `RECEIVED_BY_GATEWAY`, `ACKNOWLEDGED_BY_RESPONDER`, `EXPIRED`) + bidirectional BLE `RECEIPT` propagation surfaced cleanly on Incident Details. — `AUTOMATED_TESTED`
- [x] **5.7** Three-node software simulation (`A → B → C` + closed-loop `Gateway → B → A` BLE confirmation across independent persistent Room SQLite databases, 21 scenarios). — `AUTOMATED_TESTED` (`SOFTWARE SIMULATION`; physical 3-phone test pending)

## Phase 6: Local Emergency Gateway & Dashboard (Milestone 5)

- [x] **6.1** FastAPI + SQLite local gateway backend (`gateway/backend/`, `8/8 pytest` passing incl. cross-language ECDSA P-256, `/api/v1/receipts`, CSV/JSON export, SSE `/api/v1/events`, SQLite migration, UDP `8766` auto-discovery) & Android local-LAN client (`LocalGatewayClient.kt`, `4/4` Robolectric tests + `v0.3.0-beta` USB ADB bridge validation). — `AUTOMATED_TESTED` & `PHYSICALLY_VALIDATED` *(`v0.3.0-beta` USB bridge; `v0.4.0-rc` wireless hotspot pending)*
- [x] **6.2** Offline-capable React + TypeScript responder command console (`v0.4.0`: pure-SVG offline `TacticalMapPanel`, SSE + P1 audio alert, dark/light theme, shift session bar, search/sort/priority filters, CSV/JSON/Print export, static `/`). — `IMPLEMENTED` *(browser capture pending)*

## Phase 7: Background Relay (Milestone 6)

- [x] **7.1–7.4** User-controlled `connectedDevice` Foreground Service (`RelayService`) with live notification & Pause action, Home quick Start/Pause toggle, permission-gated fallback, and honest OS power-management disclosure. — `IMPLEMENTED` *(physical OEM battery longevity validation pending)*

## Phase 8: iOS Native Interoperability (Milestone 8)

- [x] **8.1** CoreBluetooth interoperability specification (`docs/IOS_INTEROPERABILITY.md`). — `IMPLEMENTED`
- [ ] **8.2–8.5** Swift protocol core, CoreBluetooth transport, Xcode build, physical iPhone testing. — `BLOCKED` (needs macOS, Xcode, physical iPhone)

## Phase 9: Physical Validation Matrix

- [ ] **9.1** Expand physical matrix: `v0.3.0-beta` UI/Room v4 & 5-min watchdog observed on realme↔itel (`2026-11-21`); SEGO/Samsung `v0.3.0-beta` re-test, physical 3-phone `A → B → C`, and standalone wireless Wi-Fi hotspot upload pending. — `IN_PROGRESS`

## Phase 10: Repository Hygiene & Antigravity/Kiro Coordination (Milestone 1)

- [x] **10.1–10.5** Baseline commits, sanitized validation records, screenshot privacy audit, `.gitignore` hygiene, lightweight threat model (`docs/SECURITY_THREAT_MODEL.md`). — `IMPLEMENTED`
- [x] **10.8** Antigravity project setup (`AGENTS.md`, 7 `.agents/rules/`, 6 `.agents/skills/`, verified `.agents/hooks.json` + scripts) synchronized with `.kiro/` domain specs and preserved Kiro hook. — `AUTOMATED_TESTED`
- [ ] **10.6–10.7** GitHub push & remote author verification. — `DEFERRED` (requires explicit user approval)

## Phase 11: BLE Reliability Mitigations

- [x] **11.1–11.3** `OutgoingConnectionPolicy` (9 JVM tests) + `NativeBleTransport` integration + 5-minute scanner watchdog. — `AUTOMATED_TESTED`
- [ ] **11.4** Physical validation of 11.1–11.3 on two or more devices (5-minute scanner watchdog restart verified on realme hardware `2026-11-21`; rotating-address `OutgoingConnectionPolicy` stress test pending). — `IN_PROGRESS`
- [x] **11.5–11.6** ADR 0001 advertisement token analysis; token deferred to preserve privacy until hardware churn measurement. — `DEFERRED`

## Phase 12: Product Application & Design System (`v0.4.0-rc`, Milestones 2 & 3)

- [x] **12.1** Design system: Deep Navy/Teal/Mint/Warm White/Emergency Red tokens, Light & Dark themes, semantic colors, offline Manrope/Inter/Roboto Mono fonts + SIL OFL 1.1 license files, restrained 3D-inspired depth, reduced-motion support. — `AUTOMATED_TESTED`
- [x] **12.2** Onboarding screen with honest offline/permission/emergency disclosures. — `AUTOMATED_TESTED`
- [x] **12.3** Home dashboard using real Room + BLE state only (zero fabricated peers/stats) with hero `Start Relay` / `Pause Relay` `RelayService` toggle. — `AUTOMATED_TESTED`
- [x] **12.4** SOS creation screen (1-tap category quick templates + severity/people modifiers, 7 categories, priority 1–5, UTF-8 byte counter, optional affected people, fresh/last-known GPS capture, wired 24–72 h TTL, confirmation dialog, ECDSA P-256 signing + Room commit → non-blocking BLE pump). — `AUTOMATED_TESTED`
- [x] **12.5** Reports & History with live search bar, origin & `Gateway / Confirmed` filters backed by Room. — `AUTOMATED_TESTED`
- [x] **12.6** Incident Details with saved banner, ECDSA P-256 `keyFingerprint` verification badge, explicit Responder Confirmation timeline card, copy ID, honest cancel disclaimer. — `AUTOMATED_TESTED`
- [x] **12.7** User-friendly Nearby & Relay screen with real-link `PeerNodeVisualizer`, UDP `8766` **Find on Wi-Fi** gateway discovery chips, responder ack sync count, no raw GATT jargon. — `AUTOMATED_TESTED`
- [x] **12.8** Settings & Privacy screen with `Signing key (ECDSA P-256)` fingerprint row, theme selector, TTL selector (24/48/72 h), permissions, retention cleanup, honest unencrypted-SQLite & cryptographic disclosures. — `AUTOMATED_TESTED`
- [x] **12.9** Developer diagnostics strictly gated behind `BuildConfig.DEBUG` (excluded from release UI). — `IMPLEMENTED`
- [x] **12.10** Responsive layouts (320dp + large font scale, `NavigationRail` >= 600dp), Light/Dark themes, TalkBack semantics, English + reviewed Urdu RTL strings (`values-ur/strings.xml`). — `AUTOMATED_TESTED`
- [x] **12.11** Android Lint (`0` errors, `65` warnings), Compose UI/formatter (`15`) & Room (`9`) tests (`24` passing), and `9` updated `v0.4.0-rc` pixel-rendered screenshot inspections. — `AUTOMATED_TESTED`

## Phase 13–15: Routing Engine, Local Gateway, Android Release (`v0.4.0-rc`)

- [x] **13.1–13.5** Multi-hop routing engine (`MIGRATION_3_4`, `MIGRATION_4_5`, `relay_events`, paginated `INVENTORY`/`INVENTORY_REQUEST`, bidirectional `RECEIPT` propagation, binary spray-and-wait conservation, 21-scenario `A → B → C` & closed-loop `Gateway → B → A` `SOFTWARE SIMULATION`). — `AUTOMATED_TESTED` (physical 3-phone test pending)
- [x] **14.1–14.3** FastAPI + SQLite local gateway (`8/8 pytest`: cross-language ECDSA P-256 verify, `/api/v1/receipts`, CSV/JSON export, SSE `/api/v1/events`, UDP `8766` auto-discovery, SQLite schema migration), Android LAN sync (`4/4 LocalGatewayClientTest` + `2026-11-21` `v0.3.0-beta` physical Itel A50C upload via USB ADB bridge), and offline React/TypeScript command console (`v0.4.0`, SVG `TacticalMapPanel`, `vite build` clean) (Milestone 5). — `PHYSICALLY_VALIDATED` *(USB bridge `v0.3.0-beta`)* / `AUTOMATED_TESTED` *(standalone wireless Wi-Fi/hotspot + `v0.4.0-rc` hardware re-test pending)*
- [x] **15.1–15.4** Release hardening & submission package (`v0.4.0-rc`, `64/64` automated tests): externalized signing script (`scripts/build-signed-release.ps1`), R8 minification & resource shrinking (`2.16 MB` unsigned release APK, `15` kept `$$serializer` classes, debug diagnostics stripped), CI workflow, ordinary-user install & sanitized Git guide (`docs/RELEASE_AND_INSTALLATION_GUIDE.md`), demo/submission package (`docs/DEMO_AND_SUBMISSION_GUIDE.md`), and verified Compose screenshots (`docs/screenshots/android/`). — `AUTOMATED_TESTED` (final signed release APK awaits maintainer's local external keystore; remote push/CI run awaits explicit approval)
