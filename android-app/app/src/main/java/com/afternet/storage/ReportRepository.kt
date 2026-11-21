package com.afternet.storage

import androidx.room.withTransaction
import com.afternet.protocol.AfternetProtocol
import com.afternet.protocol.DeliveryState
import com.afternet.protocol.EmergencyBody
import com.afternet.protocol.InventoryItem
import com.afternet.protocol.Location
import com.afternet.protocol.MessagePolicy
import com.afternet.protocol.NackReason
import com.afternet.protocol.Routing
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/**
 * Product emergency categories aligned with protocol v1.
 * Earlier v1 draft values (STRUCTURAL, SECURITY, UTILITIES) remain readable via [labelForProtocol].
 */
enum class SosCategory(val protocolName: String, val label: String) {
    MEDICAL("MEDICAL", "Medical"),
    FIRE("FIRE", "Fire"),
    RESCUE("RESCUE", "Rescue"),
    FLOOD("FLOOD", "Flood"),
    VIOLENCE("VIOLENCE", "Violence"),
    INFRASTRUCTURE("INFRASTRUCTURE", "Infrastructure"),
    OTHER("OTHER", "Other"),
    ;

    companion object {
        fun labelForProtocol(protocolName: String): String =
            entries.firstOrNull { it.protocolName == protocolName }?.label ?: when (protocolName) {
                "STRUCTURAL" -> "Infrastructure (Structural)"
                "SECURITY" -> "Violence / Security"
                "UTILITIES" -> "Infrastructure (Utilities)"
                else -> protocolName
            }
    }
}

/** What the user entered on the SOS screen. Not yet validated. */
data class SosDraft(
    val category: SosCategory,
    val priority: Int,
    val description: String,
    val location: Location?,
    val affectedPeople: Int? = null,
    val ttlHours: Int = 24,
)

/**
 * Test hook for the persistence failure cases. Only the debug diagnostics screen or automated tests set it.
 * [failAfterMessageInsertOnce] makes the next incoming persistence throw after the report row is written
 * but before the transaction commits. A correct implementation rolls back and sends no ACK.
 */
object StorageFaults {
    @Volatile
    var failAfterMessageInsertOnce: Boolean = false

    internal fun consumeAfterMessageInsert(): Boolean {
        if (!failAfterMessageInsertOnce) return false
        failAfterMessageInsertOnce = false
        return true
    }
}

/**
 * The only writer for reports, copy state, peer deliveries, and relay events.
 * Every multi-table write runs inside one Room transaction.
 */
class ReportRepository(
    private val database: AfternettDatabase,
    private val localDeviceId: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val signer: ((String) -> Pair<String, String>)? = null,
) {
    private val dao = database.reportDao()

    val reports: Flow<List<ReportRow>> = dao.observeReports()

    fun observeReport(messageId: String): Flow<ReportRow?> = dao.observeReport(messageId)

    fun observeRelayEvents(messageId: String): Flow<List<RelayEventEntity>> = dao.observeRelayEvents(messageId)

    suspend fun getRelayEvents(messageId: String): List<RelayEventEntity> = dao.getRelayEvents(messageId)

    sealed interface CreateResult {
        data class Saved(val messageId: String) : CreateResult
        data class Rejected(val reason: String) : CreateResult
    }

    /** Result of persisting an incoming MESSAGE. An ACK may be sent only for [Stored] or [Duplicate]. */
    sealed interface PersistOutcome {
        /** A new canonical record and its copy state were committed. */
        data class Stored(val messageId: String) : PersistOutcome

        /** The same report (same immutable fields) was already held. Nothing was written. */
        data class Duplicate(val messageId: String) : PersistOutcome

        /** The same messageId exists with different immutable fields. Nothing was written. */
        data class Conflict(val messageId: String) : PersistOutcome

        /** TOFU pinning violation: originDeviceId has a prior verified key that mismatches or was stripped. */
        data class KeyMismatch(val messageId: String) : PersistOutcome
    }

    /**
     * Validates [draft] with the protocol rules, signs its canonical immutable digest if a signer is configured,
     * then stores the report, its relay state, and initial relay events in one transaction.
     */
    suspend fun createReport(draft: SosDraft): CreateResult {
        val now = clock()
        val messageId = UUID.randomUUID().toString()
        val ttlMs = (draft.ttlHours.coerceIn(24, 72) * 60L * 60L * 1000L)
            .coerceAtMost(AfternetProtocol.MAX_TTL_MS)
        val unsignedBody = EmergencyBody(
            protocolVersion = AfternetProtocol.VERSION,
            messageId = messageId,
            originDeviceId = localDeviceId,
            createdAtMs = now,
            expiresAtMs = now + ttlMs,
            category = draft.category.protocolName,
            priority = draft.priority,
            content = draft.description.trim(),
            location = draft.location,
            affectedPeople = draft.affectedPeople,
            hopsRemaining = AfternetProtocol.DEFAULT_HOPS,
            replicationRemaining = AfternetProtocol.DEFAULT_REPLICATION,
        )
        val digest = MessagePolicy.immutableDigest(unsignedBody)
        val signedPair = signer?.invoke(digest)
        val body = if (signedPair != null) {
            unsignedBody.copy(senderPublicKey = signedPair.first, signature = signedPair.second)
        } else {
            unsignedBody
        }
        MessagePolicy.validate(body, now)?.let { return CreateResult.Rejected(explain(it)) }

        database.withTransaction {
            dao.insertMessage(
                EmergencyMessageEntity(
                    messageId = messageId,
                    originDeviceId = localDeviceId,
                    createdAtMs = now,
                    expiresAtMs = body.expiresAtMs,
                    category = body.category,
                    priority = body.priority,
                    content = body.content,
                    latitude = draft.location?.lat,
                    longitude = draft.location?.lon,
                    locationAccuracyM = draft.location?.accuracyM,
                    locationCapturedAtMs = draft.location?.capturedAtMs,
                    affectedPeople = draft.affectedPeople,
                    protocolVersion = body.protocolVersion,
                    isLocalOrigin = true,
                    immutableDigest = digest,
                    senderPublicKey = body.senderPublicKey,
                    signature = body.signature,
                    signatureVerified = MessagePolicy.isCryptographicallySigned(body),
                ),
            )
            dao.insertCopyState(
                CopyStateEntity(
                    messageId = messageId,
                    hopsRemaining = body.hopsRemaining,
                    replicationRemaining = body.replicationRemaining,
                    deliveryState = DeliveryState.SAVED_LOCALLY.name,
                    cancelled = false,
                    updatedAtMs = now,
                ),
            )
            dao.insertRelayEvent(
                RelayEventEntity(
                    messageId = messageId,
                    eventType = RelayEventType.MESSAGE_PERSISTED.name,
                    detail = if (body.signature != null) {
                        "Created, signed (ECDSA P-256), and saved on this device"
                    } else {
                        "Created and saved on this device"
                    },
                    createdAtMs = now,
                ),
            )
            dao.insertRelayEvent(
                RelayEventEntity(
                    messageId = messageId,
                    eventType = RelayEventType.QUEUED_FOR_FORWARDING.name,
                    detail = "hops=${body.hopsRemaining}, copies=${body.replicationRemaining}",
                    createdAtMs = now,
                ),
            )
        }
        return CreateResult.Saved(messageId)
    }

    /**
     * Persists a validated incoming copy. The caller must send ACK STORED only after this returns [PersistOutcome.Stored]
     * or [PersistOutcome.Duplicate]. If this throws, the entire transaction (including relay events) rolls back
     * and no ACK may be sent.
     *
     * Deduplication is by messageId (primary key). The immutable digest decides whether a repeated ID is the same report.
     * Budgets carried by a repeated copy are ignored, and the original createdAtMs is kept.
     */
    suspend fun persistIncoming(body: EmergencyBody, fromPeerId: String, sessionId: String?): PersistOutcome {
        val digest = MessagePolicy.immutableDigest(body)
        val sigVerified = MessagePolicy.isCryptographicallySigned(body)
        val now = clock()
        return database.withTransaction {
            val existing = dao.getMessage(body.messageId)
            if (existing != null) {
                if (existing.immutableDigest == digest) {
                    PersistOutcome.Duplicate(body.messageId)
                } else {
                    PersistOutcome.Conflict(body.messageId)
                }
            } else {
                val pinnedKey = dao.getPinnedPublicKeyForOrigin(body.originDeviceId)?.trim()
                if (pinnedKey != null && body.senderPublicKey?.trim() != pinnedKey) {
                    return@withTransaction PersistOutcome.KeyMismatch(body.messageId)
                }
                dao.insertMessage(
                    EmergencyMessageEntity(
                        messageId = body.messageId,
                        originDeviceId = body.originDeviceId,
                        createdAtMs = body.createdAtMs,
                        expiresAtMs = body.expiresAtMs,
                        category = body.category,
                        priority = body.priority,
                        content = body.content,
                        latitude = body.location?.lat,
                        longitude = body.location?.lon,
                        locationAccuracyM = body.location?.accuracyM,
                        locationCapturedAtMs = body.location?.capturedAtMs,
                        affectedPeople = body.affectedPeople,
                        protocolVersion = body.protocolVersion,
                        isLocalOrigin = false,
                        immutableDigest = digest,
                        receivedFromPeerId = fromPeerId,
                        receivedSessionId = sessionId,
                        receivedAtMs = now,
                        senderPublicKey = body.senderPublicKey,
                        signature = body.signature,
                        signatureVerified = sigVerified,
                    ),
                )
                if (StorageFaults.consumeAfterMessageInsert()) {
                    throw IllegalStateException("injected failure after message insert (test)")
                }
                dao.insertCopyState(
                    CopyStateEntity(
                        messageId = body.messageId,
                        hopsRemaining = body.hopsRemaining,
                        replicationRemaining = body.replicationRemaining,
                        deliveryState = DeliveryState.SAVED_LOCALLY.name,
                        cancelled = false,
                        updatedAtMs = now,
                    ),
                )
                dao.insertRelayEvent(
                    RelayEventEntity(
                        messageId = body.messageId,
                        eventType = RelayEventType.MESSAGE_RECEIVED.name,
                        peerId = fromPeerId,
                        sessionId = sessionId,
                        detail = "Received from peer ${fromPeerId.take(8)}",
                        createdAtMs = now,
                    ),
                )
                dao.insertRelayEvent(
                    RelayEventEntity(
                        messageId = body.messageId,
                        eventType = RelayEventType.MESSAGE_PERSISTED.name,
                        peerId = fromPeerId,
                        sessionId = sessionId,
                        detail = "Committed locally before ACK",
                        createdAtMs = now,
                    ),
                )
                if (body.hopsRemaining >= 1 && body.replicationRemaining >= 1) {
                    dao.insertRelayEvent(
                        RelayEventEntity(
                            messageId = body.messageId,
                            eventType = RelayEventType.QUEUED_FOR_FORWARDING.name,
                            detail = "hops=${body.hopsRemaining}, copies=${body.replicationRemaining}",
                            createdAtMs = now,
                        ),
                    )
                }
                PersistOutcome.Stored(body.messageId)
            }
        }
    }

    /**
     * Atomically commits a session-matched ACK (STORED or DUPLICATE_STORED) for one peer:
     * updates [PeerDeliveryEntity], updates remaining binary-spray replication budget and monotonic
     * [CopyStateEntity.deliveryState], and records a persistent [RelayEventEntity].
     *
     * Idempotent: if this peer was already recorded [PeerDeliveryState.STORED_BY_PEER], does nothing and
     * returns false so replication budget is never deducted twice (ADR 0002).
     */
    suspend fun commitPeerAck(
        messageId: String,
        peerId: String,
        sessionId: String?,
        attempts: Int,
        ackStatus: String,
        peerIsGateway: Boolean,
        plannedKeptReplication: Int?,
    ): Boolean {
        val now = clock()
        return database.withTransaction {
            val existingDelivery = dao.getDelivery(messageId, peerId)
            if (existingDelivery?.state == PeerDeliveryState.STORED_BY_PEER.name) {
                return@withTransaction false
            }
            val msg = dao.getMessage(messageId) ?: return@withTransaction false
            val copy = dao.getCopyState(messageId) ?: return@withTransaction false

            dao.upsertDelivery(
                PeerDeliveryEntity(
                    messageId = messageId,
                    peerId = peerId,
                    state = PeerDeliveryState.STORED_BY_PEER.name,
                    attempts = attempts,
                    lastSessionId = sessionId,
                    lastError = null,
                    updatedAtMs = now,
                ),
            )

            val currentState = runCatching { DeliveryState.valueOf(copy.deliveryState) }
                .getOrDefault(DeliveryState.SAVED_LOCALLY)
            val nextState = Routing.nextDeliveryStateOnAck(
                current = currentState,
                isLocalOrigin = msg.isLocalOrigin,
                peerIsGateway = peerIsGateway,
            )
            val effectiveKept = plannedKeptReplication
                ?: Routing.planPeerCopy(
                    hops = copy.hopsRemaining,
                    replication = copy.replicationRemaining,
                    expiresAtMs = msg.expiresAtMs,
                    nowMs = now,
                )?.keptReplication
            val nextReplication = if (peerIsGateway || effectiveKept == null) {
                copy.replicationRemaining
            } else {
                minOf(copy.replicationRemaining, effectiveKept).coerceAtLeast(0)
            }

            dao.updateCopyState(
                messageId = messageId,
                replicationRemaining = nextReplication,
                deliveryState = nextState.name,
                updatedAtMs = now,
            )

            dao.insertRelayEvent(
                RelayEventEntity(
                    messageId = messageId,
                    eventType = if (peerIsGateway) {
                        RelayEventType.GATEWAY_RECEIVED.name
                    } else {
                        RelayEventType.PEER_STORED_COPY.name
                    },
                    peerId = peerId,
                    sessionId = sessionId,
                    detail = "$ackStatus · keptCopies=$nextReplication",
                    createdAtMs = now,
                ),
            )
            true
        }
    }

    /**
     * Atomically records a verified HTTP LAN emergency gateway acknowledgement for [messageId].
     * Never downgrades [DeliveryState.ACKNOWLEDGED_BY_RESPONDER].
     */
    suspend fun recordGatewayReceipt(messageId: String, gatewayId: String, detail: String? = null): Boolean {
        val now = clock()
        return database.withTransaction {
            val msg = dao.getMessage(messageId) ?: return@withTransaction false
            val copy = dao.getCopyState(messageId) ?: return@withTransaction false
            val currentState = runCatching { DeliveryState.valueOf(copy.deliveryState) }
                .getOrDefault(DeliveryState.SAVED_LOCALLY)
            val nextState = Routing.nextDeliveryStateOnAck(
                current = currentState,
                isLocalOrigin = msg.isLocalOrigin,
                peerIsGateway = true,
            )
            dao.updateGatewayId(
                messageId = messageId,
                gatewayId = gatewayId,
                deliveryState = nextState.name,
                updatedAtMs = now,
            )
            dao.insertRelayEvent(
                RelayEventEntity(
                    messageId = messageId,
                    eventType = RelayEventType.GATEWAY_RECEIVED.name,
                    peerId = gatewayId,
                    detail = detail ?: "Stored by local emergency gateway",
                    createdAtMs = now,
                ),
            )
            true
        }
    }

    /**
     * Atomically records an explicit responder confirmation (either pulled from a gateway
     * `/api/v1/receipts` endpoint or received back over BLE via a carrier peer).
     * Idempotent: returns false if an identical acknowledgement is already stored.
     */
    suspend fun recordResponderAcknowledgement(
        messageId: String,
        gatewayId: String,
        responderName: String,
        note: String? = null,
        acknowledgedAtMs: Long,
        fromPeerId: String? = null,
    ): Boolean {
        val cleanName = responderName.trim()
        if (cleanName.isEmpty()) return false
        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }
        val now = clock()
        return database.withTransaction {
            if (dao.getMessage(messageId) == null) return@withTransaction false
            val copy = dao.getCopyState(messageId) ?: return@withTransaction false
            if (copy.deliveryState == DeliveryState.ACKNOWLEDGED_BY_RESPONDER.name &&
                copy.responderAckBy == cleanName &&
                copy.responderAckAtMs == acknowledgedAtMs &&
                copy.responderAckNote == cleanNote
            ) {
                return@withTransaction false
            }
            dao.updateResponderAck(
                messageId = messageId,
                gatewayId = gatewayId,
                responderAckBy = cleanName,
                responderAckNote = cleanNote,
                responderAckAtMs = acknowledgedAtMs,
                updatedAtMs = now,
            )
            val eventType = if (fromPeerId != null) {
                RelayEventType.RECEIPT_PROPAGATED.name
            } else {
                RelayEventType.RESPONDER_ACKNOWLEDGED.name
            }
            val detailText = buildString {
                append("Confirmed by responder ").append(cleanName)
                cleanNote?.let { append(" (").append(it).append(")") }
                if (fromPeerId != null) {
                    append(" via peer ").append(fromPeerId.take(8))
                } else {
                    append(" via gateway ").append(gatewayId.take(8))
                }
            }
            dao.insertRelayEvent(
                RelayEventEntity(
                    messageId = messageId,
                    eventType = eventType,
                    peerId = fromPeerId ?: gatewayId,
                    detail = detailText,
                    createdAtMs = now,
                ),
            )
            true
        }
    }

    /** Marks newly expired active reports as EXPIRED and records MESSAGE_EXPIRED relay events. */
    suspend fun markExpiredReports(nowMs: Long = clock()): Int {
        val expiredIds = dao.getExpiredActiveIds(nowMs)
        if (expiredIds.isEmpty()) return 0
        database.withTransaction {
            for (id in expiredIds) {
                val copy = dao.getCopyState(id) ?: continue
                if (copy.deliveryState == DeliveryState.EXPIRED.name) continue
                dao.updateCopyState(
                    messageId = id,
                    replicationRemaining = copy.replicationRemaining,
                    deliveryState = DeliveryState.EXPIRED.name,
                    updatedAtMs = nowMs,
                )
                dao.insertRelayEvent(
                    RelayEventEntity(
                        messageId = id,
                        eventType = RelayEventType.MESSAGE_EXPIRED.name,
                        detail = "TTL elapsed; excluded from further forwarding",
                        createdAtMs = nowMs,
                    ),
                )
            }
        }
        return expiredIds.size
    }

    suspend fun recordRelayEvent(
        messageId: String,
        eventType: RelayEventType,
        peerId: String? = null,
        sessionId: String? = null,
        detail: String? = null,
    ) {
        if (!isStored(messageId)) return
        dao.insertRelayEvent(
            RelayEventEntity(
                messageId = messageId,
                eventType = eventType.name,
                peerId = peerId,
                sessionId = sessionId,
                detail = detail,
                createdAtMs = clock(),
            ),
        )
    }

    /** Marks a report cancelled on this phone. It is not forwarded afterwards. Returns false if nothing changed. */
    suspend fun cancelReport(messageId: String): Boolean = dao.markCancelled(messageId, clock()) > 0

    /** Deletes expired local records whose expiry passed at or before [nowMs]. Never deletes active reports. */
    suspend fun purgeExpiredReports(nowMs: Long = clock()): Int = dao.deleteExpiredBefore(nowMs)

    suspend fun getReport(messageId: String): ReportRow? = dao.getReport(messageId)

    /** Newest local developer test report ID, read from Room. Null when none exists. */
    suspend fun latestLocalTestMessageId(): String? = dao.latestLocalTestMessageId()

    /** The stored canonical record. Used by developer tests that need the original immutable fields. */
    suspend fun getStoredMessage(messageId: String): EmergencyMessageEntity? = dao.getMessage(messageId)

    suspend fun isStored(messageId: String): Boolean = dao.countMessage(messageId) > 0

    /** Local-origin outgoing candidates (used by local developer resend helper). */
    suspend fun outgoingCandidates(nowMs: Long): List<OutgoingRow> = dao.getLocalOutgoing(nowMs)

    /** Persistent store-carry-forward queue: all eligible local + carried reports with hop budget. */
    suspend fun forwardingCandidates(nowMs: Long): List<OutgoingRow> {
        markExpiredReports(nowMs)
        return dao.getForwardingCandidates(nowMs)
    }

    /** All non-expired, non-cancelled reports not yet acknowledged by a local emergency gateway. */
    suspend fun gatewayCandidates(nowMs: Long): List<OutgoingRow> {
        markExpiredReports(nowMs)
        return dao.getGatewayCandidates(nowMs)
    }

    /** All non-expired, non-cancelled reports not yet confirmed by an authorized responder (eligible to pull gateway receipts). */
    suspend fun gatewayPendingReceiptIds(nowMs: Long): List<String> {
        markExpiredReports(nowMs)
        return dao.getGatewayPendingReceiptIds(nowMs)
    }

    /** Confirmed responder receipts eligible for BLE propagation back to origin or carrier peers. */
    suspend fun acknowledgedReceipts(nowMs: Long): List<ResponderReceiptRow> =
        dao.getAcknowledgedReceipts(nowMs)

    /** Live non-expired, non-cancelled inventory items advertised to connected peers. */
    suspend fun liveInventory(nowMs: Long): List<InventoryItem> {
        markExpiredReports(nowMs)
        return dao.getLiveInventory(nowMs).map { InventoryItem(it.messageId, it.immutableDigest) }
    }

    /** Map of all stored messageIds to their immutable digests for duplicate/conflict screening. */
    suspend fun storedDigestMap(): Map<String, String?> =
        dao.getAllDigests().associate { it.messageId to it.immutableDigest }

    suspend fun getDelivery(messageId: String, peerId: String): PeerDeliveryEntity? =
        dao.getDelivery(messageId, peerId)

    suspend fun saveDelivery(row: PeerDeliveryEntity) = dao.upsertDelivery(row)

    fun observeDeliveries(messageId: String): Flow<List<PeerDeliveryEntity>> = dao.observeDeliveries(messageId)

    private fun explain(reason: NackReason): String = when (reason) {
        NackReason.TOO_LARGE -> "The description is longer than ${AfternetProtocol.MAX_CONTENT_BYTES} bytes."
        NackReason.EXPIRED -> "The report time is not valid. Check the phone's clock."
        NackReason.INVALID_SCHEMA -> "Some fields are invalid. Check the category, priority, people count and description."
        NackReason.VERSION_UNSUPPORTED, NackReason.INVALID_DIGEST, NackReason.STORAGE_FAILED,
        NackReason.CONFLICTING_DUPLICATE, NackReason.INVALID_SIGNATURE,
        -> "The report could not be prepared."
    }
}
