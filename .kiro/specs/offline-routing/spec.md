# Feature Specification: Offline Store-Carry-Forward Routing (Milestone 4)

**Domain:** `.kiro/specs/offline-routing/`  
**Normative references:** [docs/AFTERNET_PROTOCOL.md](../../../docs/AFTERNET_PROTOCOL.md) (Sections 6.3, 7, 8, 9, 10), [docs/adr/0002-multi-hop-routing-and-budget-conservation.md](../../../docs/adr/0002-multi-hop-routing-and-budget-conservation.md)

## Implemented Architecture (`AUTOMATED_TESTED` / `SOFTWARE SIMULATION`)

- **Protocol (`protocol/Routing.kt`, `Messages.kt`):** Paginated `InventoryBody` (`chunkIndex`, `chunkCount`, optional compact 16-hex `digests`), `InventoryRequestBody` (`INVENTORY_REQUEST`), `Routing.chunkInventory`, `Routing.diffInventory`, `Routing.planPeerCopy`, `Routing.planGatewayCopy`, `Routing.transferOrder`, `Routing.nextDeliveryStateOnAck`.
- **Room Persistence (`AfternettDatabase` v5):** Strictly additive `MIGRATION_1_2` through `MIGRATION_4_5` (`relay_events`, ECDSA signatures + TOFU origin key pinning, responder receipt fields).
- **Unified Production Routing Engine (`OutgoingDelivery.kt`, `IncomingMessageHandler.kt`, `AfternetApplication.kt`, `AirGapPacketImporter.kt`):**
  - Persistent forwarding queue spanning both local-origin and peer-received reports (`ReportDao.getForwardingCandidates`), sorted by RSSI nearest-peer link priority.
  - `FrameKind.INVENTORY` exchange on every newly established session (keyed by `(linkId, sessionId)` so fast reconnects never skip exchange), with compact digest conflict screening and `INVENTORY_REQUEST` for missing reports.
  - Priority-ascending, oldest-first scheduling bounded by `Routing.MAX_TRANSFERS_PER_WINDOW`, sender/origin exclusion, expiry enforcement, hop limits, binary spray-and-wait budget conservation, and closed-loop bidirectional BLE `RECEIPT` return (`Gateway → Carrier → Origin`).
  - Zero-radio air-gap packet import (`AirGapPacketImporter`: decodes `AFTERNET:V1:` SOS and `AFTERNET:ACK:` receipts with identical policy/ECDSA/TOFU verification).
  - Transport exposes `PeerLink.remoteIsGateway` from `HelloBody.gateway` so `replicationRemaining == 1` wait-phase copies deliver to gateways while never spraying to ordinary peers.
- **Verification (`ThreeNodeRoutingSimulationTest.kt`):** `8` automated test suites covering all `21` A → B → C + Gateway closed-loop receipt scenarios using three independent persistent Room SQLite databases on disk and real wire framing/fragmentation/SHA-256 envelopes (`2`-phone `A → B → Gateway → B → A` `PHYSICALLY_VALIDATED` on `2026-11-21`; `3`-phone physical `A → B → C` remains `SOFTWARE SIMULATION` only).

## Linked Tasks

| ID | Task | Status | Evidence |
|---|---|---|---|
| RTE-1 | Persistent forwarding queue & `relay_events` + Room v1→v5 additive migrations | `AUTOMATED_TESTED` & `PHYSICALLY_VALIDATED` (`v4→v5`) | `AfternettDatabase.kt`, `ReportRepositoryRoomTest` (`10` passing) |
| RTE-2 | `INVENTORY` & `INVENTORY_REQUEST` exchange, pagination, digests, & `OfflineRelayPacket` | `AUTOMATED_TESTED` | `Routing.kt`, `OutgoingDelivery.kt`, `ProtocolCoreTest` (`12`) + `OfflineRelayAndQrTest` |
| RTE-3 | Multi-hop binary spray-and-wait + closed-loop BLE `RECEIPT` engine | `AUTOMATED_TESTED` & `PHYSICALLY_VALIDATED` *(2-phone `v0.5.0-rc`)* | `OutgoingDelivery.kt`, `ReportRepository.kt`, ADR 0002, `docs/validation/2026-11-21-v050-two-phone-acceptance/` |
| RTE-4 | Three-node `A → B → C` & closed-loop receipt simulation (`21` scenarios) | `AUTOMATED_TESTED` (`SOFTWARE SIMULATION`) | `ThreeNodeRoutingSimulationTest` (`8` suites / `21` scenarios) |
| RTE-5 | Physical three-phone multi-hop BLE validation (Realme → Itel → SEGO/Samsung) | `NOT_STARTED` | Pending hardware test session under `docs/validation/` |
