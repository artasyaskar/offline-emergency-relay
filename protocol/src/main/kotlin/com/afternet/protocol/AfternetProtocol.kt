package com.afternet.protocol

/**
 * Protocol constants. This file is the Kotlin source of truth for the values in
 * docs/AFTERNET_PROTOCOL.md. Any change here is a protocol change and needs a version review.
 */
object AfternetProtocol {
    /** Protocol version implemented by this build. */
    const val VERSION: Int = 1

    /** Versions this implementation can speak. Negotiation selects the highest common value. */
    val SUPPORTED_VERSIONS: List<Int> = listOf(VERSION)

    // Custom 128-bit UUIDs. Vendor-specific UUIDs do not require Bluetooth SIG registration.
    const val SERVICE_UUID = "a1f70e00-7a0b-4c6e-9b00-000000000001"
    const val CHARACTERISTIC_DEVICE_INFO = "a1f70e01-7a0b-4c6e-9b00-000000000001"
    const val CHARACTERISTIC_MESSAGE_RX = "a1f70e02-7a0b-4c6e-9b00-000000000001"
    const val CHARACTERISTIC_MESSAGE_TX = "a1f70e03-7a0b-4c6e-9b00-000000000001"
    const val CHARACTERISTIC_CONTROL = "a1f70e04-7a0b-4c6e-9b00-000000000001"

    /** Standard Client Characteristic Configuration descriptor (enables notifications). */
    const val CLIENT_CONFIG_DESCRIPTOR = "00002902-0000-1000-8000-00805f9b34fb"

    /** Minimum ATT MTU every implementation must support. */
    const val ATT_MIN_MTU: Int = 23

    /** Bytes the ATT layer reserves in every write or notification. */
    const val ATT_OVERHEAD: Int = 3

    /** Frame header size: kind(1) + transferId(1) + index(2) + count(2). */
    const val FRAME_HEADER_BYTES: Int = 6

    /** Maximum fragments per transfer (uint16 count field). */
    const val MAX_FRAGMENTS: Int = 0xFFFF

    /** SHA-256 digest length prefixed to every envelope. */
    const val DIGEST_BYTES: Int = 32

    /** Upper bound for a message body or inventory body, in bytes. */
    const val MAX_BODY_BYTES: Int = 16 * 1024

    /** Incomplete transfers are discarded after this much silence. */
    const val REASSEMBLY_TIMEOUT_MS: Long = 10_000L

    /** Maximum UTF-8 bytes in the emergency content field. */
    const val MAX_CONTENT_BYTES: Int = 1000

    /** Hop budget bounds. A fresh SOS starts at DEFAULT_HOPS. */
    const val MAX_HOPS: Int = 16
    const val DEFAULT_HOPS: Int = 8

    /** Replication (copy) budget bounds. A fresh SOS starts at DEFAULT_REPLICATION. */
    const val MAX_REPLICATION: Int = 32
    const val DEFAULT_REPLICATION: Int = 16

    /** Time-to-live bounds. */
    const val DEFAULT_TTL_MS: Long = 24L * 60 * 60 * 1000
    const val MAX_TTL_MS: Long = 72L * 60 * 60 * 1000

    /** A message whose creation time is further in the future than this is rejected. */
    const val MAX_CLOCK_SKEW_MS: Long = 10L * 60 * 1000

    /** Maximum message IDs in one INVENTORY body. */
    const val MAX_INVENTORY_IDS: Int = 200

    /** Acknowledgement wait per attempt, and the retry schedule. */
    const val ACK_TIMEOUT_MS: Long = 10_000L
    const val MAX_SEND_ATTEMPTS: Int = 3
    val RETRY_BACKOFF_MS: List<Long> = listOf(2_000L, 4_000L)
}
