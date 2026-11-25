# AFTERNET (`v0.7.0-rc`) — Kiroween Hackathon Submission & Judge Guide

> **When cellular towers, mobile data, DNS, and cloud infrastructure die, emergency survival still has to work.**

AFTERNET is an **offline-first, cross-platform, cryptographic emergency communication and disaster-command system** combining native Android BLE GATT store-carry-forward networking, a zero-install browser PWA (`?mode=sos`) with offline `localStorage` outbox + air-gap QR codes, pure-Kotlin & pure-TypeScript ISO/IEC 18004 QR encoders, a zero-radio survival beacon (Morse SOS flashlight + 3 kHz acoustic whistle), and an internet-independent FastAPI command station featuring explainable triage, Haversine spatial clustering, `[SAFE CHECK-IN]` family lookup, UN-OCHA/NATO SITREPs, federated station bundles, and a **native stdio MCP server for Kiro IDE**.

---

## 1. Kiroween Track Positioning

### Primary Track: **Frankenstein**
AFTERNET stitches together five normally incompatible worlds into one seamless disaster-survival organism that operates **100% off-grid**:
1. **Pure-Kotlin / JVM Protocol Core (`:protocol`)** + **Apple Swift CoreBluetooth Package (`ios/AfternetIOS/`)** verified against canonical cross-platform golden wire vectors (`docs/protocol-test-vectors-v1.json`).
2. **Low-Level Android BLE GATT Radio Mesh** (`NativeBleTransport.kt` with RSSI nearest-peer ordering, Central-Only fallback, Android 13–16 GATT APIs, and `AndroidKeyStore` hardware ECDSA P-256 + TOFU key pinning).
3. **Pure-Python Stdlib Cryptography & Triage Command Server** (`gateway/backend/` implementing zero-dependency FIPS 186-4 ECDSA P-256 verification, zip-bomb-safe `AFTERNET:V1:`/`ACK:` codecs, Haversine clustering, `[SAFE CHECK-IN]` family search, and UN-OCHA/NATO `SITREP` Markdown).
4. **Zero-CDN Offline React + TypeScript PWA** (`gateway/dashboard/` shipping custom stored-block RFC 1950 zlib + ISO/IEC 18004 QR encoders, Service Worker `/sw.js`, Blackout OLED night-vision mode, and pure-SVG tactical maps).
5. **Offline Kiro Stdio MCP Bridge** (`gateway/backend/mcp_server.py` letting Kiro query live triage queues, spatial hotspots, air-gap QR packets, and field SITREPs directly over JSON-RPC 2.0).

### Secondary Fit: **Resurrection**
Resurrects survivor agency and situational command after catastrophic infrastructure blackouts — turning isolated smartphones and ordinary laptops into self-contained digital + optical/acoustic emergency infrastructure with zero cloud dependency.

---

## 2. How AFTERNET Uses All 4 Pillars of Kiro (Technological Implementation)

| Kiro Pillar | Workspace Artifacts | Concrete Role in AFTERNET |
|---|---|---|
| **1. Specs** | [`.kiro/specs/afternet/`](../.kiro/specs/afternet/requirements.md) (`requirements.md`, `design.md`, `tasks.md`) + 7 domain specs (`android-application`, `ble-reliability`, `emergency-messaging`, `offline-routing`, `local-gateway`, `android-release`, `ios-interoperability`) | Every wire limit, additive Room migration (`v1→v5`), TOFU security rule, triage rule, and verification status (`AUTOMATED_TESTED` vs `PHYSICALLY_VALIDATED`) stays traceable from spec to code & tests. |
| **2. Steering** | [`.kiro/steering/product.md`](../.kiro/steering/product.md), [`tech.md`](../.kiro/steering/tech.md), [`structure.md`](../.kiro/steering/structure.md) | Enforces non-negotiable engineering discipline: local-save-first, honest rescue semantics (`RECEIVED_BY_GATEWAY` ≠ `ACKNOWLEDGED_BY_RESPONDER`), ACK-strictly-after-Room-commit, zero OEM/model branches, zero fabricated peers/incidents, and strict release-build stripping (`BuildConfig.DEBUG`). |
| **3. Hooks** | [`protocol-tests-on-save.json`](../.kiro/hooks/protocol-tests-on-save.json), [`gateway-pytest-on-save.json`](../.kiro/hooks/gateway-pytest-on-save.json), [`dashboard-build-on-save.json`](../.kiro/hooks/dashboard-build-on-save.json) | Automatically re-verify protocol JVM tests (`25/25`), FastAPI/MCP pytest (`14/14`), and the offline Vite PWA bundle (`35` modules) whenever Kotlin, Python, or TypeScript sources are saved. |
| **4. MCP Server** | [`.kiro/settings/mcp.json`](../.kiro/settings/mcp.json) + [`gateway/backend/mcp_server.py`](../gateway/backend/mcp_server.py) | Zero-dependency JSON-RPC 2.0 stdio MCP server exposing 6 station intelligence tools (`afternet_gateway_health`, `afternet_list_triage_queue`, `afternet_detect_hotspots`, `afternet_generate_sitrep`, `afternet_decode_airgap_packet`, `afternet_verify_protocol_vectors`). Tested live over subprocess stdio inside `pytest`. |

---

## 3. 60-Second Offline Judge Verification (No Phones or Internet Required)

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify-all-offline.ps1
```

Add `-IncludeAndroid` to also run the full 41 Android Robolectric/Room/Compose/3-Node Simulation tests, Android Lint, and debug APK build:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify-all-offline.ps1 -IncludeAndroid
```

---

## 4. 3-Minute Demo Flow for Judges

1. **0:00–0:45 — Zero-Radio Survival & Local-First SOS (Android + ICE + Rescue Beacon):** Show airplane/offline mode -> optional **Emergency Medical / ICE Card** + 1-tap SOS or **`I Am Safe / Shelter Check-In (P5)`** preset -> **Rescue Beacon** (Morse `··· --- ···` Camera2 torch without `CAMERA` permission + 3 kHz acoustic whistle).
2. **0:45–1:40 — Nearest-Peer BLE Mesh & Browser-to-Android Air-Gap QR Bridge:** Show RSSI nearest-peer BLE transfer (`Realme Note 50 ↔ Itel A50C` physical proof under `docs/validation/`) AND demonstrate the `AFTERNET:V1:` pure-Kotlin / pure-TypeScript QR bridge (even if Wi-Fi drops, a Citizen browser outbox renders a scannable `AFTERNET:V1:` QR for nearby Android phones or responder stations).
3. **1:40–3:00 — Responder Command Console, Intelligence & Kiro MCP:** Launch `gateway/backend/run_gateway.ps1`, switch to **Blackout OLED**, inspect explainable `Triage X/100` + operational resource tags (`MEDICAL_TRAUMA`, `BOAT_EVACUATION`), click Haversine Hotspot rings on the offline SVG map, run `[SAFE CHECK-IN]` lookup (`/api/v1/welfare`), generate a 1-click **UN-OCHA/NATO `SITREP`**, and demonstrate Kiro calling `afternet_generate_sitrep` / `afternet_verify_protocol_vectors` via MCP!

---

## 5. Honest Verification Ledger (`v0.7.0-rc`, Version Code `7`)

| Tier | Exact Verified Scope | Result |
|---|---|---|
| `AUTOMATED_TESTED` (Kotlin Protocol) | `:protocol:test` (golden vectors, ECDSA, framing, spray budgets, `OutgoingConnectionPolicy`, `OfflineRelayPacket` + stored-block zlib, `QrMatrix`, `EmergencyIntelligence`) | **`25 / 25` passing** |
| `AUTOMATED_TESTED` (Android & Simulation) | `ReportRepositoryRoomTest` (`10`), `ThreeNodeRoutingSimulationTest` (`8` **SOFTWARE SIMULATION** / `21` scenarios), `AfternetUiAndScreenshotTest` (`11`), `UiStateFormattersTest` (`5`), `LocalGatewayClientTest` (`4`), `SurvivalFeaturesTest` (`3`) | **`41 / 41` passing**, **`0` Lint errors** (`67` warnings), `app-debug.apk` `17.37 MB`, `app-release-unsigned.apk` `2.19 MB` |
| `AUTOMATED_TESTED` (Gateway, PWA & Kiro MCP) | `gateway/backend/tests/test_gateway.py` (FastAPI SQLite, ECDSA/TOFU, triage/clusters, welfare, SITREP, air-gap packets, advisories, federation, live stdio MCP subprocess) + `npm run build` PWA | **`14 / 14` pytest passing**, **`35` Vite modules** (`0` errors) |
| `PHYSICALLY_VALIDATED` (2-Phone Hardware `2026-11-21`) | `v0.5.0-rc` & `v0.3.0-beta` on **Realme Note 50 ↔ Itel A50C**: wireless `AndroidKeyStore` signed BLE transfer, RSSI `-49 dBm` UI, Room `v4→v5` migration, `force-stop` persistence, USB-bridged FastAPI sync + `403`/`200` responder ack, wireless BLE `RECEIPT` return | **Recorded** in [`docs/validation/2026-11-21-v050-two-phone-acceptance/`](validation/2026-11-21-v050-two-phone-acceptance/README.md) |
| Pending / Blocked Hardware Items | Fresh physical re-test of `v0.6.0–v0.7.0-rc` additions, isolated wireless hotspot LAN upload off university `eduroam`, mobile browser Citizen PWA capture, Central-Only chipset test, macOS/Xcode iPhone BLE (`BLOCKED`), physical 3-phone `A→B→C` routing, external keystore signing | **Explicitly disclosed — never inflated** |
