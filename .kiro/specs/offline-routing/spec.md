# Feature Specification: Offline Store-Carry-Forward Routing (Milestone 4)

**Domain:** `.kiro/specs/offline-routing/`  
**Normative references:** [docs/AFTERNET_PROTOCOL.md](../../../docs/AFTERNET_PROTOCOL.md) (Sections 6.3, 7, 8, 9, 10), [docs/adr/0002-multi-hop-routing-and-budget-conservation.md](../../../docs/adr/0002-multi-hop-routing-and-budget-conservation.md)

## Implemented Architecture (`AUTOMATED_TESTED` / `SOFTWARE SIMULATION`)

- **Protocol (`protocol/Routing.kt`, `Messages.kt`):** Paginated `InventoryBody` (`chunkIndex`, `chunkCount`, optional compact 16-hex `digests`), `InventoryRequestBody` (`INVENTORY_REQUEST`), `Routing.chunkInventory`, `Routing.diffInventory`, `Routing.planPeerCopy`, `Routing.planGatewayCopy`, `Routing.transferOrder`, `Routing.nextDeliveryStateOnAck`.
- **Room Persistence (`AfternettDatabase` v4):** Strictly additive `MIGRATION_3_4` adding `relay_events` (`RelayEventEntity`, `RelayEventType`: `MESSAGE_RECEIVED`, `MESSAGE_PERSISTED`, `QUEUED_FOR_FORWARDING`, `INVENTORY_EXCHANGED`, `FORWARDING_STARTED`, `PEER_STORED_COPY`, `RETRY_SCHEDULED`, `MESSAGE_EXPIRED`, `FORWARDING_FAILED`, `GATEWAY_RECEIVED`).
- **Unified Production Routing Engine (`OutgoingDelivery.kt`, `IncomingMessageHandler.kt`, `AfternetApplication.kt`):**
  - Persistent forwarding queue spanning both local-origin and peer-received reports (`ReportDao.getForwardingCandidates`).
  - `FrameKind.INVENTORY` exchange on every newly established session (keyed by `(linkId, sessionId)` so fast reconnects never skip exchange), with compact digest conflict screening and `INVENTORY_REQUEST` for missing reports.
  - Priority-ascending, oldest-first scheduling bounded by `Routing.MAX_TRANSFERS_PER_WINDOW`, sender/origin exclusion, expiry enforcement, hop limits, and binary spray-and-wait budget conservation committed atomically strictly **after** session-matched `ACK STORED` / `DUPLICATE_STORED`.
  - Transport exposes `PeerLink.remoteIsGateway` from `HelloBody.gateway` so `replicationRemaining == 1` wait-phase copies deliver to gateways while never spraying to ordinary peers.
- **Verification (`ThreeNodeRoutingSimulationTest.kt`):** Seven automated test suites covering all 20 mandatory A → B → C scenarios using three independent persistent Room SQLite databases on disk and real wire framing/fragmentation/SHA-256 envelopes. Explicitly labeled **`SOFTWARE SIMULATION` (`AUTOMATED_TESTED`)** — NOT physical three-phone validation.

## Linked Tasks

| ID | Task | Status | Evidence |
|---|---|---|---|
| RTE-1 | Persistent forwarding queue & `relay_events` table (additive Room `MIGRATION_3_4`) | `AUTOMATED_TESTED` | `AfternettDatabase.kt`, `ReportRepositoryRoomTest` (7 passing) |
| RTE-2 | `INVENTORY` & `INVENTORY_REQUEST` exchange, pagination, and digest conflict screening | `AUTOMATED_TESTED` | `Routing.kt`, `OutgoingDelivery.kt`, `ProtocolCoreTest` (10 passing) |
| RTE-3 | Multi-hop binary spray-and-wait engine (budget conservation, hop limits, expiry, priority order, sender exclusion, retry & interrupted-transfer recovery) | `AUTOMATED_TESTED` | `OutgoingDelivery.kt`, `ReportRepository.kt`, ADR 0002 |
| RTE-4 | Three-node `A → B → C` software simulation covering all 20 scenarios | `AUTOMATED_TESTED` (`SOFTWARE SIMULATION`) | `ThreeNodeRoutingSimulationTest` (7 passing suites / 20 scenarios) |
| RTE-5 | Physical three-phone multi-hop BLE validation (Realme → Itel → SEGO/Samsung) | `NOT_STARTED` | Pending hardware test session under `docs/validation/` |
