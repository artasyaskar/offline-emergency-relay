package com.afternet.messaging

import android.util.Log
import com.afternet.protocol.AckBody
import com.afternet.protocol.AfternetProtocol
import com.afternet.protocol.EmergencyBody
import com.afternet.protocol.FrameKind
import com.afternet.protocol.Location
import com.afternet.protocol.NackBody
import com.afternet.protocol.NackReason
import com.afternet.protocol.WireCodec
import com.afternet.storage.OutgoingRow
import com.afternet.storage.PeerDeliveryEntity
import com.afternet.storage.PeerDeliveryState
import com.afternet.storage.ReportRepository
import com.afternet.transport.LinkState
import com.afternet.transport.TransportManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Sender side. Moves this phone's own reports to connected peers and records what each peer stored.
 *
 * Rules:
 * - A peer is marked STORED_BY_PEER only after an ACK STORED or DUPLICATE_STORED for the exact messageId
 *   on the same connection session that carried the transfer.
 * - Writing the fragments is not an acknowledgement. AWAITING_STORED_ACK means the write finished.
 * - Each transfer waits up to ACK_TIMEOUT_MS. Up to MAX_SEND_ATTEMPTS per session. Then FAILED for that session.
 * - The report itself is never changed by delivery.
 *
 * Every state change runs under one mutex, so an ACK cannot be processed before the transfer that it acknowledges
 * has recorded AWAITING_STORED_ACK.
 */
class OutgoingDelivery(
    private val repository: ReportRepository,
    private val transports: TransportManager,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    companion object {
        private const val TAG = "AfternetDelivery"
    }

    private val mutex = Mutex()
    private val ackTimers = ConcurrentHashMap<String, Job>()


    /** Called whenever a link to [peerId] is ESTABLISHED. Sends whatever that peer still needs. */
    fun onPeerEstablished(peerId: String) {
        scope.launch { pumpPeer(peerId) }
    }

    /** Sends every eligible local report to every peer with an ESTABLISHED link. */
    suspend fun pumpAll() {
        for (peerId in establishedPeers()) pumpPeer(peerId)
    }

    /**
     * Test and manual retry. Sends [messageId] again to each established peer, even if it was already stored.
     * The receiver must answer DUPLICATE_STORED and keep a single record.
     */
    suspend fun resend(messageId: String) {
        for (peerId in establishedPeers()) {
            val link = transports.establishedLinkFor(peerId) ?: continue
            val row = repository.outgoingCandidates(clock()).firstOrNull { it.messageId == messageId } ?: return
            mutex.withLock { sendOne(row, peerId, link.sessionId, attempts = 1) }
        }
    }

    /** A control frame from a peer: ACK or NACK, decided by the "type" field. */
    suspend fun onControl(peerId: String, body: ByteArray) {
        when (WireCodec.typeOf(body)) {
            "ACK" -> onAck(WireCodec.decode(AckBody.serializer(), body), peerId)
            "NACK" -> onNack(WireCodec.decode(NackBody.serializer(), body), peerId)
            else -> Log.w(TAG, "Unknown control type from ${peerId.take(8)}")
        }
    }

    private fun establishedPeers(): List<String> =
        transports.allLinks().filter { it.state == LinkState.ESTABLISHED }.mapNotNull { it.remoteDeviceId }.distinct()

    suspend fun pumpPeer(peerId: String) = mutex.withLock {
        val link = transports.establishedLinkFor(peerId) ?: return@withLock
        val session = link.sessionId
        for (row in repository.outgoingCandidates(clock())) {
            val current = repository.getDelivery(row.messageId, peerId)
            if (!shouldSend(current, session)) continue
            val attempts = if (current != null && current.lastSessionId == session) current.attempts + 1 else 1
            sendOne(row, peerId, session, attempts)
        }
    }

    private fun shouldSend(current: PeerDeliveryEntity?, session: String?): Boolean {
        if (current == null) return true
        val sameSession = current.lastSessionId == session
        return when (current.state) {
            PeerDeliveryState.STORED_BY_PEER.name -> false
            PeerDeliveryState.AWAITING_STORED_ACK.name -> !sameSession
            PeerDeliveryState.FAILED.name -> !sameSession
            else -> true // QUEUED_FOR_TRANSFER, SENDING (interrupted), or unknown
        }
    }

    /** Caller holds [mutex]. */
    private suspend fun sendOne(row: OutgoingRow, peerId: String, session: String?, attempts: Int) {
        save(row.messageId, peerId, PeerDeliveryState.SENDING, attempts, session, null)
        val body = row.toWire()
        val ok = transports.send(peerId, FrameKind.MESSAGE, WireCodec.encode(EmergencyBody.serializer(), body))
        if (!ok) {
            save(row.messageId, peerId, PeerDeliveryState.QUEUED_FOR_TRANSFER, attempts, session, "fragment write failed")
            Log.w(TAG, "Transfer of ${row.messageId} to ${peerId.take(8)} failed while writing; queued")
            return
        }
        save(row.messageId, peerId, PeerDeliveryState.AWAITING_STORED_ACK, attempts, session, null)
        Log.i(TAG, "SENT ${row.messageId} to ${peerId.take(8)} session=${session ?: "none"} attempt=$attempts; awaiting ACK")
        armAckTimer(row.messageId, peerId, session, attempts)
    }

    private fun armAckTimer(messageId: String, peerId: String, session: String?, attempts: Int) {
        val key = "$messageId|$peerId"
        ackTimers.remove(key)?.cancel()
        ackTimers[key] = scope.launch {
            delay(AfternetProtocol.ACK_TIMEOUT_MS)
            onAckTimeout(messageId, peerId, session, attempts)
        }
    }

    private suspend fun onAckTimeout(messageId: String, peerId: String, session: String?, attempts: Int) {
        var retryAfterMs: Long? = null
        mutex.withLock {
            val current = repository.getDelivery(messageId, peerId) ?: return
            if (current.state != PeerDeliveryState.AWAITING_STORED_ACK.name ||
                current.lastSessionId != session || current.attempts != attempts
            ) {
                return // an ACK or a newer transfer already changed this row
            }
            if (attempts >= AfternetProtocol.MAX_SEND_ATTEMPTS) {
                save(messageId, peerId, PeerDeliveryState.FAILED, attempts, session, "no STORED ACK after $attempts attempts on this session")
                Log.w(TAG, "FAILED $messageId to ${peerId.take(8)}: no ACK after $attempts attempts")
            } else {
                save(messageId, peerId, PeerDeliveryState.QUEUED_FOR_TRANSFER, attempts, session, "no ACK within ${AfternetProtocol.ACK_TIMEOUT_MS} ms")
                retryAfterMs = AfternetProtocol.RETRY_BACKOFF_MS.getOrElse(attempts - 1) { AfternetProtocol.RETRY_BACKOFF_MS.last() }
                Log.w(TAG, "No ACK for $messageId from ${peerId.take(8)}; retry in ${retryAfterMs} ms")
            }
        }
        retryAfterMs?.let { backoff ->
            scope.launch {
                delay(backoff)
                pumpPeer(peerId)
            }
        }
    }

    private suspend fun onAck(ack: AckBody, peerId: String) = mutex.withLock {
        val session = transports.establishedLinkFor(peerId)?.sessionId
        val row = repository.getDelivery(ack.messageId, peerId)
        if (row == null) {
            Log.w(TAG, "ACK ${ack.status} for unknown ${ack.messageId} from ${peerId.take(8)}; ignored")
            return@withLock
        }
        if (row.lastSessionId != session) {
            Log.w(TAG, "ACK ${ack.status} for ${ack.messageId} arrived on session ${session ?: "none"}, transfer was on ${row.lastSessionId ?: "none"}; ignored")
            return@withLock
        }
        when (ack.status) {
            "STORED", "DUPLICATE_STORED" -> {
                if (row.state == PeerDeliveryState.STORED_BY_PEER.name) return@withLock
                cancelAckTimer(ack.messageId, peerId)
                save(ack.messageId, peerId, PeerDeliveryState.STORED_BY_PEER, row.attempts, session, null)
                Log.i(TAG, "STORED_BY_PEER ${ack.messageId} by ${peerId.take(8)} (${ack.status}) session=${session ?: "none"}")
            }
            else -> Log.w(TAG, "Unknown ACK status ${ack.status} for ${ack.messageId}")
        }
    }

    private suspend fun onNack(nack: NackBody, peerId: String) = mutex.withLock {
        val messageId = nack.messageId ?: return@withLock
        val row = repository.getDelivery(messageId, peerId) ?: return@withLock
        if (row.state == PeerDeliveryState.STORED_BY_PEER.name) {
            // A copy that the peer already stored stays stored. A NACK for the same ID, such as CONFLICTING_DUPLICATE
            // for a different version, must not downgrade the original delivery record.
            Log.w(TAG, "NACK ${nack.reason} for $messageId from ${peerId.take(8)} ignored: already STORED_BY_PEER")
            return@withLock
        }
        val session = transports.establishedLinkFor(peerId)?.sessionId
        cancelAckTimer(messageId, peerId)
        // STORAGE_FAILED may succeed on a later attempt. Everything else will fail the same way again.
        val retryable = nack.reason == NackReason.STORAGE_FAILED.name
        val state = if (retryable) PeerDeliveryState.QUEUED_FOR_TRANSFER else PeerDeliveryState.FAILED
        save(messageId, peerId, state, row.attempts, session, "peer refused: ${nack.reason}")
        Log.w(TAG, "NACK ${nack.reason} for $messageId from ${peerId.take(8)} -> $state")
    }

    private suspend fun save(
        messageId: String,
        peerId: String,
        state: PeerDeliveryState,
        attempts: Int,
        session: String?,
        error: String?,
    ) {
        repository.saveDelivery(
            PeerDeliveryEntity(
                messageId = messageId,
                peerId = peerId,
                state = state.name,
                attempts = attempts,
                lastSessionId = session,
                lastError = error,
                updatedAtMs = clock(),
            ),
        )
    }

    private fun cancelAckTimer(messageId: String, peerId: String) {
        ackTimers.remove("$messageId|$peerId")?.cancel()
    }

    private fun OutgoingRow.toWire(): EmergencyBody = EmergencyBody(
        protocolVersion = protocolVersion,
        messageId = messageId,
        originDeviceId = originDeviceId,
        createdAtMs = createdAtMs,
        expiresAtMs = expiresAtMs,
        category = category,
        priority = priority,
        content = content,
        location = if (latitude != null && longitude != null) {
            Location(
                lat = latitude,
                lon = longitude,
                accuracyM = locationAccuracyM,
                capturedAtMs = locationCapturedAtMs,
            )
        } else {
            null
        },
        affectedPeople = affectedPeople,
        hopsRemaining = hopsRemaining,
        replicationRemaining = replicationRemaining,
    )
}
