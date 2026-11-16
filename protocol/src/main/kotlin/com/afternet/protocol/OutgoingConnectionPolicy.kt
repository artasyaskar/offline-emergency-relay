package com.afternet.protocol

import kotlin.math.min

/**
 * Decides when this device may open an outgoing BLE connection. Pure logic with no Android types, so the same rules
 * apply on every platform and can be tested on the JVM.
 *
 * Bluetooth addresses rotate. Before HELLO, a device cannot tell that two addresses belong to the same AFTERNET peer,
 * so this policy does not try to match identities. It bounds how often attempts happen:
 * - a per-address cooldown, so one address is never retried in a tight loop;
 * - an exponential backoff that starts after each duplicate or failed handshake and doubles up to [maxBackoffMs];
 * - a reset to zero after a link is ESTABLISHED.
 *
 * The result is a bounded number of attempts per peer, even while the peer keeps advertising under new addresses.
 */
class OutgoingConnectionPolicy(
    private val baseBackoffMs: Long = 30_000L,
    private val maxBackoffMs: Long = 600_000L,
    private val addressCooldownMs: Long = 20_000L,
) {
    private val lastAttemptByAddress = HashMap<String, Long>()
    private var nextAllowedAtMs = 0L
    private var failureStreak = 0

    /** True when an attempt to [address] may start now. */
    fun allowAttempt(address: String, nowMs: Long): Boolean {
        if (nowMs < nextAllowedAtMs) return false
        val last = lastAttemptByAddress[address] ?: return true
        return nowMs - last >= addressCooldownMs
    }

    /** Call when an attempt to [address] actually starts. */
    fun recordAttempt(address: String, nowMs: Long) {
        lastAttemptByAddress[address] = nowMs
        if (lastAttemptByAddress.size > MAX_TRACKED_ADDRESSES) pruneOlderThan(nowMs - PRUNE_AGE_MS)
    }

    /** A duplicate was closed, or an outgoing handshake or discovery failed. Each failure doubles the wait. */
    fun onFailure(nowMs: Long) {
        failureStreak += 1
        val exponent = min(failureStreak - 1, MAX_EXPONENT)
        val wait = min(maxBackoffMs, baseBackoffMs shl exponent)
        nextAllowedAtMs = nowMs + wait
    }

    /** A link to a peer reached ESTABLISHED. The backoff is cleared. */
    fun onEstablished() {
        failureStreak = 0
        nextAllowedAtMs = 0L
    }

    /** Consecutive failures since the last ESTABLISHED link. */
    fun failureStreak(): Int = failureStreak

    /** Milliseconds from [nowMs] until the next attempt is allowed by the backoff alone (0 when none). */
    fun backoffRemainingMs(nowMs: Long): Long = maxOf(0L, nextAllowedAtMs - nowMs)

    private fun pruneOlderThan(cutoffMs: Long) {
        lastAttemptByAddress.entries.removeAll { it.value < cutoffMs }
    }

    companion object {
        private const val MAX_EXPONENT = 20
        private const val MAX_TRACKED_ADDRESSES = 256
        private const val PRUNE_AGE_MS = 3_600_000L
    }
}
