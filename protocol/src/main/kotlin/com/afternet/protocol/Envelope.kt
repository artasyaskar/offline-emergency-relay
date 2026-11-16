package com.afternet.protocol

import java.security.MessageDigest

/**
 * Every reassembled payload is an envelope: SHA-256(body) (32 bytes) followed by the body bytes.
 * The body is UTF-8 JSON. The digest guards against corruption, not against forgery.
 */
object Envelope {
    fun seal(body: ByteArray): ByteArray {
        if (body.size > AfternetProtocol.MAX_BODY_BYTES) throw ProtocolException("body exceeds MAX_BODY_BYTES")
        return digest(body) + body
    }

    fun open(envelope: ByteArray): ByteArray {
        if (envelope.size < AfternetProtocol.DIGEST_BYTES) throw ProtocolException("envelope shorter than digest")
        val body = envelope.copyOfRange(AfternetProtocol.DIGEST_BYTES, envelope.size)
        if (body.size > AfternetProtocol.MAX_BODY_BYTES) throw ProtocolException("body exceeds MAX_BODY_BYTES")
        val expected = envelope.copyOfRange(0, AfternetProtocol.DIGEST_BYTES)
        if (!MessageDigest.isEqual(expected, digest(body))) throw IntegrityException("SHA-256 mismatch")
        return body
    }

    fun digest(body: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(body)
}
