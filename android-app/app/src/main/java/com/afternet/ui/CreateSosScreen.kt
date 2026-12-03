package com.afternet.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.afternet.R
import com.afternet.location.LastKnownLocation
import com.afternet.protocol.AfternetProtocol
import com.afternet.protocol.EmergencyIntelligence
import com.afternet.protocol.Location
import com.afternet.protocol.MessagePolicy
import com.afternet.storage.ReportRepository
import com.afternet.storage.SosCategory
import com.afternet.storage.SosDraft
import com.afternet.ui.components.AfternetSurfaceCard
import com.afternet.ui.components.HonestNoticeBanner
import com.afternet.ui.components.TactileSosButton
import com.afternet.ui.components.categoryIcon
import com.afternet.ui.theme.AfternetMonoStyles
import com.afternet.ui.theme.AfternetPalette
import com.afternet.ui.theme.AfternetTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateSosScreen(
    repository: ReportRepository,
    onSaved: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onAfterCommit: () -> Unit = {},
    defaultTtlHours: Int = 24,
    medicalSummary: String? = null,
    locationReader: () -> Location? = defaultLocationReader(),
    freshLocationReader: (suspend () -> Location?)? = null,
    hasLocationPermission: () -> Boolean = defaultLocationPermissionCheck(),
) {
    val colors = AfternetTheme.colors
    val scope = rememberCoroutineScope()

    var category by rememberSaveable { mutableStateOf(SosCategory.MEDICAL) }
    var priority by rememberSaveable { mutableIntStateOf(2) }
    var description by rememberSaveable { mutableStateOf("") }
    var affectedText by rememberSaveable { mutableStateOf("") }
    var includeLocation by rememberSaveable { mutableStateOf(false) }
    var location by remember { mutableStateOf<Location?>(null) }
    var locationNote by remember { mutableStateOf<String?>(null) }
    var showConfirmation by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    val trimmed = description.trim()
    val utf8Bytes = trimmed.toByteArray(Charsets.UTF_8).size
    val tooLong = utf8Bytes > AfternetProtocol.MAX_CONTENT_BYTES

    val parsedAffected: Int? = affectedText.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
    val affectedInvalid = affectedText.trim().isNotEmpty() &&
        (parsedAffected == null || parsedAffected !in 1..MessagePolicy.MAX_AFFECTED_PEOPLE)

    val canSubmit = !saving && trimmed.isNotEmpty() && !tooLong && !affectedInvalid

    val context = LocalContext.current
    val deniedMsg = stringResource(R.string.sos_location_denied)
    val unavailableMsg = stringResource(R.string.sos_location_unavailable)

    fun formatLocationNote(fix: Location?): String = if (fix != null) {
        val acc = fix.accuracyM?.let { "±%.0f m".format(it) } ?: "accuracy unknown"
        val captured = fix.capturedAtMs?.let { " · captured ${formatTime(it)}" } ?: ""
        "Location ready (${"%.5f".format(fix.lat)}, ${"%.5f".format(fix.lon)}, $acc$captured)."
    } else if (freshLocationReader != null) {
        LastKnownLocation.unavailableReason(context)
    } else {
        unavailableMsg
    }

    fun captureLocation() {
        val cached = locationReader()
        location = cached
        if (freshLocationReader != null && cached == null) {
            locationNote = "Acquiring Fused/GPS fix…"
            scope.launch {
                val fresh = freshLocationReader.invoke() ?: locationReader()
                if (includeLocation) {
                    location = fresh
                    locationNote = formatLocationNote(fresh)
                }
            }
        } else {
            locationNote = formatLocationNote(cached)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (results.values.any { it }) {
            captureLocation()
        } else {
            includeLocation = false
            location = null
            locationNote = deniedMsg
        }
    }

    fun toggleLocation(enable: Boolean) {
        includeLocation = enable
        if (enable) {
            if (hasLocationPermission()) {
                captureLocation()
            } else {
                permissionLauncher.launch(LastKnownLocation.REQUIRED_PERMISSIONS)
            }
        } else {
            location = null
            locationNote = null
        }
    }

    fun appendTemplate(text: String) {
        val candidate = if (description.isBlank()) text else "${description.trimEnd()} — $text"
        if (candidate.toByteArray(Charsets.UTF_8).size <= AfternetProtocol.MAX_CONTENT_BYTES) {
            description = candidate
        }
    }

    fun commitReport() {
        if (saving) return // Guard against repeated taps
        saving = true
        error = null
        showConfirmation = false
        scope.launch {
            val result = try {
                repository.createReport(
                    SosDraft(
                        category = category,
                        priority = priority,
                        description = trimmed,
                        location = if (includeLocation) location else null,
                        affectedPeople = parsedAffected,
                        ttlHours = defaultTtlHours,
                    ),
                )
            } catch (e: Exception) {
                ReportRepository.CreateResult.Rejected("Could not save locally: ${e.message ?: "storage error"}")
            }
            saving = false
            when (result) {
                is ReportRepository.CreateResult.Saved -> {
                    onAfterCommit()
                    onSaved(result.messageId)
                }
                is ReportRepository.CreateResult.Rejected -> {
                    error = result.reason
                }
            }
        }
    }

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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.sos_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.textPrimary,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = stringResource(R.string.sos_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }

            // 1. Category Selector (All 7 product categories)
            AfternetSurfaceCard(contentPadding = PaddingValues(14.dp)) {
                Text(
                    text = stringResource(R.string.sos_category_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SosCategory.entries.forEach { option ->
                        val selected = category == option
                        val chipBg = if (selected) colors.info.container else colors.surfaceRecessed
                        val chipBorder = if (selected) colors.info.accent else colors.surfaceBorder
                        val chipInk = if (selected) colors.info.onContainer else colors.textPrimary
                        Row(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(chipBg)
                                .border(if (selected) 1.5.dp else 1.dp, chipBorder, RoundedCornerShape(12.dp))
                                .selectable(
                                    selected = selected,
                                    onClick = { category = option },
                                    role = Role.RadioButton,
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = categoryIcon(option.protocolName),
                                contentDescription = null,
                                tint = if (selected) colors.info.accent else colors.textSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = chipInk,
                            )
                        }
                    }
                }
            }

            // 2. Urgency Priority (1..5)
            AfternetSurfaceCard(contentPadding = PaddingValues(14.dp)) {
                Text(
                    text = stringResource(R.string.sos_priority_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        1 to "1 · Critical",
                        2 to "2 · High",
                        3 to "3 · Medium",
                        4 to "4 · Low",
                        5 to "5 · Routine",
                    ).forEach { (value, label) ->
                        val selected = priority == value
                        val tone = when (value) {
                            1 -> colors.critical
                            2 -> colors.warning
                            else -> colors.info
                        }
                        Surface(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .selectable(
                                    selected = selected,
                                    onClick = { priority = value },
                                    role = Role.RadioButton,
                                ),
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) tone.container else colors.surfaceRecessed,
                            border = BorderStroke(
                                if (selected) 1.5.dp else 1.dp,
                                if (selected) tone.accent else colors.surfaceBorder,
                            ),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) tone.onContainer else colors.textPrimary,
                                )
                            }
                        }
                    }
                }
            }

            // 3. Description + 1-Tap Quick Templates + UTF-8 Byte Counter
            AfternetSurfaceCard(contentPadding = PaddingValues(14.dp)) {
                Text(
                    text = stringResource(R.string.sos_description_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = "Quick fill templates (optional — edit freely)",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                )
                OutlinedButton(
                    onClick = {
                        category = SosCategory.OTHER
                        priority = 5
                        description = "${EmergencyIntelligence.SAFE_CHECKIN_PREFIX} Safe at shelter / landmark — uninjured, reachable here."
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("I Am Safe / Shelter Check-In (P5)")
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    quickTemplatesFor(category).forEach { tpl ->
                        FilterChip(
                            selected = description.contains(tpl),
                            onClick = { appendTemplate(tpl) },
                            label = { Text(tpl) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        )
                    }
                    listOf("Children / elderly", "Road blocked", "Need water").forEach { tag ->
                        FilterChip(
                            selected = description.contains(tag),
                            onClick = { appendTemplate(tag) },
                            label = { Text("+ $tag") },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        )
                    }
                    medicalSummary?.takeIf { it.isNotBlank() }?.let { ice ->
                        FilterChip(
                            selected = description.contains(ice),
                            onClick = { appendTemplate(ice) },
                            label = { Text("+ Attach Medical ID") },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        )
                    }
                }
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    placeholder = { Text(stringResource(R.string.sos_description_placeholder)) },
                    supportingText = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = if (tooLong) "Exceeds protocol limit" else "Required · plain text",
                                color = if (tooLong) colors.critical.accent else colors.textSecondary,
                            )
                            Text(
                                text = "$utf8Bytes / ${AfternetProtocol.MAX_CONTENT_BYTES} B",
                                style = AfternetMonoStyles.timestamp,
                                color = if (tooLong) colors.critical.accent else colors.textSecondary,
                            )
                        }
                    },
                    isError = tooLong,
                    minLines = 3,
                    maxLines = 6,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 4. Optional Affected People
            AfternetSurfaceCard(contentPadding = PaddingValues(14.dp)) {
                Text(
                    text = stringResource(R.string.sos_affected_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val current = parsedAffected ?: 0
                            affectedText = if (current <= 1) "" else (current - 1).toString()
                        },
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics { contentDescription = "Decrease affected people count" },
                        contentPadding = PaddingValues(0.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Outlined.Remove, contentDescription = null)
                    }
                    OutlinedTextField(
                        value = affectedText,
                        onValueChange = { input ->
                            if (input.length <= 6 && input.all { it.isDigit() }) {
                                affectedText = input
                            }
                        },
                        placeholder = { Text(stringResource(R.string.sos_affected_hint)) },
                        singleLine = true,
                        isError = affectedInvalid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = {
                            val current = parsedAffected ?: 0
                            affectedText = (current + 1).coerceAtMost(MessagePolicy.MAX_AFFECTED_PEOPLE).toString()
                        },
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics { contentDescription = "Increase affected people count" },
                        contentPadding = PaddingValues(0.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                    }
                }
                if (affectedInvalid) {
                    Text(
                        text = "Enter a number between 1 and ${MessagePolicy.MAX_AFFECTED_PEOPLE}, or leave empty.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.critical.accent,
                    )
                }
            }

            // 5. Optional Location (full-row toggleable — fixes known issue #1!)
            AfternetSurfaceCard(contentPadding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .toggleable(
                            value = includeLocation,
                            role = Role.Switch,
                            onValueChange = { toggleLocation(it) },
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LocationOn,
                        contentDescription = null,
                        tint = if (includeLocation) colors.info.accent else colors.textSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.sos_location_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = stringResource(R.string.sos_location_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                    Switch(
                        checked = includeLocation,
                        onCheckedChange = null, // Handled by full-row toggleable
                    )
                }
                locationNote?.let { note ->
                    Text(
                        text = note,
                        style = AfternetMonoStyles.timestamp,
                        color = if (location != null) colors.success.onContainer else colors.textSecondary,
                    )
                }
            }

            error?.let { err ->
                HonestNoticeBanner(
                    title = "Cannot save report yet",
                    body = err,
                    tone = colors.critical,
                    icon = Icons.Outlined.WarningAmber,
                )
            }

            TactileSosButton(
                title = if (saving) stringResource(R.string.sos_saving) else stringResource(R.string.sos_review_submit),
                subtitle = "Saves transactionally to this phone first",
                enabled = canSubmit,
                onClick = { showConfirmation = true },
            )

            OutlinedButton(
                onClick = onBack,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(stringResource(R.string.action_cancel))
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showConfirmation) {
        AlertDialog(
            onDismissRequest = { if (!saving) showConfirmation = false },
            title = { Text(stringResource(R.string.sos_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.sos_confirm_body))
                    Text(
                        text = "${category.label} · Priority $priority (${priorityShortLabel(priority)})" +
                            (parsedAffected?.let { " · $it affected" } ?: ""),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = if (includeLocation && location != null) {
                            "Location attached."
                        } else {
                            "Location not attached."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { commitReport() },
                    enabled = !saving,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AfternetPalette.EmergencyRed,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(stringResource(R.string.sos_confirm_action))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showConfirmation = false },
                    enabled = !saving,
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun defaultLocationReader(): () -> Location? {
    val context = LocalContext.current
    return remember(context) { { LastKnownLocation.read(context) } }
}

@Composable
private fun defaultLocationPermissionCheck(): () -> Boolean {
    val context = LocalContext.current
    return remember(context) { { LastKnownLocation.hasPermission(context) } }
}

private fun quickTemplatesFor(category: SosCategory): List<String> = when (category) {
    SosCategory.MEDICAL -> listOf(
        "Injured person needs urgent medical aid",
        "Severe bleeding / breathing difficulty",
        "Trapped and unable to walk",
    )
    SosCategory.FIRE -> listOf(
        "Active fire near occupied building",
        "Heavy smoke / people trapped inside",
        "Electrical transformer fire blocking exit",
    )
    SosCategory.RESCUE -> listOf(
        "Collapsed wall — people trapped inside",
        "Person stranded and needs extraction",
        "Vehicle crash blocking access route",
    )
    SosCategory.FLOOD -> listOf(
        "Flash flood rising rapidly",
        "Family stranded on rooftop",
        "Road submerged and impassable",
    )
    SosCategory.VIOLENCE -> listOf(
        "Immediate safety threat — urgent help needed",
        "Crowd panic / injuries reported",
        "Unsafe perimeter blocking safe exit",
    )
    SosCategory.INFRASTRUCTURE -> listOf(
        "Bridge / main road washed out",
        "Downed live power lines across street",
        "Building structural damage — evacuation needed",
    )
    SosCategory.OTHER -> listOf(
        "Urgent emergency assistance required",
        "Multiple residents stranded without aid",
        "Access blocked — relay to nearest responder",
    )
}
