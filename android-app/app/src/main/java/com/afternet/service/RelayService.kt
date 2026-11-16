package com.afternet.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.afternet.R

/**
 * Foreground service for background BLE relay when app not in foreground.
 * This is a stub implementation; real relay logic implemented in Phase 5.
 */
class RelayService : Service() {
    private val NOTIFICATION_ID = 1
    private val CHANNEL_ID = "afternet_relay_channel"

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "AFTERNET Relay",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Emergency message relay service"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification() =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AFTERNET Relay")
            .setContentText("Relay mode active - ready to forward emergency messages")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
}
