package com.afternet.protocol

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/** Capabilities a device reports about itself. Self-reported, not verified by peers. */
@Serializable
data class Roles(
    val scan: Boolean,
    val advertise: Boolean,
    val gattClient: Boolean,
    val gattServer: Boolean,
)

/** HELLO body, exchanged on the CONTROL characteristic once per link. */
@Serializable
data class HelloBody(
    val type: String = "HELLO",
    val protocolVersions: List<Int>,
    val deviceId: String,
    val roles: Roles,
    /** "NONE" or "LIMITED". Describes what the OS currently allows, not a guarantee. */
    val backgroundRelay: String,
    val gateway: Boolean = false,
    val maxBodyBytes: Int = AfternetProtocol.MAX_BODY_BYTES,
    /**
     * Optional. 32 lowercase hex characters chosen at random by the sender for one link.
     * Both endpoints combine the two nonces into a shared session identifier (see docs/AFTERNET_PROTOCOL.md section 3.5).
     */
    val linkNonce: String? = null,
    /**
     * Optional capability. True when this device runs the application-level PING/PONG heartbeat.
     * Peers that do not know the field ignore it, and no PING is sent to a peer that did not set it.
     */
    val heartbeat: Boolean = false,
)

/** PING and PONG body on the CONTROL characteristic. The PONG repeats the PING nonce. */
@Serializable
data class LivenessBody(
    val type: String,
    val nonce: String,
)

@Serializable
data class Location(
    val lat: Double,
    val lon: Double,
    val accuracyM: Double? = null,
    /** Optional Unix epoch ms when the platform recorded this location fix. */
    val capturedAtMs: Long? = null,
)

/** MESSAGE body. Fields `hopsRemaining` and `replicationRemaining` are the values for this copy. */
@Serializable
data class EmergencyBody(
    val type: String = "MESSAGE",
    val protocolVersion: Int,
    val messageId: String,
    val originDeviceId: String,
    val createdAtMs: Long,
    val expiresAtMs: Long,
    val category: String,
    val priority: Int,
    val content: String,
    val location: Location? = null,
    /** Optional positive estimate of people affected by the incident. */
    val affectedPeople: Int? = null,
    val hopsRemaining: Int,
    val replicationRemaining: Int,
    /** Optional X.509 SPKI ECDSA P-256 public key (Base64) of the originating app install. */
    val senderPublicKey: String? = null,
    /** Optional SHA256withECDSA signature (Base64 DER) over [MessagePolicy.immutableDigest]. */
    val signature: String? = null,
)

/**
 * End-to-end confirmation receipt propagated back over BLE from a carrier phone after a responder
 * acknowledges a report at a local emergency gateway.
 */
@Serializable
data class ReceiptBody(
    val type: String = "RECEIPT",
    val messageId: String,
    val deliveryState: String,
    val gatewayId: String,
    val responderName: String,
    val note: String? = null,
    val acknowledgedAtMs: Long,
)

/**
 * INVENTORY body: message IDs the sender currently holds and has not expired.
 * Paginated at [AfternetProtocol.MAX_INVENTORY_IDS] IDs per chunk. Optional [digests] maps messageId to a
 * compact lowercase hex prefix of its immutable digest for early conflict detection (ADR 0002).
 */
@Serializable
data class InventoryBody(
    val type: String = "INVENTORY",
    val messageIds: List<String>,
    val chunkIndex: Int = 0,
    val chunkCount: Int = 1,
    val digests: Map<String, String>? = null,
)

/**
 * Explicit request for missing message IDs identified after comparing peer inventories (ADR 0002).
 * Sent on [FrameKind.INVENTORY] over the CONTROL characteristic.
 */
@Serializable
data class InventoryRequestBody(
    val type: String = "INVENTORY_REQUEST",
    val messageIds: List<String>,
)

/** ACK body. Sent only after the receiver has committed the message to local storage. */
@Serializable
data class AckBody(
    val type: String = "ACK",
    val messageId: String,
    /** "STORED" or "DUPLICATE_STORED". */
    val status: String,
)

/** NACK body. Sent when a message or HELLO is refused. */
@Serializable
data class NackBody(
    val type: String = "NACK",
    val messageId: String? = null,
    val reason: String,
)

/**
 * JSON codec for bodies. Decoding is strict about UTF-8 and reports every failure as a
 * [ProtocolException], so callers handle one exception type.
 */
object WireCodec {
    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = true // forward compatibility: newer minor fields are ignored
    }

    fun <T> encode(serializer: SerializationStrategy<T>, value: T): ByteArray =
        json.encodeToString(serializer, value).toByteArray(Charsets.UTF_8)

    fun <T> decode(deserializer: DeserializationStrategy<T>, body: ByteArray): T = try {
        json.decodeFromString(deserializer, strictUtf8(body))
    } catch (e: IllegalArgumentException) {
        throw ProtocolException("body schema invalid: ${e.message}")
    }

    /** Reads the "type" discriminator before choosing which body class to decode into. */
    fun typeOf(body: ByteArray): String = try {
        json.parseToJsonElement(strictUtf8(body)).jsonObject["type"]?.jsonPrimitive?.content
            ?: throw ProtocolException("body has no type field")
    } catch (e: IllegalArgumentException) {
        throw ProtocolException("body is not a JSON object: ${e.message}")
    }

    private fun strictUtf8(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: CharacterCodingException) {
        throw ProtocolException("body is not valid UTF-8")
    }
}
