# AFTERNET product guidance

AFTERNET (`v0.7.0-rc`) is an offline-first emergency communication and store-carry-forward networking platform for Android (native BLE GATT), any iPhone or Android browser on local Wi-Fi (Universal Citizen SOS Portal `?mode=sos` + offline Service Worker + QR outbox fallback), and an internet-independent local emergency gateway (FastAPI + WAL SQLite + React/SVG console + Kiro MCP integration).

## What the product must do

- Save every SOS and voluntary `[SAFE CHECK-IN]` report on the creating device first — never depend on internet, mobile data, servers, or nearby peers.
- Keep original report fields immutable. Use SHA-256 immutable digests, per-install `AndroidKeyStore` ECDSA P-256 signing, and TOFU `originDeviceId` key pinning to prevent silent tampering or signature-stripping downgrades.
- Commit received BLE or air-gap `AFTERNET:V1:`/`AFTERNET:ACK:` reports transactionally in Room SQLite (`AfternettDatabase` v5) before returning `ACK STORED`.
- Enforce idempotent deduplication by `messageId` and reject conflicting payloads (`NACK CONFLICTING_DUPLICATE` / `HTTP 409`) without overwriting original reports.
- Distinguish urgent life-safety SOS dispatches from voluntary `[SAFE CHECK-IN]` family welfare posts across both privacy-scoped citizen lookups and automated triage scoring.
- Provide zero-radio survival fallback tools (ISO/IEC 18004 Level-L offline QR exchange, Morse SOS flashlight torch, 3 kHz acoustic rescue whistle, local-only ICE card) without extra intrusive permissions.

## What the product must never claim

- That saving locally, peer storage (`STORED_BY_PEER` / `RECEIVED_BY_PEER`), forwarding (`FORWARDED`), or local gateway storage (`RECEIVED_BY_GATEWAY`) confirms rescue or emergency dispatch. Only explicit responder confirmation (`ACKNOWLEDGED_BY_RESPONDER`) can represent responder action.
- Universal Android hardware compatibility or background OS immunity. Device behavior comes strictly from runtime capability detection (`BleCapabilityDetector`) and honest OS power disclosures (`PowerHealth`).
- Verified macOS/Xcode compilation or physical iPhone BLE hardware transfer. `ios/AfternetIOS/` Swift sources are authored against golden vectors (`docs/protocol-test-vectors-v1.json`) and await macOS/iPhone hardware validation; over local gateway Wi-Fi, iPhones participate today via Safari (`/?mode=sos`).
- Database encryption at rest or central CA/PKI identity. Local SQLite databases and SharedPreferences are excluded from OS cloud backups and clearly disclose unencrypted v1 storage + TOFU first-contact limits.

## Users

- **Civilians in dead zones:** Non-technical users needing 1-tap SOS or "I Am Safe" check-ins without SIM cards, internet, accounts, laptops, ADB, or developer tools (`BuildConfig.DEBUG` gates fault/diagnostic panels out of release builds).
- **Local responders & command stations:** Non-technical rescue operators running the internet-independent gateway laptop (`run_gateway.ps1`) with explainable triage scores, Haversine GPS hotspots, operational resource demand tags, station safety advisories, `.json` multi-station federation bundles, UN-OCHA/NATO `SITREP` exports, and Kiro MCP situational queries.

## Status vocabulary

Keep verification tiers strictly separate using `NOT_STARTED`, `IN_PROGRESS`, `IMPLEMENTED`, `AUTOMATED_TESTED` (including `SOFTWARE SIMULATION`), `PHYSICALLY_VALIDATED`, `BLOCKED`, and `DEFERRED`. A capability is `PHYSICALLY_VALIDATED` only with dated, sanitized hardware evidence under `docs/validation/`.
