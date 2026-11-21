package com.afternet.messaging

import android.util.Log
import com.afternet.protocol.AckBody
import com.afternet.protocol.AfternetProtocol
import com.afternet.protocol.CopyBudget
import com.afternet.protocol.DeliveryState
import com.afternet.protocol.EmergencyBody
import com.afternet.protocol.FrameKind
import com.afternet.protocol.InventoryBody
import com.afternet.protocol.InventoryRequestBody
import com.afternet.protocol.Location
import com.afternet.protocol.MessagePolicy
import com.afternet.protocol.NackBody
import com.afternet.protocol.NackReason
import com.afternet.protocol.ProtocolException
import com.afternet.protocol.ReceiptBody
import com.afternet.protocol.Routing
import com.afternet.protocol.WireCodec
import com.afternet.storage.OutgoingRow
import com.afternet.storage.PeerDeliveryEntity
import com.afternet.storage.PeerDeliveryState
import com.afternet.storage.RelayEventType
import com.afternet.storage.ReportRepository
import com.afternet.transport.LinkState
import com.afternet.transport.TransportManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Production store-carry-forward routing and delivery engine (single outbound path).
 *
 * Responsibilities:
 * - Exchanges paginated [InventoryBody] snapshots and explicit [InventoryRequestBody] frames on ESTABLISHED links.
 * - Offers eligible local-origin AND carried reports from the persistent Room forwarding queue in
 *   priority-ascending, oldest-first order ([Routing.transferOrder]).
 * - Enforces sender/origin exclusion, expiry, hop limits, binary-spray copy budgets ([Routing.planPeerCopy] /
 *   [Routing.planGatewayCopy]), controlled transfer windows, and session-scoped ACK verification.
 * - Updates holder copy budgets and monotonic delivery states strictly AFTER a session-matched ACK
 *   (STORED or DUPLICATE_STORED) inside one Room transaction (ADR 0002).
 * - Recovers cleanly from retries, lost ACKs, interrupted transfers, disconnects, and process restarts.
 */
class OutgoingDelivery(
    private val repository: ReportRepository,
    private val transports: TransportManager,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ackTimeoutMs: Long = AfternetProtocol.ACK_TIMEOUT_MS,
    private val retryBackoffMs: List<Long> = AfternetProtocol.RETRY_BACKOFF_MS,
    /** Fallback wait for older peers that do not emit INVENTORY frames. Set <= 0 to disable fallback in strict tests. */
    private val legacyInventoryWaitMs: Long = 2_500L,
) {
    companion object {
        private const val TAG = "AfternetRouting"
    }

    private data class PendingTransfer(
        val sessionId: String?,
        val budget: CopyBudget,
        val peerIsGateway: Boolean,
    )

    private class PeerSessionState(val sessionId: String?) {
        var inventoryReceived: Boolean = false
        val knownIds: MutableSet<String> = LinkedHashSet()
        val requestedIds: MutableSet<String> = LinkedHashSet()
        val receivedChunks: MutableMap<Int, InventoryBody> = HashMap()
        var expectedChunkCount: Int = 1
        var inventoryEventLogged: Boolean = false
        val sentReceiptIds: MutableSet<String> = LinkedHashSet()
    }

    private val mutex = Mutex()
    private val ackTimers = ConcurrentHashMap<String, Job>()
    private val legacyTimers = ConcurrentHashMap<String, Job>()
    private val peerSessions = HashMap<String, PeerSessionState>()
    private val pendingTransfers = HashMap<String, PendingTransfer>()

    /** Called whenever a link to [peerId] transitions to ESTABLISHED. Initiates inventory exchange. */
    fun onPeerEstablished(peerId: String) {
        scope.launch { initiateInventoryExchange(peerId) }
    }

    /** Called when a peer link disconnects. Clears ephemeral session caches while keeping Room queue intact. */
    fun onPeerDisconnected(peerId: String) {
        scope.launch {
            mutex.withLock {
                peerSessions.remove(peerId)
                legacyTimers.remove(peerId)?.cancel()
                val prefix = "|$peerId"
                ackTimers.keys.filter { it.endsWith(prefix) }.forEach { key ->
                    ackTimers.remove(key)?.cancel()
                }
                pendingTransfers.keys.filter { it.endsWith(prefix) }.toList().forEach { key ->
                    pendingTransfers.remove(key)
                }
            }
        }
    }

    /**
     * Called when a new report is created locally or persisted from a peer.
     * Advertises updated inventory to currently established peers (excluding [excludePeerId], if any,
     * so we do not echo back to the sender whose ACK may still be in flight).
     */
    fun onLocalInventoryChanged(excludePeerId: String? = null) {
        if (excludePeerId == null) transports.boostDiscovery()
        scope.launch {
            for (peerId in establishedPeers()) {
                if (peerId == excludePeerId) continue
                sendLocalInventory(peerId)
                pumpPeer(peerId)
            }
        }
    }

    /**
     * Called when an explicit responder acknowledgement arrives from a local gateway or BLE peer.
     * Propagates confirmed [ReceiptBody] frames back to connected peers holding the report.
     */
    fun onResponderReceiptAvailable(excludePeerId: String? = null) {
        scope.launch {
            for (peerId in establishedPeers()) {
                if (peerId == excludePeerId) continue
                pumpPeer(peerId)
            }
        }
    }

    /** Sends every eligible queued report to every peer with an ESTABLISHED link. */
    suspend fun pumpAll() {
        for (peerId in establishedPeers()) pumpPeer(peerId)
    }

    /**
     * Test and manual retry. Sends [messageId] again to each established peer, even if it was already stored.
     * The receiver must answer DUPLICATE_STORED and keep a single record without re-deducting budgets.
     */
    suspend fun resend(messageId: String) {
        for (peerId in establishedPeers()) {
            val link = transports.establishedLinkFor(peerId) ?: continue
            val row = repository.outgoingCandidates(clock()).firstOrNull { it.messageId == messageId } ?: return
            val budget = CopyBudget(
                copyHops = (row.hopsRemaining - 1).coerceAtLeast(0),
                copyReplication = row.replicationRemaining.coerceAtMost(1),
                keptReplication = row.replicationRemaining,
            )
            mutex.withLock {
                sendOne(row, peerId, link.sessionId, attempts = 1, budget = budget, peerIsGateway = link.remoteIsGateway)
            }
        }
    }

    /** Handles an inbound [FrameKind.INVENTORY] body (`INVENTORY` or `INVENTORY_REQUEST`). */
    suspend fun onInventoryFrame(peerId: String, body: ByteArray) {
        val type = try {
            WireCodec.typeOf(body)
        } catch (e: ProtocolException) {
            Log.w(TAG, "Malformed inventory frame from ${peerId.take(8)}: ${e.message}")
            return
        }
        when (type) {
            "INVENTORY" -> {
                val inv = try {
                    WireCodec.decode(InventoryBody.serializer(), body)
                } catch (e: ProtocolException) {
                    Log.w(TAG, "Invalid INVENTORY body from ${peerId.take(8)}: ${e.message}")
                    return
                }
                handlePeerInventory(peerId, inv)
            }
            "INVENTORY_REQUEST" -> {
                val req = try {
                    WireCodec.decode(InventoryRequestBody.serializer(), body)
                } catch (e: ProtocolException) {
                    Log.w(TAG, "Invalid INVENTORY_REQUEST body from ${peerId.take(8)}: ${e.message}")
                    return
                }
                handlePeerInventoryRequest(peerId, req)
            }
            else -> Log.w(TAG, "Unknown inventory frame type '$type' from ${peerId.take(8)}")
        }
    }

    /** A control frame from a peer: ACK, NACK, or RECEIPT, decided by the "type" field. */
    suspend fun onControl(peerId: String, body: ByteArray) {
        val type = try {
            WireCodec.typeOf(body)
        } catch (e: ProtocolException) {
            Log.w(TAG, "Malformed control frame from ${peerId.take(8)}: ${e.message}")
            return
        }
        try {
            when (type) {
                "ACK" -> onAck(WireCodec.decode(AckBody.serializer(), body), peerId)
                "NACK" -> onNack(WireCodec.decode(NackBody.serializer(), body), peerId)
                "RECEIPT" -> onReceipt(WireCodec.decode(ReceiptBody.serializer(), body), peerId)
                else -> Log.w(TAG, "Unknown control type '$type' from ${peerId.take(8)}")
            }
        } catch (e: ProtocolException) {
            Log.w(TAG, "Invalid $type control payload from ${peerId.take(8)}: ${e.message}")
        }
    }

    suspend fun initiateInventoryExchange(peerId: String) {
        val link = transports.establishedLinkFor(peerId) ?: return
        mutex.withLock {
            peerSessions[peerId] = PeerSessionState(link.sessionId)
            legacyTimers.remove(peerId)?.cancel()
        }
        sendLocalInventory(peerId)
        if (legacyInventoryWaitMs > 0L) {
            val sessionId = link.sessionId
            legacyTimers[peerId] = scope.launch {
                delay(legacyInventoryWaitMs)
                val shouldFallback = mutex.withLock {
                    val state = peerSessions[peerId]
                    state != null && state.sessionId == sessionId && !state.inventoryReceived
                }
                if (shouldFallback) {
                    Log.i(TAG, "Peer ${peerId.take(8)} did not send INVENTORY; falling back to direct offer")
                    pumpPeer(peerId)
                }
            }
        }
    }

    private suspend fun sendLocalInventory(peerId: String) {
        val chunks = Routing.chunkInventory(repository.liveInventory(clock()))
        for (chunk in chunks) {
            val bytes = WireCodec.encode(InventoryBody.serializer(), chunk)
            val ok = transports.send(peerId, FrameKind.INVENTORY, bytes)
            Log.i(
                TAG,
                "INVENTORY chunk ${chunk.chunkIndex + 1}/${chunk.chunkCount} (${chunk.messageIds.size} IDs) " +
                    "to ${peerId.take(8)} ok=$ok",
            )
            if (!ok) break
        }
    }

    private suspend fun handlePeerInventory(peerId: String, chunk: InventoryBody) {
        if (chunk.chunkCount < 1 || chunk.chunkIndex !in 0 until chunk.chunkCount) {
            Log.w(TAG, "Ignoring out-of-range INVENTORY chunk ${chunk.chunkIndex}/${chunk.chunkCount} from ${peerId.take(8)}")
            return
        }
        val link = transports.establishedLinkFor(peerId) ?: return
        var completedAllChunks = false
        val mergedIds = LinkedHashSet<String>()
        val mergedDigests = HashMap<String, String>()

        mutex.withLock {
            val state = sessionStateLocked(peerId, link.sessionId)
            if (state.expectedChunkCount != chunk.chunkCount) {
                state.receivedChunks.clear()
                state.expectedChunkCount = chunk.chunkCount
            }
            state.receivedChunks[chunk.chunkIndex] = chunk
            if (state.receivedChunks.size >= state.expectedChunkCount) {
                completedAllChunks = true
                state.inventoryReceived = true
                legacyTimers.remove(peerId)?.cancel()
                state.knownIds.clear()
                for (part in state.receivedChunks.values) {
                    part.messageIds.filter { MessagePolicy.isValidUuid(it) }.forEach {
                        state.knownIds.add(it)
                        mergedIds.add(it)
                    }
                    part.digests?.forEach { (id, digest) -> mergedDigests[id] = digest }
                }
                state.receivedChunks.clear()
            }
        }

        if (!completedAllChunks) return

        val localDigests = repository.storedDigestMap()
        val diff = Routing.diffInventory(mergedIds, mergedDigests, localDigests)
        if (diff.conflictingIds.isNotEmpty()) {
            Log.w(
                TAG,
                "INVENTORY from ${peerId.take(8)} had ${diff.conflictingIds.size} digest conflict(s); skipping request",
            )
        }
        if (diff.missingIds.isNotEmpty()) {
            for (part in diff.missingIds.chunked(AfternetProtocol.MAX_INVENTORY_IDS)) {
                val reqBytes = WireCodec.encode(
                    InventoryRequestBody.serializer(),
                    InventoryRequestBody(messageIds = part),
                )
                val ok = transports.send(peerId, FrameKind.INVENTORY, reqBytes)
                Log.i(TAG, "INVENTORY_REQUEST (${part.size} missing IDs) to ${peerId.take(8)} ok=$ok")
                if (!ok) break
            }
        }

        logInventoryExchangeOnce(peerId, link.sessionId, mergedIds.size)
        pumpPeer(peerId)
    }

    private suspend fun handlePeerInventoryRequest(peerId: String, request: InventoryRequestBody) {
        val link = transports.establishedLinkFor(peerId) ?: return
        mutex.withLock {
            val state = sessionStateLocked(peerId, link.sessionId)
            state.inventoryReceived = true
            legacyTimers.remove(peerId)?.cancel()
            request.messageIds
                .filter { MessagePolicy.isValidUuid(it) }
                .forEach { state.requestedIds.add(it) }
        }
        pumpPeer(peerId)
    }

    private suspend fun logInventoryExchangeOnce(peerId: String, sessionId: String?, peerCount: Int) {
        val shouldLog = mutex.withLock {
            val state = peerSessions[peerId] ?: return@withLock false
            if (state.inventoryEventLogged) return@withLock false
            state.inventoryEventLogged = true
            true
        }
        if (!shouldLog) return
        val candidates = repository.forwardingCandidates(clock())
        for (row in candidates.take(Routing.MAX_TRANSFERS_PER_WINDOW)) {
            repository.recordRelayEvent(
                messageId = row.messageId,
                eventType = RelayEventType.INVENTORY_EXCHANGED,
                peerId = peerId,
                sessionId = sessionId,
                detail = "Peer ${peerId.take(8)} advertised $peerCount live report(s)",
            )
        }
    }

    private fun sessionStateLocked(peerId: String, sessionId: String?): PeerSessionState {
        val existing = peerSessions[peerId]
        if (existing != null && existing.sessionId == sessionId) return existing
        return PeerSessionState(sessionId).also { peerSessions[peerId] = it }
    }

    /** Orders connected peers by strongest measured BLE RSSI first (nearest peer priority). */
    private fun establishedPeers(): List<String> = transports.allLinks()
        .asSequence()
        .filter { it.state == LinkState.ESTABLISHED && it.remoteDeviceId != null }
        .sortedByDescending { it.rssi ?: Int.MIN_VALUE }
        .mapNotNull { it.remoteDeviceId }
        .distinct()
        .toList()

    suspend fun pumpPeer(peerId: String) = mutex.withLock {
        val link = transports.establishedLinkFor(peerId) ?: return@withLock
        val session = link.sessionId
        val now = clock()
        val peerState = sessionStateLocked(peerId, session)
        val candidates = repository.forwardingCandidates(now)

        // Prioritize explicitly requested IDs first, then remaining eligible reports, always in priority-then-age order.
        val requestedSet = peerState.requestedIds.toSet()
        val ordered = candidates.sortedWith(
            compareBy<OutgoingRow>(
                { if (requestedSet.isNotEmpty() && it.messageId !in requestedSet) 1 else 0 },
                { it.priority },
                { it.createdAtMs },
            ),
        )

        var dispatched = 0
        for (row in ordered) {
            if (dispatched >= Routing.MAX_TRANSFERS_PER_WINDOW) break
            // Sender and origin exclusion: never bounce a copy back to its originator or immediate sender.
            if (row.originDeviceId == peerId || row.receivedFromPeerId == peerId) continue

            val current = repository.getDelivery(row.messageId, peerId)
            if (!shouldSend(current, session)) continue

            // Skip reports already listed in the peer's inventory UNLESS we are actively retrying a lost ACK
            // on this session (protocol section 7.2: only ACK proves storage).
            val isActiveSessionRetry = current != null &&
                current.lastSessionId == session &&
                current.state == PeerDeliveryState.QUEUED_FOR_TRANSFER.name
            if (row.messageId in peerState.knownIds && !isActiveSessionRetry) continue

            val budget = if (link.remoteIsGateway) {
                Routing.planGatewayCopy(row.hopsRemaining, row.replicationRemaining, row.expiresAtMs, now)
            } else {
                Routing.planPeerCopy(row.hopsRemaining, row.replicationRemaining, row.expiresAtMs, now)
            } ?: continue

            val attempts = if (current != null && current.lastSessionId == session) current.attempts + 1 else 1
            sendOne(row, peerId, session, attempts, budget, link.remoteIsGateway)
            dispatched += 1
        }

        propagateReceiptsLocked(peerId, session, now)
    }

    /** Caller holds [mutex]. Propagates responder confirmations back toward peers holding those reports. */
    private suspend fun propagateReceiptsLocked(peerId: String, session: String?, now: Long) {
        val peerState = sessionStateLocked(peerId, session)
        val receipts = repository.acknowledgedReceipts(now)
        for (receipt in receipts) {
            if (receipt.messageId in peerState.sentReceiptIds) continue
            val peerDelivery = repository.getDelivery(receipt.messageId, peerId)
            val storedFromPeer = repository.getStoredMessage(receipt.messageId)?.receivedFromPeerId == peerId
            val peerHoldsReport = receipt.messageId in peerState.knownIds ||
                peerDelivery?.state == PeerDeliveryState.STORED_BY_PEER.name ||
                storedFromPeer ||
                !peerState.inventoryReceived
            if (!peerHoldsReport) continue
            val wire = WireCodec.encode(
                ReceiptBody.serializer(),
                ReceiptBody(
                    messageId = receipt.messageId,
                    deliveryState = DeliveryState.ACKNOWLEDGED_BY_RESPONDER.name,
                    gatewayId = receipt.gatewayId,
                    responderName = receipt.responderAckBy,
                    note = receipt.responderAckNote,
                    acknowledgedAtMs = receipt.responderAckAtMs,
                ),
            )
            val ok = transports.send(peerId, FrameKind.ACK_NACK, wire)
            if (ok) {
                peerState.sentReceiptIds.add(receipt.messageId)
                Log.i(TAG, "Propagated RECEIPT ${receipt.messageId} to ${peerId.take(8)} session=${session ?: "none"}")
            }
        }
    }

    private fun shouldSend(current: PeerDeliveryEntity?, session: String?): Boolean {
        if (current == null) return true
        val sameSession = current.lastSessionId == session
        return when (current.state) {
            PeerDeliveryState.STORED_BY_PEER.name -> false
            PeerDeliveryState.AWAITING_STORED_ACK.name -> !sameSession
            PeerDeliveryState.FAILED.name -> !sameSession
            else -> true // QUEUED_FOR_TRANSFER or SENDING (interrupted)
        }
    }

    /** Caller holds [mutex]. */
    private suspend fun sendOne(
        row: OutgoingRow,
        peerId: String,
        session: String?,
        attempts: Int,
        budget: CopyBudget,
        peerIsGateway: Boolean,
    ) {
        val key = "${row.messageId}|$peerId"
        save(row.messageId, peerId, PeerDeliveryState.SENDING, attempts, session, null)
        repository.recordRelayEvent(
            messageId = row.messageId,
            eventType = RelayEventType.FORWARDING_STARTED,
            peerId = peerId,
            sessionId = session,
            detail = "attempt=$attempts · copyHops=${budget.copyHops} · copyCopies=${budget.copyReplication}",
        )
        val body = row.toWire(budget)
        val ok = transports.send(peerId, FrameKind.MESSAGE, WireCodec.encode(EmergencyBody.serializer(), body))
        if (!ok) {
            pendingTransfers.remove(key)
            save(row.messageId, peerId, PeerDeliveryState.QUEUED_FOR_TRANSFER, attempts, session, "fragment write failed")
            repository.recordRelayEvent(
                messageId = row.messageId,
                eventType = RelayEventType.QUEUED_FOR_FORWARDING,
                peerId = peerId,
                sessionId = session,
                detail = "Interrupted transfer; retained in queue for reconnect",
            )
            Log.w(TAG, "Transfer of ${row.messageId} to ${peerId.take(8)} failed while writing; queued")
            return
        }
        pendingTransfers[key] = PendingTransfer(
            sessionId = session,
            budget = budget,
            peerIsGateway = peerIsGateway,
        )
        save(row.messageId, peerId, PeerDeliveryState.AWAITING_STORED_ACK, attempts, session, null)
        Log.i(TAG, "SENT ${row.messageId} to ${peerId.take(8)} session=${session ?: "none"} attempt=$attempts; awaiting ACK")
        armAckTimer(row.messageId, peerId, session, attempts)
    }

    private fun armAckTimer(messageId: String, peerId: String, session: String?, attempts: Int) {
        val key = "$messageId|$peerId"
        ackTimers.remove(key)?.cancel()
        ackTimers[key] = scope.launch {
            delay(ackTimeoutMs)
            onAckTimeout(messageId, peerId, session, attempts)
        }
    }

    private suspend fun onAckTimeout(messageId: String, peerId: String, session: String?, attempts: Int) {
        var retryAfterMs: Long? = null
        mutex.withLock {
            val current = repository.getDelivery(messageId, peerId) ?: return
            if (current.state != PeerDeliveryState.AWAITING_STORED_ACK.name ||
                current.lastSessionId != session || current.attempts != attempts
            ) {
                return // an ACK or a newer transfer already changed this row
            }
            if (attempts >= AfternetProtocol.MAX_SEND_ATTEMPTS) {
                pendingTransfers.remove("$messageId|$peerId")
                save(
                    messageId,
                    peerId,
                    PeerDeliveryState.FAILED,
                    attempts,
                    session,
                    "no STORED ACK after $attempts attempts on this session",
                )
                repository.recordRelayEvent(
                    messageId = messageId,
                    eventType = RelayEventType.FORWARDING_FAILED,
                    peerId = peerId,
                    sessionId = session,
                    detail = "No ACK after $attempts attempts on session; kept for next connection",
                )
                Log.w(TAG, "FAILED $messageId to ${peerId.take(8)}: no ACK after $attempts attempts")
            } else {
                save(
                    messageId,
                    peerId,
                    PeerDeliveryState.QUEUED_FOR_TRANSFER,
                    attempts,
                    session,
                    "no ACK within $ackTimeoutMs ms",
                )
                val backoff = retryBackoffMs.getOrElse(attempts - 1) { retryBackoffMs.last() }
                retryAfterMs = backoff
                repository.recordRelayEvent(
                    messageId = messageId,
                    eventType = RelayEventType.RETRY_SCHEDULED,
                    peerId = peerId,
                    sessionId = session,
                    detail = "Lost ACK; retry attempt ${attempts + 1} in ${backoff} ms",
                )
                Log.w(TAG, "No ACK for $messageId from ${peerId.take(8)}; retry in $backoff ms")
            }
        }
        retryAfterMs?.let { backoff ->
            scope.launch {
                delay(backoff)
                pumpPeer(peerId)
            }
        }
    }

    private suspend fun onAck(ack: AckBody, peerId: String) = mutex.withLock {
        val link = transports.establishedLinkFor(peerId)
        val session = link?.sessionId
        val row = repository.getDelivery(ack.messageId, peerId)
        if (row == null) {
            Log.w(TAG, "ACK ${ack.status} for unknown ${ack.messageId} from ${peerId.take(8)}; ignored")
            return@withLock
        }
        if (row.lastSessionId != session) {
            Log.w(
                TAG,
                "ACK ${ack.status} for ${ack.messageId} arrived on session ${session ?: "none"}, " +
                    "transfer was on ${row.lastSessionId ?: "none"}; ignored",
            )
            return@withLock
        }
        when (ack.status) {
            "STORED", "DUPLICATE_STORED" -> {
                val key = "${ack.messageId}|$peerId"
                val pending = pendingTransfers.remove(key)
                cancelAckTimer(ack.messageId, peerId)
                val peerState = sessionStateLocked(peerId, session)
                peerState.knownIds.add(ack.messageId)
                peerState.requestedIds.remove(ack.messageId)
                if (row.state == PeerDeliveryState.STORED_BY_PEER.name) return@withLock
                repository.commitPeerAck(
                    messageId = ack.messageId,
                    peerId = peerId,
                    sessionId = session,
                    attempts = row.attempts,
                    ackStatus = ack.status,
                    peerIsGateway = pending?.peerIsGateway ?: (link?.remoteIsGateway == true),
                    plannedKeptReplication = pending?.budget?.keptReplication,
                )
                Log.i(
                    TAG,
                    "STORED_BY_PEER ${ack.messageId} by ${peerId.take(8)} (${ack.status}) session=${session ?: "none"}",
                )
            }
            else -> Log.w(TAG, "Unknown ACK status ${ack.status} for ${ack.messageId}")
        }
    }

    private suspend fun onReceipt(receipt: ReceiptBody, peerId: String) {
        if (!MessagePolicy.isValidUuid(receipt.messageId) ||
            !MessagePolicy.isValidUuid(receipt.gatewayId) ||
            receipt.deliveryState != DeliveryState.ACKNOWLEDGED_BY_RESPONDER.name ||
            receipt.responderName.isBlank() ||
            receipt.acknowledgedAtMs <= 0L
        ) {
            Log.w(TAG, "Ignoring invalid RECEIPT from ${peerId.take(8)}")
            return
        }
        val session = transports.establishedLinkFor(peerId)?.sessionId
        mutex.withLock {
            sessionStateLocked(peerId, session).sentReceiptIds.add(receipt.messageId)
        }
        val recorded = repository.recordResponderAcknowledgement(
            messageId = receipt.messageId,
            gatewayId = receipt.gatewayId,
            responderName = receipt.responderName.trim(),
            note = receipt.note?.trim()?.takeIf { it.isNotEmpty() },
            acknowledgedAtMs = receipt.acknowledgedAtMs,
            fromPeerId = peerId,
        )
        if (recorded) {
            Log.i(TAG, "RECEIPT confirmed ${receipt.messageId} by ${receipt.responderName} via ${peerId.take(8)}")
            onResponderReceiptAvailable(excludePeerId = peerId)
        }
    }

    private suspend fun onNack(nack: NackBody, peerId: String) {
        var retryAfterMs: Long? = null
        mutex.withLock {
            val messageId = nack.messageId ?: return@withLock
            val row = repository.getDelivery(messageId, peerId) ?: return@withLock
            if (row.state == PeerDeliveryState.STORED_BY_PEER.name) {
                Log.w(TAG, "NACK ${nack.reason} for $messageId from ${peerId.take(8)} ignored: already STORED_BY_PEER")
                return@withLock
            }
            val session = transports.establishedLinkFor(peerId)?.sessionId
            cancelAckTimer(messageId, peerId)
            pendingTransfers.remove("$messageId|$peerId")
            val retryable = nack.reason == NackReason.STORAGE_FAILED.name &&
                row.attempts < AfternetProtocol.MAX_SEND_ATTEMPTS
            val state = if (retryable) PeerDeliveryState.QUEUED_FOR_TRANSFER else PeerDeliveryState.FAILED
            save(messageId, peerId, state, row.attempts, session, "peer refused: ${nack.reason}")
            if (retryable) {
                val backoff = retryBackoffMs.getOrElse(row.attempts - 1) { retryBackoffMs.last() }
                retryAfterMs = backoff
                repository.recordRelayEvent(
                    messageId = messageId,
                    eventType = RelayEventType.RETRY_SCHEDULED,
                    peerId = peerId,
                    sessionId = session,
                    detail = "Peer returned STORAGE_FAILED; retry scheduled in $backoff ms",
                )
            } else {
                repository.recordRelayEvent(
                    messageId = messageId,
                    eventType = RelayEventType.FORWARDING_FAILED,
                    peerId = peerId,
                    sessionId = session,
                    detail = "Peer refused: ${nack.reason}",
                )
            }
            Log.w(TAG, "NACK ${nack.reason} for $messageId from ${peerId.take(8)} -> $state")
        }
        retryAfterMs?.let { backoff ->
            scope.launch {
                delay(backoff)
                pumpPeer(peerId)
            }
        }
    }

    private suspend fun save(
        messageId: String,
        peerId: String,
        state: PeerDeliveryState,
        attempts: Int,
        session: String?,
        error: String?,
    ) {
        repository.saveDelivery(
            PeerDeliveryEntity(
                messageId = messageId,
                peerId = peerId,
                state = state.name,
                attempts = attempts,
                lastSessionId = session,
                lastError = error,
                updatedAtMs = clock(),
            ),
        )
    }

    private fun cancelAckTimer(messageId: String, peerId: String) {
        ackTimers.remove("$messageId|$peerId")?.cancel()
    }

    private fun OutgoingRow.toWire(budget: CopyBudget): EmergencyBody = EmergencyBody(
        protocolVersion = protocolVersion,
        messageId = messageId,
        originDeviceId = originDeviceId,
        createdAtMs = createdAtMs,
        expiresAtMs = expiresAtMs,
        category = category,
        priority = priority,
        content = content,
        location = if (latitude != null && longitude != null) {
            Location(
                lat = latitude,
                lon = longitude,
                accuracyM = locationAccuracyM,
                capturedAtMs = locationCapturedAtMs,
            )
        } else {
            null
        },
        affectedPeople = affectedPeople,
        hopsRemaining = budget.copyHops,
        replicationRemaining = budget.copyReplication,
        senderPublicKey = senderPublicKey,
        signature = signature,
    )
}
