package com.afternet.poc.nearby

import android.content.Context
import android.util.Log
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.*

enum class DeviceRole {
    ADVERTISER,
    DISCOVERER
}

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    FAILED
}

class NearbyConnectionsManager(
    private val context: Context,
    val deviceId: String
) {
    companion object {
        private const val TAG = "NearbyManager"
        private const val SERVICE_ID = "com.afternet.poc"
        private const val HELLO_PREFIX = "HELLO:"
        private const val ACK_PREFIX = "ACK:"
    }

    private val connectionsClient: ConnectionsClient = Nearby.getConnectionsClient(context)
    private var role: DeviceRole? = null
    private var remoteEndpointId: String? = null
    private var remoteAuthCode: String? = null
    private var lastHelloNonce: String? = null
    private var connectionState: ConnectionState = ConnectionState.DISCONNECTED

    private val _statusFlow = MutableStateFlow<com.afternet.poc.NearbyStatus>(
        com.afternet.poc.NearbyStatus.Error("Not initialized")
    )
    val statusFlow: StateFlow<com.afternet.poc.NearbyStatus> = _statusFlow

    private val discoveredEndpoints = mutableListOf<String>()

    private val discoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            Log.d(TAG, "Endpoint found: $endpointId")
            discoveredEndpoints.add(endpointId)
            _statusFlow.tryEmit(
                com.afternet.poc.NearbyStatus.PeerDiscovered(info.endpointName)
            )
        }

        override fun onEndpointLost(endpointId: String) {
            Log.d(TAG, "Endpoint lost: $endpointId")
            discoveredEndpoints.remove(endpointId)
        }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, connectionInfo: ConnectionInfo) {
            Log.d(TAG, "Connection initiated with $endpointId")
            remoteEndpointId = endpointId
            remoteAuthCode = connectionInfo.authenticationDigits
            
            _statusFlow.tryEmit(
                com.afternet.poc.NearbyStatus.ConnectionInitiated(
                    endpointName = connectionInfo.endpointName,
                    authCode = connectionInfo.authenticationDigits
                )
            )
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            when (result.status.statusCode) {
                ConnectionsStatusCodes.STATUS_OK -> {
                    Log.d(TAG, "Connection successful with $endpointId")
                    connectionState = ConnectionState.CONNECTED
                    remoteEndpointId = endpointId
                    _statusFlow.tryEmit(
                        com.afternet.poc.NearbyStatus.Connected(endpointId)
                    )
                }
                else -> {
                    Log.w(TAG, "Connection failed: ${result.status.statusCode}")
                    connectionState = ConnectionState.FAILED
                    _statusFlow.tryEmit(
                        com.afternet.poc.NearbyStatus.Error("Connection failed")
                    )
                }
            }
        }

        override fun onDisconnected(endpointId: String) {
            Log.d(TAG, "Disconnected from $endpointId")
            connectionState = ConnectionState.DISCONNECTED
            remoteEndpointId = null
            _statusFlow.tryEmit(com.afternet.poc.NearbyStatus.Disconnected)
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type == Payload.Type.BYTES) {
                val receivedBytes = payload.asBytes()
                if (receivedBytes != null) {
                    val message = String(receivedBytes)
                    Log.d(TAG, "Payload received: $message")
                    
                    when {
                        message.startsWith(HELLO_PREFIX) -> {
                            lastHelloNonce = message.removePrefix(HELLO_PREFIX)
                            _statusFlow.tryEmit(
                                com.afternet.poc.NearbyStatus.MessageReceived(message)
                            )
                        }
                        message.startsWith(ACK_PREFIX) -> {
                            val ackNonce = message.removePrefix(ACK_PREFIX)
                            if (ackNonce == lastHelloNonce) {
                                _statusFlow.tryEmit(
                                    com.afternet.poc.NearbyStatus.AckReceived(message)
                                )
                            } else {
                                _statusFlow.tryEmit(
                                    com.afternet.poc.NearbyStatus.Error(
                                        "ACK nonce mismatch: expected $lastHelloNonce, got $ackNonce"
                                    )
                                )
                            }
                        }
                        else -> {
                            Log.w(TAG, "Unknown message format: $message")
                        }
                    }
                }
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            Log.d(TAG, "Payload transfer update: ${update.status}")
            if (update.status == PayloadTransferUpdate.Status.FAILURE) {
                _statusFlow.tryEmit(
                    com.afternet.poc.NearbyStatus.Error("Payload transfer failed")
                )
            }
        }
    }

    fun setRole(newRole: DeviceRole) {
        role = newRole
        Log.d(TAG, "Role set to: $newRole")
    }

    fun startAdvertising() {
        if (role != DeviceRole.ADVERTISER) {
            Log.w(TAG, "Cannot advertise: not in advertiser role")
            return
        }

        val strategy = Strategy.P2P_CLUSTER
        val advertisingOptions = AdvertisingOptions.Builder()
            .setStrategy(strategy)
            .build()

        connectionsClient.startAdvertising(
            "ADVERTISER_${deviceId.take(6)}",
            SERVICE_ID,
            connectionLifecycleCallback,
            advertisingOptions
        ).addOnSuccessListener {
            Log.d(TAG, "Advertising started")
            _statusFlow.tryEmit(
                com.afternet.poc.NearbyStatus.AdvertisingStarted("ADVERTISER_${deviceId.take(6)}")
            )
        }.addOnFailureListener {
            Log.e(TAG, "Advertising failed", it)
            _statusFlow.tryEmit(
                com.afternet.poc.NearbyStatus.Error("Advertising failed: ${it.message}")
            )
        }
    }

    fun stopAdvertising() {
        connectionsClient.stopAdvertising()
        Log.d(TAG, "Advertising stopped")
    }

    fun startDiscovery() {
        if (role != DeviceRole.DISCOVERER) {
            Log.w(TAG, "Cannot discover: not in discoverer role")
            return
        }

        val strategy = Strategy.P2P_CLUSTER
        val discoveryOptions = DiscoveryOptions.Builder()
            .setStrategy(strategy)
            .build()

        connectionsClient.startDiscovery(
            SERVICE_ID,
            discoveryCallback,
            discoveryOptions
        ).addOnSuccessListener {
            Log.d(TAG, "Discovery started")
            _statusFlow.tryEmit(
                com.afternet.poc.NearbyStatus.DiscoveryStarted("DISCOVERER")
            )
        }.addOnFailureListener {
            Log.e(TAG, "Discovery failed", it)
            _statusFlow.tryEmit(
                com.afternet.poc.NearbyStatus.Error("Discovery failed: ${it.message}")
            )
        }
    }

    fun stopDiscovery() {
        connectionsClient.stopDiscovery()
        Log.d(TAG, "Discovery stopped")
    }

    fun connectToDevice(endpointId: String) {
        val endpointToConnect = discoveredEndpoints.firstOrNull { it.contains(endpointId) } 
            ?: endpointId

        connectionsClient.requestConnection(
            "DISCOVERER_${deviceId.take(6)}",
            endpointToConnect,
            connectionLifecycleCallback
        ).addOnSuccessListener {
            Log.d(TAG, "Connection requested to $endpointToConnect")
        }.addOnFailureListener {
            Log.e(TAG, "Connection request failed", it)
            _statusFlow.tryEmit(
                com.afternet.poc.NearbyStatus.Error("Connection request failed: ${it.message}")
            )
        }
    }

    fun acceptConnection() {
        remoteEndpointId?.let {
            connectionsClient.acceptConnection(it, payloadCallback)
            Log.d(TAG, "Connection accepted")
        }
    }

    fun rejectConnection() {
        remoteEndpointId?.let {
            connectionsClient.rejectConnection(it)
            Log.d(TAG, "Connection rejected")
        }
        remoteEndpointId = null
        remoteAuthCode = null
    }

    fun sendHello() {
        remoteEndpointId?.let { endpointId ->
            val nonce = UUID.randomUUID().toString().take(8)
            lastHelloNonce = nonce
            val message = "$HELLO_PREFIX$nonce"
            val payload = Payload.fromBytes(message.toByteArray())

            connectionsClient.sendPayload(endpointId, payload)
            Log.d(TAG, "HELLO sent: $message")
        } ?: run {
            Log.w(TAG, "Cannot send HELLO: not connected")
            _statusFlow.tryEmit(
                com.afternet.poc.NearbyStatus.Error("Cannot send HELLO: not connected")
            )
        }
    }

    fun sendAck() {
        remoteEndpointId?.let { endpointId ->
            lastHelloNonce?.let { nonce ->
                val message = "$ACK_PREFIX$nonce"
                val payload = Payload.fromBytes(message.toByteArray())

                connectionsClient.sendPayload(endpointId, payload)
                Log.d(TAG, "ACK sent: $message")
            } ?: run {
                Log.w(TAG, "Cannot send ACK: no HELLO nonce")
                _statusFlow.tryEmit(
                    com.afternet.poc.NearbyStatus.Error("Cannot send ACK: no HELLO received")
                )
            }
        } ?: run {
            Log.w(TAG, "Cannot send ACK: not connected")
            _statusFlow.tryEmit(
                com.afternet.poc.NearbyStatus.Error("Cannot send ACK: not connected")
            )
        }
    }

    fun disconnect() {
        remoteEndpointId?.let {
            connectionsClient.disconnectFromEndpoint(it)
        }
        connectionsClient.stopAdvertising()
        connectionsClient.stopDiscovery()
        connectionState = ConnectionState.DISCONNECTED
        remoteEndpointId = null
        Log.d(TAG, "Disconnected")
    }
}
