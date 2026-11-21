# AFTERNET — Physical Integration, Demo Script & Submission Package

**Release:** `v0.4.0-rc` (`versionCode = 4`, `com.afternet`)  
**Verification rule:** Always keep **Physical-device validation**, **Automated software simulation**, and **Unvalidated / deferred capabilities** strictly separated. Never claim physical three-phone mesh or signed production deployment until actually executed and recorded.

---

## 1. End-to-End System Architecture

```mermaid
flowchart LR
    subgraph A["Phone A — Origin (Android, Offline)"]
        A_UI["Compose SOS UI\n(1-tap templates + ECDSA P-256)"]
        A_DB[("Room SQLite v5\nmessages + copy_state\n+ relay_events + sigs")]
        A_BLE["Native BLE GATT + RelayService\n+ Binary Spray Engine"]
        A_UI --> A_DB --> A_BLE
    end

    subgraph B["Phone B — Carrier (Android, Offline)"]
        B_BLE["Native BLE GATT + RelayService\nINVENTORY / MESSAGE / RECEIPT"]
        B_DB[("Room SQLite v5\nCommit before ACK_STORED")]
        B_LAN["LocalGatewayClient\n(UDP 8766 discovery + HTTP)"]
        B_BLE --> B_DB --> B_LAN
    end

    subgraph C["Phone C — Optional 2nd Hop\n(Software-simulated today;\nphysical 3-phone test pending)"]
        C_BLE["Native BLE GATT\nINVENTORY_REQUEST -> Forward"]
        C_DB[("Room SQLite v5")]
        C_BLE --> C_DB
    end

    subgraph GW["Laptop Local Emergency Gateway (No Internet Required)"]
        API["FastAPI Server (0.0.0.0:8765)\nSHA-256 + ECDSA P-256 Verify\n+ UDP 8766 + SSE /api/v1/events"]
        SQL[("Gateway SQLite (WAL)\nRECEIVED_BY_GATEWAY vs\nACKNOWLEDGED_BY_RESPONDER")]
        DASH["Offline React/TS Console\nSVG Tactical Map + SSE + CSV/JSON"]
        API --> SQL --> DASH
    end

    A_BLE -- "Native BLE GATT + Return RECEIPT\n(No internet / no SIM)" --> B_BLE
    B_BLE -. "Multi-hop BLE relay + RECEIPT\n(AUTOMATED_TESTED simulation)" .-> C_BLE
    B_LAN -- "Isolated Local Wi-Fi / Hotspot\n(No internet/WAN)" --> API
    API -. "GET /api/v1/receipts -> Return Loop" .-> B_LAN
    C_DB -. "Optional LAN sync" .-> API
```

---

## 2. Offline Local Network & Windows Firewall Setup (Pre-Flight)

> **Critical networking rule:** `http://127.0.0.1:8765` works **only** inside the laptop's own browser. Android phones **must** use the laptop's current dynamic private LAN IPv4 address printed by `run_gateway.ps1` (for example, `http://<current-laptop-private-ip>:8765`). Always re-check `run_gateway.ps1` whenever you switch routers or hotspots.

1. **Create an internet-independent local Wi-Fi network:**
   - Option A: A trusted personal Wi-Fi router with its WAN / internet cable unplugged.
   - Option B: A dedicated mobile hotspot with mobile data **turned OFF** (client/AP isolation disabled so peer devices on the hotspot can reach the laptop).
2. **Connect BOTH the laptop and Phone B (Itel) to that isolated Wi-Fi.**
3. **Firewall & Network Profile Security Rule (Run Once in Administrator PowerShell):**
   - **NEVER change a shared university, hostel, or public Wi-Fi network to `Private`, and NEVER disable Windows Firewall.**
   - Only mark your **own dedicated, trusted personal hotspot or offline router** as `Private` by explicit profile name, and allow inbound TCP `8765` strictly on `Profile Private`:
   ```powershell
   # Inspect active connection profiles and identify ONLY your trusted hotspot/router name:
   Get-NetConnectionProfile

   # Switch ONLY your trusted isolated hotspot/router SSID to Private:
   Set-NetConnectionProfile -Name "<Your-Trusted-Hotspot-SSID>" -NetworkCategory Private

   # Allow inbound TCP 8765 strictly on Private networks for the gateway Python process:
   New-NetFirewallRule -DisplayName "AFTERNET Local Gateway (TCP 8765)" `
     -Direction Inbound `
     -Program "D:\offline-emergency-relay\gateway\backend\.venv\Scripts\python.exe" `
     -Protocol TCP -LocalPort 8765 -Profile Private -Action Allow
   ```
4. **Start the gateway (with hidden interactive prompt for responder station token):**
   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File d:\offline-emergency-relay\gateway\backend\run_gateway.ps1 -PromptResponderToken
   ```
   `run_gateway.ps1` prompts for your token using hidden input (kept in process memory only), then prints the exact laptop dashboard URL (`http://127.0.0.1:8765`) AND every active private LAN IPv4 URL (`http://<current-laptop-private-ip>:8765`), along with live profile and firewall diagnostics.

---

## 3. Physical Two-Phone-to-Laptop Integration Runbook (`Realme A → Itel B → Laptop`)

Use **synthetic emergency data only** (clearly prefixed with `[SYNTHETIC DEMO]`) because protocol v1 does not yet encrypt SQLite at rest or sign messages cryptographically.

> **Debug vs. Release APK Certificate Coexistence:** `app-debug.apk` (Android SDK debug key) and `app-release.apk` (`afternet-release.jks`) use different signing certificates. Android blocks installing a release-signed APK directly over an existing debug install (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). Run and collect physical debug acceptance evidence via [`scripts/run-physical-gateway-acceptance.ps1`](../scripts/run-physical-gateway-acceptance.ps1) **before** replacing a phone's debug build with a clean release APK install.

| Step | Device | Action | Expected Honest State |
|---|---|---|---|
| 1 | Realme (A) & Itel (B) | Install the `v0.3.0-beta` `app-debug.apk` preserving existing data via `scripts/run-physical-gateway-acceptance.ps1 -InstallDebug` (or clean-install the **signed** `app-release.apk` via Files app). Turn mobile data and internet OFF. | Both launch cleanly with existing reports retained across Room `MIGRATION_3_4`. |
| 2 | Realme (A) | Create a synthetic SOS (e.g. `MEDICAL`, `P1`, `[SYNTHETIC DEMO] Two injured near Canal Bridge`, optional affected people = `2`, optional location toggle). | Saves locally to Room first: `"Emergency report saved on this device."` (never claims rescue). |
| 3 | Realme (A) & Itel (B) | Open **Nearby & Relay** on both phones and start discovery. | Real native BLE GATT connection & HELLO handshake establish. |
| 4 | Realme (A) → Itel (B) | Wait for automatic transfer (`INVENTORY` → `MESSAGE` → Room commit → `ACK STORED`). | Itel stores the report in Room; Realme transitions to **Stored by nearby peer**. |
| 5 | Realme (A) | Disconnect or turn **Bluetooth OFF** on Realme (A). | Itel retains the carried report and forwarding state in Room SQLite. |
| 6 | Laptop | Start `run_gateway.ps1 -PromptResponderToken` and open `http://127.0.0.1:8765`. | Dashboard shows **Gateway Online**, `0` incidents, empty-state banner. Capture `docs/screenshots/dashboard/01-gateway-empty.png`. |
| 7 | Itel (B) + Laptop | Connect Itel (B) and laptop to the same isolated local Wi-Fi (no internet). | Private IPv4 reachable on port `8765`. |
| 8 | Itel (B) | In **Nearby & Relay → Local Emergency Gateway (Wi-Fi / LAN)**, enter `http://<current-laptop-private-ip>:8765`, tap **Test**, then **Sync Reports**. | Gateway validates schema + SHA-256 digest, persists to SQLite, returns `STORED` + `RECEIVED_BY_GATEWAY`. Itel updates report to **At local gateway**. |
| 9 | Laptop Browser | Observe the live dashboard (`http://127.0.0.1:8765`). | Incident appears with `RECEIVED_BY_GATEWAY` (NOT rescued), real timestamps, origin & carrier IDs, offline coordinate fallback panel, and gateway relay timeline. Capture `docs/screenshots/dashboard/02-gateway-received-synthetic.png`. |
| 10 | Laptop Browser | Verify invalid responder token returns `403`, then submit **Confirm Responder Acknowledgement** with the valid station token, responder name, and note (do not show token in screenshots). | Transitions explicitly to `ACKNOWLEDGED_BY_RESPONDER` with audit event `RESPONDER_ACKNOWLEDGED`. Capture `docs/screenshots/dashboard/03-gateway-responder-ack-synthetic.png`. |
| 11 | Record Evidence | Run `scripts/run-physical-gateway-acceptance.ps1 -CollectEvidence` and complete [`docs/validation/TEMPLATE-two-phone-gateway-validation.md`](validation/TEMPLATE-two-phone-gateway-validation.md). | Sanitized physical evidence saved under `docs/validation/` (zero raw ADB serials, MACs, tokens, or personal data). |

### Optional Third-Phone Extension (`Realme A → Itel B → SEGO/Samsung C → Laptop`)
If a third compatible Android phone becomes available:
- After Step 5 (with Realme A OFF), bring Phone C near Phone B over BLE.
- Observe `INVENTORY` → `INVENTORY_REQUEST` → `MESSAGE` → `ACK STORED` from B to C (B transitions to **Forwarded**, C stores the report).
- Then disconnect B and sync Phone C to the Laptop Gateway over offline Wi-Fi.
- Record separately under `docs/validation/`. Until executed on 3 physical phones, state clearly that 3-node multi-hop is verified via **automated software simulation** only.

---

## 4. Accurate 3-Minute Submission Demonstration Script (`v0.4.0-rc`)

1. **0:00–0:45 — Problem & Offline-First Local Survival (Phone A: Realme Note 50)**
   - Show Phone A with Wi-Fi and mobile data OFF. Create a `[SYNTHETIC DEMO]` SOS report using a 1-tap category template (keeping optional location OFF by default, or demonstrating optional fresh GPS / configurable `24–72 h` TTL).
   - Emphasize: *"Saving an SOS never waits for internet, servers, or peers, signs the report locally with a per-install ECDSA P-256 key, and notice the app honestly states 'Saved on this device' — never pretending rescue is on the way."*
2. **0:45–1:40 — Background BLE GATT Relay & Durable Persistence (Phone A → Phone B: Itel A50C)**
   - Toggle **Start Relay** on Home to start the user-controlled `RelayService` foreground service, then open **Nearby & Relay** on both phones. Show wireless BLE GATT discovery, `HELLO` v1 / `INVENTORY` handshake, transfer, transactional Room SQLite commit before `ACK STORED`, and Phone A updating to *Stored by 1 nearby peer* (`8 + 8 = 16` binary-spray split; observed on `2026-11-21` `v0.3.0-beta` hardware).
   - Turn Bluetooth OFF on Phone A and force-stop AFTERNET on Phone B to prove Phone B durably retains the carried report across disconnect and process death.
3. **1:40–2:25 — Local Emergency Gateway, Closed-Loop Receipt & Responder Console (Phone B → Laptop)**
   - Launch `gateway\backend\run_gateway.ps1 -PromptResponderToken` on the laptop (`http://127.0.0.1:8765`, WAL SQLite + static offline React bundle + UDP `8766` LAN auto-discovery).
   - Connect either over an **isolated personal hotspot/router** (`Private` Windows network profile + tap **Find on Wi-Fi** on Nearby & Relay; never shared campus Wi-Fi) or the **USB ADB TCP bridge** (`adb reverse tcp:8765` with phone radios OFF, as used during `2026-11-21` `v0.3.0-beta` campus validation) and tap **Sync Reports** on Phone B.
   - Show the live SSE update (`GET /api/v1/events`), offline SVG `TacticalMapPanel`, and `RECEIVED_BY_GATEWAY` badge in the console; show `HTTP 403` without a valid responder token; then authenticate with the station token to transition explicitly to `ACKNOWLEDGED_BY_RESPONDER` with ECDSA key fingerprint badge and response latency. Note that `/api/v1/receipts` lets Phone B pull confirmations back over BLE `RECEIPT` frames to Phone A. Explicitly disclose whether live sync ran over wireless LAN or USB ADB bridge.
4. **2:25–3:00 — Multi-Hop Engine, Automated Verification & Honest Prototype Boundaries**
   - Cite the fresh verification suite (`64 / 64` passed: `20` protocol + `36` Android Room/routing/gateway/Compose + `8` FastAPI pytest; `0` Android Lint errors/fatal) and highlight `ThreeNodeRoutingSimulationTest` (`8` test suites / `21` scenarios on three independent persistent Room SQLite databases: `A → B → [A disconnects & B restarts] → C`, plus Scenario 21 closed-loop `A → B → Gateway → B → A` BLE `RECEIPT`).
   - Clarify honestly: *"Three-node A → B → C forwarding and closed-loop BLE receipts are verified in our automated software simulation using production Room databases and wire framing; wireless private-LAN hotspot upload, `v0.4.0-rc` physical hardware re-test (ECDSA/discovery/`RelayService`), three-phone hardware routing, and maintainer keystore signing are documented pending milestones."*
   - Summarize honest security disclosures cleanly: unencrypted SQLite (excluded from OS cloud backups along with `afternet_prefs`), plaintext BLE GATT / private-LAN HTTP payloads, local self-asserted ECDSA P-256 sender authentication without a public PKI (with explicit unverified labels for legacy unsigned v1 packets), and OEM battery limits on `RelayService`.

---

## 5. Verification Evidence & Submission Artifacts Checklist

- **Automated Test Suite (`64 / 64` passed, `0` failed, `0` skipped):**
  - `:protocol:test` — `20 / 20` (`ProtocolCoreTest` 11 + `OutgoingConnectionPolicyTest` 9, incl. `MessageCrypto` ECDSA P-256 & `ReceiptBody`)
  - `ReportRepositoryRoomTest` — `9 / 9` (additive migrations v1→v2→v3→v4→v5, `ttlHours` expiry, ECDSA signature verification, idempotent responder receipts, rollback, dedup, conflict rejection)
  - `ThreeNodeRoutingSimulationTest` — `8 / 8` test suites / `21 / 21` scenarios (**SOFTWARE SIMULATION**, incl. closed-loop Scenario 21 `A → B → Gateway → B → A` BLE `RECEIPT` propagation)
  - `LocalGatewayClientTest` — `4 / 4` (RFC 1918 LAN URL enforcement, signed ingest + carried sync, `/api/v1/receipts` pull, UDP `8766` discovery packet parsing, HTTP 500 honesty)
  - `AfternetUiAndScreenshotTest` (`11`) + `UiStateFormattersTest` (`4`) — `15 / 15`
  - `gateway/backend` (`pytest`) — `8 / 8` (cross-language JDK-17 ECDSA P-256 verification, legacy SQLite migration, `/api/v1/receipts`, CSV/JSON export, SSE `/api/v1/events`, dedup, conflict `409`, expiry/size/category rejection, restart persistence, token auth, blank responder-name rejection, offline static dashboard serving)
- **Android Lint & Release Outputs (`v0.4.0-rc`, `versionCode = 4`):**
  - Android Lint: `0` fatal, `0` errors (`65` non-blocking Gradle/resource warnings in `lint-results-debug.xml`; `:app:lintDebug` and `:app:lintVitalRelease` passed).
  - `app-debug.apk`: `17.28 MB` (`18,117,277` bytes); `app-release-unsigned.apk`: `2.16 MB` (`2,265,099` bytes, R8-minified with `15` kept `$$serializer` classes and debug diagnostics stripped).
- **Physical Two-Phone Hardware Evidence (`2026-11-21`, `v0.3.0-beta` on Realme Note 50 ↔ Itel A50C ↔ Laptop FastAPI via USB ADB TCP bridge):**
  - Record & summary: [`docs/validation/2026-11-21-two-phone-offline-gateway/README.md`](validation/2026-11-21-two-phone-offline-gateway/README.md)
  - 5 physical device PNGs: `realme-01-sos-saved.png`, `realme-02-peer-stored.png`, `itel-01-received-ble.png`, `itel-02-gateway-synced.png`, `itel-03-detail-at-gateway.png`
  - Room DB, REST JSON, and sanitized logcats: `db-verification-summary.txt`, `gateway-incidents-sanitized.json`, `realme-note50-logcat-sanitized.txt`, `itel-a50c-logcat-sanitized.txt`
- **Historical Pair-Level Physical BLE Records (`2026-11-14`, `2026-11-16`):** [`docs/validation/README.md`](validation/README.md).
- **Automated Compose Pixel Renders (`v0.4.0-rc`, 9 synthetic renders):** [`docs/screenshots/android/`](screenshots/android/).
- **Offline React Responder Console Captures:** Open `http://127.0.0.1:8765` locally while recording with `[SYNTHETIC DEMO]` data to capture live browser views (`Empty`, `RECEIVED_BY_GATEWAY`, `ACKNOWLEDGED_BY_RESPONDER`, SVG `TacticalMapPanel`, Dark/Light).
- **Release & Sanitized Git Guide:** [`docs/RELEASE_AND_INSTALLATION_GUIDE.md`](RELEASE_AND_INSTALLATION_GUIDE.md) and [`scripts/build-signed-release.ps1`](../scripts/build-signed-release.ps1).
