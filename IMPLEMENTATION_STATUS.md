# AFTERNET Implementation Status

**Date:** 2026-11-20  
**App version:** `0.3.0-beta` (`versionCode = 3`)  
**Current completed milestones:** Milestone 0 (audit & baseline protection), Milestone 1 (Antigravity + Kiro synchronized governance, threat model), Milestone 2 (AFTERNET product design system & offline bundled fonts), Milestone 3 (functional Android SOS product screens — **UI frozen**), Milestone 4 (production multi-hop store-carry-forward routing engine, Room v4 `relay_events`, and 20-scenario 3-node **SOFTWARE SIMULATION**), Milestone 5 (internet-independent FastAPI/SQLite local gateway, offline React/TypeScript responder dashboard, and opt-in Android local-LAN sync), and Milestone 7 release hardening (R8/ProGuard release minification, externalized signing config, CI workflow, ordinary-user install & sanitized Git publication guide).

Every claim below distinguishes `IMPLEMENTED`, `AUTOMATED_TESTED`, `SOFTWARE SIMULATION`, and `PHYSICALLY_VALIDATED`. Physical validation applies strictly to the historical device pairs documented under `docs/validation/`.

## 1. Status by Area

| Area | Verification Tier | Evidence |
|---|---|---|
| Protocol core (`protocol/`): framing, SHA-256 envelope, JSON codecs, paginated `INVENTORY`/`INVENTORY_REQUEST`, 7 product + 3 legacy categories, optional `affectedPeople` & `location.capturedAtMs`, validation, spray budgets, `OutgoingConnectionPolicy` | `AUTOMATED_TESTED` (`19/19` JVM tests passing) | `protocol/src/test/kotlin/` (`ProtocolCoreTest`, `OutgoingConnectionPolicyTest`) |
| Native BLE GATT direct transfer, Room persistence, `ACK STORED`, `DUPLICATE_STORED`, failure injection (realme-itel) | `PHYSICALLY_VALIDATED` (pair-level, prior `v0.1.0-alpha` build) | `docs/validation/` (realme Note 50 ↔ itel A50C/A669L, realme ↔ SEGO Note 70, realme ↔ Samsung Galaxy A21s) |
| BLE rotating-address backoff (`OutgoingConnectionPolicy`) & 5-min scanner watchdog | `AUTOMATED_TESTED` / `IMPLEMENTED` (physical re-test pending) | `OutgoingConnectionPolicyTest` (9 tests), `NativeBleTransport.kt` |
| Room local persistence (additive schema v1 → v2 → v3 → v4 with `relay_events`, transactional `ReportRepository`, rollback, dedup, conflict rejection) | `AUTOMATED_TESTED` (`7/7` Room tests passing) | `ReportRepositoryRoomTest` |
| Multi-hop store-carry-forward routing (`INVENTORY`/`INVENTORY_REQUEST`, binary spray-and-wait conservation, persistent forwarding queue, 3-node A → B → C **SOFTWARE SIMULATION**) | `AUTOMATED_TESTED` (`SOFTWARE SIMULATION` — `7/7` suites / 20 mandatory scenarios passing; physical 3-phone test pending) | `ThreeNodeRoutingSimulationTest`, `OutgoingDelivery.kt`, `docs/adr/0002-multi-hop-routing-and-budget-conservation.md` |
| Product design system & Android SOS screens (UI frozen; surgical additions for `FORWARDED`, `relay_events`, and local LAN gateway sync) | `AUTOMATED_TESTED` (`12/12` UI & formatter tests passing; physical re-test pending) | `AfternetUiAndScreenshotTest`, `UiStateFormattersTest`, `:app:lintDebug` (0 errors), `:app:lintVitalRelease` (0 errors) |
| Local emergency gateway & responder dashboard (`gateway/backend/` FastAPI/SQLite, `gateway/dashboard/` offline React/TS, Android `LocalGatewayClient`) | `AUTOMATED_TESTED` (`6/6` FastAPI `pytest` + `3/3` Android `LocalGatewayClientTest` + live private-LAN bind verified; React `tsc -b && vite build` clean; physical phone-to-laptop LAN test pending) | `gateway/backend/tests/test_gateway.py`, `LocalGatewayClientTest.kt`, `gateway/backend/run_gateway.ps1`, `gateway/dashboard/dist/` |
| Release packaging & distribution (R8 minification + resource shrinking, ProGuard rules, externalized signing script, CI workflow, user install & demo/sanitized Git guides) | `AUTOMATED_TESTED` / `IMPLEMENTED` (`2.13 MB` unsigned R8 release APK verified with debug diagnostics stripped by R8; final signed release APK awaits maintainer's local external keystore via `scripts/build-signed-release.ps1`) | `android-app/app/build.gradle.kts`, `proguard-rules.pro`, `scripts/build-signed-release.ps1`, `docs/RELEASE_AND_INSTALLATION_GUIDE.md`, `docs/DEMO_AND_SUBMISSION_GUIDE.md` |
| Background relay foreground service | `DEFERRED` (Milestone 6; foreground-only today) | Stub `RelayService.kt` |
| iOS native CoreBluetooth app | `BLOCKED` / `DEFERRED` (Milestone 8; needs macOS, Xcode, iPhone) | `docs/IOS_INTEROPERABILITY.md` |

## 2. Known Limitations (Honest Disclosure)

1. **Physical re-validation pending for `v0.3.0-beta`:** The Milestone 3 UI, Room v3/v4 migrations, `OutgoingConnectionPolicy`, scanner watchdog, multi-hop `A → B → C` routing, and phone-to-laptop LAN gateway upload have `54/54` passing automated tests (including the 20-scenario 3-node **SOFTWARE SIMULATION**), but have not yet been re-run on physical phones. Physical evidence in `docs/validation/` remains strictly pair-level direct BLE validation from `v0.1.0-alpha`.
2. **Signed release APK awaits maintainer's external keystore:** `:app:minifyReleaseWithR8` and `:app:assembleRelease` succeed cleanly (`2.13 MB`), producing an unsigned release APK until the maintainer supplies their local external keystore via `AFTERNET_KEYSTORE_*` or gitignored `android-app/keystore.properties` (see `docs/RELEASE_AND_INSTALLATION_GUIDE.md`).
3. **Foreground-only BLE:** Heartbeat, discovery, and relay run only while the app is active in foreground. Background relay is deferred to Milestone 6.
4. **No encryption at rest or message signatures in v1:** Local SQLite on Android and gateway SQLite on laptop are unencrypted at rest (Android DB is excluded from OS cloud backups), BLE characteristics carry plaintext JSON, LAN HTTP is cleartext over local private Wi-Fi/hotspot (public cleartext URLs are blocked in `LocalGatewayClient`), and SHA-256 verifies payload integrity only (see `docs/SECURITY_THREAT_MODEL.md`).
5. **Known hardware observations:** Spontaneous Bluetooth-off events on Itel and scanner stall on Realme were observed in Nov 2026 testing; app recovers cleanly on BT toggle and has a 5-min scanner watchdog mitigation, though OEM stack root causes remain unknown.

## 3. Remaining Physical & Release Steps

1. **Sign release APK locally** using an external keystore outside Git (`docs/RELEASE_AND_INSTALLATION_GUIDE.md` Section 2) and record its `apksigner` verification & SHA-256.
2. **Physical 3-phone `A → B → C` BLE relay + laptop LAN gateway validation** on realme Note 50, itel A50C, and SEGO Note 70 / Samsung Galaxy A21s, recording sanitized evidence under `docs/validation/`.
3. **Optional sanitized public Git publication** via an orphan `public-release` branch after creating an offline backup bundle (`docs/RELEASE_AND_INSTALLATION_GUIDE.md` Section 4), only with explicit owner approval.
4. **Post-submission roadmap:** Milestone 6 (Background Relay foreground service), encryption at rest & sender signatures, and Milestone 8 (iOS CoreBluetooth).
