package com.afternet

import android.app.Application
import android.content.Context
import com.afternet.devtest.DevSwitches
import com.afternet.devtest.DeveloperMessageTest
import com.afternet.gateway.LocalGatewayClient
import com.afternet.messaging.AirGapPacketImporter
import com.afternet.messaging.IncomingMessageHandler
import com.afternet.messaging.OutgoingDelivery
import com.afternet.protocol.FrameKind
import com.afternet.storage.AfternettDatabase
import com.afternet.storage.AppPreferences
import com.afternet.storage.CachedAdvisory
import com.afternet.storage.DeviceSigningKey
import com.afternet.storage.ReportRepository
import com.afternet.transport.BleCapabilityDetector
import com.afternet.transport.NativeBleTransport
import com.afternet.transport.LinkState
import com.afternet.transport.TransportKind
import com.afternet.transport.TransportManager
import com.afternet.util.IncomingSosAlertNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Holds process-wide objects. The database, repository, transport and message handlers live here,
 * so screen rotation does not reopen the database or create a second transport.
 */
class AfternetApplication : Application() {

    lateinit var localDeviceId: String
        private set

    lateinit var signingKey: DeviceSigningKey
        private set

    lateinit var database: AfternettDatabase
        private set

    lateinit var reports: ReportRepository
        private set

    lateinit var preferences: AppPreferences
        private set

    lateinit var transports: TransportManager
        private set

    lateinit var delivery: OutgoingDelivery
        private set

    lateinit var gatewayClient: LocalGatewayClient
        private set

    lateinit var airGapImporter: AirGapPacketImporter
        private set

    lateinit var alertNotifier: IncomingSosAlertNotifier
        private set

    /** Developer-only BLE message test. Exposed only in debug builds. */
    lateinit var devTest: DeveloperMessageTest
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        localDeviceId = DeviceIdentity.getOrCreate(this)
        signingKey = DeviceSigningKey.getOrCreate(this)
        preferences = AppPreferences(this)
        database = AfternettDatabase.create(this)
        reports = ReportRepository(
            database = database,
            localDeviceId = localDeviceId,
            signer = { digest -> signingKey.signDigest(digest) },
        )
        transports = TransportManager(
            listOf(
                NativeBleTransport(
                    context = this,
                    localDeviceId = localDeviceId,
                    capabilities = { BleCapabilityDetector.detect(this) },
                    outgoingEnabled = { if (BuildConfig.DEBUG) DevSwitches.outgoingConnectionsEnabled else true },
                    attMtuOverride = { if (BuildConfig.DEBUG && DevSwitches.assumeDefaultMtu) 23 else null },
                    skipMtuRequest = { if (BuildConfig.DEBUG) DevSwitches.simulateMissingMtuCallback else false },
                ),
            ),
        )
        delivery = OutgoingDelivery(reports, transports, appScope)
        gatewayClient = LocalGatewayClient(
            repository = reports,
            localDeviceId = localDeviceId,
            onResponderReceiptRecorded = { messageId -> delivery.onResponderReceiptAvailable(messageId) },
            onAdvisoriesPulled = { list ->
                preferences.setCachedAdvisories(
                    list.map {
                        CachedAdvisory(
                            advisoryId = it.advisoryId,
                            gatewayId = it.gatewayId,
                            stationName = it.stationName,
                            severity = it.severity,
                            title = it.title,
                            body = it.body,
                            issuedBy = it.issuedBy,
                            createdAtMs = it.createdAtMs,
                            expiresAtMs = it.expiresAtMs,
                        )
                    },
                )
            },
        )
        airGapImporter = AirGapPacketImporter(
            repository = reports,
            onMessageStored = { _, fromPeerId -> delivery.onLocalInventoryChanged(excludePeerId = fromPeerId) },
            onReceiptApplied = { messageId -> delivery.onResponderReceiptAvailable(messageId) },
        )
        alertNotifier = IncomingSosAlertNotifier(this, appScope)
        val incoming = IncomingMessageHandler(
            repository = reports,
            transports = transports,
            onMessagePersisted = { _, fromPeerId -> delivery.onLocalInventoryChanged(excludePeerId = fromPeerId) },
            onEmergencyStored = { body, _ ->
                alertNotifier.notifyIncoming(
                    body = body,
                    soundEnabled = preferences.incomingAlertSoundEnabled.value,
                )
            },
        )
        devTest = DeveloperMessageTest(reports, delivery, transports, appScope)

        // Dispatch every inbound frame body to its protocol handler: MESSAGE, ACK/NACK, or INVENTORY.
        appScope.launch {
            transports.inboundBodies().collect { inbound ->
                appScope.launch {
                    when (inbound.kind) {
                        FrameKind.MESSAGE -> incoming.handle(inbound)
                        FrameKind.ACK_NACK -> delivery.onControl(inbound.peerId, inbound.body)
                        FrameKind.INVENTORY -> delivery.onInventoryFrame(inbound.peerId, inbound.body)
                        else -> Unit
                    }
                }
            }
        }

        // Trigger inventory exchange on newly ESTABLISHED sessions (keyed by linkId + sessionId so quick
        // reconnects that conflate StateFlow still trigger a fresh exchange), and clean up on disconnect.
        appScope.launch {
            var establishedBefore = emptyMap<String, Pair<String, String?>>()
            transports.linkStates.getValue(TransportKind.BLE_GATT).collect { links ->
                val establishedNow = links
                    .filter { it.state == LinkState.ESTABLISHED && it.remoteDeviceId != null }
                    .associate { it.remoteDeviceId!! to (it.linkId to it.sessionId) }
                for ((peerId, token) in establishedNow) {
                    if (establishedBefore[peerId] != token) {
                        delivery.onPeerEstablished(peerId)
                    }
                }
                for (peerId in establishedBefore.keys - establishedNow.keys) {
                    delivery.onPeerDisconnected(peerId)
                }
                establishedBefore = establishedNow
            }
        }
    }
}

/** Random per-install identifier. It is not tied to a phone number, account or hardware serial. */
object DeviceIdentity {
    private const val PREFS = "afternet_prefs"
    private const val KEY_DEVICE_ID = "device_id"

    fun getOrCreate(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY_DEVICE_ID, null)?.let { return it }
        val fresh = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, fresh).apply()
        return fresh
    }
}
