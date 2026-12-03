package com.afternet.transport

import android.bluetooth.le.ScanCallback

/**
 * Pure policy constants and retry/status helpers governing BLE advertiser/scanner lifecycle.
 * Applies uniformly across all Android devices with no OEM or hardware-specific branching.
 */
object BleRadioLifecyclePolicy {
    /** Staggers initial scanner registration after advertiser registration to prevent controller collisions. */
    const val SCAN_START_STAGGER_MS = 350L

    /** Async teardown gap between stopScan and a subsequent startScan to avoid controller registration collisions. */
    const val SCAN_RESTART_COOLDOWN_MS = 600L

    /** Maximum bounded scan-registration retries when the platform BLE stack rejects startScan asynchronously. */
    const val MAX_SCAN_RETRIES = 4

    /** Exponential backoff delays kept well under Android's 5-scans-per-30-seconds foreground scan throttle. */
    val SCAN_RETRY_BACKOFFS_MS = longArrayOf(2_000L, 4_000L, 8_000L, 15_000L)

    fun nextScanRetryDelayMs(attemptIndex: Int): Long? =
        if (attemptIndex in 0 until MAX_SCAN_RETRIES) SCAN_RETRY_BACKOFFS_MS[attemptIndex] else null

    fun isBenignAlreadyStartedScanError(errorCode: Int): Boolean =
        errorCode == ScanCallback.SCAN_FAILED_ALREADY_STARTED

    fun scanRetryStatusMessage(errorCode: Int, delayMs: Long): String =
        "BLE scanner busy (error $errorCode); retrying in ${delayMs / 1000}s…"

    fun scanExhaustedStatusMessage(errorCode: Int): String =
        "Scanning failed (platform error $errorCode). Toggle Bluetooth OFF and ON to reset the radio."
}
