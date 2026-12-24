package com.avas.core.fusion

import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SpeedSample
import com.avas.core.telemetry.SpeedSampleListener
import com.avas.core.telemetry.SpeedSource
import com.avas.core.telemetry.SpeedSourceKind
import kotlin.math.max

class SimulatorSpeedSource(
    private val clock: MonotonicClock,
) : SpeedSource {

    override val kind: SpeedSourceKind = SpeedSourceKind.SIMULATOR

    private var listener: SpeedSampleListener? = null
    private var isRunning: Boolean = false
    private var lastTickNanos: Long? = null

    private var targetSpeedMps: Float = 0f
    private var currentSpeedMps: Float = 0f
    private var accelMps2: Float = 0f

    private var takeoffRemainingSec: Float = 0f
    private var takeoffPeakMps: Float = 0f
    private var simulatedTunnelStale: Boolean = false

    val targetSpeedKmh: Float
        get() = targetSpeedMps * MPS_TO_KMH

    val isTunnelStale: Boolean
        get() = simulatedTunnelStale

    fun setTargetSpeedKmh(targetKmh: Float) {
        if (!targetKmh.isFinite()) return
        targetSpeedMps = targetKmh.coerceIn(0f, MAX_TARGET_KMH) / MPS_TO_KMH
    }

    fun triggerTakeoffPulse(durationSec: Float = DEFAULT_TAKEOFF_SEC, peakKmh: Float = DEFAULT_TAKEOFF_KMH) {
        if (!durationSec.isFinite() || durationSec <= 0f) return
        if (!peakKmh.isFinite()) return
        takeoffRemainingSec = durationSec.coerceAtMost(MAX_TAKEOFF_SEC)
        takeoffPeakMps = peakKmh.coerceIn(0f, MAX_TARGET_KMH) / MPS_TO_KMH
    }

    fun setTunnelStale(stale: Boolean) {
        simulatedTunnelStale = stale
        if (stale) {
            takeoffRemainingSec = 0f
        }
    }

    override fun start(listener: SpeedSampleListener) {
        this.listener = listener
        this.isRunning = true
        if (lastTickNanos == null) {
            lastTickNanos = clock.nowNanos()
        }
    }

    override fun stop() {
        isRunning = false
        listener = null
    }

    override fun reset() {
        lastTickNanos = null
        targetSpeedMps = 0f
        currentSpeedMps = 0f
        accelMps2 = 0f
        takeoffRemainingSec = 0f
        takeoffPeakMps = 0f
        simulatedTunnelStale = false
    }

    fun tick(): SpeedSample = tick(clock.nowNanos())

    override fun tick(nowNanos: Long): SpeedSample {
        val prevTick = lastTickNanos
        val dtSec = if (prevTick != null && nowNanos > prevTick) {
            nanosToSeconds(nowNanos - prevTick).coerceAtMost(MAX_TICK_DT_SEC)
        } else {
            0f
        }
        if (prevTick == null || nowNanos >= prevTick) {
            lastTickNanos = nowNanos
        }

        val prevSpeed = currentSpeedMps
        val takeoffActive = !simulatedTunnelStale && takeoffRemainingSec > 0f
        if (takeoffRemainingSec > 0f && dtSec > 0f) {
            takeoffRemainingSec = max(0f, takeoffRemainingSec - dtSec)
        }

        if (simulatedTunnelStale) {
            currentSpeedMps *= expDecayFactor(dtSec, STALE_DECAY_TAU_SEC)
            if (currentSpeedMps < STOP_SNAP_MPS) currentSpeedMps = 0f
        } else {
            val desiredSpeedMps = if (takeoffActive) max(targetSpeedMps, takeoffPeakMps) else targetSpeedMps
            val tau = when {
                takeoffActive && desiredSpeedMps > currentSpeedMps -> TAKEOFF_SMOOTH_TAU_SEC
                desiredSpeedMps >= currentSpeedMps -> ACCEL_SMOOTH_TAU_SEC
                else -> DECEL_SMOOTH_TAU_SEC
            }
            val alpha = expSmoothingAlpha(dtSec, tau)
            currentSpeedMps = (currentSpeedMps + alpha * (desiredSpeedMps - currentSpeedMps)).coerceAtLeast(0f)
            if (desiredSpeedMps == 0f && currentSpeedMps < STOP_SNAP_MPS) {
                currentSpeedMps = 0f
            }
        }

        if (dtSec > 0f) {
            val instAccel = ((currentSpeedMps - prevSpeed) / dtSec).coerceIn(-15f, 15f)
            val accelAlpha = expSmoothingAlpha(dtSec, ACCEL_FILTER_TAU_SEC)
            accelMps2 += accelAlpha * (instAccel - accelMps2)
        }

        val sample = SpeedSample(
            timestampNanos = nowNanos,
            speedMps = sanitizeFinite(currentSpeedMps).coerceAtLeast(0f),
            accelMps2 = sanitizeFinite(accelMps2),
            confidence = if (simulatedTunnelStale) 0f else 1f,
            isTakeoffActive = takeoffActive,
            isStale = simulatedTunnelStale,
            sourceKind = kind,
        )
        if (isRunning) {
            listener?.onSpeedSample(sample)
        }
        return sample
    }

    private companion object {
        val MAX_TARGET_KMH = SoundPeak.CAP_KMH.toFloat()
        const val DEFAULT_TAKEOFF_SEC = 0.60f
        const val MAX_TAKEOFF_SEC = 2.0f
        const val DEFAULT_TAKEOFF_KMH = 6.0f
        const val TAKEOFF_SMOOTH_TAU_SEC = 0.08f
        const val ACCEL_SMOOTH_TAU_SEC = 0.25f
        const val DECEL_SMOOTH_TAU_SEC = 0.15f
        const val STALE_DECAY_TAU_SEC = 1.50f
        const val ACCEL_FILTER_TAU_SEC = 0.06f
        const val STOP_SNAP_MPS = 0.02f
        const val MAX_TICK_DT_SEC = 0.25f
    }
}
