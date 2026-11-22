package com.afternet.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.afternet.ui.theme.AfternetPalette
import com.afternet.ui.theme.AfternetTheme
import com.afternet.util.EmergencyBeacon

@Composable
fun RescueBeaconDialog(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = AfternetTheme.colors
    val scope = rememberCoroutineScope()
    val beacon = remember(context) { EmergencyBeacon(context) }
    val hasTorch = remember(beacon) { beacon.hasFlashlight() }
    var torchOn by remember { mutableStateOf(false) }
    var whistleOn by remember { mutableStateOf(false) }

    DisposableEffect(beacon) {
        onDispose {
            beacon.stopAll()
        }
    }

    AlertDialog(
        onDismissRequest = {
            beacon.stopAll()
            onDismiss()
        },
        title = {
            Text("Rescue Beacon (Zero Radio Needed)")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Signal nearby search teams visually or audibly when stuck underground or beyond Bluetooth range.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                if (hasTorch) {
                    Button(
                        onClick = {
                            if (torchOn) beacon.stopSosTorch { torchOn = it }
                            else beacon.startSosTorch(scope) { torchOn = it }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (torchOn) AfternetPalette.EmergencyRed else AfternetPalette.DeepTeal,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text(if (torchOn) "Stop Morse SOS Flash (··· --- ···)" else "Start Morse SOS Flashlight")
                    }
                } else {
                    Text(
                        text = "No camera flash hardware detected on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (whistleOn) beacon.stopWhistle { whistleOn = it }
                        else beacon.startWhistle(scope) { whistleOn = it }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(if (whistleOn) "Stop 3 kHz Rescue Whistle" else "Start 3 kHz Acoustic Rescue Whistle")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    beacon.stopAll()
                    onDismiss()
                },
            ) {
                Text("Close")
            }
        },
    )
}
