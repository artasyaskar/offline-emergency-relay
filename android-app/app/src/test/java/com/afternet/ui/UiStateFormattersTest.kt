package com.afternet.ui

import com.afternet.protocol.DeliveryState
import com.afternet.storage.ReportRow
import com.afternet.transport.BleCapabilities
import com.afternet.transport.LinkState
import com.afternet.transport.PeerLink
import com.afternet.transport.TransportStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiStateFormattersTest {

    private val nowMs = 1_800_000_000_000L

    private fun sampleRow(
        isLocalOrigin: Boolean = true,
        cancelled: Boolean = false,
        expiresAtMs: Long = nowMs + 60_000L,
        deliveryState: String = DeliveryState.SAVED_LOCALLY.name,
        peerStoredCount: Int = 0,
        latestPeerState: String? = null,
    ): ReportRow = ReportRow(
        messageId = "11111111-1111-4111-8111-111111111111",
        originDeviceId = "22222222-2222-4222-8222-222222222222",
        category = "MEDICAL",
        priority = 1,
        content = "Medical assistance required",
        createdAtMs = nowMs - 10_000L,
        expiresAtMs = expiresAtMs,
        latitude = null,
        longitude = null,
        locationAccuracyM = null,
        locationCapturedAtMs = null,
        affectedPeople = 2,
        isLocalOrigin = isLocalOrigin,
        receivedFromPeerId = if (isLocalOrigin) null else "33333333-3333-4333-8333-333333333333",
        receivedAtMs = if (isLocalOrigin) null else nowMs - 5_000L,
        hopsRemaining = 8,
        replicationRemaining = 16,
        deliveryState = deliveryState,
        cancelled = cancelled,
        updatedAtMs = nowMs - 5_000L,
        peerStoredCount = peerStoredCount,
        latestPeerState = latestPeerState,
        latestPeerUpdatedAtMs = null,
    )

    @Test
    fun peerStorageIsNeverLabelledAsResponderConfirmation() {
        val status = classifyReportStatus(sampleRow(peerStoredCount = 2), nowMs)
        assertEquals("Stored by 2 peers", status.chipLabel)
        assertTrue(status.detailExplanation.contains("Not confirmed by emergency responders"))
        assertTrue(status.isStoredByPeer)
        assertFalse(status.isPendingTransfer)
    }

    @Test
    fun savedLocallyAndExpiredAndCancelledClassifyAccurately() {
        val saved = classifyReportStatus(sampleRow(), nowMs)
        assertEquals("Saved locally", saved.chipLabel)
        assertTrue(saved.isPendingTransfer)

        val expired = classifyReportStatus(sampleRow(expiresAtMs = nowMs - 1L), nowMs)
        assertEquals("Expired", expired.chipLabel)
        assertTrue(expired.isInactive)

        val cancelled = classifyReportStatus(sampleRow(cancelled = true), nowMs)
        assertEquals("Cancelled", cancelled.chipLabel)
        assertTrue(cancelled.isInactive)
    }

    @Test
    fun transportHeadlineReflectsRealHardwarePermissionsAndPeerState() {
        val noBle = BleCapabilities(false, false, false, false, false, false, false, emptyList())
        assertEquals(
            RelayBannerState.HARDWARE_UNAVAILABLE,
            summarizeTransport(noBle, TransportStatus(false), emptyList()).state,
        )

        val noPerms = BleCapabilities(true, true, true, false, true, true, true, listOf("android.permission.BLUETOOTH_SCAN"))
        assertEquals(
            RelayBannerState.PERMISSION_REQUIRED,
            summarizeTransport(noPerms, TransportStatus(false), emptyList()).state,
        )

        val ready = BleCapabilities(true, true, true, true, true, true, true, emptyList())
        val activeLink = PeerLink(
            linkId = "out:1",
            bleAddress = "00:11:22:33:44:55",
            outgoing = true,
            state = LinkState.ESTABLISHED,
            remoteDeviceId = "44444444-4444-4444-8444-444444444444",
            protocolVersion = 1,
        )
        val connected = summarizeTransport(
            ready,
            TransportStatus(available = true, advertising = true, scanning = true, bluetoothEnabled = true),
            listOf(activeLink),
        )
        assertEquals(RelayBannerState.ACTIVE_CONNECTED, connected.state)
        assertTrue(connected.headline.contains("1 nearby AFTERNET phone connected"))
    }

    @Test
    fun responderConfirmedDisplaysUnitNoteAndRelayEventLabels() {
        val acked = sampleRow(deliveryState = DeliveryState.ACKNOWLEDGED_BY_RESPONDER.name).copy(
            responderAckBy = "Rescue Unit 4",
            responderAckNote = "Ambulance dispatched",
            responderAckAtMs = nowMs,
            gatewayId = "99999999-0000-4000-8000-000000000099",
        )
        val summary = classifyReportStatus(acked, nowMs)
        assertEquals("Responder confirmed", summary.chipLabel)
        assertTrue(summary.detailExplanation.contains("Rescue Unit 4"))
        assertTrue(summary.detailExplanation.contains("Ambulance dispatched"))
        assertEquals("Confirmed by authorized responder", relayEventLabel("RESPONDER_ACKNOWLEDGED"))
        assertEquals("Responder confirmation received via peer", relayEventLabel("RECEIPT_PROPAGATED"))
    }

    @Test
    fun rssiProximityFormatsStrongMediumWeakAndNullCleanly() {
        assertEquals(null, formatRssiProximity(null))
        assertEquals("Nearest · Strong (-58 dBm)", formatRssiProximity(-58))
        assertEquals("Nearby · Medium (-74 dBm)", formatRssiProximity(-74))
        assertEquals("Weak signal (-91 dBm)", formatRssiProximity(-91))
    }
}
