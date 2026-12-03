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
 * Queries fastest available enabled platform provider first (Fused / Network / GPS),
 * falling back seamlessly to cached last-known coordinates without ever blocking SOS creation.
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

    fun isLocationEnabled(context: Context): Boolean {
        val manager = context.getSystemService(LocationManager::class.java) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { manager.isLocationEnabled }.getOrDefault(false)
        } else {
            runCatching {
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }.getOrDefault(false)
        }
    }

    fun unavailableReason(context: Context): String =
        if (!isLocationEnabled(context)) {
            "Phone Location is turned off. Enable Location in Quick Settings, or continue without GPS."
        } else {
            "GPS satellites are not reachable indoors right now (offline). Type your landmark in Description — your SOS still saves and sends without GPS."
        }

    /**
     * Requests a fresh single-shot fix on Android 11+ (bounded by [timeoutMs]) across enabled
     * providers in fastest-first order, falling back cleanly to [read] if indoor-blocked or offline.
     */
    @SuppressLint("MissingPermission")
    suspend fun readFreshOrLastKnown(context: Context, timeoutMs: Long = 6_000L): Location? {
        if (!hasPermission(context)) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val providerAttempts = buildList {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    add(LocationManager.FUSED_PROVIDER to minOf(2_000L, timeoutMs))
                }
                add(LocationManager.NETWORK_PROVIDER to minOf(1_500L, timeoutMs))
                add(LocationManager.GPS_PROVIDER to maxOf(3_000L, timeoutMs / 2))
            }
            for ((provider, stepTimeoutMs) in providerAttempts) {
                val enabled = runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
                if (!enabled) continue
                val fresh = requestSingleShot(context, manager, provider, stepTimeoutMs)
                if (fresh != null) return fresh
            }
        }
        return read(context)
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestSingleShot(
        context: Context,
        manager: LocationManager,
        provider: String,
        timeoutMs: Long,
    ): Location? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return withTimeoutOrNull(timeoutMs) {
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
    }

    @SuppressLint("MissingPermission") // Guarded by hasPermission().
    fun read(context: Context): Location? {
        if (!hasPermission(context)) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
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
