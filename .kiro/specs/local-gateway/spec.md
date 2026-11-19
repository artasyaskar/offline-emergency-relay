# Feature Specification: Local Emergency Gateway & Dashboard (Milestone 5)

**Domain:** `.kiro/specs/local-gateway/`  
**Status:** `NOT_STARTED` (scheduled after Milestone 4: Offline Routing)

## Architecture Constraints

- A laptop cannot receive distant BLE mesh traffic directly without an explicit transport path.
- Participating AFTERNET phones connect to the same internet-independent local Wi-Fi/LAN network and upload stored emergency reports to the gateway HTTP API using the shared AFTERNET message schema.
- **Backend:** Python, FastAPI, SQLite persistence, strict schema & digest validation, duplicate/conflict protection matching protocol v1.
- **Dashboard:** React + TypeScript, responsive & accessible, matching the AFTERNET design tokens (Deep Navy / Deep Teal / Warm White / Emergency Red), displaying only real ingested incidents, real gateway receipt timestamps, real message IDs, real relay history, and explicit responder acknowledgement state.
- **Offline maps:** Real coordinates only with an explicit no-internet fallback view when map tiles are unavailable.
- **Honesty rule:** `RECEIVED_BY_GATEWAY` is strictly separated from `ACKNOWLEDGED_BY_RESPONDER`.

## Linked Tasks

| ID | Task | Status |
|---|---|---|
| GW-1 | FastAPI + SQLite ingestion & validation service with local LAN contract | `NOT_STARTED` |
| GW-2 | Android local-LAN gateway sync client (opt-in local IP/URL, no cloud requirement) | `NOT_STARTED` |
| GW-3 | React + TypeScript responder incident monitoring dashboard with offline coordinate fallback | `NOT_STARTED` |
| GW-4 | End-to-end automated & local-LAN verification | `NOT_STARTED` |
