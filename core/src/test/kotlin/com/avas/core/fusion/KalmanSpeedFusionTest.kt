package com.avas.core.fusion

import com.avas.core.telemetry.GpsImuFusionConfig
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.MotionTelemetry
import com.avas.core.telemetry.RawGpsFix
import com.avas.core.telemetry.RawImuSample
import com.avas.core.telemetry.SpeedSample
import com.avas.core.telemetry.SpeedSourceKind
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic synthetic trajectories and simulated sensor timing only. These are not
 * outdoor scooter field rides, physical sensor measurements or audio latency measurements.
 */
class KalmanSpeedFusionTest {
    @Test
    fun singleGpsInnovationUsesPredictedCrossCovarianceForBothCorrections() {
        // Build a known prior through two scalar GPS fixes, then a 200 ms inertial prediction.
        // No state injection: these equations are independent of the filter's getters.
        val engine = predictedEngine()
        val firstGain = 4f / (4f + 0.25f)
        val prior = (1f - firstGain) * 4f + 0.35f * 0.2f
        val secondGain = prior / (prior + 0.25f)
        val v = firstGain * 2f + secondGain * (2.4f - firstGain * 2f) + 2f * 0.2f
        val b = 0f
        val p00 = (1f - secondGain) * prior + 0.2f * 0.2f * 0.04f + 0.35f * 0.2f
        val p01 = -0.2f * 0.04f
        val p11 = 0.04f + 0.004f * 0.2f
        assertEquals(v, engine.estimatedSpeedMps, 1e-6f)
        assertEquals(b, engine.estimatedBiasMps2, 0f)
        assertEquals(p00, engine.p00, 1e-7f)
        assertEquals(p01, engine.p01, 1e-7f)
        assertEquals(p11, engine.p11, 1e-7f)

        val z = 3f
        val r = 0.5f * 0.5f
        engine.onGpsFix(fix(PREDICTED_AT, z), PREDICTED_AT)
        val k0 = p00 / (p00 + r)
        val k1 = p01 / (p00 + r)
        val innovation = z - v
        assertEquals(v + k0 * innovation, engine.estimatedSpeedMps, 1e-6f)
        assertEquals(b + k1 * innovation, engine.estimatedBiasMps2, 1e-7f)
        assertEquals((1f - k0) * p00, engine.p00, 1e-7f)
        assertEquals((1f - k0) * p01, engine.p01, 1e-7f)
        assertEquals(p11 - k1 * p01, engine.p11, 1e-7f)
        val determinant = engine.p00 * engine.p11 - engine.p01 * engine.p01
        assertTrue(determinant > 0f)
        println(
            "innovation v=${engine.estimatedSpeedMps} b=${engine.estimatedBiasMps2} " +
                "P00=${engine.p00} P01=${engine.p01} P11=${engine.p11} determinant=$determinant",
        )
    }

    @Test
    fun learnsThreeDimensionalMountAndRespondsWithinOneTickWithoutAnotherFix() {
        for (linear in listOf(true, false)) {
            val ride = Ride(linear)
            ride.calibrate()
            val cruise = ride.step()
            val pull = ride.step(forward = 3f)
            val brake = ride.step(forward = -5f)
            val pullMs = (pull.timestampNanos - cruise.timestampNanos) / 1_000_000L
            val brakeMs = (brake.timestampNanos - pull.timestampNanos) / 1_000_000L
            assertTrue(cruise.isExhaustMotionAudible)
            assertTrue(pullMs < 50L && pull.accelMps2 > 2.5f)
            assertTrue(pull.speedMps > cruise.speedMps + 0.05f)
            assertTrue(pull.throttleLoad > cruise.throttleLoad)
            assertTrue(brakeMs < 50L && brake.accelMps2 < -4.5f)
            assertTrue(brake.speedMps < pull.speedMps - 0.09f)
            assertTrue(brake.decelOverrun > 0f)
            assertEquals(MotionState.COASTING_DECEL, brake.motionState)
            assertEquals(SpeedSourceKind.GPS_IMU, brake.sourceKind)
            println(
                "mount linear=$linear pullMs=$pullMs brakeMs=$brakeMs pull=${pull.accelMps2} " +
                    "brake=${brake.accelMps2} throttle=${pull.throttleLoad} overrun=${brake.decelOverrun}",
            )
        }
    }

    @Test
    fun delayedGpsUsesOnlyOverlappingHistoryAfterRingWrapAndRespectsLatencyCap() {
        fun corrected(limit: Float, age: Long, force: Float, expectedDv: Float): Float {
            val engine = predictedEngine(GpsImuFusionConfig.KALMAN_V2.copy(maxGpsLatencySec = limit))
            var now = PREDICTED_AT
            repeat(80) {
                now += STEP
                engine.onImuSample(RawImuSample(now, force, 0f, 0f, true, hasRotation = true))
            }
            val before = engine.estimatedSpeedMps
            val gain = engine.p00 / (engine.p00 + 0.2f * 0.2f)
            val delayedSpeed = before - force * 0.4f
            engine.onGpsFix(fix(now - age, delayedSpeed, 0.2f), now)
            val actual = engine.estimatedSpeedMps
            assertEquals(before + gain * (delayedSpeed + expectedDv - before), actual, 1e-5f)
            return abs(actual - before)
        }
        val compensatedError = corrected(0.8f, 400_000_000L, 2f, 0.8f)
        val uncompensatedError = corrected(0f, 400_000_000L, 2f, 0f)
        assertTrue(compensatedError < 1e-5f && uncompensatedError > 0.7f)
        corrected(0.155f, 400_000_000L, 2f, 0.31f)
        corrected(0.8f, 900_000_000L, 2f, 1.6f)
        corrected(0.8f, 800_000_000L, 6.5f, 4f)
        corrected(0.8f, 400_000_000L, -1f, -0.4f)
        println("delayMs=400 compensatedErrorMps=$compensatedError uncompensatedErrorMps=$uncompensatedError")
    }

    @Test
    fun dopplerAccuracyControlsGainWithFiniteBoundedHorizontalFallback() {
        fun corrected(sigma: Float, expectedSigma: Float, hasAccuracy: Boolean = true): Float {
            val engine = predictedEngine()
            val speed = engine.estimatedSpeedMps
            val gain = engine.p00 / (engine.p00 + expectedSigma * expectedSigma)
            engine.onGpsFix(fix(PREDICTED_AT, 4f, sigma).copy(hasSpeedAccuracy = hasAccuracy), PREDICTED_AT)
            assertEquals(speed + gain * (4f - speed), engine.estimatedSpeedMps, 1e-6f)
            return engine.estimatedSpeedMps
        }
        val precise = corrected(0.01f, 0.2f)
        val coarse = corrected(8f, 5f)
        val fallback = corrected(Float.NaN, 0.8f)
        assertEquals(fallback, corrected(0.2f, 0.8f, hasAccuracy = false), 0f)
        assertTrue(precise > fallback && fallback > coarse)
        println("Doppler posteriorMps precise=$precise fallback=$fallback coarse=$coarse")
    }

    @Test
    fun coastMaintainsConfidenceUntilSixSecondsThenMutesAndReachesZero() {
        val ride = Ride()
        val quietRide = Ride()
        ride.calibrate()
        quietRide.calibrate()
        var previous = Float.POSITIVE_INFINITY
        for (frame in 1..375) {
            val t = ride.step(lateral = if (frame % 2 == 0) 0.15f else -0.15f)
            val quiet = quietRide.step()
            if (frame <= 300) {
                assertFalse(t.isStale)
                assertTrue(t.confidence >= 0.25f)
                assertTrue(t.isExhaustMotionAudible)
            } else {
                assertEquals(MotionState.STALE_FALLBACK, t.motionState)
                assertTrue(t.isStale)
                assertFalse(t.isTakeoffActive)
                assertEquals(0f, t.confidence, 0f)
                assertTrue(t.speedMps <= previous)
            }
            when (frame) {
                275 -> {
                    assertTrue(t.speedMps > 4f)
                    assertTrue(quiet.speedMps < t.speedMps)
                    println("coastSec=5.5 speedMps=${t.speedMps} quietMps=${quiet.speedMps} confidence=${t.confidence}")
                }
                301 -> assertTrue(t.speedMps > previous * 0.95f)
                325 -> {
                    assertFalse(t.isExhaustMotionAudible)
                    println("tunnelSec=6.5 state=${t.motionState} audible=${t.isExhaustMotionAudible} kmh=${t.speedKmh}")
                }
                375 -> assertEquals(0f, t.speedMps, 0f)
            }
            previous = t.speedMps
        }
        val recovered = ride.step(gps = 3f)
        assertFalse(recovered.isStale)
        assertTrue(recovered.speedMps > 2f)
    }

    @Test
    fun coastWindowIsClampedAndExpiresEvenWithoutInterveningTicks() {
        for ((requested, seconds) in listOf(0f to 5L, 45f to 8L, Float.NaN to 6L)) {
            val ride = Ride(config = GpsImuFusionConfig.KALMAN_V2.copy(overpassCoastSec = requested))
            assertTrue(ride.source.onGpsFix(fix(ride.clock.nowNanos(), 7f)))
            assertFalse(ride.source.tick(ride.clock.advanceMillis(seconds * 1000L)).isStale)
            assertTrue(ride.source.tick(ride.clock.advanceNanos(1L)).isStale)
            assertEquals(0f, ride.source.tick(ride.clock.advanceMillis(1500L)).speedMps, 0f)
        }
    }

    @Test
    fun zeroVelocityCorrectionStopsDriftForThirtySecondsWithBiasAndGpsJitter() {
        val ride = Ride()
        ride.calibrate()
        repeat(100) { frame ->
            ride.step(
                forward = -3.5f,
                gps = when (frame) {
                    49 -> 3.5f
                    99 -> 0.12f
                    else -> null
                },
            )
        }
        repeat(50) { ride.step(forward = 0.12f) }
        var peakKmh = 0f
        repeat(1500) { frame ->
            val t = ride.step(forward = 0.12f, gps = if (frame % 50 == 0) 0.18f else null)
            peakKmh = max(peakKmh, t.speedKmh)
            assertFalse(t.isStale)
            assertFalse(t.isTakeoffActive)
            if (frame >= 60) assertEquals(MotionState.STOPPED_MUTED, t.motionState)
        }
        assertEquals(0f, peakKmh, 0f)
        println("ZUPT stationarySec=30 samples=1500 peakKmh=$peakKmh")
    }

    @Test
    fun zeroVelocityRequiresFullWindowAndContinuousHoldWithoutGaps() {
        val engine = KalmanSpeedFusionEngine()
        engine.onGpsFix(fix(0L, 0.4f), 0L)
        var now = 0L
        fun rest() {
            now += STEP
            engine.onImuSample(tilted(now, 0f))
        }
        repeat(34) { rest() }
        assertTrue(engine.estimatedSpeedMps > 0.3f)
        now += 1_000_000_000L
        repeat(35) { rest() }
        assertTrue(engine.estimatedSpeedMps > 0.3f)
        rest()
        assertEquals(0f, engine.estimatedSpeedMps, 0f)
    }

    @Test
    fun rejectsVerticalBumpsAndLateralForceEvenWhileHeadingChanges() {
        val ride = Ride()
        ride.calibrate()
        val cruise = ride.step().speedMps
        var bumpError = 0f
        var cornerError = 0f
        repeat(10) { bumpError = max(bumpError, abs(ride.step(up = 7f).speedMps - cruise)) }
        repeat(50) { frame ->
            val t = ride.step(lateral = 3f, yaw = 25.0 + (frame + 1) * 0.5)
            cornerError = max(cornerError, abs(t.speedMps - cruise))
        }
        assertTrue("bump error $bumpError m/s", bumpError < 0.05f)
        assertTrue("corner error $cornerError m/s", cornerError < 0.05f)
        assertTrue(ride.step(forward = 2f, yaw = 50.0).accelMps2 > 1.9f)
        println("vertical7ErrorMps=$bumpError lateral3ErrorMps=$cornerError")
    }

    @Test
    fun cannotLearnDuringATurnOrFromCorruptRotation() {
        val engine = KalmanSpeedFusionEngine()
        engine.onGpsFix(fix(0L, 2f), 0L)
        engine.onGpsFix(fix(500_000_000L, 3f), 500_000_000L)
        val gpsSpeed = engine.estimatedSpeedMps
        var now = 500_000_000L
        repeat(25) { i ->
            now += STEP
            engine.onImuSample(tilted(now, 0f, lateral = 3f, heading = i.toDouble()))
        }
        repeat(25) { i ->
            now += STEP
            val imu = tilted(now, 3f)
            engine.onImuSample(
                when (i % 4) {
                    0 -> imu.copy(hasRotation = false)
                    1 -> imu.copy(qx = Float.NaN)
                    2 -> imu.copy(qx = 0f, qy = 0f, qz = 0f, qw = 0f)
                    else -> imu.copy(ay = Float.POSITIVE_INFINITY)
                },
            )
        }
        assertFalse(engine.isForwardAxisLocked)
        assertEquals(gpsSpeed, engine.estimatedSpeedMps, 0f)
        repeat(20) {
            now += STEP
            engine.onImuSample(tilted(now, 3f))
        }
        assertTrue(engine.isForwardAxisLocked)
        val speed = engine.estimatedSpeedMps
        repeat(15) {
            now += STEP
            engine.onImuSample(tilted(now, 6f).copy(qw = Float.NaN))
        }
        assertEquals(speed, engine.estimatedSpeedMps, 0f)
        engine.onImuSample(tilted(now, 6f))
        assertEquals(speed, engine.estimatedSpeedMps, 0f)
    }

    @Test
    fun absentRotationUsesTakeoffThenGpsWithoutIntegratingCornering() {
        val clock = FakeMonotonicClock()
        val source = GpsImuFusionSource(clock, GpsImuFusionConfig.KALMAN_V2)
        val events = mutableListOf<SpeedSample>()
        source.start { events.add(it) }
        assertTrue(source.onGpsFix(fix(clock.nowNanos(), 0f, Float.NaN)))
        repeat(50) {
            source.onImuSample(RawImuSample(clock.advanceNanos(STEP), 1.6f, 0f, 0f, true))
            source.tick()
        }
        assertTrue(events.any { it.isTakeoffActive && it.speedMps > 0.5f })
        assertTrue(source.onGpsFix(fix(clock.nowNanos(), 4f, 0.2f)))
        val gps = source.tick().speedMps
        assertTrue(gps > 3f)
        repeat(50) {
            source.onImuSample(RawImuSample(clock.advanceNanos(STEP), 0f, 3f, 0f, true))
            val sample = source.tick()
            assertFalse(sample.isTakeoffActive)
            assertEquals(gps, sample.speedMps, 0f)
        }
        assertFalse(source.onGpsFix(fix(clock.nowNanos(), Float.NaN)))
        assertTrue(events.all { it.speedMps.isFinite() && it.accelMps2.isFinite() && it.confidence.isFinite() })
        source.stop()
        source.reset()
        assertEquals(0f, source.tick().speedMps, 0f)
        assertEquals(101, events.size)
    }

    private class Ride(
        private val linear: Boolean = true,
        config: GpsImuFusionConfig = GpsImuFusionConfig.KALMAN_V2,
    ) {
        val clock = FakeMonotonicClock()
        val source = GpsImuFusionSource(clock, config)
        private val motion = MotionStateEngine()

        fun calibrate() {
            assertTrue(source.onGpsFix(fix(clock.nowNanos(), 4f, 0.2f)))
            repeat(100) { index ->
                val t = (index + 1) / 50f
                step(
                    forward = if (t <= 1.5f) 2f else 0f,
                    gps = when (index) {
                        49 -> 6f
                        99 -> 7f
                        else -> null
                    },
                )
            }
        }

        fun step(
            forward: Float = 0f,
            lateral: Float = 0f,
            up: Float = 0f,
            yaw: Double = 25.0,
            gps: Float? = null,
        ): MotionTelemetry {
            val now = clock.advanceNanos(STEP)
            source.onImuSample(tilted(now, forward, lateral, up, yaw, linear))
            if (gps != null) assertTrue(source.onGpsFix(fix(now, gps, 0.2f)))
            return motion.update(source.tick())
        }
    }

    private fun predictedEngine(config: GpsImuFusionConfig = GpsImuFusionConfig.KALMAN_V2): KalmanSpeedFusionEngine {
        val engine = KalmanSpeedFusionEngine(config)
        val imu = RawImuSample(0L, 0f, 0f, 0f, isLinearAcceleration = true, hasRotation = true)
        engine.onImuSample(imu)
        engine.onGpsFix(fix(0L, 2f), 0L)
        engine.onImuSample(imu.copy(timestampNanos = 200_000_000L))
        engine.onGpsFix(fix(200_000_000L, 2.4f), 200_000_000L)
        engine.onImuSample(imu.copy(timestampNanos = PREDICTED_AT, ax = 2f))
        assertTrue(engine.isForwardAxisLocked)
        return engine
    }

    private companion object {
        const val PREDICTED_AT = 400_000_000L
        const val STEP = 20_000_000L

        fun fix(at: Long, speed: Float, sigma: Float = 0.5f) =
            RawGpsFix(at, true, speed, horizontalAccuracyM = 5f, hasSpeedAccuracy = true, speedAccuracyMps = sigma)

        // Apply inverse pitch and roll to vehicle acceleration independently of the quaternion.
        // Turning the whole vehicle changes its heading but not its device-frame forward axis.
        fun tilted(
            at: Long,
            forward: Float,
            lateral: Float = 0f,
            up: Float = 0f,
            heading: Double = 25.0,
            linear: Boolean = true,
        ): RawImuSample {
            val pitch = Math.toRadians(15.0)
            val roll = Math.toRadians(35.0)
            val yaw = Math.toRadians(heading)
            val vertical = if (linear) up else up + 9.81f
            val x = forward * cos(pitch) - vertical * sin(pitch)
            val z = forward * sin(pitch) + vertical * cos(pitch)
            val cp = cos(pitch / 2)
            val sp = sin(pitch / 2)
            val cr = cos(roll / 2)
            val sr = sin(roll / 2)
            val cy = cos(yaw / 2)
            val sy = sin(yaw / 2)
            // Scale the quaternion to exercise normalization at the core boundary.
            return RawImuSample(
                at, x.toFloat(), (lateral * cos(roll) + z * sin(roll)).toFloat(),
                (-lateral * sin(roll) + z * cos(roll)).toFloat(), linear, hasRotation = true,
                qx = 2f * (sr * cp * cy - cr * sp * sy).toFloat(),
                qy = 2f * (cr * sp * cy + sr * cp * sy).toFloat(),
                qz = 2f * (cr * cp * sy - sr * sp * cy).toFloat(),
                qw = 2f * (cr * cp * cy + sr * sp * sy).toFloat(),
            )
        }
    }
}
