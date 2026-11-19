# Feature Specification: Emergency Messaging & Local Persistence

**Domain:** `.kiro/specs/emergency-messaging/`  
**Normative references:** [docs/AFTERNET_PROTOCOL.md](../../../docs/AFTERNET_PROTOCOL.md), [docs/SECURITY_THREAT_MODEL.md](../../../docs/SECURITY_THREAT_MODEL.md)

## Architecture Decisions

1. **Single Transactional Writer:** `ReportRepository` is the sole writer for `emergency_messages`, `copy_state`, and `peer_delivery`, using `database.withTransaction`.
2. **Immutability & Conflict Protection:** Canonical report fields are immutable after insert. `MessagePolicy.immutableDigest()` verifies whether a repeated `messageId` is an identical duplicate (`ACK DUPLICATE_STORED`) or a conflicting payload (`NACK CONFLICTING_DUPLICATE`).
3. **Protocol v1 Additive Evolution:**
   - Product categories expanded to 7 (`MEDICAL`, `FIRE`, `RESCUE`, `FLOOD`, `VIOLENCE`, `INFRASTRUCTURE`, `OTHER`) while accepting legacy v1 categories (`STRUCTURAL`, `SECURITY`, `UTILITIES`) for backward compatibility with existing stored rows and test captures.
   - Optional fields added with null defaults (`explicitNulls = false`, `ignoreUnknownKeys = true`): `EmergencyBody.affectedPeople: Int?`, `Location.capturedAtMs: Long?`.
   - `immutableDigest()` preserves exact v1 hash when optional fields are null and incorporates them canonically when present.
   - Additive Room `MIGRATION_2_3` adds `affectedPeople` and `locationCapturedAtMs` to `emergency_messages` without losing existing rows.
4. **Honest Delivery Semantics:** `ACK STORED` is sent strictly after Room transaction commit (`IncomingMessageHandler`). Sender transitions to `STORED_BY_PEER` only on session-matched ACK (`OutgoingDelivery`).

## Linked Tasks

| ID | Task | Status | Evidence |
|---|---|---|---|
| MSG-1 | Protocol core (frames, fragmenter, reassembler, SHA-256 envelope, codecs, policy, negotiation) | `AUTOMATED_TESTED` | `protocol/src/main/kotlin/com/afternet/protocol/` |
| MSG-2 | Committed comprehensive protocol JVM test suite (codecs, framing, validation, digests, routing budgets) | `AUTOMATED_TESTED` | `protocol/src/test/kotlin/` (17 passing JVM tests) |
| MSG-3 | Room v1→v2→v3 additive schema & migrations (`EmergencyMessageEntity`, `CopyStateEntity`, `PeerDeliveryEntity`) | `AUTOMATED_TESTED` | `AfternettDatabase.kt`, `models.kt`, `Daos.kt` |
| MSG-4 | Automated Room tests (migration, rollback, dedup, conflicting duplicate, cancel) | `AUTOMATED_TESTED` | `ReportRepositoryRoomTest` (6 passing tests) |
| MSG-5 | Incoming persist-before-ACK & Outgoing session-matched ACK | `PHYSICALLY_VALIDATED` | Verified on realme-itel, realme-SEGO, realme-Samsung pairs (`docs/validation/`) |
| MSG-6 | Trigger non-blocking `OutgoingDelivery.pumpAll()` after local user SOS save | `AUTOMATED_TESTED` | `MainActivity.kt`, `CreateSosScreen.kt` |
