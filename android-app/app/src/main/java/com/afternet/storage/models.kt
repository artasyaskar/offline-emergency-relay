package com.afternet.storage

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/**
 * One canonical emergency report per message ID. Written once; never updated after insert.
 * Field meaning follows docs/AFTERNET_PROTOCOL.md section 6.2.
 *
 * The primary key is the protocol messageId. A second insert with the same ID is never a new record.
 */
@Entity(tableName = "emergency_messages")
data class EmergencyMessageEntity(
    @PrimaryKey val messageId: String,
    val originDeviceId: String,
    /** Original creation time from the origin. Copies never change it. */
    val createdAtMs: Long,
    val expiresAtMs: Long,
    val category: String,
    val priority: Int,
    val content: String,
    val latitude: Double?,
    val longitude: Double?,
    val locationAccuracyM: Double?,
    val locationCapturedAtMs: Long? = null,
    val affectedPeople: Int? = null,
    val protocolVersion: Int,
    /** True when this phone created the report. */
    val isLocalOrigin: Boolean,
    /** Digest over the immutable fields (protocol section 7.3). Used to tell a true duplicate from a conflicting ID. */
    val immutableDigest: String? = null,
    /** Peer that delivered this copy. Null for reports created on this phone. */
    val receivedFromPeerId: String? = null,
    /** Connection session that delivered this copy. */
    val receivedSessionId: String? = null,
    /** When this phone committed the copy. Null for reports created on this phone. */
    val receivedAtMs: Long? = null,
)

/**
 * Relay state for one report on this phone. Changed only through ReportRepository.
 * deliveryState holds a DeliveryState name. A new local report is SAVED_LOCALLY.
 */
@Entity(
    tableName = "copy_state",
    foreignKeys = [
        ForeignKey(
            entity = EmergencyMessageEntity::class,
            parentColumns = ["messageId"],
            childColumns = ["messageId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class CopyStateEntity(
    @PrimaryKey val messageId: String,
    val hopsRemaining: Int,
    val replicationRemaining: Int,
    val deliveryState: String,
    /** True when the user cancelled the report on this phone. A cancelled report is never forwarded. */
    val cancelled: Boolean,
    val updatedAtMs: Long,
)

/**
 * Sender-side state of one report toward one peer. This is not the report's state; the report itself is
 * never changed by delivery. STORED_BY_PEER is set only after a valid ACK for the same message ID
 * and the same connection session.
 */
@Entity(
    tableName = "peer_delivery",
    primaryKeys = ["messageId", "peerId"],
    foreignKeys = [
        ForeignKey(
            entity = EmergencyMessageEntity::class,
            parentColumns = ["messageId"],
            childColumns = ["messageId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class PeerDeliveryEntity(
    val messageId: String,
    val peerId: String,
    /** A [PeerDeliveryState] name. */
    val state: String,
    /** Send attempts made toward this peer. */
    val attempts: Int,
    /** Session the last transfer was sent on. An ACK counts only if its session matches. */
    val lastSessionId: String?,
    val lastError: String?,
    val updatedAtMs: Long,
)

/** Sender-side states toward one peer. */
enum class PeerDeliveryState {
    QUEUED_FOR_TRANSFER,
    SENDING,
    AWAITING_STORED_ACK,
    STORED_BY_PEER,
    FAILED,
}
