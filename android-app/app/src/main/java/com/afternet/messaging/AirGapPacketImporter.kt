package com.afternet.messaging

import com.afternet.protocol.DeliveryState
import com.afternet.protocol.MessagePolicy
import com.afternet.protocol.OfflineRelayPacket
import com.afternet.protocol.ProtocolException
import com.afternet.storage.ReportRepository

sealed interface AirGapImportOutcome {
    data class ImportedMessage(val messageId: String, val duplicate: Boolean) : AirGapImportOutcome
    data class AppliedReceipt(val messageId: String, val responderName: String, val alreadyConfirmed: Boolean) : AirGapImportOutcome
    data class Rejected(val reason: String) : AirGapImportOutcome
}

/**
 * Validates and persists offline `AFTERNET:V1:` SOS packets and `AFTERNET:ACK:` responder receipts
 * imported manually or via camera QR scan without requiring BLE, Wi-Fi, or internet.
 */
class AirGapPacketImporter(
    private val repository: ReportRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onMessageStored: ((messageId: String, fromPeerId: String) -> Unit)? = null,
    private val onReceiptApplied: ((messageId: String) -> Unit)? = null,
) {
    suspend fun importPacket(rawInput: String): AirGapImportOutcome {
        val kind = OfflineRelayPacket.detectKind(rawInput)
            ?: return AirGapImportOutcome.Rejected("Packet must start with AFTERNET:V1: or AFTERNET:ACK:")

        return when (kind) {
            OfflineRelayPacket.PacketKind.MESSAGE -> importMessage(rawInput)
            OfflineRelayPacket.PacketKind.RECEIPT -> importReceipt(rawInput)
        }
    }

    private suspend fun importMessage(rawInput: String): AirGapImportOutcome {
        val body = try {
            OfflineRelayPacket.decodeMessage(rawInput)
        } catch (e: ProtocolException) {
            return AirGapImportOutcome.Rejected(e.message ?: "Invalid air-gap packet")
        }
        val rejection = MessagePolicy.validate(body, clock())
        if (rejection != null) {
            return AirGapImportOutcome.Rejected("Rejected by protocol policy: ${rejection.name}")
        }
        val outcome = try {
            repository.persistIncoming(body, fromPeerId = body.originDeviceId, sessionId = "airgap-qr")
        } catch (e: Exception) {
            return AirGapImportOutcome.Rejected("Storage error: ${e.message ?: "failed"}")
        }
        return when (outcome) {
            is ReportRepository.PersistOutcome.Stored -> {
                onMessageStored?.invoke(body.messageId, body.originDeviceId)
                AirGapImportOutcome.ImportedMessage(body.messageId, duplicate = false)
            }
            is ReportRepository.PersistOutcome.Duplicate -> {
                AirGapImportOutcome.ImportedMessage(body.messageId, duplicate = true)
            }
            is ReportRepository.PersistOutcome.Conflict -> {
                AirGapImportOutcome.Rejected("Rejected conflicting report payload with existing ID ${body.messageId.take(8)}")
            }
            is ReportRepository.PersistOutcome.KeyMismatch -> {
                AirGapImportOutcome.Rejected("Rejected: signature or public key failed TOFU key check")
            }
        }
    }

    private suspend fun importReceipt(rawInput: String): AirGapImportOutcome {
        val receipt = try {
            OfflineRelayPacket.decodeReceipt(rawInput)
        } catch (e: ProtocolException) {
            return AirGapImportOutcome.Rejected(e.message ?: "Invalid receipt packet")
        }
        if (!MessagePolicy.isValidUuid(receipt.messageId) || !MessagePolicy.isValidUuid(receipt.gatewayId)) {
            return AirGapImportOutcome.Rejected("Receipt packet contains invalid UUID identifiers")
        }
        if (receipt.deliveryState != DeliveryState.ACKNOWLEDGED_BY_RESPONDER.name || receipt.responderName.isBlank()) {
            return AirGapImportOutcome.Rejected("Receipt packet is not a valid responder confirmation")
        }
        val changed = repository.recordResponderAcknowledgement(
            messageId = receipt.messageId,
            gatewayId = receipt.gatewayId,
            responderName = receipt.responderName,
            note = receipt.note,
            acknowledgedAtMs = receipt.acknowledgedAtMs,
        )
        if (changed) {
            onReceiptApplied?.invoke(receipt.messageId)
            return AirGapImportOutcome.AppliedReceipt(
                messageId = receipt.messageId,
                responderName = receipt.responderName,
                alreadyConfirmed = false,
            )
        }
        val existing = repository.getReport(receipt.messageId)
            ?: return AirGapImportOutcome.Rejected("Report ${receipt.messageId.take(8)} is not stored on this phone")
        return AirGapImportOutcome.AppliedReceipt(
            messageId = existing.messageId,
            responderName = existing.responderAckBy ?: receipt.responderName,
            alreadyConfirmed = true,
        )
    }
}
