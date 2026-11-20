package com.afternet.protocol

/** Budgets for one copy handed to a peer. The receiver stores these values as its own. */
data class CopyBudget(
    val copyHops: Int,
    val copyReplication: Int,
    val keptReplication: Int,
)

/** Compact local inventory item used during peer inventory exchange. */
data class InventoryItem(
    val messageId: String,
    val immutableDigest: String?,
)

/** Result of comparing a peer's advertised inventory against locally stored reports. */
data class InventoryDiff(
    /** Valid message IDs the peer holds that this device does not yet possess. */
    val missingIds: List<String>,
    /** Message IDs present on both devices whose immutable digests disagree (never requested). */
    val conflictingIds: Set<String>,
)

/**
 * Store-carry-forward rules. Replication uses binary spray: a holder with budget R >= 2
 * gives floor(R/2) to the new copy and keeps the rest. A holder with R < 2 waits and only
 * delivers to a gateway.
 */
object Routing {
    /** Compact hex prefix length carried inside INVENTORY bodies (64-bit collision check; full SHA-256 checked on store). */
    const val COMPACT_DIGEST_HEX_LEN: Int = 16

    /** Maximum reports dispatched per routing window to one peer before yielding for ACKs and new priorities. */
    const val MAX_TRANSFERS_PER_WINDOW: Int = 10

    fun compactDigest(fullDigest: String?): String? =
        fullDigest?.lowercase()?.take(COMPACT_DIGEST_HEX_LEN)?.takeIf { it.isNotEmpty() }

    /** Budget for one ordinary peer copy, or null when this holder may not forward. */
    fun planPeerCopy(hops: Int, replication: Int, expiresAtMs: Long, nowMs: Long): CopyBudget? {
        if (nowMs >= expiresAtMs || hops < 1 || replication < 2) return null
        val give = replication / 2
        return CopyBudget(copyHops = hops - 1, copyReplication = give, keptReplication = replication - give)
    }

    /** Budget for a gateway delivery. Gateways are terminal, so the copy gets no replication budget. */
    fun planGatewayCopy(hops: Int, replication: Int, expiresAtMs: Long, nowMs: Long): CopyBudget? {
        if (nowMs >= expiresAtMs || hops < 1) return null
        return CopyBudget(copyHops = hops - 1, copyReplication = 0, keptReplication = replication)
    }

    /**
     * Messages to offer a peer: everything this device holds that the peer's INVENTORY does not list.
     * Priority 1 (critical) goes first, then the oldest message.
     */
    fun transferOrder(candidates: List<EmergencyBody>, peerInventory: Set<String>): List<EmergencyBody> =
        candidates
            .filter { it.messageId !in peerInventory }
            .sortedWith(compareBy<EmergencyBody>({ it.priority }, { it.createdAtMs }))

    /**
     * Splits live local inventory into protocol-compliant chunks of at most [maxPerChunk] IDs.
     * Always emits at least one chunk (empty list when holding zero reports) so peers know exchange completed.
     */
    fun chunkInventory(
        items: List<InventoryItem>,
        maxPerChunk: Int = AfternetProtocol.MAX_INVENTORY_IDS,
    ): List<InventoryBody> {
        require(maxPerChunk in 1..AfternetProtocol.MAX_INVENTORY_IDS) { "invalid inventory chunk size" }
        val unique = items.distinctBy { it.messageId }
        if (unique.isEmpty()) {
            return listOf(InventoryBody(messageIds = emptyList(), chunkIndex = 0, chunkCount = 1))
        }
        val partitions = unique.chunked(maxPerChunk)
        return partitions.mapIndexed { idx, part ->
            val digestMap = buildMap {
                for (item in part) {
                    compactDigest(item.immutableDigest)?.let { put(item.messageId, it) }
                }
            }.takeIf { it.isNotEmpty() }
            InventoryBody(
                messageIds = part.map { it.messageId },
                chunkIndex = idx,
                chunkCount = partitions.size,
                digests = digestMap,
            )
        }
    }

    /**
     * Compares a peer's advertised inventory against local [localDigestsById] (`messageId -> full or compact digest`).
     * Malformed UUIDs are ignored; digest mismatches are flagged as conflicts and never requested.
     */
    fun diffInventory(
        peerMessageIds: Collection<String>,
        peerDigests: Map<String, String>,
        localDigestsById: Map<String, String?>,
    ): InventoryDiff {
        val missing = ArrayList<String>()
        val conflicts = LinkedHashSet<String>()
        val seen = HashSet<String>()
        for (id in peerMessageIds) {
            if (!seen.add(id)) continue
            if (!MessagePolicy.isValidUuid(id)) continue
            if (id !in localDigestsById) {
                missing.add(id)
            } else {
                val localCompact = compactDigest(localDigestsById[id])
                val remoteCompact = compactDigest(peerDigests[id])
                if (localCompact != null && remoteCompact != null && localCompact != remoteCompact) {
                    conflicts.add(id)
                }
            }
        }
        return InventoryDiff(missingIds = missing, conflictingIds = conflicts)
    }

    /**
     * Computes the monotonic next [DeliveryState] after a peer or gateway stores a copy.
     * Never downgrades a higher verified state (e.g. gateway receipt or responder acknowledgement).
     */
    fun nextDeliveryStateOnAck(
        current: DeliveryState,
        isLocalOrigin: Boolean,
        peerIsGateway: Boolean,
    ): DeliveryState {
        if (current == DeliveryState.ACKNOWLEDGED_BY_RESPONDER) return current
        if (peerIsGateway) return DeliveryState.RECEIVED_BY_GATEWAY
        if (current == DeliveryState.RECEIVED_BY_GATEWAY) return current
        return if (isLocalOrigin) DeliveryState.RECEIVED_BY_PEER else DeliveryState.FORWARDED
    }
}
