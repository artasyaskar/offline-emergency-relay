package com.afternet.transport

import com.afternet.protocol.FrameKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.merge

/**
 * Chooses which transport reaches a peer. Transports are tried in the order they were supplied.
 * A transport is used only when it has an ESTABLISHED link to that peer. There is no simulated fallback.
 */
class TransportManager(private val transports: List<PeerTransport>) {

    /** Live status for each transport, for the status screen. */
    val statuses: Map<TransportKind, StateFlow<TransportStatus>> =
        transports.associate { it.transportKind to it.status }

    /** Live link list for each transport. */
    val linkStates: Map<TransportKind, StateFlow<List<PeerLink>>> =
        transports.associate { it.transportKind to it.links }

    /** Every inbound body from every transport. */
    fun inboundBodies(): Flow<InboundBody> = merge(*transports.map { it.inbound }.toTypedArray())

    /** Every link from every transport, right now. */
    fun allLinks(): List<PeerLink> = transports.flatMap { it.links.value }

    /** The strongest-signal established link to [peerId] from whichever transport holds it, or null. */
    fun establishedLinkFor(peerId: String): PeerLink? = transports.asSequence()
        .flatMap { it.links.value.asSequence() }
        .filter { it.remoteDeviceId == peerId && it.state == LinkState.ESTABLISHED }
        .maxByOrNull { it.rssi ?: Int.MIN_VALUE }

    fun start() = transports.forEach { it.start() }

    fun stop() = transports.forEach { it.stop() }

    fun boostDiscovery(durationMs: Long = 25_000L) = transports.forEach { it.boostDiscovery(durationMs) }

    /** The first transport holding an established link to [peerId], or null when no link exists. */
    fun transportFor(peerId: String): PeerTransport? = transports.firstOrNull { transport ->
        transport.links.value.any { it.remoteDeviceId == peerId && it.state == LinkState.ESTABLISHED }
    }

    /** Sends one body over the best available transport. Returns false when no link exists or the write failed. */
    suspend fun send(peerId: String, kind: FrameKind, body: ByteArray): Boolean =
        transportFor(peerId)?.send(peerId, kind, body) ?: false
}
