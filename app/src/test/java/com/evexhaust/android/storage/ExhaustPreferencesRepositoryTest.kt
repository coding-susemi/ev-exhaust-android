package com.evexhaust.android.storage

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HandlebarRemoteMode
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SoundResponseCurve
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.VolumeMode
import com.avas.core.telemetry.WheelCircumferencePreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExhaustPreferencesRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun emitsExpectedDefaultsWhenDataStoreIsEmpty() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val file = File(tempFolder.newFolder("defaults"), "prefs.preferences_pb")
            val store = PreferenceDataStoreFactory.create(scope = scope) { file }
            val repository = ExhaustPreferencesRepository(store)

            val loaded = repository.preferences.first()
            assertEquals(ExhaustPreset.SF_EV_TURBINE, loaded.preset)
            assertEquals(VolumeMode.DAY, loaded.volumeMode)
            assertEquals(0.8f, loaded.userVolume, 0.0001f)
            assertEquals(HighSpeedTaperMode.GENTLE_PLATEAU, loaded.highSpeedTaper)
            assertNull(loaded.preferredDeviceKey)
            assertFalse(loaded.samsungGuideDismissed)
            assertTrue(loaded.allowUsbHeadsetAsExternal)
            assertEquals(ExhaustPreferences().accentPreset, loaded.accentPreset)
            assertEquals(CockpitAccentPreset.NEON_GREEN, loaded.accentPreset)
            assertEquals(
                listOf(
                    CockpitAccentPreset.NEON_GREEN,
                    CockpitAccentPreset.CYBER_BLUE,
                    CockpitAccentPreset.AMBER_ORANGE,
                    CockpitAccentPreset.CRIMSON_RED,
                ),
                CockpitAccentPreset.entries,
            )
            assertFalse(loaded.idleEngineSoundEnabled)
            assertEquals(60, loaded.peakSpeedKmh)
            assertEquals(2.0f, loaded.outputBoostMultiplier, 0.0001f)
            assertFalse(loaded.outdoorMaxLoudnessEnabled)
            assertTrue(loaded.throttleResponseEnabled)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun persistsAndReloadsAllPreferencesAcrossNewRepositoryInstance() = runBlocking {
        val file = File(tempFolder.newFolder("roundtrip"), "prefs.preferences_pb")

        val writerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val writerStore = PreferenceDataStoreFactory.create(scope = writerScope) { file }
            val writerRepo = ExhaustPreferencesRepository(writerStore)

            writerRepo.setPreset(ExhaustPreset.SF_HYPER_ION)
            writerRepo.setVolumeMode(VolumeMode.NIGHT)
            writerRepo.setUserVolume(0.65f)
            writerRepo.setPeakSpeedKmh(100)
            writerRepo.setHighSpeedTaper(HighSpeedTaperMode.STANDARD_TAPER)
            writerRepo.setPreferredDeviceKey("8:JBL Flip 6")
            writerRepo.setSamsungGuideDismissed(true)
            writerRepo.setAllowUsbHeadsetAsExternal(false)
            writerRepo.setAccentPreset(CockpitAccentPreset.CRIMSON_RED)
            writerRepo.setIdleEngineSound(true)
            writerRepo.setOutputBoostMultiplier(3.5f)
            writerRepo.setOutdoorMaxLoudnessEnabled(true)
            writerRepo.setSoundResponseCurve(SoundResponseCurve.GRADUAL)
            writerRepo.setVolumeFollowsPeakSpeed(true)

            val written = writerRepo.preferences.first()
            assertEquals(ExhaustPreset.SF_HYPER_ION, written.preset)
            assertEquals(VolumeMode.NIGHT, written.volumeMode)
            assertEquals(0.65f, written.userVolume, 0.0001f)
            assertEquals(HighSpeedTaperMode.STANDARD_TAPER, written.highSpeedTaper)
            assertEquals("8:JBL Flip 6", written.preferredDeviceKey)
            assertTrue(written.samsungGuideDismissed)
            assertFalse(written.allowUsbHeadsetAsExternal)
            assertEquals(CockpitAccentPreset.CRIMSON_RED, written.accentPreset)
            assertTrue(written.idleEngineSoundEnabled)
            assertEquals(3.5f, written.outputBoostMultiplier, 0.0001f)
            assertTrue(written.outdoorMaxLoudnessEnabled)
            assertEquals(SoundResponseCurve.GRADUAL, written.soundResponseCurve)
            assertTrue(written.volumeFollowsPeakSpeed)
        } finally {
            writerScope.cancel()
        }

        val readerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val readerStore = PreferenceDataStoreFactory.create(scope = readerScope) { file }
            val readerRepo = ExhaustPreferencesRepository(readerStore)

            val reloaded = readerRepo.preferences.first()
            assertEquals(ExhaustPreset.SF_HYPER_ION, reloaded.preset)
            assertEquals(VolumeMode.NIGHT, reloaded.volumeMode)
            assertEquals(0.65f, reloaded.userVolume, 0.0001f)
            assertEquals(100, reloaded.peakSpeedKmh)
            assertEquals(HighSpeedTaperMode.STANDARD_TAPER, reloaded.highSpeedTaper)
            assertEquals("8:JBL Flip 6", reloaded.preferredDeviceKey)
            assertTrue(reloaded.samsungGuideDismissed)
            assertFalse(reloaded.allowUsbHeadsetAsExternal)
            assertEquals(CockpitAccentPreset.CRIMSON_RED, reloaded.accentPreset)
            assertTrue(reloaded.idleEngineSoundEnabled)
            assertEquals(3.5f, reloaded.outputBoostMultiplier, 0.0001f)
            assertTrue(reloaded.outdoorMaxLoudnessEnabled)
            assertEquals(SoundResponseCurve.GRADUAL, reloaded.soundResponseCurve)
            assertTrue(reloaded.volumeFollowsPeakSpeed)
            readerRepo.setPeakSpeedKmh(20)
            assertEquals(20, readerRepo.preferences.first().peakSpeedKmh)
        } finally {
            readerScope.cancel()
        }
    }

    @Test
    fun clampsVolumeClearsPreferredKeyAndFallsBackOnUnknownEnumValues() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val file = File(tempFolder.newFolder("sanitize"), "prefs.preferences_pb")
            val store = PreferenceDataStoreFactory.create(scope = scope) { file }
            val repository = ExhaustPreferencesRepository(store)

            repository.setUserVolume(-0.4f)
            assertEquals(0f, repository.preferences.first().userVolume, 0.0001f)

            repository.setUserVolume(1.9f)
            assertEquals(1f, repository.preferences.first().userVolume, 0.0001f)

            repository.setUserVolume(Float.NaN)
            assertEquals(ExhaustPreferences.DEFAULT_USER_VOLUME, repository.preferences.first().userVolume, 0.0001f)

            repository.setOutputBoostMultiplier(0.2f)
            assertEquals(1.0f, repository.preferences.first().outputBoostMultiplier, 0.0001f)
            repository.setOutputBoostMultiplier(9.5f)
            assertEquals(5.0f, repository.preferences.first().outputBoostMultiplier, 0.0001f)
            repository.setOutputBoostMultiplier(Float.NaN)
            assertEquals(2.0f, repository.preferences.first().outputBoostMultiplier, 0.0001f)

            // Legacy output_boost_enabled migration compatibility: false -> 1.0f, true -> 2.0f.
            store.edit { raw ->
                raw.remove(floatPreferencesKey("output_boost_multiplier"))
                raw[booleanPreferencesKey("output_boost_enabled")] = false
            }
            assertEquals(1.0f, repository.preferences.first().outputBoostMultiplier, 0.0001f)

            store.edit { raw ->
                raw.remove(floatPreferencesKey("output_boost_multiplier"))
                raw[booleanPreferencesKey("output_boost_enabled")] = true
            }
            assertEquals(2.0f, repository.preferences.first().outputBoostMultiplier, 0.0001f)

            store.edit { raw ->
                raw[floatPreferencesKey("output_boost_multiplier")] = 4.5f
            }
            assertEquals(4.5f, repository.preferences.first().outputBoostMultiplier, 0.0001f)

            repository.setPreferredDeviceKey("8:Helmet Speaker")
            assertEquals("8:Helmet Speaker", repository.preferences.first().preferredDeviceKey)
            repository.setPreferredDeviceKey(null)
            assertNull(repository.preferences.first().preferredDeviceKey)

            store.edit { raw ->
                raw[stringPreferencesKey("preset")] = "DEEP_V8"
                raw[intPreferencesKey("peak_speed_kmh")] = 110
                raw[stringPreferencesKey("volume_mode")] = "UNKNOWN_VOLUME"
                raw[stringPreferencesKey("high_speed_taper")] = "UNKNOWN_TAPER"
                raw[stringPreferencesKey("sound_response_curve")] = "UNKNOWN_CURVE"
                raw[stringPreferencesKey("cockpit_accent_preset")] = "CUSTOM"
                raw[stringPreferencesKey("cockpit_accent_custom_hex")] = "#FF00AA"
            }
            val legacy = repository.preferences.first()
            assertEquals(60, legacy.peakSpeedKmh)
            assertEquals(ExhaustPreset.SF_EV_TURBINE, legacy.preset)
            assertEquals(VolumeMode.DAY, legacy.volumeMode)
            assertEquals(HighSpeedTaperMode.GENTLE_PLATEAU, legacy.highSpeedTaper)
            assertEquals(SoundResponseCurve.RESPONSIVE, legacy.soundResponseCurve)
            assertEquals(CockpitAccentPreset.NEON_GREEN, legacy.accentPreset)

            store.edit { raw ->
                raw[stringPreferencesKey("preset")] = "TURBO_POPCORN"
            }
            assertEquals(ExhaustPreset.SF_EV_TURBINE, repository.preferences.first().preset)

            store.edit { raw ->
                raw[stringPreferencesKey("preset")] = "UNKNOWN_PRESET"
            }
            val recovered = repository.preferences.first()
            assertEquals(ExhaustPreset.SF_EV_TURBINE, recovered.preset)
            assertEquals(VolumeMode.DAY, recovered.volumeMode)
            assertEquals(HighSpeedTaperMode.GENTLE_PLATEAU, recovered.highSpeedTaper)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun accentAndIdleUpdatesDoNotModifyVolumeModeAndClearLegacyCustomHexKey() = runBlocking {
        val file = File(tempFolder.newFolder("decoupled"), "prefs.preferences_pb")
        val legacyCustomHexKey = stringPreferencesKey("cockpit_accent_custom_hex")

        val writerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = PreferenceDataStoreFactory.create(scope = writerScope) { file }
            val repository = ExhaustPreferencesRepository(store)

            // Seed legacy custom accent state as an existing device upgrade might have on disk.
            store.edit { raw ->
                raw[stringPreferencesKey("cockpit_accent_preset")] = "CUSTOM"
                raw[legacyCustomHexKey] = "#12AB34"
            }
            assertEquals(CockpitAccentPreset.NEON_GREEN, repository.preferences.first().accentPreset)

            repository.setVolumeMode(VolumeMode.NIGHT)
            for (preset in CockpitAccentPreset.entries) {
                repository.setAccentPreset(preset)
                assertEquals(preset, repository.preferences.first().accentPreset)
                assertEquals(VolumeMode.NIGHT, repository.preferences.first().volumeMode)
            }
            repository.setAccentPreset(CockpitAccentPreset.CYBER_BLUE)
            repository.setIdleEngineSound(true)

            val updated = repository.preferences.first()
            assertEquals(VolumeMode.NIGHT, updated.volumeMode)
            assertEquals(CockpitAccentPreset.CYBER_BLUE, updated.accentPreset)
            assertTrue(updated.idleEngineSoundEnabled)
            assertNull(store.data.first()[legacyCustomHexKey])
        } finally {
            writerScope.cancel()
        }

        val readerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = PreferenceDataStoreFactory.create(scope = readerScope) { file }
            val repository = ExhaustPreferencesRepository(store)
            val reloaded = repository.preferences.first()
            assertEquals(VolumeMode.NIGHT, reloaded.volumeMode)
            assertEquals(CockpitAccentPreset.CYBER_BLUE, reloaded.accentPreset)
            assertTrue(reloaded.idleEngineSoundEnabled)
            assertNull(store.data.first()[legacyCustomHexKey])
        } finally {
            readerScope.cancel()
        }
    }

    @Test
    fun allowUsbHeadsetAsExternalDefaultsTrueAndRoundTrips() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val file = tempFolder.newFile("usb_headset_prefs.preferences_pb")
            val store = PreferenceDataStoreFactory.create(scope = scope) { file }
            val repository = ExhaustPreferencesRepository(store)

            assertEquals(true, repository.preferences.first().allowUsbHeadsetAsExternal)
            repository.setAllowUsbHeadsetAsExternal(false)
            assertEquals(false, repository.preferences.first().allowUsbHeadsetAsExternal)
            repository.setAllowUsbHeadsetAsExternal(true)
            assertEquals(true, repository.preferences.first().allowUsbHeadsetAsExternal)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun emitsV2DefaultsWhenDataStoreIsEmptyAndPersistsAllV2Fields() = runBlocking {
        val file = File(tempFolder.newFolder("v2_roundtrip"), "prefs.preferences_pb")

        val writerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = PreferenceDataStoreFactory.create(scope = writerScope) { file }
            val repository = ExhaustPreferencesRepository(store)

            val defaults = repository.preferences.first()
            assertTrue(defaults.virtualShiftEnabled)
            assertEquals(ShiftFeelMode.SPORTY, defaults.shiftFeelMode)
            assertTrue(defaults.ignitionCeremonyEnabled)
            assertEquals(SpeakerProfile.COMPACT_EXTERNAL, defaults.speakerProfile)
            assertFalse(defaults.bleCscEnabled)
            assertNull(defaults.bleCscDeviceAddress)
            assertNull(defaults.bleCscDeviceName)
            assertEquals(WheelCircumferencePreset.DEFAULT_MM, defaults.wheelCircumferenceMm)
            assertEquals(798, defaults.wheelCircumferenceMm)
            assertEquals(HandlebarRemoteMode.PRESET_SWITCH, defaults.handlebarRemoteMode)

            for (feel in ShiftFeelMode.entries) {
                repository.setShiftFeelMode(feel)
                assertEquals(feel.name, store.data.first()[stringPreferencesKey("shift_feel_mode")])
                assertEquals(feel, repository.preferences.first().shiftFeelMode)
            }
            repository.setVirtualShiftEnabled(false)
            repository.setIgnitionCeremonyEnabled(false)
            repository.setSpeakerProfile(SpeakerProfile.HEADPHONES_HELMET)
            repository.setBleCscEnabled(true)
            repository.setBleCscDevice("AA:BB:CC:DD:EE:FF", "Scooter CSC")
            repository.setWheelCircumferenceMm(878)
            repository.setHandlebarRemoteMode(HandlebarRemoteMode.MANUAL_SHIFT)

            val written = repository.preferences.first()
            assertFalse(written.virtualShiftEnabled)
            assertFalse(written.ignitionCeremonyEnabled)
            assertEquals(SpeakerProfile.HEADPHONES_HELMET, written.speakerProfile)
            assertTrue(written.bleCscEnabled)
            assertEquals("AA:BB:CC:DD:EE:FF", written.bleCscDeviceAddress)
            assertEquals("Scooter CSC", written.bleCscDeviceName)
            assertEquals(878, written.wheelCircumferenceMm)
            assertEquals(HandlebarRemoteMode.MANUAL_SHIFT, written.handlebarRemoteMode)
        } finally {
            writerScope.cancel()
        }

        val readerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = PreferenceDataStoreFactory.create(scope = readerScope) { file }
            val repository = ExhaustPreferencesRepository(store)

            val reloaded = repository.preferences.first()
            assertFalse(reloaded.virtualShiftEnabled)
            assertEquals(ShiftFeelMode.HARD, reloaded.shiftFeelMode)
            assertFalse(reloaded.ignitionCeremonyEnabled)
            assertEquals(SpeakerProfile.HEADPHONES_HELMET, reloaded.speakerProfile)
            assertTrue(reloaded.bleCscEnabled)
            assertEquals("AA:BB:CC:DD:EE:FF", reloaded.bleCscDeviceAddress)
            assertEquals("Scooter CSC", reloaded.bleCscDeviceName)
            assertEquals(878, reloaded.wheelCircumferenceMm)
            assertEquals(HandlebarRemoteMode.MANUAL_SHIFT, reloaded.handlebarRemoteMode)
        } finally {
            readerScope.cancel()
        }
    }

    @Test
    fun recoversDefaultV2ValuesFromCorruptStoredData() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val file = File(tempFolder.newFolder("v2_corrupt"), "prefs.preferences_pb")
            val store = PreferenceDataStoreFactory.create(scope = scope) { file }
            val repository = ExhaustPreferencesRepository(store)

            store.edit { raw ->
                raw[stringPreferencesKey("speaker_profile")] = "GARBAGE_PROFILE"
                raw[stringPreferencesKey("shift_feel_mode")] = "UNKNOWN"
                raw[stringPreferencesKey("handlebar_remote_mode")] = "GARBAGE_REMOTE"
                raw[intPreferencesKey("wheel_circumference_mm")] = -500
                raw[stringPreferencesKey("ble_csc_device_address")] = "   "
                raw[stringPreferencesKey("ble_csc_device_name")] = "   "
            }
            val recovered = repository.preferences.first()
            assertEquals(SpeakerProfile.COMPACT_EXTERNAL, recovered.speakerProfile)
            assertEquals(ShiftFeelMode.SPORTY, recovered.shiftFeelMode)
            assertEquals(HandlebarRemoteMode.PRESET_SWITCH, recovered.handlebarRemoteMode)
            assertEquals(798, recovered.wheelCircumferenceMm)
            assertNull(recovered.bleCscDeviceAddress)
            assertNull(recovered.bleCscDeviceName)

            store.edit { raw ->
                raw[intPreferencesKey("wheel_circumference_mm")] = 99999
            }
            assertEquals(798, repository.preferences.first().wheelCircumferenceMm)

            store.edit { raw ->
                raw[intPreferencesKey("wheel_circumference_mm")] = 878
            }
            assertEquals(878, repository.preferences.first().wheelCircumferenceMm)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun v2SettersSanitizeWheelCircumferenceAndClearBlankBleDevice() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val file = File(tempFolder.newFolder("v2_sanitize"), "prefs.preferences_pb")
            val store = PreferenceDataStoreFactory.create(scope = scope) { file }
            val repository = ExhaustPreferencesRepository(store)

            repository.setWheelCircumferenceMm(100)
            assertEquals(WheelCircumferencePreset.MIN_MM, repository.preferences.first().wheelCircumferenceMm)
            repository.setWheelCircumferenceMm(9999)
            assertEquals(WheelCircumferencePreset.MAX_MM, repository.preferences.first().wheelCircumferenceMm)
            repository.setWheelCircumferenceMm(798)
            assertEquals(798, repository.preferences.first().wheelCircumferenceMm)

            repository.setBleCscDevice("  AA:BB:CC:DD:EE:FF  ", "  Scooter CSC  ")
            assertEquals("AA:BB:CC:DD:EE:FF", repository.preferences.first().bleCscDeviceAddress)
            assertEquals("Scooter CSC", repository.preferences.first().bleCscDeviceName)

            repository.setBleCscDevice("   ", "   ")
            assertNull(repository.preferences.first().bleCscDeviceAddress)
            assertNull(repository.preferences.first().bleCscDeviceName)

            repository.setBleCscDeviceAddress("AA:BB:CC:DD:EE:FF")
            repository.setBleCscDeviceAddress(null)
            assertNull(repository.preferences.first().bleCscDeviceAddress)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun persistsAndReloadsThrottleResponseEnabledAcrossRestart() = runBlocking {
        val file = File(tempFolder.newFolder("throttle_roundtrip"), "prefs.preferences_pb")

        val writerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = PreferenceDataStoreFactory.create(scope = writerScope) { file }
            val repo = ExhaustPreferencesRepository(store)
            assertTrue(repo.preferences.first().throttleResponseEnabled)
            repo.setThrottleResponseEnabled(false)
            assertFalse(repo.preferences.first().throttleResponseEnabled)
        } finally {
            writerScope.cancel()
        }

        val readerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = PreferenceDataStoreFactory.create(scope = readerScope) { file }
            val repo = ExhaustPreferencesRepository(store)
            assertFalse(repo.preferences.first().throttleResponseEnabled)
            repo.setThrottleResponseEnabled(true)
            assertTrue(repo.preferences.first().throttleResponseEnabled)
        } finally {
            readerScope.cancel()
        }
    }
}
