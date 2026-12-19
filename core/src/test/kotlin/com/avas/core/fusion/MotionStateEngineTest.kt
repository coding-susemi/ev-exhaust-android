package com.avas.core.fusion

import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.SpeedSample
import com.avas.core.telemetry.SpeedSourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionStateEngineTest {

    @Test
    fun hysteresisUnmutesAtThresholdAfter0Point15sAndMutesAfter1Point20s() {
        val clock = FakeMonotonicClock()
        val engine = MotionStateEngine()

        // Below 2.2 km/h without takeoff stays muted
        for (i in 0 until 20) {
            val t = engine.update(sample(clock.advanceMillis(20L), speedKmh = 2.0f))
            assertFalse(t.isExhaustMotionAudible)
            assertEquals(MotionState.STOPPED_MUTED, t.motionState)
        }

        // At 1.8 km/h WITH takeoff active unmutes after 0.15s (8 steps of 20ms = 0.16s)
        var unmuted = false
        for (i in 1..8) {
            val t = engine.update(sample(clock.advanceMillis(20L), speedKmh = 1.8f, isTakeoff = true))
            if (i < 7) {
                assertFalse("Should remain muted before 0.15s hold", t.isExhaustMotionAudible)
            }
            if (t.isExhaustMotionAudible) {
                unmuted = true
                assertEquals(MotionState.TAKEOFF_ANTICIPATION, t.motionState)
            }
        }
        assertTrue("Expected unmute at 1.8 km/h with takeoff after 0.15s", unmuted)

        // Drop to 0.9 km/h without takeoff: stays audible until 1.20s hold completes
        for (i in 1..59) {
            val t = engine.update(sample(clock.advanceMillis(20L), speedKmh = 0.9f))
            assertTrue("Should stay audible before 1.20s mute hold (step $i)", t.isExhaustMotionAudible)
        }
        val muted = engine.update(sample(clock.advanceMillis(20L), speedKmh = 0.9f))
        assertFalse(muted.isExhaustMotionAudible)
        assertEquals(MotionState.STOPPED_MUTED, muted.motionState)
    }

    @Test
    fun throttleLoadAndDecelOverrunRespectThresholdsAndAsymmetricTau() {
        val clock = FakeMonotonicClock()
        val engine = MotionStateEngine()

        // Unmute and accelerate at 2.5 m/s^2
        var accelTelemetry = engine.update(sample(clock.advanceMillis(20L), speedKmh = 15f, accelMps2 = 2.5f))
        for (i in 0 until 20) {
            accelTelemetry = engine.update(sample(clock.advanceMillis(20L), speedKmh = 15f, accelMps2 = 2.5f))
        }
        assertTrue(accelTelemetry.isExhaustMotionAudible)
        assertEquals(MotionState.MOVING, accelTelemetry.motionState)
        assertTrue("Expected elevated throttleLoad, got ${accelTelemetry.throttleLoad}", accelTelemetry.throttleLoad > 0.6f)
        assertEquals(0f, accelTelemetry.decelOverrun, 1e-4f)

        // Hard decel at 15 km/h (a = -2.2 < -0.6 && v > 5.0) rises rapidly (tau = 0.08s)
        var decelTelemetry = accelTelemetry
        for (i in 0 until 6) {
            decelTelemetry = engine.update(sample(clock.advanceMillis(20L), speedKmh = 15f, accelMps2 = -2.2f))
        }
        assertEquals(MotionState.COASTING_DECEL, decelTelemetry.motionState)
        assertTrue("Expected fast overrun rise, got ${decelTelemetry.decelOverrun}", decelTelemetry.decelOverrun > 0.45f)

        // Release decel: tau = 0.25s decays slower than attack
        val afterRelease100ms = (0 until 5).fold(decelTelemetry) { _, _ ->
            engine.update(sample(clock.advanceMillis(20L), speedKmh = 12f, accelMps2 = 0f))
        }
        assertTrue(afterRelease100ms.decelOverrun < decelTelemetry.decelOverrun)
        assertTrue("Expected gradual release tail", afterRelease100ms.decelOverrun > 0.15f)

        // Below 5.0 km/h: decelOverrun must decay toward 0 even with a < -0.6
        val lowSpeedDecel = (0 until 60).fold(afterRelease100ms) { _, _ ->
            engine.update(sample(clock.advanceMillis(20L), speedKmh = 4.0f, accelMps2 = -2.0f))
        }
        assertTrue("Expected no overrun at <= 5 km/h, got ${lowSpeedDecel.decelOverrun}", lowSpeedDecel.decelOverrun < 0.02f)
    }

    @Test
    fun statePriorityMatchesSpecificationAndResetClearsState() {
        val clock = FakeMonotonicClock()
        val engine = MotionStateEngine()

        // Unmute first
        for (i in 0 until 10) {
            engine.update(sample(clock.advanceMillis(20L), speedKmh = 12f, accelMps2 = 1.0f))
        }

        // STALE_FALLBACK overrides TAKEOFF_ANTICIPATION and COASTING_DECEL
        val stale = engine.update(
            sample(clock.advanceMillis(20L), speedKmh = 12f, accelMps2 = -2.0f, isTakeoff = true, isStale = true),
        )
        assertEquals(MotionState.STALE_FALLBACK, stale.motionState)
        assertTrue(stale.isExhaustMotionAudible)

        // Stale decayed to stop (<= 1.0 km/h) mutes immediately while remaining STALE_FALLBACK
        val staleStopped = engine.update(sample(clock.advanceMillis(20L), speedKmh = 0.5f, isStale = true))
        assertEquals(MotionState.STALE_FALLBACK, staleStopped.motionState)
        assertFalse(staleStopped.isExhaustMotionAudible)

        // STOPPED_MUTED overrides TAKEOFF_ANTICIPATION while muted
        val mutedTakeoff = engine.update(sample(clock.advanceMillis(20L), speedKmh = 1.5f, isTakeoff = true))
        assertEquals(MotionState.STOPPED_MUTED, mutedTakeoff.motionState)
        assertFalse(mutedTakeoff.isExhaustMotionAudible)

        // Reset restores clean muted state
        for (i in 0 until 10) {
            engine.update(sample(clock.advanceMillis(20L), speedKmh = 15f))
        }
        engine.reset()
        val afterReset = engine.update(sample(clock.advanceMillis(20L), speedKmh = 0f))
        assertEquals(MotionState.STOPPED_MUTED, afterReset.motionState)
        assertFalse(afterReset.isExhaustMotionAudible)
        assertEquals(0f, afterReset.throttleLoad, 0f)
        assertEquals(0f, afterReset.decelOverrun, 0f)
    }

    private fun sample(
        timestampNanos: Long,
        speedKmh: Float,
        accelMps2: Float = 0f,
        isTakeoff: Boolean = false,
        isStale: Boolean = false,
    ): SpeedSample = SpeedSample(
        timestampNanos = timestampNanos,
        speedMps = speedKmh / 3.6f,
        accelMps2 = accelMps2,
        confidence = if (isStale) 0f else 1f,
        isTakeoffActive = isTakeoff,
        isStale = isStale,
        sourceKind = SpeedSourceKind.GPS_IMU,
    )
}
