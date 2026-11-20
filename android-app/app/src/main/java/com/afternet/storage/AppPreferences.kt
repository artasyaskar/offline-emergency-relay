package com.afternet.storage

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemePreference(val storedValue: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark"),
    ;

    companion object {
        fun fromStored(value: String?): ThemePreference =
            entries.firstOrNull { it.storedValue == value } ?: SYSTEM
    }
}

/**
 * Local user settings persisted in SharedPreferences (excluded from OS cloud backup).
 * Holds UI and retention preferences only — emergency records live exclusively in Room.
 */
class AppPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _onboardingCompleted = MutableStateFlow(prefs.getBoolean(KEY_ONBOARDING_DONE, false))
    val onboardingCompleted: StateFlow<Boolean> = _onboardingCompleted.asStateFlow()

    private val _themePreference = MutableStateFlow(ThemePreference.fromStored(prefs.getString(KEY_THEME, null)))
    val themePreference: StateFlow<ThemePreference> = _themePreference.asStateFlow()

    private val _retentionHours = MutableStateFlow(prefs.getInt(KEY_RETENTION_HOURS, DEFAULT_RETENTION_HOURS))
    val retentionHours: StateFlow<Int> = _retentionHours.asStateFlow()

    private val _gatewayUrl = MutableStateFlow(prefs.getString(KEY_GATEWAY_URL, "").orEmpty())
    val gatewayUrl: StateFlow<String> = _gatewayUrl.asStateFlow()

    fun setOnboardingCompleted(done: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, done).apply()
        _onboardingCompleted.value = done
    }

    fun setThemePreference(preference: ThemePreference) {
        prefs.edit().putString(KEY_THEME, preference.storedValue).apply()
        _themePreference.value = preference
    }

    fun setRetentionHours(hours: Int) {
        val clamped = hours.coerceIn(24, 72)
        prefs.edit().putInt(KEY_RETENTION_HOURS, clamped).apply()
        _retentionHours.value = clamped
    }

    fun setGatewayUrl(url: String) {
        val cleaned = url.trim()
        prefs.edit().putString(KEY_GATEWAY_URL, cleaned).apply()
        _gatewayUrl.value = cleaned
    }

    companion object {
        private const val PREFS_NAME = "afternet_prefs"
        private const val KEY_ONBOARDING_DONE = "onboarding_completed"
        private const val KEY_THEME = "theme_preference"
        private const val KEY_RETENTION_HOURS = "retention_hours"
        private const val KEY_GATEWAY_URL = "local_gateway_url"
        const val DEFAULT_RETENTION_HOURS = 72
    }
}
