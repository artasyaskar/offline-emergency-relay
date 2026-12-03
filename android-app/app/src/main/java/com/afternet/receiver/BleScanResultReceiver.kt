package com.afternet.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.afternet.AfternetApplication
import com.afternet.service.RelayService
import com.afternet.util.BriefWakeLock

/**
 * Receives BLE scan triggers when woken by Android's hardware scan filter and ensures the
 * AFTERNET connected-device relay service is active when auto-relay is enabled.
 */
class BleScanResultReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "BleScanResultReceiver"
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        val app = context.applicationContext as? AfternetApplication ?: return
        if (!app.preferences.autoRelayEnabled.value) return
        Log.d(TAG, "BLE scan wake received; ensuring RelayService is running")
        BriefWakeLock.pulse(context, "afternet:ble_scan_wake", 6_000L)
        RelayService.start(context)
    }
}
