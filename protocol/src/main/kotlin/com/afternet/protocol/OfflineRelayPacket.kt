package com.afternet.protocol

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Compact air-gapped transport encoding (`AFTERNET:V1:...` / `AFTERNET:ACK:...`) for sharing
 * signed SOS payloads or responder confirmations across QR codes, SMS, paper printouts, or USB drives
 * without Bluetooth, Wi-Fi, or internet.
 */
object OfflineRelayPacket {
    const val MESSAGE_PREFIX = "AFTERNET:V1:"
    const val RECEIPT_PREFIX = "AFTERNET:ACK:"
    const val MAX_PACKET_CHARS = 24_000
    const val MAX_DECOMPRESSED_BYTES = AfternetProtocol.MAX_BODY_BYTES

    enum class PacketKind {
        MESSAGE,
        RECEIPT,
    }

    /** Returns the packet kind matching the trimmed header prefix, or null if unrecognized. */
    fun detectKind(packet: String): PacketKind? {
        val cleaned = packet.trim()
        return when {
            cleaned.startsWith(MESSAGE_PREFIX) -> PacketKind.MESSAGE
            cleaned.startsWith(RECEIPT_PREFIX) -> PacketKind.RECEIPT
            else -> null
        }
    }

    /** Compresses and Base64Url-encodes an [EmergencyBody] into an `AFTERNET:V1:` relay packet. */
    fun encodeMessage(body: EmergencyBody): String {
        val jsonBytes = WireCodec.encode(EmergencyBody.serializer(), body)
        return MESSAGE_PREFIX + compressAndEncode(jsonBytes)
    }

    /** Decodes and inflates an `AFTERNET:V1:` packet with strict decompressed size bounds. */
    fun decodeMessage(packet: String): EmergencyBody {
        val raw = decodePayload(packet, MESSAGE_PREFIX)
        return WireCodec.decode(EmergencyBody.serializer(), raw)
    }

    /** Compresses and Base64Url-encodes a [ReceiptBody] into an `AFTERNET:ACK:` relay packet. */
    fun encodeReceipt(body: ReceiptBody): String {
        val jsonBytes = WireCodec.encode(ReceiptBody.serializer(), body)
        return RECEIPT_PREFIX + compressAndEncode(jsonBytes)
    }

    /** Decodes and inflates an `AFTERNET:ACK:` receipt packet cleanly. */
    fun decodeReceipt(packet: String): ReceiptBody {
        val raw = decodePayload(packet, RECEIPT_PREFIX)
        return WireCodec.decode(ReceiptBody.serializer(), raw)
    }

    private fun compressAndEncode(raw: ByteArray): String {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        val baos = ByteArrayOutputStream(raw.size)
        try {
            deflater.setInput(raw)
            deflater.finish()
            val buf = ByteArray(1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n > 0) baos.write(buf, 0, n)
            }
        } finally {
            deflater.end()
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(baos.toByteArray())
    }

    private fun decodePayload(packet: String, prefix: String): ByteArray {
        val cleaned = packet.trim()
        if (!cleaned.startsWith(prefix)) {
            throw ProtocolException("Relay packet must start with $prefix")
        }
        if (cleaned.length > MAX_PACKET_CHARS) {
            throw ProtocolException("Relay packet exceeds max length ($MAX_PACKET_CHARS chars)")
        }
        val b64 = cleaned.removePrefix(prefix).trim()
        if (b64.isEmpty()) {
            throw ProtocolException("Relay packet payload is empty")
        }
        val compressed = try {
            Base64.getUrlDecoder().decode(b64)
        } catch (e: IllegalArgumentException) {
            throw ProtocolException("Invalid Base64Url payload: ${e.message}")
        }
        val inflater = Inflater()
        val out = ByteArrayOutputStream(minOf(compressed.size * 2, MAX_DECOMPRESSED_BYTES))
        try {
            inflater.setInput(compressed)
            val buf = ByteArray(1024)
            var total = 0
            while (!inflater.finished()) {
                val n = try {
                    inflater.inflate(buf)
                } catch (e: DataFormatException) {
                    throw ProtocolException("Corrupt zlib stream: ${e.message}")
                }
                if (n == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) {
                        throw ProtocolException("Truncated zlib relay payload")
                    }
                    break
                }
                total += n
                if (total > MAX_DECOMPRESSED_BYTES) {
                    throw ProtocolException("Decompressed payload exceeds $MAX_DECOMPRESSED_BYTES bytes")
                }
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        } finally {
            inflater.end()
        }
    }
}
