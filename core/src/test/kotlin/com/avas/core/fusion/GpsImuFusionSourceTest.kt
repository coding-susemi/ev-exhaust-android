package com.avas.core.fusion

import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.RawGpsFix
import com.avas.core.telemetry.RawImuSample
import com.avas.core.telemetry.SpeedSample
import com.avas.core.telemetry.SpeedSourceKind
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsImuFusionSourceTest {

    private val tiltRad = Math.toRadians(35.0)
    private val gY = (9.81 * sin(tiltRad)).toFloat()
    private val gZ = (9.81 * cos(tiltRad)).toFloat()

    @Test
    fun happyPathStopJitterTiltedTakeoffCruiseBrakingStopAndTunnelLoss() {
        val clock = FakeMonotonicClock()
        val source = GpsImuFusionSource(clock)
        val engine = MotionStateEngine()
        val observed = mutableListOf<SpeedSample>()
        source.start { observed.add(it) }

        // Phase 1: 2.0s stop jitter (GPS < deadband + tilted gravity baseline) stays STOPPED_MUTED
        for (step in 0 until 100) {
            val now = clock.advanceMillis(20L)
            if (step % 50 == 0) {
                source.onGpsFix(gpsFix(now, speedMps = 0.22f, speedAccMps = 0.6f))
            }
            source.onImuSample(RawImuSample(now, ax = 0f, ay = gY, az = gZ, isLinearAcceleration = false))
            val telemetry = engine.update(source.tick(now))
            assertEquals(MotionState.STOPPED_MUTED, telemetry.motionState)
            assertFalse(telemetry.isExhaustMotionAudible)
        }

        // Phase 2: Tilted 1.6 m/s^2 takeoff with GPS still lagging at 0 -> pre-GPS unmute <= 0.6s
        val takeoffStartNanos = clock.nowNanos()
        var unmuteElapsedSec: Float? = null
        var sawTakeoffState = false
        for (step in 1..40) {
            val now = clock.advanceMillis(20L)
            source.onImuSample(RawImuSample(now, ax = 1.6f, ay = gY, az = gZ, isLinearAcceleration = false))
            val telemetry = engine.update(source.tick(now))
            if (telemetry.isExhaustMotionAudible && unmuteElapsedSec == null) {
                unmuteElapsedSec = (now - takeoffStartNanos) / 1_000_000_000f
            }
            if (telemetry.motionState == MotionState.TAKEOFF_ANTICIPATION) {
                sawTakeoffState = true
            }
        }
        assertNotNull("Expected pre-GPS unmute during tilted takeoff", unmuteElapsedSec)
        assertTrue("Pre-GPS unmute took ${unmuteElapsedSec}s (> 0.6s)", unmuteElapsedSec!! <= 0.6f)
        assertTrue("Expected TAKEOFF_ANTICIPATION state during pre-GPS takeoff", sawTakeoffState)

        // Phase 3: GPS catches up 6.5 -> 25 km/h -> transitions cleanly to MOVING
        val cruiseSpeedsKmh = floatArrayOf(6.5f, 12.0f, 19.0f, 25.0f, 25.0f)
        var lastMoving = engine.update(source.tick(clock.nowNanos()))
        for (speedKmh in cruiseSpeedsKmh) {
            for (step in 0 until 50) {
                val now = clock.advanceMillis(20L)
                if (step == 0) {
                    source.onGpsFix(gpsFix(now, speedMps = speedKmh / 3.6f, speedAccMps = 0.5f))
                }
                source.onImuSample(RawImuSample(now, ax = 0f, ay = gY, az = gZ, isLinearAcceleration = false))
                lastMoving = engine.update(source.tick(now))
            }
        }
        assertEquals(MotionState.MOVING, lastMoving.motionState)
        assertTrue(lastMoving.isExhaustMotionAudible)
        assertFalse(lastMoving.isTakeoffActive)
        assertTrue("Expected cruise speed near 25 km/h, got ${lastMoving.speedKmh}", lastMoving.speedKmh > 23.0f)

        // Phase 4: Braking 25 -> 15 -> 6 -> 0 km/h triggers COASTING_DECEL & post-stop mute <= 1.5s
        var sawCoastingDecel = false
        for (speedKmh in floatArrayOf(15.0f, 6.0f)) {
            for (step in 0 until 50) {
                val now = clock.advanceMillis(20L)
                if (step == 0) {
                    source.onGpsFix(gpsFix(now, speedMps = speedKmh / 3.6f, speedAccMps = 0.5f))
                }
                source.onImuSample(RawImuSample(now, ax = 0f, ay = gY, az = gZ, isLinearAcceleration = false))
                val telemetry = engine.update(source.tick(now))
                if (telemetry.motionState == MotionState.COASTING_DECEL && telemetry.decelOverrun > 0f) {
                    sawCoastingDecel = true
                }
            }
        }
        assertTrue("Expected COASTING_DECEL during braking", sawCoastingDecel)

        val stopStartNanos = clock.nowNanos()
        var stopMuteElapsedSec: Float? = null
        for (step in 0 until 100) {
            val now = clock.advanceMillis(20L)
            if (step % 50 == 0) {
                source.onGpsFix(gpsFix(now, speedMps = 0f, speedAccMps = 0.5f))
            }
            source.onImuSample(RawImuSample(now, ax = 0f, ay = gY, az = gZ, isLinearAcceleration = false))
            val telemetry = engine.update(source.tick(now))
            if (!telemetry.isExhaustMotionAudible && stopMuteElapsedSec == null) {
                stopMuteElapsedSec = (now - stopStartNanos) / 1_000_000_000f
            }
        }
        assertNotNull("Expected mute after stop", stopMuteElapsedSec)
        assertTrue("Post-stop mute took ${stopMuteElapsedSec}s (> 1.5s)", stopMuteElapsedSec!! <= 1.5f)

        // Phase 5: Resume to 25 km/h then enter 2.5s tunnel loss -> silence <= 7.5s
        for (fixIdx in 0 until 3) {
            for (step in 0 until 50) {
                val now = clock.advanceMillis(20L)
                if (step == 0) {
                    source.onGpsFix(gpsFix(now, speedMps = 25.0f / 3.6f, speedAccMps = 0.5f))
                }
                source.onImuSample(RawImuSample(now, ax = 0f, ay = gY, az = gZ, isLinearAcceleration = false))
                engine.update(source.tick(now))
            }
        }
        val tunnelLossStartNanos = clock.nowNanos()
        var tunnelSilentSec: Float? = null
        var sawStaleFallback = false
        for (step in 1..425) {
            val now = clock.advanceMillis(20L)
            source.onImuSample(RawImuSample(now, ax = 0f, ay = gY, az = gZ, isLinearAcceleration = false))
            val telemetry = engine.update(source.tick(now))
            if (telemetry.isStale) {
                sawStaleFallback = telemetry.motionState == MotionState.STALE_FALLBACK
                assertEquals(0f, telemetry.confidence, 0f)
            }
            if (telemetry.isStale && !telemetry.isExhaustMotionAudible && tunnelSilentSec == null) {
                tunnelSilentSec = (now - tunnelLossStartNanos) / 1_000_000_000f
            }
        }
        assertTrue("Expected STALE_FALLBACK after 2.5s tunnel loss", sawStaleFallback)
        assertNotNull("Expected silence during tunnel decay", tunnelSilentSec)
        assertTrue("Tunnel silence took ${tunnelSilentSec}s (> 7.5s)", tunnelSilentSec!! <= 7.5f)
        assertTrue("Expected SpeedSampleListener to receive ticks", observed.isNotEmpty())
        assertEquals(SpeedSourceKind.GPS_IMU, source.kind)
    }

    @Test
    fun failureScenariosRejectBadGpsShortBumpAndDecayUnconfirmedShakeBy3Point5s() {
        val clock = FakeMonotonicClock()
        val source = GpsImuFusionSource(clock)
        val engine = MotionStateEngine()

        val t0 = clock.advanceMillis(20L)
        assertTrue(source.onGpsFix(gpsFix(t0, speedMps = 0f, speedAccMps = 0.5f)))
        source.onImuSample(RawImuSample(t0, ax = 0f, ay = gY, az = gZ, isLinearAcceleration = false))
        engine.update(source.tick(t0))

        // Inject invalid GPS fixes (NaN, acc=60m, sAcc=8, !hasSpeed, out-of-range, non-monotonic)
        val tInvalid = clock.advanceMillis(20L)
        assertFalse(source.onGpsFix(gpsFix(tInvalid, speedMps = Float.NaN)))
        assertFalse(source.onGpsFix(RawGpsFix(tInvalid, hasSpeed = true, speedMps = 5f, horizontalAccuracyM = 60f)))
        assertFalse(source.onGpsFix(gpsFix(tInvalid, speedMps = 5f, speedAccMps = 8f)))
        assertFalse(source.onGpsFix(RawGpsFix(tInvalid, hasSpeed = false, speedMps = 5f, horizontalAccuracyM = 5f)))
        assertFalse(source.onGpsFix(gpsFix(tInvalid, speedMps = 30f)))
        assertFalse(source.onGpsFix(gpsFix(t0, speedMps = 3f)))
        source.onImuSample(RawImuSample(tInvalid, ax = Float.NaN, ay = 0f, az = 0f, isLinearAcceleration = true))

        val afterBad = engine.update(source.tick(tInvalid))
        assertTrue(afterBad.speedMps.isFinite() && afterBad.accelMps2.isFinite())
        assertEquals(0f, afterBad.speedMps, 0f)
        assertEquals(MotionState.STOPPED_MUTED, afterBad.motionState)

        // Inject 60ms 5.2 m/s^2 bump (3 samples at 50Hz) -> must never unmute or open takeoff
        for (step in 0 until 40) {
            val now = clock.advanceMillis(20L)
            val bumpAx = if (step < 3) 5.2f else 0f
            source.onImuSample(RawImuSample(now, ax = bumpAx, ay = gY, az = gZ, isLinearAcceleration = false))
            val telemetry = engine.update(source.tick(now))
            assertFalse("60ms bump must not activate takeoff", telemetry.isTakeoffActive)
            assertFalse("60ms bump must not unmute", telemetry.isExhaustMotionAudible)
        }

        // Inject 2.0s unconfirmed shake at GPS 0 -> timeout/cooldown returns to STOPPED_MUTED by 3.5s
        val shakeStartNanos = clock.nowNanos()
        var telemetryAt3Point5s = engine.update(source.tick(shakeStartNanos))
        for (step in 1..175) {
            val now = clock.advanceMillis(20L)
            val elapsedSec = (now - shakeStartNanos) / 1_000_000_000f
            if (step % 50 == 0) {
                source.onGpsFix(gpsFix(now, speedMps = 0f, speedAccMps = 0.5f))
            }
            val shakeAx = if (elapsedSec <= 2.0f) 1.8f else 0f
            source.onImuSample(RawImuSample(now, ax = shakeAx, ay = 0f, az = 0f, isLinearAcceleration = true))
            telemetryAt3Point5s = engine.update(source.tick(now))
        }
        assertEquals(MotionState.STOPPED_MUTED, telemetryAt3Point5s.motionState)
        assertFalse(telemetryAt3Point5s.isExhaustMotionAudible)
        assertFalse(telemetryAt3Point5s.isTakeoffActive)
    }

    @Test
    fun accelJumpRejectsFirstSpikeAndAcceptsSecondConsecutiveJump() {
        val clock = FakeMonotonicClock()
        val source = GpsImuFusionSource(clock)

        val t0 = clock.advanceMillis(1000L)
        assertTrue(source.onGpsFix(gpsFix(t0, speedMps = 2.0f, speedAccMps = 0.5f)))
        var baseline = source.tick(t0)
        for (i in 0 until 20) {
            baseline = source.tick(clock.advanceMillis(20L))
        }
        assertTrue("Expected settled baseline near 1.6 m/s, got ${baseline.speedMps}", baseline.speedMps in 1.4f..2.0f)

        // +10 m/s in 1.0s from t0 => +10.0 m/s^2 (> 8.5) -> 1st jump rejected without updating timestamp
        val t1 = t0 + 1_000_000_000L
        clock.advanceNanos(t1 - clock.nowNanos())
        assertFalse(source.onGpsFix(gpsFix(t1, speedMps = 12.0f, speedAccMps = 0.5f)))
        assertEquals(baseline.speedMps, source.tick(t1).speedMps, 0.1f)

        // 2nd consecutive jump (2.0s after t0 => +20 m/s in 2.0s = +10.0 m/s^2) -> accepted
        val t2 = t0 + 2_000_000_000L
        clock.advanceNanos(t2 - clock.nowNanos())
        assertTrue(source.onGpsFix(gpsFix(t2, speedMps = 22.0f, speedAccMps = 0.5f)))
        val afterSecondJump = source.tick(clock.advanceMillis(200L))
        assertTrue("Expected speed to track accepted 2nd jump, got ${afterSecondJump.speedMps}", afterSecondJump.speedMps > 10f)
    }

    private fun gpsFix(
        timestampNanos: Long,
        speedMps: Float,
        speedAccMps: Float = 0.5f,
    ): RawGpsFix = RawGpsFix(
        timestampNanos = timestampNanos,
        hasSpeed = true,
        speedMps = speedMps,
        horizontalAccuracyM = 5.0f,
        hasSpeedAccuracy = true,
        speedAccuracyMps = speedAccMps,
    )
}
