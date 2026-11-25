package com.afternet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BluetoothConnected
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.afternet.R
import com.afternet.protocol.EmergencyIntelligence
import com.afternet.storage.CachedAdvisory
import com.afternet.storage.ReportRow
import com.afternet.transport.BleCapabilities
import com.afternet.transport.PeerLink
import com.afternet.transport.TransportStatus
import com.afternet.util.PowerHealth
import com.afternet.util.PowerHealthState
import com.afternet.ui.components.AfternetHeroPanel
import com.afternet.ui.components.AfternetSurfaceCard
import com.afternet.ui.components.EmptyStatePanel
import com.afternet.ui.components.HonestNoticeBanner
import com.afternet.ui.components.MetricTile
import com.afternet.ui.components.SectionHeader
import com.afternet.ui.components.StatusPill
import com.afternet.ui.components.TactileSosButton
import com.afternet.ui.components.categoryIcon
import com.afternet.ui.theme.AfternetMonoStyles
import com.afternet.ui.theme.AfternetPalette
import com.afternet.ui.theme.AfternetTheme
import com.afternet.ui.theme.SemanticTone

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    rows: List<ReportRow>,
    capabilities: BleCapabilities,
    bleStatus: TransportStatus,
    bleLinks: List<PeerLink>,
    nowMs: Long,
    onCreateSos: () -> Unit,
    onOpenReport: (String) -> Unit,
    onOpenAllReports: () -> Unit,
    onOpenNearby: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleRelay: (() -> Unit)? = null,
    backgroundRelayRunning: Boolean = false,
    onOpenBeacon: (() -> Unit)? = null,
    advisories: List<CachedAdvisory> = emptyList(),
    powerHealth: PowerHealthState? = null,
) {
    val colors = AfternetTheme.colors
    val metrics = remember(rows, bleLinks, nowMs) {
        DashboardMetrics.compute(rows, bleLinks, nowMs)
    }
    val headline = remember(capabilities, bleStatus, bleLinks) {
        summarizeTransport(capabilities, bleStatus, bleLinks)
    }
    val recentRows = remember(rows) { rows.take(4) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.surfaceCanvas),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.textPrimary,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = stringResource(R.string.home_offline_ready),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                    StatusPill(
                        label = stringResource(R.string.home_pill_offline),
                        tone = colors.info,
                    )
                }
            }

            item(key = "hero_status") {
                val heroBadgeTone = when (headline.state) {
                    RelayBannerState.ACTIVE_CONNECTED -> SemanticTone(
                        accent = AfternetPalette.SuccessMintDark,
                        container = AfternetPalette.SuccessMintDark.copy(alpha = 0.16f),
                        onContainer = AfternetPalette.SuccessMintDark,
                        border = AfternetPalette.SuccessMintDark.copy(alpha = 0.36f),
                    )
                    RelayBannerState.ACTIVE_SCANNING -> SemanticTone(
                        accent = AfternetPalette.SoftMint,
                        container = AfternetPalette.SoftMint.copy(alpha = 0.16f),
                        onContainer = AfternetPalette.SoftMint,
                        border = AfternetPalette.SoftMint.copy(alpha = 0.36f),
                    )
                    RelayBannerState.PERMISSION_REQUIRED, RelayBannerState.BLUETOOTH_OFF -> SemanticTone(
                        accent = Color(0xFFF0B856),
                        container = AfternetPalette.WarningAmber.copy(alpha = 0.18f),
                        onContainer = Color(0xFFFBD99A),
                        border = AfternetPalette.WarningAmber.copy(alpha = 0.42f),
                    )
                    else -> SemanticTone(
                        accent = Color(0xFFB2C4D6),
                        container = Color.White.copy(alpha = 0.10f),
                        onContainer = Color(0xFFD8E4EE),
                        border = Color.White.copy(alpha = 0.22f),
                    )
                }

                AfternetHeroPanel {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusPill(
                            label = if (backgroundRelayRunning && bleStatus.available) {
                                "Background relay active"
                            } else {
                                headline.badge
                            },
                            tone = heroBadgeTone,
                        )
                        Icon(
                            imageVector = Icons.Outlined.BluetoothConnected,
                            contentDescription = null,
                            tint = colors.heroAccent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Text(
                        text = headline.headline,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.heroOnSurface,
                    )
                    Text(
                        text = headline.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.heroSecondary,
                    )
                    val btReadyForToggle = onToggleRelay != null &&
                        capabilities.permissionsGranted &&
                        (bleStatus.bluetoothEnabled ?: capabilities.bluetoothEnabled)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (btReadyForToggle) {
                            Button(
                                onClick = onToggleRelay!!,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (bleStatus.available) {
                                        AfternetPalette.DeepNavyHigh
                                    } else {
                                        AfternetPalette.DeepTeal
                                    },
                                    contentColor = Color.White,
                                ),
                            ) {
                                Text(
                                    text = if (bleStatus.available) "Pause Relay" else "Start Relay",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenNearby,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = colors.heroAccent,
                            ),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                colors.heroAccent.copy(alpha = 0.45f),
                            ),
                        ) {
                            Text(
                                text = if (bleStatus.available) {
                                    stringResource(R.string.home_manage_nearby)
                                } else {
                                    stringResource(R.string.home_open_nearby)
                                },
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }

            item(key = "sos_cta") {
                TactileSosButton(
                    title = stringResource(R.string.home_sos_cta_title),
                    subtitle = stringResource(R.string.home_sos_cta_subtitle),
                    onClick = onCreateSos,
                )
            }

            if (onOpenBeacon != null) {
                item(key = "rescue_beacon_cta") {
                    OutlinedButton(
                        onClick = onOpenBeacon,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FlashlightOn,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Rescue Beacon (Morse SOS Flashlight & Whistle)")
                    }
                }
            }

            val powerWarning = powerHealth?.let { PowerHealth.classifyWarning(it) }
            if (powerWarning != null && powerHealth.batteryPercent != null && powerHealth.batteryPercent <= 15) {
                item(key = "low_battery_notice") {
                    HonestNoticeBanner(
                        title = powerWarning.title,
                        body = powerWarning.detail,
                        tone = colors.warning,
                        icon = Icons.Outlined.WarningAmber,
                    )
                }
            }

            val activeAdvisories = advisories.filter { it.expiresAtMs > nowMs }
            if (activeAdvisories.isNotEmpty()) {
                item(key = "station_advisories") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeader(
                            title = "Station Safety Advisories",
                            subtitle = "Cached from local emergency gateway",
                        )
                        activeAdvisories.take(3).forEach { adv ->
                            val tone = when (adv.severity.uppercase()) {
                                "CRITICAL" -> colors.critical
                                "WARNING" -> colors.warning
                                else -> colors.info
                            }
                            HonestNoticeBanner(
                                title = "[${adv.severity}] ${adv.title}",
                                body = "${adv.body}\n— ${adv.issuedBy} (${adv.stationName})",
                                tone = tone,
                                icon = Icons.Outlined.WarningAmber,
                            )
                        }
                    }
                }
            }

            item(key = "metrics_header") {
                SectionHeader(title = stringResource(R.string.home_section_overview))
            }

            item(key = "metrics_grid") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MetricTile(
                            value = metrics.totalReports.toString(),
                            label = stringResource(R.string.home_metric_local),
                            tone = colors.info,
                            modifier = Modifier.weight(1f),
                        )
                        MetricTile(
                            value = metrics.pendingOutgoingCount.toString(),
                            label = stringResource(R.string.home_metric_pending),
                            tone = if (metrics.pendingOutgoingCount > 0) colors.warning else colors.neutral,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MetricTile(
                            value = metrics.storedByPeersCount.toString(),
                            label = stringResource(R.string.home_metric_peer_stored),
                            tone = if (metrics.storedByPeersCount > 0) colors.success else colors.neutral,
                            modifier = Modifier.weight(1f),
                        )
                        MetricTile(
                            value = metrics.establishedPeersCount.toString(),
                            label = stringResource(R.string.home_metric_connected),
                            tone = if (metrics.establishedPeersCount > 0) colors.success else colors.unavailable,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            item(key = "clarity_notice") {
                HonestNoticeBanner(
                    title = stringResource(R.string.home_clarity_title),
                    body = stringResource(R.string.home_clarity_body),
                    tone = colors.neutral,
                    icon = Icons.Outlined.Info,
                )
            }

            item(key = "recent_header") {
                SectionHeader(
                    title = stringResource(R.string.home_section_recent),
                    action = if (rows.isNotEmpty()) {
                        {
                            TextButton(
                                onClick = onOpenAllReports,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text(stringResource(R.string.home_view_all))
                            }
                        }
                    } else {
                        null
                    },
                )
            }

            if (recentRows.isEmpty()) {
                item(key = "recent_empty") {
                    EmptyStatePanel(
                        title = stringResource(R.string.home_empty_title),
                        body = stringResource(R.string.home_empty_body),
                        icon = Icons.Outlined.Description,
                    )
                }
            } else {
                items(recentRows, key = { it.messageId }) { row ->
                    ReportSummaryCard(
                        row = row,
                        nowMs = nowMs,
                        onClick = { onOpenReport(row.messageId) },
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
fun ReportSummaryCard(
    row: ReportRow,
    nowMs: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AfternetTheme.colors
    val status = remember(row, nowMs) { classifyReportStatus(row, nowMs) }
    val statusTone = when (status.tone) {
        ReportVisualTone.SUCCESS -> colors.success
        ReportVisualTone.INFO -> colors.info
        ReportVisualTone.WARNING -> colors.warning
        ReportVisualTone.CRITICAL -> colors.critical
        ReportVisualTone.NEUTRAL -> colors.neutral
    }
    val priorityTone = when (row.priority) {
        1 -> colors.critical
        2 -> colors.warning
        else -> colors.neutral
    }

    AfternetSurfaceCard(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
        contentPadding = PaddingValues(14.dp),
        elevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(priorityTone.container)
                    .border(1.dp, priorityTone.border, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = categoryIcon(row.category),
                    contentDescription = null,
                    tint = priorityTone.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = categoryLabel(row.category),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "P${row.priority} ${priorityShortLabel(row.priority)} · ${formatTime(row.createdAtMs)}",
                    style = AfternetMonoStyles.timestamp,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            StatusPill(label = status.chipLabel, tone = statusTone)
        }

        Text(
            text = row.content,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        if (EmergencyIntelligence.isWelfareCheckIn(row.content)) {
            StatusPill(label = "Safe Check-In", tone = colors.success)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (row.isLocalOrigin) "Created on this device" else "From peer ${row.receivedFromPeerId?.take(8) ?: "unknown"}",
                style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = row.messageId.take(8),
                style = AfternetMonoStyles.id,
                color = colors.textSecondary,
            )
        }
    }
}
