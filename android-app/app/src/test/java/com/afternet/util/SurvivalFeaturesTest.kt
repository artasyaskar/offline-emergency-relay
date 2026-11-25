package com.afternet.util

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.afternet.messaging.AirGapImportOutcome
import com.afternet.messaging.AirGapPacketImporter
import com.afternet.protocol.AfternetProtocol
import com.afternet.protocol.DeliveryState
import com.afternet.protocol.EmergencyBody
import com.afternet.protocol.EmergencyIntelligence
import com.afternet.protocol.MessageCrypto
import com.afternet.protocol.MessagePolicy
import com.afternet.protocol.OfflineRelayPacket
import com.afternet.protocol.ReceiptBody
import com.afternet.protocol.WireCodec
import com.afternet.storage.AfternettDatabase
import com.afternet.storage.MedicalProfile
import com.afternet.storage.ReportRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SurvivalFeaturesTest {

    private val nowMs = 1_800_000_000_000L
    private lateinit var db: AfternettDatabase
    private lateinit var repo: ReportRepository
    private lateinit var importer: AirGapPacketImporter
    private val storedCallbacks = mutableListOf<String>()
    private val receiptCallbacks = mutableListOf<String>()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AfternettDatabase::class.java,
        ).allowMainThreadQueries().build()
        repo = ReportRepository(db, "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", clock = { nowMs })
        storedCallbacks.clear()
        receiptCallbacks.clear()
        importer = AirGapPacketImporter(
            repository = repo,
            clock = { nowMs + 1_000L },
            onMessageStored = { id, _ -> storedCallbacks.add(id) },
            onReceiptApplied = { id -> receiptCallbacks.add(id) },
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun medicalProfileAndPowerHealthClassifyCleanly() {
        val empty = MedicalProfile()
        assertFalse(empty.hasAnyData())
        assertNull(empty.toSosAttachment())

        val filled = MedicalProfile(bloodType = "O+", medicalNotes = "Asthma", emergencyContact = "Ali")
        assertTrue(filled.hasAnyData())
        val attached = filled.toSosAttachment()!!
        assertTrue(attached.contains("Blood O+"))
        assertTrue(attached.contains("Asthma"))
        assertTrue(attached.contains("Ali"))

        assertNull(PowerHealth.classifyWarning(PowerHealthState(batteryPercent = 82, isBatteryOptimizationExempt = true)))
        val lowBat = PowerHealth.classifyWarning(PowerHealthState(batteryPercent = 12, isBatteryOptimizationExempt = true))
        assertNotNull(lowBat)
        assertFalse(lowBat!!.needsBatteryExemptionAction)

        val optWarn = PowerHealth.classifyWarning(PowerHealthState(batteryPercent = 75, isBatteryOptimizationExempt = false))
        assertNotNull(optWarn)
        assertTrue(optWarn!!.needsBatteryExemptionAction)
    }

    @Test
    fun airGapImporterPersistsSignedPacketEnforcesTofuAndAppliesReceipt() = runTest {
        val kp1 = MessageCrypto.generateKeyPair()
        val kp2 = MessageCrypto.generateKeyPair()
        val pub1 = MessageCrypto.encodePublicKey(kp1.public)
        val pub2 = MessageCrypto.encodePublicKey(kp2.public)
        val originId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
        val msgId = "11111111-1111-4111-8111-111111111111"
        val gwId = "99999999-9999-4999-8999-999999999999"

        val base = EmergencyBody(
            protocolVersion = AfternetProtocol.VERSION,
            messageId = msgId,
            originDeviceId = originId,
            createdAtMs = nowMs,
            expiresAtMs = nowMs + AfternetProtocol.DEFAULT_TTL_MS,
            category = "RESCUE",
            priority = 1,
            content = "Air-gapped QR rescue report",
            hopsRemaining = 8,
            replicationRemaining = 16,
        )
        val signed = base.copy(
            senderPublicKey = pub1,
            signature = MessageCrypto.signDigest(kp1.private, MessagePolicy.immutableDigest(base)),
        )
        val packet = OfflineRelayPacket.encodeMessage(signed)

        val outcome1 = importer.importPacket(packet)
        assertTrue(outcome1 is AirGapImportOutcome.ImportedMessage && !outcome1.duplicate)
        assertEquals(listOf(msgId), storedCallbacks)

        // Duplicate air-gap scan is idempotent
        val outcomeDup = importer.importPacket(packet)
        assertTrue(outcomeDup is AirGapImportOutcome.ImportedMessage && outcomeDup.duplicate)

        // TOFU rejects same origin switching signing key over air-gap QR
        val impostorBase = base.copy(messageId = "22222222-2222-4222-8222-222222222222")
        val impostor = impostorBase.copy(
            senderPublicKey = pub2,
            signature = MessageCrypto.signDigest(kp2.private, MessagePolicy.immutableDigest(impostorBase)),
        )
        val impostorOut = importer.importPacket(OfflineRelayPacket.encodeMessage(impostor))
        assertTrue(impostorOut is AirGapImportOutcome.Rejected)

        // Air-gap AFTERNET:ACK: receipt marks report ACKNOWLEDGED_BY_RESPONDER
        val ackPkt = OfflineRelayPacket.encodeReceipt(
            ReceiptBody(
                messageId = msgId,
                deliveryState = DeliveryState.ACKNOWLEDGED_BY_RESPONDER.name,
                gatewayId = gwId,
                responderName = "Unit 7",
                note = "Confirmed via QR",
                acknowledgedAtMs = nowMs + 2_000L,
            ),
        )
        val ackOut = importer.importPacket(ackPkt)
        assertTrue(ackOut is AirGapImportOutcome.AppliedReceipt)
        assertEquals(listOf(msgId), receiptCallbacks)
        val saved = repo.getReport(msgId)!!
        assertEquals(DeliveryState.ACKNOWLEDGED_BY_RESPONDER.name, saved.deliveryState)
        assertEquals("Unit 7", saved.responderAckBy)
    }

    @Test
    fun airGapImporterAcceptsStoredBlockSafeCheckInAndEmergencyIntelligenceTags() = runTest {
        val msgId = "33333333-3333-4333-8333-333333333333"
        val body = EmergencyBody(
            protocolVersion = AfternetProtocol.VERSION,
            messageId = msgId,
            originDeviceId = "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
            createdAtMs = nowMs,
            expiresAtMs = nowMs + AfternetProtocol.DEFAULT_TTL_MS,
            category = "OTHER",
            priority = 5,
            content = "${EmergencyIntelligence.SAFE_CHECKIN_PREFIX} Safe at North School Shelter — uninjured",
            hopsRemaining = 8,
            replicationRemaining = 16,
        )
        val raw = WireCodec.encode(EmergencyBody.serializer(), body)
        val n = raw.size
        val nlen = n.inv() and 0xFFFF
        var s1 = 1
        var s2 = 0
        for (b in raw) {
            s1 = (s1 + (b.toInt() and 0xFF)) % 65521
            s2 = (s2 + s1) % 65521
        }
        val adler = (s2 shl 16) or s1
        val storedZlib = java.io.ByteArrayOutputStream(raw.size + 11).apply {
            write(0x78)
            write(0x01)
            write(0x01)
            write(n and 0xFF)
            write((n ushr 8) and 0xFF)
            write(nlen and 0xFF)
            write((nlen ushr 8) and 0xFF)
            write(raw)
            write((adler ushr 24) and 0xFF)
            write((adler ushr 16) and 0xFF)
            write((adler ushr 8) and 0xFF)
            write(adler and 0xFF)
        }.toByteArray()
        val pkt = OfflineRelayPacket.MESSAGE_PREFIX +
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(storedZlib)

        val outcome = importer.importPacket(pkt)
        assertTrue(outcome is AirGapImportOutcome.ImportedMessage && !outcome.duplicate)
        val persisted = repo.getReport(msgId)!!
        assertTrue(EmergencyIntelligence.isWelfareCheckIn(persisted.content))
        assertEquals(
            listOf(EmergencyIntelligence.ResourceNeed.MEDICAL_TRAUMA, EmergencyIntelligence.ResourceNeed.SEARCH_EXTRACTION),
            EmergencyIntelligence.extractResourceNeeds("MEDICAL", "People trapped under debris needing ambulance"),
        )
    }
}
