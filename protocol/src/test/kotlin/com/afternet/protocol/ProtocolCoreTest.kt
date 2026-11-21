package com.afternet.protocol

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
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

    @Test
    fun inventoryChunkingPaginationAndConflictDiffingWorkCorrectly() {
        // Empty local store still emits 1 empty chunk so peer knows inventory completed.
        val emptyChunks = Routing.chunkInventory(emptyList())
        assertEquals(1, emptyChunks.size)
        assertEquals(0, emptyChunks[0].chunkIndex)
        assertEquals(1, emptyChunks[0].chunkCount)
        assertTrue(emptyChunks[0].messageIds.isEmpty())

        // >200 items paginate strictly within MAX_INVENTORY_IDS.
        val items = (1..205).map { idx ->
            val id = "00000000-0000-4000-8000-%012d".format(idx)
            InventoryItem(messageId = id, immutableDigest = "a1b2c3d4e5f607189999999999999999")
        }
        val chunks = Routing.chunkInventory(items)
        assertEquals(2, chunks.size)
        assertEquals(200, chunks[0].messageIds.size)
        assertEquals(5, chunks[1].messageIds.size)
        assertEquals(0, chunks[0].chunkIndex)
        assertEquals(2, chunks[0].chunkCount)
        assertEquals(1, chunks[1].chunkIndex)
        assertEquals(2, chunks[1].chunkCount)
        assertEquals("a1b2c3d4e5f60718", chunks[0].digests?.get(items[0].messageId))

        // Inventory diff separates truly missing IDs from digest conflicts and ignores malformed IDs.
        val missingId = "00000000-0000-4000-8000-000000000999"
        val matchingId = "00000000-0000-4000-8000-000000000111"
        val conflictId = "00000000-0000-4000-8000-000000000222"
        val diff = Routing.diffInventory(
            peerMessageIds = listOf(missingId, matchingId, conflictId, "not-a-uuid"),
            peerDigests = mapOf(
                missingId to "1111111111111111",
                matchingId to "2222222222222222",
                conflictId to "deadbeefcafebabe",
            ),
            localDigestsById = mapOf(
                matchingId to "2222222222222222ffffffffffffffff",
                conflictId to "3333333333333333ffffffffffffffff",
            ),
        )
        assertEquals(listOf(missingId), diff.missingIds)
        assertEquals(setOf(conflictId), diff.conflictingIds)
    }

    @Test
    fun binarySprayConservesCopiesAcrossMultiHopAndMonotonicStatesHold() {
        // Node A starts with R=16, H=8 -> splits to B (8, H=7), B splits to C (4, H=6), C splits to D (2, H=5), D splits to E (1, H=4).
        val ab = Routing.planPeerCopy(8, 16, baseNowMs + 60_000L, baseNowMs)!!
        val bc = Routing.planPeerCopy(ab.copyHops, ab.copyReplication, baseNowMs + 60_000L, baseNowMs)!!
        val cd = Routing.planPeerCopy(bc.copyHops, bc.copyReplication, baseNowMs + 60_000L, baseNowMs)!!
        val de = Routing.planPeerCopy(cd.copyHops, cd.copyReplication, baseNowMs + 60_000L, baseNowMs)!!
        assertEquals(16, ab.keptReplication + bc.keptReplication + cd.keptReplication + de.keptReplication + de.copyReplication)
        // E now has copyReplication=1 -> cannot spray to ordinary peer F, but CAN deliver to gateway G.
        assertNull(Routing.planPeerCopy(de.copyHops, de.copyReplication, baseNowMs + 60_000L, baseNowMs))
        assertEquals(
            CopyBudget(copyHops = de.copyHops - 1, copyReplication = 0, keptReplication = 1),
            Routing.planGatewayCopy(de.copyHops, de.copyReplication, baseNowMs + 60_000L, baseNowMs),
        )
        // Hop exhaustion blocks both ordinary peers and gateways.
        assertNull(Routing.planPeerCopy(0, 8, baseNowMs + 60_000L, baseNowMs))
        assertNull(Routing.planGatewayCopy(0, 8, baseNowMs + 60_000L, baseNowMs))

        // Monotonic state rules
        assertEquals(DeliveryState.RECEIVED_BY_PEER, Routing.nextDeliveryStateOnAck(DeliveryState.SAVED_LOCALLY, isLocalOrigin = true, peerIsGateway = false))
        assertEquals(DeliveryState.FORWARDED, Routing.nextDeliveryStateOnAck(DeliveryState.SAVED_LOCALLY, isLocalOrigin = false, peerIsGateway = false))
        assertEquals(DeliveryState.RECEIVED_BY_GATEWAY, Routing.nextDeliveryStateOnAck(DeliveryState.FORWARDED, isLocalOrigin = false, peerIsGateway = true))
        assertEquals(DeliveryState.RECEIVED_BY_GATEWAY, Routing.nextDeliveryStateOnAck(DeliveryState.RECEIVED_BY_GATEWAY, isLocalOrigin = true, peerIsGateway = false))
        assertEquals(DeliveryState.ACKNOWLEDGED_BY_RESPONDER, Routing.nextDeliveryStateOnAck(DeliveryState.ACKNOWLEDGED_BY_RESPONDER, isLocalOrigin = true, peerIsGateway = true))
    }

    @Test
    fun ecdsaSigningVerifiesAuthenticityRejectsTamperingAndKeepsLegacyV1Compatible() {
        val kp1 = MessageCrypto.generateKeyPair()
        val kp2 = MessageCrypto.generateKeyPair()
        val pub1 = MessageCrypto.encodePublicKey(kp1.public)
        val pub2 = MessageCrypto.encodePublicKey(kp2.public)
        val fp1 = MessageCrypto.keyFingerprint(pub1)
        assertNotNull(fp1)
        assertEquals(16, fp1!!.length)
        assertEquals(pub1, MessageCrypto.encodePublicKey(MessageCrypto.decodePublicKey(pub1)))
        assertEquals(
            MessageCrypto.encodePrivateKey(kp1.private),
            MessageCrypto.encodePrivateKey(MessageCrypto.decodePrivateKey(MessageCrypto.encodePrivateKey(kp1.private))),
        )

        val unsigned = validBody(hops = 8, replication = 16)
        assertNull(MessagePolicy.validate(unsigned, baseNowMs))
        assertFalse(MessagePolicy.isCryptographicallySigned(unsigned))

        val digest = MessagePolicy.immutableDigest(unsigned)
        val signature = MessageCrypto.signDigest(kp1.private, digest)
        val signed = unsigned.copy(senderPublicKey = pub1, signature = signature)

        // Adding signature fields must NOT alter the immutable digest.
        assertEquals(digest, MessagePolicy.immutableDigest(signed))
        assertNull(MessagePolicy.validate(signed, baseNowMs))
        assertTrue(MessagePolicy.isCryptographicallySigned(signed))

        // Relayed copies with updated hop/copy budgets keep signature intact and valid.
        val relayed = signed.copy(hopsRemaining = 5, replicationRemaining = 4)
        assertNull(MessagePolicy.validate(relayed, baseNowMs))
        assertTrue(MessagePolicy.isCryptographicallySigned(relayed))

        // Mutating immutable fields invalidates signature -> INVALID_SIGNATURE.
        assertEquals(
            NackReason.INVALID_SIGNATURE,
            MessagePolicy.validate(signed.copy(content = "Tampered location claim"), baseNowMs),
        )
        assertEquals(
            NackReason.INVALID_SIGNATURE,
            MessagePolicy.validate(signed.copy(senderPublicKey = pub2), baseNowMs),
        )
        assertEquals(
            NackReason.INVALID_SIGNATURE,
            MessagePolicy.validate(signed.copy(signature = null), baseNowMs),
        )
        assertEquals(
            NackReason.INVALID_SIGNATURE,
            MessagePolicy.validate(unsigned.copy(signature = signature), baseNowMs),
        )
        assertEquals(
            NackReason.INVALID_SIGNATURE,
            MessagePolicy.validate(signed.copy(senderPublicKey = "not-base64!!!"), baseNowMs),
        )
        assertNull(MessageCrypto.keyFingerprint("invalid!!!"))

        // ReceiptBody wire round-trip
        val receipt = ReceiptBody(
            messageId = unsigned.messageId,
            deliveryState = DeliveryState.ACKNOWLEDGED_BY_RESPONDER.name,
            gatewayId = "99999999-0000-4000-8000-000000000099",
            responderName = "Rescue Unit 4",
            note = "Ambulance dispatched",
            acknowledgedAtMs = baseNowMs + 60_000L,
        )
        val wire = WireCodec.encode(ReceiptBody.serializer(), receipt)
        assertEquals("RECEIPT", WireCodec.typeOf(wire))
        val decoded = WireCodec.decode(ReceiptBody.serializer(), wire)
        assertEquals(receipt, decoded)
    }

    @Test
    fun crossPlatformGoldenTestVectorsMatchWireImplementation() {
        val candidates = listOf(
            java.io.File("docs/protocol-test-vectors-v1.json"),
            java.io.File("../docs/protocol-test-vectors-v1.json"),
            java.io.File("../../docs/protocol-test-vectors-v1.json"),
        )
        val vectorFile = candidates.firstOrNull { it.isFile }
            ?: error("Could not locate docs/protocol-test-vectors-v1.json from ${java.io.File(".").absolutePath}")
        val root = kotlinx.serialization.json.Json.parseToJsonElement(vectorFile.readText(Charsets.UTF_8))
            .let { kotlinx.serialization.json.JsonObject((it as kotlinx.serialization.json.JsonObject).toMap()) }

        fun kotlinx.serialization.json.JsonObject.str(key: String): String =
            (this[key] as kotlinx.serialization.json.JsonPrimitive).content

        fun kotlinx.serialization.json.JsonObject.obj(key: String): kotlinx.serialization.json.JsonObject =
            this[key] as kotlinx.serialization.json.JsonObject

        fun kotlinx.serialization.json.JsonObject.numLong(key: String): Long =
            (this[key] as kotlinx.serialization.json.JsonPrimitive).content.toLong()

        fun kotlinx.serialization.json.JsonObject.numInt(key: String): Int =
            (this[key] as kotlinx.serialization.json.JsonPrimitive).content.toInt()

        fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

        assertEquals(AfternetProtocol.VERSION, root.numInt("protocolVersion"))
        val uuids = root.obj("uuids")
        assertEquals(AfternetProtocol.SERVICE_UUID, uuids.str("serviceUuid"))
        assertEquals(AfternetProtocol.CHARACTERISTIC_DEVICE_INFO, uuids.str("deviceInfoUuid"))
        assertEquals(AfternetProtocol.CHARACTERISTIC_MESSAGE_RX, uuids.str("messageRxUuid"))
        assertEquals(AfternetProtocol.CHARACTERISTIC_MESSAGE_TX, uuids.str("messageTxUuid"))
        assertEquals(AfternetProtocol.CHARACTERISTIC_CONTROL, uuids.str("controlUuid"))
        assertEquals(AfternetProtocol.CLIENT_CONFIG_DESCRIPTOR, uuids.str("cccdUuid"))

        val envVec = root.obj("envelopeVector")
        val payloadBytes = envVec.str("utf8Payload").toByteArray(Charsets.UTF_8)
        assertEquals(envVec.str("sha256Hex"), Envelope.digest(payloadBytes).toHex())
        val sealed = Envelope.seal(payloadBytes)
        assertEquals(envVec.str("sealedHex"), sealed.toHex())
        assertContentEquals(payloadBytes, Envelope.open(sealed))

        val frameVectors = root.obj("frameVectors")
        for (vecKey in listOf("mtu23", "mtu185")) {
            val fv = frameVectors.obj(vecKey)
            val attMtu = fv.numInt("attMtu")
            val transferId = fv.numInt("transferId")
            val expectedCap = fv.numInt("payloadCapacity")
            assertEquals(expectedCap, Fragmenter.payloadCapacity(attMtu))
            val splitFrames = Fragmenter.split(FrameKind.ACK_NACK, transferId, sealed, attMtu)
            val expectedFrames = (fv["framesHex"] as kotlinx.serialization.json.JsonArray).map {
                (it as kotlinx.serialization.json.JsonPrimitive).content
            }
            assertEquals(expectedFrames, splitFrames.map { it.encode().toHex() })

            val reassembler = Reassembler(clockMs = { 1_000L })
            var rebuilt: ByteArray? = null
            for (hex in expectedFrames) {
                val frameBytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                val decoded = Frame.decode(frameBytes)
                val out = reassembler.accept(decoded)
                if (out != null) rebuilt = out
            }
            assertContentEquals(sealed, rebuilt)
        }

        val sigVec = root.obj("signedEmergencyVector")
        val msgBytes = sigVec.obj("message").toString().toByteArray(Charsets.UTF_8)
        val emergency = WireCodec.decode(EmergencyBody.serializer(), msgBytes)
        val digest = MessagePolicy.immutableDigest(emergency)
        assertEquals(sigVec.str("expectedImmutableDigest"), digest)
        assertTrue(MessagePolicy.isCryptographicallySigned(emergency))
        assertTrue(
            MessageCrypto.verifySignature(
                emergency.senderPublicKey!!,
                digest,
                emergency.signature!!,
            ),
        )
        assertEquals(sigVec.str("expectedKeyFingerprint"), MessageCrypto.keyFingerprint(emergency.senderPublicKey!!))
        assertNull(MessagePolicy.validate(emergency, sigVec.numLong("evalNowMs")))

        val ctrl = root.obj("controlVectors")
        val hello = WireCodec.decode(HelloBody.serializer(), ctrl.str("helloJson").toByteArray(Charsets.UTF_8))
        assertEquals("HELLO", hello.type)
        val ack = WireCodec.decode(AckBody.serializer(), ctrl.str("ackJson").toByteArray(Charsets.UTF_8))
        assertEquals("STORED", ack.status)
        val nack = WireCodec.decode(NackBody.serializer(), ctrl.str("nackJson").toByteArray(Charsets.UTF_8))
        assertEquals("INVALID_SIGNATURE", nack.reason)
        val inv = WireCodec.decode(InventoryBody.serializer(), ctrl.str("inventoryJson").toByteArray(Charsets.UTF_8))
        assertEquals(1, inv.messageIds.size)
        val invReq = WireCodec.decode(
            InventoryRequestBody.serializer(),
            ctrl.str("inventoryRequestJson").toByteArray(Charsets.UTF_8),
        )
        assertEquals(inv.messageIds, invReq.messageIds)
        val rcpt = WireCodec.decode(ReceiptBody.serializer(), ctrl.str("receiptJson").toByteArray(Charsets.UTF_8))
        assertEquals("RECEIPT", rcpt.type)

        val rt = root.obj("routingVectors")
        val peerVec = rt.obj("peerCopy")
        val peerExpected = peerVec.obj("expected")
        assertEquals(
            CopyBudget(
                copyHops = peerExpected.numInt("copyHops"),
                copyReplication = peerExpected.numInt("copyReplication"),
                keptReplication = peerExpected.numInt("keptReplication"),
            ),
            Routing.planPeerCopy(
                hops = peerVec.numInt("hops"),
                replication = peerVec.numInt("replication"),
                expiresAtMs = peerVec.numLong("expiresAtMs"),
                nowMs = peerVec.numLong("nowMs"),
            ),
        )
        val gwVec = rt.obj("gatewayCopy")
        val gwExpected = gwVec.obj("expected")
        assertEquals(
            CopyBudget(
                copyHops = gwExpected.numInt("copyHops"),
                copyReplication = gwExpected.numInt("copyReplication"),
                keptReplication = gwExpected.numInt("keptReplication"),
            ),
            Routing.planGatewayCopy(
                hops = gwVec.numInt("hops"),
                replication = gwVec.numInt("replication"),
                expiresAtMs = gwVec.numLong("expiresAtMs"),
                nowMs = gwVec.numLong("nowMs"),
            ),
        )
    }
}
