package com.avas.core.fusion

import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SpeedSample
import com.avas.core.telemetry.SpeedSourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimulatorSpeedSourceTest {

    @Test
    fun clampsTargetSpeed0To40KmhAndReportsFullConfidence() {
        val clock = FakeMonotonicClock()
        val source = SimulatorSpeedSource(clock)
        val received = mutableListOf<SpeedSample>()
        source.start { received.add(it) }

        assertEquals(SpeedSourceKind.SIMULATOR, source.kind)
        source.setTargetSpeedKmh(95f)
        assertEquals(95f, source.targetSpeedKmh, 1e-4f)
        source.setTargetSpeedKmh(150f)
        assertEquals(SoundPeak.CAP_KMH.toFloat(), source.targetSpeedKmh, 1e-4f)

        source.setTargetSpeedKmh(-10f)
        assertEquals(0f, source.targetSpeedKmh, 1e-4f)

        source.setTargetSpeedKmh(30f)
        var latest = source.tick(clock.advanceMillis(20L))
        for (i in 0 until 100) {
            latest = source.tick(clock.advanceMillis(20L))
        }
        assertEquals(30f, latest.speedKmh, 0.25f)
        assertEquals(1f, latest.confidence, 0f)
        assertFalse(latest.isStale)
        assertEquals(101, received.size)

        source.stop()
        source.tick(clock.advanceMillis(20L))
        assertEquals(101, received.size)
    }

    @Test
    fun takeoffPulseUnmutesAndTunnelStaleTriggerDecaysToSilence() {
        val clock = FakeMonotonicClock()
        val source = SimulatorSpeedSource(clock)
        val engine = MotionStateEngine()

        // Takeoff pulse from 0 km/h target triggers TAKEOFF_ANTICIPATION and unmutes
        source.triggerTakeoffPulse(durationSec = 0.6f, peakKmh = 6.0f)
        var sawTakeoffAudible = false
        for (i in 0 until 25) {
            val telemetry = engine.update(source.tick(clock.advanceMillis(20L)))
            if (telemetry.isExhaustMotionAudible && telemetry.motionState == MotionState.TAKEOFF_ANTICIPATION) {
                sawTakeoffAudible = true
            }
        }
        assertTrue("Expected audible TAKEOFF_ANTICIPATION from takeoff pulse", sawTakeoffAudible)

        // Cruise at 25 km/h then trigger simulated tunnel stale
        source.setTargetSpeedKmh(25f)
        for (i in 0 until 100) {
            engine.update(source.tick(clock.advanceMillis(20L)))
        }

        source.setTunnelStale(true)
        assertTrue(source.isTunnelStale)
        var lastStale = engine.update(source.tick(clock.advanceMillis(20L)))
        for (i in 0 until 260) {
            lastStale = engine.update(source.tick(clock.advanceMillis(20L)))
        }
        assertTrue(lastStale.isStale)
        assertEquals(MotionState.STALE_FALLBACK, lastStale.motionState)
        assertEquals(0f, lastStale.confidence, 0f)
        assertFalse(lastStale.isExhaustMotionAudible)

        source.reset()
        val afterReset = source.tick(clock.advanceMillis(20L))
        assertEquals(0f, afterReset.speedMps, 0f)
        assertFalse(afterReset.isStale)
        assertEquals(1f, afterReset.confidence, 0f)
    }
}
