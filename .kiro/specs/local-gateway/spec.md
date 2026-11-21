# Feature Specification: Local Emergency Gateway & Dashboard (Milestone 5)

**Domain:** `.kiro/specs/local-gateway/`  
**Status:** `PHYSICALLY_VALIDATED` *(USB ADB TCP bridge `adb reverse tcp:8765`, `2026-11-21`)* & `AUTOMATED_TESTED` (live Itel A50C `LocalGatewayClient` upload to FastAPI/SQLite + responder `403`/`200` + restart persistence verified on hardware; standalone wireless offline Wi-Fi/hotspot upload still pending off shared campus `eduroam`)

## Architecture Constraints

- A laptop cannot receive distant BLE mesh traffic directly without an explicit transport path.
- Participating AFTERNET phones connect to the same internet-independent local Wi-Fi/LAN network and upload stored emergency reports to the gateway HTTP API using the shared AFTERNET message schema (`POST /api/v1/incidents`).
- **Backend (`gateway/backend/`):** Python, FastAPI, SQLite WAL persistence, strict schema & SHA-256 immutable-digest validation matching Kotlin `MessagePolicy.immutableDigest()`, duplicate/conflict protection matching protocol v1, optional responder auth token (`AFTERNET_RESPONDER_TOKEN` checked via `hmac.compare_digest`), and static serving of the compiled offline React bundle at `/`.
- **Android Client (`LocalGatewayClient.kt`):** Opt-in local LAN URL saved in `AppPreferences`, strict URL policy rejecting public cleartext HTTP URLs (permitting only private RFC 1918, link-local, loopback, `.local`, or `https://`), updating Room strictly to `RECEIVED_BY_GATEWAY` only on explicit `STORED` / `DUPLICATE_STORED` ACK with matching `messageId`.
- **Dashboard (`gateway/dashboard/`):** React + TypeScript compiled cleanly to static offline assets with zero external CDNs, matching the AFTERNET design tokens (Deep Navy / Deep Teal / Warm White / Emergency Red), displaying only real ingested incidents, real gateway receipt timestamps, real message IDs, real relay history, and explicit responder acknowledgement state.
- **Offline maps:** Real coordinates only with an explicit no-internet fallback panel (`CoordinatePanel`) when map tiles are unavailable.
- **Honesty rule:** `RECEIVED_BY_GATEWAY` is strictly separated from `ACKNOWLEDGED_BY_RESPONDER`.

## Linked Tasks

| ID | Task | Status |
|---|---|---|
| GW-1 | FastAPI + SQLite ingestion & validation service with local LAN contract (`gateway/backend/`, 6/6 `pytest` passing, live private-LAN bind + firewall diagnostics in `run_gateway.ps1`) | `AUTOMATED_TESTED` / `PHYSICALLY_VALIDATED` |
| GW-2 | Android local-LAN gateway sync client (`LocalGatewayClient.kt` + `NearbyScreen.kt`, 3/3 Robolectric loopback tests passing + live Itel A50C hardware upload verified via `adb reverse tcp:8765`) | `PHYSICALLY_VALIDATED` *(USB ADB bridge; wireless hotspot pending)* |
| GW-3 | React + TypeScript responder incident monitoring dashboard with offline coordinate fallback (`gateway/dashboard/`, `tsc -b && vite build` clean, static `/` verified HTTP 200) | `IMPLEMENTED` *(browser capture pending)* |
| GW-4 | End-to-end automated & two-phone physical verification (`docs/validation/2026-11-21-two-phone-offline-gateway/`; isolated wireless Wi-Fi/hotspot LAN upload pending) | `PHYSICALLY_VALIDATED` *(USB bridge)* / `AUTOMATED_TESTED` |
