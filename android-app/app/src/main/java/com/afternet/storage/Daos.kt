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
    /** Number of peers whose latest delivery record is STORED_BY_PEER. Only meaningful for local reports. */
    val peerStoredCount: Int = 0,
    /** The most recently updated per-peer delivery state for this report, or null if it was never sent. */
    val latestPeerState: String? = null,
    /** Timestamp of the most recent per-peer delivery update, or null if never attempted. */
    val latestPeerUpdatedAtMs: Long? = null,
)

/** A locally created report with the fields needed to build its wire MESSAGE. */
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
    val hopsRemaining: Int,
    val replicationRemaining: Int,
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
    (SELECT pd.updatedAtMs FROM peer_delivery pd WHERE pd.messageId = m.messageId ORDER BY pd.updatedAtMs DESC LIMIT 1) AS latestPeerUpdatedAtMs
"""

@Dao
interface ReportDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMessage(message: EmergencyMessageEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCopyState(state: CopyStateEntity)

    @Query("SELECT * FROM emergency_messages WHERE messageId = :messageId")
    suspend fun getMessage(messageId: String): EmergencyMessageEntity?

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

    @Query(
        "SELECT m.messageId AS messageId, m.originDeviceId AS originDeviceId, m.createdAtMs AS createdAtMs, " +
            "m.expiresAtMs AS expiresAtMs, m.category AS category, m.priority AS priority, m.content AS content, " +
            "m.latitude AS latitude, m.longitude AS longitude, m.locationAccuracyM AS locationAccuracyM, " +
            "m.locationCapturedAtMs AS locationCapturedAtMs, m.affectedPeople AS affectedPeople, " +
            "m.protocolVersion AS protocolVersion, c.hopsRemaining AS hopsRemaining, " +
            "c.replicationRemaining AS replicationRemaining " +
            "FROM emergency_messages m INNER JOIN copy_state c ON c.messageId = m.messageId " +
            "WHERE m.isLocalOrigin = 1 AND c.cancelled = 0 AND m.expiresAtMs > :nowMs " +
            "ORDER BY m.priority ASC, m.createdAtMs ASC",
    )
    suspend fun getLocalOutgoing(nowMs: Long): List<OutgoingRow>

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
}
