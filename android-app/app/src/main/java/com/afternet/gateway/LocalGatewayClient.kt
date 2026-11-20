package com.afternet.gateway

import com.afternet.protocol.Location
import com.afternet.storage.OutgoingRow
import com.afternet.storage.ReportRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

@Serializable
data class GatewayHealthPayload(
    val status: String,
    val gatewayId: String,
    val protocolVersion: Int,
    val incidentCount: Int = 0,
    val criticalHighCount: Int = 0,
    val acknowledgedCount: Int = 0,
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
)

@Serializable
data class GatewayAckPayload(
    val status: String,
    val messageId: String,
    val deliveryState: String,
    val gatewayId: String,
    val receivedAtMs: Long,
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
)

/**
 * Explicit local-LAN HTTP client for syncing stored AFTERNET reports to a local laptop gateway
 * over an internet-independent Wi-Fi network or hotspot.
 *
 * Security rule: cleartext HTTP is permitted ONLY to RFC 1918 private LAN, link-local, loopback,
 * or `.local` mDNS addresses — never to public internet hosts.
 * Honesty rule: `RECEIVED_BY_GATEWAY` is recorded ONLY after the gateway returns an explicit
 * `STORED` or `DUPLICATE_STORED` acknowledgement with matching `messageId`.
 */
class LocalGatewayClient(
    private val repository: ReportRepository,
    private val localDeviceId: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val connectTimeoutMs: Int = 4_000,
    private val readTimeoutMs: Int = 6_000,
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
        if (candidates.isEmpty()) {
            return@withContext GatewaySyncSummary(attempted = 0, stored = 0, duplicates = 0, failed = 0)
        }

        var stored = 0
        var duplicates = 0
        var failed = 0
        var lastError: String? = null

        for (row in candidates) {
            val outcome = postOne(baseUrl, row)
            when (outcome) {
                is PostOutcome.Ack -> {
                    val detail = "Gateway ${outcome.ack.gatewayId.take(8)} returned ${outcome.ack.status}"
                    repository.recordGatewayReceipt(
                        messageId = row.messageId,
                        gatewayId = outcome.ack.gatewayId,
                        detail = detail,
                    )
                    if (outcome.ack.status == "DUPLICATE_STORED") duplicates += 1 else stored += 1
                }
                is PostOutcome.Failure -> {
                    failed += 1
                    lastError = outcome.reason
                }
            }
        }

        GatewaySyncSummary(
            attempted = candidates.size,
            stored = stored,
            duplicates = duplicates,
            failed = failed,
            error = if (failed > 0) lastError else null,
        )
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
