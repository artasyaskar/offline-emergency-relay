package com.afternet.transport

import android.bluetooth.le.ScanCallback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BleRadioLifecyclePolicyTest {

    @Test
    fun `scan retry backoff schedule stays bounded and safe under Android 5-per-30s scan limit`() {
        assertEquals(2_000L, BleRadioLifecyclePolicy.nextScanRetryDelayMs(0))
        assertEquals(4_000L, BleRadioLifecyclePolicy.nextScanRetryDelayMs(1))
        assertEquals(8_000L, BleRadioLifecyclePolicy.nextScanRetryDelayMs(2))
        assertEquals(15_000L, BleRadioLifecyclePolicy.nextScanRetryDelayMs(3))
        assertNull(BleRadioLifecyclePolicy.nextScanRetryDelayMs(4))
        assertNull(BleRadioLifecyclePolicy.nextScanRetryDelayMs(-1))

        val totalRetriesPlusInitialStart = 1 + BleRadioLifecyclePolicy.MAX_SCAN_RETRIES
        assertTrue(totalRetriesPlusInitialStart <= 5)
    }

    @Test
    fun `scan restart cooldown gives BLE stack time to release previous registration`() {
        assertTrue(BleRadioLifecyclePolicy.SCAN_RESTART_COOLDOWN_MS >= 500L)
        assertTrue(BleRadioLifecyclePolicy.SCAN_START_STAGGER_MS in 200L..1_000L)
    }

    @Test
    fun `benign already started error is distinguished from registration failure`() {
        assertTrue(
            BleRadioLifecyclePolicy.isBenignAlreadyStartedScanError(
                ScanCallback.SCAN_FAILED_ALREADY_STARTED,
            ),
        )
        assertFalse(
            BleRadioLifecyclePolicy.isBenignAlreadyStartedScanError(
                ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED,
            ),
        )
    }

    @Test
    fun `retry and exhausted status messages remain honest and actionable`() {
        val retryMsg = BleRadioLifecyclePolicy.scanRetryStatusMessage(
            ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED,
            4_000L,
        )
        assertTrue(retryMsg.contains("error 2"))
        assertTrue(retryMsg.contains("4s"))

        val exhaustedMsg = BleRadioLifecyclePolicy.scanExhaustedStatusMessage(
            ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED,
        )
        assertTrue(exhaustedMsg.contains("platform error 2"))
        assertTrue(exhaustedMsg.contains("Bluetooth OFF and ON"))
    }
}
