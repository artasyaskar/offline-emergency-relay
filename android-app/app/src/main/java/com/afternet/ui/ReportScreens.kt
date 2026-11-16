package com.afternet.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.afternet.location.LastKnownLocation
import com.afternet.protocol.AfternetProtocol
import com.afternet.protocol.DeliveryState
import com.afternet.protocol.Location
import com.afternet.storage.ReportRepository
import com.afternet.storage.ReportRow
import com.afternet.storage.SosCategory
import com.afternet.storage.SosDraft
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFormat: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm").withZone(ZoneId.systemDefault())

private val PRIORITY_OPTIONS = listOf(
    1 to "Critical",
    2 to "High",
    3 to "Medium",
    4 to "Low",
    5 to "Routine",
)

fun formatTime(ms: Long): String = timeFormat.format(Instant.ofEpochMilli(ms))

private fun categoryLabel(protocolName: String): String =
    SosCategory.entries.firstOrNull { it.protocolName == protocolName }?.label ?: protocolName

/** Sender-side label. Never says rescue: STORED_BY_PEER means a phone stored the copy, nothing more. */
private fun deliveryLabel(state: String): String = when (state) {
    "QUEUED_FOR_TRANSFER" -> "Queued for transfer"
    "SENDING" -> "Sending"
    "AWAITING_STORED_ACK" -> "Sent, waiting for the peer to store it"
    "STORED_BY_PEER" -> "Stored by the peer (not a responder)"
    "FAILED" -> "Failed on this session"
    else -> state
}

private fun priorityLabel(priority: Int): String =
    PRIORITY_OPTIONS.firstOrNull { it.first == priority }?.let { "${it.first} ${it.second}" } ?: priority.toString()

/**
 * User-facing state for one report on this phone. Only SAVED_LOCALLY is reachable today.
 * Nothing here says help is coming.
 */
fun reportStateLabel(row: ReportRow, nowMs: Long): String = when {
    row.cancelled -> "Cancelled on this phone. Not forwarded."
    nowMs >= row.expiresAtMs -> "Expired. No longer forwarded."
    !row.isLocalOrigin -> "Received from another phone and saved on this phone."
    // Per-peer delivery records from Room. These take precedence over the local-only copy state.
    row.peerStoredCount > 0 ->
        "Stored on ${row.peerStoredCount} nearby phone(s). Not yet confirmed to any responder."
    row.latestPeerState == "QUEUED_FOR_TRANSFER" -> "Waiting to send to a nearby phone."
    row.latestPeerState == "SENDING" || row.latestPeerState == "AWAITING_STORED_ACK" ->
        "Sent to a nearby phone. Waiting for it to confirm storage."
    row.latestPeerState == "FAILED" ->
        "The last transfer to a nearby phone failed. It will be retried on the next connection."
    row.deliveryState == DeliveryState.SAVED_LOCALLY.name ->
        "Saved on this phone. Not yet sent to any other phone."
    else -> row.deliveryState
}

/** Current time that refreshes every 30 seconds, so expiry labels update without a restart. */
@Composable
private fun rememberNow(): Long = produceState(initialValue = System.currentTimeMillis()) {
    while (true) {
        value = System.currentTimeMillis()
        delay(30_000L)
    }
}.value

@Composable
fun HomeScreen(
    rows: List<ReportRow>,
    onCreate: () -> Unit,
    onOpen: (String) -> Unit,
    onDiagnostics: () -> Unit,
) {
    val now = rememberNow()
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("AFTERNET", style = MaterialTheme.typography.headlineMedium) }
        item {
            Text(
                "Reports are saved on this phone first. Forwarding to other phones is not active yet.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        item {
            Button(onClick = onCreate, modifier = Modifier.fillMaxWidth()) {
                Text("Create emergency SOS")
            }
        }
        item { Text("Reports on this phone", style = MaterialTheme.typography.titleMedium) }
        if (rows.isEmpty()) {
            item { Text("No reports yet.") }
        }
        items(rows, key = { it.messageId }) { row ->
            ReportCard(row = row, nowMs = now, onClick = { onOpen(row.messageId) })
        }
        item {
            OutlinedButton(onClick = onDiagnostics, modifier = Modifier.fillMaxWidth()) {
                Text("Bluetooth diagnostics")
            }
        }
    }
}

@Composable
private fun ReportCard(row: ReportRow, nowMs: Long, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "${categoryLabel(row.category)} · Priority ${priorityLabel(row.priority)}",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(formatTime(row.createdAtMs), style = MaterialTheme.typography.bodySmall)
            Text(row.content, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(reportStateLabel(row, nowMs), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun CreateSosScreen(
    repository: ReportRepository,
    onSaved: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var category by rememberSaveable { mutableStateOf(SosCategory.MEDICAL) }
    var priority by rememberSaveable { mutableIntStateOf(2) }
    var description by rememberSaveable { mutableStateOf("") }
    var includeLocation by rememberSaveable { mutableStateOf(false) }
    var location by remember { mutableStateOf<Location?>(null) }
    var locationNote by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    val trimmed = description.trim()
    val bytes = trimmed.toByteArray(Charsets.UTF_8).size
    val tooLong = bytes > AfternetProtocol.MAX_CONTENT_BYTES
    val canSave = !saving && trimmed.isNotEmpty() && !tooLong

    fun readLocation() {
        val fix = LastKnownLocation.read(context)
        location = fix
        locationNote = if (fix != null) {
            "Location attached (accuracy ${fix.accuracyM?.let { "%.0f m".format(it) } ?: "unknown"})."
        } else {
            "No recent location fix on this phone. The report will be saved without location."
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (results.values.any { it }) {
            readLocation()
        } else {
            includeLocation = false
            location = null
            locationNote = "Location permission was denied. The report will be saved without location."
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Create emergency SOS", style = MaterialTheme.typography.headlineSmall)
        Text(
            "The report is saved on this phone first. No internet or nearby phone is needed.",
            style = MaterialTheme.typography.bodyMedium,
        )

        Text("Emergency type", style = MaterialTheme.typography.titleSmall)
        SosCategory.entries.forEach { option ->
            ChoiceRow(label = option.label, selected = category == option) { category = option }
        }

        Text("Priority", style = MaterialTheme.typography.titleSmall)
        PRIORITY_OPTIONS.forEach { (value, label) ->
            ChoiceRow(label = "$value $label", selected = priority == value) { priority = value }
        }

        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text("Description") },
            supportingText = {
                Text(
                    "$bytes of ${AfternetProtocol.MAX_CONTENT_BYTES} bytes",
                    color = if (tooLong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
            },
            isError = tooLong,
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Include my location", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Off by default. Shared only with this report.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(
                checked = includeLocation,
                onCheckedChange = { on ->
                    includeLocation = on
                    if (on) {
                        if (LastKnownLocation.hasPermission(context)) {
                            readLocation()
                        } else {
                            permissionLauncher.launch(LastKnownLocation.REQUIRED_PERMISSIONS)
                        }
                    } else {
                        location = null
                        locationNote = null
                    }
                },
            )
        }
        locationNote?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Button(
            enabled = canSave,
            onClick = {
                saving = true
                error = null
                scope.launch {
                    val result = repository.createReport(
                        SosDraft(
                            category = category,
                            priority = priority,
                            description = trimmed,
                            location = if (includeLocation) location else null,
                        ),
                    )
                    saving = false
                    when (result) {
                        is ReportRepository.CreateResult.Saved -> onSaved(result.messageId)
                        is ReportRepository.CreateResult.Rejected -> error = result.reason
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (saving) "Saving..." else "Save SOS on this phone")
        }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text(label)
    }
}

@Composable
fun ReportDetailScreen(
    repository: ReportRepository,
    messageId: String,
    onBack: () -> Unit,
) {
    val rows by repository.reports.collectAsState(initial = emptyList())
    val row = rows.firstOrNull { it.messageId == messageId }
    val deliveryFlow = remember(messageId) { repository.observeDeliveries(messageId) }
    val deliveries by deliveryFlow.collectAsState(initial = emptyList())
    val now = rememberNow()
    val scope = rememberCoroutineScope()
    var confirmCancel by remember { mutableStateOf(false) }

    if (row == null) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("This report is no longer on this phone.")
            OutlinedButton(onClick = onBack) { Text("Back") }
        }
        return
    }

    val cancellable = !row.cancelled && now < row.expiresAtMs

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Report details", style = MaterialTheme.typography.headlineSmall)
        Text(reportStateLabel(row, now), style = MaterialTheme.typography.titleSmall)
        DetailLine("Emergency type", categoryLabel(row.category))
        DetailLine("Priority", priorityLabel(row.priority))
        DetailLine("Created", formatTime(row.createdAtMs))
        DetailLine("Expires", formatTime(row.expiresAtMs))
        DetailLine(
            "Origin",
            if (row.isLocalOrigin) {
                "This phone"
            } else {
                "Received from peer ${row.receivedFromPeerId?.take(8) ?: "unknown"}" +
                    (row.receivedAtMs?.let { " at ${formatTime(it)}" } ?: "")
            },
        )
        if (row.isLocalOrigin) {
            Text("Sent to nearby phones (this phone's record of each peer)", style = MaterialTheme.typography.titleSmall)
            if (deliveries.isEmpty()) {
                Text("Not sent to any phone yet.", style = MaterialTheme.typography.bodyMedium)
            }
            deliveries.forEach { d ->
                DetailLine(
                    "Peer ${d.peerId.take(8)}",
                    "${deliveryLabel(d.state)} · attempts ${d.attempts} · session ${d.lastSessionId ?: "-"}" +
                        (d.lastError?.let { " · $it" } ?: ""),
                )
            }
        }
        DetailLine(
            "Location",
            if (row.latitude != null && row.longitude != null) {
                "%.5f, %.5f (accuracy %s)".format(
                    row.latitude,
                    row.longitude,
                    row.locationAccuracyM?.let { "%.0f m".format(it) } ?: "unknown",
                )
            } else {
                "Not included"
            },
        )
        Text("Description", style = MaterialTheme.typography.titleSmall)
        Text(row.content)
        DetailLine("Report ID", row.messageId)

        Spacer(modifier = Modifier.height(8.dp))
        if (cancellable) {
            OutlinedButton(onClick = { confirmCancel = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Cancel report on this phone")
            }
        }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }

    if (confirmCancel) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            title = { Text("Cancel this report?") },
            text = {
                Text("The report stays in this phone's history, marked cancelled. It will not be forwarded.")
            },
            confirmButton = {
                Button(onClick = {
                    confirmCancel = false
                    scope.launch { repository.cancelReport(messageId) }
                }) { Text("Cancel report") }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancel = false }) { Text("Keep") }
            },
        )
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
