# AFTERNET Technical Design

**Version:** 2.0
**Normative protocol:** [docs/AFTERNET_PROTOCOL.md](../../../docs/AFTERNET_PROTOCOL.md)
**Requirements:** [requirements.md](requirements.md)

## 1. Repository layout

```
protocol/                       Pure Kotlin/JVM protocol core (no Android dependency)
  src/main/kotlin/com/afternet/protocol/
    AfternetProtocol.kt         Constants: UUIDs, limits, timeouts
    Frames.kt                   Frame header, Fragmenter, Reassembler
    Envelope.kt                 SHA-256 envelope
    Messages.kt                 HELLO, MESSAGE, INVENTORY, ACK, NACK bodies and JSON codec
    Policy.kt                   Message validation, version negotiation
    Routing.kt                  Spray budgets, transfer order
    DeliveryState.kt            Delivery state enum

android-app/                    Canonical Android application (Gradle root)
  settings.gradle.kts           Includes :app and :protocol (../protocol)
  gradle/libs.versions.toml     Version catalog
  app/src/main/java/com/afternet/
    AfternetApplication.kt      Process-wide objects, device identity
    transport/
      PeerTransport.kt          Transport interface and state types
      BleCapabilities.kt        Runtime capability detection
      GattOperationQueue.kt     One GATT operation at a time per link
      NativeBleTransport.kt     Advertiser, scanner, GATT server and client, handshake
      TransportManager.kt       Chooses a transport for a peer
    ui/
      MainActivity.kt
      DiagnosticsScreen.kt      Real capability and BLE state; no fake data
    storage/                    Room entities and DAOs (draft; see section 6)
    service/RelayService.kt     Stub foreground service (not started anywhere)
    receiver/BleScanResultReceiver.kt   Stub receiver

docs/                           Protocol, networking, iOS design, build docs
android-poc/                   Original two-phone Nearby experiment. Reference only.
```

## 2. Layers and dependencies

```
UI (Compose)  ->  Emergency services (planned)  ->  Routing (planned)  ->  Transport interface  ->  NativeBleTransport
                                                                     \->  Protocol core (protocol/)
```

- `protocol/` depends on kotlinx-serialization only. It can be reused by a JVM tool or test harness.
- `transport/` depends on Android BLE APIs and on `protocol/`.
- The UI depends on `transport/` for status and on the application object for the transport instance.

## 3. Protocol core (implemented)

- `Frame.encode` / `Frame.decode` implement the 6-byte header (big-endian).
- `Fragmenter.split` produces frames for an ATT MTU. Capacity is `mtu - 3 - 6`.
- `Reassembler.accept` rebuilds an envelope, ignores identical duplicates, restarts on conflict, and expires transfers after 10 s.
- `Envelope.seal` / `Envelope.open` add and verify the SHA-256 prefix.
- `WireCodec` encodes and decodes JSON bodies. Invalid UTF-8 and schema errors become `ProtocolException`.
- `MessagePolicy.validate` returns a NACK reason or null.
- `Negotiation.selectVersion` picks the highest shared version.
- `Routing.planPeerCopy`, `Routing.planGatewayCopy` and `Routing.transferOrder` are pure functions.

Verified by 17 throwaway JVM checks in a scratch project outside the repository (fragmentation round trip in shuffled order, timeouts, integrity, budgets, validation, negotiation, ordering). These checks are not committed.

## 4. Native BLE transport (implemented, not validated on phones)

### 4.1 Start-up

1. `AfternetApplication.onCreate` creates the device ID and the `TransportManager`.
2. `NativeBleTransport.start()` checks `BleCapabilityDetector.detect()`. If anything blocks the transport, the reason is published and nothing starts.
3. The GATT server opens and registers the service with four characteristics. `onServiceAdded` then starts advertising (service UUID only) and scanning (filtered by service UUID).

### 4.2 Links

- Outgoing links: scan result -> `connectGatt(TRANSPORT_LE)` -> MTU request -> service discovery -> CCC writes on MESSAGE_TX and CONTROL -> HELLO write.
- Incoming links: central connects -> CCC write on CONTROL -> the peripheral sends its HELLO notification.
- Limits: at most 3 outgoing links. A 20-second cooldown applies per BLE address. A 30-second handshake timeout closes stalled links.
- Duplicate links: resolved by the rule in protocol section 3.4.

### 4.3 Concurrency

- One lock (`NativeBleTransport.lock`) guards link maps and state. Every GATT callback takes it.
- Each link has a `GattOperationQueue`. Android rejects a second write or notification while one is in flight, so operations run one at a time and each waits for its callback.
- `send()` splits a body into frames and suspends until every frame completes. It returns true only when all frames were written or notified.

### 4.4 Inbound data

- Each characteristic accepts only its allowed frame kinds (`allowedOn`).
- Reassembled envelopes are verified with SHA-256. Failures are logged and dropped.
- HELLO is processed internally. Other bodies are emitted on `inbound` only for ESTABLISHED links.

### 4.5 Known gaps

- `inbound` uses `tryEmit` with a 64-slot buffer. Under load, bodies can be dropped. The ACK loop (not built) must recover from that.
- `onCharacteristicChanged` uses the deprecated value-less callback, which the framework still delivers on all API levels.
- The server cannot tell whether a central disconnected during a notification. The queue fails pending operations on close, and the send caller gets `false`.

## 5. Transport manager

`TransportManager` selects the first transport with an ESTABLISHED link to the peer. It exposes each transport's status and link list for the UI. It has no simulated fallback.

## 6. Storage (draft, to align in the next milestone)

Implemented in `android-app/app/src/main/java/com/afternet/storage/` (Room, schema version 1):

- `EmergencyMessageEntity`: immutable report fields from the protocol body. Written once.
- `CopyStateEntity`: `messageId` (primary key, cascade delete), `hopsRemaining`, `replicationRemaining`, `deliveryState` (a `DeliveryState` name), `cancelled`, `updatedAtMs`.
- `ReportDao.observeReports()` joins the two tables for history. `ReportRepository` is the only writer.
- `ReportRepository.createReport` validates with the protocol's `MessagePolicy` and writes both tables in one `withTransaction`. A rejected report is not stored.

Planned, not yet built: `PeerReceipt` (`messageId`, `peerId`, status, time) for ACK tracking, added with the routing phase. An ACK is sent only after the storage transaction for a received report commits.

Encryption at rest is not implemented. Do not claim it.

## 7. Power and background

- Scanning uses `SCAN_MODE_LOW_POWER` and advertising uses `ADVERTISE_MODE_LOW_POWER`. Neither is tuned on hardware yet.
- Background relay is not implemented. The planned mechanisms are a foreground service with a visible notification, PendingIntent scanning and, where applicable, CompanionDeviceManager. See `docs/NETWORKING_ARCHITECTURE.md` section 8.

## 8. Build

- Gradle 8.11.1 (wrapper), Android Gradle Plugin 8.9.1, Kotlin 2.0.21, KSP 2.0.21-1.0.28.
- compileSdk 36, minSdk 26, targetSdk 36.
- Java 17.
- Dependencies are in `android-app/gradle/libs.versions.toml`.
- Build commands: see `BUILD_INSTRUCTIONS.md`.
