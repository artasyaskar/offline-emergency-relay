---
name: routing-acceptance-test
description: >-
  Runs and validates multi-hop store-carry-forward routing logic and the
  three-node A-to-B-to-C software simulation using independent persistent
  databases. Use when building or verifying offline routing in Milestone 4.
---

# Routing Acceptance Test Procedure

Use this procedure when implementing or verifying store-carry-forward routing (`protocol/Routing.kt` and Android routing engine).

## Required Scenarios (Three Independent Nodes: A Origin, B Relay, C Destination)

Each node must maintain its own independent persistent database instance and `ReportRepository`.

1. **A → B direct transfer:** A creates SOS, transfers to B, B validates, commits transaction, sends `ACK STORED`.
2. **Disconnect & carry:** A disconnects permanently; B retains the persisted report and remaining spray budget.
3. **B → C inventory exchange:** B encounters C, exchanges `INVENTORY`, C identifies missing `messageId`, B forwards copy with decremented hop and split replication budget (`Routing.planPeerCopy`).
4. **C persistence & ACK:** C validates, commits, sends `ACK STORED`; B updates its kept replication budget and records delivery state (`FORWARDED`) only after ACK.
5. **Idempotent duplicate inventory:** Repeated inventory exchange or resend between B and C creates zero duplicate rows (`DUPLICATE_STORED`).
6. **Expiry enforcement:** Expired messages are excluded from outgoing offers and refused with `NACK EXPIRED`.
7. **Budget & hop limits:** Messages with `hopsRemaining == 0` or `replicationRemaining < 2` (for ordinary peers) are not sprayed to ordinary peers; `replicationRemaining == 1` remains eligible for gateway delivery (`Routing.planGatewayCopy`).
8. **Interrupted transfer recovery:** A dropped transfer mid-flight leaves no partial row on receiver and retries safely on reconnection.

## Reporting Rules

- Execute tests via `cd android-app; .\gradlew.bat :protocol:test :app:testDebugUnitTest --no-daemon`.
- Explicitly label all results as **`SOFTWARE SIMULATION` (`AUTOMATED_TESTED`)** — never claim a physical three-phone mesh demonstration without real hardware records under `docs/validation/`.
