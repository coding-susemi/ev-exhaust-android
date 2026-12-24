package com.evexhaust.android.bootstrap

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import com.avas.core.dsp.ExhaustSynthEngine
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HandlebarRemoteMode
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.SynthControlSnapshot
import com.evexhaust.android.audio.AndroidAudioTrackSink
import com.evexhaust.android.audio.AudioRoutingController
import com.evexhaust.android.audio.AudioRoutingState
import com.evexhaust.android.audio.AudioSink
import com.evexhaust.android.audio.AudioTrackPlayer
import com.evexhaust.android.audio.PlaybackMode
import com.evexhaust.android.audio.RouteVerificationState
import com.evexhaust.android.audio.SafetyAudioGuard
import com.evexhaust.android.audio.SafetyAudioState
import com.evexhaust.android.sensors.AndroidBleCscAdapter
import com.evexhaust.android.sensors.AndroidGpsLocationAdapter
import com.evexhaust.android.sensors.AndroidImuSensorAdapter
import com.evexhaust.android.sensors.AndroidMonotonicClock
import com.evexhaust.android.sensors.BleCscActionResult
import com.evexhaust.android.sensors.BleCscConnectionState
import com.evexhaust.android.sensors.BleCscDeviceCandidate
import com.evexhaust.android.service.ForegroundServiceGate
import com.evexhaust.android.service.ForegroundServiceGateConfig
import com.evexhaust.android.service.HandlebarMediaSessionController
import com.evexhaust.android.service.NotificationStatusSnapshot
import com.evexhaust.android.service.ServiceLifecycleState
import com.evexhaust.android.session.AudioControlSettings
import com.evexhaust.android.session.RideMode
import com.evexhaust.android.session.RideSessionCoordinator
import com.evexhaust.android.session.RideSessionDependencies
import com.evexhaust.android.session.RideUiTelemetry
import com.evexhaust.android.session.SessionError
import com.evexhaust.android.storage.ExhaustPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class EvExhaustContainerConfig(
    val sinkFactory: () -> AudioSink = { AndroidAudioTrackSink() },
    val clock: MonotonicClock = AndroidMonotonicClock(),
    val tickDispatcher: CoroutineDispatcher = Dispatchers.Default,
    val gateConfig: ForegroundServiceGateConfig = ForegroundServiceGateConfig(),
    val preferencesRepository: ExhaustPreferencesRepository? = null,
    val gpsAdapter: AndroidGpsLocationAdapter? = null,
    val imuAdapter: AndroidImuSensorAdapter? = null,
    val bleCscAdapter: AndroidBleCscAdapter? = null,
    val audioManager: AudioManager? = null,
    val handlebarMediaSessionControllerFactory: ((Context) -> HandlebarMediaSessionController)? = null,
)

/**
 * Shared app-level container bridging AudioRoutingController, SafetyAudioGuard,
 * AudioTrackPlayer, RideSessionCoordinator, and ForegroundServiceGate.
 */
class EvExhaustAppContainer(
    context: Context,
    config: EvExhaustContainerConfig = EvExhaustContainerConfig(),
) {
    private val appContext = context.applicationContext
    private val controlLock = Any()
    private val appScope = CoroutineScope(SupervisorJob() + config.tickDispatcher)
    private val audioManager: AudioManager = config.audioManager
        ?: requireNotNull(appContext.getSystemService(AudioManager::class.java)) { "AudioManager unavailable" }
    private val handlebarMediaSessionControllerFactory: (Context) -> HandlebarMediaSessionController =
        config.handlebarMediaSessionControllerFactory ?: { ctx ->
            HandlebarMediaSessionController(ctx, config.clock)
        }

    val preferencesRepository: ExhaustPreferencesRepository by lazy {
        config.preferencesRepository ?: ExhaustPreferencesRepository.fromContext(appContext)
    }
    val synthEngine: ExhaustSynthEngine = ExhaustSynthEngine()
    val routingController: AudioRoutingController = AudioRoutingController(audioManager)
    val audioTrackPlayer: AudioTrackPlayer = AudioTrackPlayer(synthEngine, routingController, config.sinkFactory)
    val safetyAudioGuard: SafetyAudioGuard = SafetyAudioGuard(appContext, audioManager, routingController)
    val bleCscAdapter: AndroidBleCscAdapter = config.bleCscAdapter
        ?: AndroidBleCscAdapter(appContext, config.clock)
    val rideSessionCoordinator: RideSessionCoordinator = RideSessionCoordinator(
        dependencies = RideSessionDependencies(
            gpsAdapter = config.gpsAdapter ?: AndroidGpsLocationAdapter(appContext, config.clock),
            imuAdapter = config.imuAdapter ?: AndroidImuSensorAdapter(appContext, config.clock),
            exhaustSynthEngine = synthEngine,
            clock = config.clock,
            bleCscAdapter = bleCscAdapter,
        ),
        scope = appScope,
        tickDispatcher = config.tickDispatcher,
    )
    val foregroundServiceGate: ForegroundServiceGate = ForegroundServiceGate(config.gateConfig)

    private val mutableAllowPhoneSpeakerPreview = MutableStateFlow(false)
    private val mutableHandlebarRemoteMode = MutableStateFlow(HandlebarRemoteMode.OFF)
    val telemetry: StateFlow<RideUiTelemetry> = rideSessionCoordinator.telemetry
    val routingState: StateFlow<AudioRoutingState> = routingController.state
    val safetyState: StateFlow<SafetyAudioState> = safetyAudioGuard.state
    val serviceLifecycleState: StateFlow<ServiceLifecycleState> = foregroundServiceGate.lifecycleState
    val allowPhoneSpeakerPreview: StateFlow<Boolean> = mutableAllowPhoneSpeakerPreview.asStateFlow()
    val outputGateOpen: StateFlow<Boolean> = audioTrackPlayer.outputGateOpen
    val bleScannedDevices: StateFlow<List<BleCscDeviceCandidate>> = bleCscAdapter.scannedDevices
    val bleConnectionState: StateFlow<BleCscConnectionState> = bleCscAdapter.connectionState
    val handlebarRemoteMode: StateFlow<HandlebarRemoteMode> = mutableHandlebarRemoteMode.asStateFlow()

    private val odometerLock = Any()
    private var persistedBaseOdometerKm: Double = 0.0
    private var persistedSessionTripKm: Double = 0.0
    private var latestObservedTripKm: Double = 0.0
    private var lastOdometerRunning: Boolean = false
    private val mutableLiveOdometerKm = MutableStateFlow(0f)
    val liveOdometerKm: StateFlow<Float> = mutableLiveOdometerKm.asStateFlow()

    private val routingListener: (AudioRoutingState) -> Unit = { syncAudioPipeline() }
    private val safetyListener: (SafetyAudioState) -> Unit = { syncAudioPipeline() }

    init {
        audioTrackPlayer.bindSafetyGuard(safetyAudioGuard)
        routingController.addStateListener(routingListener)
        safetyAudioGuard.addStateListener(safetyListener)
        syncAudioPipeline()
        appScope.launch {
            rideSessionCoordinator.telemetry.collect { syncPlayerControlFromCoordinator() }
        }
        appScope.launch {
            val initialStored = try {
                preferencesRepository.odometerKm.first()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                0f
            }
            synchronized(odometerLock) {
                if (initialStored.isFinite() && initialStored.toDouble() > persistedBaseOdometerKm) {
                    persistedBaseOdometerKm = initialStored.toDouble()
                }
                recomputeLiveOdometerLocked()
            }
            rideSessionCoordinator.telemetry.collect { telemetry ->
                var deltaToFlush = 0.0
                synchronized(odometerLock) {
                    val tripKm = telemetry.tripDistanceKm
                        .takeIf { it.isFinite() }
                        ?.coerceAtLeast(0f)
                        ?.toDouble()
                        ?: 0.0
                    if (tripKm + ODOMETER_RESET_EPSILON_KM < persistedSessionTripKm) {
                        persistedSessionTripKm = 0.0
                    }
                    latestObservedTripKm = tripKm
                    val pending = (tripKm - persistedSessionTripKm).coerceAtLeast(0.0)
                    val stoppedNow = lastOdometerRunning && !telemetry.isRunning
                    lastOdometerRunning = telemetry.isRunning
                    if (pending >= ODOMETER_FLUSH_STEP_KM || (stoppedNow && pending >= ODOMETER_MIN_STOP_FLUSH_KM)) {
                        deltaToFlush = pending
                    }
                    recomputeLiveOdometerLocked()
                }
                if (deltaToFlush > 0.0) {
                    val newPersistedTotal = try {
                        preferencesRepository.addOdometerDistanceKm(deltaToFlush.toFloat())
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }
                    if (newPersistedTotal != null) {
                        synchronized(odometerLock) {
                            persistedSessionTripKm += deltaToFlush
                            if (newPersistedTotal.isFinite() && newPersistedTotal.toDouble() > persistedBaseOdometerKm) {
                                persistedBaseOdometerKm = newPersistedTotal.toDouble()
                            }
                            recomputeLiveOdometerLocked()
                        }
                    }
                }
            }
        }
    }

    private fun recomputeLiveOdometerLocked() {
        val unpersisted = (latestObservedTripKm - persistedSessionTripKm).coerceAtLeast(0.0)
        mutableLiveOdometerKm.value = (persistedBaseOdometerKm + unpersisted).toFloat()
    }

    fun startSession(mode: RideMode): SessionError = synchronized(controlLock) {
        audioTrackPlayer.setPlaybackMode(mode.toPlaybackMode())
        routingController.start()
        safetyAudioGuard.start()
        syncAudioPipeline()

        val error = rideSessionCoordinator.start(mode)
        if (error != SessionError.NONE) {
            stopAudioPipelineSafely()
            syncAudioPipeline()
            return@synchronized error
        }

        try {
            audioTrackPlayer.start()
            syncAudioPipeline()
            SessionError.NONE
        } catch (failure: Throwable) {
            stopSession()
            throw failure
        }
    }

    fun stopSession() = synchronized(controlLock) {
        try {
            stopAudioPipelineSafely()
        } finally {
            rideSessionCoordinator.stop()
            syncPlayerControlFromCoordinator()
        }
    }

    fun toggleUserMute() = synchronized(controlLock) {
        rideSessionCoordinator.toggleUserMute()
        syncPlayerControlFromCoordinator()
    }

    fun setUserMuted(muted: Boolean) = synchronized(controlLock) {
        rideSessionCoordinator.setUserMuted(muted)
        syncPlayerControlFromCoordinator()
    }

    fun requestResume(): Boolean = synchronized(controlLock) {
        val resumed = safetyAudioGuard.requestResume()
        syncAudioPipeline()
        resumed && rideSessionCoordinator.telemetry.value.isMasterOutputEnabled
    }

    fun handlebarRemoteToggleMuteOrResume(): Boolean = synchronized(controlLock) {
        if (safetyAudioGuard.isSafetyMuted || rideSessionCoordinator.telemetry.value.isSafetyMuted) {
            requestResume()
        } else {
            toggleUserMute()
            true
        }
    }

    fun setHandlebarRemoteMode(mode: HandlebarRemoteMode) {
        mutableHandlebarRemoteMode.value = mode
    }

    fun triggerManualShift(delta: Int) = synchronized(controlLock) {
        rideSessionCoordinator.triggerManualShift(delta)
        syncPlayerControlFromCoordinator()
    }

    fun cyclePreset(delta: Int): ExhaustPreset {
        val nextPreset = synchronized(controlLock) {
            val presets = ExhaustPreset.entries
            val currentSettings = rideSessionCoordinator.telemetry.value.audioSettings
            if (delta == 0) return@synchronized currentSettings.preset
            val currentIndex = presets.indexOf(currentSettings.preset).coerceAtLeast(0)
            val nextIndex = Math.floorMod(currentIndex + delta, presets.size)
            val target = presets[nextIndex]
            rideSessionCoordinator.updateAudioSettings(currentSettings.copy(preset = target))
            syncPlayerControlFromCoordinator()
            target
        }
        if (delta != 0) {
            appScope.launch {
                try {
                    preferencesRepository.setPreset(nextPreset)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    // Keep live preset switching resilient if preferences persistence fails.
                }
            }
        }
        return nextPreset
    }

    fun startBleCscScan(): BleCscActionResult = bleCscAdapter.startScan()

    fun stopBleCscScan() = bleCscAdapter.stopScan()

    fun disconnectBleCsc() = bleCscAdapter.disconnect()

    internal fun createHandlebarMediaSessionController(serviceContext: Context): HandlebarMediaSessionController =
        handlebarMediaSessionControllerFactory(serviceContext)

    fun setAllowPhoneSpeakerPreview(allowed: Boolean) = synchronized(controlLock) {
        mutableAllowPhoneSpeakerPreview.value = allowed
        audioTrackPlayer.setAllowPhoneSpeakerPreview(allowed)
        syncAudioPipeline()
    }

    fun updateAudioSettings(settings: AudioControlSettings) = synchronized(controlLock) {
        rideSessionCoordinator.updateAudioSettings(settings)
        syncPlayerControlFromCoordinator()
    }

    fun setAllowUsbHeadsetAsExternal(allowed: Boolean) = synchronized(controlLock) {
        routingController.setAllowUsbHeadsetAsExternal(allowed)
        if (allowed) {
            safetyAudioGuard.clearNonCallLatchIfRouteReady()
        }
        syncAudioPipeline()
    }

    fun selectPreferredOutputDevice(device: AudioDeviceInfo?): Boolean = synchronized(controlLock) {
        val applied = routingController.setPreferredDevice(device)
        safetyAudioGuard.clearNonCallLatchIfRouteReady()
        syncAudioPipeline()
        applied
    }

    fun setSimulatorTargetKmh(targetKmh: Float) = rideSessionCoordinator.setSimulatorTargetKmh(targetKmh)
    fun triggerSimulatorTakeoffPulse() = rideSessionCoordinator.triggerSimulatorTakeoffPulse()
    fun setSimulatorTunnelStale(stale: Boolean) = rideSessionCoordinator.setSimulatorTunnelStale(stale)

    fun currentNotificationStatus(): NotificationStatusSnapshot {
        val ui = telemetry.value
        val routing = routingState.value
        val safety = safetyState.value
        return NotificationStatusSnapshot(
            mode = ui.mode,
            speedKmh = ui.motionTelemetry.speedKmh,
            preset = ui.audioSettings.preset,
            routeVerificationState = routing.verificationState,
            isUserMuted = ui.isUserMuted,
            isSafetyMuted = ui.isSafetyMuted || safety.isSafetyMuted,
            safetyMuteReason = safety.reason,
            isMasterOutputEnabled = ui.isMasterOutputEnabled,
        )
    }

    fun syncAudioPipeline() {
        val routeState = routingController.state.value
        val routeAllowed = !audioTrackPlayer.isExternalRouteRequired() ||
            routeState.verificationState == RouteVerificationState.VERIFIED_EXTERNAL
        val safety = safetyAudioGuard.state.value
        rideSessionCoordinator.setExternalRouteAllowed(routeAllowed)
        rideSessionCoordinator.setSafetyMuted(safety.isSafetyMuted, if (safety.isSafetyMuted) safety.reason.name else null)
        syncPlayerControlFromCoordinator()
    }

    fun close() {
        try {
            stopSession()
        } finally {
            try {
                bleCscAdapter.disconnect()
            } finally {
                routingController.removeStateListener(routingListener)
                safetyAudioGuard.removeStateListener(safetyListener)
                appScope.cancel()
            }
        }
    }

    private fun stopAudioPipelineSafely() {
        try {
            safetyAudioGuard.stop()
        } finally {
            try {
                audioTrackPlayer.stop()
            } finally {
                routingController.stop()
            }
        }
    }

    private fun syncPlayerControlFromCoordinator() {
        val ui = rideSessionCoordinator.telemetry.value
        val snapshot: SynthControlSnapshot = if (ui.isRunning) {
            ui.audioSettings.toLiveSnapshot(
                motion = ui.motionTelemetry,
                masterOutputEnabled = ui.isMasterOutputEnabled,
                manualShiftSeq = ui.manualShiftSeq,
                manualShiftDelta = ui.manualShiftDelta,
                ignitionTriggerSeq = ui.ignitionTriggerSeq,
                takeoffTriggerSeq = ui.takeoffTriggerSeq,
            )
        } else {
            ui.audioSettings.toSilencedSnapshot(
                manualShiftSeq = ui.manualShiftSeq,
                ignitionTriggerSeq = ui.ignitionTriggerSeq,
                takeoffTriggerSeq = ui.takeoffTriggerSeq,
            )
        }
        audioTrackPlayer.updateControl(snapshot)
    }

    private fun RideMode.toPlaybackMode(): PlaybackMode = when (this) {
        RideMode.GPS_RIDE -> PlaybackMode.GPS_RIDE
        RideMode.SIMULATOR -> PlaybackMode.SIMULATOR
    }

    companion object {
        private const val ODOMETER_FLUSH_STEP_KM = 0.1
        private const val ODOMETER_MIN_STOP_FLUSH_KM = 0.001
        private const val ODOMETER_RESET_EPSILON_KM = 0.0001

        fun createDefault(
            context: Context,
            config: EvExhaustContainerConfig = EvExhaustContainerConfig(),
        ): EvExhaustAppContainer = EvExhaustAppContainer(context, config)
    }
}
