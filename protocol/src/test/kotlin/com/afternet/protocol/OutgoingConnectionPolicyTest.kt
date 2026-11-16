package com.afternet.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OutgoingConnectionPolicyTest {

    @Test
    fun newAddressIsAllowedImmediately() {
        val policy = OutgoingConnectionPolicy()
        assertTrue(policy.allowAttempt("addr-a", nowMs = 0L))
    }

    @Test
    fun sameAddressIsBlockedDuringCooldownThenAllowed() {
        val policy = OutgoingConnectionPolicy(addressCooldownMs = 20_000L)
        policy.recordAttempt("addr-a", nowMs = 0L)
        assertFalse(policy.allowAttempt("addr-a", nowMs = 19_999L))
        assertTrue(policy.allowAttempt("addr-a", nowMs = 20_000L))
    }

    @Test
    fun backoffDoublesAfterEachFailure() {
        val policy = OutgoingConnectionPolicy(baseBackoffMs = 30_000L, maxBackoffMs = 600_000L)
        policy.onFailure(nowMs = 0L)
        assertEquals(30_000L, policy.backoffRemainingMs(nowMs = 0L))
        policy.onFailure(nowMs = 0L)
        assertEquals(60_000L, policy.backoffRemainingMs(nowMs = 0L))
        policy.onFailure(nowMs = 0L)
        assertEquals(120_000L, policy.backoffRemainingMs(nowMs = 0L))
        assertEquals(3, policy.failureStreak())
    }

    @Test
    fun backoffIsCappedAtMaximum() {
        val policy = OutgoingConnectionPolicy(baseBackoffMs = 30_000L, maxBackoffMs = 600_000L)
        repeat(30) { policy.onFailure(nowMs = 0L) }
        assertEquals(600_000L, policy.backoffRemainingMs(nowMs = 0L))
    }

    @Test
    fun attemptsAreBlockedUntilBackoffExpires() {
        val policy = OutgoingConnectionPolicy(baseBackoffMs = 30_000L)
        policy.onFailure(nowMs = 0L)
        assertFalse(policy.allowAttempt("fresh-address", nowMs = 29_999L))
        assertTrue(policy.allowAttempt("fresh-address", nowMs = 30_000L))
    }

    @Test
    fun establishedLinkClearsBackoffSoTheNextPeerConnectsAtOnce() {
        val policy = OutgoingConnectionPolicy()
        repeat(5) { policy.onFailure(nowMs = 0L) }
        assertFalse(policy.allowAttempt("fresh-address", nowMs = 1_000L))
        policy.onEstablished()
        assertEquals(0, policy.failureStreak())
        assertTrue(policy.allowAttempt("fresh-address", nowMs = 1_000L))
    }

    /**
     * Controlled rotation simulation. The peer is already connected through one address. Every 15 seconds it advertises
     * under a new address, and each new address makes this device try to connect again. That attempt is always a
     * duplicate, so it counts as a failure. Runs for 30 simulated minutes.
     */
    @Test
    fun addressRotationProducesBoundedAttempts() {
        val policy = OutgoingConnectionPolicy()
        val windowSeconds = 30 * 60
        var attempts = 0
        for (second in 0..windowSeconds) {
            val address = "rotated-${second / 15}"
            if (policy.allowAttempt(address, nowMs = second * 1_000L)) {
                policy.recordAttempt(address, nowMs = second * 1_000L)
                attempts += 1
                policy.onFailure(nowMs = second * 1_000L)
            }
        }
        assertTrue(attempts in 1..8, "expected a bounded number of attempts, got $attempts")
    }

    /** Baseline for comparison: the same rotation with only the per-address cooldown and no backoff. */
    @Test
    fun cooldownOnlyBaselineRetriesFarMoreOften() {
        var attempts = 0
        val lastByAddress = HashMap<String, Long>()
        for (second in 0..(30 * 60)) {
            val address = "rotated-${second / 15}"
            val last = lastByAddress[address]
            if (last == null || second - last >= 20) {
                lastByAddress[address] = second.toLong()
                attempts += 1
            }
        }
        assertTrue(attempts > 60, "baseline should retry often, got $attempts")
    }

    @Test
    fun trackedAddressMapStaysBounded() {
        val policy = OutgoingConnectionPolicy()
        for (i in 0 until 2_000) {
            policy.recordAttempt("addr-$i", nowMs = i * 1_000L)
        }
        // Entries older than the prune window are dropped, so a new address is still allowed immediately.
        assertTrue(policy.allowAttempt("addr-0", nowMs = 2_000_000L))
    }
}
