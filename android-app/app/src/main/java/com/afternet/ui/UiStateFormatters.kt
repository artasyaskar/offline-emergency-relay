package com.afternet.ui

import com.afternet.protocol.DeliveryState
import com.afternet.storage.ReportRow
import com.afternet.storage.SosCategory
import com.afternet.transport.BleCapabilities
import com.afternet.transport.LinkState
import com.afternet.transport.PeerLink
import com.afternet.transport.TransportStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val timestampFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.US).withZone(ZoneId.systemDefault())

fun formatTime(ms: Long): String = timestampFormatter.format(Instant.ofEpochMilli(ms))

fun categoryLabel(protocolName: String): String = SosCategory.labelForProtocol(protocolName)

fun priorityShortLabel(priority: Int): String = when (priority) {
    1 -> "Critical"
    2 -> "High"
    3 -> "Medium"
    4 -> "Low"
    5 -> "Routine"
    else -> "P$priority"
}

enum class ReportVisualTone {
    SUCCESS,
    INFO,
    WARNING,
    CRITICAL,
    NEUTRAL,
}

data class ReportStatusSummary(
    val chipLabel: String,
    val detailExplanation: String,
    val tone: ReportVisualTone,
    val isPendingTransfer: Boolean,
    val isStoredByPeer: Boolean,
    val isInactive: Boolean,
)

/**
 * Pure, honest status mapper derived strictly from Room state.
 * Never equates local save or peer storage with emergency responder dispatch.
 */
fun classifyReportStatus(row: ReportRow, nowMs: Long): ReportStatusSummary = when {
    row.cancelled -> ReportStatusSummary(
        chipLabel = "Cancelled",
        detailExplanation = "Cancelled on this device. This phone will not forward it further.",
        tone = ReportVisualTone.NEUTRAL,
        isPendingTransfer = false,
        isStoredByPeer = row.peerStoredCount > 0,
        isInactive = true,
    )
    nowMs >= row.expiresAtMs -> ReportStatusSummary(
        chipLabel = "Expired",
        detailExplanation = "Message time window expired. Kept in local history only; no longer forwarded.",
        tone = ReportVisualTone.NEUTRAL,
        isPendingTransfer = false,
        isStoredByPeer = row.peerStoredCount > 0,
        isInactive = true,
    )
    row.deliveryState == DeliveryState.ACKNOWLEDGED_BY_RESPONDER.name -> ReportStatusSummary(
        chipLabel = "Responder confirmed",
        detailExplanation = if (!row.responderAckBy.isNullOrBlank()) {
            buildString {
                append("Confirmed by authorized responder ").append(row.responderAckBy).append(".")
                row.responderAckNote?.takeIf { it.isNotBlank() }?.let { append(" Note: ").append(it) }
            }
        } else {
            "Confirmed by an authorized responder."
        },
        tone = ReportVisualTone.SUCCESS,
        isPendingTransfer = false,
        isStoredByPeer = true,
        isInactive = false,
    )
    row.deliveryState == DeliveryState.RECEIVED_BY_GATEWAY.name -> ReportStatusSummary(
        chipLabel = "At local gateway",
        detailExplanation = "Stored by a local emergency gateway. Waiting for responder review.",
        tone = ReportVisualTone.INFO,
        isPendingTransfer = false,
        isStoredByPeer = true,
        isInactive = false,
    )
    !row.isLocalOrigin && (row.deliveryState == DeliveryState.FORWARDED.name || row.peerStoredCount > 0) -> ReportStatusSummary(
        chipLabel = "Forwarded to ${row.peerStoredCount.coerceAtLeast(1)} peer${if (row.peerStoredCount > 1) "s" else ""}",
        detailExplanation = "Received from a peer and forwarded onward to another AFTERNET device. Not confirmed by emergency responders.",
        tone = ReportVisualTone.SUCCESS,
        isPendingTransfer = false,
        isStoredByPeer = true,
        isInactive = false,
    )
    !row.isLocalOrigin -> ReportStatusSummary(
        chipLabel = "Received from peer",
        detailExplanation = "Received from a nearby AFTERNET device and saved safely on this phone.",
        tone = ReportVisualTone.INFO,
        isPendingTransfer = row.hopsRemaining >= 1 && row.replicationRemaining >= 2,
        isStoredByPeer = false,
        isInactive = false,
    )
    row.peerStoredCount > 0 -> ReportStatusSummary(
        chipLabel = "Stored by ${row.peerStoredCount} peer${if (row.peerStoredCount == 1) "" else "s"}",
        detailExplanation = "Saved on ${row.peerStoredCount} nearby AFTERNET phone${if (row.peerStoredCount == 1) "" else "s"}. " +
            "Not confirmed by emergency responders.",
        tone = ReportVisualTone.SUCCESS,
        isPendingTransfer = false,
        isStoredByPeer = true,
        isInactive = false,
    )
    row.latestPeerState == "SENDING" || row.latestPeerState == "AWAITING_STORED_ACK" -> ReportStatusSummary(
        chipLabel = "Transferring",
        detailExplanation = "Sent to a nearby phone; waiting for storage confirmation.",
        tone = ReportVisualTone.WARNING,
        isPendingTransfer = true,
        isStoredByPeer = false,
        isInactive = false,
    )
    row.latestPeerState == "FAILED" -> ReportStatusSummary(
        chipLabel = "Retry pending",
        detailExplanation = "Last transfer attempt did not finish. Saved locally and will retry on the next peer connection.",
        tone = ReportVisualTone.WARNING,
        isPendingTransfer = true,
        isStoredByPeer = false,
        isInactive = false,
    )
    row.deliveryState == DeliveryState.FAILED.name -> ReportStatusSummary(
        chipLabel = "Failed",
        detailExplanation = "Local validation or storage reported a failure.",
        tone = ReportVisualTone.CRITICAL,
        isPendingTransfer = false,
        isStoredByPeer = false,
        isInactive = true,
    )
    else -> ReportStatusSummary(
        chipLabel = "Saved locally",
        detailExplanation = "Saved on this device only. Waiting for a nearby AFTERNET phone to connect.",
        tone = ReportVisualTone.INFO,
        isPendingTransfer = true,
        isStoredByPeer = false,
        isInactive = false,
    )
}

fun deliveryLabel(state: String): String = when (state) {
    "QUEUED_FOR_TRANSFER" -> "Queued for transfer"
    "SENDING" -> "Sending"
    "AWAITING_STORED_ACK" -> "Waiting for peer storage confirmation"
    "STORED_BY_PEER" -> "Stored by peer (not responder confirmation)"
    "FAILED" -> "Transfer failed in that session"
    else -> state
}

fun relayEventLabel(eventType: String): String = when (eventType) {
    "MESSAGE_RECEIVED" -> "Received from nearby peer"
    "MESSAGE_PERSISTED" -> "Saved locally"
    "QUEUED_FOR_FORWARDING" -> "Queued for store-carry-forward"
    "INVENTORY_EXCHANGED" -> "Inventory exchanged with peer"
    "FORWARDING_STARTED" -> "Transfer started"
    "PEER_STORED_COPY" -> "Peer confirmed storage"
    "RETRY_SCHEDULED" -> "Retry scheduled"
    "MESSAGE_EXPIRED" -> "Expired"
    "FORWARDING_FAILED" -> "Transfer attempt failed"
    "GATEWAY_RECEIVED" -> "Stored by local gateway"
    "RESPONDER_ACKNOWLEDGED" -> "Confirmed by authorized responder"
    "RECEIPT_PROPAGATED" -> "Responder confirmation received via peer"
    else -> eventType
}

data class DashboardMetrics(
    val totalReports: Int,
    val createdLocallyCount: Int,
    val receivedFromPeersCount: Int,
    val pendingOutgoingCount: Int,
    val storedByPeersCount: Int,
    val establishedPeersCount: Int,
    val connectingPeersCount: Int,
) {
    companion object {
        fun compute(rows: List<ReportRow>, links: List<PeerLink>, nowMs: Long): DashboardMetrics {
            var pending = 0
            var storedByPeers = 0
            var created = 0
            var received = 0
            for (row in rows) {
                if (row.isLocalOrigin) created++ else received++
                val summary = classifyReportStatus(row, nowMs)
                if (row.isLocalOrigin && summary.isPendingTransfer) pending++
                if (row.isLocalOrigin && summary.isStoredByPeer && !summary.isInactive) storedByPeers++
            }
            val established = links.count { it.state == LinkState.ESTABLISHED }
            val connecting = links.count {
                it.state == LinkState.CONNECTING ||
                    it.state == LinkState.CONNECTED ||
                    it.state == LinkState.HANDSHAKING
            }
            return DashboardMetrics(
                totalReports = rows.size,
                createdLocallyCount = created,
                receivedFromPeersCount = received,
                pendingOutgoingCount = pending,
                storedByPeersCount = storedByPeers,
                establishedPeersCount = established,
                connectingPeersCount = connecting,
            )
        }
    }
}

enum class RelayBannerState {
    ACTIVE_CONNECTED,
    ACTIVE_SCANNING,
    READY_PAUSED,
    PERMISSION_REQUIRED,
    BLUETOOTH_OFF,
    HARDWARE_UNAVAILABLE,
}

data class TransportHeadline(
    val state: RelayBannerState,
    val badge: String,
    val headline: String,
    val detail: String,
)

/** Translates real BLE capabilities and live transport state into plain user-facing language (no GATT jargon). */
fun summarizeTransport(
    capabilities: BleCapabilities,
    status: TransportStatus,
    links: List<PeerLink>,
): TransportHeadline {
    val btOn = status.bluetoothEnabled ?: capabilities.bluetoothEnabled
    val established = links.count { it.state == LinkState.ESTABLISHED }

    return when {
        !capabilities.hasBleFeature || !capabilities.adapterPresent -> TransportHeadline(
            state = RelayBannerState.HARDWARE_UNAVAILABLE,
            badge = "BLE unavailable",
            headline = "Bluetooth Low Energy not supported",
            detail = "You can still create and keep offline SOS reports on this device.",
        )
        !capabilities.permissionsGranted -> TransportHeadline(
            state = RelayBannerState.PERMISSION_REQUIRED,
            badge = "Permission needed",
            headline = "Allow Bluetooth to connect nearby phones",
            detail = "Offline SOS creation works without Bluetooth permission.",
        )
        !btOn -> TransportHeadline(
            state = RelayBannerState.BLUETOOTH_OFF,
            badge = "Bluetooth off",
            headline = "Turn on Bluetooth for nearby relay",
            detail = "Offline SOS saving still works while Bluetooth is turned off.",
        )
        status.available && established > 0 -> TransportHeadline(
            state = RelayBannerState.ACTIVE_CONNECTED,
            badge = "Foreground relay active",
            headline = "$established nearby AFTERNET phone${if (established == 1) "" else "s"} connected",
            detail = "Eligible local SOS reports transfer directly and confirm storage on receipt.",
        )
        status.available -> TransportHeadline(
            state = RelayBannerState.ACTIVE_SCANNING,
            badge = "Foreground discovery on",
            headline = "Searching for nearby AFTERNET devices",
            detail = buildString {
                if (status.scanning && status.advertising) {
                    append("Listening and visible to nearby AFTERNET phones while open.")
                } else if (status.scanning) {
                    append("Scanning for nearby AFTERNET phones (advertising unavailable on this device).")
                } else if (status.advertising) {
                    append("Visible to nearby AFTERNET phones.")
                } else {
                    append(status.reason ?: "Waiting for Bluetooth radio readiness.")
                }
            },
        )
        else -> TransportHeadline(
            state = RelayBannerState.READY_PAUSED,
            badge = "Discovery paused",
            headline = "Bluetooth ready — nearby relay is paused",
            detail = "Start discovery in Nearby whenever you want to exchange reports with nearby phones.",
        )
    }
}

fun formatRssiProximity(rssi: Int?): String? = when {
    rssi == null -> null
    rssi >= -65 -> "Nearest · Strong ($rssi dBm)"
    rssi >= -80 -> "Nearby · Medium ($rssi dBm)"
    else -> "Weak signal ($rssi dBm)"
}

fun friendlyPeerHealth(link: PeerLink): Pair<String, ReportVisualTone> = when (link.state) {
    LinkState.ESTABLISHED -> if (link.missedProbes > 0) {
        "Checking connection" to ReportVisualTone.WARNING
    } else {
        "Connected & ready" to ReportVisualTone.SUCCESS
    }
    LinkState.CONNECTING, LinkState.CONNECTED, LinkState.HANDSHAKING ->
        "Connecting…" to ReportVisualTone.INFO
    LinkState.SUSPECTED_STALE ->
        "Connection unresponsive" to ReportVisualTone.WARNING
    LinkState.CLOSING, LinkState.DISCONNECTED ->
        "Disconnected" to ReportVisualTone.NEUTRAL
}
