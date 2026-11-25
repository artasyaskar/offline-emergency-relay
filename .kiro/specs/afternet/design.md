# AFTERNET Technical Design

**Version:** 3.0 (`v0.7.0-rc`)  
**Updated:** 2026-11-25  
**Normative protocol:** [docs/AFTERNET_PROTOCOL.md](../../../docs/AFTERNET_PROTOCOL.md)  
**Requirements:** [requirements.md](requirements.md)

## 1. Repository architecture

```text
protocol/                             Pure Kotlin/JVM protocol core (zero Android dependencies)
  AfternetProtocol.kt                 UUIDs, MTU/size caps, TTL/retry timeouts
  Frames.kt / Envelope.kt             6-byte frame headers, Fragmenter/Reassembler, SHA-256 envelope
  Messages.kt / Policy.kt             HELLO, MESSAGE, INVENTORY, RECEIPT, ACK/NACK, validation
  MessageCrypto.kt                    ECDSA P-256 (SHA256withECDSA) + SPKI/PKCS8 + key fingerprints
  Routing.kt                          Binary spray budgets, gateway wait-copy delivery, priority order
  OutgoingConnectionPolicy.kt         Per-address cooldown & exponential backoff state machine
  OfflineRelayPacket.kt / QrMatrix.kt Compact AFTERNET:V1:/ACK: zlib packets + pure-Kotlin QR encoder
  EmergencyIntelligence.kt            [SAFE CHECK-IN] detection + deterministic operational resource tags

android-app/                          Canonical Android product build (compileSdk/targetSdk 36, minSdk 26)
  transport/                          NativeBleTransport (RSSI priority, Central-Only, API 33+), GattOperationQueue, TransportManager
  messaging/                          OutgoingDelivery, IncomingMessageHandler, AirGapPacketImporter
  storage/                            Room v5 (MIGRATION_1_2..4_5), ReportRepository, DeviceSigningKey (AndroidKeyStore), AppPreferences
  gateway/                            LocalGatewayClient (RFC 1918 LAN HTTP, UDP 8766 discovery, advisories)
  service/RelayService.kt             connectedDevice foreground service with live Pause action
  util/                               EmergencyBeacon (Morse SOS torch + 3 kHz whistle), PowerHealth
  ui/                                 Material 3 Compose UI, Urdu RTL, QrCodeCanvas, RescueBeaconDialog, DEBUG-only Diagnostics

gateway/
  backend/                            FastAPI + WAL SQLite + pure-Python ECDSA/TOFU + triage.py + relay_packet.py + mcp_server.py
  dashboard/                          React/TS PWA (TacticalMapPanel, CitizenSosPortal ?mode=sos, QR outbox, sw.js, Light/Dark/Blackout)

ios/AfternetIOS/                      Native Swift CoreBluetooth + CryptoKit package aligned with golden vectors
```

## 2. Implemented multi-layer reliability & security flow

- **Local Creation & Signing:** `CreateSosScreen` / `CitizenSosPortal` create immutable reports signed per-install (`AndroidKeyStore` ECDSA P-256 on Android; WebCrypto on HTTPS browser origins), persisted atomically via `ReportRepository` (`database.withTransaction`) before triggering `OutgoingDelivery.pumpAll()`.
- **BLE Discovery, Nearest-Peer Selection & Transport:** `NativeBleTransport` advertises strictly the 128-bit AFTERNET UUID, prioritizes connected links by highest RSSI first, gracefully drops to Central-Only on scan-only hardware, uses Android 13+ non-deprecated GATT APIs cleanly, exchanges `HELLO` + `INVENTORY`, validates schema + ECDSA + TOFU key pinning BEFORE Room commit, and returns `ACK STORED` only after commit completes.
- **Air-Gap Zero-Radio Bridge:** Any Android report (`ReportDetailScreen`), offline browser outbox item (`CitizenSosPortal`), or gateway receipt (`IncidentDetail`) renders as a pure-Kotlin/pure-TS ISO/IEC 18004 Level-L QR code (`AFTERNET:V1:` / `AFTERNET:ACK:`), guarded against zip bombs (`16,384`-byte decompression ceiling).
- **Gateway Triage, Intelligence, Welfare Lookup & Federation:** FastAPI computes deterministic triage scores (`0–100`, capping `[SAFE CHECK-IN]` at `<= 8`), Haversine clusters (`>= 250 m` default), `resourceNeeds`, privacy-scoped `/api/v1/welfare`, UN-OCHA/NATO `/api/v1/sitrep`, `X-Responder-Token`-gated acknowledgements, safety advisories, canonical `bundleSha256` `/api/v1/sync/bundle`, and stdio Kiro MCP queries (`mcp_server.py`).

## 3. Physical validation & build baselines

- **Toolchain:** Gradle 8.11.1, AGP 8.9.1, Kotlin 2.0.21, Compose BOM 2024.12.01, Room 2.6.1, KSP, Java 17, Python 3.11 + FastAPI 0.115.6, Node + TypeScript 5.6 + Vite 6.
- **Honest validation tiers:**
  - `docs/validation/2026-11-21-v050-two-phone-acceptance/`: `v0.5.0-rc` physical two-phone (`Realme Note 50 ↔ Itel A50C`) wireless BLE + `AndroidKeyStore` ECDSA + `v4→v5` migration + `force-stop` + USB-bridged gateway + `RECEIPT` return.
  - `docs/validation/2026-11-21-two-phone-offline-gateway/` & `2026-11-14`/`2026-11-16`: historical pair-level physical BLE validation records.
  - All `v0.6.0-rc` and `v0.7.0-rc` incremental features + 3-node `A → B → C` routing remain strictly `AUTOMATED_TESTED` until physical hardware re-tests are executed and recorded.
