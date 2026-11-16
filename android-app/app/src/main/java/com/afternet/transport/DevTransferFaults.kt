package com.afternet.transport

/**
 * Developer-only transport fault. Set only by the developer diagnostics screen, and never by production code.
 *
 * [disconnectAfterFragment]: when N is greater than zero, the next outgoing MESSAGE transfer is cut right after its
 * N-th fragment is written (for example N = 2 of 6). The fault is one-shot: it clears itself when it fires.
 * The receiver then holds an incomplete transfer, and the sender must retry it on a new connection.
 */
object DevTransferFaults {
    @Volatile
    var disconnectAfterFragment: Int = 0

    /**
     * When true, this phone ignores incoming PINGs and sends no PONG. The peer's heartbeat then sees missed probes
     * and must mark the link SUSPECTED_STALE. Stays on until switched off.
     */
    @Volatile
    var suppressPong: Boolean = false

    /** Returns true at most once, for the fragment that matches the configured cut point. */
    @Synchronized
    internal fun takeDisconnectAfter(fragmentNumber: Int, totalFragments: Int): Boolean {
        val target = disconnectAfterFragment
        if (target <= 0 || fragmentNumber != target || fragmentNumber >= totalFragments) return false
        disconnectAfterFragment = 0
        return true
    }
}
