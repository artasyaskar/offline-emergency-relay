# Feature Specification: Local Emergency Gateway & Dashboard (Milestone 5)

**Domain:** `.kiro/specs/local-gateway/`  
**Status:** `AUTOMATED_TESTED` (`v0.5.0-rc`: `9/9 pytest` incl. cross-platform golden wire vectors `docs/protocol-test-vectors-v1.json`, `relayedCount`/`directCount`/`categoryCounts`/`lanUrls`, ECDSA P-256 verification, `/api/v1/receipts`, CSV/JSON export, SSE, SQLite column migration; `4/4 LocalGatewayClientTest` incl. UDP `8766` auto-discovery & receipt pulling) & `PHYSICALLY_VALIDATED` *(v0.3.0-beta live Itel A50C upload via USB ADB TCP bridge `adb reverse tcp:8765`, `2026-11-21`; standalone wireless offline Wi-Fi/hotspot + `v0.5.0-rc` physical re-test pending off shared campus `eduroam`)*

## Architecture Constraints

- A laptop cannot receive distant BLE mesh traffic directly without an explicit transport path.
- Participating AFTERNET Android phones connect to the same internet-independent local Wi-Fi/LAN network (assisted by UDP LAN broadcast discovery on port `8766`), upload stored emergency reports (`POST /api/v1/incidents`), and pull responder confirmations back (`GET /api/v1/receipts`) for BLE propagation to origin devices.
- **Universal Browser Path (Any iPhone Safari / Android Chrome / Laptop):** Any phone connected to the gateway's local Wi-Fi/hotspot can open `http://<gateway-lan-ip>:8765/?mode=sos` (`CitizenSosPortal.tsx`) with zero App Store install, pick 1-tap category templates, attach GPS/manual coordinates, sign via WebCrypto ECDSA P-256 when available (or unsigned Protocol v1 fallback over cleartext LAN HTTP), and watch live `RECEIVED_BY_GATEWAY` → `ACKNOWLEDGED_BY_RESPONDER` confirmation.
- **Backend (`gateway/backend/`):** Python, FastAPI `v0.5.0-rc`, SQLite WAL persistence with additive schema upgrade, SHA-256 immutable-digest + pure-Python FIPS 186-4 ECDSA P-256 signature verification, duplicate/conflict protection, optional responder auth token (`AFTERNET_RESPONDER_TOKEN` checked via `hmac.compare_digest`), `/api/v1/receipts`, CSV/JSON offline exports (`/api/v1/incidents/export`), mesh/category/LAN analytics on `/api/v1/health`, live SSE stream (`/api/v1/events`), and static serving of the compiled offline React bundle at `/`.
- **Android Client (`LocalGatewayClient.kt`):** Opt-in local LAN URL + UDP `Find on Wi-Fi` discovery (`discoverLocalGateways`), strict RFC 1918 / loopback / `.local` URL policy, uploading ECDSA-signed payloads, updating Room to `RECEIVED_BY_GATEWAY` on explicit ACK, and pulling `ACKNOWLEDGED_BY_RESPONDER` receipts back into Room + BLE `ReceiptBody` propagation.
- **Dashboard (`gateway/dashboard/`):** React + TypeScript compiled cleanly to static offline assets with zero external CDNs (`v0.5.0`), featuring dual **Responder Console ↔ Citizen SOS Web Portal** modes, pure-SVG offline `TacticalMapPanel`, 6 triage metric cards, Mesh & Category Intelligence strip (BLE Relayed vs Direct LAN + LAN Citizen URL copy pills), visual **End-to-End Delivery Path Chain** (`Origin → Carrier → Gateway → Responder`) in `IncidentDetail`, search/sort/priority filters, dark/light command mode, in-memory operator shift session, P1 audio alert chime, CSV/JSON/Print export, and strict `RECEIVED_BY_GATEWAY` vs `ACKNOWLEDGED_BY_RESPONDER` separation.
- **Offline maps:** Pure SVG Haversine metric coordinate plot over real GPS coordinates only with an explicit zero-fabrication empty state when no report contains GPS.
- **Honesty rule:** `RECEIVED_BY_GATEWAY` is strictly separated from `ACKNOWLEDGED_BY_RESPONDER`.

## Linked Tasks

| ID | Task | Status |
|---|---|---|
| GW-1 | FastAPI + SQLite ingestion, ECDSA P-256 verification, UDP `8766` discovery, SSE, `/receipts`, mesh analytics, CSV/JSON export (`gateway/backend/`, `9/9 pytest` passing) | `AUTOMATED_TESTED` / `PHYSICALLY_VALIDATED` *(v0.3.0-beta core)* |
| GW-2 | Android local-LAN gateway sync, receipt pull, and UDP discovery (`LocalGatewayClient.kt` + `NearbyScreen.kt`, `4/4 LocalGatewayClientTest` passing + `v0.3.0-beta` USB bridge validation) | `AUTOMATED_TESTED` / `PHYSICALLY_VALIDATED` *(v0.3.0-beta USB bridge)* |
| GW-3 | React + TypeScript responder console + Citizen SOS Web Portal (`v0.5.0`, SVG `TacticalMapPanel`, delivery chain, mesh intelligence strip, dark/light mode, SSE, exports; `tsc -b && vite build` clean) | `IMPLEMENTED` *(browser capture pending)* |
| GW-4 | End-to-end automated & two-phone physical verification (`docs/validation/2026-11-21-two-phone-offline-gateway/` for `v0.3.0-beta`; wireless hotspot + `v0.5.0-rc` physical capture pending) | `PHYSICALLY_VALIDATED` *(v0.3.0-beta USB bridge)* / `AUTOMATED_TESTED` |
