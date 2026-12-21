package com.avas.core.fusion

import com.avas.core.telemetry.GpsImuFusionConfig
import com.avas.core.telemetry.RawGpsFix
import com.avas.core.telemetry.RawImuSample
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** IMU events predict speed and accelerometer bias. GPS events correct the same state at arrival. */
internal class KalmanSpeedFusionEngine(config: GpsImuFusionConfig = GpsImuFusionConfig.KALMAN_V2) {
    private val settings = config.sanitized()
    private val coastNanos = (settings.overpassCoastSec.coerceIn(5f, 8f) * NANOS_PER_SECOND).toLong()
    private val latencyNanos = (settings.maxGpsLatencySec * NANOS_PER_SECOND).toLong()
    private val mount = MountProjection()
    private val history = AccelerationHistory()
    private val stillness = StillnessWindow()

    var estimatedSpeedMps = 0f
        private set
    var estimatedBiasMps2 = 0f
        private set
    var p00 = 4f
        private set
    var p01 = 0f
        private set
    var p11 = 0.04f
        private set
    val isForwardAxisLocked: Boolean get() = mount.locked
    val predicting: Boolean get() = hasProjection && mount.locked
    var accelerationMps2 = 0f
        private set
    var isStale = false
        private set
    var isCoasting = false
        private set

    private var lastImuNanos = -1L
    private var lastGpsNanos = -1L
    private var lastGpsSpeed = 0f
    private var gpsAccel = 0f
    private var effectiveAccel = 0f
    private var hasProjection = false
    private var staleStartSpeed = 0f

    fun onImuSample(sample: RawImuSample) {
        val now = sample.timestampNanos
        if (now <= lastImuNanos) return
        val elapsed = if (lastImuNanos < 0L) 0L else now - lastImuNanos
        lastImuNanos = now
        val duration = min(elapsed, MAX_STEP_NANOS)
        val dt = nanosToSeconds(duration)
        val age = now - lastGpsNanos
        val learning = gpsAccel > 0.6f && estimatedSpeedMps > 1.5f && age in 0L..FRESH_GPS_NANOS
        hasProjection = mount.project(sample, dt, learning)
        effectiveAccel = 0f
        if (hasProjection && mount.locked && age <= coastNanos) {
            effectiveAccel = mount.forwardMps2 - estimatedBiasMps2
            estimatedSpeedMps = max(0f, estimatedSpeedMps + effectiveAccel * dt)
            p00 += -2f * dt * p01 + dt * dt * p11
            p01 -= dt * p11
            p11 += 0.004f * dt
            history.push(now, duration, effectiveAccel)
        }
        // With no usable axis, speed still has process noise but is independent of IMU bias.
        p00 += 0.35f * dt
        // A stale fade is an output safety action, not evidence of a real stop. Treating it
        // as stationary would collapse the covariance and reject a moving GPS reacquisition.
        if (!hasProjection || elapsed > MAX_STEP_NANOS || (lastGpsNanos >= 0L && age > coastNanos)) {
            stillness.clear()
        } else {
            val force = if (mount.locked) abs(mount.forwardMps2) else mount.horizontalMps2
            stillness.add(now, mount.horizontalMps2, force < 0.25f && estimatedSpeedMps < 0.70f)
            if (stillness.stopped) {
                correct(0f, 0.0025f)
                if (estimatedSpeedMps < 0.05f) estimatedSpeedMps = 0f
            }
        }
    }

    /** The source screens impossible speeds and jumps before submitting a fix. */
    fun onGpsFix(fix: RawGpsFix, nowNanos: Long) {
        if (!fix.hasSpeed || !fix.speedMps.isFinite() || fix.timestampNanos <= lastGpsNanos) return
        val timestamp = fix.timestampNanos
        val elapsed = timestamp - lastGpsNanos
        gpsAccel = if (lastGpsNanos >= 0L && elapsed in 100_000_000L..FRESH_GPS_NANOS) {
            ((fix.speedMps - lastGpsSpeed) / nanosToSeconds(elapsed)).coerceIn(-13f, 8.5f)
        } else {
            0f
        }
        if (lastGpsNanos >= 0L && lastImuNanos <= lastGpsNanos) {
            // GPS-only devices still need prediction uncertainty between measurements.
            p00 += 0.35f * nanosToSeconds(min(elapsed, coastNanos))
        }
        lastGpsSpeed = fix.speedMps
        lastGpsNanos = timestamp

        val delay = (nowNanos - timestamp).coerceIn(0L, latencyNanos)
        val dv = history.deltaSpeed(nowNanos - delay, nowNanos)
        val sigma = if (fix.hasSpeedAccuracy && fix.speedAccuracyMps.isFinite()) {
            fix.speedAccuracyMps.coerceIn(0.2f, 5f)
        } else {
            (0.6f + 0.04f * sanitizeFinite(fix.horizontalAccuracyM, 50f)).coerceIn(0.6f, 2.5f)
        }
        correct(max(0f, fix.speedMps + dv), sigma * sigma)
        if (stillness.stopped && estimatedSpeedMps < 0.05f) estimatedSpeedMps = 0f
    }

    fun advanceTime(nowNanos: Long, dtSec: Float) {
        val age = if (lastGpsNanos < 0L) 0L else max(0L, nowNanos - lastGpsNanos)
        if (nowNanos - lastImuNanos > MAX_STEP_NANOS) {
            hasProjection = false
            stillness.clear()
        }
        isCoasting = age > FRESH_GPS_NANOS && age <= coastNanos
        if (age > coastNanos) {
            if (!isStale) staleStartSpeed = estimatedSpeedMps
            isStale = true
            accelerationMps2 = 0f
            val elapsed = nanosToSeconds(age - coastNanos)
            // MotionStateEngine mutes a stale ride below 1 km/h. Cross that boundary by
            // 0.5 s, then taper the remaining sub-threshold speed to zero by 1.5 s.
            val quietSpeed = min(staleStartSpeed, 0.25f)
            val fading = if (elapsed < 0.5f) {
                quietSpeed + (staleStartSpeed - quietSpeed) * fade(elapsed / 0.5f)
            } else {
                quietSpeed * fade(elapsed - 0.5f)
            }
            estimatedSpeedMps = min(estimatedSpeedMps, fading)
            return
        }
        isStale = false
        if (isCoasting) {
            val dt = min(dtSec, nanosToSeconds(age - FRESH_GPS_NANOS))
            val tau = if (stillness.stopped || stillness.quiet(nowNanos) || estimatedSpeedMps <= 0.65f) 2f else 12f
            estimatedSpeedMps *= expDecayFactor(dt, tau)
        }
        accelerationMps2 = when {
            stillness.stopped -> 0f
            predicting -> effectiveAccel
            isCoasting -> 0f
            else -> gpsAccel
        }
    }

    private fun fade(progress: Float): Float {
        val t = progress.coerceIn(0f, 1f)
        return 1f - t * t * (3f - 2f * t)
    }

    private fun correct(speed: Float, variance: Float) {
        val prevP01 = p01
        val denom = p00 + variance
        val k0 = p00 / denom
        val k1 = prevP01 / denom
        val innovation = speed - estimatedSpeedMps
        estimatedSpeedMps = max(0f, estimatedSpeedMps + k0 * innovation)
        estimatedBiasMps2 = (estimatedBiasMps2 + k1 * innovation).coerceIn(-1.5f, 1.5f)
        p00 = max(1e-4f, (1f - k0) * p00)
        p01 = (1f - k0) * prevP01
        p11 = max(1e-5f, p11 - k1 * prevP01)
    }

    private companion object {
        const val MAX_STEP_NANOS = 250_000_000L
        const val FRESH_GPS_NANOS = 1_500_000_000L
    }
}

private class StillnessWindow {
    private val samples = FloatArray(20)
    private var next = 0
    private var count = 0
    private var stationarySince = -1L
    private var quietSince = -1L
    var stopped = false
        private set

    fun clear() {
        next = 0
        count = 0
        stationarySince = -1L
        quietSince = -1L
        stopped = false
    }

    fun quiet(now: Long): Boolean = quietSince >= 0L && now - quietSince >= 3_500_000_000L

    fun add(now: Long, magnitude: Float, slow: Boolean) {
        if (magnitude >= 0.05f) quietSince = -1L else if (quietSince < 0L) quietSince = now
        samples[next] = magnitude
        next = (next + 1) % samples.size
        count = min(count + 1, samples.size)
        if (!slow || count < samples.size || variance() >= 0.04f) {
            stationarySince = -1L
        } else if (stationarySince < 0L) {
            stationarySince = now
        }
        stopped = stationarySince >= 0L && now - stationarySince >= 300_000_000L
    }

    private fun variance(): Float {
        var sum = 0f
        var sumSquared = 0f
        for (sample in samples) {
            sum += sample
            sumSquared += sample * sample
        }
        val mean = sum / samples.size
        return sumSquared / samples.size - mean * mean
    }
}

/** Each acceleration belongs to the interval ending at its IMU timestamp, never to a sensor gap. */
private class AccelerationHistory {
    private val ends = LongArray(64)
    private val durations = LongArray(ends.size)
    private val accelerations = FloatArray(ends.size)
    private var next = 0
    private var size = 0

    fun push(end: Long, duration: Long, acceleration: Float) {
        ends[next] = end
        durations[next] = duration
        accelerations[next] = acceleration
        next = (next + 1) % ends.size
        size = min(size + 1, ends.size)
    }

    fun deltaSpeed(start: Long, end: Long): Float {
        var dv = 0f
        for (i in 1..size) {
            val slot = (next + ends.size - i) % ends.size
            val t = ends[slot]
            if (t <= start) break
            val overlap = min(t, end) - max(t - durations[slot], start)
            if (overlap > 0L) dv += accelerations[slot] * nanosToSeconds(overlap)
        }
        return dv.coerceIn(-4f, 4f)
    }
}

/** The learned axis lives in the mount, not in world coordinates, so a turn must not rotate it. */
private class MountProjection {
    private var gravity = 9.80665f
    private var previousYaw = Float.NaN
    private var forwardX = 0f
    private var forwardY = 0f
    private var forwardZ = 0f

    var locked = false
        private set
    var horizontalMps2 = 0f
        private set
    var forwardMps2 = 0f
        private set

    fun project(sample: RawImuSample, dt: Float, learning: Boolean): Boolean {
        forwardMps2 = 0f
        val norm = sqrt(
            sample.qx * sample.qx + sample.qy * sample.qy + sample.qz * sample.qz + sample.qw * sample.qw,
        )
        if (!sample.hasRotation || !norm.isFinite() || norm < 1e-6f ||
            !sample.ax.isFinite() || !sample.ay.isFinite() || !sample.az.isFinite()
        ) {
            previousYaw = Float.NaN
            return false
        }
        val x = sample.qx / norm
        val y = sample.qy / norm
        val z = sample.qz / norm
        val w = sample.qw / norm
        val gx = 2f * (x * z - w * y)
        val gy = 2f * (y * z + w * x)
        val gz = 1f - 2f * (x * x + y * y)

        var lx = sample.ax
        var ly = sample.ay
        var lz = sample.az
        if (!sample.isLinearAcceleration) {
            // High-pass only along gravity: a long pull must not become the gravity baseline.
            val residual = lx * gx + ly * gy + lz * gz - gravity
            if (!residual.isFinite()) return false
            val tau = if (abs(residual) > 3.5f) 4f else 0.4f
            gravity += expSmoothingAlpha(dt, tau) * residual
            lx -= gravity * gx
            ly -= gravity * gy
            lz -= gravity * gz
        }
        val length = sqrt(lx * lx + ly * ly + lz * lz)
        if (!length.isFinite()) return false
        if (length > 9f) {
            val scale = 9f / length
            lx *= scale
            ly *= scale
            lz *= scale
        }
        val vertical = lx * gx + ly * gy + lz * gz
        val hx = lx - vertical * gx
        val hy = ly - vertical * gy
        val hz = lz - vertical * gz
        horizontalMps2 = sqrt(hx * hx + hy * hy + hz * hz)

        if (!locked) {
            val yaw = atan2(2f * (w * z + x * y), 1f - 2f * (y * y + z * z))
            val delta = abs(yaw - previousYaw)
            previousYaw = yaw
            val straight = min(delta, (2 * PI).toFloat() - delta) < 0.25f * dt
            if (learning && straight && horizontalMps2 in 0.4f..5.5f) {
                val alpha = expSmoothingAlpha(dt, 0.35f)
                forwardX += alpha * (hx / horizontalMps2 - forwardX)
                forwardY += alpha * (hy / horizontalMps2 - forwardY)
                forwardZ += alpha * (hz / horizontalMps2 - forwardZ)
                val strength = sqrt(forwardX * forwardX + forwardY * forwardY + forwardZ * forwardZ)
                if (strength >= 0.35f) {
                    forwardX /= strength
                    forwardY /= strength
                    forwardZ /= strength
                    locked = true
                }
            }
        }
        if (locked) {
            forwardMps2 = (hx * forwardX + hy * forwardY + hz * forwardZ).coerceIn(-8.5f, 6.5f)
        }
        return true
    }
}
