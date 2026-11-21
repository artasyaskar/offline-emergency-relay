# AFTERNET Implementation Status

**Date:** 2026-11-21  
**App version:** `0.4.0-rc` (`versionCode = 4`)  
**Current completed milestones:** Milestone 0–5, Milestone 6 (`RelayService` connected-device foreground service), Milestone 7 release hardening, plus **`v0.4.0-rc` architectural & UX enhancements**: zero-dependency cross-language **ECDSA P-256 (`secp256r1`)** message signing & verification (Kotlin + Python parity), bidirectional closed-loop **responder confirmation receipt propagation** (`Gateway -> Phone B -> BLE RECEIPT -> Phone A`), **UDP LAN auto-discovery** (`port 8766`), working `24h/48h/72h` SOS TTL wiring, fresh-GPS fallback, 1-tap category quick templates, Reports search filter, and upgraded **Offline Responder Command Console** (pure-SVG `TacticalMapPanel`, SSE `/api/v1/events`, CSV/JSON/Print export, P1 alert chime, dark mode, operator shift session).

Every claim below distinguishes `IMPLEMENTED`, `AUTOMATED_TESTED`, `SOFTWARE SIMULATION`, and `PHYSICALLY_VALIDATED`. Physical validation applies strictly to the historical `v0.1.0-alpha` and `2026-11-21` (`v0.3.0-beta`) two-phone device evidence documented under `docs/validation/`.

## 1. Status by Area

| Area | Verification Tier | Evidence |
|---|---|---|
| Protocol core (`protocol/`): framing, SHA-256 envelope, **ECDSA P-256 signing & `ReceiptBody`**, paginated `INVENTORY`/`INVENTORY_REQUEST`, validation (`NackReason.INVALID_SIGNATURE`), spray budgets, `OutgoingConnectionPolicy` | `AUTOMATED_TESTED` (`20/20` JVM tests passing) | `protocol/src/test/kotlin/` (`ProtocolCoreTest`, `OutgoingConnectionPolicyTest`) |
| Native BLE GATT direct transfer, Room in-place migration, `INVENTORY` exchange, `ACK STORED`, binary-spray split (`8+8=16`), Itel BT-off recovery, 5-min watchdog trigger | `PHYSICALLY_VALIDATED` on **`v0.3.0-beta`** (`2026-11-21` realme ↔ itel, earlier `v0.1.0-alpha` pairs); `v0.4.0-rc` delta awaits physical re-test | `docs/validation/2026-11-21-two-phone-offline-gateway/` and earlier `docs/validation/` records |
| Room local persistence (additive schema `v1 -> v2 -> v3 -> v4 -> v5` with `relay_events`, ECDSA fields, & responder receipt fields; transactional `ReportRepository`, TTL fix, rollback, dedup, conflict protection) | `AUTOMATED_TESTED` (`9/9` Room tests incl. `v4 -> v5` migration) & `PHYSICALLY_VALIDATED` (`v2 -> v4` on `v0.3.0-beta`) | `ReportRepositoryRoomTest`, `docs/validation/2026-11-21-two-phone-offline-gateway/` |
| Multi-hop store-carry-forward routing (`INVENTORY`/`INVENTORY_REQUEST`, binary spray-and-wait conservation, **closed-loop BLE `RECEIPT` propagation**, 21-scenario 3-node **SOFTWARE SIMULATION**) | `AUTOMATED_TESTED` (`SOFTWARE SIMULATION` — `8/8` suites / 21 scenarios passing; physical 3-phone test still pending) | `ThreeNodeRoutingSimulationTest`, `OutgoingDelivery.kt`, `docs/adr/0002-multi-hop-routing-and-budget-conservation.md` |
| Product design system & Android SOS screens (1-tap templates, fresh GPS fallback, Home relay toggle, Reports search + filter, Responder Confirmation & ECDSA badge, UDP `"Find on Wi-Fi"`, Urdu RTL, debug-gated Diagnostics) | `AUTOMATED_TESTED` (`15/15`, `0` Lint errors) & `PHYSICALLY_VALIDATED` on `v0.3.0-beta` | `AfternetUiAndScreenshotTest`, `UiStateFormattersTest`, `docs/screenshots/android/` |
| Local emergency gateway & command console (`gateway/backend/` FastAPI/SQLite + pure-Python ECDSA P-256 + UDP `8766` discovery + `/api/v1/receipts` + `/api/v1/incidents/export` + `/api/v1/events` SSE; `gateway/dashboard/` SVG `TacticalMapPanel`, shift bar, dark mode, print/export; `LocalGatewayClient`) | `AUTOMATED_TESTED` (`8/8` FastAPI incl. JDK-17 signature parity + `4/4` Android loopback) & `PHYSICALLY_VALIDATED` on `v0.3.0-beta` via USB ADB bridge `adb reverse tcp:8765` | `gateway/backend/tests/test_gateway.py`, `LocalGatewayClientTest.kt`, `docs/validation/2026-11-21-two-phone-offline-gateway/` |
| Background relay foreground service (`RelayService`) | `IMPLEMENTED` (`connectedDevice` foreground service + live notification + Pause action; long-horizon physical battery/OEM stress test pending) | `android-app/app/src/main/java/com/afternet/service/RelayService.kt` |
| Release packaging & distribution (`2.16 MB` R8 unsigned release APK, `15` kept serializers, `DiagnosticsScreen` + `DeveloperMessageTest` stripped, external signing script) | `AUTOMATED_TESTED` (`IMPLEMENTED`; final signed APK awaits maintainer's local external keystore via `scripts/build-signed-release.ps1`) | `android-app/app/build.gradle.kts`, `proguard-rules.pro`, `scripts/build-signed-release.ps1` |
| iOS native CoreBluetooth app | `BLOCKED` / `DEFERRED` (Milestone 8; needs macOS, Xcode, iPhone) | `docs/IOS_INTEROPERABILITY.md` |

## 2. Known Limitations (Honest Disclosure)

1. **Remaining physical validations:** `2026-11-21` hardware validation verified **`v0.3.0-beta`** two-phone BLE + Room `v2 -> v4` migration + live Itel `LocalGatewayClient` upload via USB ADB TCP bridge (`adb reverse tcp:8765`). **Pending physical validation:** upgrading both test phones to `v0.4.0-rc` (`v4 -> v5` + signed reports + BLE responder receipt propagation + `RelayService`), isolated wireless Wi-Fi/hotspot phone-to-laptop upload (`UDP 8766` + `HTTP 8765`), live React console browser capture alongside sync, and a 3-phone physical `A -> B -> C` BLE test (currently verified by **SOFTWARE SIMULATION** only).
2. **Signed release APK awaits maintainer's external keystore:** `:app:minifyReleaseWithR8` and `:app:assembleRelease` succeed cleanly (`2.16 MB`), producing an unsigned release APK until the maintainer supplies their external keystore via `scripts/build-signed-release.ps1`.
3. **Self-signed authenticity vs PKI:** ECDSA P-256 proves per-install key possession and detects mid-flight alteration cleanly (`v0.4.0-rc`), without centralized PKI identity certificates.
4. **Unencrypted storage & plaintext transport in v1:** Android & gateway SQLite databases are unencrypted at rest (Android databases/keys excluded from OS cloud backups), BLE GATT carries plaintext JSON, and LAN HTTP is cleartext on private RFC 1918 networks only (see `docs/SECURITY_THREAT_MODEL.md`).
5. **Known hardware / OS constraints:** Spontaneous OEM Bluetooth-off events on Itel, 5-min scanner watchdog triggers on Realme, and aggressive OEM battery savers when app/foreground service runs long-term.

## 3. Remaining Physical & Release Steps

1. **Sign release APK locally** using an external keystore outside Git (`powershell -NoProfile -ExecutionPolicy Bypass -File scripts\build-signed-release.ps1`).
2. **Physical `v0.4.0-rc` + isolated wireless hotspot validation** off shared campus `eduroam`: verify UDP `"Find on Wi-Fi"`, ECDSA-signed upload, Responder Ack -> Phone B `/api/v1/receipts` -> BLE `RECEIPT` back to Phone A, and capture live browser `TacticalMapPanel` screenshots.
3. **Optional 3-phone `A -> B -> C` BLE test** when a third Android device is on hand.
4. **Optional GitHub push** of sanitized `public-release` or `main` after reviewing offline backups.
