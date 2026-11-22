package com.afternet.util

import android.content.Context
import android.os.BatteryManager
import android.os.PowerManager

data class PowerHealthState(
    val batteryPercent: Int? = null,
    val isBatteryOptimizationExempt: Boolean = true,
)

data class PowerWarning(
    val title: String,
    val detail: String,
    val needsBatteryExemptionAction: Boolean,
)

object PowerHealth {

    /**
     * Reads genuine battery percentage and Android Doze/battery-saver exemption at runtime.
     * Never branches on manufacturer/model names and degrades safely on headless/JVM test environments.
     */
    fun read(context: Context): PowerHealthState {
        val batteryPct = runCatching {
            val bm = context.getSystemService(BatteryManager::class.java) ?: return@runCatching null
            val cap = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (cap in 0..100) cap else null
        }.getOrNull()

        val exempt = runCatching {
            val pm = context.getSystemService(PowerManager::class.java) ?: return@runCatching true
            pm.isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(true)

        return PowerHealthState(
            batteryPercent = batteryPct,
            isBatteryOptimizationExempt = exempt,
        )
    }

    /** Pure, honest classifier explaining OS power risks for opportunistic BLE relay. */
    fun classifyWarning(state: PowerHealthState): PowerWarning? = when {
        state.batteryPercent != null && state.batteryPercent <= 15 && !state.isBatteryOptimizationExempt -> PowerWarning(
            title = "Low battery (${state.batteryPercent}%) & battery optimization active",
            detail = "OS power savers may suspend Bluetooth scanning when your screen turns off. Local SOS creation remains unaffected.",
            needsBatteryExemptionAction = true,
        )
        state.batteryPercent != null && state.batteryPercent <= 15 -> PowerWarning(
            title = "Low battery (${state.batteryPercent}%)",
            detail = "Pause background discovery if you need to preserve charge until a responder or gateway is nearby.",
            needsBatteryExemptionAction = false,
        )
        !state.isBatteryOptimizationExempt -> PowerWarning(
            title = "Android battery optimization may pause background Bluetooth",
            detail = "Set AFTERNET to Unrestricted in Android battery settings so standby Bluetooth relays are not interrupted when locked.",
            needsBatteryExemptionAction = true,
        )
        else -> null
    }
}
