package com.afternet.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.afternet.protocol.Location
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Reads location only when the user explicitly turns on location for a report.
 * Tries a short fresh platform fix when permitted, falling back seamlessly to cached last-known
 * coordinates without ever blocking SOS creation if hardware GPS is unavailable indoors.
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

    /**
     * Requests a fresh single-shot fix on Android 11+ (bounded by [timeoutMs]) and falls back cleanly
     * to [read] if GPS is disabled, indoor-blocked, or timed out.
     */
    @SuppressLint("MissingPermission")
    suspend fun readFreshOrLastKnown(context: Context, timeoutMs: Long = 3_500L): Location? {
        if (!hasPermission(context)) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val provider = when {
                runCatching { manager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false) ->
                    LocationManager.GPS_PROVIDER
                runCatching { manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false) ->
                    LocationManager.NETWORK_PROVIDER
                else -> null
            }
            if (provider != null) {
                val fresh = withTimeoutOrNull(timeoutMs) {
                    suspendCancellableCoroutine { cont ->
                        val signal = CancellationSignal()
                        cont.invokeOnCancellation { signal.cancel() }
                        runCatching {
                            manager.getCurrentLocation(
                                provider,
                                signal,
                                context.mainExecutor,
                            ) { loc ->
                                if (cont.isActive) {
                                    cont.resume(
                                        loc?.let {
                                            Location(
                                                lat = it.latitude,
                                                lon = it.longitude,
                                                accuracyM = if (it.hasAccuracy()) it.accuracy.toDouble() else null,
                                                capturedAtMs = it.time.takeIf { ts -> ts > 0L },
                                            )
                                        },
                                    )
                                }
                            }
                        }.onFailure {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                }
                if (fresh != null) return fresh
            }
        }
        return read(context)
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
