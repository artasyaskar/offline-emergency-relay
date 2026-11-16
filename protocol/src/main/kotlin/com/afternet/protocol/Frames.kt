package com.afternet.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Frame kinds. Each GATT characteristic only carries the kinds listed in docs/AFTERNET_PROTOCOL.md. */
enum class FrameKind(val code: Int) {
    HELLO(0x01),
    MESSAGE(0x02),
    ACK_NACK(0x03),
    INVENTORY(0x04),
    /** Liveness probe. Only sent when both HELLOs declared the heartbeat capability. */
    PING(0x05),
    /** Liveness reply carrying the PING nonce. */
    PONG(0x06);

    companion object {
        fun fromCode(code: Int): FrameKind? = entries.firstOrNull { it.code == code }
    }
}

/** Raised for any malformed wire data. Callers should drop the data and never crash. */
open class ProtocolException(message: String) : Exception(message)

/** Raised when a reassembled envelope fails its SHA-256 check. */
class IntegrityException(message: String) : ProtocolException(message)

/**
 * One GATT write or notification payload.
 *
 * Header layout, all multi-byte fields big-endian:
 *   offset 0: kind (u8)
 *   offset 1: transferId (u8), chosen by the sender, unique among its in-flight transfers of that kind
 *   offset 2: index (u16), 0-based fragment position
 *   offset 4: count (u16), total fragments in the transfer, at least 1
 *   offset 6: payload bytes
 */
class Frame(
    val kind: FrameKind,
    val transferId: Int,
    val index: Int,
    val count: Int,
    val payload: ByteArray,
) {
    init {
        require(transferId in 0..255) { "transferId out of range" }
        require(count in 1..AfternetProtocol.MAX_FRAGMENTS) { "count out of range" }
        require(index in 0 until count) { "index out of range" }
    }

    fun encode(): ByteArray {
        val buffer = ByteBuffer.allocate(AfternetProtocol.FRAME_HEADER_BYTES + payload.size)
            .order(ByteOrder.BIG_ENDIAN)
        buffer.put(kind.code.toByte())
        buffer.put(transferId.toByte())
        buffer.putShort(index.toShort())
        buffer.putShort(count.toShort())
        buffer.put(payload)
        return buffer.array()
    }

    companion object {
        fun decode(bytes: ByteArray): Frame {
            if (bytes.size < AfternetProtocol.FRAME_HEADER_BYTES) {
                throw ProtocolException("frame shorter than header")
            }
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            val kind = FrameKind.fromCode(buffer.get().toInt() and 0xFF)
                ?: throw ProtocolException("unknown frame kind")
            val transferId = buffer.get().toInt() and 0xFF
            val index = buffer.short.toInt() and 0xFFFF
            val count = buffer.short.toInt() and 0xFFFF
            if (count == 0 || index >= count) {
                throw ProtocolException("invalid fragment index or count")
            }
            val payload = bytes.copyOfRange(AfternetProtocol.FRAME_HEADER_BYTES, bytes.size)
            return Frame(kind, transferId, index, count, payload)
        }
    }
}

/** Splits an envelope into frames that fit inside one ATT write for the negotiated MTU. */
object Fragmenter {
    fun payloadCapacity(attMtu: Int): Int {
        val capacity = attMtu - AfternetProtocol.ATT_OVERHEAD - AfternetProtocol.FRAME_HEADER_BYTES
        if (capacity <= 0) throw ProtocolException("ATT MTU $attMtu leaves no payload room")
        return capacity
    }

    fun split(kind: FrameKind, transferId: Int, envelope: ByteArray, attMtu: Int): List<Frame> {
        val capacity = payloadCapacity(attMtu)
        val count = maxOf(1, (envelope.size + capacity - 1) / capacity)
        if (count > AfternetProtocol.MAX_FRAGMENTS) throw ProtocolException("envelope needs too many fragments")
        return List(count) { index ->
            val from = index * capacity
            val to = minOf(envelope.size, from + capacity)
            Frame(kind, transferId, index, count, envelope.copyOfRange(from, to))
        }
    }
}

/**
 * Rebuilds envelopes from fragments arriving on one link.
 * Feed every frame to [accept]; it returns the full envelope when the last fragment arrives.
 */
class Reassembler(private val clockMs: () -> Long = System::currentTimeMillis) {
    private class Pending(val count: Int, val parts: Array<ByteArray?>, var lastSeenMs: Long)

    private val pending = HashMap<Pair<FrameKind, Int>, Pending>()

    fun accept(frame: Frame): ByteArray? {
        expire()
        val key = frame.kind to frame.transferId
        var entry = pending[key]
        if (entry != null && entry.count != frame.count) {
            // Same transfer ID with a different shape means a new transfer. Restart it.
            pending.remove(key)
            entry = null
        }
        if (entry == null) {
            entry = Pending(frame.count, arrayOfNulls(frame.count), clockMs())
            pending[key] = entry
        }
        entry.lastSeenMs = clockMs()

        val existing = entry.parts[frame.index]
        if (existing != null) {
            if (existing.contentEquals(frame.payload)) return null // harmless retransmission
            pending.remove(key)            // conflicting fragment: discard the whole transfer
            return accept(frame)
        }
        entry.parts[frame.index] = frame.payload

        if (entry.parts.any { it == null }) return null
        pending.remove(key)
        val total = entry.parts.sumOf { it!!.size }
        val envelope = ByteArray(total)
        var offset = 0
        for (part in entry.parts) {
            part!!.copyInto(envelope, offset)
            offset += part.size
        }
        return envelope
    }

    /** Drops transfers that have been silent for longer than the reassembly timeout. */
    fun expire() {
        val now = clockMs()
        pending.entries.removeAll { now - it.value.lastSeenMs > AfternetProtocol.REASSEMBLY_TIMEOUT_MS }
    }

    fun clear() = pending.clear()
}
