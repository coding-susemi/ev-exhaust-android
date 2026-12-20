package com.evexhaust.android.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.VolumeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.Locale

private val Context.exhaustPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "exhaust_preferences",
)

enum class CockpitThemeMode {
    NIGHT_OLED,
    DAY_HIGH_CONTRAST,
    SYSTEM,
}

enum class CockpitAccentPreset {
    NEON_GREEN,
    CYBER_BLUE,
    AMBER_ORANGE,
    CRIMSON_RED,
    CUSTOM,
}

data class ExhaustPreferences(
    val preset: ExhaustPreset = ExhaustPreset.SF_EV_TURBINE,
    val volumeMode: VolumeMode = VolumeMode.DAY,
    val userVolume: Float = DEFAULT_USER_VOLUME,
    val highSpeedTaper: HighSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
    val preferredDeviceKey: String? = null,
    val samsungGuideDismissed: Boolean = false,
    val allowUsbHeadsetAsExternal: Boolean = false,
    val cockpitThemeMode: CockpitThemeMode = CockpitThemeMode.NIGHT_OLED,
    val accentPreset: CockpitAccentPreset = CockpitAccentPreset.NEON_GREEN,
    val accentCustomHex: String? = null,
    val idleEngineSoundEnabled: Boolean = false,
) {
    companion object {
        const val DEFAULT_USER_VOLUME = 0.8f
    }
}

class ExhaustPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) {
    val preferences: Flow<ExhaustPreferences> = dataStore.data
        .catch { cause ->
            if (cause is IOException) {
                emit(emptyPreferences())
            } else {
                throw cause
            }
        }
        .map { prefs -> prefs.toExhaustPreferences() }

    suspend fun setPreset(preset: ExhaustPreset) {
        dataStore.edit { prefs ->
            prefs[Keys.PRESET] = preset.name
        }
    }

    suspend fun setVolumeMode(volumeMode: VolumeMode) {
        dataStore.edit { prefs ->
            prefs[Keys.VOLUME_MODE] = volumeMode.name
        }
    }

    suspend fun setUserVolume(volume: Float) {
        val clamped = sanitizeVolume(volume)
        dataStore.edit { prefs ->
            prefs[Keys.USER_VOLUME] = clamped
        }
    }

    suspend fun setHighSpeedTaper(mode: HighSpeedTaperMode) {
        dataStore.edit { prefs ->
            prefs[Keys.HIGH_SPEED_TAPER] = mode.name
        }
    }

    suspend fun setPreferredDeviceKey(deviceKey: String?) {
        val normalized = deviceKey?.trim()?.takeIf { it.isNotEmpty() }
        dataStore.edit { prefs ->
            if (normalized == null) {
                prefs.remove(Keys.PREFERRED_DEVICE_KEY)
            } else {
                prefs[Keys.PREFERRED_DEVICE_KEY] = normalized
            }
        }
    }

    suspend fun setSamsungGuideDismissed(dismissed: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.SAMSUNG_GUIDE_DISMISSED] = dismissed
        }
    }

    suspend fun setAllowUsbHeadsetAsExternal(allowed: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.ALLOW_USB_HEADSET_AS_EXTERNAL] = allowed
        }
    }

    suspend fun setCockpitThemeMode(mode: CockpitThemeMode) {
        dataStore.edit { prefs ->
            prefs[Keys.COCKPIT_THEME_MODE] = mode.name
        }
    }

    suspend fun setAccentPreset(preset: CockpitAccentPreset) {
        dataStore.edit { prefs ->
            prefs[Keys.ACCENT_PRESET] = preset.name
        }
    }

    suspend fun setAccentCustomHex(hex: String?) {
        val normalized = sanitizeCustomHex(hex)
        dataStore.edit { prefs ->
            if (normalized == null) {
                prefs.remove(Keys.ACCENT_CUSTOM_HEX)
            } else {
                prefs[Keys.ACCENT_CUSTOM_HEX] = normalized
            }
        }
    }

    suspend fun setIdleEngineSound(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.IDLE_ENGINE_SOUND_ENABLED] = enabled
        }
    }

    private fun Preferences.toExhaustPreferences(): ExhaustPreferences {
        val preset = parseEnum(this[Keys.PRESET], ExhaustPreset.SF_EV_TURBINE)
        val volumeMode = parseEnum(this[Keys.VOLUME_MODE], VolumeMode.DAY)
        val rawVolume = this[Keys.USER_VOLUME]
        val userVolume = if (rawVolume == null) {
            ExhaustPreferences.DEFAULT_USER_VOLUME
        } else {
            sanitizeVolume(rawVolume)
        }
        val taper = parseEnum(this[Keys.HIGH_SPEED_TAPER], HighSpeedTaperMode.GENTLE_PLATEAU)
        val deviceKey = this[Keys.PREFERRED_DEVICE_KEY]?.trim()?.takeIf { it.isNotEmpty() }
        val dismissed = this[Keys.SAMSUNG_GUIDE_DISMISSED] ?: false
        val allowUsbHeadset = this[Keys.ALLOW_USB_HEADSET_AS_EXTERNAL] ?: false
        val cockpitThemeMode = parseEnum(this[Keys.COCKPIT_THEME_MODE], CockpitThemeMode.NIGHT_OLED)
        val accentPreset = parseEnum(this[Keys.ACCENT_PRESET], CockpitAccentPreset.NEON_GREEN)
        val accentCustomHex = sanitizeCustomHex(this[Keys.ACCENT_CUSTOM_HEX])
        val idleEngineSoundEnabled = this[Keys.IDLE_ENGINE_SOUND_ENABLED] ?: false

        return ExhaustPreferences(
            preset = preset,
            volumeMode = volumeMode,
            userVolume = userVolume,
            highSpeedTaper = taper,
            preferredDeviceKey = deviceKey,
            samsungGuideDismissed = dismissed,
            allowUsbHeadsetAsExternal = allowUsbHeadset,
            cockpitThemeMode = cockpitThemeMode,
            accentPreset = accentPreset,
            accentCustomHex = accentCustomHex,
            idleEngineSoundEnabled = idleEngineSoundEnabled,
        )
    }

    private object Keys {
        val PRESET = stringPreferencesKey("preset")
        val VOLUME_MODE = stringPreferencesKey("volume_mode")
        val USER_VOLUME = floatPreferencesKey("user_volume")
        val HIGH_SPEED_TAPER = stringPreferencesKey("high_speed_taper")
        val PREFERRED_DEVICE_KEY = stringPreferencesKey("preferred_device_key")
        val SAMSUNG_GUIDE_DISMISSED = booleanPreferencesKey("samsung_guide_dismissed")
        val ALLOW_USB_HEADSET_AS_EXTERNAL = booleanPreferencesKey("allow_usb_headset_as_external")
        val COCKPIT_THEME_MODE = stringPreferencesKey("cockpit_theme_mode")
        val ACCENT_PRESET = stringPreferencesKey("cockpit_accent_preset")
        val ACCENT_CUSTOM_HEX = stringPreferencesKey("cockpit_accent_custom_hex")
        val IDLE_ENGINE_SOUND_ENABLED = booleanPreferencesKey("idle_engine_sound_enabled")
    }

    companion object {
        private val HEX_COLOR_REGEX = Regex("^#[0-9A-Fa-f]{6}$")

        fun fromContext(context: Context): ExhaustPreferencesRepository =
            ExhaustPreferencesRepository(context.applicationContext.exhaustPreferencesDataStore)

        private fun sanitizeVolume(value: Float): Float =
            if (value.isFinite()) {
                value.coerceIn(0f, 1f)
            } else {
                ExhaustPreferences.DEFAULT_USER_VOLUME
            }

        private fun sanitizeCustomHex(raw: String?): String? {
            val trimmed = raw?.trim() ?: return null
            if (!HEX_COLOR_REGEX.matches(trimmed)) return null
            return trimmed.uppercase(Locale.US)
        }

        private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T =
            if (raw == null) {
                fallback
            } else {
                enumValues<T>().firstOrNull { it.name == raw } ?: fallback
            }
    }
}
