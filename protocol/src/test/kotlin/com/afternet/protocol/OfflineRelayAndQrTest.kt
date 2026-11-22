package com.afternet.protocol

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OfflineRelayAndQrTest {

    private val nowMs = 1_800_000_000_000L

    @Test
    fun signedEmergencyRoundTripsCompactlyThroughOfflineRelayPacket() {
        val kp = MessageCrypto.generateKeyPair()
        val pub = MessageCrypto.encodePublicKey(kp.public)
        val unsigned = EmergencyBody(
            protocolVersion = AfternetProtocol.VERSION,
            messageId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
            originDeviceId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
            createdAtMs = nowMs,
            expiresAtMs = nowMs + AfternetProtocol.DEFAULT_TTL_MS,
            category = "MEDICAL",
            priority = 1,
            content = "Collapsed footbridge near Sector 4; 3 injured needing stretchers.",
            location = Location(lat = 31.5204, lon = 74.3587, accuracyM = 12.0, capturedAtMs = nowMs),
            affectedPeople = 3,
            hopsRemaining = 8,
            replicationRemaining = 16,
        )
        val signed = unsigned.copy(
            senderPublicKey = pub,
            signature = MessageCrypto.signDigest(kp.private, MessagePolicy.immutableDigest(unsigned)),
        )

        val packet = OfflineRelayPacket.encodeMessage(signed)
        assertEquals(OfflineRelayPacket.PacketKind.MESSAGE, OfflineRelayPacket.detectKind(packet))
        assertTrue(packet.startsWith(OfflineRelayPacket.MESSAGE_PREFIX))
        assertTrue(
            packet.length < 700,
            "Compressed packet should fit inside an SMS/QR-friendly payload, got ${packet.length} chars",
        )

        val decoded = OfflineRelayPacket.decodeMessage("  $packet\n")
        assertEquals(signed, decoded)
        assertNull(MessagePolicy.validate(decoded, nowMs + 1_000L))
        assertTrue(MessagePolicy.isCryptographicallySigned(decoded))
    }

    @Test
    fun receiptPacketRoundTripsCleanlyAndGuardsAgainstMalformedOrZipBombInput() {
        val receipt = ReceiptBody(
            messageId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
            deliveryState = DeliveryState.ACKNOWLEDGED_BY_RESPONDER.name,
            gatewayId = "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
            responderName = "Rescue Unit 4",
            note = "Team dispatched",
            acknowledgedAtMs = nowMs + 5_000L,
        )
        val encoded = OfflineRelayPacket.encodeReceipt(receipt)
        assertEquals(OfflineRelayPacket.PacketKind.RECEIPT, OfflineRelayPacket.detectKind(encoded))
        assertEquals(receipt, OfflineRelayPacket.decodeReceipt(encoded))

        assertFailsWith<ProtocolException> { OfflineRelayPacket.decodeMessage("WRONG:abcd") }
        assertFailsWith<ProtocolException> { OfflineRelayPacket.decodeMessage("AFTERNET:V1:!!!not-b64!!!") }
        assertFailsWith<ProtocolException> { OfflineRelayPacket.decodeMessage("AFTERNET:V1:eJwL") }
        assertNull(OfflineRelayPacket.detectKind("plain text"))

        // Zip-bomb: 32 KB of zeroes compresses well under MAX_PACKET_CHARS, must abort on inflate limit.
        val zeroes = ByteArray(32_768)
        val def = Deflater(Deflater.BEST_COMPRESSION)
        val baos = ByteArrayOutputStream()
        def.setInput(zeroes)
        def.finish()
        val buf = ByteArray(1024)
        while (!def.finished()) {
            val n = def.deflate(buf)
            if (n > 0) baos.write(buf, 0, n)
        }
        def.end()
        val zipBomb = OfflineRelayPacket.MESSAGE_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(baos.toByteArray())
        assertFailsWith<ProtocolException> { OfflineRelayPacket.decodeMessage(zipBomb) }
    }

    @Test
    fun qrMatrixFollowsIsoStructureForShortAndSignedRelayPayloads() {
        val small = QrMatrix.encode("HELLO WORLD")
        assertEquals(1, small.version)
        assertEquals(21, small.size)
        // Top-left finder center 3x3 dark block and dark border
        for (y in 2..4) for (x in 2..4) assertTrue(small.get(x, y))
        for (i in 0..6) {
            assertTrue(small.get(i, 0))
            assertTrue(small.get(0, i))
            assertTrue(small.get(small.size - 1 - i, 0))
            assertTrue(small.get(0, small.size - 1 - i))
        }
        // Dark module at (8, 4*version + 9)
        assertTrue(small.get(8, 13))
        // Timing row & column alternating dark/light on row/col 6 from 8..(size-9)
        for (i in 8 until small.size - 8) {
            val expectedDark = (i % 2) == 0
            assertEquals(expectedDark, small.get(i, 6))
            assertEquals(expectedDark, small.get(6, i))
        }

        // Full signed AFTERNET:V1: payload (~550 chars) fits comfortably in Version 1..20 with version bits (>=7)
        val kp = MessageCrypto.generateKeyPair()
        val pub = MessageCrypto.encodePublicKey(kp.public)
        val body = EmergencyBody(
            protocolVersion = AfternetProtocol.VERSION,
            messageId = "dddddddd-dddd-4ddd-8ddd-dddddddddddd",
            originDeviceId = "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee",
            createdAtMs = nowMs,
            expiresAtMs = nowMs + AfternetProtocol.DEFAULT_TTL_MS,
            category = "RESCUE",
            priority = 1,
            content = "Need boat extraction at North Canal Gate",
            hopsRemaining = 8,
            replicationRemaining = 16,
        ).let { u ->
            u.copy(
                senderPublicKey = pub,
                signature = MessageCrypto.signDigest(kp.private, MessagePolicy.immutableDigest(u)),
            )
        }
        val packet = OfflineRelayPacket.encodeMessage(body)
        val qr = QrMatrix.encode(packet)
        assertTrue(qr.version in 7..20, "Expected Version >= 7 for signed QR, got v${qr.version}")
        assertEquals(qr.version * 4 + 17, qr.size)
        assertTrue(qr.get(8, 4 * qr.version + 9))

        assertFailsWith<IllegalArgumentException> { QrMatrix.encode("") }
        assertFailsWith<IllegalArgumentException> { QrMatrix.encode("A".repeat(QrMatrix.MAX_BYTE_CAPACITY + 1)) }
    }
}
