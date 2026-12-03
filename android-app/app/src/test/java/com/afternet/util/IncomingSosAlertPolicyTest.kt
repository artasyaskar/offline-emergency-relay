package com.afternet.util

import androidx.test.core.app.ApplicationProvider
import com.afternet.R
import com.afternet.storage.AppPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IncomingSosAlertPolicyTest {

    @Test
    fun `critical SOS vs safe check-in classification and 3kHz sound gating`() {
        assertEquals(IncomingAlertKind.CRITICAL_SOS, IncomingAlertPolicy.classify("RESCUE", 1))
        assertEquals(IncomingAlertKind.CRITICAL_SOS, IncomingAlertPolicy.classify("MEDICAL", 2))
        assertEquals(IncomingAlertKind.CRITICAL_SOS, IncomingAlertPolicy.classify("FOOD_WATER", 3))
        assertEquals(IncomingAlertKind.CRITICAL_SOS, IncomingAlertPolicy.classify("HAZARD", 4))

        assertEquals(IncomingAlertKind.SAFE_CHECKIN, IncomingAlertPolicy.classify("SAFE_CHECKIN", 5))
        assertEquals(IncomingAlertKind.SAFE_CHECKIN, IncomingAlertPolicy.classify("OTHER", 5))

        assertTrue(IncomingAlertPolicy.shouldPlayAcousticAlert(IncomingAlertKind.CRITICAL_SOS, soundEnabled = true))
        assertFalse(IncomingAlertPolicy.shouldPlayAcousticAlert(IncomingAlertKind.CRITICAL_SOS, soundEnabled = false))
        assertFalse(IncomingAlertPolicy.shouldPlayAcousticAlert(IncomingAlertKind.SAFE_CHECKIN, soundEnabled = true))
        assertFalse(IncomingAlertPolicy.shouldPlayAcousticAlert(IncomingAlertKind.SAFE_CHECKIN, soundEnabled = false))
    }

    @Test
    fun `notification titles and bodies use honest offline wording`() {
        val criticalTitle = IncomingAlertPolicy.notificationTitle("MEDICAL", 1)
        assertTrue(criticalTitle.contains("P1 MEDICAL SOS"))
        val criticalBody = IncomingAlertPolicy.notificationBody("Need stretcher at Gate 2", IncomingAlertKind.CRITICAL_SOS)
        assertTrue(criticalBody.contains("Saved offline for peer relay"))
        assertFalse(criticalBody.contains("rescue confirmed", ignoreCase = true))

        val safeTitle = IncomingAlertPolicy.notificationTitle("SAFE_CHECKIN", 5)
        assertEquals("Safe Check-In Received", safeTitle)
        val safeBody = IncomingAlertPolicy.notificationBody("Safe at community hall", IncomingAlertKind.SAFE_CHECKIN)
        assertTrue(safeBody.contains("Not a critical emergency"))
    }

    @Test
    fun `bundled 3kHz WAV asset and v2 notification channel constants are configured`() {
        assertTrue(R.raw.sos_alert_3khz != 0)
        assertEquals("afternet_sos_alerts_v2", IncomingSosAlertNotifier.CHANNEL_EMERGENCY_ALERTS)
    }

    @Test
    fun `auto relay and incoming alert sound preferences default to true and persist toggles`() {
        val prefs = AppPreferences(ApplicationProvider.getApplicationContext())
        assertTrue(prefs.autoRelayEnabled.value)
        assertTrue(prefs.incomingAlertSoundEnabled.value)

        prefs.setAutoRelayEnabled(false)
        prefs.setIncomingAlertSoundEnabled(false)
        assertFalse(prefs.autoRelayEnabled.value)
        assertFalse(prefs.incomingAlertSoundEnabled.value)

        prefs.setAutoRelayEnabled(true)
        prefs.setIncomingAlertSoundEnabled(true)
        assertTrue(prefs.autoRelayEnabled.value)
        assertTrue(prefs.incomingAlertSoundEnabled.value)
    }
}
