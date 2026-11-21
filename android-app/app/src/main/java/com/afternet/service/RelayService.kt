package com.afternet.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.afternet.AfternetApplication
import com.afternet.transport.LinkState
import com.afternet.transport.TransportKind
import com.afternet.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Connected-device Foreground Service keeping AFTERNET BLE scanning/advertising alive while the
 * user switches apps, locked behind real runtime Bluetooth permission checks.
 *
 * Honesty note: Android OS and OEM battery savers may still restrict background BLE on some devices,
 * so UI banners always disclose OS power-management limits truthfully.
 */
class RelayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var observerStarted = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? AfternetApplication
        if (intent?.action == ACTION_STOP) {
            app?.transports?.stop()
            _isRunning.value = false
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        createNotificationChannel()
        val startedForeground = runCatching {
            val notif = buildNotification("Starting nearby BLE relay…")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notif)
            }
        }.onFailure { err ->
            Log.w(TAG, "Unable to enter foreground connectedDevice mode: ${err.message}")
        }.isSuccess

        if (!startedForeground) {
            _isRunning.value = false
            app?.transports?.start()
            stopSelf()
            return START_NOT_STICKY
        }

        _isRunning.value = true
        app?.transports?.start()

        if (app != null && !observerStarted) {
            observerStarted = true
            serviceScope.launch {
                val nm = getSystemService(NotificationManager::class.java)
                combine(
                    app.transports.statuses.getValue(TransportKind.BLE_GATT),
                    app.transports.linkStates.getValue(TransportKind.BLE_GATT),
                    app.reports.reports,
                ) { status, links, rows ->
                    val nowMs = System.currentTimeMillis()
                    val connected = links.count { it.state == LinkState.ESTABLISHED }
                    val activeQueued = rows.count { !it.cancelled && it.expiresAtMs > nowMs && it.hopsRemaining >= 1 }
                    when {
                        connected > 0 ->
                            "$connected peer${if (connected == 1) "" else "s"} connected · $activeQueued active report(s)"
                        status.available ->
                            "Scanning & visible to AFTERNET peers · $activeQueued active report(s)"
                        else ->
                            status.reason ?: "Relay waiting for Bluetooth permission or adapter"
                    }
                }.collect { text ->
                    runCatching { nm?.notify(NOTIFICATION_ID, buildNotification(text)) }
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        _isRunning.value = false
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "AFTERNET Nearby Relay",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Persistent status while scanning and relaying emergency SOS reports over BLE"
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RelayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AFTERNET Relay Active")
            .setContentText(statusText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusText))
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentIntent(openIntent)
            .addAction(0, "Pause Relay", pauseIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        private const val TAG = "AfternetRelayService"
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "afternet_relay_channel"
        const val ACTION_START = "com.afternet.service.ACTION_START_RELAY"
        const val ACTION_STOP = "com.afternet.service.ACTION_STOP_RELAY"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        /**
         * Attempts to start the foreground relay service safely across Android 8-15.
         * Never throws OS background/security exceptions; returns false when caller should keep transport in-process.
         */
        fun start(context: Context): Boolean = runCatching {
            val intent = Intent(context, RelayService::class.java).apply { action = ACTION_START }
            ContextCompat.startForegroundService(context, intent)
            true
        }.onFailure { err ->
            Log.w(TAG, "Foreground service start declined by OS: ${err.message}")
        }.getOrDefault(false)

        fun stop(context: Context) {
            runCatching {
                val intent = Intent(context, RelayService::class.java).apply { action = ACTION_STOP }
                context.startService(intent)
            }.onFailure {
                _isRunning.value = false
            }
        }
    }
}
