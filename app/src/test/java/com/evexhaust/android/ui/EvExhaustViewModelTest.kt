package com.evexhaust.android.ui

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.activity.ComponentActivity
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HandlebarRemoteMode
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.MotionTelemetry
import com.avas.core.telemetry.SoundResponseCurve
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.VolumeMode
import com.evexhaust.android.audio.AudioRoutingState
import com.evexhaust.android.audio.FakeAudioSink
import com.evexhaust.android.audio.RouteVerificationState
import com.evexhaust.android.audio.SafetyAudioState
import com.evexhaust.android.audio.SafetyMuteReason
import com.evexhaust.android.audio.createTestAudioDevice
import com.evexhaust.android.bootstrap.EvExhaustAppContainer
import com.evexhaust.android.bootstrap.EvExhaustContainerConfig
import com.evexhaust.android.service.ServiceErrorReason
import com.evexhaust.android.service.ServiceLifecycleState
import com.evexhaust.android.service.StartGateResult
import com.evexhaust.android.session.AudioControlSettings
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.storage.CockpitAccentPreset
import com.evexhaust.android.storage.ExhaustPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun savedV2SettingsReachLiveEngineAndSlowSlicesAndDisconnectClearsBothDeviceFields() = runBlocking {
        val address = "AA:BB:CC:DD:EE:01"
        preferencesRepository.setBleCscEnabled(true)
        preferencesRepository.setBleCscDevice(address, "Wheel")
        preferencesRepository.setWheelCircumferenceMm(850)
        preferencesRepository.setSpeakerProfile(SpeakerProfile.HEADPHONES_HELMET)
        preferencesRepository.setHandlebarRemoteMode(HandlebarRemoteMode.MANUAL_SHIFT)
        val model = EvExhaustViewModel(container)
        val settings = container.telemetry.value.audioSettings
        assertTrue(settings.speakerProfileEnabled)
        assertTrue(settings.chassisResonanceEnabled)
        assertTrue(settings.virtualShiftEnabled)
        assertTrue(settings.ignitionCeremonyEnabled)
        assertEquals(SpeakerProfile.HEADPHONES_HELMET, settings.speakerProfile)
        assertTrue(settings.bleCscEnabled)
        assertEquals(address, settings.bleCscDeviceAddress)
        assertEquals(850, settings.wheelCircumferenceMm)
        assertEquals(HandlebarRemoteMode.MANUAL_SHIFT, container.handlebarRemoteMode.value)
        val shell = model.slowShellState.value
        assertEquals(settings.speakerProfile, shell.toSoundEngineV2Slice().speakerProfile)
        assertEquals("Wheel", shell.toScooterConnectionSlice().bleCscDeviceName)
        model.onBlePermissionUpdated(granted = false, denied = true)
        model.onStartBleScan()
        assertFalse(container.bleCscAdapter.isScanning)
        assertTrue(model.slowShellState.value.toScooterConnectionSlice().blePermissionDenied)
        model.onWheelCircumferenceMmChange(100)
        model.onDisconnectBleDevice()
        assertNull(container.telemetry.value.audioSettings.bleCscDeviceAddress)
        val stored = preferencesRepository.preferences.first()
        assertNull(stored.bleCscDeviceName)
        assertNull(stored.bleCscDeviceAddress)
        assertEquals(850, stored.wheelCircumferenceMm)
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
        assertTrue(viewModel.uiState.value.telemetry.isMasterOutputEnabled)
        assertTrue(container.audioTrackPlayer.isOutputGateOpen)

        audioManager.mode = AudioManager.MODE_IN_CALL
        assertTrue(viewModel.uiState.value.isSafetyMuted)
        assertEquals(SafetyMuteReason.PHONE_CALL, viewModel.uiState.value.effectiveSafetyMuteReason)
        assertFalse(viewModel.uiState.value.telemetry.isMasterOutputEnabled)
        assertFalse(container.audioTrackPlayer.isOutputGateOpen)

        // Call ends (MODE_NORMAL) -> MUST stay muted until explicit resume!
        audioManager.mode = AudioManager.MODE_NORMAL
        assertTrue(viewModel.uiState.value.isSafetyMuted)
        assertEquals(SafetyMuteReason.PHONE_CALL, viewModel.uiState.value.effectiveSafetyMuteReason)
        assertFalse(viewModel.uiState.value.telemetry.isMasterOutputEnabled)
        assertFalse(container.audioTrackPlayer.isOutputGateOpen)

        viewModel.onClearSafetyMute()
        assertFalse(viewModel.uiState.value.isSafetyMuted)
        assertTrue(viewModel.uiState.value.telemetry.isMasterOutputEnabled)
        assertTrue(container.audioTrackPlayer.isOutputGateOpen)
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
        viewModel.onPeakSpeedChange(42)
        viewModel.onPeakSpeedChange(101)
        viewModel.onSoundResponseCurveChange(SoundResponseCurve.GRADUAL)
        viewModel.onVolumeFollowsPeakSpeedChange(true)
        viewModel.onToggleSamsungGuide()
        viewModel.onOpenSoundSettings()

        val state = viewModel.uiState.value
        assertEquals(22f, state.telemetry.simulatorTargetKmh, 0.01f)
        assertEquals(42, state.telemetry.audioSettings.peakSpeedKmh)
        assertEquals(42, viewModel.telemetrySlice.value.peakSpeedKmh)
        assertEquals(SoundResponseCurve.GRADUAL, state.telemetry.audioSettings.soundResponseCurve)
        assertEquals(SoundResponseCurve.GRADUAL, viewModel.telemetrySlice.value.soundResponseCurve)
        assertTrue(state.telemetry.audioSettings.volumeFollowsPeakSpeed)
        assertEquals(42, viewModel.slowShellState.value.toModeAndSimulatorSlice().peakSpeedKmh)
        assertTrue(state.telemetry.simulatorTunnelStale)
        assertTrue(state.allowPhoneSpeakerPreview)
        assertEquals(ExhaustPreset.SF_CYBER_PULSE, state.activePreset)
        assertEquals(VolumeMode.NIGHT, state.activeVolumeMode)
        assertEquals(0.55f, state.activeVolume, 0.01f)
        assertEquals(HighSpeedTaperMode.STANDARD_TAPER, state.activeHighSpeedTaper)
        assertFalse(state.samsungGuideExpanded)
        assertEquals(1, openedSoundSettings)

        viewModel.onPeakSpeedChange(100)
        assertEquals(100, viewModel.uiState.value.telemetry.audioSettings.peakSpeedKmh)
        assertEquals(100, viewModel.telemetrySlice.value.peakSpeedKmh)

        val stored = preferencesRepository.preferences.first()
        assertEquals(ExhaustPreset.SF_CYBER_PULSE, stored.preset)
        assertEquals(VolumeMode.NIGHT, stored.volumeMode)
        assertEquals(0.55f, stored.userVolume, 0.01f)
        assertEquals(HighSpeedTaperMode.STANDARD_TAPER, stored.highSpeedTaper)
        assertEquals(100, stored.peakSpeedKmh)
        assertEquals(SoundResponseCurve.GRADUAL, stored.soundResponseCurve)
        assertTrue(stored.volumeFollowsPeakSpeed)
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

        assertTrue(viewModel.uiState.value.preferences.allowUsbHeadsetAsExternal)
        assertEquals(listOf(45), viewModel.uiState.value.routingState.availableExternalOutputs.map { it.id })

        viewModel.onToggleAllowUsbHeadset(false)
        assertFalse(viewModel.uiState.value.preferences.allowUsbHeadsetAsExternal)
        assertTrue(viewModel.uiState.value.routingState.availableExternalOutputs.isEmpty())

        viewModel.onToggleAllowUsbHeadset(true)
        assertTrue(viewModel.uiState.value.preferences.allowUsbHeadsetAsExternal)
        assertEquals(listOf(45), viewModel.uiState.value.routingState.availableExternalOutputs.map { it.id })
    }

    @Test
    fun coldStartSyncAppliesPersistedAllowUsbHeadsetWithNullPreferredDeviceKey() = runBlocking {
        val usbHeadset = createTestAudioDevice(45, AudioDeviceInfo.TYPE_USB_HEADSET, "USB-C AUX")
        shadowOf(audioManager).setOutputDevices(listOf(usbHeadset))

        // Case 1: persisted true with preferredDeviceKey == null -> USB headset exposed on cold start
        val trueFile = File(tempFolder.newFolder("cold_usb_true"), "prefs.preferences_pb")
        val trueWriteScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val writeRepo = ExhaustPreferencesRepository(
                PreferenceDataStoreFactory.create(scope = trueWriteScope) { trueFile },
            )
            writeRepo.setPreferredDeviceKey(null)
            writeRepo.setAllowUsbHeadsetAsExternal(true)
            assertTrue(writeRepo.preferences.first().allowUsbHeadsetAsExternal)
            assertNull(writeRepo.preferences.first().preferredDeviceKey)
        } finally {
            trueWriteScope.cancel()
        }

        val trueReadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val trueContainer = EvExhaustAppContainer.createDefault(
            context = appContext,
            config = EvExhaustContainerConfig(
                sinkFactory = { FakeAudioSink() },
                tickDispatcher = Dispatchers.Unconfined,
                preferencesRepository = ExhaustPreferencesRepository(
                    PreferenceDataStoreFactory.create(scope = trueReadScope) { trueFile },
                ),
                audioManager = audioManager,
            ),
        )
        try {
            val vmTrue = EvExhaustViewModel(container = trueContainer)
            val settled = withTimeout(3_000L) {
                vmTrue.uiState.first { state ->
                    state.preferences.allowUsbHeadsetAsExternal &&
                        state.routingState.availableExternalOutputs.map { it.id } == listOf(45)
                }
            }
            assertNull(settled.preferences.preferredDeviceKey)
            assertEquals(listOf(45), settled.routingState.availableExternalOutputs.map { it.id })
            assertEquals(
                listOf(45),
                trueContainer.routingController.state.value.availableExternalOutputs.map { it.id },
            )
        } finally {
            trueContainer.close()
            trueReadScope.cancel()
        }

        // Case 2: persisted false with preferredDeviceKey == null -> USB headset stays excluded
        val falseFile = File(tempFolder.newFolder("cold_usb_false"), "prefs.preferences_pb")
        val falseWriteScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val writeRepo = ExhaustPreferencesRepository(
                PreferenceDataStoreFactory.create(scope = falseWriteScope) { falseFile },
            )
            writeRepo.setPreferredDeviceKey(null)
            writeRepo.setAllowUsbHeadsetAsExternal(false)
            writeRepo.setSamsungGuideDismissed(true)
            assertFalse(writeRepo.preferences.first().allowUsbHeadsetAsExternal)
        } finally {
            falseWriteScope.cancel()
        }

        val falseReadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val falseContainer = EvExhaustAppContainer.createDefault(
            context = appContext,
            config = EvExhaustContainerConfig(
                sinkFactory = { FakeAudioSink() },
                tickDispatcher = Dispatchers.Unconfined,
                preferencesRepository = ExhaustPreferencesRepository(
                    PreferenceDataStoreFactory.create(scope = falseReadScope) { falseFile },
                ),
                audioManager = audioManager,
            ),
        )
        try {
            val vmFalse = EvExhaustViewModel(container = falseContainer)
            val settledFalse = withTimeout(3_000L) {
                vmFalse.uiState.first { state -> state.preferences.samsungGuideDismissed }
            }
            assertFalse(settledFalse.preferences.allowUsbHeadsetAsExternal)
            assertTrue(settledFalse.routingState.availableExternalOutputs.isEmpty())
            assertTrue(falseContainer.routingController.state.value.availableExternalOutputs.isEmpty())
        } finally {
            falseContainer.close()
            falseReadScope.cancel()
        }
    }

    @Test
    fun neonGreenDefaultAndAccentChangesLeaveVolumeModeUnchanged() = runBlocking {
        val viewModel = EvExhaustViewModel(container = container)
        assertEquals(CockpitAccentPreset.NEON_GREEN, viewModel.uiState.value.activeAccentPreset)
        assertEquals(CockpitAccentPreset.NEON_GREEN, viewModel.slowShellState.value.activeAccentPreset)
        viewModel.onToggleVolumeMode(VolumeMode.NIGHT)
        assertEquals(VolumeMode.NIGHT, viewModel.uiState.value.activeVolumeMode)

        viewModel.onSelectAccentPreset(CockpitAccentPreset.AMBER_ORANGE)
        assertEquals(CockpitAccentPreset.AMBER_ORANGE, viewModel.uiState.value.activeAccentPreset)
        assertEquals(CockpitAccentPreset.AMBER_ORANGE, viewModel.slowShellState.value.activeAccentPreset)
        assertEquals(VolumeMode.NIGHT, viewModel.uiState.value.activeVolumeMode)
        assertEquals(VolumeMode.NIGHT, container.rideSessionCoordinator.telemetry.value.audioSettings.volumeMode)

        val stored = preferencesRepository.preferences.first()
        assertEquals(CockpitAccentPreset.AMBER_ORANGE, stored.accentPreset)
        assertEquals(VolumeMode.NIGHT, stored.volumeMode)
    }

    @Test
    fun allFourAccentPresetsUpdateStateAndPersistCleanly() = runBlocking {
        val viewModel = EvExhaustViewModel(container = container)
        assertEquals(4, CockpitAccentPreset.entries.size)

        for (preset in CockpitAccentPreset.entries) {
            viewModel.onSelectAccentPreset(preset)
            assertEquals(preset, viewModel.uiState.value.activeAccentPreset)
            assertEquals(preset, viewModel.slowShellState.value.activeAccentPreset)
            assertEquals(preset, preferencesRepository.preferences.first().accentPreset)
        }
    }

    @Test
    fun idleEngineSoundTogglePersistsUpdatesPipelineAndRespectsSnapshotGuards() = runBlocking {
        val viewModel = EvExhaustViewModel(container = container)

        assertFalse(viewModel.uiState.value.isIdleEngineSoundEnabled)
        assertFalse(container.rideSessionCoordinator.telemetry.value.audioSettings.idleEngineSoundEnabled)

        viewModel.onToggleIdleEngineSound(true)
        assertTrue(viewModel.uiState.value.isIdleEngineSoundEnabled)
        assertTrue(preferencesRepository.preferences.first().idleEngineSoundEnabled)
        assertTrue(container.rideSessionCoordinator.telemetry.value.audioSettings.idleEngineSoundEnabled)

        val enabledSettings = AudioControlSettings(idleEngineSoundEnabled = true)
        assertTrue(
            enabledSettings.toLiveSnapshot(MotionTelemetry.stopped(), masterOutputEnabled = true)
                .idleEngineSoundEnabled,
        )
        assertFalse(
            enabledSettings.toLiveSnapshot(MotionTelemetry.stopped(), masterOutputEnabled = false)
                .idleEngineSoundEnabled,
        )
        assertFalse(
            enabledSettings.toLiveSnapshot(
                MotionTelemetry.stopped().copy(isStale = true),
                masterOutputEnabled = true,
            ).idleEngineSoundEnabled,
        )
        assertFalse(enabledSettings.toSilencedSnapshot().idleEngineSoundEnabled)
    }

    @Test
    fun simulatorPanelToggleFlipsAndBannerSwitchExpandsPanel() {
        val viewModel = EvExhaustViewModel(container = container)

        assertTrue(viewModel.uiState.value.simulatorPanelExpanded)
        viewModel.onToggleSimulatorPanel()
        assertFalse(viewModel.uiState.value.simulatorPanelExpanded)
        viewModel.onToggleSimulatorPanel()
        assertTrue(viewModel.uiState.value.simulatorPanelExpanded)

        viewModel.onToggleSimulatorPanel()
        assertFalse(viewModel.uiState.value.simulatorPanelExpanded)
        viewModel.onSwitchToSimulatorFromBanner()
        assertEquals(RideMode.SIMULATOR, viewModel.uiState.value.selectedMode)
        assertTrue(viewModel.uiState.value.simulatorPanelExpanded)
    }

    @Test
    fun safetyMuteTakesPrecedenceOverSimulatorPhoneSpeakerPreviewLabel() {
        val safetyStateMuted = RiderDashboardUiState(
            selectedMode = RideMode.SIMULATOR,
            allowPhoneSpeakerPreview = true,
            telemetry = RideUiTelemetry(
                mode = RideMode.SIMULATOR,
                isRunning = true,
                isExternalRouteAllowed = true,
            ),
            safetyState = SafetyAudioState(isSafetyMuted = true, reason = SafetyMuteReason.PHONE_CALL),
        )
        assertEquals("출력 차단됨", routeVerificationLabel(safetyStateMuted))
        assertTrue(safetyStateMuted.showSafetyOrRouteBanner)
        assertFalse(safetyStateMuted.toCockpitTelemetrySlice().isPhoneSpeakerPreviewActive)
        assertEquals("출력 차단됨", safetyStateMuted.toCockpitTelemetrySlice().routeStatusLabel)

        val telemetryMuted = RiderDashboardUiState(
            selectedMode = RideMode.SIMULATOR,
            allowPhoneSpeakerPreview = true,
            telemetry = RideUiTelemetry(
                mode = RideMode.SIMULATOR,
                isRunning = true,
                isSafetyMuted = true,
                safetyMuteReason = SafetyMuteReason.PHONE_CALL.name,
                isExternalRouteAllowed = true,
            ),
            safetyState = SafetyAudioState(isSafetyMuted = false, reason = SafetyMuteReason.NONE),
        )
        assertEquals("출력 차단됨", routeVerificationLabel(telemetryMuted))
        assertTrue(telemetryMuted.showSafetyOrRouteBanner)
        assertFalse(telemetryMuted.toCockpitTelemetrySlice().isPhoneSpeakerPreviewActive)
    }

    @Test
    fun slowShellStateDoesNotEmitAcross120Fast50HzTicksWhileTrackingSlowChangesAndSlices() = runBlocking {
        var nowNanos = 1_000_000_000L
        val tickDispatcher = StandardTestDispatcher()
        val isolatedPrefsFile = File(tempFolder.newFolder("slow_shell_prefs"), "prefs.preferences_pb")
        val isolatedScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val isolatedContainer = EvExhaustAppContainer.createDefault(
            context = appContext,
            config = EvExhaustContainerConfig(
                sinkFactory = { FakeAudioSink() },
                clock = MonotonicClock { nowNanos },
                tickDispatcher = tickDispatcher,
                preferencesRepository = ExhaustPreferencesRepository(
                    PreferenceDataStoreFactory.create(scope = isolatedScope) { isolatedPrefsFile },
                ),
                audioManager = audioManager,
            ),
        )

        try {
            val viewModel = EvExhaustViewModel(container = isolatedContainer)
            viewModel.onSelectMode(RideMode.SIMULATOR)
            viewModel.onTogglePhoneSpeakerPreview(true)
            viewModel.onToggleStartStop()
            // Warm up 20 ticks (400 ms) at 20 km/h to pass unmute hold hysteresis into MOVING, then target 60 km/h.
            viewModel.onSimulatorSpeedChange(20f)
            repeat(20) {
                nowNanos += STEP_20MS_NANOS
                isolatedContainer.rideSessionCoordinator.stepOnce(nowNanos)
            }
            assertEquals(MotionState.MOVING, viewModel.uiState.value.telemetry.motionTelemetry.motionState)
            viewModel.onSimulatorSpeedChange(60f)

            var uiEmissions = 0
            var slowEmissions = 0
            var sliceEmissions = 0
            val collectorScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
            val uiJob = collectorScope.launch { viewModel.uiState.collect { uiEmissions++ } }
            val slowJob = collectorScope.launch { viewModel.slowShellState.collect { slowEmissions++ } }
            val sliceJob = collectorScope.launch { viewModel.telemetrySlice.collect { sliceEmissions++ } }
            try {
                val uiBefore = uiEmissions
                val slowBefore = slowEmissions
                val sliceBefore = sliceEmissions

                // Drive 120 deterministic 50 Hz ticks + synth blocks while speed/RPM/throttle climb toward 60 km/h.
                val pcmBlock = ShortArray(480)
                repeat(120) {
                    nowNanos += STEP_20MS_NANOS
                    isolatedContainer.rideSessionCoordinator.stepOnce(nowNanos)
                    isolatedContainer.synthEngine.renderBlock(pcmBlock, pcmBlock.size)
                }
                // One more stepOnce reads updated synthEngine.currentRpm/currentGear into telemetry.
                nowNanos += STEP_20MS_NANOS
                isolatedContainer.rideSessionCoordinator.stepOnce(nowNanos)

                val uiDelta = uiEmissions - uiBefore
                val slowDelta = slowEmissions - slowBefore
                val sliceDelta = sliceEmissions - sliceBefore

                assertTrue("Expected uiState to track fast ticks, got $uiDelta", uiDelta >= 100)
                assertTrue("Expected telemetrySlice to track fast ticks, got $sliceDelta", sliceDelta >= 100)
                assertEquals(
                    "Expected slowShellState to emit 0 times across 120 fast-only ticks, got $slowDelta",
                    0,
                    slowDelta,
                )

                val finalSlice = viewModel.telemetrySlice.value
                assertTrue("Expected final speed > 55 km/h, got ${finalSlice.speedKmh}", finalSlice.speedKmh > 55f)
                assertTrue("Expected positive RPM, got ${finalSlice.currentRpm}", finalSlice.currentRpm > 0f)
                assertEquals(finalSlice.speedKmh, viewModel.uiState.value.telemetry.motionTelemetry.speedKmh, 0.001f)

                // Slow shell change MUST emit on slowShellState.
                val slowBeforeToggle = slowEmissions
                viewModel.onToggleSimulatorPanel()
                assertEquals(slowBeforeToggle + 1, slowEmissions)
                assertFalse(viewModel.slowShellState.value.simulatorPanelExpanded)

                // Verify all remaining slice mappers.
                val sampleState = viewModel.slowShellState.value.copy(
                    routingState = AudioRoutingState(
                        verificationState = RouteVerificationState.VERIFIED_EXTERNAL,
                        routedDeviceName = "JBL Flip 6",
                    ),
                )
                assertEquals(sampleState.isRunning, sampleState.toRiderDockSlice().isRunning)
                assertEquals(sampleState.activeAccentPreset, sampleState.toPresetAndTuningSlice().accentPreset)
                assertEquals(sampleState.simulatorPanelExpanded, sampleState.toModeAndSimulatorSlice().simulatorPanelExpanded)
                assertEquals("실내 미리듣기(폰 스피커) · JBL Flip 6", sampleState.toAudioRoutingSlice().routeStatusSummary)
                val externalRouteState = sampleState.copy(
                    selectedMode = RideMode.GPS_RIDE,
                    allowPhoneSpeakerPreview = false,
                )
                assertEquals("외부 스피커 확인됨 · JBL Flip 6", externalRouteState.toAudioRoutingSlice().routeStatusSummary)
            } finally {
                uiJob.cancel()
                slowJob.cancel()
                sliceJob.cancel()
                collectorScope.cancel()
            }
        } finally {
            isolatedContainer.close()
            isolatedScope.cancel()
        }
    }

    @Test
    fun outputBoostDefaultsTo2xAndPersistsCustomMultiplier1xTo5xToDataStoreAndAudioSettings() = runBlocking {
        val viewModel = EvExhaustViewModel(container = container)
        assertEquals(2.0f, viewModel.uiState.value.activeOutputBoostMultiplier, 0.001f)
        assertEquals(2.0f, container.telemetry.value.audioSettings.outputBoostMultiplier, 0.001f)

        viewModel.onOutputBoostMultiplierChange(1.0f)
        assertEquals(1.0f, viewModel.uiState.value.activeOutputBoostMultiplier, 0.001f)
        assertEquals(1.0f, container.telemetry.value.audioSettings.outputBoostMultiplier, 0.001f)
        assertEquals(1.0f, preferencesRepository.preferences.first().outputBoostMultiplier, 0.001f)

        viewModel.onOutputBoostMultiplierChange(3.5f)
        assertEquals(3.5f, viewModel.uiState.value.activeOutputBoostMultiplier, 0.001f)
        assertEquals(3.5f, container.telemetry.value.audioSettings.outputBoostMultiplier, 0.001f)
        assertEquals(3.5f, preferencesRepository.preferences.first().outputBoostMultiplier, 0.001f)

        viewModel.onOutputBoostMultiplierChange(5.0f)
        assertEquals(5.0f, viewModel.uiState.value.activeOutputBoostMultiplier, 0.001f)
        assertEquals(5.0f, container.telemetry.value.audioSettings.outputBoostMultiplier, 0.001f)
        assertEquals(5.0f, preferencesRepository.preferences.first().outputBoostMultiplier, 0.001f)
    }

    @Test
    fun auxToggleAndDeviceSelectAutoClearUnverifiedLatchButNeverClearPhoneCallLatch() {
        val usbAux = createTestAudioDevice(55, AudioDeviceInfo.TYPE_USB_HEADSET, "Samsung USB-C AUX")
        val builtInSpeaker = createTestAudioDevice(56, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Phone Speaker")
        shadowOf(audioManager).setOutputDevices(listOf(builtInSpeaker, usbAux))

        val viewModel = EvExhaustViewModel(container = container)
        viewModel.onSelectMode(RideMode.SIMULATOR)
        viewModel.onToggleStartStop()

        // 1. Disable USB headset toggle, route to USB-C AUX -> blocked & latched UNVERIFIED_OR_MISMATCHED_ROUTE.
        viewModel.onToggleAllowUsbHeadset(false)
        fakeSink.fakeRouting.emitRoutingChanged(usbAux)
        assertTrue(viewModel.uiState.value.isSafetyMuted)
        assertEquals(SafetyMuteReason.UNVERIFIED_OR_MISMATCHED_ROUTE, viewModel.uiState.value.effectiveSafetyMuteReason)
        assertFalse(container.audioTrackPlayer.isOutputGateOpen)
        assertTrue(viewModel.uiState.value.toAudioRoutingSlice().routeDiagnosticLine.contains("USB_HEADSET"))
        assertTrue(viewModel.uiState.value.toAudioRoutingSlice().routeDiagnosticLine.contains("outputGateOpen=false"))

        // Enabling USB headset toggle auto-clears the route latch and immediately opens the gate.
        viewModel.onToggleAllowUsbHeadset(true)
        assertFalse(viewModel.uiState.value.isSafetyMuted)
        assertEquals(RouteVerificationState.VERIFIED_EXTERNAL, viewModel.uiState.value.routingState.verificationState)
        assertTrue(container.audioTrackPlayer.isOutputGateOpen)
        assertTrue(viewModel.uiState.value.toAudioRoutingSlice().routeDiagnosticLine.contains("VERIFIED_EXTERNAL"))
        assertTrue(viewModel.uiState.value.toAudioRoutingSlice().routeDiagnosticLine.contains("outputGateOpen=true"))

        // 2. Built-in speaker latches UNVERIFIED_OR_MISMATCHED_ROUTE; selecting already-routed AUX clears latch with no deadlock.
        fakeSink.fakeRouting.emitRoutingChanged(builtInSpeaker)
        assertTrue(viewModel.uiState.value.isSafetyMuted)
        assertFalse(container.audioTrackPlayer.isOutputGateOpen)

        fakeSink.fakeRouting.setRoutedDeviceWithoutCallback(usbAux)
        viewModel.onSelectOutputDevice(55)
        assertEquals(RouteVerificationState.VERIFIED_EXTERNAL, viewModel.uiState.value.routingState.verificationState)
        assertFalse(viewModel.uiState.value.isSafetyMuted)
        assertTrue(container.audioTrackPlayer.isOutputGateOpen)

        // 3. During PHONE_CALL, neither USB toggle nor output selection clears PHONE_CALL latch.
        audioManager.mode = AudioManager.MODE_IN_CALL
        assertTrue(viewModel.uiState.value.isSafetyMuted)
        assertEquals(SafetyMuteReason.PHONE_CALL, viewModel.uiState.value.effectiveSafetyMuteReason)
        assertFalse(container.audioTrackPlayer.isOutputGateOpen)

        viewModel.onToggleAllowUsbHeadset(true)
        viewModel.onSelectOutputDevice(55)
        assertTrue(viewModel.uiState.value.isSafetyMuted)
        assertEquals(SafetyMuteReason.PHONE_CALL, viewModel.uiState.value.effectiveSafetyMuteReason)
        assertFalse(container.audioTrackPlayer.isOutputGateOpen)
    }

    @Test
    fun outdoorMaxLoudnessTogglePersistsAndUpdatesLiveAudioTrackLoudnessPolicy() = runBlocking {
        val btSpeaker = createTestAudioDevice(80, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "JBL Outdoor")
        shadowOf(audioManager).setOutputDevices(listOf(btSpeaker))
        val viewModel = EvExhaustViewModel(container = container)

        assertFalse(viewModel.uiState.value.activeOutdoorMaxLoudnessEnabled)
        viewModel.onSelectMode(RideMode.SIMULATOR)
        viewModel.onOutputBoostMultiplierChange(5.0f)
        viewModel.onSpeakerProfileChange(SpeakerProfile.COMPACT_EXTERNAL)
        viewModel.onToggleStartStop()
        fakeSink.fakeRouting.emitRoutingChanged(btSpeaker)
        assertEquals(300, fakeSink.appliedBoostGainsMb.last())

        viewModel.onOutdoorMaxLoudnessEnabledChange(true)
        assertTrue(viewModel.uiState.value.activeOutdoorMaxLoudnessEnabled)
        assertTrue(container.preferencesRepository.preferences.first().outdoorMaxLoudnessEnabled)
        assertEquals(1400, fakeSink.appliedBoostGainsMb.last())

        viewModel.onSpeakerProfileChange(SpeakerProfile.HEADPHONES_HELMET)
        assertEquals(0, fakeSink.appliedBoostGainsMb.last())

        viewModel.onSpeakerProfileChange(SpeakerProfile.COMPACT_EXTERNAL)
        assertEquals(1400, fakeSink.appliedBoostGainsMb.last())

        viewModel.onOutdoorMaxLoudnessEnabledChange(false)
        assertFalse(viewModel.uiState.value.activeOutdoorMaxLoudnessEnabled)
        assertFalse(container.preferencesRepository.preferences.first().outdoorMaxLoudnessEnabled)
        assertEquals(300, fakeSink.appliedBoostGainsMb.last())
    }

    @Test
    fun odometerPersistsWithoutDoubleCountingAcrossViewModelRecreationAndNeverDropsBackwards() = runBlocking {
        var nowNanos = 1_000_000_000L
        val prefsFile = File(tempFolder.newFolder("odo_recreate_prefs"), "prefs.preferences_pb")
        val localScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val localDataStore = PreferenceDataStoreFactory.create(scope = localScope) { prefsFile }
        val localRepo = ExhaustPreferencesRepository(localDataStore)
        val localContainer = EvExhaustAppContainer.createDefault(
            context = appContext,
            config = EvExhaustContainerConfig(
                sinkFactory = { FakeAudioSink() },
                clock = MonotonicClock { nowNanos },
                tickDispatcher = Dispatchers.Default,
                preferencesRepository = localRepo,
                audioManager = audioManager,
            ),
        )
        try {
            val vm1 = EvExhaustViewModel(container = localContainer)
            val observedOdo = java.util.Collections.synchronizedList(mutableListOf<Float>())
            val odoJob = launch(Dispatchers.Default) {
                localContainer.liveOdometerKm.collect { observedOdo += it }
            }

            assertEquals(com.evexhaust.android.session.SessionError.NONE, localContainer.startSession(RideMode.SIMULATOR))
            localContainer.setSimulatorTargetKmh(60f)
            repeat(550) {
                nowNanos += STEP_20MS_NANOS
                localContainer.rideSessionCoordinator.stepOnce(nowNanos)
            }
            localContainer.stopSession()

            val tripKm = localContainer.telemetry.value.tripDistanceKm
            val persistedAfterStop = kotlinx.coroutines.withTimeout(5_000L) {
                localRepo.odometerKm.first { kotlin.math.abs(it - tripKm) < 0.005f }
            }
            val liveAfterStop = kotlinx.coroutines.withTimeout(5_000L) {
                localContainer.liveOdometerKm.first { kotlin.math.abs(it - tripKm) < 0.005f }
            }
            assertTrue("Expected persisted odometer > 0.12 km, got $persistedAfterStop", persistedAfterStop > 0.12f)
            assertEquals("Live odometer must match trip after clean stop", tripKm, liveAfterStop, 0.005f)
            assertEquals("Persisted odometer must match live odometer after stop", liveAfterStop, persistedAfterStop, 0.005f)

            val snapshot = synchronized(observedOdo) { observedOdo.toList() }
            for (i in 1 until snapshot.size) {
                assertTrue(
                    "Displayed odometer dropped backwards from ${snapshot[i - 1]} to ${snapshot[i]}",
                    snapshot[i] + 0.0001f >= snapshot[i - 1],
                )
            }

            val vm2 = EvExhaustViewModel(container = localContainer)
            val persistedAfterReopen = localRepo.odometerKm.first()
            assertEquals(
                "Recreating EvExhaustViewModel must not double-count persisted odometer",
                persistedAfterStop,
                persistedAfterReopen,
                0.001f,
            )
            val vm2Odo = kotlinx.coroutines.withTimeout(5_000L) {
                vm2.telemetrySlice.first { kotlin.math.abs(it.odometerKm - persistedAfterStop) < 0.005f }.odometerKm
            }
            val vm1Odo = kotlinx.coroutines.withTimeout(5_000L) {
                vm1.telemetrySlice.first { kotlin.math.abs(it.odometerKm - persistedAfterStop) < 0.005f }.odometerKm
            }
            assertEquals(persistedAfterStop, vm2Odo, 0.005f)
            assertEquals(persistedAfterStop, vm1Odo, 0.005f)
            odoJob.cancel()
        } finally {
            localContainer.close()
            localScope.cancel()
        }
    }

    @Test
    fun odometerFlushesOver100MetersDoNotReemitSlowShellStateOrPreferences() = runBlocking {
        var nowNanos = 1_000_000_000L
        val prefsFile = File(tempFolder.newFolder("odo_isolation_prefs"), "prefs.preferences_pb")
        val localScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val localDataStore = PreferenceDataStoreFactory.create(scope = localScope) { prefsFile }
        val localRepo = ExhaustPreferencesRepository(localDataStore)
        val localContainer = EvExhaustAppContainer.createDefault(
            context = appContext,
            config = EvExhaustContainerConfig(
                sinkFactory = { FakeAudioSink() },
                clock = MonotonicClock { nowNanos },
                tickDispatcher = Dispatchers.Unconfined,
                preferencesRepository = localRepo,
                audioManager = audioManager,
            ),
        )
        try {
            val viewModel = EvExhaustViewModel(container = localContainer)
            assertEquals(com.evexhaust.android.session.SessionError.NONE, localContainer.startSession(RideMode.SIMULATOR))
            localContainer.setSimulatorTargetKmh(60f)
            repeat(50) {
                nowNanos += STEP_20MS_NANOS
                localContainer.rideSessionCoordinator.stepOnce(nowNanos)
            }

            val shellEmissions = mutableListOf<RiderDashboardUiState>()
            val prefEmissions = mutableListOf<com.evexhaust.android.storage.ExhaustPreferences>()
            val shellJob = launch(Dispatchers.Unconfined) {
                viewModel.slowShellState.collect { shellEmissions += it }
            }
            val prefJob = launch(Dispatchers.Unconfined) {
                localRepo.preferences.collect { prefEmissions += it }
            }
            val initialShellCount = shellEmissions.size
            val initialPrefCount = prefEmissions.size

            repeat(700) {
                nowNanos += STEP_20MS_NANOS
                localContainer.rideSessionCoordinator.stepOnce(nowNanos)
            }

            val persistedKm = kotlinx.coroutines.withTimeout(5_000L) {
                localRepo.odometerKm.first { it >= 0.1f }
            }
            val updatedSlice = kotlinx.coroutines.withTimeout(5_000L) {
                viewModel.telemetrySlice.first { it.odometerKm >= 0.1f }
            }
            assertTrue("Expected periodic odometer flush >= 0.10 km during 700 ticks, got $persistedKm", persistedKm >= 0.1f)
            assertTrue("telemetrySlice must expose updated live odometer >= 0.10 km, got ${updatedSlice.odometerKm}", updatedSlice.odometerKm >= 0.1f)
            assertEquals("slowShellState must not re-emit on odometer flushes", initialShellCount, shellEmissions.size)
            assertEquals("ExhaustPreferences flow must not re-emit on odometer flushes", initialPrefCount, prefEmissions.size)

            shellJob.cancel()
            prefJob.cancel()
        } finally {
            localContainer.close()
            localScope.cancel()
        }
    }

    companion object {
        private const val STEP_20MS_NANOS = 20_000_000L
    }
}
