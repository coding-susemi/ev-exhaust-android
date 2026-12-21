package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.SpeakerProfile.CAR_AUDIO
import com.avas.core.telemetry.SpeakerProfile.COMPACT_EXTERNAL
import com.avas.core.telemetry.SpeakerProfile.HEADPHONES_HELMET
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

class SpeakerProfileAndStereoUnitTest {
    @Test
    fun compactAddsHarmonicsWithoutDc() {
        for (hz in intArrayOf(60, 72, 86)) {
            val wet = SpeakerProfileProcessor()
            val dry = SpeakerProfileProcessor()
            val original = FloatArray(RATE)
            val enhanced = FloatArray(RATE)
            for (i in -RATE / 2 until RATE) {
                val x = tone(hz, i) * 0.5f
                val bypass = dry.processPreDriveBass(x, false, COMPACT_EXTERNAL)
                val bass = wet.processPreDriveBass(x, true, COMPACT_EXTERNAL)
                if (i >= 0) {
                    original[i] = bypass
                    enhanced[i] = bass
                }
            }
            val gain = 10.0 * log10(bandEnergy(enhanced) / bandEnergy(original))
            val dc = abs(enhanced.average())
            println("BASS hz=$hz gainDb=$gain dc=$dc")
            assertTrue("Hz=$hz gain=$gain dB", gain.isFinite() && gain >= 10.0)
            assertTrue("Hz=$hz dc=$dc", dc < 1e-3)
        }
    }

    private fun bandEnergy(samples: FloatArray): Double {
        val spectrum = SpectralAnalysis.averagedMagnitudeSpectrum(samples, 0, samples.size)
        var sum = 0.0
        for (i in spectrum.indices) {
            val hz = i.toDouble() * RATE / SpectralAnalysis.FFT_SIZE
            if (hz in 120.0..260.0) sum += spectrum[i] * spectrum[i]
        }
        return sum
    }

    @Test
    fun allVoicesAndProfilesPreserveMonoAndOutputBounds() {
        for (preset in ExhaustPreset.entries) {
            val voice: ExhaustVoice = when (preset) {
                ExhaustPreset.SF_EV_TURBINE -> SfEvTurbineVoice(RATE)
                ExhaustPreset.SF_HYPER_ION -> SfHyperIonVoice(RATE)
                ExhaustPreset.SF_CYBER_PULSE -> SfCyberPulseVoice(RATE)
                ExhaustPreset.SF_ORBITAL_WARP -> SfOrbitalWarpVoice(RATE)
                ExhaustPreset.SF_MECHA_SERVO -> SfMechaServoVoice(RATE)
                ExhaustPreset.SF_STEALTH_GLIDE -> SfStealthGlideVoice(RATE)
                ExhaustPreset.SF_HEAVY_GLIDER -> SfHeavyGliderVoice(RATE)
            }
            val raw = FloatArray(RATE + RATE / 2) { voice.renderSample(60f, 0.3f, 0f) }
            for (profile in SpeakerProfile.entries) {
                val eq = SpeakerProfileProcessor()
                val spatial = StereoSpatializer()
                val bypass = StereoSpatializer()
                val dc = DcBlocker()
                val limiter = PeakLimiter(RATE)
                val saturation = BiquadFilter(RATE).apply { setLowPass(400.0, 0.7071067811865476) }
                val speedGain = OnePoleSmoother(0.030, RATE)
                val speedTarget = AvasControlCurves.computeSpeedGain(60f, HighSpeedTaperMode.GENTLE_PLATEAU)
                val volume = 0.8f.pow(AvasControlCurves.VOLUME_CURVE_EXP)
                val stats = Stats()
                var compactBias = 0.0
                for (i in raw.indices) {
                    val bass = eq.processPreDriveBass(raw[i], true, profile)
                    if (profile != COMPACT_EXTERNAL) assertEquals(raw[i], bass, 0f)
                    val driven = 2f * bass
                    val shaped = driven + saturation.process(AvasControlCurves.softSaturate(driven) - driven)
                    val exhaustGate = AvasControlCurves.raisedCosine((i + 1) / (RATE * 0.180)).toFloat()
                    val masterGate = AvasControlCurves.raisedCosine((i + 1) / (RATE * 0.010)).toFloat()
                    val mixed = dc.process(shaped * exhaustGate * speedGain.process(speedTarget) * volume)
                    val mono = limiter.process(eq.processOutputEq(mixed, true, profile, preset) * masterGate)
                    spatial.processFrame(mono, true, profile)
                    bypass.processFrame(mono, false, profile)
                    assertEquals(mono.toRawBits(), bypass.lastLeft.toRawBits())
                    assertEquals(mono.toRawBits(), bypass.lastRight.toRawBits())
                    if (profile == COMPACT_EXTERNAL) {
                        // At this drive the projected mid needs neither slew nor peak limiting.
                        val expected = flushSubnormal((0.888 * mono - compactBias).toFloat())
                        assertEquals(expected, spatial.lastLeft, 0f)
                        compactBias = flushSubnormal(compactBias + (1.0 - DcBlocker.DEFAULT_R) * expected)
                    }
                    stats.add(spatial, i)
                }
                stats.verify("$preset $profile", stereo = profile != COMPACT_EXTERNAL)
            }
        }
    }

    @Test
    fun eqMatchesFixedFiltersAfterEachFadeAndReturnsToWarmLegacyFilter() {
        val eq = SpeakerProfileProcessor()
        val reference = BiquadFilter(RATE).apply { setHighPass(75.0, 0.7071067811865476) }
        val noise = Xorshift32Noise()
        val base = ExhaustPreset.SF_HEAVY_GLIDER
        val paths = listOf(
            COMPACT_EXTERNAL to base,
            COMPACT_EXTERNAL to ExhaustPreset.SF_STEALTH_GLIDE,
            COMPACT_EXTERNAL to ExhaustPreset.SF_ORBITAL_WARP,
            COMPACT_EXTERNAL to ExhaustPreset.SF_EV_TURBINE,
            CAR_AUDIO to base,
            HEADPHONES_HELMET to base,
        )
        val filters = paths.map { (profile, preset) ->
            val high = BiquadFilter(RATE)
            val peak = BiquadFilter(RATE)
            val extra = BiquadFilter(RATE)
            when (profile) {
                COMPACT_EXTERNAL -> {
                    high.setHighPass(96.0, 0.7071067811865476)
                    peak.setPeakingEq(205.0, 0.95, -1.0)
                    when (preset) {
                        ExhaustPreset.SF_STEALTH_GLIDE -> extra.setPeakingEq(550.0, 1.0, -3.6)
                        ExhaustPreset.SF_ORBITAL_WARP -> extra.setPeakingEq(1_100.0, 1.0, -1.25)
                        ExhaustPreset.SF_EV_TURBINE -> extra.setPeakingEq(950.0, 1.0, 3.2)
                        else -> Unit
                    }
                }
                CAR_AUDIO -> {
                    high.setHighPass(50.0, 0.7071067811865476)
                    peak.setPeakingEq(220.0, 1.0, -1.5)
                }
                HEADPHONES_HELMET -> {
                    high.setHighPass(64.0, 0.7071067811865476)
                    peak.setPeakingEq(2_700.0, 0.85, -1.65)
                    extra.setLowPass(10_200.0, 0.7071067811865476)
                }
            }
            val trim = if (profile == HEADPHONES_HELMET) 0.65f else 1f
            { x: Float -> extra.process(peak.process(high.process(x))) * trim }
        }
        val values = FloatArray(filters.size + 1)
        for (target in 0..paths.size) {
            val (profile, preset) = paths.getOrElse(target) { COMPACT_EXTERNAL to base }
            val from = if (target == 0) paths.size else target - 1
            repeat(FADE * 2) { i ->
                val x = noise.nextFloat() * 0.5f
                for (k in filters.indices) values[k] = filters[k](x)
                values[paths.size] = reference.process(x)
                val actual = eq.processOutputEq(x, target < paths.size, profile, preset)
                val t = ((i + 1).toDouble() / FADE).coerceAtMost(1.0)
                val expected = (values[from] * (1.0 - t) + values[target] * t).toFloat()
                assertEquals(expected, actual, if (i + 1 >= FADE) 0f else 1e-7f)
            }
        }
    }

    @Test
    fun disabledIsTheExactLegacyHighPassAndAnImmediateStereoBypass() {
        val eq = SpeakerProfileProcessor()
        val spatial = StereoSpatializer()
        val reference = BiquadFilter(RATE).apply { setHighPass(75.0, 0.7071067811865476) }
        val noise = Xorshift32Noise()
        repeat(RATE) { i ->
            val x = noise.nextFloat() * 0.85f
            val profile = SpeakerProfile.entries[(i / BLOCK) % 3]
            val preset = ExhaustPreset.entries[(i / BLOCK) % 7]
            val bass = eq.processPreDriveBass(x, false, profile)
            assertEquals(x.toRawBits(), bass.toRawBits())
            val y = eq.processOutputEq(bass, false, profile, preset)
            assertEquals(reference.process(x).toRawBits(), y.toRawBits())
            val enabled = i < RATE / 2
            spatial.processFrame(x, enabled, CAR_AUDIO)
            if (!enabled) {
                assertEquals(x.toRawBits(), spatial.lastLeft.toRawBits())
                assertEquals(x.toRawBits(), spatial.lastRight.toRawBits())
            }
        }
    }

    @Test
    fun compactKeepsAsymmetricLimiterPeaksFreeOfDc() {
        val spatial = StereoSpatializer()
        val wave = limitedAsymmetricWave()
        var sum = 0.0
        var peak = 0f
        var maxDelta = 0f
        for (i in wave.indices) {
            val previous = spatial.lastLeft
            spatial.processFrame(wave[i], true, COMPACT_EXTERNAL)
            assertEquals(0f, spatial.lastSide, 0f)
            assertEquals(spatial.lastMid, spatial.lastLeft, 0f)
            assertEquals(spatial.lastLeft, spatial.lastRight, 0f)
            peak = maxOf(peak, abs(spatial.lastLeft))
            maxDelta = maxOf(maxDelta, abs(spatial.lastLeft - previous))
            if (i >= RATE) sum += spatial.lastLeft
        }
        val dc = abs(sum / RATE)
        val report = "COMPACT asymmetric peak=$peak maxDelta=$maxDelta dc=$dc"
        println(report)
        assertTrue(report, peak in 0.8f..0.858f && maxDelta <= 0.1356f)
        assertTrue(report, dc < 1e-5)
    }

    private fun limitedAsymmetricWave(): FloatArray {
        val dc = DcBlocker()
        val limiter = PeakLimiter(RATE)
        return FloatArray(2 * RATE) { i ->
            val phase = 2.0 * PI * 100 * i / RATE
            val x = sin(phase) + 0.5 * cos(2.0 * phase)
            limiter.process(dc.process(x.toFloat()))
        }
    }

    @Test
    fun interruptedCompactFadesCannotWindUpTheDcProjection() {
        checkRelease(FloatArray(RATE) { 0.5f }, carFrames = 1, compactFrames = 500)
        checkRelease(limitedAsymmetricWave(), carFrames = 10, compactFrames = 480)
    }

    private fun checkRelease(input: FloatArray, carFrames: Int, compactFrames: Int) {
        val switched = StereoSpatializer()
        val fixed = StereoSpatializer()
        for (i in input.indices) {
            val car = i % (carFrames + compactFrames) < carFrames
            switched.processFrame(input[i], true, if (car) CAR_AUDIO else COMPACT_EXTERNAL)
            fixed.processFrame(input[i], true, CAR_AUDIO)
        }

        // The falling edge itself excites the DC blocker. Switching must add no mid
        // transient, even on that first frame, and neither channel may stay on a rail.
        var midError = 0f
        var switchPeak = 0f
        var peak = 0f
        var releasePeak = 0f
        var tailPeak = 0f
        repeat(RATE) { i ->
            switched.processFrame(0f, true, CAR_AUDIO)
            fixed.processFrame(0f, true, CAR_AUDIO)
            midError = maxOf(midError, abs(switched.lastMid - fixed.lastMid))
            switchPeak = maxOf(
                switchPeak, abs(switched.lastLeft - fixed.lastLeft), abs(switched.lastRight - fixed.lastRight),
            )
            val level = maxOf(abs(switched.lastLeft), abs(switched.lastRight))
            peak = maxOf(peak, level)
            if (i >= RATE / 80) releasePeak = maxOf(releasePeak, level)
            if (i >= RATE / 10) tailPeak = maxOf(tailPeak, level)
        }
        val report = "CAR/COMPACT $carFrames/$compactFrames midError=$midError switchPeak=$switchPeak " +
            "peak=$peak after12.5ms=$releasePeak after100ms=$tailPeak"
        println(report)
        assertEquals(report, 0f, midError, 0f)
        assertTrue(report, switchPeak < 0.1f && peak < 0.5f)
        assertTrue(report, releasePeak < 0.1f && tailPeak < 1e-5f)
    }

    @Test
    fun compactBoundsFiniteInputsWithoutAnUpstreamLimiter() {
        val spatial = StereoSpatializer()
        for (x in floatArrayOf(5f, -5f, Float.MAX_VALUE, -Float.MAX_VALUE)) {
            spatial.reset()
            repeat(FADE) { i ->
                spatial.processFrame(x, true, COMPACT_EXTERNAL)
                assertEquals(0f, spatial.lastSide, 0f)
                assertEquals(spatial.lastMid, spatial.lastLeft, 0f)
                assertEquals(spatial.lastLeft, spatial.lastRight, 0f)
                assertTrue("x=$x frame=$i L=${spatial.lastLeft}", abs(spatial.lastLeft) <= 0.958f)
            }
        }
    }

    @Test
    fun bypassAndCompactCannotSeedOutOfRangeStereo() {
        val spatial = StereoSpatializer()
        for (seed in floatArrayOf(5f, 1f, -5f, -1f, Float.MAX_VALUE, -Float.MAX_VALUE)) {
            for (compact in listOf(false, true)) {
                spatial.reset()
                if (compact) {
                    repeat(FADE) { spatial.processFrame(seed, true, COMPACT_EXTERNAL) }
                } else {
                    spatial.processFrame(seed, false, CAR_AUDIO)
                    assertEquals(seed.toRawBits(), spatial.lastLeft.toRawBits())
                    assertEquals(seed.toRawBits(), spatial.lastRight.toRawBits())
                }
                repeat(2 * FADE) { i ->
                    spatial.processFrame(0.5f, true, CAR_AUDIO)
                    val label = "seed=$seed compact=$compact frame=$i M=${spatial.lastMid}"
                    assertTrue(label, abs(spatial.lastMid) <= 0.858f && abs(spatial.lastSide) <= 0.100f)
                    assertTrue(label, maxOf(abs(spatial.lastLeft), abs(spatial.lastRight)) <= 0.958f)
                }
            }
        }
    }

    @Test
    fun sideMatchesTheDelayedFilteredMidAtOneKhz() {
        val k = tan(PI * 1_650 / RATE)
        val a = (k - 1.0) / (k + 1.0)
        for (profile in listOf(CAR_AUDIO, HEADPHONES_HELMET)) {
            val delay = if (profile == CAR_AUDIO) 357 else 278
            val width = if (profile == CAR_AUDIO) 0.15 else 0.07
            val high = BiquadFilter(RATE).apply { setHighPass(430.0, 0.7071067811865476) }
            val low = BiquadFilter(RATE).apply { setLowPass(4_600.0, 0.7071067811865476) }
            val dc = DcBlocker()
            val spatial = StereoSpatializer()
            repeat(FADE) { spatial.processFrame(0f, true, profile) }

            // Direct-form all-pass and a linear history, independent of the live ring buffer.
            val history = DoubleArray(RATE / 10)
            var previousBand = 0.0
            var actualPower = 0.0
            var referencePower = 0.0
            var errorPower = 0.0
            for (i in history.indices) {
                val x = 0.2f * tone(1_000, i)
                spatial.processFrame(x, true, profile)
                val band = low.process(high.process((0.888 * x).toFloat())).toDouble()
                history[i] = previousBand + a * (band - if (i == 0) 0.0 else history[i - 1])
                previousBand = band
                val tap = if (i < delay) 0.0 else history[i - delay]
                val expected = dc.process((0.1 * tanh(width * tap / 0.1)).toFloat()).toDouble()
                if (i >= history.size / 2) {
                    val actual = spatial.lastSide.toDouble()
                    actualPower += actual * actual
                    referencePower += expected * expected
                    errorPower += (actual - expected) * (actual - expected)
                }
            }
            val n = history.size / 2
            val rms = sqrt(actualPower / n)
            val reference = sqrt(referencePower / n)
            val error = sqrt(errorPower / n)
            val report = "$profile sideRms=$rms reference=$reference rmsError=$error"
            println(report)
            assertTrue(report, error < 1e-4)
            assertEquals(report, if (profile == CAR_AUDIO) 0.01824 else 0.00862, rms, 1e-4)
        }
    }

    @Test
    fun fixedDelayAndWidthFadeReachExactMonoIn25ms() {
        for (profile in listOf(CAR_AUDIO, HEADPHONES_HELMET)) {
            val spatial = StereoSpatializer()
            repeat(FADE) { spatial.processFrame(0f, true, profile) }
            val delay = if (profile == CAR_AUDIO) 357 else 278
            repeat(delay) { i ->
                spatial.processFrame(if (i == 0) 0.5f else 0f, true, profile)
                assertEquals(0f, spatial.lastSide, 0f)
            }
            spatial.processFrame(0f, true, profile)
            assertTrue(abs(spatial.lastSide) > 1e-5f)
            repeat(FADE) { spatial.processFrame(tone(870, it) * 0.5f, true, profile) }
            repeat(FADE) {
                spatial.processFrame(tone(870, it + FADE) * 0.5f, true, COMPACT_EXTERNAL)
                if (it == 0) assertTrue(abs(spatial.lastSide) > 1e-5f)
            }
            assertEquals(0f, spatial.lastSide, 0f)
            assertEquals(spatial.lastLeft, spatial.lastRight, 0f)
        }
    }

    @Test
    fun compactFadesStayContinuousThroughTheLastFrame() {
        for (profile in listOf(CAR_AUDIO, HEADPHONES_HELMET)) {
            for (hz in intArrayOf(60, 400)) {
                // End the fade on a flat crest at i=2599 or a steep downslope at i=2699.
                val switchAt = if (hz == 60) 1_400 else 1_500
                val spatial = StereoSpatializer()
                var peak = 0f
                var maxDelta = 0f
                var finalDelta = 0f
                var crestError = 0f
                for (i in 0 until switchAt + 3_000) {
                    val x = (3f * tone(hz, i)).coerceIn(-0.965f, 0.965f)
                    val prevL = spatial.lastLeft
                    val prevR = spatial.lastRight
                    val prevM = spatial.lastMid
                    val frame = i - switchAt + 1
                    spatial.processFrame(x, true, if (frame > 0) COMPACT_EXTERNAL else profile)
                    val l = spatial.lastLeft
                    val r = spatial.lastRight
                    val delta = maxOf(abs(l - prevL), abs(r - prevR))
                    peak = maxOf(peak, abs(l), abs(r))
                    maxDelta = maxOf(maxDelta, delta)
                    if (frame == FADE) finalDelta = delta
                    if (frame == FADE && hz == 60) {
                        // At 0.888 gain the flat input crest no longer pins M to the ceiling.
                        // Its ordinary DC decay must continue across the final fade sample.
                        val expectedM = (DcBlocker.DEFAULT_R * prevM).toFloat()
                        assertEquals(expectedM, spatial.lastMid, Math.ulp(expectedM))
                        val expectedStep = expectedM - prevM
                        crestError = maxOf(abs(l - prevL - expectedStep), abs(r - prevR - expectedStep))
                    }
                    if (frame >= FADE) {
                        assertEquals(0f, spatial.lastSide, 0f)
                        assertEquals(spatial.lastMid, l, 0f)
                        assertEquals(l, r, 0f)
                    }
                }
                val report = "$profile->$COMPACT_EXTERNAL hz=$hz peak=$peak maxDelta=$maxDelta " +
                    "endDelta=$finalDelta crestError=$crestError"
                println(report)
                assertTrue(report, peak <= 0.958f && maxDelta <= 0.155f)
                if (hz == 60) assertTrue(report, crestError < 1e-3f)
            }
        }
    }

    @Test
    fun overdriveSpikesAndInterruptedFadesStaySafeAndResetClearsEveryPath() {
        val eq = SpeakerProfileProcessor()
        val spatial = StereoSpatializer()
        val limiter = PeakLimiter(RATE)
        val profiles = arrayOf(CAR_AUDIO, HEADPHONES_HELMET, COMPACT_EXTERNAL)
        val stats = Stats()
        repeat(RATE * 3) { i ->
            val block = i / BLOCK
            val profile = profiles[block % profiles.size]
            val preset = ExhaustPreset.entries[block % 7]
            val x = when (i % 997) {
                0 -> Float.NaN
                1 -> Float.POSITIVE_INFINITY
                2 -> Float.NEGATIVE_INFINITY
                else -> 5f * (0.60f * tone(72, i) + 0.25f * tone(870, i) + 0.15f * tone(3_587, i))
            }
            val bass = eq.processPreDriveBass(x, true, profile)
            val out = eq.processOutputEq(if (x.isFinite()) bass else x, true, profile, preset)
            assertTrue(bass.isFinite() && out.isFinite())
            spatial.processFrame(if (x.isFinite()) limiter.process(out) else x, true, profile)
            stats.add(spatial, i)
        }
        stats.verify("STRESS 5x block=$BLOCK", stereo = true)

        eq.reset()
        spatial.reset()
        assertEquals(0f, spatial.lastLeft, 0f)
        assertEquals(0f, spatial.lastRight, 0f)
        repeat(FADE * 3) { i ->
            val profile = profiles[(i / BLOCK) % profiles.size]
            val preset = ExhaustPreset.entries[(i / BLOCK) % 7]
            val bass = eq.processPreDriveBass(Float.MIN_VALUE, true, profile)
            val out = eq.processOutputEq(bass, true, profile, preset)
            spatial.processFrame(out, true, profile)
            assertEquals(0f, bass, 0f)
            assertEquals(0f, out, 0f)
            assertEquals(0f, spatial.lastLeft, 0f)
            assertEquals(0f, spatial.lastRight, 0f)
        }
    }

    private class Stats {
        private var prevL = 0f
        private var prevR = 0f
        private var prevM = 0f
        private var prevS = 0f
        private var peak = 0f
        private var delta = 0f
        private var maxDeltaFrame = 0
        private var midStep = 0f
        private var sideStep = 0f
        private var foldError = 0f
        private var sidePeak = 0f
        private var midPeak = 0f
        private var sumL = 0.0
        private var sumR = 0.0
        private var count = 0

        fun add(frame: StereoSpatializer, i: Int) {
            val l = frame.lastLeft
            val r = frame.lastRight
            val m = frame.lastMid
            val s = frame.lastSide
            assertTrue(l.isFinite() && r.isFinite())
            peak = maxOf(peak, abs(l), abs(r))
            val step = maxOf(abs(l - prevL), abs(r - prevR))
            if (step > delta) {
                delta = step
                maxDeltaFrame = i
            }
            foldError = maxOf(foldError, abs((l + r) / 2f - m))
            sidePeak = maxOf(sidePeak, abs(s))
            midPeak = maxOf(midPeak, abs(m))
            midStep = maxOf(midStep, abs(m - prevM))
            sideStep = maxOf(sideStep, abs(s - prevS))
            assertEquals(m + s, l, 1e-7f)
            assertEquals(m - s, r, 1e-7f)
            prevL = l
            prevR = r
            prevM = m
            prevS = s
            if (i >= RATE / 2) {
                sumL += l
                sumR += r
                count++
            }
        }

        fun verify(label: String, stereo: Boolean) {
            val dc = maxOf(abs(sumL), abs(sumR)) / count
            val report = "$label peak=$peak delta=$delta at=$maxDeltaFrame dc=$dc foldError=$foldError sidePeak=$sidePeak"
            println(report)
            assertTrue(report, peak in 1e-4f..0.958f && delta <= 0.155f && dc < 1e-3)
            assertTrue(report, foldError < 1e-5f)
            if (stereo) {
                assertTrue(report, midPeak <= 0.858f && sidePeak in 1e-5f..0.100f)
                assertTrue(report, midStep <= 0.158f * 0.858f && sideStep <= 0.158f * 0.100f)
            } else {
                assertEquals(report, 0f, sidePeak, 0f)
            }
        }
    }

    private fun tone(hz: Int, i: Int) = sin(2.0 * PI * hz * i / RATE).toFloat()

    private companion object {
        const val RATE = 48_000
        const val BLOCK = 480
        const val FADE = RATE / 40
    }
}
