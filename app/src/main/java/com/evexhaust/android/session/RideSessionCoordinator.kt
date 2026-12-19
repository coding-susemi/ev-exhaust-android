package com.evexhaust.android.session

import com.avas.core.dsp.ExhaustSynthEngine
import com.avas.core.fusion.GpsImuFusionSource
import com.avas.core.fusion.MotionStateEngine
import com.avas.core.fusion.SimulatorSpeedSource
import com.avas.core.telemetry.MotionTelemetry
import com.avas.core.telemetry.RawGpsFix
import com.avas.core.telemetry.RawImuSample
import com.avas.core.telemetry.SpeedSource
import com.avas.core.telemetry.SpeedSourceKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Coordinates GPS/IMU or Simulator speed sources, MotionStateEngine, and ExhaustSynthEngine
 * on a 50 Hz loop while enforcing mute, external route, and no-silent-fallback safety rules.
 */
class RideSessionCoordinator(
    private val dependencies: RideSessionDependencies,
    private val scope: CoroutineScope,
    private val tickDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val lock = Any()
    private val gpsImuFusionSource = GpsImuFusionSource(dependencies.clock)
    private val simulatorSpeedSource = SimulatorSpeedSource(dependencies.clock)
    private val motionStateEngine = MotionStateEngine()

    private var activeMode: RideMode = RideMode.GPS_RIDE
    private var activeSource: SpeedSource? = null
    private var tickJob: Job? = null
    private var isRunning: Boolean = false
    private var sessionError: SessionError = SessionError.NONE
    private var controlState: OutputControlState = OutputControlState(
        audioSettings = AudioControlSettings.fromConfig(dependencies.exhaustSynthEngine.config),
    )
    private var lastMotionTelemetry: MotionTelemetry =
        MotionTelemetry.stopped(SpeedSourceKind.GPS_IMU, dependencies.clock.nowNanos())

    private val _telemetry = MutableStateFlow(buildUiTelemetry())
    val telemetry: StateFlow<RideUiTelemetry> = _telemetry.asStateFlow()

    val synthEngine: ExhaustSynthEngine
        get() = dependencies.exhaustSynthEngine

    fun start(mode: RideMode): SessionError {
        stop()
        return when (mode) {
            RideMode.GPS_RIDE -> startGpsRide()
            RideMode.SIMULATOR -> startSimulator()
        }
    }

    fun stop() {
        val jobToCancel = synchronized(lock) {
            val currentJob = tickJob
            tickJob = null
            activeSource?.stop()
            activeSource = null
            motionStateEngine.reset()
            isRunning = false
            sessionError = SessionError.NONE
            lastMotionTelemetry = MotionTelemetry.stopped(
                sourceKind = activeMode.speedSourceKind(),
                timestampNanos = dependencies.clock.nowNanos(),
            )
            currentJob
        }

        jobToCancel?.cancel()
        dependencies.gpsAdapter.stop()
        dependencies.imuAdapter.stop()

        synchronized(lock) {
            dependencies.exhaustSynthEngine.updateControl(controlState.audioSettings.toSilencedSnapshot())
            publishTelemetryLocked()
        }
    }

    fun stepOnce(nowNanos: Long = dependencies.clock.nowNanos()): RideUiTelemetry = synchronized(lock) {
        val source = activeSource
        if (!isRunning || source == null) {
            dependencies.exhaustSynthEngine.updateControl(controlState.audioSettings.toSilencedSnapshot())
            return@synchronized publishTelemetryLocked()
        }

        val motion = motionStateEngine.update(source.tick(nowNanos))
        lastMotionTelemetry = motion
        dependencies.exhaustSynthEngine.updateControl(
            controlState.snapshotFor(isRunning = true, sessionError = sessionError, motion = motion),
        )
        publishTelemetryLocked()
    }

    fun setUserMuted(muted: Boolean) = updateControl { copy(isUserMuted = muted) }

    fun toggleUserMute() = updateControl { copy(isUserMuted = !isUserMuted) }

    fun setExternalRouteAllowed(allowed: Boolean) = updateControl {
        copy(isExternalRouteAllowed = allowed)
    }

    fun setSafetyMuted(muted: Boolean, reason: String? = null) = updateControl {
        copy(isSafetyMuted = muted, safetyMuteReason = if (muted) reason else null)
    }

    fun updateAudioSettings(settings: AudioControlSettings) = updateControl {
        copy(audioSettings = settings)
    }

    fun triggerChime(): Boolean = synchronized(lock) {
        if (!controlState.isMasterOutputEnabled(isRunning, sessionError)) return@synchronized false
        val accepted = dependencies.exhaustSynthEngine.triggerChime()
        if (accepted) publishTelemetryLocked()
        accepted
    }

    fun setSimulatorTargetKmh(targetKmh: Float) = synchronized(lock) {
        simulatorSpeedSource.setTargetSpeedKmh(targetKmh)
        publishTelemetryLocked()
    }

    fun triggerSimulatorTakeoffPulse() = synchronized(lock) {
        simulatorSpeedSource.triggerTakeoffPulse()
    }

    fun setSimulatorTunnelStale(stale: Boolean) = synchronized(lock) {
        simulatorSpeedSource.setTunnelStale(stale)
        publishTelemetryLocked()
    }

    private fun startGpsRide(): SessionError {
        synchronized(lock) {
            activeMode = RideMode.GPS_RIDE
            gpsImuFusionSource.reset()
        }

        val error = dependencies.gpsAdapter.start(
            onFix = ::onGpsFix,
            onProviderDisabled = ::onGpsProviderDisabledMidRide,
        ).toSessionError()

        if (error != SessionError.NONE) {
            recordGpsFailure(error)
            return error
        }

        dependencies.imuAdapter.start(::onImuSample)
        activateSource(RideMode.GPS_RIDE, gpsImuFusionSource)
        return SessionError.NONE
    }

    private fun startSimulator(): SessionError {
        synchronized(lock) { simulatorSpeedSource.reset() }
        activateSource(RideMode.SIMULATOR, simulatorSpeedSource)
        return SessionError.NONE
    }

    private fun activateSource(mode: RideMode, source: SpeedSource) {
        synchronized(lock) {
            activeMode = mode
            sessionError = SessionError.NONE
            activeSource = source
            source.start { }
            isRunning = true
            tickJob = scope.launch(tickDispatcher) {
                while (isActive) {
                    delay(TICK_INTERVAL_MS)
                    stepOnce(dependencies.clock.nowNanos())
                }
            }
        }
        stepOnce(dependencies.clock.nowNanos())
    }

    private fun recordGpsFailure(error: SessionError) = synchronized(lock) {
        activeMode = RideMode.GPS_RIDE
        isRunning = false
        sessionError = error
        lastMotionTelemetry = MotionTelemetry.stopped(SpeedSourceKind.GPS_IMU, dependencies.clock.nowNanos())
        dependencies.exhaustSynthEngine.updateControl(controlState.audioSettings.toSilencedSnapshot())
        publishTelemetryLocked()
    }

    private fun onGpsFix(fix: RawGpsFix) = synchronized(lock) {
        if (isRunning && activeMode == RideMode.GPS_RIDE) gpsImuFusionSource.onGpsFix(fix)
    }

    private fun onImuSample(sample: RawImuSample) = synchronized(lock) {
        if (isRunning && activeMode == RideMode.GPS_RIDE) gpsImuFusionSource.onImuSample(sample)
    }

    private fun onGpsProviderDisabledMidRide() {
        val activeGpsRide = synchronized(lock) { isRunning && activeMode == RideMode.GPS_RIDE }
        if (!activeGpsRide) return
        stop()
        recordGpsFailure(SessionError.GPS_PROVIDER_DISABLED)
    }

    private inline fun updateControl(transform: OutputControlState.() -> OutputControlState) {
        synchronized(lock) {
            controlState = controlState.transform()
            dependencies.exhaustSynthEngine.updateControl(
                controlState.snapshotFor(isRunning, sessionError, lastMotionTelemetry),
            )
            publishTelemetryLocked()
        }
    }

    private fun publishTelemetryLocked(): RideUiTelemetry {
        val snapshot = buildUiTelemetry()
        _telemetry.value = snapshot
        return snapshot
    }

    private fun buildUiTelemetry(): RideUiTelemetry = RideUiTelemetry(
        mode = activeMode,
        isRunning = isRunning,
        motionTelemetry = lastMotionTelemetry,
        currentRpm = dependencies.exhaustSynthEngine.currentRpm,
        currentGear = dependencies.exhaustSynthEngine.currentGear,
        isUserMuted = controlState.isUserMuted,
        isExternalRouteAllowed = controlState.isExternalRouteAllowed,
        isSafetyMuted = controlState.isSafetyMuted,
        safetyMuteReason = controlState.safetyMuteReason,
        isMasterOutputEnabled = controlState.isMasterOutputEnabled(isRunning, sessionError),
        sessionError = sessionError,
        gpsActive = dependencies.gpsAdapter.isRegistered,
        imuActive = dependencies.imuAdapter.isRegistered,
        imuLinearAccelActive = dependencies.imuAdapter.isUsingLinearAcceleration,
        audioSettings = controlState.audioSettings,
        simulatorTargetKmh = simulatorSpeedSource.targetSpeedKmh,
        simulatorTunnelStale = simulatorSpeedSource.isTunnelStale,
        acceptedChimeCount = dependencies.exhaustSynthEngine.acceptedChimeCount,
    )

    companion object {
        const val TICK_HZ = 50
        const val TICK_INTERVAL_MS = 20L
    }
}
