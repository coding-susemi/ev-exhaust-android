package com.evexhaust.android.session

import com.avas.core.dsp.ExhaustSynthEngine
import com.avas.core.fusion.BleCscDecoder
import com.avas.core.fusion.CompositeBleGpsSpeedSource
import com.avas.core.fusion.GpsImuFusionSource
import com.avas.core.fusion.MotionStateEngine
import com.avas.core.fusion.SimulatorSpeedSource
import com.avas.core.telemetry.MotionTelemetry
import com.avas.core.telemetry.RawBleCscMeasurement
import com.avas.core.telemetry.RawGpsFix
import com.avas.core.telemetry.RawImuSample
import com.avas.core.telemetry.SpeedSource
import com.avas.core.telemetry.SpeedSourceKind
import com.avas.core.telemetry.WheelCircumferencePreset
import com.evexhaust.android.sensors.BleCscConnectionState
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
 * Coordinates BLE CSC + Kalman GPS/IMU or Simulator speed sources, MotionStateEngine, and
 * ExhaustSynthEngine on a 50 Hz loop while enforcing mute, external route, and safety rules.
 */
class RideSessionCoordinator(
    private val dependencies: RideSessionDependencies,
    private val scope: CoroutineScope,
    private val tickDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val lock = Any()
    private val gpsImuFusionSource = GpsImuFusionSource(
        clock = dependencies.clock,
        config = dependencies.gpsImuFusionConfig,
    )
    private val bleCscDecoder = BleCscDecoder(
        wheelCircumferenceM = sanitizedWheelCircumferenceM(
            AudioControlSettings.fromConfig(dependencies.exhaustSynthEngine.config),
        ),
    )
    private val compositeBleGpsSpeedSource = CompositeBleGpsSpeedSource(
        gpsImuSource = gpsImuFusionSource,
        bleCscDecoder = bleCscDecoder,
    )
    private val simulatorSpeedSource = SimulatorSpeedSource(dependencies.clock)
    private val motionStateEngine = MotionStateEngine()

    private var activeMode: RideMode = RideMode.GPS_RIDE
    private var activeSource: SpeedSource? = null
    private var tickJob: Job? = null
    private var bleStateObserverJob: Job? = null
    private var isRunning: Boolean = false
    private var sessionError: SessionError = SessionError.NONE
    private var controlState: OutputControlState = OutputControlState(
        audioSettings = AudioControlSettings.fromConfig(dependencies.exhaustSynthEngine.config),
    )
    private var lastMotionTelemetry: MotionTelemetry =
        MotionTelemetry.stopped(SpeedSourceKind.GPS_IMU, dependencies.clock.nowNanos())

    private var connectedBleAddress: String? = null
    private var bleConnectAttempted: Boolean = false
    private var lastObservedBleConnected: Boolean = false

    private var ignitionArmedForSession: Boolean = false
    private var ignitionTriggerSeq: Long = 0L
    private var wasTakeoffActive: Boolean = false
    private var takeoffTriggerSeq: Long = 0L
    private var manualShiftSeq: Long = 0L
    private var manualShiftDelta: Int = 0
    private var sessionTripDistanceKm: Double = 0.0
    private var sessionMaxSpeedKmh: Float = 0f
    private var sessionElapsedNanos: Long = 0L
    private var lastStepNanos: Long? = null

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
        val (jobToCancel, bleObserverToCancel, shouldDisconnectBle) = synchronized(lock) {
            val currentJob = tickJob
            tickJob = null
            val currentBleJob = bleStateObserverJob
            bleStateObserverJob = null
            activeSource?.stop()
            activeSource = null
            motionStateEngine.reset()
            isRunning = false
            sessionError = SessionError.NONE
            ignitionArmedForSession = false
            wasTakeoffActive = false
            manualShiftDelta = 0
            lastStepNanos = null
            val disconnectBle = bleConnectAttempted ||
                connectedBleAddress != null ||
                dependencies.bleCscAdapter?.isConnected == true ||
                dependencies.bleCscAdapter?.connectionState?.value is BleCscConnectionState.Connecting
            bleConnectAttempted = false
            connectedBleAddress = null
            lastObservedBleConnected = false
            compositeBleGpsSpeedSource.setBleConnected(false)
            lastMotionTelemetry = MotionTelemetry.stopped(
                sourceKind = activeMode.speedSourceKind(),
                timestampNanos = dependencies.clock.nowNanos(),
            )
            Triple(currentJob, currentBleJob, disconnectBle)
        }

        jobToCancel?.cancel()
        bleObserverToCancel?.cancel()
        dependencies.gpsAdapter.stop()
        dependencies.imuAdapter.stop()
        if (shouldDisconnectBle) {
            dependencies.bleCscAdapter?.disconnect()
        }

        synchronized(lock) {
            pushControlLocked()
            publishTelemetryLocked()
        }
    }

    fun stepOnce(nowNanos: Long = dependencies.clock.nowNanos()): RideUiTelemetry = synchronized(lock) {
        val source = activeSource
        if (!isRunning || source == null) {
            pushControlLocked()
            return@synchronized publishTelemetryLocked()
        }

        if (activeMode == RideMode.GPS_RIDE) {
            syncBleStateFromAdapterLocked()
        }
        val motion = motionStateEngine.update(source.tick(nowNanos))
        lastMotionTelemetry = motion
        val prevNanos = lastStepNanos
        lastStepNanos = nowNanos
        if (prevNanos != null && nowNanos > prevNanos) {
            val dtNanos = (nowNanos - prevNanos).coerceAtMost(MAX_STEP_DELTA_NANOS)
            sessionElapsedNanos += dtNanos
            val speedKmh = if (motion.speedKmh.isFinite()) motion.speedKmh.coerceAtLeast(0f) else 0f
            if (speedKmh > sessionMaxSpeedKmh) {
                sessionMaxSpeedKmh = speedKmh
            }
            if (speedKmh > TRIP_MIN_SPEED_KMH) {
                sessionTripDistanceKm += speedKmh.toDouble() * (dtNanos / NANOS_PER_SECOND) / SECONDS_PER_HOUR
            }
        }
        if (motion.isTakeoffActive && !wasTakeoffActive) {
            takeoffTriggerSeq += 1L
        }
        wasTakeoffActive = motion.isTakeoffActive
        tryFireIgnitionIfArmedLocked(motion)
        pushControlLocked()
        publishTelemetryLocked()
    }

    fun setUserMuted(muted: Boolean) = updateControl { copy(isUserMuted = muted) }

    fun toggleUserMute() = updateControl { copy(isUserMuted = !isUserMuted) }

    fun setExternalRouteAllowed(allowed: Boolean) = updateControl {
        copy(isExternalRouteAllowed = allowed)
    }

    fun setSafetyMuted(muted: Boolean, reason: String? = null) = updateControl {
        if (muted) {
            ignitionArmedForSession = false
        }
        copy(isSafetyMuted = muted, safetyMuteReason = if (muted) reason else null)
    }

    fun triggerManualShift(delta: Int) {
        val clampedDelta = delta.coerceIn(-1, 1)
        if (clampedDelta == 0) return
        synchronized(lock) {
            if (!isRunning || !controlState.audioSettings.virtualShiftEnabled) return
            manualShiftSeq += 1L
            manualShiftDelta = clampedDelta
            pushControlLocked()
            publishTelemetryLocked()
        }
    }

    fun updateAudioSettings(settings: AudioControlSettings) {
        var bleAddressToConnect: String? = null
        var shouldDisconnectBle = false
        var bleObserverToCancel: Job? = null
        synchronized(lock) {
            controlState = controlState.copy(audioSettings = settings)
            if (!settings.virtualShiftEnabled) {
                manualShiftDelta = 0
            }
            compositeBleGpsSpeedSource.setWheelCircumferenceM(sanitizedWheelCircumferenceM(settings))
            if (isRunning && activeMode == RideMode.GPS_RIDE && dependencies.bleCscAdapter != null) {
                val desiredAddress = activeBleTargetAddressLocked(settings)
                if (desiredAddress == null && (connectedBleAddress != null || bleConnectAttempted)) {
                    shouldDisconnectBle = true
                    bleObserverToCancel = bleStateObserverJob
                    bleStateObserverJob = null
                    bleConnectAttempted = false
                    connectedBleAddress = null
                    lastObservedBleConnected = false
                    compositeBleGpsSpeedSource.setBleConnected(false)
                } else if (desiredAddress != null && desiredAddress != connectedBleAddress) {
                    bleAddressToConnect = desiredAddress
                }
            }
            pushControlLocked()
            publishTelemetryLocked()
        }
        if (shouldDisconnectBle) {
            bleObserverToCancel?.cancel()
            dependencies.bleCscAdapter?.disconnect()
        } else if (bleAddressToConnect != null) {
            connectBleForRide(bleAddressToConnect)
        }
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
        val bleTargetAddress = synchronized(lock) {
            activeMode = RideMode.GPS_RIDE
            compositeBleGpsSpeedSource.reset()
            compositeBleGpsSpeedSource.setWheelCircumferenceM(
                sanitizedWheelCircumferenceM(controlState.audioSettings),
            )
            compositeBleGpsSpeedSource.setGpsAvailable(true)
            compositeBleGpsSpeedSource.setBleConnected(false)
            lastObservedBleConnected = false
            activeBleTargetAddressLocked(controlState.audioSettings)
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
        activateSource(RideMode.GPS_RIDE, compositeBleGpsSpeedSource)
        if (bleTargetAddress != null) {
            connectBleForRide(bleTargetAddress)
        }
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
            wasTakeoffActive = false
            sessionTripDistanceKm = 0.0
            sessionMaxSpeedKmh = 0f
            sessionElapsedNanos = 0L
            lastStepNanos = dependencies.clock.nowNanos()
            ignitionArmedForSession = !controlState.isSafetyMuted
            tickJob = scope.launch(tickDispatcher) {
                while (isActive) {
                    delay(TICK_INTERVAL_MS)
                    stepOnce(dependencies.clock.nowNanos())
                }
            }
        }
        stepOnce(dependencies.clock.nowNanos())
    }

    private fun connectBleForRide(address: String) {
        val adapter = dependencies.bleCscAdapter ?: return
        val previousObserver = synchronized(lock) {
            if (!isRunning || activeMode != RideMode.GPS_RIDE) return
            val prev = bleStateObserverJob
            connectedBleAddress = address
            bleConnectAttempted = true
            bleStateObserverJob = scope.launch(tickDispatcher) {
                adapter.connectionState.collect {
                    synchronized(lock) {
                        if (isRunning && activeMode == RideMode.GPS_RIDE) {
                            syncBleStateFromAdapterLocked()
                            publishTelemetryLocked()
                        }
                    }
                }
            }
            prev
        }
        previousObserver?.cancel()
        adapter.connect(address, ::onBleMeasurement)
        synchronized(lock) {
            if (isRunning && activeMode == RideMode.GPS_RIDE) {
                syncBleStateFromAdapterLocked()
                publishTelemetryLocked()
            }
        }
    }

    private fun recordGpsFailure(error: SessionError) = synchronized(lock) {
        activeMode = RideMode.GPS_RIDE
        isRunning = false
        sessionError = error
        ignitionArmedForSession = false
        wasTakeoffActive = false
        lastMotionTelemetry = MotionTelemetry.stopped(SpeedSourceKind.GPS_IMU, dependencies.clock.nowNanos())
        pushControlLocked()
        publishTelemetryLocked()
    }

    private fun onGpsFix(fix: RawGpsFix) = synchronized(lock) {
        if (isRunning && activeMode == RideMode.GPS_RIDE) {
            compositeBleGpsSpeedSource.onGpsFix(fix)
        }
    }

    private fun onImuSample(sample: RawImuSample) = synchronized(lock) {
        if (isRunning && activeMode == RideMode.GPS_RIDE) {
            compositeBleGpsSpeedSource.onImuSample(sample)
        }
    }

    private fun onBleMeasurement(measurement: RawBleCscMeasurement) {
        synchronized(lock) {
            if (!isRunning || activeMode != RideMode.GPS_RIDE) return
            if (activeBleTargetAddressLocked(controlState.audioSettings) == null) return
            syncBleStateFromAdapterLocked()
            if (lastObservedBleConnected) {
                compositeBleGpsSpeedSource.onBleMeasurement(measurement)
            }
        }
    }

    private fun onGpsProviderDisabledMidRide() {
        val keepRidingOnBle = synchronized(lock) {
            if (!isRunning || activeMode != RideMode.GPS_RIDE) return
            syncBleStateFromAdapterLocked()
            if (isBleConfiguredAndConnectedLocked()) {
                compositeBleGpsSpeedSource.setGpsAvailable(false)
                publishTelemetryLocked()
                true
            } else {
                false
            }
        }
        if (keepRidingOnBle) return
        stop()
        recordGpsFailure(SessionError.GPS_PROVIDER_DISABLED)
    }

    private fun syncBleStateFromAdapterLocked() {
        val currentlyConnected = isBleConfiguredAndConnectedLocked()
        if (currentlyConnected != lastObservedBleConnected) {
            lastObservedBleConnected = currentlyConnected
            compositeBleGpsSpeedSource.setBleConnected(currentlyConnected)
        }
    }

    private fun isBleConfiguredAndConnectedLocked(): Boolean =
        activeBleTargetAddressLocked(controlState.audioSettings) != null &&
            dependencies.bleCscAdapter?.isConnected == true

    private fun activeBleTargetAddressLocked(settings: AudioControlSettings): String? =
        if (settings.bleCscEnabled && dependencies.bleCscAdapter != null) {
            settings.bleCscDeviceAddress?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }

    private fun tryFireIgnitionIfArmedLocked(motion: MotionTelemetry) {
        if (!ignitionArmedForSession) return
        if (!isRunning) return
        if (controlState.isSafetyMuted) {
            ignitionArmedForSession = false
            return
        }
        if (motion.speedKmh > IGNITION_MAX_SPEED_KMH || motion.isTakeoffActive) {
            ignitionArmedForSession = false
            return
        }
        if (controlState.isMasterOutputEnabled(isRunning, sessionError) && !motion.isStale) {
            ignitionTriggerSeq += 1L
            ignitionArmedForSession = false
        }
    }

    private inline fun updateControl(transform: OutputControlState.() -> OutputControlState) {
        synchronized(lock) {
            controlState = controlState.transform()
            tryFireIgnitionIfArmedLocked(lastMotionTelemetry)
            pushControlLocked()
            publishTelemetryLocked()
        }
    }

    private fun pushControlLocked() {
        dependencies.exhaustSynthEngine.updateControl(
            controlState.snapshotFor(
                isRunning = isRunning,
                sessionError = sessionError,
                motion = lastMotionTelemetry,
                manualShiftSeq = manualShiftSeq,
                manualShiftDelta = manualShiftDelta,
                ignitionTriggerSeq = ignitionTriggerSeq,
                takeoffTriggerSeq = takeoffTriggerSeq,
            ),
        )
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
        gpsActive = dependencies.gpsAdapter.isRegistered &&
            (activeMode != RideMode.GPS_RIDE || compositeBleGpsSpeedSource.isGpsAvailable),
        imuActive = dependencies.imuAdapter.isRegistered,
        imuLinearAccelActive = dependencies.imuAdapter.isUsingLinearAcceleration,
        audioSettings = controlState.audioSettings,
        simulatorTargetKmh = simulatorSpeedSource.targetSpeedKmh,
        simulatorTunnelStale = simulatorSpeedSource.isTunnelStale,
        manualShiftSeq = manualShiftSeq,
        manualShiftDelta = manualShiftDelta,
        ignitionTriggerSeq = ignitionTriggerSeq,
        takeoffTriggerSeq = takeoffTriggerSeq,
        bleCscConnected = isRunning && activeMode == RideMode.GPS_RIDE && isBleConfiguredAndConnectedLocked(),
        tripDistanceKm = sessionTripDistanceKm.toFloat(),
        maxSpeedKmh = sessionMaxSpeedKmh,
        rideElapsedSeconds = sessionElapsedNanos / NANOS_PER_SECOND_LONG,
    )

    companion object {
        const val TICK_HZ = 50
        const val TICK_INTERVAL_MS = 20L
        private const val IGNITION_MAX_SPEED_KMH = 2.0f
        private const val TRIP_MIN_SPEED_KMH = 0.2f
        private const val MAX_STEP_DELTA_NANOS = 5_000_000_000L
        private const val NANOS_PER_SECOND_LONG = 1_000_000_000L
        private const val NANOS_PER_SECOND = 1_000_000_000.0
        private const val SECONDS_PER_HOUR = 3_600.0

        private fun sanitizedWheelCircumferenceM(settings: AudioControlSettings): Float =
            WheelCircumferencePreset.sanitizeMm(settings.wheelCircumferenceMm) / 1000f
    }
}
