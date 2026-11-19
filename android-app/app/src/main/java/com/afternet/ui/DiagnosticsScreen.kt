package com.afternet.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.afternet.devtest.DevSwitches
import com.afternet.devtest.DeveloperMessageTest
import com.afternet.messaging.MessagingFaults
import com.afternet.storage.StorageFaults
import com.afternet.transport.BleCapabilityDetector
import com.afternet.transport.DevTransferFaults
import com.afternet.transport.LinkState
import com.afternet.transport.PeerLink
import com.afternet.transport.TransportKind
import com.afternet.transport.TransportManager

/**
 * Status and developer screen. It shows measured capabilities and real BLE state only.
 * The developer section is temporary and labelled as such.
 */
@Composable
fun DiagnosticsScreen(
    localDeviceId: String,
    transports: TransportManager,
    devTest: DeveloperMessageTest,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var capabilities by remember { mutableStateOf(BleCapabilityDetector.detect(context)) }
    // Re-measure on every resume so Bluetooth or permission changes made outside the app are reflected.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) capabilities = BleCapabilityDetector.detect(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        capabilities = BleCapabilityDetector.detect(context)
    }
    val bleStatus by transports.statuses.getValue(TransportKind.BLE_GATT).collectAsState()
    val bleLinks by transports.linkStates.getValue(TransportKind.BLE_GATT).collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back to settings") }
        Text("AFTERNET Developer Diagnostics", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Debug build only. Shows measured runtime BLE capabilities, raw link state, and fault-injection switches.",
            style = MaterialTheme.typography.bodySmall,
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("This phone", style = MaterialTheme.typography.titleMedium)
                Text("Device ID: ${localDeviceId.take(8)}… (random, created on this phone)")
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Measured Bluetooth capabilities", style = MaterialTheme.typography.titleMedium)
                CapabilityRow("Bluetooth LE hardware", capabilities.hasBleFeature)
                // Live adapter state from the transport, so a Bluetooth switch shows here without reopening the screen.
                CapabilityRow("Bluetooth turned on", bleStatus.bluetoothEnabled ?: capabilities.bluetoothEnabled)
                CapabilityRow("Can scan", capabilities.canScan)
                CapabilityRow("Can advertise", capabilities.canAdvertise)
                CapabilityRow("GATT server role", capabilities.canGattServer)
                CapabilityRow("GATT client role", capabilities.canGattClient)
                CapabilityRow("Permissions granted", capabilities.permissionsGranted)
                if (!capabilities.permissionsGranted) {
                    Button(
                        onClick = { permissionLauncher.launch(capabilities.missingPermissions.toTypedArray()) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Grant Bluetooth permissions") }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Native BLE transport", style = MaterialTheme.typography.titleMedium)
                Text("Available: ${yesNo(bleStatus.available)}")
                Text("Advertising: ${yesNo(bleStatus.advertising)}")
                Text("Scanning: ${yesNo(bleStatus.scanning)}")
                bleStatus.reason?.let { Text("Note: $it", style = MaterialTheme.typography.bodySmall) }
                Spacer(modifier = Modifier.padding(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            capabilities = BleCapabilityDetector.detect(context)
                            transports.start()
                        },
                        enabled = capabilities.transportUsable && !bleStatus.available,
                    ) { Text("Start BLE") }
                    Button(
                        onClick = { transports.stop() },
                        enabled = bleStatus.available,
                    ) { Text("Stop BLE") }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("BLE links", style = MaterialTheme.typography.titleMedium)
                if (bleLinks.isEmpty()) {
                    Text("No links yet. Nearby AFTERNET devices appear here after a GATT connection.")
                }
                bleLinks.forEach { link -> LinkLine(link) }
            }
        }

        DeveloperTestCard(devTest = devTest, links = bleLinks)

        Text(
            "Not implemented yet: multi-hop routing and inventory exchange, background relay. " +
                "A BLE link here does not mean a message was delivered.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun LinkLine(link: PeerLink) {
    val direction = if (link.outgoing) "outgoing" else "incoming"
    val peer = link.remoteDeviceId?.take(8) ?: "not identified"
    Text("${link.state} · $direction · peer $peer · protocol v${link.protocolVersion ?: "-"}")
    // A session ID is shown only for a link that is still active. A closed link never shows a session as current.
    val active = link.state != LinkState.DISCONNECTED && link.state != LinkState.CLOSING
    if (active) {
        Text(
            "session ${link.sessionId ?: "-"} · heartbeat ${if (link.heartbeatSupported) "on" else "off"} · " +
                "missed probes ${link.missedProbes}",
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
        )
    }
    val stamps = buildList {
        link.createdAtMs?.let { add("opened ${formatTime(it)}") }
        link.establishedAtMs?.let { add("established ${formatTime(it)}") }
        link.lastActivityMs?.let { if (active) add("last activity ${formatTime(it)}") }
        link.closedAtMs?.let { add("closed ${formatTime(it)}") }
    }
    if (stamps.isNotEmpty()) Text(stamps.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
    link.closeReason?.let { Text("reason: $it", style = MaterialTheme.typography.bodySmall) }
}

/** Developer-only. Temporary test controls. Not part of the SOS flow. */
@Composable
private fun DeveloperTestCard(devTest: DeveloperMessageTest, links: List<PeerLink>) {
    val notes by devTest.notes.collectAsState()
    var outgoing by remember { mutableStateOf(DevSwitches.outgoingConnectionsEnabled) }
    var assumeMtu23 by remember { mutableStateOf(DevSwitches.assumeDefaultMtu) }
    var skipMtu by remember { mutableStateOf(DevSwitches.simulateMissingMtuCallback) }
    var failCommit by remember { mutableStateOf(StorageFaults.failAfterMessageInsertOnce) }
    var dropAck by remember { mutableStateOf(MessagingFaults.dropNextStoredAck) }
    var cutAfter by remember { mutableIntStateOf(DevTransferFaults.disconnectAfterFragment) }
    var suppressPong by remember { mutableStateOf(DevTransferFaults.suppressPong) }
    val peer = links.firstOrNull { it.state == LinkState.ESTABLISHED && it.remoteDeviceId != null }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Developer test controls", style = MaterialTheme.typography.titleMedium)
            Text(
                "Temporary, for two-phone tests. Test reports are created through the normal report path and " +
                    "are marked AFTERNET_TEST in the description.",
                style = MaterialTheme.typography.bodySmall,
            )

            Text("Sending", style = MaterialTheme.typography.titleSmall)
            if (peer == null) {
                Text("No established link. Connect two phones first.")
            } else {
                Text("Peer ${peer.remoteDeviceId?.take(8)} · session ${peer.sessionId ?: "pending"}")
            }
            Button(onClick = { devTest.createTestReport(large = false) }, modifier = Modifier.fillMaxWidth()) {
                Text("Create test report (small) and send")
            }
            Button(onClick = { devTest.createTestReport(large = true) }, modifier = Modifier.fillMaxWidth()) {
                Text("Create test report (large, 900 bytes) and send")
            }
            OutlinedButton(onClick = { devTest.resendLast() }, modifier = Modifier.fillMaxWidth()) {
                Text("Resend last test report (same ID)")
            }

            Text("Failure injection (one-shot)", style = MaterialTheme.typography.titleSmall)
            OutlinedButton(
                onClick = {
                    failCommit = !failCommit
                    StorageFaults.failAfterMessageInsertOnce = failCommit
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Fail next incoming commit after the row is written: ${onOff(failCommit)}") }
            OutlinedButton(
                onClick = {
                    dropAck = !dropAck
                    MessagingFaults.dropNextStoredAck = dropAck
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Drop next STORED ACK after commit: ${onOff(dropAck)}") }
            OutlinedButton(
                onClick = {
                    cutAfter = if (cutAfter == 0) 2 else 0
                    DevTransferFaults.disconnectAfterFragment = cutAfter
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (cutAfter == 0) {
                        "Cut next MESSAGE after fragment 2 of the transfer: off"
                    } else {
                        "Cut next MESSAGE after fragment 2 of the transfer: armed (one-shot)"
                    },
                )
            }
            OutlinedButton(
                onClick = { devTest.sendConflictingCopy() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Send conflicting copy of the last test report (same ID, other content)") }
            OutlinedButton(
                onClick = {
                    suppressPong = !suppressPong
                    DevTransferFaults.suppressPong = suppressPong
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Do not answer heartbeat PINGs (stale-link test): ${onOff(suppressPong)}") }

            Text("Connection experiments", style = MaterialTheme.typography.titleSmall)
            OutlinedButton(
                onClick = {
                    outgoing = !outgoing
                    DevSwitches.outgoingConnectionsEnabled = outgoing
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Outgoing connections: ${onOff(outgoing)}") }
            OutlinedButton(
                onClick = {
                    assumeMtu23 = !assumeMtu23
                    DevSwitches.assumeDefaultMtu = assumeMtu23
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Frame as ATT MTU 23: ${onOff(assumeMtu23)}") }
            OutlinedButton(
                onClick = {
                    skipMtu = !skipMtu
                    DevSwitches.simulateMissingMtuCallback = skipMtu
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Simulate missing MTU callback: ${onOff(skipMtu)}") }

            Text("Developer notes", style = MaterialTheme.typography.titleSmall)
            if (notes.isEmpty()) Text("Nothing yet.", style = MaterialTheme.typography.bodySmall)
            notes.takeLast(12).forEach { line ->
                Text(line, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun CapabilityRow(label: String, value: Boolean) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label)
        Text(yesNo(value), style = MaterialTheme.typography.bodyMedium)
    }
}

private fun yesNo(value: Boolean): String = if (value) "yes" else "no"

private fun onOff(value: Boolean): String = if (value) "on" else "off"
