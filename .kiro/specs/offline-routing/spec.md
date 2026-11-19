# Feature Specification: Offline Store-Carry-Forward Routing (Milestone 4)

**Domain:** `.kiro/specs/offline-routing/`  
**Normative references:** [docs/AFTERNET_PROTOCOL.md](../../../docs/AFTERNET_PROTOCOL.md) (Sections 7, 8, 9, 10)

## Current Reality

- `protocol/Routing.kt` currently holds pure planning functions (`planPeerCopy`, `planGatewayCopy`, `transferOrder`) only.
- `OutgoingDelivery.kt` currently pushes local-origin reports (`isLocalOrigin = 1`) to directly connected peers.
- Full multi-hop forwarding, `INVENTORY` exchange, persistent forwarding queue, budget splitting after ACK, relay event history, and three-node simulation are **NOT_STARTED** (planned for Milestone 4).

## Target Design

- Extend existing `Routing.kt`, Room storage, and `OutgoingDelivery` rather than creating duplicate message/routing stacks.
- Only persisted (`committed`) reports become eligible for forwarding.
- Exchange `INVENTORY` (chunked at max 200 IDs) upon `ESTABLISHED` link.
- Compute missing messages in priority-then-age order (`Routing.transferOrder`), excluding the sender that delivered the copy, expired messages, cancelled reports, and exhausted hop/replication budgets.
- Split budgets via binary spray (`Routing.planPeerCopy` / `planGatewayCopy`) and update holder budgets strictly **after** `ACK STORED` / `DUPLICATE_STORED`.
- Record persistent local relay events (`relay_events` table via additive Room migration).

## Verification Plan

- Three-node **SOFTWARE SIMULATION** (Node A origin, Node B relay, Node C destination) with three independent persistent SQLite/Room database instances running the actual production routing code.
- Must be labeled `SOFTWARE SIMULATION` (`AUTOMATED_TESTED`), never physical three-phone mesh validation until tested on 3 physical Android devices.

## Linked Tasks

| ID | Task | Status |
|---|---|---|
| RTE-1 | Persistent forwarding queue & relay event history table (additive Room migration) | `NOT_STARTED` |
| RTE-2 | `INVENTORY` frame exchange & missing-message discovery | `NOT_STARTED` |
| RTE-3 | Multi-hop forwarding engine (binary spray budgets, hop limits, expiry, priority order, sender exclusion, retry & interrupted-transfer recovery) | `NOT_STARTED` |
| RTE-4 | Three-node A→B→C software simulation test suite | `NOT_STARTED` |
| RTE-5 | Physical three-phone multi-hop validation | `NOT_STARTED` |
