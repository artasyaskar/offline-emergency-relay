package com.afternet.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Receives BLE scan results from PendingIntent scanning.
 * This is a stub implementation; real scanning logic implemented in Phase 3/5.
 */
class BleScanResultReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "BleScanResultReceiver"
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        Log.d(TAG, "BLE scan result received")
        // Real implementation: check for AFTERNET service UUID, wake RelayService
    }
}
