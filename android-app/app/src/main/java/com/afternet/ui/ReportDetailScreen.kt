package com.afternet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.afternet.R
import com.afternet.protocol.DeliveryState
import com.afternet.protocol.EmergencyBody
import com.afternet.protocol.EmergencyIntelligence
import com.afternet.protocol.Location
import com.afternet.protocol.MessageCrypto
import com.afternet.protocol.OfflineRelayPacket
import com.afternet.protocol.QrMatrix
import com.afternet.storage.PeerDeliveryEntity
import com.afternet.storage.RelayEventEntity
import com.afternet.storage.ReportRepository
import com.afternet.storage.ReportRow
import com.afternet.ui.components.AfternetSurfaceCard
import com.afternet.ui.components.HonestNoticeBanner
import com.afternet.ui.components.QrCodeCanvas
import com.afternet.ui.components.SavedConfirmationBanner
import com.afternet.ui.components.StatusPill
import com.afternet.ui.theme.AfternetMonoStyles
import com.afternet.ui.theme.AfternetPalette
import com.afternet.ui.theme.AfternetTheme
import kotlinx.coroutines.launch

@Composable
fun ReportDetailScreen(
    repository: ReportRepository,
    messageId: String,
    nowMs: Long,
    justSaved: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reportFlow = remember(messageId) { repository.observeReport(messageId) }
    val deliveryFlow = remember(messageId) { repository.observeDeliveries(messageId) }
    val eventsFlow = remember(messageId) { repository.observeRelayEvents(messageId) }
    val row by reportFlow.collectAsStateWithLifecycle(initialValue = null)
    val deliveries by deliveryFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val relayEvents by eventsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()

    ReportDetailContent(
        row = row,
        deliveries = deliveries,
        relayEvents = relayEvents,
        nowMs = nowMs,
        justSaved = justSaved,
        onCancelReport = {
            scope.launch { repository.cancelReport(messageId) }
        },
        onBack = onBack,
        modifier = modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportDetailContent(
    row: ReportRow?,
    deliveries: List<PeerDeliveryEntity>,
    nowMs: Long,
    justSaved: Boolean,
    onCancelReport: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    relayEvents: List<RelayEventEntity> = emptyList(),
) {
    val colors = AfternetTheme.colors
    val clipboard = LocalClipboardManager.current
    var confirmCancel by remember { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf(false) }
    var showOfflineQr by remember { mutableStateOf(false) }
    var copiedPacketNotice by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.surfaceCanvas),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        tint = colors.textPrimary,
                    )
                }
                Text(
                    text = stringResource(R.string.detail_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textPrimary,
                    modifier = Modifier.semantics { heading() },
                )
            }

            if (row == null) {
                AfternetSurfaceCard {
                    Text(
                        text = "This report is not available in local storage.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                    OutlinedButton(
                        onClick = onBack,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(stringResource(R.string.action_back))
                    }
                }
                return@Column
            }

            if (justSaved) {
                SavedConfirmationBanner(message = stringResource(R.string.sos_saved_banner))
            }

            val summary = remember(row, nowMs) { classifyReportStatus(row, nowMs) }
            val statusTone = when (summary.tone) {
                ReportVisualTone.SUCCESS -> colors.success
                ReportVisualTone.INFO -> colors.info
                ReportVisualTone.WARNING -> colors.warning
                ReportVisualTone.CRITICAL -> colors.critical
                ReportVisualTone.NEUTRAL -> colors.neutral
            }
            val cancellable = !row.cancelled && nowMs < row.expiresAtMs

            // Delivery Status Card
            AfternetSurfaceCard(tone = statusTone) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusPill(label = summary.chipLabel, tone = statusTone)
                    Text(
                        text = "P${row.priority} ${priorityShortLabel(row.priority)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = statusTone.onContainer,
                    )
                }
                Text(
                    text = summary.detailExplanation,
                    style = MaterialTheme.typography.bodyMedium,
                    color = statusTone.onContainer,
                )
            }

            if (row.deliveryState == DeliveryState.ACKNOWLEDGED_BY_RESPONDER.name &&
                !row.responderAckBy.isNullOrBlank()
            ) {
                AfternetSurfaceCard(tone = colors.success) {
                    Text(
                        text = "Responder Confirmation",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.success.onContainer,
                    )
                    MetadataRow("Responder / Unit", row.responderAckBy)
                    row.responderAckNote?.takeIf { it.isNotBlank() }?.let { note ->
                        MetadataRow("Dispatch Note", note)
                    }
                    row.responderAckAtMs?.let { ts ->
                        MetadataRow("Confirmed At", formatTime(ts), mono = true)
                    }
                    row.gatewayId?.takeIf { it.isNotBlank() }?.let { gw ->
                        MetadataRow("Gateway Station", "${gw.take(8)}…", mono = true)
                    }
                }
            }

            // Incident Description & Metadata
            AfternetSurfaceCard {
                Text(
                    text = categoryLabel(row.category),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                )
                Text(
                    text = row.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
                val isWelfare = remember(row.content) { EmergencyIntelligence.isWelfareCheckIn(row.content) }
                val resourceNeeds = remember(row.category, row.content) {
                    EmergencyIntelligence.extractResourceNeeds(row.category, row.content)
                }
                if (isWelfare || resourceNeeds.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isWelfare) {
                            StatusPill(label = "Safe / Welfare Check-In", tone = colors.success)
                        }
                        resourceNeeds.forEach { need ->
                            StatusPill(label = need.label, tone = colors.warning)
                        }
                    }
                }
                HorizontalDivider(color = colors.surfaceBorder)
                MetadataRow("Created", formatTime(row.createdAtMs), mono = true)
                MetadataRow("Expires", formatTime(row.expiresAtMs), mono = true)
                row.affectedPeople?.let { count ->
                    MetadataRow("Affected people", count.toString(), mono = true)
                }
                MetadataRow(
                    label = "Origin",
                    value = if (row.isLocalOrigin) {
                        "This device (${row.originDeviceId.take(8)}…)"
                    } else {
                        "Peer ${row.receivedFromPeerId?.take(8) ?: row.originDeviceId.take(8)}…" +
                            (row.receivedAtMs?.let { " · received ${formatTime(it)}" } ?: "")
                    },
                )
                MetadataRow(
                    label = "Authenticity",
                    value = if (row.signatureVerified) {
                        val fp = row.senderPublicKey?.let { MessageCrypto.keyFingerprint(it) } ?: "valid"
                        "ECDSA P-256 verified · Key $fp"
                    } else {
                        "Unsigned v1 report · SHA-256 integrity only"
                    },
                    mono = row.signatureVerified,
                )
                MetadataRow(
                    label = "Location",
                    value = if (row.latitude != null && row.longitude != null) {
                        buildString {
                            append("%.5f, %.5f".format(row.latitude, row.longitude))
                            row.locationAccuracyM?.let { append(" (±%.0f m)".format(it)) }
                            row.locationCapturedAtMs?.let { append("\nCaptured ${formatTime(it)}") }
                        }
                    } else {
                        "Not included"
                    },
                    mono = row.latitude != null && row.longitude != null,
                )
            }

            // Locally Observed Peer Delivery History
            AfternetSurfaceCard {
                Text(
                    text = "Locally observed peer transfers",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                if (deliveries.isEmpty()) {
                    Text(
                        text = if (row.isLocalOrigin) {
                            "No nearby peer transfer recorded yet. This report stays saved locally and will transfer automatically when a compatible AFTERNET phone connects."
                        } else {
                            "Saved locally and queued for opportunistic forwarding when another compatible AFTERNET phone connects (hops remaining: ${row.hopsRemaining}, copies: ${row.replicationRemaining})."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                } else {
                    deliveries.forEachIndexed { idx, delivery ->
                        if (idx > 0) HorizontalDivider(color = colors.surfaceBorder)
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Peer ${delivery.peerId.take(8)}…",
                                    style = AfternetMonoStyles.id,
                                    color = colors.textPrimary,
                                )
                                Text(
                                    text = formatTime(delivery.updatedAtMs),
                                    style = AfternetMonoStyles.timestamp,
                                    color = colors.textSecondary,
                                )
                            }
                            Text(
                                text = deliveryLabel(delivery.state),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary,
                            )
                            Text(
                                text = "Attempts: ${delivery.attempts}" +
                                    (delivery.lastError?.let { " · $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                            )
                        }
                    }
                }
            }

            if (relayEvents.isNotEmpty()) {
                AfternetSurfaceCard {
                    Text(
                        text = "Locally observed relay events",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    relayEvents.forEachIndexed { idx, ev ->
                        if (idx > 0) HorizontalDivider(color = colors.surfaceBorder)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = relayEventLabel(ev.eventType),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary,
                                )
                                Text(
                                    text = formatTime(ev.createdAtMs),
                                    style = AfternetMonoStyles.timestamp,
                                    color = colors.textSecondary,
                                )
                            }
                            ev.detail?.let { detail ->
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                )
                            }
                        }
                    }
                }
            }

            if (!row.cancelled && nowMs < row.expiresAtMs) {
                val relayPacket = remember(row) {
                    runCatching {
                        OfflineRelayPacket.encodeMessage(
                            EmergencyBody(
                                protocolVersion = row.protocolVersion,
                                messageId = row.messageId,
                                originDeviceId = row.originDeviceId,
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
                                replicationRemaining = row.replicationRemaining,
                                senderPublicKey = row.senderPublicKey,
                                signature = row.signature,
                            ),
                        )
                    }.getOrNull()
                }
                if (relayPacket != null) {
                    val qrMatrix = remember(relayPacket) {
                        runCatching { QrMatrix.encode(relayPacket) }.getOrNull()
                    }
                    AfternetSurfaceCard(contentPadding = PaddingValues(14.dp)) {
                        Text(
                            text = "Air-Gapped Relay (QR / Offline Code)",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = "Share this compact AFTERNET:V1 packet screen-to-screen, via offline QR, or over SMS when Bluetooth and Wi-Fi cannot reach a gateway. Preserves ECDSA P-256 verification.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { showOfflineQr = !showOfflineQr },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(if (showOfflineQr) "Hide QR" else "Show QR")
                            }
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(relayPacket))
                                    copiedPacketNotice = true
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("Copy Relay Code")
                            }
                        }
                        if (copiedPacketNotice) {
                            Text(
                                text = "Copied AFTERNET:V1 relay packet to clipboard.",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.success.onContainer,
                            )
                        }
                        if (showOfflineQr) {
                            if (qrMatrix != null) {
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    QrCodeCanvas(matrix = qrMatrix)
                                }
                                Text(
                                    text = "QR Version ${qrMatrix.version} (${qrMatrix.size}×${qrMatrix.size}) · ${relayPacket.length} chars",
                                    style = AfternetMonoStyles.timestamp,
                                    color = colors.textSecondary,
                                )
                            } else {
                                Text(
                                    text = "Report exceeds QR byte limit (${relayPacket.length} chars). Use Copy Relay Code instead.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                )
                            }
                        }
                    }
                }
            }

            // Technical Identifier & Copy
            AfternetSurfaceCard(contentPadding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Report ID",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textSecondary,
                        )
                        Text(
                            text = row.messageId,
                            style = AfternetMonoStyles.id,
                            color = colors.textPrimary,
                        )
                    }
                    IconButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(row.messageId))
                            copiedNotice = true
                        },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.detail_copy_id),
                            tint = colors.info.accent,
                        )
                    }
                }
                if (copiedNotice) {
                    Text(
                        text = stringResource(R.string.detail_copied_id),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.success.onContainer,
                    )
                }
            }

            HonestNoticeBanner(
                title = "Peer receipt is not responder confirmation",
                body = "Only an authorized responder acknowledgement confirms emergency response. Nearby peer storage improves chances of onward relay.",
                tone = colors.neutral,
                icon = Icons.Outlined.Info,
            )

            if (cancellable) {
                OutlinedButton(
                    onClick = { confirmCancel = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 50.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = colors.critical.accent,
                    ),
                ) {
                    Text(stringResource(R.string.detail_cancel_report))
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (confirmCancel) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            title = { Text(stringResource(R.string.detail_cancel_dialog_title)) },
            text = { Text(stringResource(R.string.detail_cancel_dialog_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmCancel = false
                        onCancelReport()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AfternetPalette.EmergencyRed,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(stringResource(R.string.detail_cancel_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancel = false }) {
                    Text(stringResource(R.string.detail_keep))
                }
            },
        )
    }
}

@Composable
private fun MetadataRow(label: String, value: String, mono: Boolean = false) {
    val colors = AfternetTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.textSecondary,
        )
        Text(
            text = value,
            style = if (mono) AfternetMonoStyles.timestamp else MaterialTheme.typography.bodyMedium,
            color = colors.textPrimary,
        )
    }
}
