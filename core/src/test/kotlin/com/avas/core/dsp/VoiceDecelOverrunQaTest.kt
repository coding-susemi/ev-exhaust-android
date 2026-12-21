package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import com.avas.core.telemetry.VolumeMode
import com.avas.core.wav.SampleScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * QA verification for regen deceleration overrun DSP across all 7 voices:
 * - Audible wet-vs-dry response (>= 4.5% relative RMS diff) at 20 km/h, load=0.35, overrun=0.65
 * - Legacy bit-identity when overrun <= 0.02f and legacy 60 km/h baseline RMS preservation
 * - A3 slew bound (maxDelta <= 0.16f), A6 centroid ordering (> 30 Hz separation), pairwise logCosine < 0.85
 * - Adversarial malformed inputs (NaN, -1f, 5f, +/-Inf), rapid 0->1->0 steps, and zero-residual reset()
 */
class VoiceDecelOverrunQaTest {

    private val legacy1xRms60 = mapOf(
        ExhaustPreset.SF_EV_TURBINE to 0.10373f,
        ExhaustPreset.SF_HYPER_ION to 0.07010f,
        ExhaustPreset.SF_CYBER_PULSE to 0.07095f,
        ExhaustPreset.SF_ORBITAL_WARP to 0.08954f,
        ExhaustPreset.SF_MECHA_SERVO to 0.07402f,
        ExhaustPreset.SF_STEALTH_GLIDE to 0.14729f,
        ExhaustPreset.SF_HEAVY_GLIDER to 0.23619f,
    )

    private val updatedPresets = listOf(
        ExhaustPreset.SF_EV_TURBINE,
        ExhaustPreset.SF_HYPER_ION,
        ExhaustPreset.SF_ORBITAL_WARP,
        ExhaustPreset.SF_STEALTH_GLIDE,
    )

    private val orderedByCentroid = listOf(
        ExhaustPreset.SF_HEAVY_GLIDER,
        ExhaustPreset.SF_STEALTH_GLIDE,
        ExhaustPreset.SF_HYPER_ION,
        ExhaustPreset.SF_ORBITAL_WARP,
        ExhaustPreset.SF_EV_TURBINE,
        ExhaustPreset.SF_CYBER_PULSE,
        ExhaustPreset.SF_MECHA_SERVO,
    )

    @Test
    fun allSevenVoicesRespondToDecelOverrunAt20KmhWithinSlewBound() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val totalSamples = (1.5 * sr).toInt()
        val steadyStart = (0.5 * sr).toInt()
        val mechaBurstEnd = (0.35 * sr).toInt()
        val coldStartSkip = 48 // 1 ms cold-start skip for raw un-gated voice sample-0 cosine step

        for (preset in ExhaustPreset.entries) {
            val dry = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 0.35f, overrun = 0f, samples = totalSamples)
            val wet = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 0.35f, overrun = 0.65f, samples = totalSamples)

            assertTrue("$preset dry has NaN/Inf", SpectralAnalysis.hasAllFinite(dry))
            assertTrue("$preset wet has NaN/Inf", SpectralAnalysis.hasAllFinite(wet))

            val dryMaxDelta = maxSampleDeltaRange(dry, coldStartSkip, dry.size)
            val wetMaxDelta = maxSampleDeltaRange(wet, coldStartSkip, wet.size)
            assertTrue("$preset dry maxDelta=$dryMaxDelta > 0.16f", dryMaxDelta <= 0.16f)
            assertTrue("$preset wet maxDelta=$wetMaxDelta > 0.16f", wetMaxDelta <= 0.16f)

            // Full engine render (from sample 0) also respects A3 maxDelta <= 0.16f
            val engineWet = renderEngineSteady(preset, sr, speedKmh = 20f, load = 0.35f, overrun = 0.65f, durationSec = 1.5)
            assertTrue("$preset engine wet has NaN/Inf", SpectralAnalysis.hasAllFinite(engineWet))
            val engineWetMaxDelta = SpectralAnalysis.maxSampleDelta(engineWet)
            assertTrue("$preset engine wet maxDelta=$engineWetMaxDelta > 0.16f", engineWetMaxDelta <= 0.16f)

            val windowStart = if (preset == ExhaustPreset.SF_MECHA_SERVO) 0 else steadyStart
            val windowEnd = if (preset == ExhaustPreset.SF_MECHA_SERVO) mechaBurstEnd else totalSamples

            val diffRatio = relativeDiffRms(wet, dry, windowStart, windowEnd)
            val fullDiffRatio = relativeDiffRms(wet, dry, 0, totalSamples)
            val dryRms = SpectralAnalysis.rms(dry, windowStart, windowEnd)
            val wetRms = SpectralAnalysis.rms(wet, windowStart, windowEnd)

            println(
                "VERIFY_DECEL_20KMH %-17s dryRms=%.5f wetRms=%.5f diffRatio=%.4f fullDiffRatio=%.4f maxDeltaWet=%.4f engineMaxDelta=%.4f"
                    .format(preset.name, dryRms, wetRms, diffRatio, fullDiffRatio, wetMaxDelta, engineWetMaxDelta),
            )

            assertTrue(
                "$preset RMS(wet-dry)/RMS(dry)=$diffRatio < 0.045 at 20 km/h (load=0.35, overrun=0.65)",
                diffRatio >= 0.045f,
            )
            assertEquals("$preset currentGear must remain 1", 1, createVoice(preset, sr).currentGear)
        }
    }

    @Test
    fun deadzoneIsBitIdenticalAndZeroOverrunMatchesLegacyBaseline() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val samples = (0.5 * sr).toInt()

        for (preset in updatedPresets) {
            val atZero = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 0.35f, overrun = 0f, samples = samples)
            val atDeadzone = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 0.35f, overrun = 0.02f, samples = samples)
            for (i in 0 until samples) {
                assertEquals(
                    "$preset overrun=0.02f must be bit-identical to overrun=0f at sample $i",
                    atZero[i].toRawBits(),
                    atDeadzone[i].toRawBits(),
                )
            }

            // Load attenuation check: overrun=0.65 at load=0 must exceed overrun=0.65 at load=1.0
            val dryLowLoad = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 0f, overrun = 0f, samples = sr)
            val wetLowLoad = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 0f, overrun = 0.65f, samples = sr)
            val dryHighLoad = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 1f, overrun = 0f, samples = sr)
            val wetHighLoad = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 1f, overrun = 0.65f, samples = sr)
            val ratioLowLoad = relativeDiffRms(wetLowLoad, dryLowLoad, sr / 2, sr)
            val ratioHighLoad = relativeDiffRms(wetHighLoad, dryHighLoad, sr / 2, sr)
            println("VERIFY_LOAD_ATTEN %-17s load0=%.4f load1=%.4f".format(preset.name, ratioLowLoad, ratioHighLoad))
            assertTrue(
                "$preset expected higher regen delta at load=0 ($ratioLowLoad) than load=1 ($ratioHighLoad)",
                ratioLowLoad > ratioHighLoad * 1.5f,
            )
        }

        // Verify regen envelope release flushes cleanly to exact 0f (< 1e-5f threshold)
        run {
            val dryVoice = SfHyperIonVoice(sr)
            val releasedVoice = SfHyperIonVoice(sr)
            val attackSamples = (0.3 * sr).toInt()
            val releaseSamples = (1.8 * sr).toInt() // 15 * 120 ms release tau => e < 1e-5f flush
            val checkSamples = (0.2 * sr).toInt()
            repeat(attackSamples) {
                dryVoice.renderSample(20f, 0.35f, 0f)
                releasedVoice.renderSample(20f, 0.35f, 0.8f)
            }
            repeat(releaseSamples) {
                dryVoice.renderSample(20f, 0.35f, 0f)
                releasedVoice.renderSample(20f, 0.35f, 0f)
            }
            val dryTail = FloatArray(checkSamples) { dryVoice.renderSample(20f, 0.35f, 0f) }
            val relTail = FloatArray(checkSamples) { releasedVoice.renderSample(20f, 0.35f, 0f) }
            val residualRatio = relativeDiffRms(relTail, dryTail, 0, checkSamples)
            println("VERIFY_RELEASE_FLUSH SF_HYPER_ION residualDiffRatio=%.2e".format(residualRatio))
            assertTrue("Expected flushed regen envelope residual < 1e-5f, got $residualRatio", residualRatio < 1e-5f)
        }

        // Legacy 60 km/h engine 1x baseline RMS with decelOverrun=0f
        for (preset in ExhaustPreset.entries) {
            val out = renderEngineSteady(preset, sr, speedKmh = 60f, load = 0.30f, overrun = 0f, durationSec = 1.5)
            val rms = SpectralAnalysis.rms(out, sr / 2, out.size)
            val expected = legacy1xRms60.getValue(preset)
            println("VERIFY_LEGACY_RMS60 %-17s actual=%.5f expected=%.5f".format(preset.name, rms, expected))
            assertEquals("$preset overrun=0f 60km/h RMS drifted from legacy 1x baseline", expected, rms, 1e-4f)
        }
    }

    @Test
    fun allSevenPresetsPreserveA6CentroidOrderAndDistinctness() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val binHz = sr.toDouble() / SpectralAnalysis.FFT_SIZE
        val centroids15 = mutableMapOf<ExhaustPreset, Double>()
        val spectra15 = mutableMapOf<ExhaustPreset, DoubleArray>()
        val centroids20Wet = mutableMapOf<ExhaustPreset, Double>()
        val spectra20Wet = mutableMapOf<ExhaustPreset, DoubleArray>()

        for (preset in ExhaustPreset.entries) {
            // 35s canonical scenario (includes 0.65f and 0.30f decel overrun phases)
            val result = SampleScenario.renderPreset35s(preset)
            val samples35 = result.floatSamples
            assertTrue("$preset 35s NaN/Inf", SpectralAnalysis.hasAllFinite(samples35))
            val maxDelta35 = SpectralAnalysis.maxSampleDelta(samples35)
            assertTrue("$preset 35s maxDelta=$maxDelta35 > 0.16f", maxDelta35 <= 0.16f)
            val spec15 = SpectralAnalysis.averagedMagnitudeSpectrum(samples35, (10.5 * sr).toInt(), (12.5 * sr).toInt())
            centroids15[preset] = SpectralAnalysis.spectralCentroidHz(spec15, sr)
            spectra15[preset] = spec15

            // 20 km/h active decel overrun steady-state capture (load=0.35, overrun=0.65)
            val wet20 = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 0.35f, overrun = 0.65f, samples = 2 * sr)
            val spec20 = SpectralAnalysis.averagedMagnitudeSpectrum(wet20, (0.5 * sr).toInt(), 2 * sr)
            centroids20Wet[preset] = SpectralAnalysis.spectralCentroidHz(spec20, sr)
            spectra20Wet[preset] = spec20
            println(
                "VERIFY_A6_DECEL %-17s centroid15=%.1fHz centroid20Wet=%.1fHz"
                    .format(preset.name, centroids15.getValue(preset), centroids20Wet.getValue(preset)),
            )
        }

        // A6 strict centroid ordering with > 30 Hz separation at 15 km/h
        for ((low, high) in orderedByCentroid.zipWithNext()) {
            val cLow = centroids15.getValue(low)
            val cHigh = centroids15.getValue(high)
            assertTrue("A6 15km/h order failed: C($low)=$cLow + 30 >= C($high)=$cHigh", cLow + 30.0 < cHigh)
        }

        // Stealth must remain strictly below HyperIon even under active decel overrun
        val stealthWet = centroids20Wet.getValue(ExhaustPreset.SF_STEALTH_GLIDE)
        val hyperWet = centroids20Wet.getValue(ExhaustPreset.SF_HYPER_ION)
        assertTrue(
            "Stealth wet centroid ($stealthWet Hz) must remain > 30 Hz below HyperIon wet ($hyperWet Hz)",
            stealthWet + 30.0 < hyperWet,
        )

        // Pairwise log-spectral cosine < 0.85 across all 21 pairs (both 15 km/h canonical and 20 km/h wet)
        var maxSim15 = 0.0
        var maxPair15 = ""
        var maxSim20Wet = 0.0
        var maxPair20Wet = ""
        for (i in ExhaustPreset.entries.indices) {
            for (j in i + 1 until ExhaustPreset.entries.size) {
                val a = ExhaustPreset.entries[i]
                val b = ExhaustPreset.entries[j]
                val sim15 = logSpectralCosine(spectra15.getValue(a), spectra15.getValue(b), binHz, 40.0, 6000.0)
                if (sim15 > maxSim15) {
                    maxSim15 = sim15
                    maxPair15 = "$a/$b"
                }
                val sim20 = logSpectralCosine(spectra20Wet.getValue(a), spectra20Wet.getValue(b), binHz, 40.0, 6000.0)
                if (sim20 > maxSim20Wet) {
                    maxSim20Wet = sim20
                    maxPair20Wet = "$a/$b"
                }
            }
        }
        println("VERIFY_A6_MAX_COSINE 15kmh=%.4f (%s) 20kmhWet=%.4f (%s)".format(maxSim15, maxPair15, maxSim20Wet, maxPair20Wet))
        assertTrue("15 km/h maxPairLogCosine=$maxSim15 ($maxPair15) >= 0.85", maxSim15 < 0.85)
        assertTrue("20 km/h wet maxPairLogCosine=$maxSim20Wet ($maxPair20Wet) >= 0.85", maxSim20Wet < 0.85)
    }

    @Test
    fun malformedOverrunAndRapidStepTransitionsProduceZeroNansAndRespectSlew() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val stepLen = sr / 10 // 100 ms per phase

        // Direct voice adversarial tests for the 4 updated voices
        for (preset in updatedPresets) {
            // NaN and -1f must be bit-identical to 0f from reset
            val refZero = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 0.35f, overrun = 0f, samples = stepLen)
            val withNan = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 0.35f, overrun = Float.NaN, samples = stepLen)
            val withNeg = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 0.35f, overrun = -1f, samples = stepLen)
            val withNegInf = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 0.35f, overrun = Float.NEGATIVE_INFINITY, samples = stepLen)
            for (i in 0 until stepLen) {
                assertEquals("$preset NaN overrun mismatch at $i", refZero[i].toRawBits(), withNan[i].toRawBits())
                assertEquals("$preset -1f overrun mismatch at $i", refZero[i].toRawBits(), withNeg[i].toRawBits())
                assertEquals("$preset -Inf overrun mismatch at $i", refZero[i].toRawBits(), withNegInf[i].toRawBits())
            }

            // 5f must clamp identically to 1f
            val refOne = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 0.35f, overrun = 1f, samples = stepLen)
            val withFive = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 0.35f, overrun = 5f, samples = stepLen)
            for (i in 0 until stepLen) {
                assertEquals("$preset 5f overrun must clamp to 1f at $i", refOne[i].toRawBits(), withFive[i].toRawBits())
            }

            // Adversarial mixed timeline: malformed inputs + rapid 0 -> 1 -> 0 steps + NaN load
            val voice = createVoice(preset, sr)
            val phases = listOf(
                0f to 0.35f,
                Float.NaN to 0.35f,
                -1f to 0.35f,
                5f to 0.35f,
                Float.POSITIVE_INFINITY to Float.NaN,
                0f to 0.35f,
                1f to 0f,
                0f to 0.35f,
                1f to 0.2f,
                0f to 0.35f,
            )
            val timeline = FloatArray(phases.size * stepLen)
            var idx = 0
            for ((ov, ld) in phases) {
                for (n in 0 until stepLen) {
                    timeline[idx++] = voice.renderSample(20f, ld, ov)
                }
            }
            assertTrue("$preset direct adversarial timeline has NaN/Inf", SpectralAnalysis.hasAllFinite(timeline))
            // Skip first 1 ms (48 samples) cold-start cosine impulse; all malformed/step transitions occur from sample 4800+
            val maxDelta = maxSampleDeltaRange(timeline, 48, timeline.size)
            println("VERIFY_ADVERSARIAL_VOICE %-17s maxDelta=%.4f peak=%.4f".format(preset.name, maxDelta, SpectralAnalysis.peakAbs(timeline)))
            assertTrue("$preset direct adversarial maxDelta=$maxDelta > 0.16f", maxDelta <= 0.16f)
        }

        // Engine-level adversarial malformed inputs + rapid 0 -> 1 -> 0 steps across ALL 7 presets
        val block = FloatArray(480)
        for (preset in ExhaustPreset.entries) {
            val engine = ExhaustSynthEngine(SynthConfig(sampleRateHz = sr, preset = preset))
            val overrunSequence = floatArrayOf(
                0f, Float.NaN, -1f, 5f, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
                0f, 1f, 0f, 1f, 0f, 1f, 0f,
            )
            val blocksPerPhase = 10 // 100 ms per phase
            val timeline = FloatArray(overrunSequence.size * blocksPerPhase * block.size)
            var outOffset = 0
            for (ov in overrunSequence) {
                engine.updateControl(
                    SynthControlSnapshot(
                        speedKmh = 20f,
                        throttleLoad = if (ov.isNaN()) Float.NaN else 0.35f,
                        decelOverrun = ov,
                        preset = preset,
                        isExhaustMotionAudible = true,
                        masterOutputEnabled = true,
                    ),
                )
                repeat(blocksPerPhase) {
                    engine.renderBlockFloat(block, block.size)
                    block.copyInto(timeline, outOffset)
                    outOffset += block.size
                }
            }
            assertTrue("$preset engine adversarial has NaN/Inf", SpectralAnalysis.hasAllFinite(timeline))
            val maxDelta = SpectralAnalysis.maxSampleDelta(timeline)
            val peak = SpectralAnalysis.peakAbs(timeline)
            assertTrue("$preset engine adversarial maxDelta=$maxDelta > 0.16f", maxDelta <= 0.16f)
            assertTrue("$preset engine adversarial peak=$peak > ${PeakLimiter.CEILING_STRICT}", peak <= PeakLimiter.CEILING_STRICT)
        }
    }

    @Test
    fun resetLeavesZeroResidualRegenStateAcrossAllSevenVoices() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val warmupSamples = (0.6 * sr).toInt()
        val compareSamples = (0.5 * sr).toInt()

        for (preset in ExhaustPreset.entries) {
            val freshDry = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 0.35f, overrun = 0f, samples = compareSamples)
            val freshWet = renderVoice(createVoice(preset, sr), speedKmh = 20f, load = 0.35f, overrun = 0.65f, samples = compareSamples)

            val reused = createVoice(preset, sr)
            // Drive strong regen + malformed inputs (safe finite on reference voices, NaN too on updated voices)
            for (i in 0 until warmupSamples) {
                reused.renderSample(25f, 0.15f, 1.0f)
            }
            if (preset in updatedPresets) {
                repeat(256) { reused.renderSample(20f, Float.NaN, Float.NaN) }
                repeat(256) { reused.renderSample(20f, 0.35f, 5f) }
                repeat(256) { reused.renderSample(20f, 0.35f, -1f) }
            }
            reused.reset()

            val afterResetDry = renderVoice(reused, speedKmh = 20f, load = 0.35f, overrun = 0f, samples = compareSamples)
            for (i in 0 until compareSamples) {
                assertEquals(
                    "$preset dry render after reset() diverged at sample $i",
                    freshDry[i].toRawBits(),
                    afterResetDry[i].toRawBits(),
                )
            }

            reused.reset()
            val afterResetWet = renderVoice(reused, speedKmh = 20f, load = 0.35f, overrun = 0.65f, samples = compareSamples)
            for (i in 0 until compareSamples) {
                assertEquals(
                    "$preset wet render after reset() diverged at sample $i",
                    freshWet[i].toRawBits(),
                    afterResetWet[i].toRawBits(),
                )
            }
        }
    }

    private fun createVoice(preset: ExhaustPreset, sr: Int): ExhaustVoice =
        when (preset) {
            ExhaustPreset.SF_EV_TURBINE -> SfEvTurbineVoice(sr)
            ExhaustPreset.SF_HYPER_ION -> SfHyperIonVoice(sr)
            ExhaustPreset.SF_CYBER_PULSE -> SfCyberPulseVoice(sr)
            ExhaustPreset.SF_ORBITAL_WARP -> SfOrbitalWarpVoice(sr)
            ExhaustPreset.SF_MECHA_SERVO -> SfMechaServoVoice(sr)
            ExhaustPreset.SF_STEALTH_GLIDE -> SfStealthGlideVoice(sr)
            ExhaustPreset.SF_HEAVY_GLIDER -> SfHeavyGliderVoice(sr)
        }

    private fun renderVoice(
        voice: ExhaustVoice,
        speedKmh: Float,
        load: Float,
        overrun: Float,
        samples: Int,
    ): FloatArray {
        val out = FloatArray(samples)
        for (i in 0 until samples) {
            out[i] = voice.renderSample(speedKmh, load, overrun)
        }
        return out
    }

    private fun renderEngineSteady(
        preset: ExhaustPreset,
        sr: Int,
        speedKmh: Float,
        load: Float,
        overrun: Float,
        durationSec: Double,
    ): FloatArray {
        val engine = ExhaustSynthEngine(
            SynthConfig(
                sampleRateHz = sr,
                preset = preset,
                volumeMode = VolumeMode.DAY,
                userVolume = 0.8f,
                highSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
                outputBoostMultiplier = 1.0f,
            ),
        )
        engine.updateControl(
            SynthControlSnapshot(
                speedKmh = speedKmh,
                throttleLoad = load,
                decelOverrun = overrun,
                preset = preset,
                volumeMode = VolumeMode.DAY,
                userVolume = 0.8f,
                highSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
                isExhaustMotionAudible = true,
                masterOutputEnabled = true,
                outputBoostMultiplier = 1.0f,
            ),
        )
        val total = (durationSec * sr).toInt()
        val out = FloatArray(total)
        val block = FloatArray(480)
        var offset = 0
        while (offset < total) {
            engine.renderBlockFloat(block, block.size)
            val len = minOf(block.size, total - offset)
            block.copyInto(out, offset, 0, len)
            offset += len
        }
        return out
    }

    private fun maxSampleDeltaRange(samples: FloatArray, startSample: Int, endSample: Int): Float {
        val start = startSample.coerceAtLeast(1)
        val end = endSample.coerceAtMost(samples.size)
        var maxDelta = 0f
        for (i in start until end) {
            val d = kotlin.math.abs(samples[i] - samples[i - 1])
            if (d > maxDelta) maxDelta = d
        }
        return maxDelta
    }

    private fun relativeDiffRms(
        wet: FloatArray,
        dry: FloatArray,
        startSample: Int,
        endSample: Int,
    ): Float {
        val len = endSample - startSample
        var sumDiffSq = 0.0
        var sumDrySq = 0.0
        for (i in startSample until endSample) {
            val d = wet[i].toDouble() - dry[i].toDouble()
            val r = dry[i].toDouble()
            sumDiffSq += d * d
            sumDrySq += r * r
        }
        if (len <= 0 || sumDrySq <= 0.0) return 0f
        return (sqrt(sumDiffSq / len.toDouble()) / sqrt(sumDrySq / len.toDouble())).toFloat()
    }

    private fun logSpectralCosine(
        first: DoubleArray,
        second: DoubleArray,
        binHz: Double,
        minHz: Double,
        maxHz: Double,
    ): Double {
        var dot = 0.0
        var normFirst = 0.0
        var normSecond = 0.0
        for (k in first.indices) {
            val freq = k * binHz
            if (freq < minHz || freq > maxHz) continue
            val x = ln(1.0 + first[k])
            val y = ln(1.0 + second[k])
            dot += x * y
            normFirst += x * x
            normSecond += y * y
        }
        if (normFirst <= 0.0 || normSecond <= 0.0) return 1.0
        return dot / sqrt(normFirst * normSecond)
    }
}
