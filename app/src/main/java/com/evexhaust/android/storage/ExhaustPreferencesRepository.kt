package com.evexhaust.android.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HandlebarRemoteMode
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.OutputBoost
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SoundResponseCurve
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.VolumeMode
import com.avas.core.telemetry.WheelCircumferencePreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.exhaustPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "exhaust_preferences",
)

enum class CockpitAccentPreset {
    NEON_GREEN,
    CYBER_BLUE,
    AMBER_ORANGE,
    CRIMSON_RED,
}

data class ExhaustPreferences(
    val preset: ExhaustPreset = ExhaustPreset.SF_EV_TURBINE,
    val volumeMode: VolumeMode = VolumeMode.DAY,
    val userVolume: Float = DEFAULT_USER_VOLUME,
    val highSpeedTaper: HighSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
    val preferredDeviceKey: String? = null,
    val samsungGuideDismissed: Boolean = false,
    val allowUsbHeadsetAsExternal: Boolean = DEFAULT_ALLOW_USB_HEADSET,
    val accentPreset: CockpitAccentPreset = DEFAULT_ACCENT_PRESET,
    val idleEngineSoundEnabled: Boolean = false,
    val peakSpeedKmh: Int = SoundPeak.DEFAULT_KMH,
    val outputBoostMultiplier: Float = OutputBoost.DEFAULT_MULTIPLIER,
    val virtualShiftEnabled: Boolean = true,
    val ignitionCeremonyEnabled: Boolean = true,
    val speakerProfile: SpeakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
    val bleCscEnabled: Boolean = false,
    val bleCscDeviceAddress: String? = null,
    val bleCscDeviceName: String? = null,
    val wheelCircumferenceMm: Int = WheelCircumferencePreset.DEFAULT_MM,
    val handlebarRemoteMode: HandlebarRemoteMode = HandlebarRemoteMode.PRESET_SWITCH,
    val shiftFeelMode: ShiftFeelMode = ShiftFeelMode.SPORTY,
    val outdoorMaxLoudnessEnabled: Boolean = false,
    val soundResponseCurve: SoundResponseCurve = SoundResponseCurve.RESPONSIVE,
    val volumeFollowsPeakSpeed: Boolean = false,
    val throttleResponseEnabled: Boolean = true,
) {
    companion object {
        const val DEFAULT_USER_VOLUME = 0.8f
        const val DEFAULT_ALLOW_USB_HEADSET = true
        val DEFAULT_ACCENT_PRESET = CockpitAccentPreset.NEON_GREEN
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
        .distinctUntilChanged()

    val odometerKm: Flow<Float> = dataStore.data
        .catch { cause ->
            if (cause is IOException) {
                emit(emptyPreferences())
            } else {
                throw cause
            }
        }
        .map { prefs -> sanitizeOdometer(prefs[Keys.ODOMETER_KM] ?: 0f) }
        .distinctUntilChanged()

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

    suspend fun setPeakSpeedKmh(speed: Int) {
        require(speed in SoundPeak.rangeKmh)
        dataStore.edit { it[Keys.PEAK_SPEED_KMH] = speed }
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

    suspend fun setAccentPreset(preset: CockpitAccentPreset) {
        dataStore.edit { prefs ->
            prefs[Keys.ACCENT_PRESET] = preset.name
            prefs.remove(Keys.LEGACY_ACCENT_CUSTOM_HEX)
        }
    }

    suspend fun setIdleEngineSound(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.IDLE_ENGINE_SOUND_ENABLED] = enabled
        }
    }

    suspend fun setOutputBoostMultiplier(multiplier: Float) {
        val sanitized = OutputBoost.sanitize(multiplier)
        dataStore.edit { prefs ->
            prefs[Keys.OUTPUT_BOOST_MULTIPLIER] = sanitized
            prefs.remove(Keys.OUTPUT_BOOST_ENABLED)
        }
    }

    suspend fun setVirtualShiftEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.VIRTUAL_SHIFT_ENABLED] = enabled
        }
    }

    suspend fun setThrottleResponseEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.THROTTLE_RESPONSE_ENABLED] = enabled
        }
    }

    suspend fun setShiftFeelMode(mode: ShiftFeelMode) {
        dataStore.edit { it[Keys.SHIFT_FEEL_MODE] = mode.name }
    }

    suspend fun setIgnitionCeremonyEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.IGNITION_CEREMONY_ENABLED] = enabled
        }
    }

    suspend fun setSpeakerProfile(profile: SpeakerProfile) {
        dataStore.edit { prefs ->
            prefs[Keys.SPEAKER_PROFILE] = profile.name
        }
    }

    suspend fun setBleCscEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.BLE_CSC_ENABLED] = enabled
        }
    }

    suspend fun setBleCscDevice(address: String?, name: String?) {
        val normalizedAddress = normalizeText(address)
        val normalizedName = normalizeText(name)
        dataStore.edit { prefs ->
            prefs.putOrRemove(Keys.BLE_CSC_DEVICE_ADDRESS, normalizedAddress)
            prefs.putOrRemove(Keys.BLE_CSC_DEVICE_NAME, normalizedName)
        }
    }

    suspend fun setBleCscDeviceAddress(address: String?) {
        val normalized = normalizeText(address)
        dataStore.edit { prefs ->
            prefs.putOrRemove(Keys.BLE_CSC_DEVICE_ADDRESS, normalized)
        }
    }

    suspend fun setBleCscDeviceName(name: String?) {
        val normalized = normalizeText(name)
        dataStore.edit { prefs ->
            prefs.putOrRemove(Keys.BLE_CSC_DEVICE_NAME, normalized)
        }
    }

    suspend fun setWheelCircumferenceMm(mm: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.WHEEL_CIRCUMFERENCE_MM] = WheelCircumferencePreset.sanitizeMm(mm)
        }
    }

    suspend fun setHandlebarRemoteMode(mode: HandlebarRemoteMode) {
        dataStore.edit { prefs ->
            prefs[Keys.HANDLEBAR_REMOTE_MODE] = mode.name
        }
    }

    suspend fun setOutdoorMaxLoudnessEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.OUTDOOR_MAX_LOUDNESS_ENABLED] = enabled
        }
    }

    suspend fun setSoundResponseCurve(curve: SoundResponseCurve) {
        dataStore.edit { prefs ->
            prefs[Keys.SOUND_RESPONSE_CURVE] = curve.name
        }
    }

    suspend fun setVolumeFollowsPeakSpeed(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.VOLUME_FOLLOWS_PEAK_SPEED] = enabled
        }
    }

    suspend fun addOdometerDistanceKm(deltaKm: Float): Float {
        if (!deltaKm.isFinite() || deltaKm <= 0f) return 0f
        var updated = 0f
        dataStore.edit { prefs ->
            val current = sanitizeOdometer(prefs[Keys.ODOMETER_KM] ?: 0f)
            updated = (current + deltaKm).coerceAtMost(MAX_ODOMETER_KM)
            prefs[Keys.ODOMETER_KM] = updated
        }
        return updated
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
        val allowUsbHeadset = this[Keys.ALLOW_USB_HEADSET_AS_EXTERNAL] ?: ExhaustPreferences.DEFAULT_ALLOW_USB_HEADSET
        val accentPreset = parseEnum(this[Keys.ACCENT_PRESET], ExhaustPreferences.DEFAULT_ACCENT_PRESET)
        val idleEngineSoundEnabled = this[Keys.IDLE_ENGINE_SOUND_ENABLED] ?: false
        val rawMultiplier = this[Keys.OUTPUT_BOOST_MULTIPLIER]
        val legacyBoostEnabled = this[Keys.OUTPUT_BOOST_ENABLED]
        val outputBoostMultiplier = when {
            rawMultiplier != null && rawMultiplier.isFinite() -> OutputBoost.sanitize(rawMultiplier)
            legacyBoostEnabled != null ->
                if (legacyBoostEnabled) OutputBoost.DEFAULT_MULTIPLIER else OutputBoost.MIN_MULTIPLIER
            else -> OutputBoost.DEFAULT_MULTIPLIER
        }

        return ExhaustPreferences(
            preset = preset,
            volumeMode = volumeMode,
            userVolume = userVolume,
            highSpeedTaper = taper,
            preferredDeviceKey = deviceKey,
            samsungGuideDismissed = dismissed,
            allowUsbHeadsetAsExternal = allowUsbHeadset,
            accentPreset = accentPreset,
            idleEngineSoundEnabled = idleEngineSoundEnabled,
            peakSpeedKmh = this[Keys.PEAK_SPEED_KMH]?.takeIf { it in SoundPeak.rangeKmh } ?: SoundPeak.DEFAULT_KMH,
            outputBoostMultiplier = outputBoostMultiplier,
            virtualShiftEnabled = this[Keys.VIRTUAL_SHIFT_ENABLED] ?: true,
            throttleResponseEnabled = this[Keys.THROTTLE_RESPONSE_ENABLED] ?: true,
            shiftFeelMode = parseEnum(this[Keys.SHIFT_FEEL_MODE], ShiftFeelMode.SPORTY),
            ignitionCeremonyEnabled = this[Keys.IGNITION_CEREMONY_ENABLED] ?: true,
            speakerProfile = parseEnum(this[Keys.SPEAKER_PROFILE], SpeakerProfile.COMPACT_EXTERNAL),
            bleCscEnabled = this[Keys.BLE_CSC_ENABLED] ?: false,
            bleCscDeviceAddress = normalizeText(this[Keys.BLE_CSC_DEVICE_ADDRESS]),
            bleCscDeviceName = normalizeText(this[Keys.BLE_CSC_DEVICE_NAME]),
            wheelCircumferenceMm = this[Keys.WHEEL_CIRCUMFERENCE_MM]
                ?.takeIf { it in WheelCircumferencePreset.MIN_MM..WheelCircumferencePreset.MAX_MM }
                ?: WheelCircumferencePreset.DEFAULT_MM,
            handlebarRemoteMode = parseEnum(this[Keys.HANDLEBAR_REMOTE_MODE], HandlebarRemoteMode.PRESET_SWITCH),
            outdoorMaxLoudnessEnabled = this[Keys.OUTDOOR_MAX_LOUDNESS_ENABLED] ?: false,
            soundResponseCurve = parseEnum(this[Keys.SOUND_RESPONSE_CURVE], SoundResponseCurve.RESPONSIVE),
            volumeFollowsPeakSpeed = this[Keys.VOLUME_FOLLOWS_PEAK_SPEED] ?: false,
        )
    }

    private fun MutablePreferences.putOrRemove(
        key: Preferences.Key<String>,
        value: String?,
    ) {
        if (value == null) {
            remove(key)
        } else {
            this[key] = value
        }
    }

    private object Keys {
        val PRESET = stringPreferencesKey("preset")
        val VOLUME_MODE = stringPreferencesKey("volume_mode")
        val USER_VOLUME = floatPreferencesKey("user_volume")
        val PEAK_SPEED_KMH = intPreferencesKey("peak_speed_kmh")
        val HIGH_SPEED_TAPER = stringPreferencesKey("high_speed_taper")
        val PREFERRED_DEVICE_KEY = stringPreferencesKey("preferred_device_key")
        val SAMSUNG_GUIDE_DISMISSED = booleanPreferencesKey("samsung_guide_dismissed")
        val ALLOW_USB_HEADSET_AS_EXTERNAL = booleanPreferencesKey("allow_usb_headset_as_external")
        val ACCENT_PRESET = stringPreferencesKey("cockpit_accent_preset")
        val LEGACY_ACCENT_CUSTOM_HEX = stringPreferencesKey("cockpit_accent_custom_hex")
        val IDLE_ENGINE_SOUND_ENABLED = booleanPreferencesKey("idle_engine_sound_enabled")
        val OUTPUT_BOOST_ENABLED = booleanPreferencesKey("output_boost_enabled")
        val OUTPUT_BOOST_MULTIPLIER = floatPreferencesKey("output_boost_multiplier")
        val VIRTUAL_SHIFT_ENABLED = booleanPreferencesKey("virtual_shift_enabled")
        val THROTTLE_RESPONSE_ENABLED = booleanPreferencesKey("throttle_response_enabled")
        val SHIFT_FEEL_MODE = stringPreferencesKey("shift_feel_mode")
        val IGNITION_CEREMONY_ENABLED = booleanPreferencesKey("ignition_ceremony_enabled")
        val SPEAKER_PROFILE = stringPreferencesKey("speaker_profile")
        val BLE_CSC_ENABLED = booleanPreferencesKey("ble_csc_enabled")
        val BLE_CSC_DEVICE_ADDRESS = stringPreferencesKey("ble_csc_device_address")
        val BLE_CSC_DEVICE_NAME = stringPreferencesKey("ble_csc_device_name")
        val WHEEL_CIRCUMFERENCE_MM = intPreferencesKey("wheel_circumference_mm")
        val HANDLEBAR_REMOTE_MODE = stringPreferencesKey("handlebar_remote_mode")
        val OUTDOOR_MAX_LOUDNESS_ENABLED = booleanPreferencesKey("outdoor_max_loudness_enabled")
        val SOUND_RESPONSE_CURVE = stringPreferencesKey("sound_response_curve")
        val VOLUME_FOLLOWS_PEAK_SPEED = booleanPreferencesKey("volume_follows_peak_speed")
        val ODOMETER_KM = floatPreferencesKey("odometer_km")
    }

    companion object {
        private const val MAX_ODOMETER_KM = 999_999.9f

        fun fromContext(context: Context): ExhaustPreferencesRepository =
            ExhaustPreferencesRepository(context.applicationContext.exhaustPreferencesDataStore)

        private fun sanitizeOdometer(value: Float): Float =
            if (value.isFinite()) value.coerceIn(0f, MAX_ODOMETER_KM) else 0f

        private fun sanitizeVolume(value: Float): Float =
            if (value.isFinite()) {
                value.coerceIn(0f, 1f)
            } else {
                ExhaustPreferences.DEFAULT_USER_VOLUME
            }

        private fun normalizeText(raw: String?): String? =
            raw?.trim()?.takeIf { it.isNotEmpty() }

        private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T =
            if (raw == null) {
                fallback
            } else {
                enumValues<T>().firstOrNull { it.name == raw } ?: fallback
            }
    }
}
