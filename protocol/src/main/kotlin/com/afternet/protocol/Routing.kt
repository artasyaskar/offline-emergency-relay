package com.afternet.protocol

/** Budgets for one copy handed to a peer. The receiver stores these values as its own. */
data class CopyBudget(
    val copyHops: Int,
    val copyReplication: Int,
    val keptReplication: Int,
)

/**
 * Store-carry-forward rules. Replication uses binary spray: a holder with budget R >= 2
 * gives floor(R/2) to the new copy and keeps the rest. A holder with R < 2 waits and only
 * delivers to a gateway.
 */
object Routing {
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
}
