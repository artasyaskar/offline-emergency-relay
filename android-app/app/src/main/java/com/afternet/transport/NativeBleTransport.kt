package com.afternet.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import androidx.core.content.ContextCompat
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import com.afternet.protocol.AfternetProtocol
import com.afternet.protocol.Envelope
import com.afternet.protocol.Fragmenter
import com.afternet.protocol.Frame
import com.afternet.protocol.FrameKind
import com.afternet.protocol.HelloBody
import com.afternet.protocol.LivenessBody
import com.afternet.protocol.MessagePolicy
import com.afternet.protocol.Negotiation
import com.afternet.protocol.OutgoingConnectionPolicy
import com.afternet.protocol.ProtocolException
import com.afternet.protocol.Reassembler
import com.afternet.protocol.Roles
import com.afternet.protocol.WireCodec
import com.afternet.util.BriefWakeLock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.SecureRandom
import java.util.UUID

/**
 * Native Android BLE transport using the platform Bluetooth LE APIs. It does not use Google Play services.
 *
 * Roles: this device advertises the AFTERNET service UUID, scans for it, runs a GATT server, and opens
 * GATT client connections. Both roles can run at the same time. Advertisements carry no name, content or location.
 *
 * Every link follows the same handshake. After service discovery, both sides enable notifications and exchange
 * one HELLO on the CONTROL characteristic. A link becomes ESTABLISHED only after a HELLO with a shared protocol
 * version arrives. Message bodies are accepted only from established links.
 *
 * Status: implemented in code. Not verified on any physical device yet.
 */
@SuppressLint("MissingPermission") // Callers check permissions through BleCapabilityDetector before calling start().
class NativeBleTransport(
    private val context: Context,
    private val localDeviceId: String,
    private val capabilities: () -> BleCapabilities,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Developer switch. When this returns false, the phone only advertises and serves; it opens no outgoing links. */
    private val outgoingEnabled: () -> Boolean = { true },
    /** Developer experiment. When this returns a value, frames are sized for that ATT MTU instead of the negotiated one. */
    private val attMtuOverride: () -> Int? = { null },
    /** Developer experiment. When true, the MTU request is not sent, so the callback never arrives (tests the fallback). */
    private val skipMtuRequest: () -> Boolean = { false },
) : PeerTransport {

    companion object {
        private const val TAG = "AfternetBle"
        private const val MAX_OUTGOING_LINKS = 3
        private const val SEEN_LOG_INTERVAL_MS = 10_000L

        private const val MAX_ADVERTISE_RETRIES = 30
        private const val ADVERTISE_RETRY_MS = 1_000L

        /** A GATT write or notification that gets no callback within this time means the link is unhealthy. */
        private const val WRITE_TIMEOUT_MS = 5_000L

        /** How long an MTU request may wait for its callback. Missing it is not a connection failure. */
        private const val MTU_WAIT_MS = 3_000L

        /**
         * Largest ATT MTU used to size frames. Writes of 514 bytes hung on the realme-itel pair during testing,
         * while 20-byte writes always completed. 247 (244-byte payload) is the first value to test.
         */
        private const val MAX_WRITE_ATT_MTU = 247
        private val NONCE_PATTERN = Regex("^[0-9a-f]{32}$")
        private const val HANDSHAKE_TIMEOUT_MS = 30_000L
        private const val REQUESTED_MTU = 517
        private const val BACKGROUND_RELAY_NONE = "NONE"

        /** Heartbeat: probe an ESTABLISHED link after this much time with no inbound or outbound activity. */
        private const val HEARTBEAT_IDLE_MS = 30_000L

        /** Heartbeat: a PING with no PONG after this long counts as one missed probe. */
        private const val HEARTBEAT_PONG_TIMEOUT_MS = 10_000L

        /** Heartbeat: consecutive missed probes before the link becomes SUSPECTED_STALE and is closed. */
        private const val HEARTBEAT_MISSES_TO_STALE = 2
        private const val HEARTBEAT_TICK_MS = 5_000L

        /** Restart the BLE scan after this long without any scan result (see scanWatchdogLocked). */
        private const val SCAN_SILENCE_RESTART_MS = 300_000L

        /** Closed links kept for display, with their reasons. */
        private const val RECENT_CLOSED_LIMIT = 6

        private const val RECENT_PEER_CACHE_MS = 45_000L
        private const val RSSI_PUBLISH_DELTA_DBM = 4

        private val UUID_SERVICE: UUID = UUID.fromString(AfternetProtocol.SERVICE_UUID)
        private val UUID_DEVICE_INFO: UUID = UUID.fromString(AfternetProtocol.CHARACTERISTIC_DEVICE_INFO)
        private val UUID_RX: UUID = UUID.fromString(AfternetProtocol.CHARACTERISTIC_MESSAGE_RX)
        private val UUID_TX: UUID = UUID.fromString(AfternetProtocol.CHARACTERISTIC_MESSAGE_TX)
        private val UUID_CONTROL: UUID = UUID.fromString(AfternetProtocol.CHARACTERISTIC_CONTROL)
        private val UUID_CCC: UUID = UUID.fromString(AfternetProtocol.CLIENT_CONFIG_DESCRIPTOR)
    }

    override val transportKind: TransportKind = TransportKind.BLE_GATT

    private val lock = Any()
    private val handler = Handler(Looper.getMainLooper())

    private val _status = MutableStateFlow(TransportStatus(available = false, reason = "Not started"))
    override val status: StateFlow<TransportStatus> = _status.asStateFlow()

    private val _links = MutableStateFlow<List<PeerLink>>(emptyList())
    override val links: StateFlow<List<PeerLink>> = _links.asStateFlow()

    private val _inbound = MutableSharedFlow<InboundBody>(extraBufferCapacity = 64)
    override val inbound: SharedFlow<InboundBody> = _inbound.asSharedFlow()

    // Everything below is guarded by [lock].
    private val linkById = LinkedHashMap<String, Link>()

    /** Snapshots of closed links, newest last, so the diagnostics screen can show why a link ended. */
    private val recentClosed = ArrayDeque<PeerLink>()
    private var outgoingPolicy = newOutgoingPolicy()
    private val lastSeenLogMs = HashMap<String, Long>()
    private val lastRssiByAddress = HashMap<String, Int>()
    private val recentDevicesByAddress = HashMap<String, Pair<BluetoothDevice, Long>>()
    private var adapter: BluetoothAdapter? = null
    private var server: BluetoothGattServer? = null
    private var gattService: BluetoothGattService? = null
    private var advertiseCallback: AdvertiseCallback? = null
    private var scanCallback: ScanCallback? = null
    private var scanFilters: List<ScanFilter> = emptyList()
    private var scanSettingsConfig: ScanSettings? = null
    private var lastScanActivityMs = 0L
    private var advertising = false
    private var advertisePending = false
    private var advertiseRetries = 0
    private var scanning = false
    private var scanRestartPending = false
    private var scanFailureRetries = 0
    private var radioGeneration = 0L
    private var reason: String? = "Not started"

    /** One logical connection. Outgoing links are GATT clients; incoming links are GATT server peers. */
    private inner class Link(
        val linkId: String,
        val address: String,
        val outgoing: Boolean,
    ) {
        var gatt: BluetoothGatt? = null
        var device: BluetoothDevice? = null
        val queue = GattOperationQueue { delayMs, action ->
            handler.postDelayed({ synchronized(lock) { action() } }, delayMs)
        }
        val reassembler = Reassembler(clock)
        var mtu: Int = AfternetProtocol.ATT_MIN_MTU
        val createdAtMs: Long = clock()
        var connectedAtMs: Long? = null
        var establishedAtMs: Long? = null
        var lastActivityMs: Long = createdAtMs
        var closedAtMs: Long? = null
        var closeReason: String? = null
        var state: LinkState = LinkState.CONNECTING
            set(value) {
                if (field != value) {
                    field = value
                    stateChangedAtMs = clock()
                }
            }
        var stateChangedAtMs: Long = createdAtMs
        /** Set from the peer's HELLO. A PING is sent only when this is true. */
        var remoteHeartbeat = false
        /** Set from the peer's HELLO. True when the peer acts as an emergency gateway. */
        var remoteIsGateway = false
        var missedProbes = 0
        var pingNonce: String? = null
        var pingSentAtMs: Long? = null
        /** Notification subscriptions the central has enabled on this device's server side (incoming links only). */
        var subscribedTx = false
        var subscribedControl = false
        var remoteDeviceId: String? = null
        var remoteVersion: Int? = null
        var helloSent = false
        /** True while an MTU request is waiting for its callback. A late callback after the timeout is only recorded. */
        var mtuPending = false
        val localNonce: String = newNonce()
        var remoteNonce: String? = null
        var sessionId: String? = null
        var lastRssi: Int? = null
        private var transferCounter = 0

        fun nextTransferId(): Int {
            val id = transferCounter
            transferCounter = (transferCounter + 1) and 0xFF
            return id
        }

        fun snapshot() = PeerLink(
            linkId = linkId,
            bleAddress = address,
            outgoing = outgoing,
            state = state,
            remoteDeviceId = remoteDeviceId,
            protocolVersion = remoteVersion,
            sessionId = sessionId,
            rssi = lastRssi,
            createdAtMs = createdAtMs,
            connectedAtMs = connectedAtMs,
            establishedAtMs = establishedAtMs,
            lastActivityMs = lastActivityMs,
            stateChangedAtMs = stateChangedAtMs,
            closedAtMs = closedAtMs,
            closeReason = closeReason,
            missedProbes = missedProbes,
            heartbeatSupported = remoteHeartbeat,
            remoteIsGateway = remoteIsGateway,
        )
    }

    // ---- Lifecycle -------------------------------------------------------------------------------

    /** Set by start() and cleared by stop(). Decides whether the transport restarts when Bluetooth comes back on. */
    private var wantedRunning = false

    /** Follows the system Bluetooth switch for the whole process lifetime, not only while BLE is started. */
    private val adapterStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_OFF, BluetoothAdapter.STATE_TURNING_OFF -> onAdapterOff()
                BluetoothAdapter.STATE_ON -> onAdapterOn()
                else -> Unit
            }
        }
    }

    init {
        ContextCompat.registerReceiver(
            context,
            adapterStateReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED,
        )
    }

    private fun onAdapterOff() {
        synchronized(lock) {
            Log.w(TAG, "Bluetooth turned off: closing ${linkById.size} link(s) and the GATT server")
            radioGeneration += 1
            advertiseRetries = 0
            advertisePending = false
            advertiseCallback = null
            scanCallback = null
            scanRestartPending = false
            scanFailureRetries = 0
            advertising = false
            scanning = false
            linkById.values.toList().forEach { closeLinkLocked(it, closeGatt = true, reason = "Bluetooth turned off") }
            closeServerLocked()
            adapter = null
            recentDevicesByAddress.clear()
            outgoingPolicy = newOutgoingPolicy()
            reason = if (wantedRunning) "Bluetooth is turned off" else "Stopped"
            publishStatusLocked()
        }
    }

    private fun onAdapterOn() {
        synchronized(lock) {
            Log.i(TAG, "Bluetooth turned on (wantedRunning=$wantedRunning)")
            if (wantedRunning && server == null) startLocked()
            else publishStatusLocked()
        }
    }

    override fun start() {
        synchronized(lock) {
            wantedRunning = true
            startLocked()
        }
    }

    override fun boostDiscovery(durationMs: Long) {
        synchronized(lock) {
            val now = clock()
            outgoingPolicy = newOutgoingPolicy()
            val currentAdapter = adapter
            if (wantedRunning && currentAdapter != null && !scanning && !scanRestartPending) {
                scanFailureRetries = 0
                startScanningLocked(currentAdapter)
            }
            tryReconnectRecentPeersLocked(now)
        }
    }

    private fun newOutgoingPolicy() = OutgoingConnectionPolicy(
        baseBackoffMs = 4_000L,
        maxBackoffMs = 60_000L,
        addressCooldownMs = 4_000L,
    )

    private fun startLocked() {
        run {
            if (server != null) {
                val currentAdapter = adapter
                if (!scanning && !scanRestartPending && currentAdapter != null) {
                    scanFailureRetries = 0
                    startScanningLocked(currentAdapter)
                }
                return
            }
            if (scanning || scanRestartPending) return
            val caps = capabilities()
            Log.i(TAG, "Capabilities: $caps")
            caps.unavailableReason()?.let { message ->
                reason = message
                publishStatusLocked()
                return
            }
            val manager = context.getSystemService(BluetoothManager::class.java)
            val bluetoothAdapter = manager?.adapter
            if (manager == null || bluetoothAdapter == null) {
                reason = "No Bluetooth adapter available"
                publishStatusLocked()
                return
            }
            adapter = bluetoothAdapter
            if (!caps.canAdvertise && caps.canScan && caps.canGattClient) {
                Log.w(TAG, "Device does not support BLE advertising; entering Central-Only scan/client mode")
                reason = "Scanning & outgoing relay only (peripheral advertising unavailable)"
                startAdvertisingAndScanningLocked()
                scheduleHeartbeatTick()
                return
            }
            if (!openServerLocked()) {
                closeServerLocked()
                if (caps.canScan && caps.canGattClient) {
                    Log.w(TAG, "GATT server could not be opened; continuing in Central-Only scan/client mode")
                    reason = "Scanning & outgoing relay only (GATT server unavailable)"
                    startAdvertisingAndScanningLocked()
                    scheduleHeartbeatTick()
                    return
                }
                reason = "Could not open the GATT server on this device"
                Log.e(TAG, "GATT server could not be opened")
                publishStatusLocked()
                return
            }
            Log.i(TAG, "GATT server opened; registering AFTERNET service")
            reason = "Registering GATT service"
            publishStatusLocked()
            scheduleHeartbeatTick()
        }
    }

    override fun stop() {
        synchronized(lock) {
            wantedRunning = false
            radioGeneration += 1
            handler.removeCallbacksAndMessages(null)
            heartbeatTickScheduled = false
            // Stop only what actually started. Stopping an advertising set whose registration is still pending
            // leaked the registration on one test device and later scans failed with platform error 2.
            if (advertising) {
                advertiseCallback?.let { callback ->
                    runCatching { adapter?.bluetoothLeAdvertiser?.stopAdvertising(callback) }
                }
            }
            if (scanning) {
                scanCallback?.let { callback ->
                    runCatching { adapter?.bluetoothLeScanner?.stopScan(callback) }
                }
            }
            advertiseRetries = 0
            advertisePending = false
            advertiseCallback = null
            scanCallback = null
            scanRestartPending = false
            scanFailureRetries = 0
            advertising = false
            scanning = false
            linkById.values.toList().forEach { closeLinkLocked(it, reason = "transport stopped") }
            closeServerLocked()
            adapter = null
            recentDevicesByAddress.clear()
            outgoingPolicy = newOutgoingPolicy()
            reason = "Stopped"
            publishStatusLocked()
            publishLinksLocked()
        }
    }

    private fun closeServerLocked() {
        server?.let { opened ->
            opened.clearServices()
            opened.close()
        }
        server = null
        gattService = null
    }

    private fun openServerLocked(): Boolean {
        val manager = context.getSystemService(BluetoothManager::class.java) ?: return false
        val opened = manager.openGattServer(context, serverCallback) ?: return false
        server = opened

        val service = BluetoothGattService(UUID_SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(
            BluetoothGattCharacteristic(
                UUID_DEVICE_INFO,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ,
            ),
        )
        service.addCharacteristic(
            BluetoothGattCharacteristic(
                UUID_RX,
                BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_WRITE,
            ),
        )
        service.addCharacteristic(
            withConfigDescriptor(
                BluetoothGattCharacteristic(
                    UUID_TX,
                    BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                    BluetoothGattCharacteristic.PERMISSION_READ,
                ),
            ),
        )
        service.addCharacteristic(
            withConfigDescriptor(
                BluetoothGattCharacteristic(
                    UUID_CONTROL,
                    BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                    BluetoothGattCharacteristic.PERMISSION_WRITE,
                ),
            ),
        )
        gattService = service
        return opened.addService(service)
    }

    private fun withConfigDescriptor(characteristic: BluetoothGattCharacteristic): BluetoothGattCharacteristic {
        characteristic.addDescriptor(
            BluetoothGattDescriptor(
                UUID_CCC,
                BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
            ),
        )
        return characteristic
    }

    // ---- Advertising and scanning ----------------------------------------------------------------

    private fun startAdvertisingAndScanningLocked() {
        val bluetoothAdapter = adapter ?: return
        val caps = capabilities()
        startAdvertisingLocked(bluetoothAdapter, caps)
        if (caps.canAdvertise && server != null) {
            // Stagger scanner registration briefly after advertising starts so single-slot BLE HALs do not collide.
            if (!scanning && !scanRestartPending) {
                scanRestartPending = true
                val gen = radioGeneration
                handler.postDelayed({
                    synchronized(lock) {
                        if (gen != radioGeneration) return@synchronized
                        scanRestartPending = false
                        val currentAdapter = adapter
                        if (wantedRunning && currentAdapter != null && !scanning) {
                            startScanningLocked(currentAdapter)
                        }
                    }
                }, BleRadioLifecyclePolicy.SCAN_START_STAGGER_MS)
            }
        } else {
            startScanningLocked(bluetoothAdapter, caps)
        }
    }

    private fun startAdvertisingLocked(bluetoothAdapter: BluetoothAdapter, caps: BleCapabilities = capabilities()) {
        if (!caps.canAdvertise) {
            advertiseRetries = 0
            advertisePending = false
            advertising = false
            Log.i(TAG, "Device does not support BLE peripheral advertising; operating in Central-Only scan mode")
            return
        }
        if (advertising || advertisePending) return

        val advertiser = bluetoothAdapter.bluetoothLeAdvertiser
        if (advertiser == null) {
            // Right after Bluetooth is turned on, the advertiser can be unavailable for a few seconds. Retry instead of giving up.
            reason = "BLE advertising is not available yet; retrying"
            Log.w(TAG, "Advertiser unavailable (attempt ${advertiseRetries + 1}); retrying")
            if (advertiseRetries < MAX_ADVERTISE_RETRIES) {
                advertiseRetries += 1
                val gen = radioGeneration
                handler.postDelayed({
                    synchronized(lock) {
                        if (gen != radioGeneration) return@synchronized
                        val currentAdapter = adapter ?: return@synchronized
                        if (wantedRunning && (server != null || scanning) && !advertising && !advertisePending) {
                            startAdvertisingLocked(currentAdapter)
                        }
                    }
                }, ADVERTISE_RETRY_MS)
            }
            publishStatusLocked()
            return
        }

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
            .setConnectable(true)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .build()
        // Only the service UUID is advertised. No device name, content or location.
        val data = AdvertiseData.Builder()
            .addServiceUuid(ParcelUuid(UUID_SERVICE))
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .build()
        val callback = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
                synchronized(lock) {
                    if (advertiseCallback !== this) return
                    advertisePending = false
                    advertising = true
                    advertiseRetries = 0
                    if (scanning && capabilities().canAdvertise && server != null) {
                        reason = null
                    }
                    Log.i(TAG, "Advertiser initialized: started (balanced mode), service UUID only")
                    publishStatusLocked()
                }
            }

            override fun onStartFailure(errorCode: Int) {
                synchronized(lock) {
                    if (advertiseCallback !== this) return
                    advertisePending = false
                    if (errorCode == ADVERTISE_FAILED_ALREADY_STARTED) {
                        advertising = true
                        publishStatusLocked()
                        return
                    }
                    advertising = false
                    advertiseCallback = null
                    reason = if (scanning) {
                        "Scanning active (advertising unavailable: code $errorCode)"
                    } else {
                        "Advertising failed (platform error $errorCode)"
                    }
                    Log.e(TAG, "Advertising failed: $errorCode")
                    publishStatusLocked()
                }
            }
        }
        advertiseCallback = callback
        advertisePending = true
        runCatching { advertiser.startAdvertising(settings, data, callback) }.onFailure { err ->
            advertisePending = false
            advertiseCallback = null
            Log.e(TAG, "Failed to start BLE advertising: ${err.message}")
            publishStatusLocked()
        }
    }

    private fun startScanningLocked(bluetoothAdapter: BluetoothAdapter, caps: BleCapabilities = capabilities()) {
        if (scanning || scanRestartPending) return

        val scanner = bluetoothAdapter.bluetoothLeScanner
        if (scanner == null) {
            reason = "BLE scanning is not available (Bluetooth off?)"
            publishStatusLocked()
            return
        }

        // Filter by service UUID so hardware-offloaded scanning wakes only for AFTERNET advertisements.
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(UUID_SERVICE)).build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
            .build()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                synchronized(lock) {
                    if (scanCallback !== this) return
                    scanFailureRetries = 0
                    onDiscoveredLocked(result.device, result.rssi)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                synchronized(lock) {
                    if (scanCallback !== this) return
                    if (BleRadioLifecyclePolicy.isBenignAlreadyStartedScanError(errorCode)) {
                        scanning = true
                        scanFailureRetries = 0
                        publishStatusLocked()
                        return
                    }
                    scanning = false
                    scanCallback = null
                    val retryDelay = BleRadioLifecyclePolicy.nextScanRetryDelayMs(scanFailureRetries)
                    if (wantedRunning && adapter != null && retryDelay != null && !scanRestartPending) {
                        scanFailureRetries += 1
                        scanRestartPending = true
                        reason = BleRadioLifecyclePolicy.scanRetryStatusMessage(errorCode, retryDelay)
                        Log.w(
                            TAG,
                            "Scan registration failed: platform error $errorCode; retrying in ${retryDelay}ms " +
                                "(attempt $scanFailureRetries/${BleRadioLifecyclePolicy.MAX_SCAN_RETRIES})",
                        )
                        publishStatusLocked()
                        val gen = radioGeneration
                        handler.postDelayed({
                            synchronized(lock) {
                                if (gen != radioGeneration) return@synchronized
                                scanRestartPending = false
                                val currentAdapter = adapter
                                if (wantedRunning && currentAdapter != null && !scanning) {
                                    startScanningLocked(currentAdapter)
                                }
                            }
                        }, retryDelay)
                    } else {
                        Log.e(TAG, "Scan registration failed: platform error $errorCode (retries exhausted)")
                        reason = BleRadioLifecyclePolicy.scanExhaustedStatusMessage(errorCode)
                        publishStatusLocked()
                    }
                }
            }
        }
        scanCallback = callback
        scanFilters = listOf(filter)
        scanSettingsConfig = settings
        lastScanActivityMs = clock()
        runCatching { scanner.startScan(scanFilters, settings, callback) }.onSuccess {
            scanning = true
            if (!caps.canAdvertise || server == null) {
                reason = "Scanning active (central-only mode)"
            } else if (advertising || advertisePending) {
                reason = null
            }
            Log.i(TAG, "Scanner initialized (balanced mode): filtering on AFTERNET service UUID")
            publishStatusLocked()
        }.onFailure { err ->
            scanning = false
            scanCallback = null
            reason = "BLE scan start failed: ${err.message}"
            Log.e(TAG, "Failed to start BLE scan: ${err.message}")
            publishStatusLocked()
        }
    }

    private fun onDiscoveredLocked(device: BluetoothDevice, rssi: Int) {
        val address = device.address
        val now = clock()
        lastScanActivityMs = now
        lastRssiByAddress[address] = rssi
        recentDevicesByAddress[address] = device to now
        val lastSeen = lastSeenLogMs[address]
        if (lastSeen == null || now - lastSeen >= SEEN_LOG_INTERVAL_MS) {
            lastSeenLogMs[address] = now
            Log.i(TAG, "AFTERNET advertisement seen: $address rssi=$rssi")
        }
        val matching = linkById.values.filter { it.address == address }
        if (matching.isNotEmpty()) {
            var changed = false
            for (existing in matching) {
                val prev = existing.lastRssi
                existing.lastRssi = rssi
                if (prev == null || kotlin.math.abs(rssi - prev) >= RSSI_PUBLISH_DELTA_DBM) {
                    changed = true
                }
            }
            if (changed) publishLinksLocked()
            return
        }
        attemptConnectLocked(device, rssi, now)
    }

    private fun attemptConnectLocked(device: BluetoothDevice, rssi: Int, now: Long) {
        if (!outgoingEnabled()) return
        val address = device.address
        if (linkById.values.any { it.address == address }) return
        if (linkById.values.count { it.outgoing } >= MAX_OUTGOING_LINKS) {
            Log.i(TAG, "Not connecting to $address: outgoing link limit reached")
            return
        }

        // Bounded attempts: per-address cooldown plus exponential backoff after duplicates and failed handshakes.
        if (!outgoingPolicy.allowAttempt(address, now)) return
        outgoingPolicy.recordAttempt(address, now)

        val link = Link(linkId = "out:$address", address = address, outgoing = true).apply {
            lastRssi = rssi
        }
        linkById[link.linkId] = link
        BriefWakeLock.pulse(context, "afternet:ble_transfer", 8_000L)
        Log.i(TAG, "GATT client initialized: connecting to advertising peer (rssi=$rssi)")
        link.gatt = device.connectGatt(context, false, clientCallback(link), BluetoothDevice.TRANSPORT_LE)
        scheduleHandshakeTimeout(link)
        publishLinksLocked()
    }

    private fun tryReconnectRecentPeersLocked(now: Long) {
        if (!wantedRunning || !outgoingEnabled()) return
        if (linkById.values.any { it.state == LinkState.ESTABLISHED }) return
        recentDevicesByAddress.entries.removeAll { now - it.value.second > RECENT_PEER_CACHE_MS }
        for ((address, entry) in recentDevicesByAddress.entries.sortedByDescending { it.value.second }) {
            if (linkById.values.any { it.address == address }) continue
            val rssi = lastRssiByAddress[address] ?: -70
            attemptConnectLocked(entry.first, rssi, now)
        }
    }

    // ---- GATT server (peripheral role) -----------------------------------------------------------

    private val serverCallback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            synchronized(lock) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    reason = "GATT service registration failed (platform error $status)"
                    Log.e(TAG, "GATT service registration failed: $status")
                    publishStatusLocked()
                    return
                }
                Log.i(TAG, "GATT server initialized: AFTERNET service registered")
                startAdvertisingAndScanningLocked()
            }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            synchronized(lock) {
                val id = "in:${device.address}"
                Log.i(TAG, "GATT server peer $id: ${stateName(newState)} reason=${gattStatusName(status)}")
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        if (linkById.containsKey(id)) return
                        // One link per remote address. A second connection from the same device (for example
                        // when both phones connect at once) is left alone: cancelling it here may also drop the
                        // physical connection that the existing link uses.
                        if (linkById.values.any { it.address == device.address }) {
                            Log.w(TAG, "Duplicate incoming connection from ${device.address} ignored; a link already exists")
                            return
                        }
                        val link = Link(linkId = id, address = device.address, outgoing = false).apply {
                            lastRssi = lastRssiByAddress[device.address]
                        }
                        link.device = device
                        link.connectedAtMs = clock()
                        link.state = LinkState.CONNECTED
                        linkById[id] = link
                        BriefWakeLock.pulse(context, "afternet:ble_transfer", 8_000L)
                        scheduleHandshakeTimeout(link)
                        publishLinksLocked()
                    }
                    BluetoothProfile.STATE_DISCONNECTED -> linkById[id]?.let {
                        closeLinkLocked(it, closeGatt = false, reason = "peer disconnected (server, ${gattStatusName(status)})")
                    }
                }
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            synchronized(lock) {
                linkById["in:${device.address}"]?.let { link ->
                    link.mtu = mtu
                    Log.i(TAG, "GATT server ${link.linkId}: MTU changed to $mtu")
                }
            }
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (characteristic.uuid != UUID_DEVICE_INFO) {
                server?.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null)
                return
            }
            val value = Envelope.seal(helloBodyBytes())
            val slice = if (offset >= value.size) ByteArray(0) else value.copyOfRange(offset, value.size)
            server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            val accepted = synchronized(lock) {
                val link = linkById["in:${device.address}"]
                if (link == null || value == null || preparedWrite) {
                    false
                } else {
                    handleInboundFragmentLocked(link, characteristic.uuid, value)
                    true
                }
            }
            if (responseNeeded) {
                val status = if (accepted) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE
                server?.sendResponse(device, requestId, status, 0, null)
            }
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            synchronized(lock) {
                val link = linkById["in:${device.address}"]
                val enables = value?.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == true
                val disables = value?.contentEquals(BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE) == true
                val characteristic = descriptor.characteristic.uuid
                Log.i(
                    TAG,
                    "CCC write from in:${device.address} on $characteristic enables=$enables disables=$disables " +
                        "link=${link?.linkId ?: "none"}",
                )
                if (link != null && descriptor.uuid == UUID_CCC && (enables || disables)) {
                    when (characteristic) {
                        UUID_TX -> link.subscribedTx = enables
                        UUID_CONTROL -> link.subscribedControl = enables
                    }
                    if (enables && characteristic == UUID_CONTROL && link.state != LinkState.DISCONNECTED &&
                        link.state != LinkState.CLOSING
                    ) {
                        // The central subscribed to CONTROL, so this device can send its HELLO now.
                        Log.i(TAG, "Peer ${link.linkId} subscribed to CONTROL notifications")
                        if (link.state == LinkState.CONNECTED) link.state = LinkState.HANDSHAKING
                        publishLinksLocked()
                        sendHelloLocked(link)
                    }
                }
            }
            if (responseNeeded) {
                server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, null)
            }
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            synchronized(lock) {
                Log.i(TAG, "Notification callback in:${device.address} status=$status")
                linkById["in:${device.address}"]?.queue?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }
        }
    }

    // ---- GATT client (central role) --------------------------------------------------------------

    private fun clientCallback(link: Link) = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            synchronized(lock) {
                Log.i(
                    TAG,
                    "GATT client ${link.linkId}: ${stateName(newState)} reason=${gattStatusName(status)}",
                )
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        link.connectedAtMs = clock()
                        link.state = LinkState.CONNECTED
                        publishLinksLocked()
                        startMtuNegotiationLocked(link, gatt)
                    }
                    BluetoothProfile.STATE_DISCONNECTED -> closeLinkLocked(
                        link,
                        closeGatt = true,
                        reason = "peer disconnected (client, ${gattStatusName(status)})",
                    )
                }
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            synchronized(lock) {
                Log.i(TAG, "GATT client ${link.linkId}: MTU callback mtu=$mtu status=$status pending=${link.mtuPending}")
                // A late callback still updates the size used for later transfers.
                if (status == BluetoothGatt.GATT_SUCCESS) link.mtu = mtu
                if (link.mtuPending) {
                    link.mtuPending = false
                    link.queue.complete(status == BluetoothGatt.GATT_SUCCESS)
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            synchronized(lock) {
                val service = gatt.getService(UUID_SERVICE)
                val tx = service?.getCharacteristic(UUID_TX)
                val control = service?.getCharacteristic(UUID_CONTROL)
                val rx = service?.getCharacteristic(UUID_RX)
                Log.i(
                    TAG,
                    "GATT client ${link.linkId}: services discovered status=$status " +
                        "afternetService=${service != null} tx=${tx != null} control=${control != null} rx=${rx != null}",
                )
                if (status != BluetoothGatt.GATT_SUCCESS || tx == null || control == null || rx == null) {
                    // Not an AFTERNET peer, or discovery failed.
                    closeLinkLocked(link, closeGatt = true, reason = "service discovery failed or not an AFTERNET peer")
                    return
                }
                link.state = LinkState.HANDSHAKING
                publishLinksLocked()
                enableNotificationsLocked(link, gatt, tx)
                enableNotificationsLocked(link, gatt, control)
                sendHelloLocked(link)
            }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            synchronized(lock) {
                Log.i(TAG, "GATT client ${link.linkId}: CCC write on ${descriptor.characteristic.uuid} status=$status")
                link.queue.complete(status == BluetoothGatt.GATT_SUCCESS)
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            synchronized(lock) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    Log.w(TAG, "GATT client ${link.linkId}: write to ${characteristic.uuid} failed status=$status")
                } else {
                    Log.i(TAG, "GATT client ${link.linkId}: write callback ok on ${characteristic.uuid}")
                }
                link.queue.complete(status == BluetoothGatt.GATT_SUCCESS)
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            synchronized(lock) {
                Log.i(
                    TAG,
                    "Notification from peer on ${link.linkId}: characteristic=${characteristic.uuid} " +
                        "bytes=${value.size}",
                )
                handleInboundFragmentLocked(link, characteristic.uuid, value)
            }
        }

        // Legacy pre-API-33 callback retained for Android 8–12 devices.
        @Deprecated("Deprecated in Android 13 (API 33)")
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            val data = characteristic.value
            synchronized(lock) {
                // Logged before any filtering, so a missing notification can be told apart from a rejected one.
                Log.i(
                    TAG,
                    "Notification from peer on ${link.linkId}: characteristic=${characteristic.uuid} " +
                        "bytes=${data?.size ?: -1}",
                )
                if (data == null) return
                handleInboundFragmentLocked(link, characteristic.uuid, data)
            }
        }
    }

    /**
     * MTU negotiation is an optimization, not a connection prerequisite. If the callback does not arrive,
     * service discovery continues with the default ATT MTU of 23. A late callback still updates [Link.mtu].
     */
    private fun startMtuNegotiationLocked(link: Link, gatt: BluetoothGatt) {
        link.queue.enqueue(
            timeoutMs = MTU_WAIT_MS,
            onTimeout = {
                Log.w(
                    TAG,
                    "GATT client ${link.linkId}: no MTU callback within $MTU_WAIT_MS ms; continuing with ATT MTU ${link.mtu}",
                )
                link.mtuPending = false
                link.queue.complete(false)
            },
            start = {
                if (skipMtuRequest()) {
                    // Experiment: pretend the callback is coming, so the timeout path runs.
                    Log.i(TAG, "GATT client ${link.linkId}: EXPERIMENT requestMtu skipped; waiting for a callback that will not come")
                    link.mtuPending = true
                    true
                } else {
                    val requested = gatt.requestMtu(REQUESTED_MTU)
                    Log.i(TAG, "GATT client ${link.linkId}: requestMtu($REQUESTED_MTU) returned $requested")
                    link.mtuPending = requested
                    requested
                }
            },
            onDone = { ok ->
                Log.i(TAG, "GATT client ${link.linkId}: MTU step done ok=$ok mtu=${link.mtu}; discovering services")
                gatt.discoverServices()
            },
        )
    }

    private fun enableNotificationsLocked(link: Link, gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        link.queue.enqueue(
            timeoutMs = WRITE_TIMEOUT_MS,
            onTimeout = {
                Log.w(TAG, "GATT client ${link.linkId}: CCC write timed out; closing link")
                closeLinkLocked(link, closeGatt = true, reason = "CCC write timed out")
            },
            start = {
                gatt.setCharacteristicNotification(characteristic, true) && writeConfigDescriptor(gatt, characteristic)
            },
            onDone = { ok ->
                if (!ok) closeLinkLocked(link, closeGatt = true, reason = "CCC write failed")
            },
        )
    }

    // ---- HELLO handshake and inbound data --------------------------------------------------------

    private fun sendHelloLocked(link: Link) {
        if (link.helloSent) return
        link.helloSent = true
        Log.i(TAG, "Sending HELLO on ${link.linkId}")
        enqueueLocked(link, FrameKind.HELLO, helloBodyBytes(link.localNonce)) { ok ->
            Log.i(TAG, "HELLO send on ${link.linkId} finished ok=$ok")
            if (!ok) synchronized(lock) { closeLinkLocked(link, reason = "HELLO write failed") }
        }
    }

    private fun helloBodyBytes(linkNonce: String? = null): ByteArray {
        val caps = capabilities()
        val hello = HelloBody(
            protocolVersions = AfternetProtocol.SUPPORTED_VERSIONS,
            deviceId = localDeviceId,
            roles = Roles(
                scan = caps.canScan,
                advertise = advertising,
                gattClient = caps.canGattClient,
                gattServer = server != null,
            ),
            backgroundRelay = BACKGROUND_RELAY_NONE,
            linkNonce = linkNonce,
            heartbeat = true,
        )
        return WireCodec.encode(HelloBody.serializer(), hello)
    }

    /** Only these kinds may arrive on each characteristic. Anything else is dropped. */
    private fun allowedOn(characteristic: UUID, kind: FrameKind): Boolean = when (characteristic) {
        UUID_RX, UUID_TX -> kind == FrameKind.MESSAGE
        UUID_CONTROL -> kind != FrameKind.MESSAGE
        else -> false
    }

    private fun handleInboundFragmentLocked(link: Link, characteristic: UUID, bytes: ByteArray) {
        link.lastActivityMs = clock()
        BriefWakeLock.pulse(context, "afternet:ble_transfer", 8_000L)
        val frame = try {
            Frame.decode(bytes)
        } catch (e: ProtocolException) {
            Log.w(TAG, "Malformed frame from ${link.linkId}: ${e.message}")
            return
        }
        if (!allowedOn(characteristic, frame.kind)) {
            Log.w(TAG, "Frame kind ${frame.kind} not allowed on $characteristic")
            return
        }
        val envelope = link.reassembler.accept(frame) ?: return
        val body = try {
            Envelope.open(envelope)
        } catch (e: ProtocolException) {
            Log.w(TAG, "Dropped envelope from ${link.linkId}: ${e.message}")
            return
        }
        Log.i(TAG, "Received ${frame.kind} (${body.size} bytes) on ${link.linkId}")
        onBodyLocked(link, frame.kind, body)
    }

    private fun onBodyLocked(link: Link, kind: FrameKind, body: ByteArray) {
        if (kind == FrameKind.HELLO) {
            handleHelloLocked(link, body)
            return
        }
        if (kind == FrameKind.PING || kind == FrameKind.PONG) {
            handleLivenessLocked(link, kind, body)
            return
        }
        val peerId = link.remoteDeviceId
        if (link.state != LinkState.ESTABLISHED || peerId == null) {
            Log.w(TAG, "Ignoring $kind before handshake on ${link.linkId}")
            return
        }
        _inbound.tryEmit(InboundBody(peerId, kind, body))
    }

    private fun handleHelloLocked(link: Link, body: ByteArray) {
        if (link.state == LinkState.ESTABLISHED) return // one HELLO per link
        val hello = try {
            WireCodec.decode(HelloBody.serializer(), body)
        } catch (e: ProtocolException) {
            Log.w(TAG, "Invalid HELLO on ${link.linkId}: ${e.message}")
            closeLinkLocked(link)
            return
        }
        val version = Negotiation.selectVersion(AfternetProtocol.SUPPORTED_VERSIONS, hello.protocolVersions)
        if (version == null) {
            Log.w(TAG, "No shared protocol version with ${link.linkId}")
            closeLinkLocked(link)
            return
        }
        if (!MessagePolicy.isValidUuid(hello.deviceId)) {
            Log.w(TAG, "HELLO with invalid deviceId on ${link.linkId}")
            closeLinkLocked(link, reason = "HELLO with invalid device ID")
            return
        }
        if (hello.deviceId == localDeviceId) {
            closeLinkLocked(link, reason = "connected to this device through another address")
            return
        }

        link.remoteDeviceId = hello.deviceId
        link.remoteVersion = version
        link.remoteNonce = hello.linkNonce?.takeIf { isNonce(it) }
        link.sessionId = link.remoteNonce?.let { sessionIdFor(link.localNonce, it) }
        link.remoteHeartbeat = hello.heartbeat
        link.remoteIsGateway = hello.gateway

        // Identity is the AFTERNET device ID from HELLO, not the Bluetooth address. Addresses rotate, so two links
        // to one device can have different addresses. Keep one: the link opened by the lower device ID on both sides.
        val duplicate = linkById.values.firstOrNull {
            it !== link && it.state == LinkState.ESTABLISHED && it.remoteDeviceId == hello.deviceId
        }
        if (duplicate != null) {
            val preferredInitiator = minOf(localDeviceId, hello.deviceId)
            val newInitiator = if (link.outgoing) localDeviceId else hello.deviceId
            val oldInitiator = if (duplicate.outgoing) localDeviceId else hello.deviceId
            val keepNew = newInitiator != oldInitiator && newInitiator == preferredInitiator
            if (keepNew) {
                Log.w(TAG, "Duplicate link to ${hello.deviceId.take(8)}: keeping ${link.linkId}, closing ${duplicate.linkId}")
                closeLinkLocked(duplicate, reason = "duplicate link to the same device; replaced")
            } else {
                Log.w(TAG, "Duplicate link to ${hello.deviceId.take(8)}: keeping ${duplicate.linkId}, closing ${link.linkId}")
                closeLinkLocked(link, reason = "duplicate link to the same device; not preferred")
                return
            }
        }

        link.state = LinkState.ESTABLISHED
        link.establishedAtMs = clock()
        if (link.outgoing) outgoingPolicy.onEstablished()
        Log.i(
            TAG,
            "Link ESTABLISHED: ${link.linkId}, protocol v$version, peer ${hello.deviceId.take(8)}, " +
                "session=${link.sessionId ?: "none"}, heartbeat=${link.remoteHeartbeat}",
        )
        publishLinksLocked()
    }

    // ---- Heartbeat (application-level liveness) --------------------------------------------------

    private var heartbeatTickScheduled = false

    /**
     * Scanner watchdog. On one test device the scanner stopped delivering results for about 17 minutes while the
     * advertiser on another phone was clearly on air. The cause is not known. If no scan result of any kind arrives
     * for SCAN_SILENCE_RESTART_MS, the scan is stopped and started again. This is a mitigation, not a root-cause fix.
     */
    private fun scanWatchdogLocked(now: Long) {
        if (!scanning || scanRestartPending) return
        val callback = scanCallback ?: return
        val silentMs = now - lastScanActivityMs
        if (silentMs < SCAN_SILENCE_RESTART_MS) return
        val scanner = adapter?.bluetoothLeScanner ?: return
        Log.w(TAG, "No scan results for ${silentMs / 1000} s: restarting the BLE scan after cooldown")
        runCatching { scanner.stopScan(callback) }
        scanning = false
        scanCallback = null
        scanRestartPending = true
        lastScanActivityMs = now
        val gen = radioGeneration
        handler.postDelayed({
            synchronized(lock) {
                if (gen != radioGeneration) return@synchronized
                scanRestartPending = false
                val currentAdapter = adapter
                if (wantedRunning && currentAdapter != null && !scanning) {
                    startScanningLocked(currentAdapter)
                }
            }
        }, BleRadioLifecyclePolicy.SCAN_RESTART_COOLDOWN_MS)
    }

    private fun scheduleHeartbeatTick() {
        if (heartbeatTickScheduled) return
        heartbeatTickScheduled = true
        handler.postDelayed({
            synchronized(lock) {
                if (server != null || scanning || scanRestartPending || (wantedRunning && adapter != null)) {
                    heartbeatTickLocked()
                    heartbeatTickScheduled = false
                    scheduleHeartbeatTick()
                } else {
                    heartbeatTickScheduled = false
                }
            }
        }, HEARTBEAT_TICK_MS)
    }

    /**
     * Runs every few seconds. For each ESTABLISHED link that negotiated the heartbeat:
     * - send a PING after HEARTBEAT_IDLE_MS without activity;
     * - count a missed probe when no PONG arrives within HEARTBEAT_PONG_TIMEOUT_MS;
     * - after HEARTBEAT_MISSES_TO_STALE missed probes, mark the link SUSPECTED_STALE and close its GATT handle.
     */
    private fun heartbeatTickLocked() {
        val now = clock()
        scanWatchdogLocked(now)
        tryReconnectRecentPeersLocked(now)
        for (link in linkById.values.toList()) {
            if (link.state != LinkState.ESTABLISHED || !link.remoteHeartbeat) continue
            val sentAt = link.pingSentAtMs
            if (sentAt != null) {
                if (now - sentAt < HEARTBEAT_PONG_TIMEOUT_MS) continue
                link.missedProbes += 1
                link.pingSentAtMs = null
                Log.w(
                    TAG,
                    "Heartbeat: no PONG from ${link.linkId} within $HEARTBEAT_PONG_TIMEOUT_MS ms " +
                        "(missed=${link.missedProbes} of $HEARTBEAT_MISSES_TO_STALE)",
                )
                if (link.missedProbes >= HEARTBEAT_MISSES_TO_STALE) {
                    link.state = LinkState.SUSPECTED_STALE
                    publishLinksLocked()
                    closeLinkLocked(
                        link,
                        closeGatt = true,
                        reason = "heartbeat: ${link.missedProbes} probes unanswered (suspected stale)",
                    )
                    continue
                }
                // The second probe goes out at once. Waiting for the idle timer here would stretch detection by 30 s.
                sendPingLocked(link)
                continue
            }
            if (link.pingSentAtMs == null && now - link.lastActivityMs >= HEARTBEAT_IDLE_MS) {
                sendPingLocked(link)
            }
        }
    }

    private fun sendPingLocked(link: Link) {
        val nonce = newNonce().take(16)
        link.pingNonce = nonce
        link.pingSentAtMs = clock()
        Log.i(TAG, "Heartbeat PING on ${link.linkId} nonce=$nonce")
        enqueueLocked(link, FrameKind.PING, WireCodec.encode(LivenessBody.serializer(), LivenessBody("PING", nonce))) { ok ->
            if (!ok) Log.w(TAG, "Heartbeat PING on ${link.linkId} could not be written")
        }
    }

    private fun handleLivenessLocked(link: Link, kind: FrameKind, body: ByteArray) {
        if (link.state != LinkState.ESTABLISHED) return
        val message = try {
            WireCodec.decode(LivenessBody.serializer(), body)
        } catch (e: ProtocolException) {
            Log.w(TAG, "Invalid $kind on ${link.linkId}: ${e.message}")
            return
        }
        when (kind) {
            FrameKind.PING -> {
                if (DevTransferFaults.suppressPong) {
                    Log.w(TAG, "DEV: PING ${message.nonce} on ${link.linkId} not answered (suppressPong)")
                    return
                }
                enqueueLocked(link, FrameKind.PONG, WireCodec.encode(LivenessBody.serializer(), LivenessBody("PONG", message.nonce))) { _ -> }
            }
            FrameKind.PONG -> {
                if (message.nonce != link.pingNonce) {
                    Log.w(TAG, "PONG with unexpected nonce on ${link.linkId}; ignored")
                    return
                }
                val rttMs = link.pingSentAtMs?.let { clock() - it }
                link.pingSentAtMs = null
                link.pingNonce = null
                link.missedProbes = 0
                publishLinksLocked()
                Log.i(TAG, "Heartbeat PONG from ${link.linkId} rtt=${rttMs ?: "?"} ms")
            }
            else -> Unit
        }
    }

    // ---- Sending ---------------------------------------------------------------------------------

    override suspend fun send(peerId: String, kind: FrameKind, body: ByteArray): Boolean {
        val finished = CompletableDeferred<Boolean>()
        synchronized(lock) {
            val link = linkById.values.firstOrNull {
                it.remoteDeviceId == peerId && it.state == LinkState.ESTABLISHED
            }
            if (link == null) {
                finished.complete(false)
            } else {
                enqueueLocked(link, kind, body) { ok -> finished.complete(ok) }
            }
        }
        return finished.await()
    }

    /** Splits [body] into frames and queues one GATT write or notification per frame. */
    private fun enqueueLocked(link: Link, kind: FrameKind, body: ByteArray, onComplete: (Boolean) -> Unit) {
        val envelope = try {
            Envelope.seal(body)
        } catch (e: ProtocolException) {
            Log.w(TAG, "Cannot seal $kind for ${link.linkId}: ${e.message}")
            onComplete(false)
            return
        }
        val effectiveMtu = minOf(attMtuOverride() ?: link.mtu, MAX_WRITE_ATT_MTU)
        val frames = try {
            Fragmenter.split(kind, link.nextTransferId(), envelope, effectiveMtu)
        } catch (e: ProtocolException) {
            Log.w(TAG, "Cannot frame $kind for ${link.linkId}: ${e.message}")
            onComplete(false)
            return
        }
        var remaining = frames.size
        var allOk = true
        Log.i(
            TAG,
            "Queued ${frames.size} frame(s) for $kind on ${link.linkId}: envelope=${envelope.size}B " +
                "negotiatedMtu=${link.mtu} frameMtu=$effectiveMtu",
        )
        for ((index, frame) in frames.withIndex()) {
            val bytes = frame.encode()
            link.queue.enqueue(
                timeoutMs = WRITE_TIMEOUT_MS,
                onTimeout = {
                    Log.w(TAG, "Frame ${index + 1}/${frames.size} $kind on ${link.linkId}: no callback; closing link")
                    closeLinkLocked(link, closeGatt = true)
                },
                start = {
                    val started = startWriteLocked(link, kind, bytes)
                    Log.i(TAG, "Frame ${index + 1}/${frames.size} $kind on ${link.linkId}: bytes=${bytes.size} started=$started")
                    started
                },
                onDone = { ok ->
                    synchronized(lock) {
                        if (ok) link.lastActivityMs = clock()
                        if (!ok) allOk = false
                        remaining -= 1
                        if (remaining == 0) {
                            onComplete(allOk)
                            return@synchronized
                        }
                        // Developer fault: cut the link after a chosen fragment. Closing fails the queued fragments
                        // after this one, which completes the transfer with allOk=false exactly once (above).
                        if (ok && kind == FrameKind.MESSAGE && link.outgoing &&
                            DevTransferFaults.takeDisconnectAfter(index + 1, frames.size)
                        ) {
                            Log.w(TAG, "DEV: cutting ${link.linkId} after fragment ${index + 1} of ${frames.size} (injected)")
                            closeLinkLocked(
                                link,
                                closeGatt = true,
                                reason = "dev fault: cut after fragment ${index + 1} of ${frames.size}",
                            )
                        }
                    }
                },
            )
        }
    }

    private fun startWriteLocked(link: Link, kind: FrameKind, bytes: ByteArray): Boolean {
        // Outgoing links write to the peer's characteristics. Incoming links notify the central.
        val target = when (kind) {
            FrameKind.MESSAGE -> if (link.outgoing) UUID_RX else UUID_TX
            FrameKind.HELLO, FrameKind.ACK_NACK, FrameKind.INVENTORY, FrameKind.PING, FrameKind.PONG -> UUID_CONTROL
        }
        return if (link.outgoing) {
            val gatt = link.gatt ?: return false
            val characteristic = gatt.getService(UUID_SERVICE)?.getCharacteristic(target) ?: return false
            writeCharacteristic(gatt, characteristic, bytes)
        } else {
            val opened = server ?: return false
            val device = link.device ?: return false
            val characteristic = gattService?.getCharacteristic(target) ?: return false
            val subscribed = if (target == UUID_TX) link.subscribedTx else link.subscribedControl
            if (!subscribed) {
                // Notifying a central that has not subscribed is not a delivery. Fail the write instead of guessing.
                Log.w(TAG, "Notify $target on ${link.linkId} refused locally: the central has not enabled notifications")
                return false
            }
            notifyCharacteristic(opened, device, characteristic, bytes)
        }
    }

    private fun writeCharacteristic(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, bytes: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(
                characteristic,
                bytes,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
            ) == BluetoothStatusCodes.SUCCESS
        } else {
            writeCharacteristicLegacy(gatt, characteristic, bytes)
        }

    @Suppress("DEPRECATION")
    private fun writeCharacteristicLegacy(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        bytes: ByteArray,
    ): Boolean {
        characteristic.value = bytes
        characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        return gatt.writeCharacteristic(characteristic)
    }

    private fun notifyCharacteristic(
        opened: BluetoothGattServer,
        device: BluetoothDevice,
        characteristic: BluetoothGattCharacteristic,
        bytes: ByteArray,
    ): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        opened.notifyCharacteristicChanged(device, characteristic, false, bytes) == BluetoothStatusCodes.SUCCESS
    } else {
        notifyCharacteristicLegacy(opened, device, characteristic, bytes)
    }

    @Suppress("DEPRECATION")
    private fun notifyCharacteristicLegacy(
        opened: BluetoothGattServer,
        device: BluetoothDevice,
        characteristic: BluetoothGattCharacteristic,
        bytes: ByteArray,
    ): Boolean {
        characteristic.value = bytes
        return opened.notifyCharacteristicChanged(device, characteristic, false)
    }

    private fun writeConfigDescriptor(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic): Boolean {
        val descriptor = characteristic.getDescriptor(UUID_CCC) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
        } else {
            writeConfigDescriptorLegacy(gatt, descriptor)
        }
    }

    @Suppress("DEPRECATION")
    private fun writeConfigDescriptorLegacy(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor): Boolean {
        descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return gatt.writeDescriptor(descriptor)
    }

    // ---- Link bookkeeping ------------------------------------------------------------------------

    /** Readable names for the GATT connection states and status codes that appear in logcat. */
    private fun stateName(newState: Int): String = when (newState) {
        BluetoothProfile.STATE_CONNECTED -> "connected"
        BluetoothProfile.STATE_DISCONNECTED -> "disconnected"
        BluetoothProfile.STATE_CONNECTING -> "connecting"
        BluetoothProfile.STATE_DISCONNECTING -> "disconnecting"
        else -> "state$newState"
    }

    private fun gattStatusName(status: Int): String = when (status) {
        BluetoothGatt.GATT_SUCCESS -> "0 SUCCESS"
        8 -> "8 CONNECTION_TIMEOUT"
        19 -> "19 REMOTE_TERMINATED"
        22 -> "22 LOCAL_TERMINATED"
        133 -> "133 GATT_ERROR"
        else -> "$status"
    }

    /** 16 random bytes as 32 lowercase hex characters. */
    private fun newNonce(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun isNonce(value: String): Boolean = NONCE_PATTERN.matches(value)

    /** SHA-256 over the two nonces in sorted order, first 6 bytes as 12 hex characters. Same result on both ends. */
    private fun sessionIdFor(localNonce: String, remoteNonce: String): String {
        val (first, second) = listOf(localNonce, remoteNonce).sorted()
        val digest = Envelope.digest("$first|$second".toByteArray(Charsets.UTF_8))
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }

    private fun scheduleHandshakeTimeout(link: Link) {
        handler.postDelayed({
            synchronized(lock) {
                if (linkById[link.linkId] === link && link.state != LinkState.ESTABLISHED) {
                    Log.w(TAG, "Handshake timed out on ${link.linkId}")
                    closeLinkLocked(link, reason = "handshake timed out after ${HANDSHAKE_TIMEOUT_MS / 1000} s")
                }
            }
        }, HANDSHAKE_TIMEOUT_MS)
    }

    /**
     * The one place a link leaves the active set. Every path (GATT disconnect, timeout, heartbeat, explicit stop,
     * duplicate resolution) comes through here, so the displayed state always matches what was cleaned up.
     * The link is removed from [linkById] first, so its callbacks become no-ops.
     */
    private fun closeLinkLocked(link: Link, closeGatt: Boolean = true, reason: String = "closed") {
        if (linkById[link.linkId] !== link) return
        linkById.remove(link.linkId)
        // An outgoing attempt that closed before ESTABLISHED counts as a failure: duplicate, timeout, or bad peer.
        // Closures caused by this device stopping its transport do not penalise the next attempt.
        val stoppedByUs = reason == "transport stopped" || reason == "Bluetooth turned off"
        if (link.outgoing && link.state != LinkState.ESTABLISHED && !stoppedByUs) {
            outgoingPolicy.onFailure(clock())
        }
        link.closeReason = reason
        link.state = LinkState.CLOSING
        Log.i(TAG, "Closing ${link.linkId} state=${link.state} closeGatt=$closeGatt reason=\"$reason\"")
        link.queue.failAll()
        if (link.outgoing) {
            link.gatt?.let { gatt ->
                if (closeGatt) {
                    gatt.disconnect()
                    gatt.close()
                }
            }
        } else {
            link.device?.let { device -> server?.cancelConnection(device) }
        }
        link.closedAtMs = clock()
        link.state = LinkState.DISCONNECTED
        recentClosed.addLast(link.snapshot())
        while (recentClosed.size > RECENT_CLOSED_LIMIT) recentClosed.removeFirst()
        publishLinksLocked()
    }

    private fun publishStatusLocked() {
        _status.value = TransportStatus(
            available = server != null || scanning,
            advertising = advertising,
            scanning = scanning,
            reason = reason,
            bluetoothEnabled = capabilities().bluetoothEnabled,
        )
    }

    /** Active links first, then the most recent closed ones (state DISCONNECTED, with reason and time). */
    private fun publishLinksLocked() {
        _links.value = linkById.values.map { it.snapshot() } + recentClosed.toList()
    }
}
