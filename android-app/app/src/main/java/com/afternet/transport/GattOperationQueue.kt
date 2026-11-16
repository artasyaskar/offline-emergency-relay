package com.afternet.transport

/**
 * Runs GATT operations for one link one at a time. Android rejects a new write or notification
 * while the previous one is still waiting for its callback, so each operation waits for [complete].
 *
 * An operation whose callback never arrives is not allowed to block the link forever. After its
 * timeout, [onTimeout] runs for that operation only. The caller decides what that means:
 * for example, an MTU request is abandoned, while a stuck write closes the link.
 *
 * All calls must happen under the owning transport's lock. [schedule] must run its action under that lock too.
 */
class GattOperationQueue(
    private val schedule: (delayMs: Long, action: () -> Unit) -> Unit,
) {
    private class Operation(
        val start: () -> Boolean,
        val timeoutMs: Long,
        val onTimeout: () -> Unit,
        val onDone: (Boolean) -> Unit,
    )

    private val pending = ArrayDeque<Operation>()
    private var inFlight: Operation? = null

    /**
     * [start] returns true when an asynchronous callback will follow, or false when it failed to start.
     * [onTimeout] runs if the callback does not arrive within [timeoutMs].
     */
    fun enqueue(
        timeoutMs: Long,
        onTimeout: () -> Unit,
        start: () -> Boolean,
        onDone: (Boolean) -> Unit,
    ) {
        pending.addLast(Operation(start, timeoutMs, onTimeout, onDone))
        pump()
    }

    /** Called from the GATT callback that finishes the in-flight operation. */
    fun complete(success: Boolean) {
        val operation = inFlight ?: return
        inFlight = null
        operation.onDone(success)
        pump()
    }

    /** Fails everything still queued, for example when the link closes. */
    fun failAll() {
        val current = inFlight
        inFlight = null
        val queued = pending.toList()
        pending.clear()
        current?.let { it.onDone(false) }
        queued.forEach { it.onDone(false) }
    }

    /** True when an operation is waiting for its callback. Used by tests and logs. */
    fun isBusy(): Boolean = inFlight != null

    private fun pump() {
        while (inFlight == null && pending.isNotEmpty()) {
            val operation = pending.removeFirst()
            if (operation.start()) {
                inFlight = operation
                schedule(operation.timeoutMs) {
                    // Runs only if this same operation is still waiting. A late callback or a finished operation is ignored.
                    if (inFlight === operation) operation.onTimeout()
                }
            } else {
                operation.onDone(false)
            }
        }
    }
}
