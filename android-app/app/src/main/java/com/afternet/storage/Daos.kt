package com.afternet.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** One report joined with its relay state, as shown in history and detail screens. */
data class ReportRow(
    val messageId: String,
    val originDeviceId: String,
    val category: String,
    val priority: Int,
    val content: String,
    val createdAtMs: Long,
    val expiresAtMs: Long,
    val latitude: Double?,
    val longitude: Double?,
    val locationAccuracyM: Double?,
    val locationCapturedAtMs: Long?,
    val affectedPeople: Int?,
    val isLocalOrigin: Boolean,
    val receivedFromPeerId: String?,
    val receivedAtMs: Long?,
    val hopsRemaining: Int,
    val replicationRemaining: Int,
    val deliveryState: String,
    val cancelled: Boolean,
    val updatedAtMs: Long,
    /** Number of peers whose latest delivery record is STORED_BY_PEER. */
    val peerStoredCount: Int = 0,
    /** The most recently updated per-peer delivery state for this report, or null if it was never sent. */
    val latestPeerState: String? = null,
    /** Timestamp of the most recent per-peer delivery update, or null if never attempted. */
    val latestPeerUpdatedAtMs: Long? = null,
    val senderPublicKey: String? = null,
    val signatureVerified: Boolean = false,
    val responderAckBy: String? = null,
    val responderAckNote: String? = null,
    val responderAckAtMs: Long? = null,
    val gatewayId: String? = null,
    val protocolVersion: Int = 1,
    val signature: String? = null,
)

/** A stored report eligible for transmission (local-origin or carried from a peer) with relay metadata. */
data class OutgoingRow(
    val messageId: String,
    val originDeviceId: String,
    val createdAtMs: Long,
    val expiresAtMs: Long,
    val category: String,
    val priority: Int,
    val content: String,
    val latitude: Double?,
    val longitude: Double?,
    val locationAccuracyM: Double?,
    val locationCapturedAtMs: Long?,
    val affectedPeople: Int?,
    val protocolVersion: Int,
    val isLocalOrigin: Boolean,
    val receivedFromPeerId: String?,
    val hopsRemaining: Int,
    val replicationRemaining: Int,
    val deliveryState: String,
    val senderPublicKey: String? = null,
    val signature: String? = null,
)

/** Compact projection for peer inventory exchange and digest conflict screening. */
data class InventoryRow(
    val messageId: String,
    val immutableDigest: String?,
)

/** Confirmed responder receipt eligible for gateway polling or BLE propagation back to peers. */
data class ResponderReceiptRow(
    val messageId: String,
    val gatewayId: String,
    val responderAckBy: String,
    val responderAckNote: String?,
    val responderAckAtMs: Long,
)

private const val REPORT_COLUMNS = """
    m.messageId AS messageId,
    m.originDeviceId AS originDeviceId,
    m.category AS category,
    m.priority AS priority,
    m.content AS content,
    m.createdAtMs AS createdAtMs,
    m.expiresAtMs AS expiresAtMs,
    m.latitude AS latitude,
    m.longitude AS longitude,
    m.locationAccuracyM AS locationAccuracyM,
    m.locationCapturedAtMs AS locationCapturedAtMs,
    m.affectedPeople AS affectedPeople,
    m.isLocalOrigin AS isLocalOrigin,
    m.receivedFromPeerId AS receivedFromPeerId,
    m.receivedAtMs AS receivedAtMs,
    c.hopsRemaining AS hopsRemaining,
    c.replicationRemaining AS replicationRemaining,
    c.deliveryState AS deliveryState,
    c.cancelled AS cancelled,
    c.updatedAtMs AS updatedAtMs,
    (SELECT COUNT(*) FROM peer_delivery pd WHERE pd.messageId = m.messageId AND pd.state = 'STORED_BY_PEER') AS peerStoredCount,
    (SELECT pd.state FROM peer_delivery pd WHERE pd.messageId = m.messageId ORDER BY pd.updatedAtMs DESC LIMIT 1) AS latestPeerState,
    (SELECT pd.updatedAtMs FROM peer_delivery pd WHERE pd.messageId = m.messageId ORDER BY pd.updatedAtMs DESC LIMIT 1) AS latestPeerUpdatedAtMs,
    m.senderPublicKey AS senderPublicKey,
    m.signatureVerified AS signatureVerified,
    c.responderAckBy AS responderAckBy,
    c.responderAckNote AS responderAckNote,
    c.responderAckAtMs AS responderAckAtMs,
    c.gatewayId AS gatewayId,
    m.protocolVersion AS protocolVersion,
    m.signature AS signature
"""

private const val OUTGOING_COLUMNS = """
    m.messageId AS messageId,
    m.originDeviceId AS originDeviceId,
    m.createdAtMs AS createdAtMs,
    m.expiresAtMs AS expiresAtMs,
    m.category AS category,
    m.priority AS priority,
    m.content AS content,
    m.latitude AS latitude,
    m.longitude AS longitude,
    m.locationAccuracyM AS locationAccuracyM,
    m.locationCapturedAtMs AS locationCapturedAtMs,
    m.affectedPeople AS affectedPeople,
    m.protocolVersion AS protocolVersion,
    m.isLocalOrigin AS isLocalOrigin,
    m.receivedFromPeerId AS receivedFromPeerId,
    c.hopsRemaining AS hopsRemaining,
    c.replicationRemaining AS replicationRemaining,
    c.deliveryState AS deliveryState,
    m.senderPublicKey AS senderPublicKey,
    m.signature AS signature
"""

@Dao
interface ReportDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMessage(message: EmergencyMessageEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCopyState(state: CopyStateEntity)

    @Query("SELECT * FROM emergency_messages WHERE messageId = :messageId")
    suspend fun getMessage(messageId: String): EmergencyMessageEntity?

    /** First verified public key pinned (TOFU) for a given originating device ID, if any. */
    @Query(
        "SELECT senderPublicKey FROM emergency_messages " +
            "WHERE originDeviceId = :originDeviceId AND signatureVerified = 1 AND senderPublicKey IS NOT NULL " +
            "ORDER BY createdAtMs ASC LIMIT 1",
    )
    suspend fun getPinnedPublicKeyForOrigin(originDeviceId: String): String?

    @Query("SELECT * FROM copy_state WHERE messageId = :messageId")
    suspend fun getCopyState(messageId: String): CopyStateEntity?

    @Query(
        "UPDATE copy_state SET replicationRemaining = :replicationRemaining, deliveryState = :deliveryState, " +
            "updatedAtMs = :updatedAtMs WHERE messageId = :messageId",
    )
    suspend fun updateCopyState(
        messageId: String,
        replicationRemaining: Int,
        deliveryState: String,
        updatedAtMs: Long,
    )

    @Query("SELECT COUNT(*) FROM emergency_messages WHERE messageId = :messageId")
    suspend fun countMessage(messageId: String): Int

    @Query("UPDATE copy_state SET cancelled = 1, updatedAtMs = :nowMs WHERE messageId = :messageId AND cancelled = 0")
    suspend fun markCancelled(messageId: String, nowMs: Long): Int

    @Query(
        "SELECT $REPORT_COLUMNS FROM emergency_messages m " +
            "INNER JOIN copy_state c ON c.messageId = m.messageId " +
            "ORDER BY m.createdAtMs DESC",
    )
    fun observeReports(): Flow<List<ReportRow>>

    @Query(
        "SELECT $REPORT_COLUMNS FROM emergency_messages m " +
            "INNER JOIN copy_state c ON c.messageId = m.messageId " +
            "WHERE m.messageId = :messageId",
    )
    fun observeReport(messageId: String): Flow<ReportRow?>

    @Query(
        "SELECT $REPORT_COLUMNS FROM emergency_messages m " +
            "INNER JOIN copy_state c ON c.messageId = m.messageId " +
            "WHERE m.messageId = :messageId",
    )
    suspend fun getReport(messageId: String): ReportRow?

    /** Local-origin reports only (retained for local developer test tooling). */
    @Query(
        "SELECT $OUTGOING_COLUMNS FROM emergency_messages m " +
            "INNER JOIN copy_state c ON c.messageId = m.messageId " +
            "WHERE m.isLocalOrigin = 1 AND c.cancelled = 0 AND m.expiresAtMs > :nowMs " +
            "ORDER BY m.priority ASC, m.createdAtMs ASC",
    )
    suspend fun getLocalOutgoing(nowMs: Long): List<OutgoingRow>

    /**
     * Persistent store-carry-forward queue: all non-cancelled, non-expired reports (both local-origin
     * and received from peers) that still have hop budget and have not yet been explicitly confirmed
     * by an authorized responder, ordered by priority ascending then oldest first.
     */
    @Query(
        "SELECT $OUTGOING_COLUMNS FROM emergency_messages m " +
            "INNER JOIN copy_state c ON c.messageId = m.messageId " +
            "WHERE c.cancelled = 0 AND m.expiresAtMs > :nowMs AND c.hopsRemaining >= 1 " +
            "AND c.deliveryState != 'ACKNOWLEDGED_BY_RESPONDER' " +
            "ORDER BY m.priority ASC, m.createdAtMs ASC",
    )
    suspend fun getForwardingCandidates(nowMs: Long): List<OutgoingRow>

    /**
     * All non-cancelled, non-expired reports (local and peer-received) not yet confirmed at a local
     * emergency gateway or responder, prioritized by urgency then age.
     */
    @Query(
        "SELECT $OUTGOING_COLUMNS FROM emergency_messages m " +
            "INNER JOIN copy_state c ON c.messageId = m.messageId " +
            "WHERE c.cancelled = 0 AND m.expiresAtMs > :nowMs " +
            "AND c.deliveryState NOT IN ('RECEIVED_BY_GATEWAY', 'ACKNOWLEDGED_BY_RESPONDER') " +
            "ORDER BY m.priority ASC, m.createdAtMs ASC",
    )
    suspend fun getGatewayCandidates(nowMs: Long): List<OutgoingRow>

    /** Live non-expired, non-cancelled report IDs and immutable digests advertised in INVENTORY frames. */
    @Query(
        "SELECT m.messageId AS messageId, m.immutableDigest AS immutableDigest " +
            "FROM emergency_messages m INNER JOIN copy_state c ON c.messageId = m.messageId " +
            "WHERE c.cancelled = 0 AND m.expiresAtMs > :nowMs " +
            "ORDER BY m.priority ASC, m.createdAtMs ASC",
    )
    suspend fun getLiveInventory(nowMs: Long): List<InventoryRow>

    /** All stored report IDs and immutable digests (including expired/cancelled) for duplicate & conflict screening. */
    @Query("SELECT messageId AS messageId, immutableDigest AS immutableDigest FROM emergency_messages")
    suspend fun getAllDigests(): List<InventoryRow>

    /** Active reports whose expiry window has elapsed and whose copy_state is not yet EXPIRED. */
    @Query(
        "SELECT m.messageId FROM emergency_messages m INNER JOIN copy_state c ON c.messageId = m.messageId " +
            "WHERE m.expiresAtMs <= :nowMs AND c.deliveryState != 'EXPIRED'",
    )
    suspend fun getExpiredActiveIds(nowMs: Long): List<String>

    /** Removes only expired reports older than [cutoffMs] when the user runs retention cleanup. */
    @Query("DELETE FROM emergency_messages WHERE expiresAtMs <= :cutoffMs")
    suspend fun deleteExpiredBefore(cutoffMs: Long): Int

    /** Newest local developer test report. Read from Room so a process restart does not lose the resend target. */
    @Query(
        "SELECT m.messageId FROM emergency_messages m " +
            "WHERE m.isLocalOrigin = 1 AND substr(m.content, 1, 13) = 'AFTERNET_TEST' " +
            "ORDER BY m.createdAtMs DESC LIMIT 1",
    )
    suspend fun latestLocalTestMessageId(): String?

    @Query("SELECT * FROM peer_delivery WHERE messageId = :messageId AND peerId = :peerId")
    suspend fun getDelivery(messageId: String, peerId: String): PeerDeliveryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDelivery(row: PeerDeliveryEntity)

    @Query("SELECT * FROM peer_delivery WHERE messageId = :messageId ORDER BY updatedAtMs DESC, peerId ASC")
    fun observeDeliveries(messageId: String): Flow<List<PeerDeliveryEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRelayEvent(event: RelayEventEntity)

    @Query("SELECT * FROM relay_events WHERE messageId = :messageId ORDER BY createdAtMs ASC, id ASC")
    fun observeRelayEvents(messageId: String): Flow<List<RelayEventEntity>>

    @Query("SELECT * FROM relay_events WHERE messageId = :messageId ORDER BY createdAtMs ASC, id ASC")
    suspend fun getRelayEvents(messageId: String): List<RelayEventEntity>

    @Query(
        "UPDATE copy_state SET gatewayId = :gatewayId, deliveryState = :deliveryState, " +
            "updatedAtMs = :updatedAtMs WHERE messageId = :messageId",
    )
    suspend fun updateGatewayId(
        messageId: String,
        gatewayId: String,
        deliveryState: String,
        updatedAtMs: Long,
    )

    @Query(
        "UPDATE copy_state SET deliveryState = 'ACKNOWLEDGED_BY_RESPONDER', " +
            "gatewayId = COALESCE(:gatewayId, gatewayId), " +
            "responderAckBy = :responderAckBy, responderAckNote = :responderAckNote, " +
            "responderAckAtMs = :responderAckAtMs, updatedAtMs = :updatedAtMs " +
            "WHERE messageId = :messageId",
    )
    suspend fun updateResponderAck(
        messageId: String,
        gatewayId: String?,
        responderAckBy: String,
        responderAckNote: String?,
        responderAckAtMs: Long,
        updatedAtMs: Long,
    )

    @Query(
        "SELECT m.messageId FROM emergency_messages m " +
            "INNER JOIN copy_state c ON c.messageId = m.messageId " +
            "WHERE c.cancelled = 0 AND m.expiresAtMs > :nowMs " +
            "AND c.deliveryState != 'ACKNOWLEDGED_BY_RESPONDER'",
    )
    suspend fun getGatewayPendingReceiptIds(nowMs: Long): List<String>

    @Query(
        "SELECT m.messageId AS messageId, c.gatewayId AS gatewayId, " +
            "c.responderAckBy AS responderAckBy, c.responderAckNote AS responderAckNote, " +
            "c.responderAckAtMs AS responderAckAtMs " +
            "FROM emergency_messages m INNER JOIN copy_state c ON c.messageId = m.messageId " +
            "WHERE c.cancelled = 0 AND m.expiresAtMs > :nowMs " +
            "AND c.deliveryState = 'ACKNOWLEDGED_BY_RESPONDER' " +
            "AND c.gatewayId IS NOT NULL AND c.responderAckBy IS NOT NULL AND c.responderAckAtMs IS NOT NULL",
    )
    suspend fun getAcknowledgedReceipts(nowMs: Long): List<ResponderReceiptRow>
}
