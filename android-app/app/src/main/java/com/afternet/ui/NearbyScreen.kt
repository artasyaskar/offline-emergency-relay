package com.afternet.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.BluetoothSearching
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.afternet.R
import com.afternet.gateway.DiscoveredGateway
import com.afternet.gateway.GatewayHealthResult
import com.afternet.gateway.GatewaySyncSummary
import com.afternet.messaging.AirGapImportOutcome
import com.afternet.storage.CachedAdvisory
import com.afternet.transport.BleCapabilities
import com.afternet.transport.LinkState
import com.afternet.transport.PeerLink
import com.afternet.transport.TransportStatus
import com.afternet.ui.components.AfternetHeroPanel
import com.afternet.ui.components.AfternetSurfaceCard
import com.afternet.ui.components.EmptyStatePanel
import com.afternet.ui.components.HonestNoticeBanner
import com.afternet.ui.components.PeerNodeVisualizer
import com.afternet.ui.components.SectionHeader
import com.afternet.ui.components.StatusPill
import com.afternet.ui.theme.AfternetMonoStyles
import com.afternet.ui.theme.AfternetPalette
import com.afternet.ui.theme.AfternetTheme
import com.afternet.ui.theme.SemanticTone
import com.afternet.util.PowerHealth
import com.afternet.util.PowerHealthState
import kotlinx.coroutines.launch

/**
 * User-facing Nearby & Relay Mode screen.
 * Translates live BLE capabilities and links into clear language without exposing raw GATT jargon.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NearbyScreen(
    capabilities: BleCapabilities,
    bleStatus: TransportStatus,
    bleLinks: List<PeerLink>,
    pendingOutgoingCount: Int,
    onStartDiscovery: () -> Unit,
    onStopDiscovery: () -> Unit,
    onRefreshCapabilities: () -> Unit,
    modifier: Modifier = Modifier,
    gatewayUrl: String = "",
    onGatewayUrlChange: (String) -> Unit = {},
    onCheckGateway: (suspend (String) -> GatewayHealthResult)? = null,
    onSyncGateway: (suspend (String) -> GatewaySyncSummary)? = null,
    backgroundRelayRunning: Boolean = false,
    onDiscoverGateways: (suspend () -> List<DiscoveredGateway>)? = null,
    powerHealth: PowerHealthState? = null,
    advisories: List<CachedAdvisory> = emptyList(),
    onImportAirGapPacket: (suspend (String) -> AirGapImportOutcome)? = null,
) {
    val context = LocalContext.current
    val colors = AfternetTheme.colors
    val scope = rememberCoroutineScope()
    var gatewayBusy by remember { mutableStateOf(false) }
    var gatewayMessage by remember { mutableStateOf<String?>(null) }
    var gatewayMessageOk by remember { mutableStateOf(true) }
    val headline = remember(capabilities, bleStatus, bleLinks) {
        summarizeTransport(capabilities, bleStatus, bleLinks)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        onRefreshCapabilities()
    }

    val activeLinks = remember(bleLinks) {
        bleLinks
            .filter { it.state != LinkState.DISCONNECTED && it.state != LinkState.CLOSING }
            .sortedWith(
                compareBy<PeerLink>(
                    { if (it.state == LinkState.ESTABLISHED) 0 else 1 },
                    { -(it.rssi ?: Int.MIN_VALUE) },
                ),
            )
    }
    val btOn = bleStatus.bluetoothEnabled ?: capabilities.bluetoothEnabled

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
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.nearby_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.textPrimary,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = stringResource(R.string.nearby_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }

            item(key = "visualizer_hero") {
                AfternetHeroPanel {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusPill(
                            label = headline.badge,
                            tone = SemanticTone(
                                accent = AfternetPalette.SoftMint,
                                container = AfternetPalette.SoftMint.copy(alpha = 0.16f),
                                onContainer = AfternetPalette.SoftMint,
                                border = AfternetPalette.SoftMint.copy(alpha = 0.36f),
                            ),
                        )
                        Text(
                            text = "$pendingOutgoingCount pending",
                            style = AfternetMonoStyles.timestamp,
                            color = colors.heroSecondary,
                        )
                    }

                    PeerNodeVisualizer(
                        isScanning = bleStatus.available && (bleStatus.scanning || bleStatus.advertising),
                        activeLinks = activeLinks,
                    )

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

                    when {
                        !capabilities.hasBleFeature || !capabilities.adapterPresent -> Unit
                        !capabilities.permissionsGranted -> {
                            Button(
                                onClick = {
                                    permissionLauncher.launch(capabilities.missingPermissions.toTypedArray())
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 50.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AfternetPalette.DeepTeal,
                                    contentColor = Color.White,
                                ),
                            ) {
                                Text(stringResource(R.string.nearby_grant_bluetooth))
                            }
                        }
                        !btOn -> {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 50.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.heroAccent),
                            ) {
                                Text(stringResource(R.string.nearby_open_bt_settings))
                            }
                        }
                        bleStatus.available -> {
                            OutlinedButton(
                                onClick = onStopDiscovery,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 50.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.heroOnSurface),
                            ) {
                                Text(stringResource(R.string.nearby_stop))
                            }
                        }
                        else -> {
                            Button(
                                onClick = onStartDiscovery,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 50.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AfternetPalette.DeepTeal,
                                    contentColor = Color.White,
                                ),
                            ) {
                                Text(stringResource(R.string.nearby_start))
                            }
                        }
                    }
                }
            }

            item(key = "readiness_card") {
                AfternetSurfaceCard {
                    Text(
                        text = "Radio readiness",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    ReadinessRow("Bluetooth adapter", if (btOn) "On" else "Off", ok = btOn)
                    ReadinessRow(
                        "Nearby discovery",
                        when {
                            bleStatus.scanning -> "Listening"
                            capabilities.canScan -> "Ready"
                            else -> "Unavailable"
                        },
                        ok = bleStatus.scanning || capabilities.canScan,
                    )
                    ReadinessRow(
                        "Visible to AFTERNET peers",
                        when {
                            bleStatus.advertising -> "Active"
                            capabilities.canAdvertise -> "Ready"
                            else -> "Scan-only device"
                        },
                        ok = bleStatus.advertising || capabilities.canAdvertise,
                    )
                    ReadinessRow(
                        "Bluetooth permissions",
                        if (capabilities.permissionsGranted) "Granted" else "Needed",
                        ok = capabilities.permissionsGranted,
                    )
                }
            }

            val powerWarning = powerHealth?.let { PowerHealth.classifyWarning(it) }
            if (powerWarning != null) {
                item(key = "power_health_card") {
                    AfternetSurfaceCard(tone = colors.warning) {
                        Text(
                            text = powerWarning.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.warning.onContainer,
                        )
                        Text(
                            text = powerWarning.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.warning.onContainer,
                        )
                        if (powerWarning.needsBatteryExemptionAction) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("Open Android Battery Optimization Settings")
                            }
                        }
                    }
                }
            }

            item(key = "peers_header") {
                SectionHeader(
                    title = "Connected & active peers",
                    subtitle = "Only verified AFTERNET phones appear here",
                )
            }

            if (activeLinks.isEmpty()) {
                item(key = "peers_empty") {
                    EmptyStatePanel(
                        title = if (bleStatus.available) {
                            "No nearby AFTERNET phones connected yet"
                        } else {
                            "Nearby discovery is paused"
                        },
                        body = if (bleStatus.available) {
                            "Keep another phone running AFTERNET within Bluetooth range. Reports saved locally will transfer automatically once a peer connects."
                        } else {
                            "Start nearby discovery above to connect with participating AFTERNET phones nearby."
                        },
                        icon = Icons.AutoMirrored.Outlined.BluetoothSearching,
                    )
                }
            } else {
                items(activeLinks, key = { it.linkId }) { link ->
                    PeerCard(link = link)
                }
            }

            if (onCheckGateway != null && onSyncGateway != null) {
                item(key = "local_gateway_card") {
                    var discovering by remember { mutableStateOf(false) }
                    var discoveredList by remember { mutableStateOf<List<DiscoveredGateway>>(emptyList()) }
                    var discoveryMessage by remember { mutableStateOf<String?>(null) }

                    AfternetSurfaceCard {
                        Text(
                            text = "Local Emergency Gateway (Wi-Fi / LAN)",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = "Connect to the same local Wi-Fi or hotspot as a laptop running AFTERNET Gateway (no internet required) to upload stored reports and pull responder confirmations.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                        OutlinedTextField(
                            value = gatewayUrl,
                            onValueChange = onGatewayUrlChange,
                            label = { Text("Local Gateway URL") },
                            placeholder = { Text("http://192.168.43.10:8765") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (onDiscoverGateways != null) {
                            OutlinedButton(
                                enabled = !gatewayBusy && !discovering,
                                onClick = {
                                    discovering = true
                                    discoveryMessage = null
                                    scope.launch {
                                        val found = onDiscoverGateways()
                                        discoveredList = found
                                        if (found.size == 1 && gatewayUrl.isBlank()) {
                                            onGatewayUrlChange(found.first().url)
                                        }
                                        discoveryMessage = if (found.isEmpty()) {
                                            "No local gateway responded on this Wi-Fi. Enter its IP manually or ensure run_gateway.ps1 is running."
                                        } else {
                                            "Found ${found.size} local station${if (found.size == 1) "" else "s"} — tap to select."
                                        }
                                        discovering = false
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(if (discovering) "Searching Wi-Fi LAN…" else "Find on Wi-Fi")
                            }
                            if (discoveredList.isNotEmpty()) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    discoveredList.forEach { gw ->
                                        FilterChip(
                                            selected = gatewayUrl == gw.url,
                                            onClick = { onGatewayUrlChange(gw.url) },
                                            label = { Text("${gw.stationName} (${gw.host}:${gw.port})") },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                        )
                                    }
                                }
                            }
                            discoveryMessage?.let { msg ->
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (discoveredList.isNotEmpty()) colors.success.onContainer else colors.textSecondary,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                enabled = !gatewayBusy && gatewayUrl.isNotBlank(),
                                onClick = {
                                    gatewayBusy = true
                                    scope.launch {
                                        when (val res = onCheckGateway(gatewayUrl)) {
                                            is GatewayHealthResult.Online -> {
                                                gatewayMessageOk = true
                                                gatewayMessage = "Gateway online (${res.health.stationName} · ${res.health.gatewayId.take(8)}…) · ${res.health.incidentCount} stored"
                                            }
                                            is GatewayHealthResult.Error -> {
                                                gatewayMessageOk = false
                                                gatewayMessage = res.message
                                            }
                                        }
                                        gatewayBusy = false
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("Test")
                            }
                            Button(
                                enabled = !gatewayBusy && gatewayUrl.isNotBlank(),
                                onClick = {
                                    gatewayBusy = true
                                    scope.launch {
                                        val res = onSyncGateway(gatewayUrl)
                                        val ackSuffix = if (res.responderAcksPulled > 0) {
                                            " · ${res.responderAcksPulled} responder confirmation(s) received"
                                        } else {
                                            ""
                                        }
                                        if (res.error != null && res.stored == 0 && res.duplicates == 0 && res.responderAcksPulled == 0) {
                                            gatewayMessageOk = false
                                            gatewayMessage = res.error
                                        } else if (res.attempted == 0) {
                                            gatewayMessageOk = true
                                            gatewayMessage = if (res.responderAcksPulled > 0) {
                                                "All reports already synced · ${res.responderAcksPulled} responder confirmation(s) received."
                                            } else {
                                                "All active reports are already recorded at the gateway."
                                            }
                                        } else {
                                            gatewayMessageOk = res.failed == 0
                                            gatewayMessage = "Gateway confirmed ${res.stored + res.duplicates} of ${res.attempted} report(s)" +
                                                ackSuffix +
                                                if (res.failed > 0) " (${res.failed} failed: ${res.error})." else "."
                                        }
                                        gatewayBusy = false
                                    }
                                },
                                modifier = Modifier
                                    .weight(1.4f)
                                    .defaultMinSize(minHeight = 48.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AfternetPalette.DeepTeal,
                                    contentColor = Color.White,
                                ),
                            ) {
                                Text(if (gatewayBusy) "Syncing…" else "Sync Reports")
                            }
                        }
                        gatewayMessage?.let { msg ->
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (gatewayMessageOk) colors.success.onContainer else colors.critical.accent,
                            )
                        }
                    }
                }
            }

            if (onImportAirGapPacket != null) {
                item(key = "airgap_import_card") {
                    var packetInput by remember { mutableStateOf("") }
                    var importing by remember { mutableStateOf(false) }
                    var importFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

                    AfternetSurfaceCard {
                        Text(
                            text = "Air-Gapped Packet Import (QR / SMS)",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = "Paste an AFTERNET:V1: report packet or AFTERNET:ACK: confirmation code received from a scanned QR code or text message without Bluetooth or Wi-Fi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                        OutlinedTextField(
                            value = packetInput,
                            onValueChange = { packetInput = it },
                            label = { Text("Relay / Receipt Code") },
                            placeholder = { Text("AFTERNET:V1:... or AFTERNET:ACK:...") },
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            enabled = !importing && packetInput.isNotBlank(),
                            onClick = {
                                importing = true
                                scope.launch {
                                    val res = onImportAirGapPacket(packetInput)
                                    importFeedback = when (res) {
                                        is AirGapImportOutcome.ImportedMessage -> {
                                            packetInput = ""
                                            true to if (res.duplicate) {
                                                "Report ${res.messageId.take(8)}… is already stored locally."
                                            } else {
                                                "Verified and stored SOS ${res.messageId.take(8)}… locally; queued for relay."
                                            }
                                        }
                                        is AirGapImportOutcome.AppliedReceipt -> {
                                            packetInput = ""
                                            true to "Responder confirmation by ${res.responderName} recorded for ${res.messageId.take(8)}…."
                                        }
                                        is AirGapImportOutcome.Rejected -> false to res.reason
                                    }
                                    importing = false
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AfternetPalette.DeepTeal,
                                contentColor = Color.White,
                            ),
                        ) {
                            Text(if (importing) "Verifying…" else "Import Air-Gapped Packet")
                        }
                        importFeedback?.let { (ok, text) ->
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ok) colors.success.onContainer else colors.critical.accent,
                            )
                        }
                    }
                }
            }

            if (advisories.isNotEmpty()) {
                item(key = "cached_advisories_card") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeader(
                            title = "Station Safety Advisories",
                            subtitle = "Cached during local gateway sync",
                        )
                        advisories.take(3).forEach { adv ->
                            HonestNoticeBanner(
                                title = "[${adv.severity}] ${adv.title}",
                                body = "${adv.body}\n— ${adv.issuedBy} (${adv.stationName})",
                                tone = if (adv.severity == "CRITICAL") colors.critical else colors.info,
                                icon = Icons.Outlined.Info,
                            )
                        }
                    }
                }
            }

            item(key = "bg_notice") {
                HonestNoticeBanner(
                    title = if (backgroundRelayRunning) {
                        "Background relay service active"
                    } else {
                        stringResource(R.string.nearby_foreground_notice_title)
                    },
                    body = if (backgroundRelayRunning) {
                        "AFTERNET Relay is running in Android connected-device service mode so transfers continue across app switches. Strict OEM battery savers can still pause radios if force-stopped."
                    } else {
                        stringResource(R.string.nearby_foreground_notice_body)
                    },
                    tone = if (backgroundRelayRunning) colors.success else colors.warning,
                    icon = Icons.Outlined.WarningAmber,
                )
            }

            item(key = "scope_notice") {
                HonestNoticeBanner(
                    title = "No personal info in discovery signals",
                    body = "AFTERNET broadcasts only its service identifier over Bluetooth. Emergency text and coordinates are never included in public discovery signals.",
                    tone = colors.info,
                    icon = Icons.Outlined.Info,
                )
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun ReadinessRow(label: String, value: String, ok: Boolean) {
    val colors = AfternetTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
        )
        StatusPill(
            label = value,
            tone = if (ok) colors.success else colors.unavailable,
        )
    }
}

@Composable
private fun PeerCard(link: PeerLink) {
    val colors = AfternetTheme.colors
    val (healthLabel, toneEnum) = friendlyPeerHealth(link)
    val rssiLabel = remember(link.rssi) { formatRssiProximity(link.rssi) }
    val tone = when (toneEnum) {
        ReportVisualTone.SUCCESS -> colors.success
        ReportVisualTone.INFO -> colors.info
        ReportVisualTone.WARNING -> colors.warning
        ReportVisualTone.CRITICAL -> colors.critical
        ReportVisualTone.NEUTRAL -> colors.neutral
    }
    AfternetSurfaceCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = link.remoteDeviceId?.let { "AFTERNET Peer ${it.take(8)}" } ?: "Identifying nearby phone…",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = link.establishedAtMs?.let { "Connected since ${formatTime(it)}" }
                        ?: "Verifying protocol compatibility",
                    style = AfternetMonoStyles.timestamp,
                    color = colors.textSecondary,
                )
                rssiLabel?.let { proximity ->
                    Text(
                        text = proximity,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.info.accent,
                    )
                }
            }
            StatusPill(label = healthLabel, tone = tone)
        }
    }
}
