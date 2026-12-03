package com.afternet.storage

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class MedicalProfile(
    val bloodType: String = "",
    val medicalNotes: String = "",
    val emergencyContact: String = "",
) {
    fun hasAnyData(): Boolean =
        bloodType.isNotBlank() || medicalNotes.isNotBlank() || emergencyContact.isNotBlank()

    fun toSosAttachment(): String? {
        if (!hasAnyData()) return null
        val parts = buildList {
            bloodType.trim().takeIf { it.isNotEmpty() }?.let { add("Blood $it") }
            medicalNotes.trim().takeIf { it.isNotEmpty() }?.let { add("Medical: $it") }
            emergencyContact.trim().takeIf { it.isNotEmpty() }?.let { add("ICE: $it") }
        }
        return if (parts.isEmpty()) null else "Personal ICE: ${parts.joinToString(" · ")}"
    }
}

@Serializable
data class CachedAdvisory(
    val advisoryId: String,
    val gatewayId: String,
    val stationName: String,
    val severity: String,
    val title: String,
    val body: String,
    val issuedBy: String,
    val createdAtMs: Long,
    val expiresAtMs: Long,
)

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

    private val _medicalProfile = MutableStateFlow(readMedicalProfile())
    val medicalProfile: StateFlow<MedicalProfile> = _medicalProfile.asStateFlow()

    private val _cachedAdvisories = MutableStateFlow(readAdvisories())
    val cachedAdvisories: StateFlow<List<CachedAdvisory>> = _cachedAdvisories.asStateFlow()

    private val _autoRelayEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUTO_RELAY_ENABLED, true))
    val autoRelayEnabled: StateFlow<Boolean> = _autoRelayEnabled.asStateFlow()

    private val _incomingAlertSoundEnabled = MutableStateFlow(prefs.getBoolean(KEY_INCOMING_ALERT_SOUND, true))
    val incomingAlertSoundEnabled: StateFlow<Boolean> = _incomingAlertSoundEnabled.asStateFlow()

    private fun readMedicalProfile(): MedicalProfile {
        val raw = prefs.getString(KEY_MEDICAL_PROFILE, null) ?: return MedicalProfile()
        return runCatching { prefJson.decodeFromString(MedicalProfile.serializer(), raw) }
            .getOrDefault(MedicalProfile())
    }

    private fun readAdvisories(): List<CachedAdvisory> {
        val raw = prefs.getString(KEY_CACHED_ADVISORIES, null) ?: return emptyList()
        return runCatching { prefJson.decodeFromString(ListSerializer(CachedAdvisory.serializer()), raw) }
            .getOrDefault(emptyList())
    }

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

    fun setMedicalProfile(profile: MedicalProfile) {
        val normalized = MedicalProfile(
            bloodType = profile.bloodType.trim().take(12),
            medicalNotes = profile.medicalNotes.trim().take(160),
            emergencyContact = profile.emergencyContact.trim().take(80),
        )
        val encoded = prefJson.encodeToString(MedicalProfile.serializer(), normalized)
        prefs.edit().putString(KEY_MEDICAL_PROFILE, encoded).apply()
        _medicalProfile.value = normalized
    }

    fun setCachedAdvisories(advisories: List<CachedAdvisory>, nowMs: Long = System.currentTimeMillis()) {
        val active = advisories.filter { it.expiresAtMs > nowMs }.distinctBy { it.advisoryId }
        val encoded = prefJson.encodeToString(ListSerializer(CachedAdvisory.serializer()), active)
        prefs.edit().putString(KEY_CACHED_ADVISORIES, encoded).apply()
        _cachedAdvisories.value = active
    }

    fun setAutoRelayEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_RELAY_ENABLED, enabled).apply()
        _autoRelayEnabled.value = enabled
    }

    fun setIncomingAlertSoundEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_INCOMING_ALERT_SOUND, enabled).apply()
        _incomingAlertSoundEnabled.value = enabled
    }

    companion object {
        private val prefJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        private const val PREFS_NAME = "afternet_prefs"
        private const val KEY_ONBOARDING_DONE = "onboarding_completed"
        private const val KEY_THEME = "theme_preference"
        private const val KEY_RETENTION_HOURS = "retention_hours"
        private const val KEY_GATEWAY_URL = "local_gateway_url"
        private const val KEY_MEDICAL_PROFILE = "local_medical_profile_v1"
        private const val KEY_CACHED_ADVISORIES = "cached_station_advisories_v1"
        private const val KEY_AUTO_RELAY_ENABLED = "auto_relay_enabled_v1"
        private const val KEY_INCOMING_ALERT_SOUND = "incoming_alert_sound_v1"
        const val DEFAULT_RETENTION_HOURS = 72
    }
}
