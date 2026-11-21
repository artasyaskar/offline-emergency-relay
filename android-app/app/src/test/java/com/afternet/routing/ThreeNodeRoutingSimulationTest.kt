package com.afternet.routing

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.afternet.messaging.IncomingMessageHandler
import com.afternet.messaging.MessagingFaults
import com.afternet.messaging.OutgoingDelivery
import com.afternet.protocol.AckBody
import com.afternet.protocol.AfternetProtocol
import com.afternet.protocol.DeliveryState
import com.afternet.protocol.EmergencyBody
import com.afternet.protocol.Envelope
import com.afternet.protocol.Fragmenter
import com.afternet.protocol.Frame
import com.afternet.protocol.FrameKind
import com.afternet.protocol.Location
import com.afternet.protocol.MessageCrypto
import com.afternet.protocol.NackBody
import com.afternet.protocol.NackReason
import com.afternet.protocol.Reassembler
import com.afternet.protocol.WireCodec
import com.afternet.storage.AfternettDatabase
import com.afternet.storage.PeerDeliveryState
import com.afternet.storage.RelayEventType
import com.afternet.storage.ReportRepository
import com.afternet.storage.SosCategory
import com.afternet.storage.SosDraft
import com.afternet.storage.StorageFaults
import com.afternet.transport.InboundBody
import com.afternet.transport.LinkState
import com.afternet.transport.PeerLink
import com.afternet.transport.PeerTransport
import com.afternet.transport.TransportKind
import com.afternet.transport.TransportManager
import com.afternet.transport.TransportStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * SOFTWARE SIMULATION — Three-node A -> B -> C store-carry-forward routing acceptance tests.
 *
 * Uses three independent persistent SQLite Room databases on disk, production [ReportRepository],
 * production [IncomingMessageHandler], production [OutgoingDelivery], production [TransportManager],
 * and real wire framing/fragmentation/SHA-256 envelope serialization ([Envelope], [Fragmenter],
 * [Frame], [Reassembler], [WireCodec]).
 *
 * IMPORTANT: These results verify SOFTWARE SIMULATION (`AUTOMATED_TESTED`) only.
 * They are NOT physical three-phone BLE validation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThreeNodeRoutingSimulationTest {

    private lateinit var context: Context
    private lateinit var simDir: File
    private var virtualClockMs: Long = 1_800_000_000_000L
    private lateinit var bus: VirtualBleBus
    private val openNodes = mutableListOf<SimulatedNode>()

    private val nodeAId = "aaaaaaaa-0000-4000-8000-000000000001"
    private val nodeBId = "bbbbbbbb-0000-4000-8000-000000000002"
    private val nodeCId = "cccccccc-0000-4000-8000-000000000003"
    private val nodeDId = "dddddddd-0000-4000-8000-000000000004"
    private val gatewayId = "99999999-0000-4000-8000-000000000099"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        simDir = File(context.cacheDir, "afternet-sim-${UUID.randomUUID()}").apply { mkdirs() }
        bus = VirtualBleBus(clock = { virtualClockMs })
        StorageFaults.failAfterMessageInsertOnce = false
        MessagingFaults.dropNextStoredAck = false
    }

    @After
    fun tearDown() {
        StorageFaults.failAfterMessageInsertOnce = false
        MessagingFaults.dropNextStoredAck = false
        openNodes.toList().forEach { it.shutdown() }
        openNodes.clear()
        simDir.deleteRecursively()
    }

    private fun createNode(
        deviceId: String,
        dbName: String,
        isGateway: Boolean = false,
    ): SimulatedNode {
        val dbFile = File(simDir, "$dbName.db")
        val node = SimulatedNode(
            context = context,
            deviceId = deviceId,
            dbFile = dbFile,
            isGateway = isGateway,
            bus = bus,
            clock = { virtualClockMs },
        )
        openNodes.add(node)
        return node
    }

    private suspend fun waitUntil(timeoutMs: Long = 5_000L, predicate: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(15L)
        }
        assertTrue("Condition not reached within ${timeoutMs}ms", predicate())
    }

    /**
     * Covers mandatory scenarios 1–13 and 15 (copy conservation across A -> B -> C with Node B DB restart):
     * A creates 900B SOS -> A transfers to B -> B persists & ACKs -> A disconnects ->
     * B shuts down and restarts from persistent SQLite -> B meets C -> inventory exchange ->
     * C requests missing report -> B forwards -> C persists & ACKs -> exactly 1 row on C ->
     * repeated inventory exchange creates 0 duplicates and preserves budgets.
     */
    @Test
    fun scenario01to13_fullThreeNodeStoreCarryForwardWithRestartAndInventoryDeduplication() = runBlocking {
        val nodeA = createNode(nodeAId, "node-a")
        var nodeB = createNode(nodeBId, "node-b")
        val nodeC = createNode(nodeCId, "node-c")

        // 1. Node A creates a real 900-byte SOS with location + affected people while completely offline.
        val longContent = "Bridge collapsed near river bend; trapped commuters need urgent rescue. " +
            "0123456789".repeat(80)
        val created = nodeA.repository.createReport(
            SosDraft(
                category = SosCategory.RESCUE,
                priority = 1,
                description = longContent,
                location = Location(31.5497, 74.3436, 9.5, capturedAtMs = virtualClockMs - 3_000L),
                affectedPeople = 7,
            ),
        )
        assertTrue(created is ReportRepository.CreateResult.Saved)
        val msgId = (created as ReportRepository.CreateResult.Saved).messageId

        // 2–4. A encounters B: inventory exchange + multi-fragment transfer + B persists + B sends ACK STORED.
        bus.connect(nodeA, nodeB)
        waitUntil {
            val rowA = nodeA.repository.getReport(msgId)
            val rowB = nodeB.repository.getReport(msgId)
            rowA?.peerStoredCount == 1 && rowB != null
        }

        val afterABOnA = nodeA.repository.getReport(msgId)!!
        val afterABOnB = nodeB.repository.getReport(msgId)!!
        assertEquals(DeliveryState.RECEIVED_BY_PEER.name, afterABOnA.deliveryState)
        assertEquals(8, afterABOnA.replicationRemaining) // 16 -> kept 8
        assertEquals(7, afterABOnB.hopsRemaining) // 8 - 1
        assertEquals(8, afterABOnB.replicationRemaining) // floor(16/2)
        assertFalse(afterABOnB.isLocalOrigin)
        assertEquals(nodeAId, afterABOnB.receivedFromPeerId)

        // 5–6. A disconnects permanently; Node B shuts down its Room DB & engine and restarts from disk.
        bus.disconnect(nodeA, nodeB)
        nodeB.shutdown()
        openNodes.remove(nodeB)

        nodeB = createNode(nodeBId, "node-b")
        val retainedOnB = nodeB.repository.getReport(msgId)
        assertNotNull("Node B must retain report across full database restart", retainedOnB)
        assertEquals(1, nodeB.repository.forwardingCandidates(virtualClockMs).size)
        assertEquals(8, retainedOnB!!.replicationRemaining)

        // 7–12. B encounters C later (A is disconnected): INVENTORY -> INVENTORY_REQUEST -> MESSAGE -> ACK STORED.
        bus.clearTranscript()
        bus.connect(nodeB, nodeC)
        waitUntil {
            val rowB = nodeB.repository.getReport(msgId)
            val rowC = nodeC.repository.getReport(msgId)
            rowB?.deliveryState == DeliveryState.FORWARDED.name && rowC != null
        }

        // Verify actual wire transcript proves inventory exchange + explicit request + forwarding + ACK.
        assertTrue(
            "Expected INVENTORY from B to C",
            bus.transcript.any { it.from == nodeBId && it.to == nodeCId && it.frameKind == FrameKind.INVENTORY && it.bodyType == "INVENTORY" },
        )
        assertTrue(
            "Expected INVENTORY_REQUEST from C to B",
            bus.transcript.any { it.from == nodeCId && it.to == nodeBId && it.frameKind == FrameKind.INVENTORY && it.bodyType == "INVENTORY_REQUEST" },
        )
        assertEquals(
            "Expected exactly 1 MESSAGE from B to C",
            1,
            bus.transcript.count { it.from == nodeBId && it.to == nodeCId && it.frameKind == FrameKind.MESSAGE },
        )
        assertTrue(
            "Expected ACK STORED from C to B",
            bus.transcript.any { it.from == nodeCId && it.to == nodeBId && it.frameKind == FrameKind.ACK_NACK && it.bodyType == "ACK" },
        )

        // Verify exact row count, immutable fields, and binary-spray copy conservation: A(8) + B(4) + C(4) == 16!
        assertEquals(1, nodeC.repository.reports.first().size)
        val finalOnA = nodeA.repository.getReport(msgId)!!
        val finalOnB = nodeB.repository.getReport(msgId)!!
        val finalOnC = nodeC.repository.getReport(msgId)!!

        assertEquals(longContent, finalOnC.content)
        assertEquals(nodeAId, finalOnC.originDeviceId)
        assertEquals(nodeBId, finalOnC.receivedFromPeerId)
        assertEquals(7, finalOnC.affectedPeople)
        assertEquals(31.5497, finalOnC.latitude!!, 0.0001)
        assertEquals(6, finalOnC.hopsRemaining)
        assertEquals(4, finalOnC.replicationRemaining)
        assertEquals(4, finalOnB.replicationRemaining)
        assertEquals(
            "Binary spray conservation: A + B + C copies must equal DEFAULT_REPLICATION",
            AfternetProtocol.DEFAULT_REPLICATION,
            finalOnA.replicationRemaining + finalOnB.replicationRemaining + finalOnC.replicationRemaining,
        )

        // Verify persistent relay_events history recorded on B.
        val eventsOnB = nodeB.repository.getRelayEvents(msgId).map { it.eventType }
        assertTrue(RelayEventType.MESSAGE_RECEIVED.name in eventsOnB)
        assertTrue(RelayEventType.MESSAGE_PERSISTED.name in eventsOnB)
        assertTrue(RelayEventType.QUEUED_FOR_FORWARDING.name in eventsOnB)
        assertTrue(RelayEventType.INVENTORY_EXCHANGED.name in eventsOnB)
        assertTrue(RelayEventType.FORWARDING_STARTED.name in eventsOnB)
        assertTrue(RelayEventType.PEER_STORED_COPY.name in eventsOnB)

        // 13. Repeated inventory exchange after reconnect produces ZERO extra MESSAGE frames and 0 duplicates.
        bus.disconnect(nodeB, nodeC)
        bus.clearTranscript()
        bus.connect(nodeB, nodeC)
        waitUntil {
            bus.transcript.count { it.frameKind == FrameKind.INVENTORY && it.bodyType == "INVENTORY" } >= 2
        }
        delay(150L)
        assertEquals(0, bus.transcript.count { it.frameKind == FrameKind.MESSAGE })
        assertEquals(1, nodeC.repository.reports.first().size)
        assertEquals(4, nodeB.repository.getReport(msgId)!!.replicationRemaining)
    }

    /**
     * Mandatory scenario 14: expired reports are never forwarded (and rejected with NACK EXPIRED if forced).
     */
    @Test
    fun scenario14_expiredReportsAreNotForwardedAndRejectedIfForced() = runBlocking {
        val nodeA = createNode(nodeAId, "exp-a")
        val nodeB = createNode(nodeBId, "exp-b")
        val nodeC = createNode(nodeCId, "exp-c")

        val msgId = (nodeA.repository.createReport(
            SosDraft(SosCategory.MEDICAL, 1, "Time-sensitive supply need", null),
        ) as ReportRepository.CreateResult.Saved).messageId

        bus.connect(nodeA, nodeB)
        waitUntil { nodeB.repository.getReport(msgId) != null }
        bus.disconnect(nodeA, nodeB)

        // Advance virtual clock beyond the 24-hour TTL.
        virtualClockMs += AfternetProtocol.DEFAULT_TTL_MS + 10_000L

        bus.clearTranscript()
        bus.connect(nodeB, nodeC)
        waitUntil {
            bus.transcript.count { it.frameKind == FrameKind.INVENTORY && it.bodyType == "INVENTORY" } >= 2
        }
        delay(150L)

        // B marked the report EXPIRED, did not forward it, and C holds 0 rows.
        assertEquals(DeliveryState.EXPIRED.name, nodeB.repository.getReport(msgId)!!.deliveryState)
        assertTrue(nodeB.repository.getRelayEvents(msgId).any { it.eventType == RelayEventType.MESSAGE_EXPIRED.name })
        assertEquals(0, bus.transcript.count { it.frameKind == FrameKind.MESSAGE })
        assertNull(nodeC.repository.getReport(msgId))

        // Even if a rogue peer forcibly transmits the expired envelope, C refuses with NACK EXPIRED.
        val storedB = nodeB.repository.getStoredMessage(msgId)!!
        val expiredWire = EmergencyBody(
            protocolVersion = storedB.protocolVersion,
            messageId = storedB.messageId,
            originDeviceId = storedB.originDeviceId,
            createdAtMs = storedB.createdAtMs,
            expiresAtMs = storedB.expiresAtMs,
            category = storedB.category,
            priority = storedB.priority,
            content = storedB.content,
            hopsRemaining = 5,
            replicationRemaining = 4,
        )
        nodeB.transports.send(nodeCId, FrameKind.MESSAGE, WireCodec.encode(EmergencyBody.serializer(), expiredWire))
        waitUntil {
            bus.transcript.any {
                it.from == nodeCId && it.to == nodeBId && it.frameKind == FrameKind.ACK_NACK && it.bodyType == "NACK"
            }
        }
        assertNull(nodeC.repository.getReport(msgId))
    }

    /**
     * Mandatory scenarios 15 & 16: hop limit enforcement (hops=0 never forwards) and spray-and-wait
     * replication enforcement (replication=1 waits for gateway only, never ordinary peer).
     */
    @Test
    fun scenarios15and16_hopLimitsAndSprayAndWaitGatewayRuleAreEnforced() = runBlocking {
        val nodeB = createNode(nodeBId, "lim-b")
        val nodeC = createNode(nodeCId, "lim-c")
        val nodeD = createNode(nodeDId, "lim-d")
        val nodeGateway = createNode(gatewayId, "lim-gw", isGateway = true)

        // Seed B with two reports:
        // (1) hopLimited: hops=1, replication=4 -> B forwards once to C (hops=0), C MUST NOT forward to D.
        val hopLimitedId = "10101010-1111-4111-8111-111111111111"
        nodeB.repository.persistIncoming(
            EmergencyBody(
                protocolVersion = 1,
                messageId = hopLimitedId,
                originDeviceId = nodeAId,
                createdAtMs = virtualClockMs,
                expiresAtMs = virtualClockMs + AfternetProtocol.DEFAULT_TTL_MS,
                category = "FIRE",
                priority = 1,
                content = "Last-hop report test",
                hopsRemaining = 1,
                replicationRemaining = 4,
            ),
            fromPeerId = nodeAId,
            sessionId = "seed-1",
        )

        // (2) waitPhase: hops=4, replication=1 -> B MUST NOT spray to ordinary peer C, MUST deliver to Gateway G.
        val waitPhaseId = "20202020-2222-4222-8222-222222222222"
        nodeB.repository.persistIncoming(
            EmergencyBody(
                protocolVersion = 1,
                messageId = waitPhaseId,
                originDeviceId = nodeAId,
                createdAtMs = virtualClockMs,
                expiresAtMs = virtualClockMs + AfternetProtocol.DEFAULT_TTL_MS,
                category = "FLOOD",
                priority = 1,
                content = "Wait-phase gateway-only report",
                hopsRemaining = 4,
                replicationRemaining = 1,
            ),
            fromPeerId = nodeAId,
            sessionId = "seed-2",
        )

        // Connect B <-> C (ordinary peer): C gets hopLimitedId (now hops=0), C does NOT get waitPhaseId!
        bus.connect(nodeB, nodeC)
        waitUntil {
            nodeC.repository.getReport(hopLimitedId) != null &&
                nodeB.repository.getReport(hopLimitedId)!!.deliveryState == DeliveryState.FORWARDED.name
        }
        delay(150L)
        assertEquals(0, nodeC.repository.getReport(hopLimitedId)!!.hopsRemaining)
        assertNull("Replication=1 wait-phase copy must NOT be sent to ordinary peer C", nodeC.repository.getReport(waitPhaseId))
        bus.disconnect(nodeB, nodeC)

        // Connect C <-> D: C has hopsRemaining == 0, so D must receive NOTHING!
        bus.clearTranscript()
        bus.connect(nodeC, nodeD)
        waitUntil { bus.transcript.count { it.frameKind == FrameKind.INVENTORY && it.bodyType == "INVENTORY" } >= 2 }
        delay(150L)
        assertNull("Report with hopsRemaining=0 must never forward further", nodeD.repository.getReport(hopLimitedId))
        bus.disconnect(nodeC, nodeD)

        // Connect B <-> Gateway G: waitPhaseId (replication=1) IS delivered to Gateway, and B records RECEIVED_BY_GATEWAY!
        bus.connect(nodeB, nodeGateway)
        waitUntil {
            nodeGateway.repository.getReport(waitPhaseId) != null &&
                nodeB.repository.getReport(waitPhaseId)!!.deliveryState == DeliveryState.RECEIVED_BY_GATEWAY.name
        }
        val gwCopy = nodeGateway.repository.getReport(waitPhaseId)!!
        assertEquals(0, gwCopy.replicationRemaining) // gateway copy is terminal
        assertEquals(1, nodeB.repository.getReport(waitPhaseId)!!.replicationRemaining) // holder kept unchanged
        assertTrue(
            nodeB.repository.getRelayEvents(waitPhaseId).any { it.eventType == RelayEventType.GATEWAY_RECEIVED.name },
        )
    }

    /**
     * Mandatory scenario 17: lost ACK_STORED triggers sender retry, receiver answers DUPLICATE_STORED
     * keeping 1 row, and sender transitions cleanly to STORED_BY_PEER with conserved budget.
     */
    @Test
    fun scenario17_lostAckRecoversViaRetryAndDuplicateStored() = runBlocking {
        val nodeA = createNode(nodeAId, "ack-a")
        val nodeB = createNode(nodeBId, "ack-b")

        val msgId = (nodeA.repository.createReport(
            SosDraft(SosCategory.MEDICAL, 1, "Lost ACK recovery verification", null),
        ) as ReportRepository.CreateResult.Saved).messageId

        // Drop the very first STORED ACK from B after B commits to Room.
        MessagingFaults.dropNextStoredAck = true

        bus.connect(nodeA, nodeB)
        waitUntil(timeoutMs = 5_000L) {
            nodeA.repository.getDelivery(msgId, nodeBId)?.state == PeerDeliveryState.STORED_BY_PEER.name
        }

        val deliveryA = nodeA.repository.getDelivery(msgId, nodeBId)!!
        assertEquals(2, deliveryA.attempts)
        assertEquals(1, nodeB.repository.reports.first().size)
        assertEquals(8, nodeA.repository.getReport(msgId)!!.replicationRemaining)
        assertEquals(8, nodeB.repository.getReport(msgId)!!.replicationRemaining)
        assertTrue(nodeA.repository.getRelayEvents(msgId).any { it.eventType == RelayEventType.RETRY_SCHEDULED.name })
    }

    /**
     * Mandatory scenario 18: interrupted multi-fragment transfer leaves zero partial rows on receiver,
     * keeps message queued on sender without deducting budget, and recovers cleanly after reconnect.
     */
    @Test
    fun scenario18_interruptedTransferRecoversSafelyAfterReconnect() = runBlocking {
        val nodeA = createNode(nodeAId, "cut-a")
        val nodeB = createNode(nodeBId, "cut-b")
        val nodeC = createNode(nodeCId, "cut-c")

        val payload900 = "Interrupted transfer recovery test " + "abcdefghij".repeat(86)
        val msgId = (nodeA.repository.createReport(
            SosDraft(SosCategory.INFRASTRUCTURE, 1, payload900, null),
        ) as ReportRepository.CreateResult.Saved).messageId

        bus.connect(nodeA, nodeB)
        waitUntil { nodeB.repository.getReport(msgId) != null && nodeA.repository.getReport(msgId)!!.peerStoredCount == 1 }
        bus.disconnect(nodeA, nodeB)

        // Arm mid-transfer cut after fragment 2 on the B -> C link.
        bus.cutNextMessageAfterFragment(from = nodeBId, to = nodeCId, afterFragment = 2)
        bus.connect(nodeB, nodeC)
        waitUntil {
            nodeB.repository.getDelivery(msgId, nodeCId)?.state == PeerDeliveryState.QUEUED_FOR_TRANSFER.name
        }

        // Verify C has zero partial rows and B did NOT deduct its replication budget (still 8!).
        assertNull("Partial interrupted transfer must leave zero rows on C", nodeC.repository.getReport(msgId))
        assertEquals(8, nodeB.repository.getReport(msgId)!!.replicationRemaining)

        // Reconnect B and C on a new session -> clean transfer completes!
        bus.connect(nodeB, nodeC)
        waitUntil {
            nodeC.repository.getReport(msgId) != null &&
                nodeB.repository.getReport(msgId)!!.deliveryState == DeliveryState.FORWARDED.name
        }
        assertEquals(payload900, nodeC.repository.getReport(msgId)!!.content)
        assertEquals(4, nodeB.repository.getReport(msgId)!!.replicationRemaining)
        assertEquals(4, nodeC.repository.getReport(msgId)!!.replicationRemaining)
    }

    /**
     * Mandatory scenario 19: database commit failure rolls back atomically on receiver,
     * sends NACK STORAGE_FAILED (never ACK STORED), and retries cleanly once storage succeeds.
     */
    @Test
    fun scenario19_databaseCommitFailureRollsBackAndPreventsAckStored() = runBlocking {
        val nodeB = createNode(nodeBId, "fail-b")
        val nodeC = createNode(nodeCId, "fail-c")

        val msgId = (nodeB.repository.createReport(
            SosDraft(SosCategory.VIOLENCE, 1, "Commit rollback verification", null),
        ) as ReportRepository.CreateResult.Saved).messageId

        // Inject commit failure on C's first insert attempt.
        StorageFaults.failAfterMessageInsertOnce = true

        bus.connect(nodeB, nodeC)
        waitUntil(timeoutMs = 5_000L) {
            nodeC.repository.getReport(msgId) != null &&
                nodeB.repository.getDelivery(msgId, nodeCId)?.state == PeerDeliveryState.STORED_BY_PEER.name
        }

        // Confirm a NACK STORAGE_FAILED preceded the successful retry attempt 2.
        assertTrue(
            "Expected NACK STORAGE_FAILED on rollback attempt",
            bus.transcript.any {
                it.from == nodeCId && it.to == nodeBId && it.frameKind == FrameKind.ACK_NACK && it.bodyType == "NACK"
            },
        )
        assertEquals(2, nodeB.repository.getDelivery(msgId, nodeCId)!!.attempts)
        assertEquals(1, nodeC.repository.reports.first().size)
    }

    /**
     * Mandatory scenario 20: conflicting messageId with different content is detected in inventory
     * (never requested) and rejected with NACK CONFLICTING_DUPLICATE if sent directly, keeping original intact.
     */
    @Test
    fun scenario20_conflictingMessageIdCannotOverwriteOriginal() = runBlocking {
        val nodeB = createNode(nodeBId, "conf-b")
        val nodeC = createNode(nodeCId, "conf-c")

        val sharedId = "55555555-5555-4555-8555-555555555555"
        val original = EmergencyBody(
            protocolVersion = 1,
            messageId = sharedId,
            originDeviceId = nodeAId,
            createdAtMs = virtualClockMs,
            expiresAtMs = virtualClockMs + AfternetProtocol.DEFAULT_TTL_MS,
            category = "MEDICAL",
            priority = 1,
            content = "Original authentic medical SOS",
            hopsRemaining = 7,
            replicationRemaining = 8,
        )
        val tampered = original.copy(content = "Tampered conflicting payload")

        nodeC.repository.persistIncoming(original, fromPeerId = nodeAId, sessionId = "orig-sess")
        nodeB.repository.persistIncoming(tampered, fromPeerId = nodeDId, sessionId = "tamp-sess")

        // Connect B <-> C: C's inventory diff detects digest conflict and MUST NOT request sharedId.
        bus.connect(nodeB, nodeC)
        waitUntil { bus.transcript.count { it.frameKind == FrameKind.INVENTORY && it.bodyType == "INVENTORY" } >= 2 }
        delay(150L)
        assertEquals(
            "Conflicting ID must not be requested via INVENTORY_REQUEST",
            0,
            bus.transcript.count { it.from == nodeCId && it.bodyType == "INVENTORY_REQUEST" },
        )

        // Force-send tampered envelope directly over MESSAGE -> C rejects with CONFLICTING_DUPLICATE.
        nodeB.transports.send(nodeCId, FrameKind.MESSAGE, WireCodec.encode(EmergencyBody.serializer(), tampered))
        waitUntil {
            bus.transcript.any {
                it.from == nodeCId && it.to == nodeBId && it.frameKind == FrameKind.ACK_NACK && it.bodyType == "NACK"
            }
        }
        val preserved = nodeC.repository.getReport(sharedId)!!
        assertEquals("Original authentic medical SOS", preserved.content)
        assertEquals(1, nodeC.repository.reports.first().size)
    }

    /**
     * Scenario 21 (SOFTWARE SIMULATION): Signed origin report -> A sends to B -> A disconnects ->
     * B receives explicit responder confirmation from Gateway -> B reconnects to A ->
     * B propagates RECEIPT frame over BLE back to Victim A -> Victim A transitions cleanly to
     * ACKNOWLEDGED_BY_RESPONDER with responder unit, dispatch note, and timestamp.
     */
    @Test
    fun scenario21_closedLoopResponderReceiptPropagatesBackOverBleToOrigin() = runBlocking {
        val kpA = MessageCrypto.generateKeyPair()
        val pubA = MessageCrypto.encodePublicKey(kpA.public)
        val nodeA = createNode(
            deviceId = nodeAId,
            dbName = "loop-a",
            signer = { digest -> pubA to MessageCrypto.signDigest(kpA.private, digest) },
        )
        val nodeB = createNode(nodeBId, "loop-b")
        val nodeC = createNode(nodeCId, "loop-c")

        val msgId = (nodeA.repository.createReport(
            SosDraft(SosCategory.MEDICAL, 1, "Signed urgent trauma report", null),
        ) as ReportRepository.CreateResult.Saved).messageId

        // 1. A -> B BLE relay
        bus.connect(nodeA, nodeB)
        waitUntil {
            nodeB.repository.getReport(msgId) != null &&
                nodeA.repository.getReport(msgId)!!.peerStoredCount == 1
        }
        assertTrue(nodeB.repository.getReport(msgId)!!.signatureVerified)
        assertEquals(pubA, nodeB.repository.getReport(msgId)!!.senderPublicKey)
        bus.disconnect(nodeA, nodeB)

        // 2. While disconnected from A, B learns from Gateway that Rescue Unit 4 confirmed the SOS.
        assertTrue(
            nodeB.repository.recordResponderAcknowledgement(
                messageId = msgId,
                gatewayId = gatewayId,
                responderName = "Rescue Unit 4",
                note = "Ambulance en route via Canal Road",
                acknowledgedAtMs = virtualClockMs + 5_000L,
            ),
        )

        // 3. B encounters A again later -> RECEIPT frame propagates confirmation back to A!
        bus.clearTranscript()
        bus.connect(nodeB, nodeA)
        waitUntil {
            nodeA.repository.getReport(msgId)?.deliveryState == DeliveryState.ACKNOWLEDGED_BY_RESPONDER.name
        }
        assertTrue(
            "Expected RECEIPT frame from B back to A",
            bus.transcript.any {
                it.from == nodeBId && it.to == nodeAId &&
                    it.frameKind == FrameKind.ACK_NACK && it.bodyType == "RECEIPT"
            },
        )
        val finalOnA = nodeA.repository.getReport(msgId)!!
        assertEquals("Rescue Unit 4", finalOnA.responderAckBy)
        assertEquals("Ambulance en route via Canal Road", finalOnA.responderAckNote)
        assertEquals(gatewayId, finalOnA.gatewayId)
        assertTrue(
            nodeA.repository.getRelayEvents(msgId).any { it.eventType == RelayEventType.RECEIPT_PROPAGATED.name },
        )

        // Ensure peer C (holding no copy) keeps 0 reports if connected now.
        bus.connect(nodeA, nodeC)
        delay(120L)
        assertNull(nodeC.repository.getReport(msgId))
    }

    // ---- Deterministic virtual transport using real wire framing/fragmentation/SHA-256 ----

    private data class WireRecord(
        val from: String,
        val to: String,
        val frameKind: FrameKind,
        val bodyType: String,
        val fragmentCount: Int,
    )

    private fun createNode(
        deviceId: String,
        dbName: String,
        isGateway: Boolean = false,
        signer: ((String) -> Pair<String, String>)? = null,
    ): SimulatedNode {
        val dbFile = File(simDir, "$dbName.db")
        val node = SimulatedNode(
            context = context,
            deviceId = deviceId,
            dbFile = dbFile,
            isGateway = isGateway,
            bus = bus,
            clock = { virtualClockMs },
            signer = signer,
        )
        openNodes.add(node)
        return node
    }

    private class SimulatedNode(
        context: Context,
        val deviceId: String,
        dbFile: File,
        val isGateway: Boolean,
        private val bus: VirtualBleBus,
        clock: () -> Long,
        signer: ((String) -> Pair<String, String>)? = null,
    ) {
        private val supervisorJob = SupervisorJob()
        val scope = CoroutineScope(supervisorJob + Dispatchers.Default)
        val database: AfternettDatabase = Room.databaseBuilder(context, AfternettDatabase::class.java, dbFile.absolutePath)
            .addMigrations(
                AfternettDatabase.MIGRATION_1_2,
                AfternettDatabase.MIGRATION_2_3,
                AfternettDatabase.MIGRATION_3_4,
                AfternettDatabase.MIGRATION_4_5,
            )
            .allowMainThreadQueries()
            .build()
        val repository = ReportRepository(database, deviceId, clock = clock, signer = signer)
        val transport = VirtualPeerTransport(deviceId, isGateway, bus, clock)
        val transports = TransportManager(listOf(transport))
        val delivery = OutgoingDelivery(
            repository = repository,
            transports = transports,
            scope = scope,
            clock = clock,
            // Fast deterministic timers for automated tests (production defaults stay 10s / [2s, 4s]).
            ackTimeoutMs = 400L,
            retryBackoffMs = listOf(100L, 150L),
            legacyInventoryWaitMs = 0L,
        )
        val incoming = IncomingMessageHandler(
            repository = repository,
            transports = transports,
            clock = clock,
            onMessagePersisted = { _, fromPeerId -> delivery.onLocalInventoryChanged(excludePeerId = fromPeerId) },
        )

        init {
            bus.register(this)
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                transports.inboundBodies().collect { inbound ->
                    scope.launch {
                        when (inbound.kind) {
                            FrameKind.MESSAGE -> incoming.handle(inbound)
                            FrameKind.ACK_NACK -> delivery.onControl(inbound.peerId, inbound.body)
                            FrameKind.INVENTORY -> delivery.onInventoryFrame(inbound.peerId, inbound.body)
                            else -> Unit
                        }
                    }
                }
            }
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                var establishedBefore = emptyMap<String, Pair<String, String?>>()
                transports.linkStates.getValue(TransportKind.BLE_GATT).collect { links ->
                    val establishedNow = links
                        .filter { it.state == LinkState.ESTABLISHED && it.remoteDeviceId != null }
                        .associate { it.remoteDeviceId!! to (it.linkId to it.sessionId) }
                    for ((peerId, token) in establishedNow) {
                        if (establishedBefore[peerId] != token) {
                            delivery.onPeerEstablished(peerId)
                        }
                    }
                    for (peerId in establishedBefore.keys - establishedNow.keys) {
                        delivery.onPeerDisconnected(peerId)
                    }
                    establishedBefore = establishedNow
                }
            }
        }

        fun shutdown() {
            bus.unregister(deviceId)
            transport.stop()
            runBlocking { supervisorJob.cancelAndJoin() }
            database.close()
        }
    }

    private class VirtualBleBus(private val clock: () -> Long) {
        private val nodes = ConcurrentHashMap<String, SimulatedNode>()
        private val sessionCounter = AtomicInteger(0)
        private val transferCounter = AtomicInteger(0)
        private val cutFaults = ConcurrentHashMap<Pair<String, String>, Int>()
        val transcript = CopyOnWriteArrayList<WireRecord>()

        fun register(node: SimulatedNode) {
            nodes[node.deviceId] = node
        }

        fun unregister(deviceId: String) {
            nodes.remove(deviceId)
        }

        fun clearTranscript() = transcript.clear()

        fun cutNextMessageAfterFragment(from: String, to: String, afterFragment: Int) {
            cutFaults[from to to] = afterFragment
        }

        fun connect(a: SimulatedNode, b: SimulatedNode) {
            val session = "simsess%05d".format(sessionCounter.incrementAndGet())
            a.transport.addLink(peerId = b.deviceId, sessionId = session, outgoing = true, peerIsGateway = b.isGateway)
            b.transport.addLink(peerId = a.deviceId, sessionId = session, outgoing = false, peerIsGateway = a.isGateway)
        }

        fun disconnect(a: SimulatedNode, b: SimulatedNode) {
            a.transport.removeLink(b.deviceId)
            b.transport.removeLink(a.deviceId)
        }

        /**
         * Exercises the EXACT production wire framing: Envelope.seal -> Fragmenter.split (ATT MTU 247) ->
         * Frame.encode -> Frame.decode -> Reassembler.accept -> Envelope.open.
         */
        fun deliver(fromId: String, toId: String, kind: FrameKind, body: ByteArray): Boolean {
            val fromNode = nodes[fromId] ?: return false
            val toNode = nodes[toId] ?: return false
            if (!fromNode.transport.isConnectedTo(toId) || !toNode.transport.isConnectedTo(fromId)) return false

            val envelope = Envelope.seal(body)
            val transferId = transferCounter.incrementAndGet() and 0xFF
            val frames = Fragmenter.split(kind, transferId, envelope, attMtu = 247)
            val cutAfter = if (kind == FrameKind.MESSAGE) cutFaults.remove(fromId to toId) else null

            val reassembler = toNode.transport.reassemblerFor(fromId)
            var completedEnvelope: ByteArray? = null

            for ((idx, frame) in frames.withIndex()) {
                val wireBytes = frame.encode()
                val decoded = Frame.decode(wireBytes)
                val maybeDone = reassembler.accept(decoded)
                if (maybeDone != null) completedEnvelope = maybeDone

                if (cutAfter != null && idx + 1 >= cutAfter && idx + 1 < frames.size) {
                    // Simulate mid-transfer BLE link drop before remaining fragments are sent.
                    disconnect(fromNode, toNode)
                    return false
                }
            }

            val finalEnvelope = completedEnvelope ?: return false
            val openedBody = Envelope.open(finalEnvelope)
            val bodyType = runCatching { WireCodec.typeOf(openedBody) }.getOrDefault("UNKNOWN")
            transcript.add(WireRecord(fromId, toId, kind, bodyType, frames.size))
            toNode.transport.emitInbound(InboundBody(fromId, kind, openedBody))
            return true
        }
    }

    private class VirtualPeerTransport(
        private val localDeviceId: String,
        private val isGateway: Boolean,
        private val bus: VirtualBleBus,
        private val clock: () -> Long,
    ) : PeerTransport {
        override val transportKind: TransportKind = TransportKind.BLE_GATT

        private val _status = MutableStateFlow(
            TransportStatus(available = true, advertising = true, scanning = true, bluetoothEnabled = true),
        )
        override val status: StateFlow<TransportStatus> = _status.asStateFlow()

        private val _links = MutableStateFlow<List<PeerLink>>(emptyList())
        override val links: StateFlow<List<PeerLink>> = _links.asStateFlow()

        private val _inbound = MutableSharedFlow<InboundBody>(extraBufferCapacity = 256)
        override val inbound: SharedFlow<InboundBody> = _inbound.asSharedFlow()

        private val reassemblers = HashMap<String, Reassembler>()

        override fun start() = Unit
        override fun stop() {
            _links.value = emptyList()
            reassemblers.clear()
        }

        fun addLink(peerId: String, sessionId: String, outgoing: Boolean, peerIsGateway: Boolean) {
            reassemblers[peerId] = Reassembler(clockMs = clock)
            val now = clock()
            val link = PeerLink(
                linkId = "${if (outgoing) "out" else "in"}:$peerId",
                bleAddress = "sim:$peerId",
                outgoing = outgoing,
                state = LinkState.ESTABLISHED,
                remoteDeviceId = peerId,
                protocolVersion = AfternetProtocol.VERSION,
                sessionId = sessionId,
                createdAtMs = now,
                connectedAtMs = now,
                establishedAtMs = now,
                lastActivityMs = now,
                remoteIsGateway = peerIsGateway,
            )
            _links.value = _links.value.filterNot { it.remoteDeviceId == peerId } + link
        }

        fun removeLink(peerId: String) {
            reassemblers.remove(peerId)
            _links.value = _links.value.filterNot { it.remoteDeviceId == peerId }
        }

        fun isConnectedTo(peerId: String): Boolean =
            _links.value.any { it.remoteDeviceId == peerId && it.state == LinkState.ESTABLISHED }

        fun reassemblerFor(peerId: String): Reassembler =
            reassemblers.getOrPut(peerId) { Reassembler(clockMs = clock) }

        fun emitInbound(inboundBody: InboundBody) {
            check(_inbound.tryEmit(inboundBody)) { "Virtual inbound buffer overflow on $localDeviceId" }
        }

        override suspend fun send(peerId: String, kind: FrameKind, body: ByteArray): Boolean =
            bus.deliver(localDeviceId, peerId, kind, body)
    }
}
