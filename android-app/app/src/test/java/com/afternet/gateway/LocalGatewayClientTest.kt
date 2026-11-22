package com.afternet.gateway

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.afternet.protocol.AfternetProtocol
import com.afternet.protocol.DeliveryState
import com.afternet.protocol.EmergencyBody
import com.afternet.protocol.MessageCrypto
import com.afternet.storage.AfternettDatabase
import com.afternet.storage.RelayEventType
import com.afternet.storage.ReportRepository
import com.afternet.storage.SosCategory
import com.afternet.storage.SosDraft
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalGatewayClientTest {

    private lateinit var context: Context
    private lateinit var db: AfternettDatabase
    private lateinit var repository: ReportRepository
    private lateinit var client: LocalGatewayClient
    private lateinit var serverSocket: ServerSocket
    private lateinit var serverThread: Thread
    private val running = AtomicBoolean(false)

    private val nowMs = 1_800_000_000_000L
    private val phoneId = "cccccccc-0000-4000-8000-000000000003"
    private val originId = "aaaaaaaa-0000-4000-8000-000000000001"
    private val gatewayId = "99999999-0000-4000-8000-000000000099"
    private val receivedOnGateway = ConcurrentHashMap<String, String>()
    private val receiptsOnGateway = ConcurrentHashMap<String, String>()
    private val advisoriesOnGateway = CopyOnWriteArrayList<String>()
    private val recordedCallbackIds = CopyOnWriteArrayList<String>()
    private val recordedAdvisories = CopyOnWriteArrayList<GatewayAdvisoryPayload>()

    @Volatile
    private var rejectAllWith500 = false

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AfternettDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ReportRepository(db, phoneId, clock = { nowMs })
        client = LocalGatewayClient(
            repository = repository,
            localDeviceId = phoneId,
            clock = { nowMs },
            onResponderReceiptRecorded = { recordedCallbackIds.add(it) },
            onAdvisoriesPulled = { recordedAdvisories.addAll(it) },
        )
        receivedOnGateway.clear()
        receiptsOnGateway.clear()
        advisoriesOnGateway.clear()
        recordedCallbackIds.clear()
        recordedAdvisories.clear()
        rejectAllWith500 = false

        serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        running.set(true)
        serverThread = thread(isDaemon = true, name = "test-gateway-http") {
            while (running.get()) {
                val socket = runCatching { serverSocket.accept() }.getOrNull() ?: break
                runCatching {
                    socket.use { s ->
                        val input = BufferedInputStream(s.getInputStream())
                        val headerText = readHeaders(input)
                        val requestLine = headerText.lineSequence().firstOrNull().orEmpty()
                        val rawPath = requestLine.split(" ").getOrNull(1).orEmpty()
                        val path = rawPath.substringBefore("?")
                        val query = rawPath.substringAfter("?", "")
                        val contentLength = headerText.lineSequence()
                            .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                            ?.substringAfter(":")
                            ?.trim()
                            ?.toIntOrNull()
                            ?: 0
                        val bodyBytes = ByteArray(contentLength)
                        var offset = 0
                        while (offset < contentLength) {
                            val read = input.read(bodyBytes, offset, contentLength - offset)
                            if (read <= 0) break
                            offset += read
                        }
                        val reqBody = bodyBytes.toString(Charsets.UTF_8)

                        val (statusLine, responseJson) = when {
                            path == "/api/v1/health" -> {
                                "200 OK" to """{"status":"ok","gatewayId":"$gatewayId","stationName":"Test Command Station","protocolVersion":1,"incidentCount":${receivedOnGateway.size},"criticalHighCount":0,"acknowledgedCount":${receiptsOnGateway.size},"serverTimeMs":$nowMs}"""
                            }
                            path == "/api/v1/incidents" && rejectAllWith500 -> {
                                "500 Internal Server Error" to """{"detail":"Simulated storage error"}"""
                            }
                            path == "/api/v1/incidents" -> {
                                val obj = Json.parseToJsonElement(reqBody).jsonObject
                                val msgId = obj["messageId"]!!.jsonPrimitive.content
                                val existed = receivedOnGateway.putIfAbsent(msgId, reqBody) != null
                                val status = if (existed) "DUPLICATE_STORED" else "STORED"
                                "200 OK" to """{"status":"$status","messageId":"$msgId","deliveryState":"RECEIVED_BY_GATEWAY","gatewayId":"$gatewayId","receivedAtMs":$nowMs}"""
                            }
                            path == "/api/v1/receipts" -> {
                                val ids = query.substringAfter("messageIds=", "").split(",").filter { it.isNotBlank() }
                                val matched = ids.mapNotNull { receiptsOnGateway[it] }
                                "200 OK" to "[${matched.joinToString(",")}]"
                            }
                            path == "/api/v1/advisories" -> {
                                "200 OK" to "[${advisoriesOnGateway.joinToString(",")}]"
                            }
                            else -> "404 Not Found" to """{"detail":"Not found"}"""
                        }

                        val respBytes = responseJson.toByteArray(Charsets.UTF_8)
                        val headers = "HTTP/1.1 $statusLine\r\n" +
                            "Content-Type: application/json\r\n" +
                            "Content-Length: ${respBytes.size}\r\n" +
                            "Connection: close\r\n\r\n"
                        s.getOutputStream().apply {
                            write(headers.toByteArray(Charsets.US_ASCII))
                            write(respBytes)
                            flush()
                        }
                    }
                }
            }
        }
    }

    private fun readHeaders(input: BufferedInputStream): String {
        val out = ByteArrayOutputStream()
        var state = 0
        while (true) {
            val b = input.read()
            if (b == -1) break
            out.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> break
                b == '\r'.code -> 1
                else -> 0
            }
        }
        return out.toString(Charsets.US_ASCII.name())
    }

    @After
    fun tearDown() {
        running.set(false)
        runCatching { serverSocket.close() }
        runCatching { serverThread.join(500L) }
        db.close()
    }

    private fun baseUrl(): String = "http://127.0.0.1:${serverSocket.localPort}"

    @Test
    fun urlPolicyBlocksPublicCleartextAndAllowsLocalLanAddresses() {
        assertNull(LocalGatewayClient.normalizeLocalUrl("http://example.com:8765"))
        assertNull(LocalGatewayClient.normalizeLocalUrl("http://8.8.8.8:8765"))
        assertNotNull(LocalGatewayClient.normalizeLocalUrl("http://192.168.43.10:8765"))
        assertNotNull(LocalGatewayClient.normalizeLocalUrl("http://10.0.0.5:8765"))
        assertNotNull(LocalGatewayClient.normalizeLocalUrl("http://127.0.0.1:8765"))
        assertNotNull(LocalGatewayClient.normalizeLocalUrl("http://afternet-laptop.local:8765"))
    }

    @Test
    fun phoneSyncsLocalAndCarriedReportsAndRecordsReceivedByGateway() = runTest {
        val health = client.checkHealth(baseUrl())
        assertTrue(health is GatewayHealthResult.Online)
        assertEquals(gatewayId, (health as GatewayHealthResult.Online).health.gatewayId)

        // 1. One locally originated SOS
        val localId = (repository.createReport(
            SosDraft(SosCategory.MEDICAL, 1, "Local phone SOS", null),
        ) as ReportRepository.CreateResult.Saved).messageId

        // 2. One multi-hop carried SOS received from peer B in wait phase (replication=1)
        val carriedId = "77777777-7777-4777-8777-777777777777"
        repository.persistIncoming(
            EmergencyBody(
                protocolVersion = AfternetProtocol.VERSION,
                messageId = carriedId,
                originDeviceId = originId,
                createdAtMs = nowMs - 5_000L,
                expiresAtMs = nowMs + AfternetProtocol.DEFAULT_TTL_MS,
                category = "FLOOD",
                priority = 1,
                content = "Carried from Phone A via Phone B",
                hopsRemaining = 6,
                replicationRemaining = 1,
            ),
            fromPeerId = "bbbbbbbb-0000-4000-8000-000000000002",
            sessionId = "bc-sess",
        )

        val summary = client.syncPendingReports(baseUrl())
        assertEquals(2, summary.attempted)
        assertEquals(2, summary.stored)
        assertEquals(0, summary.failed)
        assertEquals(2, receivedOnGateway.size)

        // Verify Android Room transitioned BOTH reports to RECEIVED_BY_GATEWAY (never ACKNOWLEDGED_BY_RESPONDER)
        assertEquals(DeliveryState.RECEIVED_BY_GATEWAY.name, repository.getReport(localId)!!.deliveryState)
        assertEquals(DeliveryState.RECEIVED_BY_GATEWAY.name, repository.getReport(carriedId)!!.deliveryState)
        assertTrue(repository.getRelayEvents(carriedId).any { it.eventType == RelayEventType.GATEWAY_RECEIVED.name })

        // Subsequent sync skips already-gateway-confirmed reports (0 attempted, 0 duplicates).
        val second = client.syncPendingReports(baseUrl())
        assertEquals(0, second.attempted)
        assertEquals(2, receivedOnGateway.size)
    }

    @Test
    fun gatewayServerFailureNeverMarksReportAsReceivedByGateway() = runTest {
        rejectAllWith500 = true
        val id = (repository.createReport(
            SosDraft(SosCategory.FIRE, 1, "Failed upload test", null),
        ) as ReportRepository.CreateResult.Saved).messageId

        val summary = client.syncPendingReports(baseUrl())
        assertEquals(1, summary.attempted)
        assertEquals(0, summary.stored)
        assertEquals(1, summary.failed)
        assertEquals(DeliveryState.SAVED_LOCALLY.name, repository.getReport(id)!!.deliveryState)
    }

    @Test
    fun signedPayloadSyncsPullsResponderReceiptsAndDiscoversGatewayOverUdp() = runTest {
        val kp = MessageCrypto.generateKeyPair()
        val pub = MessageCrypto.encodePublicKey(kp.public)
        val signedRepo = ReportRepository(
            database = db,
            localDeviceId = phoneId,
            clock = { nowMs },
            signer = { digest -> pub to MessageCrypto.signDigest(kp.private, digest) },
        )
        val signedClient = LocalGatewayClient(
            repository = signedRepo,
            localDeviceId = phoneId,
            clock = { nowMs },
            onResponderReceiptRecorded = { recordedCallbackIds.add(it) },
            onAdvisoriesPulled = { recordedAdvisories.addAll(it) },
        )

        val saved = signedRepo.createReport(
            SosDraft(SosCategory.RESCUE, 1, "Signed SOS for gateway receipt test", null),
        ) as ReportRepository.CreateResult.Saved

        val uploadSummary = signedClient.syncPendingReports(baseUrl())
        assertEquals(1, uploadSummary.stored)
        val uploadedObj = Json.parseToJsonElement(receivedOnGateway[saved.messageId]!!).jsonObject
        assertEquals(pub, uploadedObj["senderPublicKey"]?.jsonPrimitive?.content)
        assertNotNull(uploadedObj["signature"]?.jsonPrimitive?.content)

        // Responder acknowledges the incident and posts a station advisory; phone pulls both on next sync.
        receiptsOnGateway[saved.messageId] =
            """{"messageId":"${saved.messageId}","deliveryState":"ACKNOWLEDGED_BY_RESPONDER","gatewayId":"$gatewayId","responderAckBy":"Rescue Unit 9","responderAckNote":"Helicopter landing cleared","responderAckAtMs":${nowMs + 5_000L}}"""
        advisoriesOnGateway.add(
            """{"advisoryId":"55555555-5555-4555-8555-555555555555","gatewayId":"$gatewayId","stationName":"Mobile EOC Alpha","severity":"WARNING","title":"East Dam Overflow","body":"Move to Sector 4 shelter.","issuedBy":"EOC","createdAtMs":$nowMs,"expiresAtMs":${nowMs + 86_400_000L}}""",
        )

        val pullSummary = signedClient.syncPendingReports(baseUrl())
        assertEquals(1, pullSummary.responderAcksPulled)
        assertEquals(1, pullSummary.advisoriesPulled)
        assertTrue(saved.messageId in recordedCallbackIds)
        assertEquals(1, recordedAdvisories.size)
        assertEquals("East Dam Overflow", recordedAdvisories[0].title)

        val ackedRow = signedRepo.getReport(saved.messageId)!!
        assertEquals(DeliveryState.ACKNOWLEDGED_BY_RESPONDER.name, ackedRow.deliveryState)
        assertEquals("Rescue Unit 9", ackedRow.responderAckBy)
        assertEquals("Helicopter landing cleared", ackedRow.responderAckNote)

        // UDP local LAN auto-discovery responder probe/reply
        val udpServer = DatagramSocket(0, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 2_000 }
        val responderThread = thread(isDaemon = true, name = "test-udp-discovery") {
            runCatching {
                val buf = ByteArray(256)
                val pkt = DatagramPacket(buf, buf.size)
                udpServer.receive(pkt)
                val reqText = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                if (reqText.startsWith("AFTERNET_DISCOVER_V1")) {
                    val reply =
                        """{"type":"AFTERNET_GATEWAY","gatewayId":"$gatewayId","port":8765,"stationName":"Mobile EOC Alpha","protocolVersion":1}"""
                            .toByteArray(Charsets.UTF_8)
                    udpServer.send(DatagramPacket(reply, reply.size, pkt.address, pkt.port))
                }
            }
        }
        try {
            val found = signedClient.discoverLocalGateways(
                udpPort = udpServer.localPort,
                timeoutMs = 800L,
                probeAddresses = listOf("127.0.0.1"),
            )
            assertEquals(1, found.size)
            assertEquals(gatewayId, found[0].gatewayId)
            assertEquals("Mobile EOC Alpha", found[0].stationName)
            assertEquals("http://127.0.0.1:8765", found[0].url)
        } finally {
            udpServer.close()
            responderThread.join(500L)
        }
    }
}
