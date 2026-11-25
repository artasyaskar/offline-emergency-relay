# AFTERNET technical guidance

## Android application (`android-app/`)

- Kotlin 2.0.21, Android Gradle Plugin 8.9.1, Gradle 8.11.1, Compose BOM 2024.12.01, Material 3.
- Room 2.6.1 with KSP at **schema version 5** with strictly additive migrations `MIGRATION_1_2` → `MIGRATION_4_5` (`relay_events`, ECDSA signatures + TOFU pinning, responder receipt fields). Never use destructive migrations on data holding reports.
- `minSdk = 26`, `targetSdk = 36`, `compileSdk = 36`, `versionCode = 7`, `versionName = "0.7.0-rc"`.
- Coroutines 1.9.0, Lifecycle 2.8.7, kotlinx-serialization, Robolectric + Compose UI test harness.
- Build from `android-app/` with JDK 17: `.\gradlew.bat :protocol:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease --no-daemon`.
- R8 release packaging enables minification + resource shrinking with `proguard-rules.pro` serializer keeps and strictly gates developer tools behind `BuildConfig.DEBUG`. Never add `CAMERA` or `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` permissions.

## Protocol module (`protocol/`)

- Pure Kotlin/JVM with kotlinx-serialization (`AfternetProtocol`, `Envelope`, `Frames`, `Messages`, `MessagePolicy`, `MessageCrypto`, `Routing`, `OutgoingConnectionPolicy`, `OfflineRelayPacket`, `QrMatrix`, `EmergencyIntelligence`). Zero Android imports.
- Wire format: `docs/AFTERNET_PROTOCOL.md` + `docs/protocol-test-vectors-v1.json`. Frame kinds `0x01`–`0x06` (`HELLO`, `MESSAGE`, `ACK_NACK`, `INVENTORY`, `PING`, `PONG`) + air-gap `AFTERNET:V1:` / `AFTERNET:ACK:` (`16,384`-byte decompression cap).
- Tests: JUnit (`scripts/run-protocol-tests.ps1` / `:protocol:test`).

## BLE transport & survival utilities

- Native Android BLE only: dual GATT server + client (`NativeBleTransport.kt`, `TransportManager.kt`), advertising strictly the service UUID, RSSI nearest-peer link ordering, graceful Central-Only fallback on scan-only chipsets, Android 13–16 (API 33+) value-passing APIs with `< API 33` compatibility, 25s adaptive bursts, `RelayService` (`connectedDevice` FGS).
- Identity comes from per-install UUID `deviceId` (never BLE MAC addresses). Keep `OutgoingConnectionPolicy` backoff, 5-minute scanner watchdog, and no manufacturer/model branches.
- Offline survival helpers (`EmergencyBeacon` Camera2 torch + 3 kHz AudioTrack whistle, `PowerHealth` runtime Doze/battery observer, `AirGapPacketImporter`).

## Local gateway, PWA & Kiro MCP (`gateway/`)

- Backend (`gateway/backend/`): Python 3.11+, FastAPI, WAL SQLite (`gateway_incidents`, `gateway_relay_events`, `gateway_advisories`), pure-Python FIPS 186-4 ECDSA P-256 + TOFU pinning, UDP `8766` LAN auto-discovery, SSE `/api/v1/events`, deterministic triage & Haversine hotspot clustering (`triage.py`), welfare `[SAFE CHECK-IN]` scoped lookup (`/api/v1/welfare`), NATO/UN-OCHA `SITREP` (`/api/v1/sitrep`), `AFTERNET:V1:`/`ACK:` zip-bomb-safe codecs (`relay_packet.py`), multi-station sync bundles (`/api/v1/sync/bundle`), and stdio JSON-RPC 2.0 MCP server (`mcp_server.py`).
- Dashboard (`gateway/dashboard/`): React 18 + TypeScript + Vite (`tsc -b && vite build`), zero external CDNs, Light / Command Dark / Blackout OLED themes, offline `TacticalMapPanel`, `CitizenSosPortal` (`?mode=sos`) with offline `localStorage` outbox + auto-retry + instant `AFTERNET:V1:` QR fallback, and offline app-shell Service Worker (`/sw.js`).

## Secrets and verification discipline

Never commit keystores, signing passwords, `local.properties`, databases, APKs, raw logcat captures, or raw ADB device serials. Do not mark any path `PHYSICALLY_VALIDATED` from unit tests or software simulations alone.
