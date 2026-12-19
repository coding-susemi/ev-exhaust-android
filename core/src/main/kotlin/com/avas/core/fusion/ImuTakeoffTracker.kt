package com.avas.core.fusion

import com.avas.core.telemetry.RawImuSample
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

internal class ImuTakeoffTracker {
    private var lastImuNanos: Long? = null
    private var hasGravityBaseline: Boolean = false
    private var gravityX: Float = 0f
    private var gravityY: Float = 0f
    private var gravityZ: Float = 0f

    private var envelopeAccelMps2: Float = 0f
    private var sustainedSeconds: Float = 0f
    private var isGateOpen: Boolean = false
    private var isGpsConfirmed: Boolean = false
    private var gateElapsedSeconds: Float = 0f
    private var cooldownRemainingSeconds: Float = 0f

    var boostMps: Float = 0f
        private set

    fun isTakeoffActive(gpsFilteredSpeedMps: Float): Boolean {
        if (!isGateOpen) return false
        if (isGpsConfirmed && gpsFilteredSpeedMps >= boostMps) return false
        return boostMps > STOP_SNAP_MPS
    }

    fun onImuSample(sample: RawImuSample, gpsConfirmed: Boolean) {
        if (!sample.ax.isFinite() || !sample.ay.isFinite() || !sample.az.isFinite()) return
        val prevNanos = lastImuNanos
        if (prevNanos != null && sample.timestampNanos <= prevNanos) return
        lastImuNanos = sample.timestampNanos

        if (prevNanos == null) {
            if (!sample.isLinearAcceleration) {
                initGravity(sample)
            }
            return
        }

        val dt = nanosToSeconds(sample.timestampNanos - prevNanos).coerceIn(MIN_DT_SEC, MAX_DT_SEC)
        val aMag = computeLinearMagnitude(sample, dt)
        val aClamped = if (aMag > IMPACT_SPIKE_MPS2) 0f else min(aMag, ACCEL_CLAMP_MPS2)

        val envAlpha = expSmoothingAlpha(dt, ENVELOPE_TAU_SEC)
        envelopeAccelMps2 += envAlpha * (aClamped - envelopeAccelMps2)
        val aEff = max(0f, envelopeAccelMps2 - DEADZONE_MPS2)

        updateGateAndBoost(ImuStep(dt, aClamped, aEff), gpsConfirmed)
    }

    fun advanceTime(dtSeconds: Float, gpsConfirmed: Boolean, isStale: Boolean) {
        if (dtSeconds <= 0f) return
        if (gpsConfirmed) {
            isGpsConfirmed = true
        }
        if (isStale) {
            isGateOpen = false
            sustainedSeconds = 0f
            boostMps *= expDecayFactor(dtSeconds, TIMEOUT_DECAY_TAU_SEC)
            snapTinyBoost()
            return
        }
        if (cooldownRemainingSeconds > 0f) {
            cooldownRemainingSeconds = max(0f, cooldownRemainingSeconds - dtSeconds)
            boostMps *= expDecayFactor(dtSeconds, TIMEOUT_DECAY_TAU_SEC)
            snapTinyBoost()
            return
        }
        if (isGpsConfirmed) {
            boostMps *= expDecayFactor(dtSeconds, GPS_CONFIRM_DECAY_TAU_SEC)
            if (boostMps <= STOP_SNAP_MPS) {
                boostMps = 0f
                isGateOpen = false
                isGpsConfirmed = false
            }
            return
        }
        if (isGateOpen) {
            gateElapsedSeconds += dtSeconds
            if (gateElapsedSeconds >= TAKEOFF_TIMEOUT_SEC) {
                enterTimeoutCooldown(dtSeconds)
            } else {
                boostMps *= expDecayFactor(dtSeconds, BOOST_LEAKY_TAU_SEC)
            }
        } else {
            boostMps *= expDecayFactor(dtSeconds, TIMEOUT_DECAY_TAU_SEC)
            snapTinyBoost()
        }
    }

    fun onGpsConfirmed(gpsConfirmed: Boolean) {
        if (gpsConfirmed && (isGateOpen || boostMps > 0f)) {
            isGpsConfirmed = true
        } else if (!gpsConfirmed && !isGateOpen) {
            isGpsConfirmed = false
        }
    }

    fun reset() {
        lastImuNanos = null
        hasGravityBaseline = false
        gravityX = 0f
        gravityY = 0f
        gravityZ = 0f
        envelopeAccelMps2 = 0f
        sustainedSeconds = 0f
        isGateOpen = false
        isGpsConfirmed = false
        gateElapsedSeconds = 0f
        cooldownRemainingSeconds = 0f
        boostMps = 0f
    }

    private fun initGravity(sample: RawImuSample) {
        gravityX = sample.ax
        gravityY = sample.ay
        gravityZ = sample.az
        hasGravityBaseline = true
    }

    private fun computeLinearMagnitude(sample: RawImuSample, dt: Float): Float {
        if (sample.isLinearAcceleration) {
            return sqrt(sample.ax * sample.ax + sample.ay * sample.ay + sample.az * sample.az)
        }
        if (!hasGravityBaseline) {
            initGravity(sample)
            return 0f
        }
        val dx = sample.ax - gravityX
        val dy = sample.ay - gravityY
        val dz = sample.az - gravityZ
        val rawMag = sqrt(dx * dx + dy * dy + dz * dz)
        val tauG = if (rawMag > ACCEL_CLAMP_MPS2) SHOCK_GRAVITY_TAU_SEC else GRAVITY_HPF_TAU_SEC
        val alphaG = expSmoothingAlpha(dt, tauG)
        gravityX += alphaG * (sample.ax - gravityX)
        gravityY += alphaG * (sample.ay - gravityY)
        gravityZ += alphaG * (sample.az - gravityZ)
        val lx = sample.ax - gravityX
        val ly = sample.ay - gravityY
        val lz = sample.az - gravityZ
        return sqrt(lx * lx + ly * ly + lz * lz)
    }

    private fun updateGateAndBoost(step: ImuStep, gpsConfirmed: Boolean) {
        if (gpsConfirmed) {
            isGpsConfirmed = true
            sustainedSeconds = 0f
            return
        }
        if (cooldownRemainingSeconds > 0f) {
            sustainedSeconds = 0f
            return
        }

        val isSustainedAccel = step.aEff > 0f && step.aClamped > DEADZONE_MPS2
        sustainedSeconds = if (isSustainedAccel) {
            sustainedSeconds + step.dtSec
        } else {
            max(0f, sustainedSeconds - 2f * step.dtSec)
        }

        if (!isGateOpen && sustainedSeconds >= SUSTAINED_OPEN_SEC) {
            isGateOpen = true
            isGpsConfirmed = false
            gateElapsedSeconds = 0f
            boostMps = min(BOOST_CAP_MPS, max(boostMps, BOOST_GAIN * envelopeAccelMps2))
            return
        }

        if (isGateOpen) {
            boostMps = min(BOOST_CAP_MPS, boostMps + BOOST_GAIN * step.aEff * step.dtSec)
        }
    }

    private data class ImuStep(
        val dtSec: Float,
        val aClamped: Float,
        val aEff: Float,
    )

    private fun enterTimeoutCooldown(dtSeconds: Float) {
        isGateOpen = false
        isGpsConfirmed = false
        sustainedSeconds = 0f
        gateElapsedSeconds = 0f
        cooldownRemainingSeconds = COOLDOWN_SEC
        boostMps *= expDecayFactor(dtSeconds, TIMEOUT_DECAY_TAU_SEC)
        snapTinyBoost()
    }

    private fun snapTinyBoost() {
        if (!isGateOpen && boostMps < STOP_SNAP_MPS) {
            boostMps = 0f
        }
    }

    private companion object {
        const val MIN_DT_SEC = 0.001f
        const val MAX_DT_SEC = 0.25f
        const val GRAVITY_HPF_TAU_SEC = 0.40f
        const val SHOCK_GRAVITY_TAU_SEC = 4.0f
        const val IMPACT_SPIKE_MPS2 = 6.5f
        const val ACCEL_CLAMP_MPS2 = 3.5f
        const val ENVELOPE_TAU_SEC = 0.15f
        const val DEADZONE_MPS2 = 0.35f
        const val SUSTAINED_OPEN_SEC = 0.14f
        const val BOOST_GAIN = 0.85f
        const val BOOST_CAP_MPS = 2.22f
        const val BOOST_LEAKY_TAU_SEC = 1.20f
        const val TAKEOFF_TIMEOUT_SEC = 1.35f
        const val COOLDOWN_SEC = 1.00f
        const val TIMEOUT_DECAY_TAU_SEC = 0.30f
        const val GPS_CONFIRM_DECAY_TAU_SEC = 0.45f
        const val STOP_SNAP_MPS = 0.02f
    }
}
