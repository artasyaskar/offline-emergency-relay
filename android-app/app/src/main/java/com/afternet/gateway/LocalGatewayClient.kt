package com.afternet.gateway

import com.afternet.protocol.Location
import com.afternet.storage.OutgoingRow
import com.afternet.storage.ReportRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL

@Serializable
data class GatewayHealthPayload(
    val status: String,
    val gatewayId: String,
    val stationName: String = "AFTERNET Local Station",
    val protocolVersion: Int,
    val incidentCount: Int = 0,
    val criticalHighCount: Int = 0,
    val acknowledgedCount: Int = 0,
    val unacknowledgedCriticalCount: Int = 0,
    val totalAffectedPeople: Int = 0,
    val activeCarrierCount: Int = 0,
    val avgDeliveryLatencyMs: Long? = null,
    val serverTimeMs: Long = 0L,
)

@Serializable
private data class GatewayIncidentRequest(
    val type: String = "MESSAGE",
    val protocolVersion: Int,
    val messageId: String,
    val originDeviceId: String,
    val submittedByDeviceId: String,
    val createdAtMs: Long,
    val expiresAtMs: Long,
    val category: String,
    val priority: Int,
    val content: String,
    val location: Location? = null,
    val affectedPeople: Int? = null,
    val hopsRemaining: Int,
    val replicationRemaining: Int = 0,
    val senderPublicKey: String? = null,
    val signature: String? = null,
)

@Serializable
data class GatewayAckPayload(
    val status: String,
    val messageId: String,
    val deliveryState: String,
    val gatewayId: String,
    val receivedAtMs: Long,
    val responderAckBy: String? = null,
    val responderAckNote: String? = null,
    val responderAckAtMs: Long? = null,
)

@Serializable
data class GatewayReceiptPayload(
    val messageId: String,
    val deliveryState: String,
    val gatewayId: String,
    val responderAckBy: String,
    val responderAckNote: String? = null,
    val responderAckAtMs: Long,
)

@Serializable
data class DiscoveredGateway(
    val gatewayId: String,
    val stationName: String,
    val url: String,
    val host: String,
    val port: Int,
)

@Serializable
data class GatewayAdvisoryPayload(
    val advisoryId: String,
    val gatewayId: String,
    val stationName: String,
    val severity: String,
    val title: String,
    val body: String,
    val issuedBy: String,
    val createdAtMs: Long,
    val expiresAtMs: Long,
)

sealed interface GatewayHealthResult {
    data class Online(val health: GatewayHealthPayload) : GatewayHealthResult
    data class Error(val message: String) : GatewayHealthResult
}

data class GatewaySyncSummary(
    val attempted: Int,
    val stored: Int,
    val duplicates: Int,
    val failed: Int,
    val error: String? = null,
    val responderAcksPulled: Int = 0,
    val advisoriesPulled: Int = 0,
)

/**
 * Explicit local-LAN HTTP client for syncing stored AFTERNET reports to a local laptop gateway
 * over an internet-independent Wi-Fi network or hotspot, polling back explicit responder confirmations,
 * and discovering gateways via UDP LAN broadcast.
 *
 * Security rule: cleartext HTTP is permitted ONLY to RFC 1918 private LAN, link-local, loopback,
 * or `.local` mDNS addresses — never to public internet hosts.
 * Honesty rule: `RECEIVED_BY_GATEWAY` is recorded ONLY after the gateway returns an explicit
 * `STORED` or `DUPLICATE_STORED` acknowledgement; `ACKNOWLEDGED_BY_RESPONDER` is recorded ONLY after
 * explicit responder acknowledgement metadata arrives from the gateway.
 */
class LocalGatewayClient(
    private val repository: ReportRepository,
    private val localDeviceId: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val connectTimeoutMs: Int = 4_000,
    private val readTimeoutMs: Int = 6_000,
    private val onResponderReceiptRecorded: ((String) -> Unit)? = null,
    private val onAdvisoriesPulled: ((List<GatewayAdvisoryPayload>) -> Unit)? = null,
) {
    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = true
    }

    companion object {
        private val IPV4_PATTERN = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

        /**
         * Validates and normalizes [rawUrl]. Returns normalized base URL (no trailing slash) or null
         * when invalid or pointing at a non-LAN cleartext host.
         */
        fun normalizeLocalUrl(rawUrl: String): String? {
            val trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            val withScheme = if ("://" in trimmed) trimmed else "http://$trimmed"
            val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase() ?: return null
            if (scheme == "https") return uri.toString().trimEnd('/')
            if (scheme != "http") return null
            if (!isLocalLanHost(host)) return null
            return uri.toString().trimEnd('/')
        }

        fun isLocalLanHost(host: String): Boolean {
            if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host.endsWith(".local")) {
                return true
            }
            val match = IPV4_PATTERN.matchEntire(host) ?: return false
            val octets = match.groupValues.drop(1).map { it.toIntOrNull() ?: return false }
            if (octets.any { it !in 0..255 }) return false
            val (a, b, _, _) = octets
            return when {
                a == 10 -> true // 10.0.0.0/8
                a == 192 && b == 168 -> true // 192.168.0.0/16
                a == 172 && b in 16..31 -> true // 172.16.0.0/12
                a == 169 && b == 254 -> true // 169.254.0.0/16 link-local
                a == 127 -> true // 127.0.0.0/8 loopback
                else -> false
            }
        }
    }

    suspend fun checkHealth(rawUrl: String): GatewayHealthResult = withContext(Dispatchers.IO) {
        val baseUrl = normalizeLocalUrl(rawUrl)
            ?: return@withContext GatewayHealthResult.Error(
                "Enter a local Wi-Fi/LAN address (e.g. http://192.168.43.10:8765). Public HTTP URLs are blocked.",
            )
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("$baseUrl/api/v1/health").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                return@withContext GatewayHealthResult.Error("Gateway returned HTTP $code")
            }
            val parsed = json.decodeFromString(GatewayHealthPayload.serializer(), text)
            if (parsed.status != "ok") {
                return@withContext GatewayHealthResult.Error("Unexpected gateway status: ${parsed.status}")
            }
            GatewayHealthResult.Online(parsed)
        } catch (e: IOException) {
            GatewayHealthResult.Error("Cannot reach gateway on local network: ${e.message ?: "connection failed"}")
        } catch (e: Exception) {
            GatewayHealthResult.Error("Invalid gateway response: ${e.message ?: "parse error"}")
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun syncPendingReports(rawUrl: String): GatewaySyncSummary = withContext(Dispatchers.IO) {
        val baseUrl = normalizeLocalUrl(rawUrl)
            ?: return@withContext GatewaySyncSummary(
                attempted = 0,
                stored = 0,
                duplicates = 0,
                failed = 0,
                error = "Enter a valid local Wi-Fi/LAN gateway URL (e.g. http://192.168.43.10:8765).",
            )

        val candidates = repository.gatewayCandidates(clock())
        var stored = 0
        var duplicates = 0
        var failed = 0
        var lastError: String? = null
        var pulledAcks = 0

        for (row in candidates) {
            when (val outcome = postOne(baseUrl, row)) {
                is PostOutcome.Ack -> {
                    val ack = outcome.ack
                    val detail = "Gateway ${ack.gatewayId.take(8)} returned ${ack.status}"
                    repository.recordGatewayReceipt(
                        messageId = row.messageId,
                        gatewayId = ack.gatewayId,
                        detail = detail,
                    )
                    if (ack.deliveryState == "ACKNOWLEDGED_BY_RESPONDER" &&
                        !ack.responderAckBy.isNullOrBlank() &&
                        ack.responderAckAtMs != null
                    ) {
                        val changed = repository.recordResponderAcknowledgement(
                            messageId = row.messageId,
                            gatewayId = ack.gatewayId,
                            responderName = ack.responderAckBy,
                            note = ack.responderAckNote,
                            acknowledgedAtMs = ack.responderAckAtMs,
                        )
                        if (changed) {
                            pulledAcks += 1
                            onResponderReceiptRecorded?.invoke(row.messageId)
                        }
                    }
                    if (ack.status == "DUPLICATE_STORED") duplicates += 1 else stored += 1
                }
                is PostOutcome.Failure -> {
                    failed += 1
                    lastError = outcome.reason
                }
            }
        }

        // Pull responder confirmations for any active reports already synced (or awaited by origin phones).
        pulledAcks += pullResponderReceipts(baseUrl)

        // Pull verified safety advisories issued by the station gateway.
        val advisories = pullAdvisories(baseUrl)
        if (advisories != null) {
            onAdvisoriesPulled?.invoke(advisories)
        }

        GatewaySyncSummary(
            attempted = candidates.size,
            stored = stored,
            duplicates = duplicates,
            failed = failed,
            error = if (failed > 0) lastError else null,
            responderAcksPulled = pulledAcks,
            advisoriesPulled = advisories?.size ?: 0,
        )
    }

    /**
     * Fetches active station safety advisories from `$baseUrl/api/v1/advisories`.
     * Returns null when unreachable or invalid (keeping existing cached advisories intact).
     */
    suspend fun pullAdvisories(rawUrl: String): List<GatewayAdvisoryPayload>? = withContext(Dispatchers.IO) {
        val baseUrl = normalizeLocalUrl(rawUrl) ?: return@withContext null
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("$baseUrl/api/v1/advisories").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return@withContext null
            val text = conn.inputStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            json.decodeFromString(ListSerializer(GatewayAdvisoryPayload.serializer()), text)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Queries `$baseUrl/api/v1/receipts` for active local/carried reports not yet confirmed by a
     * responder, committing confirmations atomically and invoking [onResponderReceiptRecorded] so BLE
     * propagation carries receipts back to origin phones.
     */
    suspend fun pullResponderReceipts(rawUrl: String): Int = withContext(Dispatchers.IO) {
        val baseUrl = normalizeLocalUrl(rawUrl) ?: return@withContext 0
        val pendingIds = repository.gatewayPendingReceiptIds(clock())
        if (pendingIds.isEmpty()) return@withContext 0

        var recordedCount = 0
        for (chunk in pendingIds.chunked(50)) {
            var conn: HttpURLConnection? = null
            try {
                val qs = chunk.joinToString(",")
                conn = (URL("$baseUrl/api/v1/receipts?messageIds=$qs").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    setRequestProperty("Accept", "application/json")
                }
                val code = conn.responseCode
                if (code !in 200..299) continue
                val text = conn.inputStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val receipts = json.decodeFromString(ListSerializer(GatewayReceiptPayload.serializer()), text)
                for (receipt in receipts) {
                    if (receipt.deliveryState != "ACKNOWLEDGED_BY_RESPONDER" || receipt.responderAckBy.isBlank()) {
                        continue
                    }
                    val changed = repository.recordResponderAcknowledgement(
                        messageId = receipt.messageId,
                        gatewayId = receipt.gatewayId,
                        responderName = receipt.responderAckBy,
                        note = receipt.responderAckNote,
                        acknowledgedAtMs = receipt.responderAckAtMs,
                    )
                    if (changed) {
                        recordedCount += 1
                        onResponderReceiptRecorded?.invoke(receipt.messageId)
                    }
                }
            } catch (_: Exception) {
                // Non-fatal: sync upload results already committed safely.
            } finally {
                conn?.disconnect()
            }
        }
        recordedCount
    }

    /**
     * Sends a lightweight UDP discovery probe on local Wi-Fi interfaces and collects responder
     * station replies within [timeoutMs]. Never throws and validates RFC 1918 / local hosts only.
     */
    suspend fun discoverLocalGateways(
        udpPort: Int = 8766,
        timeoutMs: Long = 1_400L,
        probeAddresses: List<String>? = null,
    ): List<DiscoveredGateway> = withContext(Dispatchers.IO) {
        runCatching {
            val discovered = LinkedHashMap<String, DiscoveredGateway>()
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply {
                    broadcast = true
                    soTimeout = 300
                }
                val probe = "AFTERNET_DISCOVER_V1".toByteArray(Charsets.UTF_8)
                val targets = LinkedHashSet<InetAddress>()
                if (probeAddresses != null) {
                    for (host in probeAddresses) {
                        runCatching { InetAddress.getByName(host) }.getOrNull()?.let { targets.add(it) }
                    }
                } else {
                    runCatching { InetAddress.getByName("255.255.255.255") }.getOrNull()?.let { targets.add(it) }
                    runCatching {
                        val ifaces = NetworkInterface.getNetworkInterfaces()
                        while (ifaces != null && ifaces.hasMoreElements()) {
                            val iface = ifaces.nextElement()
                            if (!iface.isUp || iface.isLoopback) continue
                            for (addr in iface.interfaceAddresses) {
                                addr.broadcast?.let { targets.add(it) }
                            }
                        }
                    }
                }
                for (target in targets) {
                    runCatching {
                        socket.send(DatagramPacket(probe, probe.size, target, udpPort))
                    }
                }
                val deadline = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(1024)
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val host = packet.address?.hostAddress?.lowercase() ?: continue
                    if (!isLocalLanHost(host)) continue
                    val body = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: continue
                    if (obj["type"]?.jsonPrimitive?.content != "AFTERNET_GATEWAY") continue
                    val gwId = obj["gatewayId"]?.jsonPrimitive?.content ?: continue
                    val port = obj["port"]?.jsonPrimitive?.intOrNull ?: continue
                    if (port !in 1..65535) continue
                    val station = obj["stationName"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                        ?: "AFTERNET Local Station"
                    val url = normalizeLocalUrl("http://$host:$port") ?: continue
                    discovered[gwId] = DiscoveredGateway(
                        gatewayId = gwId,
                        stationName = station,
                        url = url,
                        host = host,
                        port = port,
                    )
                }
            } finally {
                runCatching { socket?.close() }
            }
            discovered.values.sortedBy { it.stationName }
        }.getOrDefault(emptyList())
    }

    private sealed interface PostOutcome {
        data class Ack(val ack: GatewayAckPayload) : PostOutcome
        data class Failure(val reason: String) : PostOutcome
    }

    private fun postOne(baseUrl: String, row: OutgoingRow): PostOutcome {
        var conn: HttpURLConnection? = null
        return try {
            val req = GatewayIncidentRequest(
                protocolVersion = row.protocolVersion,
                messageId = row.messageId,
                originDeviceId = row.originDeviceId,
                submittedByDeviceId = localDeviceId,
                createdAtMs = row.createdAtMs,
                expiresAtMs = row.expiresAtMs,
                category = row.category,
                priority = row.priority,
                content = row.content,
                location = if (row.latitude != null && row.longitude != null) {
                    Location(
                        lat = row.latitude,
                        lon = row.longitude,
                        accuracyM = row.locationAccuracyM,
                        capturedAtMs = row.locationCapturedAtMs,
                    )
                } else {
                    null
                },
                affectedPeople = row.affectedPeople,
                hopsRemaining = row.hopsRemaining,
                replicationRemaining = 0,
                senderPublicKey = row.senderPublicKey,
                signature = row.signature,
            )
            val payloadBytes = json.encodeToString(GatewayIncidentRequest.serializer(), req).toByteArray(Charsets.UTF_8)
            conn = (URL("$baseUrl/api/v1/incidents").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            conn.outputStream.use { it.write(payloadBytes) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                return PostOutcome.Failure("Gateway rejected report (HTTP $code)")
            }
            val ack = json.decodeFromString(GatewayAckPayload.serializer(), text)
            val validStatus = ack.status == "STORED" || ack.status == "DUPLICATE_STORED"
            val validState = ack.deliveryState == "RECEIVED_BY_GATEWAY" ||
                ack.deliveryState == "ACKNOWLEDGED_BY_RESPONDER"
            if (!validStatus || !validState || ack.messageId != row.messageId) {
                PostOutcome.Failure("Gateway returned invalid acknowledgement")
            } else {
                PostOutcome.Ack(ack)
            }
        } catch (e: IOException) {
            PostOutcome.Failure("Local network error: ${e.message ?: "unreachable"}")
        } catch (e: Exception) {
            PostOutcome.Failure("Sync error: ${e.message ?: "unexpected response"}")
        } finally {
            conn?.disconnect()
        }
    }
}
