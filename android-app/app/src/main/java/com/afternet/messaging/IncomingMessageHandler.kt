package com.afternet.messaging

import android.util.Log
import com.afternet.protocol.AckBody
import com.afternet.protocol.EmergencyBody
import com.afternet.protocol.FrameKind
import com.afternet.protocol.MessagePolicy
import com.afternet.protocol.NackBody
import com.afternet.protocol.NackReason
import com.afternet.protocol.ProtocolException
import com.afternet.protocol.WireCodec
import com.afternet.storage.ReportRepository
import com.afternet.transport.InboundBody
import com.afternet.transport.TransportManager

/** Test hook. Set by the debug diagnostics screen or automated tests only. Drops the next STORED ACK after commit. */
object MessagingFaults {
    @Volatile
    var dropNextStoredAck: Boolean = false

    internal fun consumeDropStoredAck(): Boolean {
        if (!dropNextStoredAck) return false
        dropNextStoredAck = false
        return true
    }
}

/**
 * Receiver side of a MESSAGE frame.
 *
 * Order: decode, validate, persist in one transaction, and only after the commit send the ACK.
 * If validation fails, the transaction fails or the commit cannot be confirmed, no ACK_STORED is sent.
 */
class IncomingMessageHandler(
    private val repository: ReportRepository,
    private val transports: TransportManager,
    private val clock: () -> Long = System::currentTimeMillis,
    /**
     * Invoked after a new message commits and its ACK is dispatched, allowing onward relay to OTHER peers.
     * Receives `(messageId, receivedFromPeerId)`.
     */
    private val onMessagePersisted: ((messageId: String, fromPeerId: String) -> Unit)? = null,
    private val onEmergencyStored: ((body: EmergencyBody, fromPeerId: String) -> Unit)? = null,
) {
    companion object {
        private const val TAG = "AfternetIncoming"
    }

    suspend fun handle(inbound: InboundBody) {
        val peerId = inbound.peerId
        val body: EmergencyBody = try {
            WireCodec.decode(EmergencyBody.serializer(), inbound.body)
        } catch (e: ProtocolException) {
            Log.w(TAG, "MESSAGE from ${peerId.take(8)} rejected: ${e.message}")
            sendNack(peerId, null, NackReason.INVALID_SCHEMA)
            return
        }

        val rejected = MessagePolicy.validate(body, clock())
        if (rejected != null) {
            Log.i(TAG, "MESSAGE ${body.messageId} from ${peerId.take(8)} rejected: ${rejected.name}; no ACK STORED")
            sendNack(peerId, body.messageId, rejected)
            return
        }

        val session = transports.establishedLinkFor(peerId)?.sessionId
        val outcome = try {
            repository.persistIncoming(body, peerId, session)
        } catch (e: Exception) {
            // The transaction rolled back. Nothing is stored, so nothing may be acknowledged.
            Log.e(TAG, "Persistence failed for ${body.messageId}; rolled back, no ACK STORED", e)
            sendNack(peerId, body.messageId, NackReason.STORAGE_FAILED)
            return
        }

        when (outcome) {
            is ReportRepository.PersistOutcome.Stored -> {
                Log.i(TAG, "PERSISTED ${body.messageId} from ${peerId.take(8)} session=${session ?: "none"}")
                sendAck(peerId, body.messageId, "STORED")
                onEmergencyStored?.invoke(body, peerId)
                onMessagePersisted?.invoke(body.messageId, peerId)
            }
            is ReportRepository.PersistOutcome.Duplicate -> {
                Log.i(TAG, "DUPLICATE ${body.messageId} from ${peerId.take(8)}: already stored, no new record")
                sendAck(peerId, body.messageId, "DUPLICATE_STORED")
            }
            is ReportRepository.PersistOutcome.Conflict -> {
                Log.w(TAG, "CONFLICT ${body.messageId} from ${peerId.take(8)}: same ID, different content; not merged")
                sendNack(peerId, body.messageId, NackReason.CONFLICTING_DUPLICATE)
            }
            is ReportRepository.PersistOutcome.KeyMismatch -> {
                Log.w(TAG, "KEY_MISMATCH ${body.messageId} from ${peerId.take(8)}: TOFU pinned key mismatch or stripped signature")
                sendNack(peerId, body.messageId, NackReason.INVALID_SIGNATURE)
            }
        }
    }

    private suspend fun sendAck(peerId: String, messageId: String, status: String) {
        if (MessagingFaults.consumeDropStoredAck()) {
            Log.w(TAG, "TEST: ACK $status for $messageId dropped on purpose (report is already committed)")
            return
        }
        val bytes = WireCodec.encode(AckBody.serializer(), AckBody(messageId = messageId, status = status))
        val ok = transports.send(peerId, FrameKind.ACK_NACK, bytes)
        Log.i(TAG, "ACK $status for $messageId sent to ${peerId.take(8)} ok=$ok")
    }

    private suspend fun sendNack(peerId: String, messageId: String?, reason: NackReason) {
        val bytes = WireCodec.encode(
            NackBody.serializer(),
            NackBody(messageId = messageId, reason = reason.name),
        )
        val ok = transports.send(peerId, FrameKind.ACK_NACK, bytes)
        Log.i(TAG, "NACK ${reason.name} for ${messageId ?: "-"} sent to ${peerId.take(8)} ok=$ok")
    }
}
