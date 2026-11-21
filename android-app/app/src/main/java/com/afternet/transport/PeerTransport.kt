package com.afternet.transport

import com.afternet.protocol.FrameKind
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** Transport families. Only [BLE_GATT] has an implementation in this build. */
enum class TransportKind(val label: String) {
    BLE_GATT("Native Bluetooth LE (GATT)"),
    NEARBY_CONNECTIONS("Google Nearby Connections (optional, not implemented yet)"),
    WIFI_LAN("Local Wi-Fi/LAN (not implemented yet)"),
}

/** What a transport can do right now, derived from runtime checks. */
data class TransportStatus(
    val available: Boolean,
    val advertising: Boolean = false,
    val scanning: Boolean = false,
    val reason: String? = null,
    /** Live adapter state, updated when Bluetooth is turned on or off. Null when unknown. */
    val bluetoothEnabled: Boolean? = null,
)

/**
 * Lifecycle of one physical connection.
 * CONNECTING: GATT connect started. CONNECTED: GATT link is up. HANDSHAKING: services found, HELLO in progress.
 * ESTABLISHED: HELLO accepted, messages may flow. SUSPECTED_STALE: heartbeat probes unanswered, no new transfers.
 * CLOSING: cleanup running. DISCONNECTED: closed, kept in the recent list with the reason.
 */
enum class LinkState { CONNECTING, CONNECTED, HANDSHAKING, ESTABLISHED, SUSPECTED_STALE, CLOSING, DISCONNECTED }

/** One physical connection. Several links can exist for the same remote device during a race. */
data class PeerLink(
    val linkId: String,
    val bleAddress: String,
    /** True when this device opened the connection. */
    val outgoing: Boolean,
    val state: LinkState,
    val remoteDeviceId: String? = null,
    val protocolVersion: Int? = null,
    /** Same value on both endpoints of one physical connection, once both HELLOs were received. */
    val sessionId: String? = null,
    /** Last measured BLE RSSI in dBm from discovery scans, when known. */
    val rssi: Int? = null,
    /** Milliseconds on this phone's clock. Null when the event has not happened. */
    val createdAtMs: Long? = null,
    val connectedAtMs: Long? = null,
    val establishedAtMs: Long? = null,
    val lastActivityMs: Long? = null,
    val stateChangedAtMs: Long? = null,
    /** Set when the link leaves the active set: a GATT callback, a timeout, a probe failure or an explicit stop. */
    val closedAtMs: Long? = null,
    val closeReason: String? = null,
    /** Consecutive heartbeat probes with no PONG. */
    val missedProbes: Int = 0,
    /** Whether the peer declared the heartbeat capability in its HELLO. */
    val heartbeatSupported: Boolean = false,
    /** Whether the peer declared itself an emergency gateway in its HELLO. */
    val remoteIsGateway: Boolean = false,
)

/** A verified message body from an established peer. Protocol meaning is handled above this layer. */
class InboundBody(
    val peerId: String,
    val kind: FrameKind,
    val body: ByteArray,
)

/**
 * A byte-level transport. It moves envelopes between peers and reports real link state.
 * It knows nothing about SOS content, routing or delivery states.
 */
interface PeerTransport {
    val transportKind: TransportKind
    val status: StateFlow<TransportStatus>
    val links: StateFlow<List<PeerLink>>
    val inbound: SharedFlow<InboundBody>

    fun start()
    fun stop()

    /** Temporarily elevates scan/advertise cadence when the user triggers or relays an SOS. */
    fun boostDiscovery(durationMs: Long = 25_000L) {}

    /**
     * Sends one body to an established peer.
     * Returns true only when every fragment was written or notified successfully.
     * A true result does not mean the peer stored the message. Storage acknowledgements are handled above this layer.
     */
    suspend fun send(peerId: String, kind: FrameKind, body: ByteArray): Boolean
}
