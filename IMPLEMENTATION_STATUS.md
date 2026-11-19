# AFTERNET Implementation Status

**Date:** 2026-11-19  
**App version:** `0.2.0-alpha` (`versionCode = 2`)  
**Current completed milestones:** Milestone 0 (audit & baseline protection), Milestone 1 (Antigravity + Kiro synchronized governance, threat model), Milestone 2 (AFTERNET product design system & offline bundled fonts), Milestone 3 (functional Android SOS product screens wired to Room v3 and native BLE).

Every claim below distinguishes `IMPLEMENTED`, `AUTOMATED_TESTED`, and `PHYSICALLY_VALIDATED`. Physical validation applies strictly to the historical device pairs documented under `docs/validation/`.

## 1. Status by Area

| Area | Verification Tier | Evidence |
|---|---|---|
| Protocol core (`protocol/`): framing, SHA-256 envelope, JSON codecs, 7 product + 3 legacy categories, optional `affectedPeople` & `location.capturedAtMs`, validation, budgets, `OutgoingConnectionPolicy` | `AUTOMATED_TESTED` (17 JVM tests passing) | `protocol/src/test/kotlin/` (`ProtocolCoreTest`, `OutgoingConnectionPolicyTest`) |
| Native BLE GATT direct transfer, Room persistence, `ACK STORED`, `DUPLICATE_STORED`, failure injection (realme-itel) | `PHYSICALLY_VALIDATED` (pair-level, prior v0.1.0-alpha build) | `docs/validation/` (realme Note 50 ↔ itel A50C/A669L, realme ↔ SEGO Note 70, realme ↔ Samsung Galaxy A21s) |
| BLE rotating-address backoff (`OutgoingConnectionPolicy`) & 5-min scanner watchdog | `AUTOMATED_TESTED` / `IMPLEMENTED` (physical re-test pending) | `OutgoingConnectionPolicyTest` (9 tests), `NativeBleTransport.kt` |
| Room local persistence (additive schema v1 → v2 → v3, transactional `ReportRepository`, rollback, dedup, conflict rejection) | `AUTOMATED_TESTED` (6 Room tests passing) | `ReportRepositoryRoomTest` |
| Product design system (Deep Navy/Teal/Mint/Warm White/Emergency Red, Light & Dark themes, offline Manrope/Inter/Roboto Mono + SIL OFL 1.1 licenses, reduced motion) | `AUTOMATED_TESTED` | `com.afternet.ui.theme.*`, `res/font/`, `assets/licenses/`, 9 rendered screenshots |
| Android SOS product screens (Onboarding, Home, Create SOS, Reports, Incident Details, Nearby & Relay, Settings & Privacy, Urdu RTL, debug-gated Diagnostics) | `AUTOMATED_TESTED` (12 UI & formatter tests passing; physical re-test pending) | `AfternetUiAndScreenshotTest`, `UiStateFormattersTest`, `:app:lintDebug` (0 errors) |
| Multi-hop store-carry-forward routing (`INVENTORY`, forwarding loop, 3-node simulation) | `NOT_STARTED` (Milestone 4) | Pure budget helpers only in `protocol/Routing.kt` |
| Local emergency gateway & responder dashboard (FastAPI/SQLite + React/TS) | `NOT_STARTED` (Milestone 5) | `.kiro/specs/local-gateway/spec.md` |
| Background relay foreground service | `NOT_STARTED` (Milestone 6; foreground-only today) | Stub `RelayService.kt` |
| Signed production Android release APK | `NOT_STARTED` (Milestone 7; unsigned release compiles cleanly today) | `.kiro/specs/android-release/spec.md` |
| iOS native CoreBluetooth app | `BLOCKED` (Milestone 8; needs macOS, Xcode, iPhone) | `docs/IOS_INTEROPERABILITY.md` |

## 2. Known Limitations (Honest Disclosure)

1. **Physical re-validation pending for v0.2.0-alpha:** New UI screens, Room `MIGRATION_2_3`, `OutgoingConnectionPolicy`, and scanner watchdog have automated tests and compile cleanly, but have not yet been re-tested on physical phones.
2. **Multi-hop routing not built yet:** `OutgoingDelivery` currently transfers local-origin reports directly to established peers; `INVENTORY` exchange and multi-hop forwarding (`A → B → C`) are scheduled for Milestone 4.
3. **Foreground-only BLE:** Heartbeat and discovery run only while the app is active in foreground. Background relay is Milestone 6.
4. **No encryption at rest or message signatures in v1:** Local SQLite is unencrypted (excluded from OS cloud backups), BLE characteristics carry plaintext JSON, and SHA-256 verifies integrity only (see `docs/SECURITY_THREAT_MODEL.md`).
5. **Known hardware observations:** Spontaneous Bluetooth-off events on Itel and scanner stall on Realme were observed in Nov 2026 testing; app recovers cleanly on BT toggle and has a 5-min scanner watchdog mitigation, though OEM stack root causes remain unknown.
6. **Resolved earlier issues:** Full-row location switch toggle bug fixed (`CreateSosScreen.kt`); `LocalLifecycleOwner` deprecation warning fixed (`DiagnosticsScreen.kt`); Developer Diagnostics gated strictly behind `BuildConfig.DEBUG`.

## 3. Next Concrete Milestones

1. **Milestone 4 — Production Store-Carry-Forward Routing:** Persistent forwarding queue, `INVENTORY` frame exchange, binary-spray budget updates strictly after ACK, relay-event history, and 3-node `A → B → C` software simulation with independent Room databases.
2. **Milestone 5 — Local Emergency Gateway & Dashboard:** FastAPI + SQLite local server, local-LAN phone upload, React + TypeScript dashboard with no-internet fallback.
3. **Milestone 6 — User-Controlled Background Relay:** Foreground service with honest OS-restriction states and battery/lifecycle testing.
4. **Milestone 7 — Signed Android Release:** Externalized signing credentials, R8/ProGuard verification, CI run, ordinary-user installation instructions.
