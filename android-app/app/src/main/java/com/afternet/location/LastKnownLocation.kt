package com.afternet.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.afternet.protocol.Location

/**
 * Reads the last known fix from the platform. Used only when the user turned on location for a report.
 * It does not start GPS and does not wait for a new fix, so it can return null.
 */
object LastKnownLocation {
    val REQUIRED_PERMISSIONS: Array<String> = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )

    fun hasPermission(context: Context): Boolean =
        REQUIRED_PERMISSIONS.any {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

    @SuppressLint("MissingPermission") // Guarded by hasPermission().
    fun read(context: Context): Location? {
        if (!hasPermission(context)) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val candidates = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        val fix = candidates.asSequence()
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
            ?: return null
        return Location(
            lat = fix.latitude,
            lon = fix.longitude,
            accuracyM = if (fix.hasAccuracy()) fix.accuracy.toDouble() else null,
            capturedAtMs = fix.time.takeIf { it > 0L },
        )
    }
}
