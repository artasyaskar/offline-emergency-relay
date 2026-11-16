package com.afternet.poc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.afternet.poc.nearby.NearbyConnectionsManager
import com.afternet.poc.nearby.DeviceRole
import com.afternet.poc.nearby.ConnectionState

@Composable
fun MainScreen(nearbyManager: NearbyConnectionsManager) {
    var role by remember { mutableStateOf<DeviceRole?>(null) }
    var advertisingStatus by remember { mutableStateOf("Not started") }
    var discoveryStatus by remember { mutableStateOf("Not started") }
    var connectionStatus by remember { mutableStateOf("No connection") }
    var discoveredDevices by remember { mutableStateOf<List<String>>(emptyList()) }
    var receivedHello by remember { mutableStateOf("") }
    var lastEvent by remember { mutableStateOf("Waiting...") }
    var errorMessage by remember { mutableStateOf("") }
    var authenticationCode by remember { mutableStateOf("") }
    var showAuthDialog by remember { mutableStateOf(false) }
    var remoteDeviceId by remember { mutableStateOf("pending") }
    var measurementTable by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    LaunchedEffect(Unit) {
        nearbyManager.statusFlow.collect { status ->
            when (status) {
                is NearbyStatus.AdvertisingStarted -> {
                    advertisingStatus = "Advertising..."
                    lastEvent = "Advertising started"
                }
                is NearbyStatus.DiscoveryStarted -> {
                    discoveryStatus = "Discovering..."
                    lastEvent = "Discovery started"
                }
                is NearbyStatus.PeerDiscovered -> {
                    discoveredDevices = discoveredDevices + status.endpointName
                    lastEvent = "Discovered: ${status.endpointName}"
                }
                is NearbyStatus.ConnectionInitiated -> {
                    authenticationCode = status.authCode
                    showAuthDialog = true
                    remoteDeviceId = status.endpointName
                    lastEvent = "Connection initiated with ${status.endpointName}"
                }
                is NearbyStatus.Connected -> {
                    connectionStatus = "Connected to ${status.remoteDeviceId}"
                    remoteDeviceId = status.remoteDeviceId
                    lastEvent = "Connected"
                    errorMessage = ""
                }
                is NearbyStatus.Disconnected -> {
                    connectionStatus = "No connection"
                    remoteDeviceId = "pending"
                    lastEvent = "Disconnected"
                }
                is NearbyStatus.MessageReceived -> {
                    receivedHello = status.message
                    lastEvent = "HELLO received: ${status.message}"
                }
                is NearbyStatus.AckReceived -> {
                    lastEvent = "ACK received: ${status.ackMessage}"
                }
                is NearbyStatus.Error -> {
                    errorMessage = status.error
                    lastEvent = "Error: ${status.error}"
                }
                is NearbyStatus.Measurements -> {
                    measurementTable = status.measurements
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.Top
        ) {
            // Header
            Text(
                "AFTERNET POC",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 16.dp)
            )

            // Role Selection (if not yet selected)
            if (role == null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "Select Role",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                        Button(
                            onClick = {
                                role = DeviceRole.ADVERTISER
                                nearbyManager.setRole(DeviceRole.ADVERTISER)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            Text("Phone A: Advertiser")
                        }
                        Button(
                            onClick = {
                                role = DeviceRole.DISCOVERER
                                nearbyManager.setRole(DeviceRole.DISCOVERER)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Phone B: Discoverer")
                        }
                    }
                }
            } else {
                // Status Information
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text(
                            "Mode: ${role?.name ?: "Unknown"}",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Local ID: ${nearbyManager.deviceId.take(8)}...", fontSize = 12.sp)
                        Text("Remote ID: $remoteDeviceId", fontSize = 12.sp)
                        Text("Status: $connectionStatus", fontSize = 12.sp)
                    }
                }

                // Advertiser Controls
                if (role == DeviceRole.ADVERTISER) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Text(
                                "Advertiser Controls",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(bottom = 12.dp)
                            )
                            Button(
                                onClick = { nearbyManager.startAdvertising() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp)
                            ) {
                                Text("Start Advertising")
                            }
                            Button(
                                onClick = { nearbyManager.stopAdvertising() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Text("Stop Advertising")
                            }
                            Button(
                                onClick = { nearbyManager.sendHello() },
                                enabled = connectionStatus != "No connection",
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Send HELLO")
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Status: $advertisingStatus", fontSize = 12.sp, color = Color.Gray)
                        }
                    }
                }

                // Discoverer Controls
                if (role == DeviceRole.DISCOVERER) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Text(
                                "Discoverer Controls",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(bottom = 12.dp)
                            )
                            Button(
                                onClick = { nearbyManager.startDiscovery() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp)
                            ) {
                                Text("Start Discovery")
                            }
                            Button(
                                onClick = { nearbyManager.stopDiscovery() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Text("Stop Discovery")
                            }
                            if (discoveredDevices.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    "Discovered Devices:",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                discoveredDevices.forEach { device ->
                                    Button(
                                        onClick = { nearbyManager.connectToDevice(device) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp)
                                    ) {
                                        Text("Connect to $device")
                                    }
                                }
                            }
                            Button(
                                onClick = { nearbyManager.sendAck() },
                                enabled = receivedHello.isNotEmpty() && connectionStatus != "No connection",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                            ) {
                                Text("Send ACK")
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Status: $discoveryStatus", fontSize = 12.sp, color = Color.Gray)
                        }
                    }
                }

                // Received Messages
                if (receivedHello.isNotEmpty()) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Text(
                                "Received HELLO:",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                receivedHello,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }
                }

                // Measurements
                if (measurementTable.isNotEmpty()) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Text(
                                "Latency Measurements",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            measurementTable.forEach { (key, value) ->
                                Text(
                                    "$key: $value ms",
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }

                // Last Event
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text("Last Event:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(lastEvent, fontSize = 11.sp, color = Color.Gray)
                    }
                }

                // Error Display
                if (errorMessage.isNotEmpty()) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Text(
                                "Error: $errorMessage",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }

    // Authentication Dialog
    if (showAuthDialog) {
        AuthenticationDialog(
            authCode = authenticationCode,
            onAccept = {
                showAuthDialog = false
                nearbyManager.acceptConnection()
            },
            onReject = {
                showAuthDialog = false
                nearbyManager.rejectConnection()
            }
        )
    }
}

@Composable
fun AuthenticationDialog(
    authCode: String,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Verify Connection") },
        text = {
            Column {
                Text("Compare the codes on both devices:")
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    "This device: $authCode",
                    fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text("Do the codes match?")
            }
        },
        confirmButton = {
            Button(onClick = onAccept) {
                Text("Accept")
            }
        },
        dismissButton = {
            Button(
                onClick = onReject,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text("Reject")
            }
        }
    )
}

// Status classes for state management
sealed class NearbyStatus {
    data class AdvertisingStarted(val endpointName: String) : NearbyStatus()
    data class DiscoveryStarted(val endpointName: String) : NearbyStatus()
    data class PeerDiscovered(val endpointName: String) : NearbyStatus()
    data class ConnectionInitiated(val endpointName: String, val authCode: String) : NearbyStatus()
    data class Connected(val remoteDeviceId: String) : NearbyStatus()
    object Disconnected : NearbyStatus()
    data class MessageReceived(val message: String) : NearbyStatus()
    data class AckReceived(val ackMessage: String) : NearbyStatus()
    data class Error(val error: String) : NearbyStatus()
    data class Measurements(val measurements: Map<String, String>) : NearbyStatus()
}
