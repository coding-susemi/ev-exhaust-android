package com.evexhaust.android.ui

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.activity.ComponentActivity
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.VolumeMode
import com.evexhaust.android.audio.FakeAudioSink
import com.evexhaust.android.audio.SafetyMuteReason
import com.evexhaust.android.audio.createTestAudioDevice
import com.evexhaust.android.bootstrap.EvExhaustAppContainer
import com.evexhaust.android.bootstrap.EvExhaustContainerConfig
import com.evexhaust.android.service.ServiceErrorReason
import com.evexhaust.android.service.ServiceLifecycleState
import com.evexhaust.android.service.StartGateResult
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.storage.ExhaustPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EvExhaustViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var appContext: Context
    private lateinit var audioManager: AudioManager
    private lateinit var fakeSink: FakeAudioSink
    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var preferencesRepository: ExhaustPreferencesRepository
    private lateinit var container: EvExhaustAppContainer

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        appContext = ApplicationProvider.getApplicationContext()
        audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.mode = AudioManager.MODE_NORMAL
        fakeSink = FakeAudioSink()
        dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val prefsFile = File(tempFolder.newFolder("vm_prefs"), "prefs.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = dataStoreScope) { prefsFile }
        preferencesRepository = ExhaustPreferencesRepository(dataStore)
        container = EvExhaustAppContainer.createDefault(
            context = appContext,
            config = EvExhaustContainerConfig(
                sinkFactory = { fakeSink },
                tickDispatcher = Dispatchers.Unconfined,
                preferencesRepository = preferencesRepository,
                audioManager = audioManager,
            ),
        )
    }

    @After
    fun tearDown() {
        container.close()
        dataStoreScope.cancel()
        audioManager.mode = AudioManager.MODE_NORMAL
        Dispatchers.resetMain()
    }

    @Test
    fun gpsPermissionDeniedNeverSwitchesToSimulatorUntilExplicitBannerOptIn() {
        val startedModes = mutableListOf<RideMode>()
        val viewModel = EvExhaustViewModel(
            container = container,
            initialServiceStarter = { mode ->
                startedModes += mode
                StartGateResult.LocationPermissionMissing
            },
        )

        assertEquals(RideMode.GPS_RIDE, viewModel.uiState.value.selectedMode)
        viewModel.onToggleStartStop()

        assertEquals(listOf(RideMode.GPS_RIDE), startedModes)
        assertTrue(viewModel.uiState.value.gpsPermissionDenied)
        assertTrue(viewModel.uiState.value.isGpsPermissionDeniedBannerVisible)
        assertEquals(RideMode.GPS_RIDE, viewModel.uiState.value.selectedMode)
        assertFalse(viewModel.uiState.value.isRunning)

        // Explicit opt-in from banner switches mode to Simulator and clears banner.
        viewModel.onSwitchToSimulatorFromBanner()
        assertEquals(RideMode.SIMULATOR, viewModel.uiState.value.selectedMode)
        assertFalse(viewModel.uiState.value.gpsPermissionDenied)
    }

    @Test
    fun postCallSafetyMuteStaysLatchedAfterModeNormalUntilExplicitResume() {
        val viewModel = EvExhaustViewModel(container = container)
        val btSpeaker = createTestAudioDevice(21, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Sena BT")

        viewModel.onSelectMode(RideMode.SIMULATOR)
        viewModel.onToggleStartStop()
        fakeSink.fakeRouting.emitRoutingChanged(btSpeaker)

        assertTrue(viewModel.uiState.value.isRunning)
        assertTrue(viewModel.uiState.value.isChimeEnabled)
        assertEquals(0, viewModel.uiState.value.telemetry.acceptedChimeCount)

        // Phone call arrives -> safety mute latches and blocks chime.
        audioManager.mode = AudioManager.MODE_IN_CALL
        assertTrue(viewModel.uiState.value.isSafetyMuted)
        assertEquals(SafetyMuteReason.PHONE_CALL, viewModel.uiState.value.effectiveSafetyMuteReason)
        assertFalse(viewModel.uiState.value.isChimeEnabled)
        viewModel.onTriggerChime()
        assertEquals(0, viewModel.uiState.value.telemetry.acceptedChimeCount)

        // Call ends (MODE_NORMAL) -> MUST stay muted until explicit resume!
        audioManager.mode = AudioManager.MODE_NORMAL
        assertTrue(viewModel.uiState.value.isSafetyMuted)
        assertEquals(SafetyMuteReason.PHONE_CALL, viewModel.uiState.value.effectiveSafetyMuteReason)
        assertFalse(viewModel.uiState.value.isChimeEnabled)
        viewModel.onTriggerChime()
        assertEquals(0, viewModel.uiState.value.telemetry.acceptedChimeCount)

        // Explicit clear/resume triggers fresh silent-probe verification and unlocks chime.
        viewModel.onClearSafetyMute()
        assertFalse(viewModel.uiState.value.isSafetyMuted)
        assertTrue(viewModel.uiState.value.isChimeEnabled)
        viewModel.onTriggerChime()
        assertEquals(1, viewModel.uiState.value.telemetry.acceptedChimeCount)
    }

    @Test
    fun presetVolumeSimulatorAndGuideActionsUpdateStateAndPersist() = runBlocking {
        var openedSoundSettings = 0
        val viewModel = EvExhaustViewModel(
            container = container,
            initialSoundSettingsOpener = { openedSoundSettings++ },
        )

        viewModel.onSelectMode(RideMode.SIMULATOR)
        viewModel.onSimulatorSpeedChange(22f)
        viewModel.onSimulatorTakeoffPulse()
        viewModel.onSimulatorTunnelToggle(true)
        viewModel.onTogglePhoneSpeakerPreview(true)
        viewModel.onSelectPreset(ExhaustPreset.SF_CYBER_PULSE)
        viewModel.onToggleVolumeMode(VolumeMode.NIGHT)
        viewModel.onVolumeChange(0.55f)
        viewModel.onHighSpeedTaperChange(HighSpeedTaperMode.STANDARD_TAPER)
        viewModel.onToggleSamsungGuide()
        viewModel.onOpenSoundSettings()

        val state = viewModel.uiState.value
        assertEquals(22f, state.telemetry.simulatorTargetKmh, 0.01f)
        assertTrue(state.telemetry.simulatorTunnelStale)
        assertTrue(state.allowPhoneSpeakerPreview)
        assertEquals(ExhaustPreset.SF_CYBER_PULSE, state.activePreset)
        assertEquals(VolumeMode.NIGHT, state.activeVolumeMode)
        assertEquals(0.55f, state.activeVolume, 0.01f)
        assertEquals(HighSpeedTaperMode.STANDARD_TAPER, state.activeHighSpeedTaper)
        assertFalse(state.samsungGuideExpanded)
        assertEquals(1, openedSoundSettings)

        val stored = preferencesRepository.preferences.first()
        assertEquals(ExhaustPreset.SF_CYBER_PULSE, stored.preset)
        assertEquals(VolumeMode.NIGHT, stored.volumeMode)
        assertEquals(0.55f, stored.userVolume, 0.01f)
        assertEquals(HighSpeedTaperMode.STANDARD_TAPER, stored.highSpeedTaper)
        assertTrue(stored.samsungGuideDismissed)
    }

    @Test
    fun realForegroundGateGpsDenialDismissesOnSimulatorSwitchAndPermissionGrant() {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = activityController.get()
            val viewModel = EvExhaustViewModel(
                container = container,
                initialServiceStarter = { mode -> container.foregroundServiceGate.start(activity, mode) },
            )

            viewModel.onToggleStartStop()

            val gateError = container.foregroundServiceGate.lifecycleState.value as ServiceLifecycleState.Error
            assertEquals(ServiceErrorReason.LOCATION_PERMISSION_MISSING, gateError.reason)
            assertTrue(viewModel.uiState.value.isGpsPermissionDeniedBannerVisible)
            assertEquals(RideMode.GPS_RIDE, viewModel.uiState.value.selectedMode)
            assertFalse(viewModel.uiState.value.isRunning)

            viewModel.onSwitchToSimulatorFromBanner()
            assertEquals(RideMode.SIMULATOR, viewModel.uiState.value.selectedMode)
            assertFalse(viewModel.uiState.value.isGpsPermissionDeniedBannerVisible)

            viewModel.onSelectMode(RideMode.GPS_RIDE)
            viewModel.onToggleStartStop()
            assertTrue(viewModel.uiState.value.isGpsPermissionDeniedBannerVisible)

            viewModel.onSelectMode(RideMode.SIMULATOR)
            assertEquals(RideMode.SIMULATOR, viewModel.uiState.value.selectedMode)
            assertFalse(viewModel.uiState.value.isGpsPermissionDeniedBannerVisible)

            viewModel.onSelectMode(RideMode.GPS_RIDE)
            viewModel.onToggleStartStop()
            assertTrue(viewModel.uiState.value.isGpsPermissionDeniedBannerVisible)

            viewModel.onPermissionsUpdated(
                gpsGranted = true,
                notificationGranted = true,
                requiresNotificationPermission = true,
            )
            val retainedError = viewModel.uiState.value.serviceLifecycleState as ServiceLifecycleState.Error
            assertEquals(ServiceErrorReason.LOCATION_PERMISSION_MISSING, retainedError.reason)
            assertEquals(RideMode.GPS_RIDE, viewModel.uiState.value.selectedMode)
            assertFalse(viewModel.uiState.value.isGpsPermissionDeniedBannerVisible)
        } finally {
            activityController.close()
        }
    }

    @Test
    fun externalOutputDevicesPopulateOnInitAndRefreshBeforeSessionStart() {
        val builtin = createTestAudioDevice(30, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Phone")
        val btSpeaker = createTestAudioDevice(31, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "JBL Flip 6")
        val usbDac = createTestAudioDevice(32, AudioDeviceInfo.TYPE_USB_DEVICE, "USB DAC")
        shadowOf(audioManager).setOutputDevices(listOf(builtin, btSpeaker))

        val viewModel = EvExhaustViewModel(container = container)
        assertFalse(viewModel.uiState.value.isRunning)
        assertEquals(
            listOf(31),
            viewModel.uiState.value.routingState.availableExternalOutputs.map { it.id },
        )

        shadowOf(audioManager).setOutputDevices(listOf(builtin, btSpeaker, usbDac))
        viewModel.onRefreshOutputDevices()
        assertEquals(
            listOf(31, 32),
            viewModel.uiState.value.routingState.availableExternalOutputs.map { it.id },
        )
    }

    @Test
    fun onToggleAllowUsbHeadsetUpdatesUiStateAndRoutingController() = runBlocking {
        val usbHeadset = createTestAudioDevice(45, AudioDeviceInfo.TYPE_USB_HEADSET, "USB-C AUX")
        shadowOf(audioManager).setOutputDevices(listOf(usbHeadset))
        val viewModel = EvExhaustViewModel(container = container)

        assertFalse(viewModel.uiState.value.preferences.allowUsbHeadsetAsExternal)
        assertTrue(viewModel.uiState.value.routingState.availableExternalOutputs.isEmpty())

        viewModel.onToggleAllowUsbHeadset(true)
        assertTrue(viewModel.uiState.value.preferences.allowUsbHeadsetAsExternal)
        assertEquals(listOf(45), viewModel.uiState.value.routingState.availableExternalOutputs.map { it.id })
    }
}
