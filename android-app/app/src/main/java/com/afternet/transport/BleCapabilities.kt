package com.afternet.transport

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Capabilities measured on this device at runtime. Nothing here is inferred from the manufacturer or model.
 * Each flag comes from a platform query and may change when Bluetooth is toggled or permissions change.
 */
data class BleCapabilities(
    val hasBleFeature: Boolean,
    val adapterPresent: Boolean,
    val bluetoothEnabled: Boolean,
    val canScan: Boolean,
    val canAdvertise: Boolean,
    val canGattServer: Boolean,
    val canGattClient: Boolean,
    val missingPermissions: List<String>,
) {
    val permissionsGranted: Boolean get() = missingPermissions.isEmpty()

    /** True when the native BLE transport can start on this device right now. */
    val transportUsable: Boolean
        get() = unavailableReason() == null

    /** The first blocking reason, or null when the BLE transport can start. */
    fun unavailableReason(): String? = when {
        !hasBleFeature -> "This device does not report Bluetooth LE hardware"
        !adapterPresent -> "No Bluetooth adapter found"
        !bluetoothEnabled -> "Bluetooth is turned off"
        !permissionsGranted -> "Bluetooth permissions are not granted"
        !canGattServer && !canGattClient -> "GATT roles are not available"
        else -> null
    }
}

object BleCapabilityDetector {
    /** Permissions needed for scanning, advertising and GATT on this Android version. */
    fun requiredPermissions(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT,
            )
        } else {
            // Before Android 12, BLE scans need location permission. Install-time Bluetooth permissions are declared in the manifest.
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun detect(context: Context): BleCapabilities {
        val packageManager = context.packageManager
        val hasFeature = packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        val enabled = adapter?.isEnabled() == true
        val missing = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        val permissionsOk = missing.isEmpty()

        return BleCapabilities(
            hasBleFeature = hasFeature,
            adapterPresent = adapter != null,
            bluetoothEnabled = enabled,
            canScan = hasFeature && enabled && permissionsOk,
            canAdvertise = hasFeature && adapter?.isMultipleAdvertisementSupported() == true,
            // openGattServer() can still return null at runtime. The transport checks that when it starts.
            canGattServer = hasFeature && adapter != null,
            canGattClient = hasFeature && adapter != null,
            missingPermissions = missing,
        )
    }
}
