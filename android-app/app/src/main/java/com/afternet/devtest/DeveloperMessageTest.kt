package com.afternet.devtest

import android.util.Log
import com.afternet.messaging.OutgoingDelivery
import com.afternet.protocol.AfternetProtocol
import com.afternet.protocol.EmergencyBody
import com.afternet.protocol.FrameKind
import com.afternet.protocol.WireCodec
import com.afternet.storage.ReportRepository
import com.afternet.storage.SosCategory
import com.afternet.storage.SosDraft
import com.afternet.transport.LinkState
import com.afternet.transport.TransportManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Developer switches for BLE experiments. In memory; they reset when the app process restarts.
 */
object DevSwitches {
    /** When false, this phone does not open outgoing BLE links. It only advertises and serves. */
    @Volatile
    var outgoingConnectionsEnabled: Boolean = true

    /** Experiment: size outgoing frames for ATT MTU 23 even when a larger MTU was negotiated. */
    @Volatile
    var assumeDefaultMtu: Boolean = false

    /** Experiment: do not send the MTU request, so the MTU callback never arrives. Tests the fallback path. */
    @Volatile
    var simulateMissingMtuCallback: Boolean = false
}

/**
 * Developer-only driver for two-phone tests. It creates test reports through the production repository,
 * so they take the real persistence and delivery path. It is not part of the SOS flow.
 *
 * Test reports are ordinary local reports with a description that starts with AFTERNET_TEST.
 */
class DeveloperMessageTest(
    private val repository: ReportRepository,
    private val delivery: OutgoingDelivery,
    private val transports: TransportManager,
    private val scope: CoroutineScope,
) {
    companion object {
        private const val TAG = "AfternetDevTest"
        const val TEST_PREFIX = "AFTERNET_TEST"
        private const val LARGE_BYTES = 900
    }

    private val _notes = MutableStateFlow<List<String>>(emptyList())

    /** Short developer notes shown on the diagnostics screen. The authoritative state is in the report detail. */
    val notes: StateFlow<List<String>> = _notes.asStateFlow()

    private var smallCounter = 0

    /** Creates a test report and pushes it to every connected peer. [large] makes a 900-byte description. */
    fun createTestReport(large: Boolean) {
        scope.launch {
            val description = if (large) {
                TEST_PREFIX + "_LARGE " + "0123456789".repeat((LARGE_BYTES - 20) / 10)
            } else {
                TEST_PREFIX + "_SMALL " + (++smallCounter)
            }
            when (val result = repository.createReport(SosDraft(SosCategory.OTHER, 5, description, null))) {
                is ReportRepository.CreateResult.Saved -> {
                    note("created ${result.messageId.take(8)} (${description.toByteArray().size} bytes)")
                    delivery.pumpAll()
                }
                is ReportRepository.CreateResult.Rejected -> note("rejected: ${result.reason}")
            }
        }
    }

    /**
     * Sends the newest test report again with the same message ID. The target comes from Room, so it survives an
     * app restart. The receiver must answer DUPLICATE_STORED and keep a single record.
     */
    fun resendLast() {
        scope.launch {
            val id = repository.latestLocalTestMessageId()
            if (id == null) {
                note("no test report in the database")
                return@launch
            }
            note("resending ${id.take(8)} with the same ID")
            delivery.resend(id)
        }
    }

    /**
     * Sends a different version of the newest test report under the same message ID. The receiver must reject it as
     * CONFLICTING_DUPLICATE and keep the original row unchanged. The sender does not record this copy in peer_delivery.
     */
    fun sendConflictingCopy() {
        scope.launch {
            val id = repository.latestLocalTestMessageId()
            if (id == null) {
                note("no test report in the database")
                return@launch
            }
            val stored = repository.getStoredMessage(id)
            if (stored == null) {
                note("stored report ${id.take(8)} not found")
                return@launch
            }
            val conflicting = EmergencyBody(
                protocolVersion = stored.protocolVersion,
                messageId = stored.messageId,
                originDeviceId = stored.originDeviceId,
                createdAtMs = stored.createdAtMs,
                expiresAtMs = stored.expiresAtMs,
                category = stored.category,
                priority = stored.priority,
                content = TEST_PREFIX + "_CONFLICT " + (++conflictCounter),
                location = null,
                hopsRemaining = AfternetProtocol.DEFAULT_HOPS,
                replicationRemaining = AfternetProtocol.DEFAULT_REPLICATION,
            )
            val bytes = WireCodec.encode(EmergencyBody.serializer(), conflicting)
            val peers = transports.allLinks().filter { it.state == LinkState.ESTABLISHED }
                .mapNotNull { it.remoteDeviceId }.distinct()
            if (peers.isEmpty()) {
                note("no established link for a conflicting copy")
                return@launch
            }
            note("sending a conflicting copy of ${id.take(8)} (same ID, different content)")
            for (peer in peers) {
                val ok = transports.send(peer, FrameKind.MESSAGE, bytes)
                note("conflicting copy sent to ${peer.take(8)} ok=$ok")
            }
        }
    }

    private var conflictCounter = 0

    private fun note(text: String) {
        Log.i(TAG, text)
        _notes.update { (it + text).takeLast(20) }
    }
}
