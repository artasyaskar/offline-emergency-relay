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
| MSG-1 | Protocol core (frames, fragmenter, reassembler, SHA-256 envelope, codecs, policy, negotiation, ECDSA `MessageCrypto`, `OfflineRelayPacket`, `QrMatrix`, `EmergencyIntelligence`) | `AUTOMATED_TESTED` | `protocol/src/main/kotlin/com/afternet/protocol/` |
| MSG-2 | Committed comprehensive protocol JVM test suite (codecs, framing, validation, digests, ECDSA, QR/zlib packets, welfare & resource tags, routing budgets) | `AUTOMATED_TESTED` | `protocol/src/test/kotlin/` (`25` passing JVM tests) |
| MSG-3 | Room v1→v2→v3→v4→v5 additive schema & migrations (`EmergencyMessageEntity`, `CopyStateEntity`, `PeerDeliveryEntity`, `RelayEventEntity`) | `AUTOMATED_TESTED` & `PHYSICALLY_VALIDATED` (`v4→v5` on `v0.5.0-rc`) | `AfternettDatabase.kt`, `models.kt`, `Daos.kt` |
| MSG-4 | Automated Room + survival/air-gap tests (migration, rollback, dedup, conflicting duplicate, TOFU, cancel, `AirGapPacketImporter`) | `AUTOMATED_TESTED` | `ReportRepositoryRoomTest` (`10`) + `SurvivalFeaturesTest` (`3`) |
| MSG-5 | Incoming persist-before-ACK, `AndroidKeyStore` ECDSA signing, & Outgoing session-matched ACK | `PHYSICALLY_VALIDATED` | Verified on realme-itel (`v0.3.0-beta` & `v0.5.0-rc`), realme-SEGO, realme-Samsung pairs (`docs/validation/`) |
| MSG-6 | Trigger non-blocking `OutgoingDelivery.pumpAll()` after local user SOS save | `AUTOMATED_TESTED` | `MainActivity.kt`, `CreateSosScreen.kt` |
