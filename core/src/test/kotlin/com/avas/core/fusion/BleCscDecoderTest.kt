package com.avas.core.fusion

import com.avas.core.telemetry.RawBleCscMeasurement
import com.avas.core.telemetry.SpeedSample
import com.avas.core.telemetry.SpeedSourceKind
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun scooterWheelSizes8_10_11InchRamp0To80KmhAccurately() {
        val circumferences = floatArrayOf(0.638f, 0.798f, 0.878f)
        val decoder = BleCscDecoder()
        assertEquals(BleCscDecoder.DEFAULT_WHEEL_CIRCUMFERENCE_M, decoder.wheelCircumferenceM, 0f)

        for (circumferenceM in circumferences) {
            val clock = FakeMonotonicClock()
            decoder.setWheelCircumferenceM(circumferenceM)
            assertEquals(circumferenceM, decoder.wheelCircumferenceM, 0f)
            assertFalse(decoder.hasBaseline)
            assertFalse(decoder.hasValidDelta)

            // Idempotent set with same circumference preserves state once baseline exists
            var totalRevs = 100L
            var simTimeSec = 0.0
            var distanceM = 0.0
            var lastEventTimeSec = 0.0

            val tStart = clock.nowNanos()
            decoder.onMeasurement(
                RawBleCscMeasurement(
                    timestampNanos = tStart,
                    cumulativeWheelRevolutions = totalRevs,
                    lastWheelEventTime1024 = 0,
                ),
            )
            decoder.setWheelCircumferenceM(circumferenceM)
            assertTrue("Idempotent setWheelCircumferenceM must not reset baseline", decoder.hasBaseline)

            // Ramp 0 -> 80 km/h (22.222 m/s) over 5s, then cruise at 80 km/h for 2s
            val targetMps = 80.0 / 3.6
            val rampSec = 5.0
            val dtStepSec = 0.05
            var lastSample = SpeedSample.zero(SpeedSourceKind.BLE_CSC, tStart)
            for (step in 1..140) {
                val prevTime = simTimeSec
                simTimeSec = step * dtStepSec
                val v0 = if (prevTime < rampSec) targetMps * (prevTime / rampSec) else targetMps
                val v1 = if (simTimeSec < rampSec) targetMps * (simTimeSec / rampSec) else targetMps
                val stepDist = 0.5 * (v0 + v1) * dtStepSec
                val prevDist = distanceM
                distanceM += stepDist

                val prevRevCount = floor(prevDist / circumferenceM).toLong()
                val newRevCount = floor(distanceM / circumferenceM).toLong()
                if (newRevCount > prevRevCount) {
                    val lastRevDist = newRevCount * circumferenceM.toDouble()
                    val frac = if (stepDist > 0.0) ((lastRevDist - prevDist) / stepDist).coerceIn(0.0, 1.0) else 1.0
                    lastEventTimeSec = prevTime + frac * dtStepSec
                    totalRevs += (newRevCount - prevRevCount)
                }

                val now = clock.advanceMillis(50L)
                val eventTicks = (lastEventTimeSec * 1024.0).roundToInt() and 0xFFFF
                lastSample = decoder.onMeasurement(
                    RawBleCscMeasurement(
                        timestampNanos = now,
                        cumulativeWheelRevolutions = totalRevs,
                        lastWheelEventTime1024 = eventTicks,
                    ),
                )
                assertTrue(lastSample.speedMps.isFinite())
                assertTrue(lastSample.accelMps2.isFinite())
                assertFalse(lastSample.isStale)
            }

            val relError = abs(lastSample.speedMps - targetMps.toFloat()) / targetMps.toFloat()
            assertTrue(
                "Circumference $circumferenceM m at 80 km/h exceeded 1% error: ${lastSample.speedKmh} km/h (err=${relError * 100f}%)",
                relError < 0.01f,
            )
        }
    }

    @Test
    fun eightInchWheel60And80KmhWith9MsJitterStaysUnder1PercentError() {
        val circumferenceM = 0.638f
        val jitterPatternMs = longArrayOf(-9L, 9L, -7L, 8L, -9L, 6L, -8L, 9L, -5L, 7L)

        for (targetKmh in floatArrayOf(60f, 80f)) {
            val clock = FakeMonotonicClock()
            val decoder = BleCscDecoder(wheelCircumferenceM = circumferenceM)
            val targetMps = targetKmh / 3.6
            val revPeriodSec = circumferenceM / targetMps

            var simSec = 0.0
            var totalRevs = 500L
            var lastRevIdx = 0L
            var lastEventTicks = 12_345

            val t0 = clock.nowNanos()
            decoder.onMeasurement(
                RawBleCscMeasurement(
                    timestampNanos = t0,
                    cumulativeWheelRevolutions = totalRevs,
                    lastWheelEventTime1024 = lastEventTicks,
                ),
            )

            // 30 ms nominal BLE connection interval with +/-9 ms delivery jitter
            var maxRelError = 0f
            var verifiedSamples = 0
            for (i in 1..100) {
                val nominalMs = i * 30L
                val jitterMs = jitterPatternMs[i % jitterPatternMs.size]
                val deliveryMs = nominalMs + jitterMs
                val nowNanos = t0 + deliveryMs * 1_000_000L
                simSec = deliveryMs / 1000.0

                val revIdx = floor(simSec / revPeriodSec).toLong()
                if (revIdx > lastRevIdx) {
                    totalRevs += (revIdx - lastRevIdx)
                    val exactRevTimeSec = revIdx * revPeriodSec
                    lastEventTicks = (12_345 + (exactRevTimeSec * 1024.0).roundToInt()) and 0xFFFF
                    lastRevIdx = revIdx
                }

                val sample = decoder.onMeasurement(
                    RawBleCscMeasurement(
                        timestampNanos = nowNanos,
                        cumulativeWheelRevolutions = totalRevs,
                        lastWheelEventTime1024 = lastEventTicks,
                    ),
                )

                // After initial 150 ms window warmup (~>= 96 ticks), every reading must be within 1%
                if (deliveryMs >= 180L) {
                    val relErr = abs(sample.speedMps - targetMps.toFloat()) / targetMps.toFloat()
                    if (relErr > maxRelError) maxRelError = relErr
                    verifiedSamples++
                }
            }

            assertTrue("Expected verified samples at $targetKmh km/h", verifiedSamples > 50)
            assertTrue(
                "8-inch wheel at $targetKmh km/h with +/-9ms jitter had max error ${maxRelError * 100f}% (>= 1%)",
                maxRelError < 0.01f,
            )
        }
    }

    @Test
    fun parseCscMeasurementPayloadDecodesExactVectorAndWheelPlusCrank() {
        val ts = 9_876_543_210L
        val exactVector = byteArrayOf(
            0x01.toByte(),
            0x78.toByte(),
            0x56.toByte(),
            0x34.toByte(),
            0xF2.toByte(),
            0xCD.toByte(),
            0xAB.toByte(),
        )
        val parsed = BleCscDecoder.parseCscMeasurementPayload(exactVector, ts)
        assertNotNull(parsed)
        assertEquals(ts, parsed!!.timestampNanos)
        assertEquals(4_063_516_280L, parsed.cumulativeWheelRevolutions)
        assertEquals(43_981, parsed.lastWheelEventTime1024)

        // Wheel + crank (flags 0x03, 11 bytes) must also parse wheel fields
        val wheelAndCrank = byteArrayOf(
            0x03.toByte(),
            0x78.toByte(),
            0x56.toByte(),
            0x34.toByte(),
            0xF2.toByte(),
            0xCD.toByte(),
            0xAB.toByte(),
            0x10.toByte(),
            0x00.toByte(),
            0x20.toByte(),
            0x01.toByte(),
        )
        val parsedBoth = BleCscDecoder.parseCscMeasurementPayload(wheelAndCrank, ts + 1L)
        assertNotNull(parsedBoth)
        assertEquals(4_063_516_280L, parsedBoth!!.cumulativeWheelRevolutions)
        assertEquals(43_981, parsedBoth.lastWheelEventTime1024)
    }

    @Test
    fun parseCscMeasurementPayloadRejectsCrankOnlyShortAndReservedBitPayloads() {
        val ts = 1_000L
        // Empty
        assertNull(BleCscDecoder.parseCscMeasurementPayload(byteArrayOf(), ts))
        // Flags 0x00 (no wheel)
        assertNull(BleCscDecoder.parseCscMeasurementPayload(ByteArray(7) { 0x00 }, ts))
        // Crank-only 0x02
        assertNull(
            BleCscDecoder.parseCscMeasurementPayload(
                byteArrayOf(0x02, 0x01, 0x00, 0x02, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00),
                ts,
            ),
        )
        // Short 3-byte payload with wheel flag 0x01
        assertNull(BleCscDecoder.parseCscMeasurementPayload(byteArrayOf(0x01, 0x10, 0x20), ts))
        // Short 6-byte payload with wheel flag 0x01
        assertNull(BleCscDecoder.parseCscMeasurementPayload(byteArrayOf(0x01, 1, 2, 3, 4, 5), ts))
        // Wheel + crank (0x03) with only 10 bytes (< 11 required)
        assertNull(BleCscDecoder.parseCscMeasurementPayload(ByteArray(10) { i -> if (i == 0) 0x03 else 0x01 }, ts))
        // Reserved bits set (0x04, 0x05, 0x81, 0xFF)
        assertNull(BleCscDecoder.parseCscMeasurementPayload(ByteArray(11) { i -> if (i == 0) 0x05 else 0x01 }, ts))
        assertNull(BleCscDecoder.parseCscMeasurementPayload(ByteArray(11) { i -> if (i == 0) 0x81.toByte() else 0x01 }, ts))
        assertNull(BleCscDecoder.parseCscMeasurementPayload(ByteArray(11) { i -> if (i == 0) 0xFF.toByte() else 0x01 }, ts))
    }

    @Test
    fun counterReboot5000To1RecoversCleanlyViaProvisionalAnchorQ() {
        val clock = FakeMonotonicClock()
        val circumferenceM = 0.638f
        val decoder = BleCscDecoder(wheelCircumferenceM = circumferenceM)

        // Establish cruising speed ~10.0 m/s (36 km/h) around revs = 5000
        // 5 revs * 0.638m / (327 / 1024 s) = 9.989 m/s
        var now = clock.advanceMillis(500L)
        decoder.onMeasurement(RawBleCscMeasurement(now, cumulativeWheelRevolutions = 4995L, lastWheelEventTime1024 = 10_000))
        now = clock.advanceMillis(319L)
        val cruise = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 5000L, lastWheelEventTime1024 = 10_327),
        )
        assertEquals(9.989f, cruise.speedMps, 0.05f)

        // Sensor reboots to revs = 1, event = 100 -> rejected from A, stored in Q, no spike or drop
        now = clock.advanceMillis(319L)
        val rebootFirst = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 1L, lastWheelEventTime1024 = 100),
        )
        assertEquals("Reboot first packet must not spike or drop to zero", cruise.speedMps, rebootFirst.speedMps, 0.05f)
        assertFalse(rebootFirst.isStale)

        // Next measurement consistent with Q (revs = 6, deltaRevs = 5, deltaTicks = 327) -> promotes Q -> A
        now = clock.advanceMillis(319L)
        val recovered = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 6L, lastWheelEventTime1024 = 427),
        )
        assertEquals(9.989f, recovered.speedMps, 0.05f)
        assertFalse(recovered.isStale)

        // Subsequent measurement continues smoothly on new A (revs = 11, event = 754)
        now = clock.advanceMillis(319L)
        val postRecovery = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 11L, lastWheelEventTime1024 = 754),
        )
        assertEquals(9.989f, postRecovery.speedMps, 0.05f)
    }

    @Test
    fun counterRebootWhileStationaryRecoversAfter2Seconds() {
        val clock = FakeMonotonicClock()
        val decoder = BleCscDecoder(wheelCircumferenceM = 0.798f)

        var now = clock.advanceMillis(500L)
        decoder.onMeasurement(RawBleCscMeasurement(now, cumulativeWheelRevolutions = 5000L, lastWheelEventTime1024 = 2000))
        now = clock.advanceMillis(500L)
        decoder.onMeasurement(RawBleCscMeasurement(now, cumulativeWheelRevolutions = 5005L, lastWheelEventTime1024 = 2512))

        // Sensor reboots to revs = 1, event = 100 and remains stationary for 2.5s
        var sample = SpeedSample.zero(SpeedSourceKind.BLE_CSC, now)
        for (i in 0..5) {
            now = clock.advanceMillis(500L)
            sample = decoder.onMeasurement(
                RawBleCscMeasurement(now, cumulativeWheelRevolutions = 1L, lastWheelEventTime1024 = 100),
            )
            assertFalse(sample.isStale)
        }
        assertEquals(0f, sample.speedMps, 0f)
        assertTrue(decoder.hasValidDelta)

        // Motion resumes on rebooted counter (gap <= 4s from Q's anchor) -> valid speed immediately
        now = clock.advanceMillis(500L)
        val moving = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 4L, lastWheelEventTime1024 = 3172),
        )
        val expected = ((3.0 * 0.798) / (3072.0 / 1024.0)).toFloat()
        assertEquals(expected, moving.speedMps, 0.05f)
    }

    @Test
    fun singleCorruptSpikeRejectedWhileTrustedAnchorAStaysIntact() {
        val clock = FakeMonotonicClock()
        val circumferenceM = 0.638f
        val decoder = BleCscDecoder(wheelCircumferenceM = circumferenceM)

        // Steady ~8.33 m/s (30 km/h): 4 revs in 314 ticks (0.3066 s) -> 8.322 m/s
        var now = clock.advanceMillis(500L)
        decoder.onMeasurement(RawBleCscMeasurement(now, cumulativeWheelRevolutions = 100L, lastWheelEventTime1024 = 1000))
        now = clock.advanceMillis(307L)
        val baseline = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 104L, lastWheelEventTime1024 = 1314),
        )
        assertEquals(8.322f, baseline.speedMps, 0.05f)

        // Corrupt spike (+40 revs in 0.15s -> 170 m/s): rejected, A stays at (104, 1314)
        now = clock.advanceMillis(150L)
        val afterExtremeSpike = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 144L, lastWheelEventTime1024 = 1468),
        )
        assertEquals(baseline.speedMps, afterExtremeSpike.speedMps, 1e-4f)

        // Corrupt mid-range jump spike (+15 revs in 0.3s -> ~32 m/s, implausible jump from 8.3 m/s)
        now = clock.advanceMillis(150L)
        val afterJumpSpike = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 119L, lastWheelEventTime1024 = 1621),
        )
        assertEquals(baseline.speedMps, afterJumpSpike.speedMps, 1e-4f)

        // Normal packet consistent with original A (104 -> 112 revs in 628 ticks over 614 ms)
        now = clock.advanceMillis(314L)
        val afterRecovery = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 112L, lastWheelEventTime1024 = 1942),
        )
        assertEquals(8.322f, afterRecovery.speedMps, 0.05f)
    }

    @Test
    fun stationary70SecondsGuards64SecondUint16Aliasing() {
        val clock = FakeMonotonicClock()
        val circumferenceM = 0.798f
        val decoder = BleCscDecoder(wheelCircumferenceM = circumferenceM)

        // Move at ~8 m/s then stop
        var now = clock.advanceMillis(500L)
        decoder.onMeasurement(RawBleCscMeasurement(now, cumulativeWheelRevolutions = 200L, lastWheelEventTime1024 = 5000))
        now = clock.advanceMillis(500L)
        val moving = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 205L, lastWheelEventTime1024 = 5512),
        )
        assertTrue(moving.speedMps > 7.5f)

        // Stay stationary for 70s with 1 Hz no-rev packets
        var stationary = moving
        for (sec in 1..70) {
            now = clock.advanceMillis(1000L)
            stationary = decoder.onMeasurement(
                RawBleCscMeasurement(now, cumulativeWheelRevolutions = 205L, lastWheelEventTime1024 = 5512),
            )
            assertFalse(stationary.isStale)
        }
        assertEquals(0f, stationary.speedMps, 0f)

        // At 70.1s, wheel moves 1 rev; wrapped uint16 event time produces small deltaTicks = 102 (~0.1s)
        // Naive decoder would report 0.798 / 0.1 = 8.0 m/s (~29 km/h) or higher; aliasing guard must reject!
        now = clock.advanceMillis(100L)
        val wrappedEventTicks = (5512 + 102) and 0xFFFF
        val aliased = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 206L, lastWheelEventTime1024 = wrappedEventTicks),
        )
        assertEquals("64s uint16 aliasing must not produce false motion", 0f, aliased.speedMps, 0f)

        // Subsequent real revolution 400 ms later promotes Q -> A cleanly with true speed
        now = clock.advanceMillis(400L)
        val nextEventTicks = (wrappedEventTicks + 410) and 0xFFFF
        val resumed = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 207L, lastWheelEventTime1024 = nextEventTicks),
        )
        val expectedSpeedMps = (circumferenceM / (410.0 / 1024.0)).toFloat()
        assertEquals(expectedSpeedMps, resumed.speedMps, 0.02f)
    }

    @Test
    fun singleDecayClockAvoidsDoubleDecayWhenMixingTicksAndZeroRevPackets() {
        val clockPacketsOnly = FakeMonotonicClock()
        val clockWithTicks = FakeMonotonicClock()
        val decoderPacketsOnly = BleCscDecoder(wheelCircumferenceM = 2.0f)
        val decoderWithTicks = BleCscDecoder(wheelCircumferenceM = 2.0f)

        val t0A = clockPacketsOnly.advanceMillis(500L)
        val t0B = clockWithTicks.advanceMillis(500L)
        decoderPacketsOnly.onMeasurement(RawBleCscMeasurement(t0A, 10L, 0))
        decoderWithTicks.onMeasurement(RawBleCscMeasurement(t0B, 10L, 0))

        val t1A = clockPacketsOnly.advanceMillis(500L)
        val t1B = clockWithTicks.advanceMillis(500L)
        decoderPacketsOnly.onMeasurement(RawBleCscMeasurement(t1A, 12L, 512))
        decoderWithTicks.onMeasurement(RawBleCscMeasurement(t1B, 12L, 512))

        // Advance 3.0s with 500 ms no-rev packets; decoderWithTicks also ticks every 20 ms
        var sampleA = SpeedSample.zero(SpeedSourceKind.BLE_CSC, t1A)
        var sampleB = SpeedSample.zero(SpeedSourceKind.BLE_CSC, t1B)
        for (pkt in 0 until 6) {
            val nowA = clockPacketsOnly.advanceMillis(500L)
            sampleA = decoderPacketsOnly.onMeasurement(RawBleCscMeasurement(nowA, 12L, 512))

            for (tickStep in 0 until 25) {
                val tickNow = clockWithTicks.advanceMillis(20L)
                decoderWithTicks.tick(tickNow)
            }
            sampleB = decoderWithTicks.onMeasurement(RawBleCscMeasurement(clockWithTicks.nowNanos(), 12L, 512))
        }

        assertEquals(
            "Single decay clock must yield identical decay with or without 50 Hz ticks",
            sampleA.speedMps,
            sampleB.speedMps,
            0.01f,
        )
    }

    @Test
    fun setWheelCircumferenceMValidatesBoundsAndFinite() {
        val decoder = BleCscDecoder()
        decoder.setWheelCircumferenceM(0.40f)
        assertEquals(0.40f, decoder.wheelCircumferenceM, 0f)
        decoder.setWheelCircumferenceM(2.60f)
        assertEquals(2.60f, decoder.wheelCircumferenceM, 0f)

        for (invalid in floatArrayOf(0.39f, 2.61f, 0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            var threw = false
            try {
                decoder.setWheelCircumferenceM(invalid)
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue("Expected IllegalArgumentException for circumference $invalid", threw)
        }
    }

    @Test
    fun rejectsWallClockEventTimeMismatchOver1Point25sAndRevGapOver4s() {
        val clock = FakeMonotonicClock()
        val circumferenceM = 0.798f
        val decoder = BleCscDecoder(wheelCircumferenceM = circumferenceM)

        // Establish anchor A at ~8.0 m/s
        var now = clock.advanceMillis(500L)
        decoder.onMeasurement(RawBleCscMeasurement(now, cumulativeWheelRevolutions = 100L, lastWheelEventTime1024 = 1000))
        now = clock.advanceMillis(500L)
        val established = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 105L, lastWheelEventTime1024 = 1512),
        )
        assertEquals(7.98f, established.speedMps, 0.05f)

        // Mismatch > 1.25s: wallDt = 0.4s, dtEvent = 2.0s (2048 ticks) -> mismatch = 1.6s -> rejected, A stays intact
        now = clock.advanceMillis(400L)
        val mismatched = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 109L, lastWheelEventTime1024 = 3560),
        )
        assertEquals(established.speedMps, mismatched.speedMps, 1e-4f)

        // Subsequent normal packet consistent with A (wallDt = 0.8s, dtEvent = 0.8s = 819 ticks, 8 revs)
        now = clock.advanceMillis(400L)
        val recoveredFromA = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 113L, lastWheelEventTime1024 = 2331),
        )
        assertEquals(7.98f, recoveredFromA.speedMps, 0.08f)

        // Now stay connected with no-rev packets for 4.5s (> 4s rev gap)
        for (i in 1..9) {
            now = clock.advanceMillis(500L)
            decoder.onMeasurement(RawBleCscMeasurement(now, cumulativeWheelRevolutions = 113L, lastWheelEventTime1024 = 2331))
        }

        // First rev after 4.5s gap -> rejected from A (> 4s), stored in Q
        now = clock.advanceMillis(200L)
        val afterGapFirst = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 114L, lastWheelEventTime1024 = (2331 + 4813) and 0xFFFF),
        )
        assertEquals(0f, afterGapFirst.speedMps, 0.05f)

        // Next rev 300 ms later -> promotes Q -> A with exact speed
        now = clock.advanceMillis(300L)
        val afterGapSecond = decoder.onMeasurement(
            RawBleCscMeasurement(now, cumulativeWheelRevolutions = 115L, lastWheelEventTime1024 = (2331 + 4813 + 307) and 0xFFFF),
        )
        val expected = (circumferenceM / (307.0 / 1024.0)).toFloat()
        assertEquals(expected, afterGapSecond.speedMps, 0.05f)
    }
}
