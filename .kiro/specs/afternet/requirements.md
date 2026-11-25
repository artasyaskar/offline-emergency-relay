# AFTERNET Requirements

**Version:** 3.0 (`v0.7.0-rc`)  
**Updated:** 2026-11-25  
**Status legend:** `Designed` = written in the design. `Implemented` = code compiles cleanly. `Automated Tested` = verified by passing JVM/Room/Compose/FastAPI automated tests (incl. software simulation). `Physically Validated` = verified on real Android hardware with sanitized evidence recorded under `docs/validation/`.

## 1. Product statement

AFTERNET is an open, cross-platform, internet-independent emergency communication and store-carry-forward networking platform for participating Android devices (native BLE GATT + air-gap QR), any iPhone or Android browser on local Wi-Fi (Universal Citizen SOS Portal `?mode=sos` + offline Service Worker + QR outbox fallback), and federated local emergency gateways (FastAPI + WAL SQLite + React/SVG command console + Kiro stdio MCP integration).

AFTERNET is not a universal carrier alert system. Opportunistic BLE transfers happen only between participating devices running compatible AFTERNET software (or air-gap `AFTERNET:V1:`/`AFTERNET:ACK:` QR exchange); universal public alerts require carrier Cell Broadcast, which is outside this project.

## 2. Principles

- **P1. Local first.** An SOS or `[SAFE CHECK-IN]` is saved on the creating device before any networking. No network or peer is required to create or retain a report.
- **P2. No central server.** Core functions do not depend on the internet, cloud APIs, or mobile carrier networks.
- **P3. Honest status.** Saving locally, peer storage (`RECEIVED_BY_PEER`), forwarding (`FORWARDED`), and gateway ingestion (`RECEIVED_BY_GATEWAY`) never claim help is dispatched. Only an explicit authorized responder action sets `ACKNOWLEDGED_BY_RESPONDER`.
- **P4. Cross-platform by design.** Zero manufacturer/model conditionals. Interoperability comes from runtime capability detection (`BleCapabilityDetector`), protocol negotiation, and canonical golden vectors (`docs/protocol-test-vectors-v1.json`).
- **P5. Honest background & security disclosure.** Background relay (`RelayService`) and unencrypted v1 SQLite / cleartext BLE-LAN boundaries are explicitly surfaced in code, UI, and threat model documentation.

## 3. Local emergency functions

| ID | Requirement | Status |
|---|---|---|
| L1 | Create an SOS across 7 categories + priority `1–5` + description (`1..1000` UTF-8 bytes), 1-tap quick templates, voluntary `[SAFE CHECK-IN]` preset, and optional affected-people count & `24/48/72 h` TTL. | Automated Tested & Physically Validated (`v0.3.0-beta` / `v0.5.0-rc` core; `v0.6.0-rc`/`v0.7.0-rc` ICE & check-in presets Automated Tested) |
| L2 | Location is OFF by default and attached only when explicitly enabled per report. | Physically Validated (`v0.5.0-rc`) |
| L3 | The report is committed atomically to Room SQLite (`withTransaction`) before any UI confirmation or BLE pump. | Automated Tested & Physically Validated (`v0.5.0-rc`) |
| L4 | Reports survive app restart, `force-stop`, and additive Room migrations (`v1 → v5`). | Automated Tested & Physically Validated (`v0.5.0-rc`) |
| L5 | Incident history search/filters, detail view, ECDSA badge, and manual purge of expired reports work offline. | Automated Tested & Physically Validated (`v0.5.0-rc`) |
| L6 | The user can cancel an active report cleanly, stopping onward forwarding. | Automated Tested |
| L7 | Each report carries UUID `messageId`, random per-install `originDeviceId`, optional ICE attachment on user tap, and zero-radio Rescue Torch/Whistle tools. | Automated Tested |

## 4. Transports & air-gap fallback

| ID | Requirement | Status |
|---|---|---|
| T1 | Native BLE GATT (dual peripheral + central with RSSI nearest-peer ordering and Central-Only scan-only fallback) is the primary transport. | Automated Tested & Physically Validated (`v0.5.0-rc` two-phone BLE; Central-Only chipset awaits scan-only hardware) |
| T2 | Google Nearby Connections is excluded from the canonical cross-platform product build (`android-poc/` is reference only). | Enforced (`android-app/`) |
| T3 | Transports implement unified `PeerTransport` / `TransportManager` reporting live capabilities and links with no simulated fallback. | Implemented & Physically Validated |
| T4 | Background BLE relay via opt-in `RelayService` (`connectedDevice` foreground service with Pause notification) + runtime `PowerHealth` optimization awareness. | Physically Validated (`v0.5.0-rc` FGS; `PowerHealth` Automated Tested) |
| T5 | Opt-in local Wi-Fi/LAN sync (`LocalGatewayClient` + UDP `8766` auto-discovery) strictly confined to private RFC 1918 / loopback / `.local` URLs. | Automated Tested & Physically Validated *(via USB ADB bridge; wireless hotspot pending)* |
| T6 | Zero-radio air-gap `AFTERNET:V1:` / `AFTERNET:ACK:` compressed packets & pure-Kotlin/TS ISO/IEC 18004 Level-L QR codes (`V1..V20`). | Automated Tested (`v0.6.0-rc` / `v0.7.0-rc` browser QR outbox) |
| T7 | BLE advertisements carry only the fixed 128-bit AFTERNET service UUID (zero user data, content, coordinates, or permanent device ID). | Physically Validated |

## 5. Protocol and cross-platform compatibility

| ID | Requirement | Status |
|---|---|---|
| C1 | Normative language-independent protocol (`docs/AFTERNET_PROTOCOL.md`) backed by canonical golden vectors (`docs/protocol-test-vectors-v1.json`). | Automated Tested (Kotlin `:protocol` & Python `pytest`) |
| C2 | Frame fragmentation/reassembly, SHA-256 envelopes, ECDSA P-256 (`MessageCrypto`), `ReceiptBody`, `INVENTORY`, and deterministic `EmergencyIntelligence` tags. | Automated Tested |
| C3 | Protocol version negotiation picks highest shared version and resolves duplicate links deterministically by lower `deviceId`. | Automated Tested & Physically Validated |
| C4 | Runtime capability detection (`BleCapabilityDetector`) reports actual adapter/permission/server/advertiser status cleanly with zero manufacturer/model branches. | Physically Validated |
| C5 | Native iOS Swift CoreBluetooth + CryptoKit package authored under `ios/AfternetIOS/` against `docs/protocol-test-vectors-v1.json`. | Implemented *(macOS/Xcode compile & physical iPhone BLE `BLOCKED` pending Apple hardware; immediate Safari access via `/?mode=sos`)* |

## 6. Routing and reliability

| ID | Requirement | Status |
|---|---|---|
| R1–R2 | Single storage keyed by `messageId`; idempotent `DUPLICATE_STORED` and conflicting-payload rejection (`NACK CONFLICTING_DUPLICATE` / `HTTP 409`). | Automated Tested & Physically Validated |
| R3–R6 | Paginated `INVENTORY` / `INVENTORY_REQUEST`, RSSI nearest-peer priority + oldest-first ordering, binary spray-and-wait copy conservation, hop/TTL expiry enforcement. | Automated Tested (`21`-scenario 3-node software simulation) & Physically Validated (`2`-phone `8+8=16` split; 3-phone physical pending) |
| R7–R10 | Persist-before-`ACK STORED`, retry backoff, closed-loop BLE `RECEIPT` return propagation (`Gateway → Carrier → Origin`), and persistent `relay_events` audit timeline. | Automated Tested & Physically Validated (`v0.5.0-rc` 2-phone `A → B → Gateway → B → A`) |

## 7. Privacy, security & local responder gateways

| ID | Requirement | Status |
|---|---|---|
| S1–S4 | Random UUID `deviceId`, OS backup exclusions, hardware-backed `AndroidKeyStore` ECDSA P-256 signing, and TOFU `originDeviceId` key pinning rejecting swaps/downgrades. | Automated Tested & Physically Validated (`v0.5.0-rc`) |
| S5–S6 | Unencrypted v1 Room/SQLite at rest & plaintext GATT/private-LAN JSON explicitly disclosed (`docs/SECURITY_THREAT_MODEL.md`). Air-gap decompression strictly capped at `16,384` bytes. | Automated Tested & Documented |
| G1–G3 | FastAPI + WAL SQLite gateway (`v0.7.0-rc`) with explainable triage, Haversine clustering, `[SAFE CHECK-IN]` lookup (`/api/v1/welfare`), UN-OCHA/NATO `SITREP`, advisories, station sync bundles, token-gated `ACKNOWLEDGED_BY_RESPONDER`, offline PWA React console, and stdio Kiro MCP server (`mcp_server.py`). | Automated Tested & Physically Validated *(v0.5.0-rc USB ADB bridge; v0.6–v0.7 features Automated Tested)* |
