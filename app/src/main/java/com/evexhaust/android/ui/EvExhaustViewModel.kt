package com.evexhaust.android.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.VolumeMode
import com.evexhaust.android.audio.AudioRoutingState
import com.evexhaust.android.audio.SafetyAudioState
import com.evexhaust.android.bootstrap.EvExhaustAppContainer
import com.evexhaust.android.service.ServiceLifecycleState
import com.evexhaust.android.service.StartGateResult
import com.evexhaust.android.session.AudioControlSettings
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.session.SessionError
import com.evexhaust.android.storage.ExhaustPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private data class LocalUiFlags(
    val selectedMode: RideMode = RideMode.GPS_RIDE,
    val gpsPermissionDenied: Boolean = false,
    val gpsPermissionGranted: Boolean = false,
    val notificationPermissionDenied: Boolean = false,
    val samsungGuideExpanded: Boolean = true,
)

private data class CoreRuntimeSnapshot(
    val telemetry: RideUiTelemetry,
    val routingState: AudioRoutingState,
    val safetyState: SafetyAudioState,
    val serviceLifecycleState: ServiceLifecycleState,
    val allowPhoneSpeakerPreview: Boolean,
)

class EvExhaustViewModel(
    private val container: EvExhaustAppContainer,
    initialServiceStarter: ((RideMode) -> StartGateResult)? = null,
    initialSoundSettingsOpener: (() -> Unit)? = null,
) : ViewModel() {

    private val localFlags = MutableStateFlow(LocalUiFlags())
    private val latestPreferences = MutableStateFlow(ExhaustPreferences())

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
    }

    private val coreRuntime = combine(
        container.telemetry,
        container.routingState,
        container.safetyState,
        container.serviceLifecycleState,
        container.allowPhoneSpeakerPreview,
    ) { telemetry, routing, safety, lifecycle, allowPreview ->
        CoreRuntimeSnapshot(telemetry, routing, safety, lifecycle, allowPreview)
    }

    val uiState: StateFlow<RiderDashboardUiState> = combine(
        coreRuntime,
        latestPreferences,
        localFlags,
    ) { runtime, prefs, flags ->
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
            allowPhoneSpeakerPreview = runtime.allowPhoneSpeakerPreview,
            samsungGuideExpanded = flags.samsungGuideExpanded,
        )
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
        localFlags.update { it.copy(selectedMode = RideMode.SIMULATOR, gpsPermissionDenied = false) }
    }

    fun onSimulatorSpeedChange(targetKmh: Float) {
        container.setSimulatorTargetKmh(targetKmh.coerceIn(0f, MAX_SIMULATOR_KMH))
    }

    fun onSimulatorTakeoffPulse() = container.triggerSimulatorTakeoffPulse()

    fun onSimulatorTunnelToggle(stale: Boolean) = container.setSimulatorTunnelStale(stale)

    fun onTogglePhoneSpeakerPreview(allowed: Boolean) = container.setAllowPhoneSpeakerPreview(allowed)

    fun onToggleAllowUsbHeadset(allowed: Boolean) {
        updateAudioPreferences { copy(allowUsbHeadsetAsExternal = allowed) }
        container.routingController.setAllowUsbHeadsetAsExternal(allowed)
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

    fun onTriggerChime() { container.triggerChime() }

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
        val savedKey = prefs.preferredDeviceKey ?: return
        val matched = container.routingController.listExternalOutputDevices().firstOrNull { device ->
            "${device.type}:${device.productName?.toString().orEmpty().trim()}" == savedKey
        }
        if (matched != null && container.routingState.value.preferredDeviceId != matched.id) {
            container.selectPreferredOutputDevice(matched)
        }
    }

    private fun ExhaustPreferences.toAudioControlSettings(): AudioControlSettings =
        AudioControlSettings(preset, volumeMode, userVolume, highSpeedTaper)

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
    }
}
