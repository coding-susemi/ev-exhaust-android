package com.evexhaust.android.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HandlebarRemoteMode
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.MotionTelemetry
import com.avas.core.telemetry.OutputBoost
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.VolumeMode
import com.avas.core.telemetry.WheelCircumferencePreset
import com.evexhaust.android.audio.AudioRoutingState
import com.evexhaust.android.audio.SafetyAudioState
import com.evexhaust.android.bootstrap.EvExhaustAppContainer
import com.evexhaust.android.sensors.BleCscActionResult
import com.evexhaust.android.sensors.BleCscConnectionState
import com.evexhaust.android.service.ServiceLifecycleState
import com.evexhaust.android.service.StartGateResult
import com.evexhaust.android.session.AudioControlSettings
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.session.SessionError
import com.evexhaust.android.storage.CockpitAccentPreset
import com.evexhaust.android.storage.ExhaustPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private data class LocalUiFlags(
    val selectedMode: RideMode = RideMode.GPS_RIDE,
    val gpsPermissionDenied: Boolean = false,
    val gpsPermissionGranted: Boolean = false,
    val notificationPermissionDenied: Boolean = false,
    val blePermissionGranted: Boolean = false,
    val blePermissionDenied: Boolean = false,
    val samsungGuideExpanded: Boolean = true,
    val simulatorPanelExpanded: Boolean = true,
    val isClusterMode: Boolean = false,
)

private data class CoreRuntimeSnapshot(
    val telemetry: RideUiTelemetry,
    val routingState: AudioRoutingState,
    val safetyState: SafetyAudioState,
    val serviceLifecycleState: ServiceLifecycleState,
    val allowPhoneSpeakerPreview: Boolean,
    val outputGateOpen: Boolean,
)

private data class SlowTelemetryProjection(
    val mode: RideMode,
    val isRunning: Boolean,
    val isUserMuted: Boolean,
    val isSafetyMuted: Boolean,
    val isExternalRouteAllowed: Boolean,
    val sessionError: SessionError,
    val safetyMuteReason: String?,
    val simulatorTargetKmh: Float,
    val simulatorTunnelStale: Boolean,
    val motionState: MotionState,
    val isStale: Boolean,
    val isExhaustMotionAudible: Boolean,
)

private data class SlowRuntimeSnapshot(
    val slowTelemetry: SlowTelemetryProjection,
    val routingState: AudioRoutingState,
    val safetyState: SafetyAudioState,
    val serviceLifecycleState: ServiceLifecycleState,
    val allowPhoneSpeakerPreview: Boolean,
    val outputGateOpen: Boolean,
)

class EvExhaustViewModel(
    private val container: EvExhaustAppContainer,
    initialServiceStarter: ((RideMode) -> StartGateResult)? = null,
    initialSoundSettingsOpener: (() -> Unit)? = null,
) : ViewModel() {

    private val localFlags = MutableStateFlow(LocalUiFlags())
    private val latestPreferences = MutableStateFlow(ExhaustPreferences())
    private val persistedSessionTripKm = MutableStateFlow(0f)

    @Volatile
    private var serviceStarter: ((RideMode) -> StartGateResult)? = initialServiceStarter

    @Volatile
    private var soundSettingsOpener: (() -> Unit)? = initialSoundSettingsOpener

    private var appliedInitialPreferences = false

    init {
        onRefreshOutputDevices()
        viewModelScope.launch {
            container.preferencesRepository.preferences.collect { prefs ->
                latestPreferences.value = prefs
                applyPreferencesToContainer(prefs)
                if (!appliedInitialPreferences) {
                    appliedInitialPreferences = true
                    localFlags.update { it.copy(samsungGuideExpanded = !prefs.samsungGuideDismissed) }
                }
            }
        }
        viewModelScope.launch {
            var lastRunning = false
            container.telemetry.collect { telemetry ->
                val tripKm = telemetry.tripDistanceKm.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
                val persisted = persistedSessionTripKm.value
                if (tripKm + ODOMETER_RESET_EPSILON_KM < persisted) {
                    persistedSessionTripKm.value = 0f
                }
                val currentPersisted = persistedSessionTripKm.value
                val delta = (tripKm - currentPersisted).coerceAtLeast(0f)
                val stoppedNow = lastRunning && !telemetry.isRunning
                lastRunning = telemetry.isRunning
                if (delta >= ODOMETER_FLUSH_STEP_KM || (stoppedNow && delta >= ODOMETER_MIN_STOP_FLUSH_KM)) {
                    persistedSessionTripKm.value = currentPersisted + delta
                    container.preferencesRepository.addOdometerDistanceKm(delta)
                }
            }
        }
    }

    private val coreRuntime = combine(
        combine(
            container.telemetry,
            container.routingState,
            container.safetyState,
            container.serviceLifecycleState,
            container.allowPhoneSpeakerPreview,
        ) { telemetry, routing, safety, lifecycle, allowPreview ->
            CoreRuntimeSnapshot(telemetry, routing, safety, lifecycle, allowPreview, false)
        },
        container.outputGateOpen,
    ) { snapshot, gateOpen ->
        snapshot.copy(outputGateOpen = gateOpen)
    }

    val uiState: StateFlow<RiderDashboardUiState> = combine(
        combine(
            coreRuntime,
            latestPreferences,
            localFlags,
            container.bleScannedDevices,
            container.bleConnectionState,
        ) { runtime, prefs, flags, candidates, connection ->
            RiderDashboardUiState(
                selectedMode = flags.selectedMode,
                telemetry = runtime.telemetry,
                routingState = runtime.routingState,
                safetyState = runtime.safetyState,
                serviceLifecycleState = runtime.serviceLifecycleState,
                preferences = prefs,
                gpsPermissionDenied = flags.gpsPermissionDenied,
                gpsPermissionGranted = flags.gpsPermissionGranted,
                notificationPermissionDenied = flags.notificationPermissionDenied,
                blePermissionGranted = flags.blePermissionGranted,
                blePermissionDenied = flags.blePermissionDenied,
                bleScanCandidates = candidates,
                bleConnectionState = connection,
                allowPhoneSpeakerPreview = runtime.allowPhoneSpeakerPreview,
                audioOutputGateOpen = runtime.outputGateOpen,
                samsungGuideExpanded = flags.samsungGuideExpanded,
                simulatorPanelExpanded = flags.simulatorPanelExpanded,
                isClusterMode = flags.isClusterMode,
            )
        },
        persistedSessionTripKm,
    ) { state, persistedTrip ->
        state.copy(persistedSessionTripKm = persistedTrip)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = RiderDashboardUiState(
            telemetry = container.telemetry.value,
            routingState = container.routingState.value,
            safetyState = container.safetyState.value,
            serviceLifecycleState = container.serviceLifecycleState.value,
            preferences = latestPreferences.value,
            allowPhoneSpeakerPreview = container.allowPhoneSpeakerPreview.value,
            audioOutputGateOpen = container.outputGateOpen.value,
            simulatorPanelExpanded = localFlags.value.simulatorPanelExpanded,
            isClusterMode = localFlags.value.isClusterMode,
            persistedSessionTripKm = persistedSessionTripKm.value,
        ),
    )

    val telemetrySlice: StateFlow<CockpitTelemetrySlice> = uiState
        .map { it.toCockpitTelemetrySlice() }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = uiState.value.toCockpitTelemetrySlice(),
        )

    private val slowTelemetryFlow = container.telemetry
        .map { it.toSlowTelemetryProjection() }
        .distinctUntilChanged()

    private val slowRuntime = combine(
        combine(
            slowTelemetryFlow,
            container.routingState,
            container.safetyState,
            container.serviceLifecycleState,
            container.allowPhoneSpeakerPreview,
        ) { slowTelemetry, routing, safety, lifecycle, allowPreview ->
            SlowRuntimeSnapshot(slowTelemetry, routing, safety, lifecycle, allowPreview, false)
        },
        container.outputGateOpen,
    ) { snapshot, gateOpen ->
        snapshot.copy(outputGateOpen = gateOpen)
    }

    val slowShellState: StateFlow<RiderDashboardUiState> = combine(
        slowRuntime,
        latestPreferences,
        localFlags,
        container.bleScannedDevices,
        container.bleConnectionState,
    ) { runtime, prefs, flags, candidates, connection ->
        RiderDashboardUiState(
            selectedMode = flags.selectedMode,
            telemetry = runtime.slowTelemetry.toSlowRideUiTelemetry(),
            routingState = runtime.routingState,
            safetyState = runtime.safetyState,
            serviceLifecycleState = runtime.serviceLifecycleState,
            preferences = prefs,
            gpsPermissionDenied = flags.gpsPermissionDenied,
            gpsPermissionGranted = flags.gpsPermissionGranted,
            notificationPermissionDenied = flags.notificationPermissionDenied,
            blePermissionGranted = flags.blePermissionGranted,
            blePermissionDenied = flags.blePermissionDenied,
            bleScanCandidates = candidates,
            bleConnectionState = connection,
            allowPhoneSpeakerPreview = runtime.allowPhoneSpeakerPreview,
            audioOutputGateOpen = runtime.outputGateOpen,
            samsungGuideExpanded = flags.samsungGuideExpanded,
            simulatorPanelExpanded = flags.simulatorPanelExpanded,
            isClusterMode = flags.isClusterMode,
        )
    }.distinctUntilChanged().stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = RiderDashboardUiState(
            selectedMode = localFlags.value.selectedMode,
            telemetry = container.telemetry.value.toSlowTelemetryProjection().toSlowRideUiTelemetry(),
            routingState = container.routingState.value,
            safetyState = container.safetyState.value,
            serviceLifecycleState = container.serviceLifecycleState.value,
            preferences = latestPreferences.value,
            gpsPermissionDenied = localFlags.value.gpsPermissionDenied,
            gpsPermissionGranted = localFlags.value.gpsPermissionGranted,
            notificationPermissionDenied = localFlags.value.notificationPermissionDenied,
            bleScanCandidates = container.bleScannedDevices.value,
            bleConnectionState = container.bleConnectionState.value,
            allowPhoneSpeakerPreview = container.allowPhoneSpeakerPreview.value,
            audioOutputGateOpen = container.outputGateOpen.value,
            samsungGuideExpanded = localFlags.value.samsungGuideExpanded,
            simulatorPanelExpanded = localFlags.value.simulatorPanelExpanded,
            isClusterMode = localFlags.value.isClusterMode,
        ),
    )

    fun attachServiceStarter(starter: ((RideMode) -> StartGateResult)?) {
        serviceStarter = starter
    }

    fun attachSoundSettingsOpener(opener: (() -> Unit)?) {
        soundSettingsOpener = opener
    }

    fun onPermissionsUpdated(
        gpsGranted: Boolean,
        notificationGranted: Boolean,
        requiresNotificationPermission: Boolean,
    ) {
        localFlags.update { current ->
            current.copy(
                gpsPermissionGranted = gpsGranted,
                gpsPermissionDenied = if (gpsGranted) false else current.gpsPermissionDenied,
                notificationPermissionDenied = requiresNotificationPermission && !notificationGranted,
            )
        }
    }

    fun onRefreshOutputDevices() { container.routingController.refreshAvailableOutputs() }

    fun onBlePermissionUpdated(granted: Boolean, denied: Boolean = false) {
        localFlags.update {
            it.copy(
                blePermissionGranted = granted,
                blePermissionDenied = !granted && (denied || it.blePermissionDenied),
            )
        }
        if (!granted) onStopBleScan()
    }

    fun onToggleStartStop() {
        val current = uiState.value
        if (current.isActiveOrStarting) {
            stopActiveSession()
            return
        }

        val mode = current.selectedMode
        val starter = serviceStarter
        if (starter != null) {
            when (starter(mode)) {
                is StartGateResult.Started ->
                    localFlags.update { it.copy(gpsPermissionDenied = false) }
                StartGateResult.LocationPermissionMissing ->
                    localFlags.update {
                        it.copy(
                            selectedMode = RideMode.GPS_RIDE,
                            gpsPermissionDenied = true,
                            gpsPermissionGranted = false,
                        )
                    }
                StartGateResult.ActivityNotVisible,
                StartGateResult.NotOnMainThread,
                is StartGateResult.StartDenied -> Unit
            }
        } else if (container.startSession(mode) == SessionError.GPS_PERMISSION_MISSING) {
            localFlags.update {
                it.copy(
                    selectedMode = RideMode.GPS_RIDE,
                    gpsPermissionDenied = true,
                    gpsPermissionGranted = false,
                )
            }
        }
    }

    fun onSelectMode(mode: RideMode) {
        val current = uiState.value
        if (current.selectedMode == mode) return
        if (current.isActiveOrStarting) stopActiveSession()
        localFlags.update {
            it.copy(
                selectedMode = mode,
                gpsPermissionDenied = if (mode == RideMode.SIMULATOR) false else it.gpsPermissionDenied,
            )
        }
    }

    fun onSwitchToSimulatorFromBanner() {
        localFlags.update {
            it.copy(
                selectedMode = RideMode.SIMULATOR,
                gpsPermissionDenied = false,
                simulatorPanelExpanded = true,
            )
        }
    }

    fun onToggleSimulatorPanel() {
        localFlags.update { it.copy(simulatorPanelExpanded = !it.simulatorPanelExpanded) }
    }

    fun onEnterClusterMode() {
        localFlags.update { it.copy(isClusterMode = true) }
    }

    fun onExitClusterMode() {
        localFlags.update { it.copy(isClusterMode = false) }
    }

    fun onSimulatorSpeedChange(targetKmh: Float) {
        container.setSimulatorTargetKmh(targetKmh.coerceIn(0f, MAX_SIMULATOR_KMH))
    }

    fun onSimulatorTakeoffPulse() = container.triggerSimulatorTakeoffPulse()

    fun onSimulatorTunnelToggle(stale: Boolean) = container.setSimulatorTunnelStale(stale)

    fun onTogglePhoneSpeakerPreview(allowed: Boolean) = container.setAllowPhoneSpeakerPreview(allowed)

    fun onToggleAllowUsbHeadset(allowed: Boolean) {
        updateAudioPreferences { copy(allowUsbHeadsetAsExternal = allowed) }
        container.setAllowUsbHeadsetAsExternal(allowed)
        viewModelScope.launch { container.preferencesRepository.setAllowUsbHeadsetAsExternal(allowed) }
    }

    fun onSelectPreset(preset: ExhaustPreset) {
        updateAudioPreferences { copy(preset = preset) }
        viewModelScope.launch { container.preferencesRepository.setPreset(preset) }
    }

    fun onToggleVolumeMode(mode: VolumeMode) {
        updateAudioPreferences { copy(volumeMode = mode) }
        viewModelScope.launch { container.preferencesRepository.setVolumeMode(mode) }
    }

    fun onVolumeChange(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        updateAudioPreferences { copy(userVolume = clamped) }
        viewModelScope.launch { container.preferencesRepository.setUserVolume(clamped) }
    }

    fun onHighSpeedTaperChange(mode: HighSpeedTaperMode) {
        updateAudioPreferences { copy(highSpeedTaper = mode) }
        viewModelScope.launch { container.preferencesRepository.setHighSpeedTaper(mode) }
    }

    fun onSelectAccentPreset(preset: CockpitAccentPreset) {
        latestPreferences.update { it.copy(accentPreset = preset) }
        viewModelScope.launch { container.preferencesRepository.setAccentPreset(preset) }
    }

    fun onToggleIdleEngineSound(enabled: Boolean) {
        updateAudioPreferences { copy(idleEngineSoundEnabled = enabled) }
        viewModelScope.launch { container.preferencesRepository.setIdleEngineSound(enabled) }
    }

    fun onOutputBoostMultiplierChange(multiplier: Float) {
        val snapped = OutputBoost.snapToStep(multiplier)
        updateAudioPreferences { copy(outputBoostMultiplier = snapped) }
        viewModelScope.launch { container.preferencesRepository.setOutputBoostMultiplier(snapped) }
    }

    fun onOutdoorMaxLoudnessEnabledChange(enabled: Boolean) {
        updateAudioPreferences { copy(outdoorMaxLoudnessEnabled = enabled) }
        viewModelScope.launch { container.preferencesRepository.setOutdoorMaxLoudnessEnabled(enabled) }
    }

    fun onPeakSpeedChange(speed: Int) {
        if (speed !in SoundPeak.rangeKmh) return
        viewModelScope.launch { container.preferencesRepository.setPeakSpeedKmh(speed) }
    }

    fun onVirtualShiftEnabledChange(enabled: Boolean) {
        updateAudioPreferences { copy(virtualShiftEnabled = enabled) }
        viewModelScope.launch { container.preferencesRepository.setVirtualShiftEnabled(enabled) }
    }

    fun onShiftFeelModeChange(mode: ShiftFeelMode) {
        updateAudioPreferences { copy(shiftFeelMode = mode) }
        viewModelScope.launch { container.preferencesRepository.setShiftFeelMode(mode) }
    }

    fun onIgnitionCeremonyEnabledChange(enabled: Boolean) {
        updateAudioPreferences { copy(ignitionCeremonyEnabled = enabled) }
        viewModelScope.launch { container.preferencesRepository.setIgnitionCeremonyEnabled(enabled) }
    }

    fun onSpeakerProfileChange(profile: SpeakerProfile) {
        updateAudioPreferences { copy(speakerProfile = profile) }
        viewModelScope.launch { container.preferencesRepository.setSpeakerProfile(profile) }
    }

    fun onBleCscEnabledChange(enabled: Boolean) {
        if (!enabled) onStopBleScan()
        updateAudioPreferences { copy(bleCscEnabled = enabled) }
        viewModelScope.launch { container.preferencesRepository.setBleCscEnabled(enabled) }
    }

    fun onStartBleScan() {
        if (!latestPreferences.value.bleCscEnabled || !localFlags.value.blePermissionGranted) return
        // The adapter shares one state between discovery and the live ride's GATT connection.
        when (container.bleConnectionState.value) {
            is BleCscConnectionState.Connected, is BleCscConnectionState.Connecting,
            BleCscConnectionState.Scanning -> return
            else -> if (container.startBleCscScan() == BleCscActionResult.PermissionMissing) {
                onBlePermissionUpdated(granted = false, denied = true)
            }
        }
    }

    fun onStopBleScan() {
        if (container.bleCscAdapter.isScanning) container.stopBleCscScan()
    }

    fun onSelectBleDevice(address: String, name: String?) {
        if (!localFlags.value.blePermissionGranted || !latestPreferences.value.bleCscEnabled) return
        onStopBleScan()
        // RideSessionCoordinator owns GATT and connects the saved sensor only in a GPS ride.
        updateAudioPreferences { copy(bleCscDeviceAddress = address, bleCscDeviceName = name) }
        viewModelScope.launch { container.preferencesRepository.setBleCscDevice(address, name) }
    }

    fun onDisconnectBleDevice() {
        onStopBleScan()
        updateAudioPreferences { copy(bleCscDeviceAddress = null, bleCscDeviceName = null) }
        viewModelScope.launch { container.preferencesRepository.setBleCscDevice(null, null) }
    }

    fun onWheelCircumferenceMmChange(mm: Int) {
        if (mm !in WheelCircumferencePreset.MIN_MM..WheelCircumferencePreset.MAX_MM) return
        updateAudioPreferences { copy(wheelCircumferenceMm = mm) }
        viewModelScope.launch { container.preferencesRepository.setWheelCircumferenceMm(mm) }
    }

    fun onHandlebarRemoteModeChange(mode: HandlebarRemoteMode) {
        container.setHandlebarRemoteMode(mode)
        latestPreferences.update { it.copy(handlebarRemoteMode = mode) }
        viewModelScope.launch { container.preferencesRepository.setHandlebarRemoteMode(mode) }
    }

    fun onToggleMute() = container.toggleUserMute()

    fun onRequestResume() { container.requestResume() }

    fun onClearSafetyMute() = onRequestResume()

    fun onSelectOutputDevice(deviceId: Int?) {
        val matched = deviceId?.let { id ->
            container.routingController.listExternalOutputDevices().firstOrNull { it.id == id }
        }
        container.selectPreferredOutputDevice(matched)
        val deviceKey = matched?.let { "${it.type}:${it.productName?.toString().orEmpty().trim()}" }
        latestPreferences.update { it.copy(preferredDeviceKey = deviceKey) }
        viewModelScope.launch { container.preferencesRepository.setPreferredDeviceKey(deviceKey) }
    }

    fun onOpenSoundSettings() { soundSettingsOpener?.invoke() }

    fun onToggleSamsungGuide() {
        val nextExpanded = !localFlags.value.samsungGuideExpanded
        localFlags.update { it.copy(samsungGuideExpanded = nextExpanded) }
        viewModelScope.launch { container.preferencesRepository.setSamsungGuideDismissed(!nextExpanded) }
    }

    private fun stopActiveSession() {
        container.foregroundServiceGate.stop()
        if (container.telemetry.value.isRunning) container.stopSession()
    }

    private fun updateAudioPreferences(transform: ExhaustPreferences.() -> ExhaustPreferences) {
        val next = latestPreferences.value.transform()
        latestPreferences.value = next
        container.updateAudioSettings(next.toAudioControlSettings())
    }

    private fun applyPreferencesToContainer(prefs: ExhaustPreferences) {
        container.updateAudioSettings(prefs.toAudioControlSettings())
        container.setHandlebarRemoteMode(prefs.handlebarRemoteMode)
        container.setAllowUsbHeadsetAsExternal(prefs.allowUsbHeadsetAsExternal)
        val savedKey = prefs.preferredDeviceKey ?: return
        val matched = container.routingController.listExternalOutputDevices().firstOrNull { device ->
            "${device.type}:${device.productName?.toString().orEmpty().trim()}" == savedKey
        }
        if (matched != null && container.routingState.value.preferredDeviceId != matched.id) {
            container.selectPreferredOutputDevice(matched)
        }
    }

    private fun ExhaustPreferences.toAudioControlSettings(): AudioControlSettings =
        AudioControlSettings(
            preset = preset,
            volumeMode = volumeMode,
            userVolume = userVolume,
            highSpeedTaperMode = highSpeedTaper,
            peakSpeedKmh = peakSpeedKmh,
            idleEngineSoundEnabled = idleEngineSoundEnabled,
            outputBoostMultiplier = outputBoostMultiplier,
            virtualShiftEnabled = virtualShiftEnabled,
            shiftFeelMode = shiftFeelMode,
            ignitionCeremonyEnabled = ignitionCeremonyEnabled,
            speakerProfileEnabled = true,
            chassisResonanceEnabled = true,
            speakerProfile = speakerProfile,
            outdoorMaxLoudnessEnabled = outdoorMaxLoudnessEnabled,
            bleCscEnabled = bleCscEnabled,
            bleCscDeviceAddress = bleCscDeviceAddress,
            wheelCircumferenceMm = wheelCircumferenceMm,
        )

    class Factory(
        private val container: EvExhaustAppContainer,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(EvExhaustViewModel::class.java)) {
                "Unsupported ViewModel class: ${modelClass.name}"
            }
            return EvExhaustViewModel(container) as T
        }
    }

    companion object {
        const val MAX_SIMULATOR_KMH = 80f
        private const val ODOMETER_FLUSH_STEP_KM = 0.1f
        private const val ODOMETER_MIN_STOP_FLUSH_KM = 0.001f
        private const val ODOMETER_RESET_EPSILON_KM = 0.001f

        private fun RideUiTelemetry.toSlowTelemetryProjection(): SlowTelemetryProjection =
            SlowTelemetryProjection(
                mode = mode,
                isRunning = isRunning,
                isUserMuted = isUserMuted,
                isSafetyMuted = isSafetyMuted,
                isExternalRouteAllowed = isExternalRouteAllowed,
                sessionError = sessionError,
                safetyMuteReason = safetyMuteReason,
                simulatorTargetKmh = simulatorTargetKmh,
                simulatorTunnelStale = simulatorTunnelStale,
                motionState = motionTelemetry.motionState,
                isStale = motionTelemetry.isStale,
                isExhaustMotionAudible = motionTelemetry.isExhaustMotionAudible,
            )

        private fun SlowTelemetryProjection.toSlowRideUiTelemetry(): RideUiTelemetry =
            RideUiTelemetry(
                mode = mode,
                isRunning = isRunning,
                motionTelemetry = MotionTelemetry.stopped(sourceKind = mode.speedSourceKind()).copy(
                    motionState = motionState,
                    isStale = isStale,
                    isExhaustMotionAudible = isExhaustMotionAudible,
                ),
                isUserMuted = isUserMuted,
                isExternalRouteAllowed = isExternalRouteAllowed,
                isSafetyMuted = isSafetyMuted,
                safetyMuteReason = safetyMuteReason,
                sessionError = sessionError,
                simulatorTargetKmh = simulatorTargetKmh,
                simulatorTunnelStale = simulatorTunnelStale,
            )
    }
}
