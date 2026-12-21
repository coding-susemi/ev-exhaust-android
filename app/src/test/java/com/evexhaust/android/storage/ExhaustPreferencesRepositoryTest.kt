package com.evexhaust.android.storage

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.VolumeMode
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
            assertNull(loaded.accentCustomHex)
            assertFalse(loaded.idleEngineSoundEnabled)
            assertEquals(60, loaded.peakSpeedKmh)
            assertEquals(2.0f, loaded.outputBoostMultiplier, 0.0001f)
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
            writerRepo.setPeakSpeedKmh(37)
            writerRepo.setHighSpeedTaper(HighSpeedTaperMode.STANDARD_TAPER)
            writerRepo.setPreferredDeviceKey("8:JBL Flip 6")
            writerRepo.setSamsungGuideDismissed(true)
            writerRepo.setAllowUsbHeadsetAsExternal(false)
            writerRepo.setAccentPreset(CockpitAccentPreset.CUSTOM)
            writerRepo.setAccentCustomHex(" #ff00aa ")
            writerRepo.setIdleEngineSound(true)
            writerRepo.setOutputBoostMultiplier(3.5f)

            val written = writerRepo.preferences.first()
            assertEquals(ExhaustPreset.SF_HYPER_ION, written.preset)
            assertEquals(VolumeMode.NIGHT, written.volumeMode)
            assertEquals(0.65f, written.userVolume, 0.0001f)
            assertEquals(HighSpeedTaperMode.STANDARD_TAPER, written.highSpeedTaper)
            assertEquals("8:JBL Flip 6", written.preferredDeviceKey)
            assertTrue(written.samsungGuideDismissed)
            assertFalse(written.allowUsbHeadsetAsExternal)
            assertEquals(CockpitAccentPreset.CUSTOM, written.accentPreset)
            assertEquals("#FF00AA", written.accentCustomHex)
            assertTrue(written.idleEngineSoundEnabled)
            assertEquals(3.5f, written.outputBoostMultiplier, 0.0001f)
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
            assertEquals(37, reloaded.peakSpeedKmh)
            assertEquals(HighSpeedTaperMode.STANDARD_TAPER, reloaded.highSpeedTaper)
            assertEquals("8:JBL Flip 6", reloaded.preferredDeviceKey)
            assertTrue(reloaded.samsungGuideDismissed)
            assertFalse(reloaded.allowUsbHeadsetAsExternal)
            assertEquals(CockpitAccentPreset.CUSTOM, reloaded.accentPreset)
            assertEquals("#FF00AA", reloaded.accentCustomHex)
            assertTrue(reloaded.idleEngineSoundEnabled)
            assertEquals(3.5f, reloaded.outputBoostMultiplier, 0.0001f)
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
                raw[intPreferencesKey("peak_speed_kmh")] = 80
                raw[stringPreferencesKey("volume_mode")] = "UNKNOWN_VOLUME"
                raw[stringPreferencesKey("high_speed_taper")] = "UNKNOWN_TAPER"
                raw[stringPreferencesKey("cockpit_accent_preset")] = "INVALID_ACCENT"
                raw[stringPreferencesKey("cockpit_accent_custom_hex")] = "not-a-hex"
            }
            val legacy = repository.preferences.first()
            assertEquals(60, legacy.peakSpeedKmh)
            assertEquals(ExhaustPreset.SF_EV_TURBINE, legacy.preset)
            assertEquals(VolumeMode.DAY, legacy.volumeMode)
            assertEquals(HighSpeedTaperMode.GENTLE_PLATEAU, legacy.highSpeedTaper)
            assertEquals(CockpitAccentPreset.NEON_GREEN, legacy.accentPreset)
            assertNull(legacy.accentCustomHex)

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
    fun accentAndIdleUpdatesDoNotModifyVolumeModeAndClearInvalidCustomHex() = runBlocking {
        val file = File(tempFolder.newFolder("decoupled"), "prefs.preferences_pb")

        val writerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = PreferenceDataStoreFactory.create(scope = writerScope) { file }
            val repository = ExhaustPreferencesRepository(store)

            repository.setVolumeMode(VolumeMode.NIGHT)
            repository.setAccentPreset(CockpitAccentPreset.CYBER_BLUE)
            repository.setAccentCustomHex("#12ab34")
            repository.setIdleEngineSound(true)

            val updated = repository.preferences.first()
            assertEquals(VolumeMode.NIGHT, updated.volumeMode)
            assertEquals(CockpitAccentPreset.CYBER_BLUE, updated.accentPreset)
            assertEquals("#12AB34", updated.accentCustomHex)
            assertTrue(updated.idleEngineSoundEnabled)

            // Invalid hex clears stored custom hex
            repository.setAccentCustomHex("123456")
            assertNull(repository.preferences.first().accentCustomHex)

            // Valid hex then null removes key cleanly
            repository.setAccentCustomHex("#abcdef")
            assertEquals("#ABCDEF", repository.preferences.first().accentCustomHex)
            repository.setAccentCustomHex(null)
            assertNull(repository.preferences.first().accentCustomHex)
            assertEquals(VolumeMode.NIGHT, repository.preferences.first().volumeMode)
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
            assertNull(reloaded.accentCustomHex)
            assertTrue(reloaded.idleEngineSoundEnabled)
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
}
