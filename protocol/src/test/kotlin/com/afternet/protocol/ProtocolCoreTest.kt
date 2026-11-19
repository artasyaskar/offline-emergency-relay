package com.afternet.protocol

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProtocolCoreTest {

    private val baseNowMs = 1_800_000_000_000L

    private fun validBody(
        messageId: String = "3f2b8c1e-5d7a-4b9e-8c21-0a6f4d9e7b53",
        originDeviceId: String = "9a0e7c24-1b3d-4f5a-8e6c-2d7b9f1a0c44",
        category: String = "MEDICAL",
        priority: Int = 1,
        content: String = "Two injured near the northern bridge, road blocked.",
        location: Location? = Location(31.5497, 74.3436, 12.5, capturedAtMs = baseNowMs - 5_000L),
        affectedPeople: Int? = 2,
        hops: Int = AfternetProtocol.DEFAULT_HOPS,
        replication: Int = AfternetProtocol.DEFAULT_REPLICATION,
        createdAtMs: Long = baseNowMs,
        expiresAtMs: Long = baseNowMs + AfternetProtocol.DEFAULT_TTL_MS,
    ): EmergencyBody = EmergencyBody(
        protocolVersion = AfternetProtocol.VERSION,
        messageId = messageId,
        originDeviceId = originDeviceId,
        createdAtMs = createdAtMs,
        expiresAtMs = expiresAtMs,
        category = category,
        priority = priority,
        content = content,
        location = location,
        affectedPeople = affectedPeople,
        hopsRemaining = hops,
        replicationRemaining = replication,
    )

    @Test
    fun envelopeSealAndOpenRoundTripsAndRejectsTampering() {
        val body = WireCodec.encode(EmergencyBody.serializer(), validBody())
        val sealed = Envelope.seal(body)
        assertEquals(AfternetProtocol.DIGEST_BYTES + body.size, sealed.size)
        assertContentEquals(body, Envelope.open(sealed))

        val corrupted = sealed.copyOf()
        corrupted[corrupted.lastIndex] = (corrupted[corrupted.lastIndex].toInt() xor 0x01).toByte()
        assertFailsWith<ProtocolException> { Envelope.open(corrupted) }
    }

    @Test
    fun fragmentAndReassembleHandlesShuffledOrderAndDuplicates() {
        val body = WireCodec.encode(EmergencyBody.serializer(), validBody(content = "A".repeat(900)))
        val envelope = Envelope.seal(body)
        val frames = Fragmenter.split(
            kind = FrameKind.MESSAGE,
            transferId = 7,
            envelope = envelope,
            attMtu = AfternetProtocol.ATT_MIN_MTU,
        )
        assertTrue(frames.size > 20, "expected fragmentation at ATT MTU 23")

        var clock = baseNowMs
        val reassembler = Reassembler(clockMs = { clock })
        // Feed frames in reversed order plus a duplicate of frame 0.
        val shuffled = frames.reversed() + frames.first()
        var completed: ByteArray? = null
        shuffled.forEachIndexed { idx, frame ->
            clock = baseNowMs + idx * 10L
            val decoded = Frame.decode(frame.encode())
            val out = reassembler.accept(decoded)
            if (out != null) completed = out
        }
        assertContentEquals(envelope, completed)
    }

    @Test
    fun reassemblerDiscardsStaleTransfersAfterTimeout() {
        val body = WireCodec.encode(EmergencyBody.serializer(), validBody(content = "B".repeat(200)))
        val frames = Fragmenter.split(FrameKind.MESSAGE, transferId = 1, envelope = Envelope.seal(body), attMtu = 23)
        var clock = 0L
        val reassembler = Reassembler(clockMs = { clock })
        assertNull(reassembler.accept(frames[0]))
        // After timeout elapses, earlier partial frames are purged so supplying remaining frames never completes.
        clock = AfternetProtocol.REASSEMBLY_TIMEOUT_MS + 1_000L
        for (i in 1 until frames.size) {
            assertNull(reassembler.accept(frames[i]))
        }
    }

    @Test
    fun wireCodecRejectsInvalidUtf8AndIgnoresUnknownForwardCompatibleKeys() {
        val badUtf8 = byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00)
        assertFailsWith<ProtocolException> { WireCodec.typeOf(badUtf8) }

        val futureJson = """
            {"type":"ACK","messageId":"3f2b8c1e-5d7a-4b9e-8c21-0a6f4d9e7b53","status":"STORED","futureField":42}
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val ack = WireCodec.decode(AckBody.serializer(), futureJson)
        assertEquals("STORED", ack.status)
    }

    @Test
    fun messagePolicyAcceptsAllProductAndLegacyCategories() {
        val expected = setOf(
            "MEDICAL", "FIRE", "RESCUE", "FLOOD", "VIOLENCE", "INFRASTRUCTURE", "OTHER",
            "STRUCTURAL", "SECURITY", "UTILITIES",
        )
        assertEquals(expected, MessagePolicy.CATEGORIES)
        expected.forEach { category ->
            assertNull(MessagePolicy.validate(validBody(category = category), baseNowMs), "category $category failed")
        }
        assertEquals(NackReason.INVALID_SCHEMA, MessagePolicy.validate(validBody(category = "UNKNOWN"), baseNowMs))
    }

    @Test
    fun messagePolicyEnforcesUtf8ByteLimitAndOptionalFields() {
        // Multi-byte Urdu characters (2 bytes each in UTF-8): 501 chars = 1002 UTF-8 bytes -> TOO_LARGE.
        val urduTooLong = "\u0645".repeat(501)
        assertTrue(urduTooLong.length < AfternetProtocol.MAX_CONTENT_BYTES)
        assertEquals(NackReason.TOO_LARGE, MessagePolicy.validate(validBody(content = urduTooLong), baseNowMs))

        assertEquals(NackReason.INVALID_SCHEMA, MessagePolicy.validate(validBody(affectedPeople = 0), baseNowMs))
        assertEquals(
            NackReason.INVALID_SCHEMA,
            MessagePolicy.validate(validBody(affectedPeople = MessagePolicy.MAX_AFFECTED_PEOPLE + 1), baseNowMs),
        )
        assertNull(MessagePolicy.validate(validBody(affectedPeople = null, location = null), baseNowMs))
        assertEquals(
            NackReason.EXPIRED,
            MessagePolicy.validate(validBody(expiresAtMs = baseNowMs - 1L, createdAtMs = baseNowMs - 10_000L), baseNowMs),
        )
        assertEquals(
            NackReason.INVALID_SCHEMA,
            MessagePolicy.validate(
                validBody(location = Location(31.5, 74.3, 10.0, capturedAtMs = baseNowMs + AfternetProtocol.MAX_CLOCK_SKEW_MS + 1_000L)),
                baseNowMs,
            ),
        )
    }

    @Test
    fun immutableDigestIgnoresRelayBudgetsButDetectsFieldMutation() {
        val original = validBody(hops = 8, replication = 16)
        val relayed = original.copy(hopsRemaining = 4, replicationRemaining = 2)
        assertEquals(MessagePolicy.immutableDigest(original), MessagePolicy.immutableDigest(relayed))

        val alteredText = original.copy(content = "Tampered message")
        val alteredCount = original.copy(affectedPeople = 99)
        assertNotEquals(MessagePolicy.immutableDigest(original), MessagePolicy.immutableDigest(alteredText))
        assertNotEquals(MessagePolicy.immutableDigest(original), MessagePolicy.immutableDigest(alteredCount))
    }

    @Test
    fun negotiationAndRoutingBudgetsFollowSpec() {
        assertEquals(1, Negotiation.selectVersion(listOf(1), listOf(1, 2)))
        assertNull(Negotiation.selectVersion(listOf(1), listOf(2, 3)))

        val peerCopy = Routing.planPeerCopy(hops = 8, replication = 16, expiresAtMs = baseNowMs + 60_000L, nowMs = baseNowMs)
        assertEquals(CopyBudget(copyHops = 7, copyReplication = 8, keptReplication = 8), peerCopy)

        // Spray-and-wait: replication == 1 cannot spray to ordinary peer, but CAN deliver to gateway.
        assertNull(Routing.planPeerCopy(hops = 4, replication = 1, expiresAtMs = baseNowMs + 60_000L, nowMs = baseNowMs))
        val gwCopy = Routing.planGatewayCopy(hops = 4, replication = 1, expiresAtMs = baseNowMs + 60_000L, nowMs = baseNowMs)
        assertEquals(CopyBudget(copyHops = 3, copyReplication = 0, keptReplication = 1), gwCopy)

        val p2Old = validBody(messageId = "00000000-0000-4000-8000-000000000001", priority = 2, createdAtMs = baseNowMs - 10_000L)
        val p1New = validBody(messageId = "00000000-0000-4000-8000-000000000002", priority = 1, createdAtMs = baseNowMs)
        val p1Old = validBody(messageId = "00000000-0000-4000-8000-000000000003", priority = 1, createdAtMs = baseNowMs - 5_000L)
        val ordered = Routing.transferOrder(listOf(p2Old, p1New, p1Old), peerInventory = setOf(p2Old.messageId))
        assertEquals(listOf(p1Old.messageId, p1New.messageId), ordered.map { it.messageId })
    }
}
