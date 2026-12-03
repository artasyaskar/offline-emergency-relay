package com.afternet.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.afternet.BuildConfig
import com.afternet.R
import com.afternet.location.LastKnownLocation
import com.afternet.storage.MedicalProfile
import com.afternet.storage.ThemePreference
import com.afternet.transport.BleCapabilities
import com.afternet.ui.components.AfternetSurfaceCard
import com.afternet.ui.components.HonestNoticeBanner
import com.afternet.ui.components.StatusPill
import com.afternet.ui.theme.AfternetMonoStyles
import com.afternet.ui.theme.AfternetTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    localDeviceId: String,
    capabilities: BleCapabilities,
    themePreference: ThemePreference,
    retentionHours: Int,
    onSelectTheme: (ThemePreference) -> Unit,
    onSelectRetentionHours: (Int) -> Unit,
    onPurgeExpired: suspend () -> Int,
    onReplayOnboarding: () -> Unit,
    onOpenDiagnostics: (() -> Unit)?,
    modifier: Modifier = Modifier,
    signingKeyFingerprint: String? = null,
    medicalProfile: MedicalProfile? = null,
    onSaveMedicalProfile: ((MedicalProfile) -> Unit)? = null,
    autoRelayEnabled: Boolean = true,
    onSetAutoRelayEnabled: ((Boolean) -> Unit)? = null,
    incomingAlertSoundEnabled: Boolean = true,
    onSetIncomingAlertSoundEnabled: ((Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val colors = AfternetTheme.colors
    val scope = rememberCoroutineScope()
    val hasLocation = remember(context) { LastKnownLocation.hasPermission(context) }

    var confirmPurge by remember { mutableStateOf(false) }
    var purgeFeedback by remember { mutableStateOf<String?>(null) }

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
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.settings_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }

            // Appearance
            AfternetSurfaceCard {
                Text(
                    text = stringResource(R.string.settings_appearance),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        ThemePreference.SYSTEM to stringResource(R.string.settings_theme_system),
                        ThemePreference.LIGHT to stringResource(R.string.settings_theme_light),
                        ThemePreference.DARK to stringResource(R.string.settings_theme_dark),
                    ).forEach { (pref, label) ->
                        FilterChip(
                            selected = themePreference == pref,
                            onClick = { onSelectTheme(pref) },
                            label = { Text(label) },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                        )
                    }
                }
            }

            // Permissions
            AfternetSurfaceCard {
                Text(
                    text = "Permissions",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                SettingsStatusRow(
                    label = "Bluetooth permissions",
                    value = if (capabilities.permissionsGranted) "Granted" else "Not granted",
                    ok = capabilities.permissionsGranted,
                )
                SettingsStatusRow(
                    label = "Optional location permission",
                    value = if (hasLocation) "Granted" else "Off / not requested",
                    ok = hasLocation,
                )
                OutlinedButton(
                    onClick = {
                        runCatching {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            )
                            context.startActivity(intent)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Open Android App Permissions")
                }
            }

            if (onSetAutoRelayEnabled != null || onSetIncomingAlertSoundEnabled != null) {
                AfternetSurfaceCard {
                    Text(
                        text = "Automatic Relay & SOS Alerts",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "Keep AFTERNET ready to exchange offline SOS reports automatically and sound a 3 kHz alert on critical incoming emergencies (P5 Safe Check-Ins stay quiet).",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                    if (onSetAutoRelayEnabled != null) {
                        SettingsSwitchRow(
                            title = "Auto-start nearby BLE relay",
                            subtitle = "Automatically connect and relay reports when Bluetooth is on",
                            checked = autoRelayEnabled,
                            onCheckedChange = onSetAutoRelayEnabled,
                        )
                    }
                    if (onSetIncomingAlertSoundEnabled != null) {
                        SettingsSwitchRow(
                            title = "3 kHz incoming SOS alert sound",
                            subtitle = "Sound triple-pulse rescue tone on incoming P1–P4 emergency reports",
                            checked = incomingAlertSoundEnabled,
                            onCheckedChange = onSetIncomingAlertSoundEnabled,
                        )
                    }
                }
            }

            // Data retention
            AfternetSurfaceCard {
                Text(
                    text = "Data retention",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = "New emergency reports created on this phone use your selected ${retentionHours}h active lifetime (24–72 h max). You can safely remove already-expired records from local history below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(24, 48, 72).forEach { hours ->
                        FilterChip(
                            selected = retentionHours == hours,
                            onClick = { onSelectRetentionHours(hours) },
                            label = { Text("${hours}h") },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                        )
                    }
                }
                OutlinedButton(
                    onClick = { confirmPurge = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Remove Expired Reports Only")
                }
                purgeFeedback?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.info.onContainer,
                    )
                }
            }

            // Honest Privacy & Storage Security Disclosures
            HonestNoticeBanner(
                title = stringResource(R.string.settings_privacy_title),
                body = stringResource(R.string.settings_privacy_body),
                tone = colors.info,
                icon = Icons.Outlined.Shield,
            )

            // Troubleshooting & Language
            AfternetSurfaceCard {
                Text(
                    text = "Troubleshooting & Accessibility",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = "• If nearby phones do not appear, check that Bluetooth is enabled on both phones and both are running AFTERNET.\n" +
                        "• Starting relay activates a connected-device foreground notification so transfers continue across app switches; extreme battery savers should still be exempted.\n" +
                        "• Supports English and Urdu (RTL) via your Android language settings, large font scaling, and TalkBack.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }

            // Optional Local-Only Medical / ICE Card
            if (onSaveMedicalProfile != null) {
                var bloodType by remember(medicalProfile) { mutableStateOf(medicalProfile?.bloodType.orEmpty()) }
                var medicalNotes by remember(medicalProfile) { mutableStateOf(medicalProfile?.medicalNotes.orEmpty()) }
                var emergencyContact by remember(medicalProfile) { mutableStateOf(medicalProfile?.emergencyContact.orEmpty()) }
                var iceSavedMsg by remember { mutableStateOf<String?>(null) }

                AfternetSurfaceCard {
                    Text(
                        text = "Emergency Medical / ICE Card (Optional)",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "Saved locally on this phone only so you can attach it with 1 tap when creating an SOS. Never broadcast over Bluetooth passively.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf("A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-").forEach { group ->
                            FilterChip(
                                selected = bloodType == group,
                                onClick = { bloodType = if (bloodType == group) "" else group },
                                label = { Text(group) },
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                            )
                        }
                    }
                    OutlinedTextField(
                        value = medicalNotes,
                        onValueChange = { medicalNotes = it },
                        label = { Text("Allergies / Critical Conditions") },
                        placeholder = { Text("e.g., Diabetes, Penicillin allergy") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = emergencyContact,
                        onValueChange = { emergencyContact = it },
                        label = { Text("Emergency Contact Name / Relationship") },
                        placeholder = { Text("e.g., Sara (Sister)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                onSaveMedicalProfile(MedicalProfile(bloodType, medicalNotes, emergencyContact))
                                iceSavedMsg = "Local ICE card saved."
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Save Local ICE Card")
                        }
                        OutlinedButton(
                            onClick = {
                                bloodType = ""
                                medicalNotes = ""
                                emergencyContact = ""
                                onSaveMedicalProfile(MedicalProfile())
                                iceSavedMsg = "Local ICE card cleared."
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Clear")
                        }
                    }
                    iceSavedMsg?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.success.onContainer,
                        )
                    }
                }
            }

            // About AFTERNET
            AfternetSurfaceCard {
                Text(
                    text = "About AFTERNET",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Version", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                    Text(
                        text = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        style = AfternetMonoStyles.timestamp,
                        color = colors.textPrimary,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Random device ID", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                    Text(
                        text = "${localDeviceId.take(8)}…",
                        style = AfternetMonoStyles.id,
                        color = colors.textPrimary,
                    )
                }
                if (!signingKeyFingerprint.isNullOrBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Signing key (ECDSA P-256)", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                        Text(
                            text = signingKeyFingerprint,
                            style = AfternetMonoStyles.id,
                            color = colors.textPrimary,
                        )
                    }
                }
                HorizontalDivider(color = colors.surfaceBorder)
                OutlinedButton(
                    onClick = onReplayOnboarding,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(stringResource(R.string.settings_replay_onboarding))
                }
            }

            // Strictly debug-only Developer Diagnostics
            if (BuildConfig.DEBUG && onOpenDiagnostics != null) {
                AfternetSurfaceCard(tone = colors.warning) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BugReport,
                            contentDescription = null,
                            tint = colors.warning.accent,
                        )
                        Text(
                            text = stringResource(R.string.settings_diagnostics_debug),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.warning.onContainer,
                        )
                    }
                    Text(
                        text = "Raw Bluetooth LE link state, session IDs, and fault-injection test switches. Excluded from release builds.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warning.onContainer,
                    )
                    OutlinedButton(
                        onClick = onOpenDiagnostics,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Open Developer Diagnostics")
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (confirmPurge) {
        AlertDialog(
            onDismissRequest = { confirmPurge = false },
            title = { Text("Remove expired reports?") },
            text = { Text("Only reports whose expiry window has already passed will be deleted from this device. Active reports are untouched.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmPurge = false
                        scope.launch {
                            val removed = onPurgeExpired()
                            purgeFeedback = if (removed == 0) {
                                "No expired reports to remove."
                            } else {
                                "Removed $removed expired report${if (removed == 1) "" else "s"}."
                            }
                        }
                    },
                ) {
                    Text("Remove Expired")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmPurge = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun SettingsStatusRow(label: String, value: String, ok: Boolean) {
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
            tone = if (ok) colors.success else colors.neutral,
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = AfternetTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}
