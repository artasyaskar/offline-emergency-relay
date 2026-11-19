package com.afternet.storage

import androidx.room.withTransaction
import com.afternet.protocol.AfternetProtocol
import com.afternet.protocol.DeliveryState
import com.afternet.protocol.EmergencyBody
import com.afternet.protocol.Location
import com.afternet.protocol.MessagePolicy
import com.afternet.protocol.NackReason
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
)

/**
 * Test hook for the persistence failure cases. Only the debug diagnostics screen sets it.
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
 * The only writer for reports and their state. Every write runs in one Room transaction.
 */
class ReportRepository(
    private val database: AfternettDatabase,
    private val localDeviceId: String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val dao = database.reportDao()

    val reports: Flow<List<ReportRow>> = dao.observeReports()

    fun observeReport(messageId: String): Flow<ReportRow?> = dao.observeReport(messageId)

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
    }

    /**
     * Validates [draft] with the protocol rules, then stores the report and its relay state in one transaction.
     * A report that fails validation is never stored.
     */
    suspend fun createReport(draft: SosDraft): CreateResult {
        val now = clock()
        val messageId = UUID.randomUUID().toString()
        val body = EmergencyBody(
            protocolVersion = AfternetProtocol.VERSION,
            messageId = messageId,
            originDeviceId = localDeviceId,
            createdAtMs = now,
            expiresAtMs = now + AfternetProtocol.DEFAULT_TTL_MS,
            category = draft.category.protocolName,
            priority = draft.priority,
            content = draft.description.trim(),
            location = draft.location,
            affectedPeople = draft.affectedPeople,
            hopsRemaining = AfternetProtocol.DEFAULT_HOPS,
            replicationRemaining = AfternetProtocol.DEFAULT_REPLICATION,
        )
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
                    immutableDigest = MessagePolicy.immutableDigest(body),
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
        }
        return CreateResult.Saved(messageId)
    }

    /**
     * Persists a validated incoming copy. The caller must send ACK STORED only after this returns [PersistOutcome.Stored]
     * or [PersistOutcome.Duplicate]. If this throws, the transaction has rolled back and no ACK may be sent.
     *
     * Deduplication is by messageId (primary key). The immutable digest decides whether a repeated ID is the same report.
     * Budgets carried by a repeated copy are ignored, and the original createdAtMs is kept.
     */
    suspend fun persistIncoming(body: EmergencyBody, fromPeerId: String, sessionId: String?): PersistOutcome {
        val digest = MessagePolicy.immutableDigest(body)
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
                PersistOutcome.Stored(body.messageId)
            }
        }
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

    /** Local reports that are not cancelled or expired, priority-first then oldest. */
    suspend fun outgoingCandidates(nowMs: Long): List<OutgoingRow> = dao.getLocalOutgoing(nowMs)

    suspend fun getDelivery(messageId: String, peerId: String): PeerDeliveryEntity? =
        dao.getDelivery(messageId, peerId)

    suspend fun saveDelivery(row: PeerDeliveryEntity) = dao.upsertDelivery(row)

    fun observeDeliveries(messageId: String): Flow<List<PeerDeliveryEntity>> = dao.observeDeliveries(messageId)

    private fun explain(reason: NackReason): String = when (reason) {
        NackReason.TOO_LARGE -> "The description is longer than ${AfternetProtocol.MAX_CONTENT_BYTES} bytes."
        NackReason.EXPIRED -> "The report time is not valid. Check the phone's clock."
        NackReason.INVALID_SCHEMA -> "Some fields are invalid. Check the category, priority, people count and description."
        NackReason.VERSION_UNSUPPORTED, NackReason.INVALID_DIGEST, NackReason.STORAGE_FAILED,
        NackReason.CONFLICTING_DUPLICATE,
        -> "The report could not be prepared."
    }
}
