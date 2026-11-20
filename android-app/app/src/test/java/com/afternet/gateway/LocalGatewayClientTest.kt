package com.afternet.gateway

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.afternet.protocol.AfternetProtocol
import com.afternet.protocol.DeliveryState
import com.afternet.protocol.EmergencyBody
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
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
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

    @Volatile
    private var rejectAllWith500 = false

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AfternettDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ReportRepository(db, phoneId, clock = { nowMs })
        client = LocalGatewayClient(repository, phoneId, clock = { nowMs })
        receivedOnGateway.clear()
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
                        val path = requestLine.split(" ").getOrNull(1).orEmpty()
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
                                "200 OK" to """{"status":"ok","gatewayId":"$gatewayId","protocolVersion":1,"incidentCount":${receivedOnGateway.size},"criticalHighCount":0,"acknowledgedCount":0,"serverTimeMs":$nowMs}"""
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
}
