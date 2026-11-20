# ADR 0002: Multi-Hop Inventory Exchange & Binary-Spray Budget Conservation

**Status:** Accepted (Milestone 4 implementation)  
**Date:** 2026-11-20  
**Related specs:** `docs/AFTERNET_PROTOCOL.md` (Sections 6.3, 7, 8, 9), `.kiro/specs/offline-routing/spec.md`

---

## Context

`docs/AFTERNET_PROTOCOL.md` specifies binary spray-and-wait routing (`Routing.planPeerCopy` / `Routing.planGatewayCopy`), `INVENTORY` exchange up to 200 IDs per body, and sender budget updates strictly after `ACK STORED` or `ACK DUPLICATE_STORED`. Three subtle ambiguities needed explicit resolution before wiring the production multi-hop engine:

1. **Inventory pagination & completion detection:** When a device holds more than 200 live reports, a peer must know when all inventory chunks for the session have arrived before computing missing items.
2. **Explicit missing-report requests & early conflict detection:** A receiver receiving an inventory should be able to compare compact immutable digests before requesting missing reports, without breaking compatibility with older v1 peers sending bare `{"type":"INVENTORY","messageIds":[...]}`.
3. **Copy conservation on `ACK DUPLICATE_STORED`:** If a sender's attempt #1 succeeds on the receiver (storing `copyReplication = floor(R/2)`) but the `ACK STORED` is lost over BLE, attempt #2 receives `ACK DUPLICATE_STORED`. Meanwhile, a peer might also return `DUPLICATE_STORED` if it independently already received the report from another path.

## Decisions

### 1. Backward-Compatible Paginated Inventory & Explicit Request on `FrameKind.INVENTORY`

- Extend `InventoryBody` (`type = "INVENTORY"`) with optional default fields (`explicitNulls = false`, `ignoreUnknownKeys = true`):
  - `chunkIndex: Int = 0` (0-based chunk index)
  - `chunkCount: Int = 1` (total chunks in this snapshot; `>= 1`)
  - `digests: Map<String, String>? = null` (optional `messageId -> first 16 hex chars of immutableDigest` for compact conflict screening; full 64-hex verification still occurs in `ReportRepository.persistIncoming()`)
- Add `InventoryRequestBody` (`type = "INVENTORY_REQUEST"`, transmitted on `FrameKind.INVENTORY` on `UUID_CONTROL`, chunked up to `MAX_INVENTORY_IDS`):
  - `messageIds: List<String>` — exact missing eligible IDs requested by the peer after comparing inventories and digests.
- **Backward compatibility:**
  - Older peers sending bare `InventoryBody(messageIds = ...)` decode cleanly (`chunkIndex = 0, chunkCount = 1, digests = null`).
  - If a peer sends `INVENTORY` and no `INVENTORY_REQUEST`, the sender still offers eligible reports absent from that peer's `INVENTORY` (protocol section 7.2 fallback).
  - If a peer sends `INVENTORY_REQUEST`, the sender prioritizes and sends only eligible requested IDs in `Routing.transferOrder` (`priority ASC, createdAtMs ASC`), bounded per transfer window.

### 2. Binary-Spray Budget Conservation & `DUPLICATE_STORED` Semantics

- **Never mutate holder budgets before ACK:** When a sender transmits a copy planned via `Routing.planPeerCopy(H, R, expiresAt, now)` with `(copyHops = H - 1, copyReplication = floor(R / 2), keptReplication = R - floor(R / 2))`, its local `copy_state.replicationRemaining` stays `R` until a session-matched `ACK` arrives.
- **On first session-matched `ACK` (`STORED` or `DUPLICATE_STORED`) for `(messageId, peerId)`:**
  - If `peer_delivery(messageId, peerId)` is ALREADY `STORED_BY_PEER`, ignore (idempotent — prevents double deduction on duplicate ACKs or manual dev resends).
  - Otherwise, inside one Room transaction:
    - Mark `peer_delivery(messageId, peerId) = STORED_BY_PEER`.
    - For an ordinary peer: set `copy_state.replicationRemaining = min(currentReplication, keptReplication)` (guaranteeing `>= 1` whenever `R >= 2`, and conserving `kept + copy == R` even when attempt #1's `ACK STORED` was lost and attempt #2 returned `DUPLICATE_STORED`).
    - For a gateway peer (`hello.gateway == true`): keep `replicationRemaining` unchanged (`planGatewayCopy`), transition `deliveryState` monotonically to `RECEIVED_BY_GATEWAY`.
- **Sender & origin exclusion:** A relay node MUST NOT offer a message back to its `originDeviceId` or to `receivedFromPeerId` (the peer that delivered it to this node).
- **Controlled transfer window:** At most `MAX_TRANSFERS_PER_WINDOW = 10` messages are dispatched per routing pass per peer before re-yielding to handle inbound ACKs and higher-priority traffic.

### 3. Monotonic Delivery State Ordering

Local `copy_state.deliveryState` progresses monotonically and never downgrades a stronger verified state:

```text
SAVED_LOCALLY / QUEUED  <  RECEIVED_BY_PEER / FORWARDED  <  RECEIVED_BY_GATEWAY  <  ACKNOWLEDGED_BY_RESPONDER
```

`EXPIRED` is applied only when `nowMs >= expiresAtMs` and stops further forwarding while preserving local history.

## Consequences

- Multi-hop copy count is strictly bounded (`sum(replicationRemaining) <= DEFAULT_REPLICATION`), preventing epidemic flooding and loops.
- Lost-ACK recovery never leaks extra replication budget or creates duplicate rows.
- Physical validation of multi-hop BLE transfer remains required after software simulation passes.
