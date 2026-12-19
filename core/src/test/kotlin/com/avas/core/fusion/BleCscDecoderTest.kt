package com.avas.core.fusion

import com.avas.core.telemetry.RawBleCscMeasurement
import com.avas.core.telemetry.SpeedSample
import com.avas.core.telemetry.SpeedSourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BleCscDecoderTest {

    @Test
    fun rollover16BitEventTime65530To518YieldsExactFiniteSpeed() {
        val clock = FakeMonotonicClock()
        val circumferenceM = 2.096f
        val decoder = BleCscDecoder(wheelCircumferenceM = circumferenceM)

        val t0 = clock.advanceMillis(500L)
        val first = decoder.onMeasurement(
            RawBleCscMeasurement(
                timestampNanos = t0,
                cumulativeWheelRevolutions = 100L,
                lastWheelEventTime1024 = 65_530,
            ),
        )
        assertEquals(0f, first.speedMps, 0f)
        assertEquals(SpeedSourceKind.BLE_CSC, first.sourceKind)
        assertFalse(first.isStale)

        // (518 - 65530) and 0xFFFF == 524 ticks at 1/1024s => dt = 524 / 1024 s
        val t1 = clock.advanceMillis(512L)
        val rolled = decoder.onMeasurement(
            RawBleCscMeasurement(
                timestampNanos = t1,
                cumulativeWheelRevolutions = 102L,
                lastWheelEventTime1024 = 518,
            ),
        )
        val expectedSpeedMps = ((2.0 * circumferenceM.toDouble()) / (524.0 / 1024.0)).toFloat()
        assertTrue(rolled.speedMps.isFinite())
        assertTrue(rolled.accelMps2.isFinite())
        assertEquals(expectedSpeedMps, rolled.speedMps, 1e-4f)
        assertEquals(1f, rolled.confidence, 0f)
        assertFalse(rolled.isStale)
    }

    @Test
    fun uint32RevolutionRolloverComputesExactDelta() {
        val clock = FakeMonotonicClock()
        val circumferenceM = 2.0f
        val decoder = BleCscDecoder(wheelCircumferenceM = circumferenceM)

        val t0 = clock.advanceMillis(500L)
        decoder.onMeasurement(
            RawBleCscMeasurement(
                timestampNanos = t0,
                cumulativeWheelRevolutions = 0xFFFF_FFFEL,
                lastWheelEventTime1024 = 1_000,
            ),
        )

        // Rollover from 0xFFFF_FFFE to 2 => deltaRevs = 4; deltaTime = 1024 ticks = 1.0s => 8.0 m/s
        val t1 = clock.advanceMillis(1000L)
        val sample = decoder.onMeasurement(
            RawBleCscMeasurement(
                timestampNanos = t1,
                cumulativeWheelRevolutions = 2L,
                lastWheelEventTime1024 = 2_024,
            ),
        )
        assertEquals(8.0f, sample.speedMps, 1e-4f)
    }

    @Test
    fun noRevolutionOver2sDecaysNotStaleAndDisconnectOver2Point5sSetsStale() {
        val clock = FakeMonotonicClock()
        val decoder = BleCscDecoder(wheelCircumferenceM = 2.0f)
        val received = mutableListOf<SpeedSample>()
        decoder.start { received.add(it) }

        val t0 = clock.advanceMillis(500L)
        decoder.onMeasurement(RawBleCscMeasurement(t0, cumulativeWheelRevolutions = 10L, lastWheelEventTime1024 = 0))
        val t1 = clock.advanceMillis(500L)
        val moving = decoder.onMeasurement(
            RawBleCscMeasurement(t1, cumulativeWheelRevolutions = 12L, lastWheelEventTime1024 = 512),
        )
        assertEquals(8.0f, moving.speedMps, 1e-4f)

        // Connected BLE packets arrive every 500ms with 0 new revs for 3.5s -> decays with isStale=false
        var lastConnected = moving
        for (i in 0 until 7) {
            val now = clock.advanceMillis(500L)
            lastConnected = decoder.onMeasurement(
                RawBleCscMeasurement(now, cumulativeWheelRevolutions = 12L, lastWheelEventTime1024 = 512),
            )
            assertFalse("Connected no-rev packet must keep isStale=false", lastConnected.isStale)
            assertEquals(1f, lastConnected.confidence, 0f)
        }
        assertTrue("Expected no-rev speed decay, got ${lastConnected.speedMps}", lastConnected.speedMps < 1.0f)

        // Resume motion then disconnect (no packets for > 2.5s) -> isStale=true, confidence=0f, decays to 0
        val tResume = clock.advanceMillis(500L)
        decoder.onMeasurement(RawBleCscMeasurement(tResume, cumulativeWheelRevolutions = 14L, lastWheelEventTime1024 = 1024))
        var staleSample = decoder.tick(clock.advanceMillis(20L))
        for (i in 0 until 300) {
            staleSample = decoder.tick(clock.advanceMillis(20L))
        }
        assertTrue("Expected disconnect stale after > 2.5s", staleSample.isStale)
        assertEquals(0f, staleSample.confidence, 0f)
        assertTrue("Expected speed decayed near zero, got ${staleSample.speedMps}", staleSample.speedMps < 0.8f)
        assertTrue(received.isNotEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveWheelCircumference() {
        BleCscDecoder(wheelCircumferenceM = 0f)
    }

    @Test
    fun handlesZeroTickDeltaAndResetSafely() {
        val clock = FakeMonotonicClock()
        val decoder = BleCscDecoder(wheelCircumferenceM = 2.0f)

        val t0 = clock.advanceMillis(500L)
        decoder.onMeasurement(RawBleCscMeasurement(t0, cumulativeWheelRevolutions = 1L, lastWheelEventTime1024 = 100))
        val t1 = clock.advanceMillis(500L)
        val sameTick = decoder.onMeasurement(
            RawBleCscMeasurement(t1, cumulativeWheelRevolutions = 2L, lastWheelEventTime1024 = 100),
        )
        assertTrue(sameTick.speedMps.isFinite())
        assertEquals(0f, sameTick.speedMps, 0f)

        decoder.reset()
        val afterReset = decoder.tick(clock.advanceMillis(20L))
        assertEquals(0f, afterReset.speedMps, 0f)
        assertFalse(afterReset.isStale)
    }
}
