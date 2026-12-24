package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SoundResponseCurve
import com.avas.core.telemetry.SynthControlSnapshot
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class VirtualShiftAndCeremonyUnitTest {
    private val turbine = ExhaustPreset.SF_EV_TURBINE
    private val up = floatArrayOf(0.22f, 0.45f, 0.70f)
    private val down = floatArrayOf(0.16f, 0.37f, 0.61f)
    private val offsets = floatArrayOf(0f, 0.235f, 0.47f, 0.705f)

    private fun frames(ms: Int) = ms * 48

    private fun progress(speed: Float, peak: Int, gear: Int): Float {
        fun ramp(start: Double, end: Double): Double {
            val u = ((speed.toDouble() / peak - start) / (end - start)).coerceIn(0.0, 1.0)
            return 3 * u * u - 2 * u * u * u
        }
        val value = sfSpeedProgress(speed, peak) + 0.235 * ramp(0.08, 0.22) +
            0.235 * ramp(0.45, 0.70) + 0.235 * ramp(0.70, 1.0) - offsets[gear - 1]
        return value.toFloat().coerceIn(0f, 1f)
    }

    @Test
    fun allPeakSettingsSweepEveryGearInOrderAndPreserveKneeAndCap() {
        assertEquals(81, SoundPeak.rangeKmh.count())
        for (p in SoundPeak.rangeKmh) {
            val shift = VirtualShiftEngine()
            for (sign in intArrayOf(1, -1)) {
                var gear = shift.currentGear
                var previous = shift.effectiveProgress
                var lastChange = -1000
                var changes = 0
                // 1 ms speed updates, with a real 48 kHz clock between updates.
                for (ms in 0..4000) {
                    val step = if (sign == 1) ms else 4000 - ms
                    val speed = (p + 5) * step / 4000f
                    repeat(48) { shift.processSample(speed, p) }
                    val actual = shift.effectiveProgress
                    assertTrue(actual in 0f..1f)
                    if (shift.currentGear != gear) {
                        assertEquals("P=$p v=$speed", gear + sign, shift.currentGear)
                        assertTrue(ms - lastChange >= 350)
                        lastChange = ms
                        gear = shift.currentGear
                        changes++
                    }
                    // Only the specified shift interpolation and rev-match may reverse slope.
                    if (ms - lastChange > (if (sign == 1) 24 else 110)) {
                        assertTrue((actual - previous) * sign >= -1e-6f)
                        assertEquals(progress(speed, p, gear), actual, 5e-7f)
                    }
                    if (speed >= p) assertEquals(sfSpeedProgress(speed, p), actual, 0f)
                    previous = actual
                }
                assertEquals("P=$p direction=$sign", 3, changes)
                assertEquals(if (sign == 1) 4 else 1, gear)
            }
            repeat(frames(80)) { shift.processSample(p.toFloat(), p) }
            assertEquals(0.95f, shift.effectiveProgress, 0f)
            assertEquals(1f, shift.processSample(SoundPeak.CAP_KMH.toFloat(), p), 0f)
        }
        println("sweep peaks=81 changes=486 hunting=0 knee=0.95 cap=1.0")
    }

    @Test
    fun oscillatingAtAllSixThresholdsCannotAccumulateDwell() {
        val middle = floatArrayOf(0.18f, 0.30f, 0.54f, 0.80f)
        val ripple = FloatArray(frames(50)) { (0.8 * sin(2.0 * PI * 20 * it / 48_000)).toFloat() }
        for (p in SoundPeak.rangeKmh) {
            for (boundary in up.indices) {
                for (ascending in booleanArrayOf(true, false)) {
                    val gear = boundary + if (ascending) 1 else 2
                    val threshold = p * (if (ascending) up[boundary] else down[boundary])
                    val shift = VirtualShiftEngine()
                    repeat(frames(500)) { shift.processSample(middle[gear - 1] * p, p) }
                    assertEquals(gear, shift.currentGear)
                    repeat(frames(500)) {
                        shift.processSample(threshold + ripple[it % ripple.size], p)
                        assertEquals(gear, shift.currentGear)
                    }
                    val dwell = frames(if (ascending) 120 else 180)
                    // First clear any partial dwell remaining from the last half-cycle.
                    shift.processSample(middle[gear - 1] * p, p)
                    repeat(dwell - 1) { shift.processSample(threshold, p) }
                    assertEquals(gear, shift.currentGear)
                    shift.processSample(threshold, p)
                    assertEquals(gear + if (ascending) 1 else -1, shift.currentGear)
                }
            }
        }
        println("jitter peaks=56 boundaries=6 amplitude=0.8km/h frequency=20Hz hunting=0 dwell=120/180ms")
    }

    @Test
    fun lockoutFastSyncPeakChangesAndStoppedBoundaryAreSampleClocked() {
        val shift = VirtualShiftEngine()
        repeat(frames(120)) { shift.processSample(14f) }
        assertEquals(2, shift.currentGear)
        repeat(frames(350 + 120) - 1) { shift.processSample(28f) }
        assertEquals(2, shift.currentGear)
        shift.processSample(28f)
        assertEquals(3, shift.currentGear)
        shift.processSample(1.5f)
        assertEquals(1, shift.currentGear)
        shift.reset()

        fun sync(speed: Float, peak: Int, gear: Int) {
            val from = shift.effectiveProgress
            val to = progress(speed, peak, gear)
            repeat(frames(80)) { i ->
                val value = shift.processSample(speed, peak)
                assertEquals(1f, shift.torqueCutGain, 0f)
                assertEquals(0f, shift.transientSample, 0f)
                if (i == frames(40) - 1) assertEquals((from + to) / 2, value, 1e-6f)
            }
            assertEquals(gear, shift.currentGear)
            assertEquals(to, shift.effectiveProgress, 1e-6f)
        }
        sync(45f, 60, 4)
        sync(10f, 60, 2)
        sync(10f, 20, 3)
        sync(10f, 75, 1)
    }

    private fun envelope(frame: Int, attack: Int, hold: Int, release: Int): Float {
        val a = frame.toDouble() / frames(attack)
        val b = (frames(attack + hold + release) - frame).toDouble() / frames(release)
        return (0.5 - 0.5 * cos(PI * minOf(a, b).coerceIn(0.0, 1.0))).toFloat()
    }

    // Independent oscillator: integrate the midpoint frequency of each sample interval.
    private fun chirp(length: Int, from: Int, to: Int, ms: Int): FloatArray {
        var phase = 0.0
        return FloatArray(length) { i ->
            val sample = sin(phase)
            val hz = from + (to - from) * ((i + 0.5) / frames(ms)).coerceAtMost(1.0)
            phase += 2 * PI * hz / 48_000
            sample.toFloat()
        }
    }

    @Test
    fun upshiftCutDumpAndFilteredWhooshThenDownshiftBlipAndChirp() {
        for (p in intArrayOf(45, 60)) {
            val shift = VirtualShiftEngine()
            val upSpeed = 0.22f * p
            repeat(frames(120) - 1) { shift.processSample(upSpeed, p) }
            val dump = chirp(frames(95), 155, 92, 60)
            val mid = chirp(dump.size, 360, 220, 42)
            val harmonic = chirp(dump.size, 720, 440, 42)
            val bpf = BiquadFilter(48_000).apply { setBandPassZeroPeak(1420.0, 1.1) }
            val airBand = BiquadFilter(48_000).apply { setBandPassZeroPeak(1420.0, 1.1) }
            val noise = Xorshift32Noise()
            var minGain = 1f
            var airPeak = 0f
            val upAudio = FloatArray(dump.size) { i ->
                val value = shift.processSample(upSpeed, p)
                assertEquals(2, shift.currentGear)
                val gain = 1f - 0.75f * envelope(i, 8, 52, 34)
                assertEquals(gain, shift.torqueCutGain, 1e-6f)
                minGain = minOf(minGain, shift.torqueCutGain)
                val thump = 0.13f * envelope(i, 4, 14, 72) * dump[i] +
                    0.08f * envelope(i, 3, 10, 45) * (mid[i] - 0.28f * harmonic[i])
                val air = 0.035f * envelope(i, 7, 13, 65) * airBand.process(bpf.process(noise.nextFloat()))
                assertEquals(thump + air, shift.transientSample, 1e-6f)
                airPeak = maxOf(airPeak, abs(shift.transientSample - thump))
                if (i == frames(12) - 1) assertEquals(progress(upSpeed, p, 1) - 0.1175f, value, 1e-6f)
                if (i >= frames(24) - 1) assertEquals(progress(upSpeed, p, 2), value, 1e-6f)
                shift.transientSample
            }
            assertEquals(0.25f, minGain, 1e-6f)
            assertTrue(airPeak > 0.001f)
            assertTrue(SpectralAnalysis.peakAbs(upAudio) > 0.055f)
            assertTrue(SpectralAnalysis.maxSampleDelta(upAudio) < 0.01f)
            assertEquals(0f, upAudio.last(), 0f)

            repeat(frames(350)) { shift.processSample(upSpeed, p) }
            val downSpeed = 0.16f * p
            repeat(frames(180) - 1) { shift.processSample(downSpeed, p) }
            val match = chirp(frames(111), 165, 300, 60)
            val bark = chirp(match.size, 495, 900, 60)
            var maxBlip = 0f
            val downAudio = FloatArray(match.size) { i ->
                val value = shift.processSample(downSpeed, p)
                assertEquals(1, shift.currentGear)
                assertEquals(1f, shift.torqueCutGain, 0f)
                val u = ((i + 1f) / frames(36)).coerceAtMost(1f)
                val base = progress(downSpeed, p, 2) + 0.235f * u * u * (3 - 2 * u)
                maxBlip = maxOf(maxBlip, value - base)
                assertEquals(base + 0.13f * envelope(i, 12, 30, 68), value, 1e-6f)
                assertEquals(0.078f * envelope(i, 5, 35, 56) * (match[i] - 0.1f * bark[i]), shift.transientSample, 1e-6f)
                shift.transientSample
            }
            assertEquals(0.13f, maxBlip, 1e-6f)
            assertEquals(0.0858f, SpectralAnalysis.peakAbs(downAudio), 0.0001f)
            assertTrue(SpectralAnalysis.maxSampleDelta(downAudio) < 0.003f)
            println("P=$p minGain=$minGain dump+airPeak=${SpectralAnalysis.peakAbs(upAudio)} " +
                "airPeak=$airPeak blip=$maxBlip chirpPeak=${SpectralAnalysis.peakAbs(downAudio)}")
        }
    }

    @Test
    fun strongerModesDeepenAndExtendEveryCutAndIncreaseRevMatching() {
        for ((index, mode) in ShiftFeelMode.entries.withIndex()) {
            val shift = VirtualShiftEngine()
            fun tick(speed: Float) = shift.processSample(speed, shiftFeelMode = mode)
            for ((gear, threshold) in up.withIndex()) {
                val speed = threshold * 60
                repeat(frames(120) - 1) { tick(speed) }
                val before = shift.effectiveProgress
                val gains = FloatArray(frames(120)) { tick(speed); shift.torqueCutGain }
                val drop = before - shift.effectiveProgress
                val depth = 1f - gains.min()
                val hold = gains.count { it == 1f - depth } / 48f
                assertEquals(gear + 2, shift.currentGear)
                assertEquals(listOf(0.17f, 0.235f, 0.28f)[index], drop, 1e-6f)
                assertEquals(listOf(0.55f, 0.75f, 0.88f)[index], depth, 1e-6f)
                assertEquals(listOf(32f, 52f, 70f)[index], hold, 0.05f)
                assertEquals(1f, gains.last(), 0f)
                println("SHIFT $mode gear=${shift.currentGear} depth=$depth holdMs=$hold drop=$drop")
                repeat(frames(350)) { tick(speed) }
            }
            assertEquals(0.95f, tick(60f), 0f)
            assertEquals(1f, tick(SoundPeak.CAP_KMH.toFloat()), 0f)
            shift.reset()
            repeat(frames(500)) { tick(14f) }
            repeat(frames(180) - 1) { tick(9f) }
            val top = FloatArray(frames(120)) { tick(9f) }.max()
            val blip = top - shift.effectiveProgress
            assertEquals(listOf(0.08f, 0.13f, 0.18f)[index], blip, 1e-6f)
            println("SHIFT $mode blip=$blip")
        }
    }

    @Test
    fun changingModeDuringCutKeepsThePulseAndLockoutButRetunesNextShift() {
        val shift = VirtualShiftEngine()
        val reference = VirtualShiftEngine()
        repeat(frames(140)) {
            shift.processSample(14f)
            reference.processSample(14f)
        }
        fun hard() = shift.processSample(28f, shiftFeelMode = ShiftFeelMode.HARD)
        repeat(frames(74) - 1) {
            assertEquals(reference.processSample(28f), hard(), 0f)
            assertEquals(reference.mixedImpact, shift.mixedImpact, 0f)
            assertEquals(reference.torqueCutGain, shift.torqueCutGain, 0f)
        }
        repeat(frames(350 + 120 - 94)) { hard() }
        assertEquals(2, shift.currentGear)
        hard()
        assertEquals(3, shift.currentGear)
        repeat(frames(10)) { hard() }
        assertEquals(0.12f, shift.torqueCutGain, 1e-6f)
    }

    @Test
    fun manualCommandsClampConsumeOnceAndReleaseAfterFourSecondsOrAnUnsafeStep() {
        val shift = VirtualShiftEngine()
        fun manual(speed: Float, seq: Long, delta: Int): Int {
            shift.processSample(speed, manualShiftSeq = seq, manualShiftDelta = delta)
            return shift.currentGear
        }
        assertEquals(1, manual(7f, 1, -1))
        assertEquals(2, manual(7f, 2, 1))
        assertEquals(2, manual(7f, 2, 1))
        assertEquals(2, manual(7f, 1, -1))
        repeat(frames(4000) - 3) { assertEquals(2, manual(7f, 2, 1)) }
        repeat(frames(180) - 1) { assertEquals(2, manual(7f, 2, 1)) }
        val before = shift.effectiveProgress
        assertEquals(1, manual(7f, 2, 1))
        assertEquals(before, shift.effectiveProgress, 1e-5f)
        assertEquals(2, manual(7f, 3, 1))
        repeat(frames(80)) { shift.processSample(48f) }
        assertEquals(4, shift.currentGear)
        assertEquals(4, manual(48f, 4, 1))
        assertEquals(3, manual(48f, 5, -1))
        assertEquals(3, manual(48f, 6, 0))
        assertEquals(3, manual(48f, 6, 1))
        assertEquals(1, manual(1.5f, 7, 1))
        assertEquals(1, manual(7f, 7, 1))
    }

    @Test
    fun takeoffOverridesManualAndHoldsFirstGearBeforeResumingDwell() {
        val shift = VirtualShiftEngine()
        repeat(frames(120)) { shift.processSample(16f) }
        assertEquals(2, shift.currentGear)
        repeat(frames(800)) {
            shift.processSample(16f, isTakeoffActive = true, manualShiftSeq = 1, manualShiftDelta = 1)
            assertEquals(1, shift.currentGear)
        }
        repeat(frames(180)) {
            shift.processSample(16f, manualShiftSeq = 2, manualShiftDelta = 1)
            assertEquals(1, shift.currentGear)
        }
        repeat(frames(120) - 1) {
            shift.processSample(16f, manualShiftSeq = 2, manualShiftDelta = 1)
            assertEquals(1, shift.currentGear)
        }
        shift.processSample(16f)
        assertEquals(2, shift.currentGear)
    }

    @Test
    fun eachPresetHasTwoDistinctSmoothChirpsAndDoesNotRetriggerOnHeldSequence() {
        val fingerprints = mutableSetOf<Int>()
        for (preset in ExhaustPreset.entries) {
            val fx = IgnitionAndTakeoffProcessor()
            val audio = FloatArray(frames(1031))
            var n = 0
            do {
                audio[n++] = fx.processSample(preset, true, 2f, 0.079f, ignitionTriggerSeq = 7)
            } while (fx.isCeremonyActive && n < audio.size)
            assertTrue(n in frames(760)..frames(1030))
            val rendered = audio.copyOf(n)
            val peak = SpectralAnalysis.peakAbs(rendered)
            val dc = abs(rendered.average())
            assertTrue(SpectralAnalysis.hasAllFinite(rendered))
            assertTrue(peak in 0.10f..0.180f)
            assertTrue(dc < 1e-3)
            assertTrue(SpectralAnalysis.maxSampleDelta(rendered) < 0.025f)
            assertEquals(0f, rendered.first(), 1e-6f)
            assertEquals(0f, rendered.last(), 1e-6f)
            // Count bursts separated by >=20 ms of silence, not individual zero crossings.
            var quiet = frames(20)
            var bursts = 0
            for (v in rendered) {
                if (abs(v) <= 1e-5f) {
                    quiet++
                } else {
                    if (quiet >= frames(20)) bursts++
                    quiet = 0
                }
            }
            assertEquals(2, bursts)
            fingerprints.add(rendered.copyOf(frames(150)).contentHashCode())
            repeat(frames(100)) {
                assertEquals(0f, fx.processSample(preset, true, 0f, 0f, ignitionTriggerSeq = 7), 0f)
            }
            fx.processSample(preset, true, 0f, 0f, ignitionTriggerSeq = 8)
            assertTrue(fx.isCeremonyActive)
            println("ignition $preset durationMs=${n / 48.0} chirps=$bursts peak=$peak dc=$dc")
        }
        assertEquals(7, fingerprints.size)
    }

    @Test
    fun blockedStartsAreConsumedAndAllPreemptionsLatchForExactlyFifteenMilliseconds() {
        for (reason in listOf("disabled", "moving", "accelerating", "takeoff", "NaN", "infinite")) {
            val fx = IgnitionAndTakeoffProcessor()
            fun blocked(seq: Long, starting: Boolean) = fx.processSample(
                turbine,
                enabled = reason != "disabled",
                speedKmh = when (reason) {
                    "moving" -> if (starting) 2.01f else 2.51f
                    "NaN" -> Float.NaN
                    else -> 0f
                },
                throttleLoad = when (reason) {
                    "accelerating" -> 0.08f
                    "infinite" -> Float.POSITIVE_INFINITY
                    else -> 0f
                },
                isTakeoffActive = reason == "takeoff",
                ignitionTriggerSeq = seq,
            )
            blocked(2, true)
            assertFalse(fx.isCeremonyActive)
            repeat(frames(650)) { fx.processSample(turbine, true, 0f, 0f, ignitionTriggerSeq = 2) }
            assertFalse(fx.isCeremonyActive)
            fx.processSample(turbine, true, 0f, 0f, ignitionTriggerSeq = 1)
            assertFalse(fx.isCeremonyActive)
            fx.processSample(turbine, true, 2f, 0f, ignitionTriggerSeq = 3)
            var previous = 0f
            repeat(frames(80)) { previous = fx.processSample(turbine, true, 2.5f, 0f, ignitionTriggerSeq = 3) }
            assertTrue(fx.isCeremonyActive)
            repeat(frames(15)) { i ->
                assertTrue(reason, fx.isCeremonyActive)
                val sample = if (i == 0) blocked(4, false) else fx.processSample(turbine, true, 0f, 0f, ignitionTriggerSeq = 4)
                assertTrue(abs(sample - previous) < 0.025f)
                previous = sample
            }
            assertFalse(reason, fx.isCeremonyActive)
            if (reason != "takeoff") assertEquals(0f, previous, 0f)
            repeat(frames(160)) { fx.processSample(turbine, true, 0f, 0f, ignitionTriggerSeq = 4) }
            assertFalse(fx.isCeremonyActive)
        }
    }

    @Test
    fun punchMatchesBothSweepsOnRisingEdgeOrSequenceEvenWhenCeremonyIsDisabled() {
        val fx = IgnitionAndTakeoffProcessor()
        val bass = chirp(frames(150), 166, 102, 86)
        val zip = chirp(frames(150), 430, 1340, 110)
        val punch = FloatArray(frames(150)) { i ->
            val value = fx.processSample(turbine, false, 0f, 0f, isTakeoffActive = true)
            val expected = 0.135f * envelope(i, 4, 12, 104) * bass[i] +
                0.036f * envelope(i, 7, 18, 125) * zip[i]
            assertEquals(expected, value, 1e-6f)
            value
        }
        assertFalse(fx.isTakeoffPunchActive)
        val peak = SpectralAnalysis.peakAbs(punch)
        assertTrue(peak in 0.135f..0.171f)
        assertTrue(abs(punch.average()) < 1e-3)
        assertTrue(SpectralAnalysis.maxSampleDelta(punch) < 0.01f)
        fx.reset()
        val bySeq = FloatArray(frames(150)) { fx.processSample(turbine, false, 0f, 0f, takeoffTriggerSeq = 1) }
        assertArrayEquals(punch, bySeq, 0f)
        println("takeoff durationMs=150 peak=$peak dc=${abs(punch.average())} delta=${SpectralAnalysis.maxSampleDelta(punch)}")
    }

    @Test
    fun takeoffSpamRespectsRefractoryAndNeedsFullInactiveInterval() {
        val fx = IgnitionAndTakeoffProcessor()
        fun step(active: Boolean, seq: Long = 0L) {
            fx.processSample(turbine, true, 0f, 0f, isTakeoffActive = active, takeoffTriggerSeq = seq)
        }
        repeat(frames(1800)) { i ->
            step(false, i + 1L)
            assertEquals(i % frames(600) < frames(150) - 1, fx.isTakeoffPunchActive)
        }
        // A held high sensor cannot re-arm, even with a new sequence every frame.
        repeat(frames(900)) { i ->
            step(true, 100_000L + i)
            assertEquals(i < frames(150) - 1, fx.isTakeoffPunchActive)
        }
        repeat(frames(120) - 1) { step(false) }
        step(true)
        assertFalse(fx.isTakeoffPunchActive)
        repeat(frames(120)) { step(false) }
        step(true)
        assertTrue(fx.isTakeoffPunchActive)
        repeat(frames(600) - 2) { step(false) }
        step(true)
        assertFalse(fx.isTakeoffPunchActive)
        repeat(frames(120)) { step(false) }
        step(true)
        assertTrue(fx.isTakeoffPunchActive)
        println("takeoff spam interval=600ms rearm=120ms heldSensorRetriggers=0")
    }

    @Test
    fun formantMixAndIdleBreathingFollowBothModesAndTheEntireFade() {
        for (preset in ExhaustPreset.entries) {
            val low = BiquadFilter(48_000).apply { setPeakingEq(164.0, 1.2, 1.5) }
            val high = BiquadFilter(48_000).apply { setPeakingEq(342.0, 1.45, 1.0) }
            val r = if (preset == ExhaustPreset.SF_HEAVY_GLIDER) 0.26f else 0.60f
            val chassis = ChassisFormantResonator()
            val profiled = ChassisFormantResonator()
            val idleAudio = FloatArray(frames(3000)) { i ->
                val time = i / 48_000.0
                val angle = 2 * PI * time
                val input = (0.14 * sin(164 * angle) + 0.12 * sin(342 * angle)).toFloat()
                val body = 0.94f * ((1 - r) * input + r * high.process(low.process(input)))
                val idle = i < frames(2500)
                val t = if (idle) i + 1 else frames(2620) - i - 1
                val blend = 0.5 - 0.5 * cos(PI * (t.toDouble() / frames(120)).coerceIn(0.0, 1.0))
                val am = 0.987 + 0.009 * sin(0.67 * angle) + 0.004 * sin(1.09 * angle)
                val sample = chassis.processSample(input, preset, idle)
                val trimmed = profiled.processSample(input, preset, idle, true)
                assertEquals((body * (1 - blend + blend * am)).toFloat(), sample, 1e-6f)
                assertEquals((body * (1 - blend + blend * am * 0.80)).toFloat(), trimmed, 1e-6f)
                sample
            }
            assertTrue(abs(idleAudio.average()) < 1e-3)
            assertTrue(SpectralAnalysis.maxSampleDelta(idleAudio) < 0.02f)
            println("chassis $preset dc=${abs(idleAudio.average())} peak=${SpectralAnalysis.peakAbs(idleAudio)}")
        }
    }

    @Test
    fun malformedSamplesDoNotClickOrPoisonRecursiveStateAndResetIsBitExact() {
        val shift = VirtualShiftEngine()
        val fx = IgnitionAndTakeoffProcessor()
        val chassis = ChassisFormantResonator()
        val invalid = floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)
        fun render(): FloatArray {
            val result = FloatArray(frames(240) * 5)
            repeat(frames(240)) { i ->
                val malformed = i in frames(18)..frames(20)
                val value = invalid[i % invalid.size]
                val speed = if (malformed) value else 8f
                val load = if (malformed) value else 0f
                val raw = if (malformed) value else (0.80 * sin(2 * PI * 164 * i / 48_000)).toFloat()
                val seq = if (i >= frames(130)) 2L else 1L
                val progress = shift.processSample(speed, Int.MAX_VALUE, false, seq, 1)
                val shot = fx.processSample(turbine, true, if (malformed) value else 0f, load,
                    isTakeoffActive = i >= frames(160), ignitionTriggerSeq = seq)
                result[5 * i] = shift.transientSample
                result[5 * i + 1] = shot
                result[5 * i + 2] = chassis.processSample(raw, turbine, idleActive = true, speakerProfileEnabled = true)
                result[5 * i + 3] = shift.torqueCutGain
                result[5 * i + 4] = progress
            }
            return result
        }
        val first = render()
        assertTrue(SpectralAnalysis.hasAllFinite(first))
        for (channel in 0..2) {
            val audio = FloatArray(first.size / 5) { first[it * 5 + channel] }
            val delta = SpectralAnalysis.maxSampleDelta(audio)
            assertTrue(SpectralAnalysis.peakAbs(audio) > 0.01f)
            assertTrue("channel=$channel delta=$delta", delta < 0.05f)
            println("malformed channel=$channel peak=${SpectralAnalysis.peakAbs(audio)} maxDelta=$delta")
        }
        shift.reset()
        fx.reset()
        chassis.reset()
        assertEquals(1, shift.currentGear)
        assertEquals(1f, shift.torqueCutGain, 0f)
        assertEquals(0f, shift.effectiveProgress, 0f)
        assertEquals(0f, shift.transientSample, 0f)
        assertFalse(fx.isCeremonyActive)
        assertFalse(fx.isTakeoffPunchActive)
        assertArrayEquals(first, render(), 0f)
        chassis.reset()
        assertEquals(0f, chassis.processSample(Float.MIN_VALUE, turbine), 0f)
        repeat(frames(500)) { chassis.processSample(0f, turbine) }
        assertEquals(0f, chassis.processSample(0f, turbine), 0f)
    }

    @Test
    fun disabledVirtualShiftBypassesTorqueCutTransientsAndBlocksDeferredManualShifts() {
        val shift = VirtualShiftEngine()
        repeat(frames(140)) { shift.processSample(18f, SoundPeak.DEFAULT_KMH, shiftFeelMode = ShiftFeelMode.HARD) }
        assertEquals(2, shift.currentGear)
        shift.processSample(18f, SoundPeak.DEFAULT_KMH, manualShiftSeq = 1L, manualShiftDelta = +1, shiftFeelMode = ShiftFeelMode.HARD)
        assertEquals(3, shift.currentGear)
        repeat(frames(10)) { shift.processSample(18f, SoundPeak.DEFAULT_KMH, manualShiftSeq = 1L, manualShiftDelta = +1, shiftFeelMode = ShiftFeelMode.HARD) }
        assertTrue("Expected active shift torque cut before bypass", shift.torqueCutGain < 0.9f)

        shift.bypass(manualShiftSeq = 5L)
        assertEquals(1, shift.currentGear)
        assertEquals(1f, shift.torqueCutGain, 0f)
        assertEquals(0f, shift.transientSample, 0f)
        assertEquals(0f, shift.mixedImpact, 0f)

        repeat(frames(50)) {
            shift.processSample(10f, SoundPeak.DEFAULT_KMH, manualShiftSeq = 5L, manualShiftDelta = +1)
            assertEquals(1, shift.currentGear)
            assertEquals(1f, shift.torqueCutGain, 0f)
            assertEquals(0f, shift.transientSample, 0f)
        }

        val engineOff = ExhaustSynthEngine()
        val engineRef = ExhaustSynthEngine()
        val bufOff = FloatArray(480)
        val bufRef = FloatArray(480)
        var manualSeq = 0L
        var prevRpm = 0f
        for (step in 0 until 60) {
            val speed = 6f + step * 1.0f
            if (step % 5 == 0) manualSeq++
            val offSnapshot = SynthControlSnapshot(
                speedKmh = speed,
                peakSpeedKmh = SoundPeak.DEFAULT_KMH,
                throttleLoad = 0.65f,
                preset = turbine,
                isExhaustMotionAudible = true,
                masterOutputEnabled = true,
                virtualShiftEnabled = false,
                shiftFeelMode = ShiftFeelMode.HARD,
                manualShiftSeq = manualSeq,
                manualShiftDelta = +1,
            )
            val refSnapshot = offSnapshot.copy(manualShiftSeq = 0L, manualShiftDelta = 0)
            engineOff.updateControl(offSnapshot)
            engineRef.updateControl(refSnapshot)
            engineOff.renderBlockFloat(bufOff, bufOff.size)
            engineRef.renderBlockFloat(bufRef, bufRef.size)
            assertArrayEquals("Manual shift while OFF altered rendered audio at step=$step", bufRef, bufOff, 0f)
            assertEquals(1, engineOff.currentGear)
            if (step >= 10) {
                assertTrue("Expected monotonic continuous EV RPM curve at speed=$speed: prev=$prevRpm cur=${engineOff.currentRpm}", engineOff.currentRpm >= prevRpm - 1f)
            }
            prevRpm = engineOff.currentRpm
        }

        engineOff.updateControl(
            SynthControlSnapshot(
                speedKmh = 10f,
                peakSpeedKmh = SoundPeak.DEFAULT_KMH,
                throttleLoad = 0.4f,
                preset = turbine,
                isExhaustMotionAudible = true,
                masterOutputEnabled = true,
                virtualShiftEnabled = true,
                shiftFeelMode = ShiftFeelMode.HARD,
                manualShiftSeq = manualSeq,
                manualShiftDelta = +1,
            ),
        )
        repeat(10) {
            engineOff.renderBlockFloat(bufOff, bufOff.size)
            assertEquals(1, engineOff.currentGear)
        }
    }

    @Test
    fun midShiftResponseCurveSwitchDefersAndSmoothlyBlendsWithoutStepJump() {
        val shift = VirtualShiftEngine()
        val speed = 22f
        val peak = 60
        repeat(frames(140)) {
            shift.processSample(speed, peak, shiftFeelMode = ShiftFeelMode.SPORTY, responseCurve = SoundResponseCurve.RESPONSIVE)
        }
        assertEquals(2, shift.currentGear)
        shift.processSample(
            speed,
            peak,
            manualShiftSeq = 1L,
            manualShiftDelta = +1,
            shiftFeelMode = ShiftFeelMode.SPORTY,
            responseCurve = SoundResponseCurve.RESPONSIVE,
        )
        assertEquals(3, shift.currentGear)
        repeat(frames(40)) {
            shift.processSample(
                speed,
                peak,
                manualShiftSeq = 1L,
                manualShiftDelta = +1,
                shiftFeelMode = ShiftFeelMode.SPORTY,
                responseCurve = SoundResponseCurve.RESPONSIVE,
            )
        }
        val beforeSwitch = shift.effectiveProgress
        var prev = beforeSwitch
        var maxStep = 0f
        repeat(frames(160)) {
            val cur = shift.processSample(
                speed,
                peak,
                manualShiftSeq = 1L,
                manualShiftDelta = +1,
                shiftFeelMode = ShiftFeelMode.SPORTY,
                responseCurve = SoundResponseCurve.GRADUAL,
            )
            val step = abs(cur - prev)
            if (step > maxStep) maxStep = step
            prev = cur
        }
        assertTrue("Expected smooth transition without step jump, maxStep=$maxStep", maxStep < 0.002f)
        assertTrue("Expected final progress to reach lower GRADUAL target: before=$beforeSwitch after=$prev", prev < beforeSwitch - 0.05f)
    }
}
