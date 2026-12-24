package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import com.avas.core.telemetry.VolumeMode
import com.avas.core.wav.SampleScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

// Failure-mode, safety-gate, hysteresis, and limiter boundary tests.
class ExhaustSafetyAndFailureQaTest {

    @Test
    fun allSfPresetsExposeSingleGearAndRisingRpmTelemetry() {
        val buf = FloatArray(480)
        for (preset in ExhaustPreset.entries) {
            val engine = ExhaustSynthEngine(SynthConfig(preset = preset))

            fun stepAt(speedKmh: Float): Pair<Float, Int> {
                engine.updateControl(
                    SynthControlSnapshot(
                        speedKmh = speedKmh,
                        throttleLoad = 0.35f,
                        preset = preset,
                        isExhaustMotionAudible = true,
                        masterOutputEnabled = true,
                    ),
                )
                repeat(20) { engine.renderBlockFloat(buf, buf.size) }
                return engine.currentRpm to engine.currentGear
            }

            val low = stepAt(5f)
            val mid = stepAt(25f)
            val high = stepAt(60f)
            assertEquals("$preset gear must stay 1", 1, low.second)
            assertEquals("$preset gear must stay 1", 1, mid.second)
            assertEquals("$preset gear must stay 1", 1, high.second)
            assertTrue("$preset rpm must be positive: $low", low.first > 0f)
            assertTrue("$preset rpm 5->25 must rise: $low -> $mid", mid.first > low.first)
            assertTrue("$preset rpm 25->60 must rise: $mid -> $high", high.first > mid.first)
        }
    }

    @Test
    fun cruiseHasNoTwoToneBurst() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val engine = ExhaustSynthEngine()
        engine.updateControl(SynthControlSnapshot(
            speedKmh = 15f, throttleLoad = 0.30f, isExhaustMotionAudible = true, masterOutputEnabled = true,
        ))
        val audio = FloatArray((2.6 * sr).toInt())
        engine.renderBlockFloat(audio, audio.size)
        assertTrue(SpectralAnalysis.rms(audio, sr, 2 * sr) > 0.001f)
        for ((offset, hz) in listOf(0.60 to 1046.50, 0.71 to 1318.51, 1.85 to 1046.50, 1.96 to 1318.51)) {
            val tone = SpectralAnalysis.goertzelMagnitude(audio, (offset * sr).toInt(), sr / 10, hz, sr)
            assertTrue("Unexpected tone at $hz Hz: $tone", tone < 0.005)
        }
    }

    @Test
    fun changingPeakSpeedChangesRenderedPitchForEveryVoiceAtTheSameSpeed() {
        for (preset in ExhaustPreset.entries) {
            val engine = ExhaustSynthEngine(SynthConfig(preset = preset))
            val audio = FloatArray(48_000)
            fun cruise(peak: Int): Float {
                engine.updateControl(SynthControlSnapshot(
                    speedKmh = 35f, peakSpeedKmh = peak, preset = preset, throttleLoad = 0.3f,
                    isExhaustMotionAudible = true, masterOutputEnabled = true,
                ))
                engine.renderBlockFloat(audio, audio.size)
                assertTrue(SpectralAnalysis.hasAllFinite(audio))
                assertTrue(SpectralAnalysis.peakAbs(audio) <= PeakLimiter.CEILING_STRICT)
                assertTrue(SpectralAnalysis.maxSampleDelta(audio) <= 0.16f)
                assertTrue(SpectralAnalysis.rms(audio, 24000, 48000) > 0.001f)
                return engine.currentRpm
            }
            val early = cruise(40)
            val late = cruise(70)
            assertTrue("$preset: $early vs $late", early > late + 50f)
        }
    }

    @Test
    fun configuredPeakKeepsContinuousRiseAndFixedCap() {
        val cap = SoundPeak.CAP_KMH.toFloat()
        for (peak in SoundPeak.rangeKmh) {
            assertEquals(0f, sfSpeedProgress(0f, peak), 0f)
            assertEquals(0.95f, sfSpeedProgress(peak.toFloat(), peak), 0f)
            assertEquals(0.95f, sfSpeedProgress(peak - 0.001f, peak), 0.0001f)
            assertEquals(0.95f, sfSpeedProgress(peak + 0.001f, peak), 0.0001f)
            assertEquals(1f, sfSpeedProgress(cap - 0.001f, peak), 0.0001f)
            assertEquals(1f, sfSpeedProgress(cap, peak), 0f)
            assertEquals(1f, sfSpeedProgress(120f, peak), 0f)
            var previous = 0f
            for (step in 1..(SoundPeak.CAP_KMH * 10)) {
                val progress = sfSpeedProgress(step / 10f, peak)
                assertTrue(progress in previous..1f)
                previous = progress
            }
        }
        for (invalid in listOf(0, 19, 101, 110, 120, Int.MAX_VALUE)) {
            assertEquals(0.95f, sfSpeedProgress(60f, invalid), 0f)
        }
    }

    @Test
    fun failureQaSanitizesNonFiniteAndNegativeInputsAndPreventsClicksOnMidRampPresetSwitch() {
        val engine = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.SF_EV_TURBINE))
        val blocks = 160
        val audio = FloatArray(blocks * 480)
        val pcmBlock = ShortArray(480)
        val floatBlock = FloatArray(480)


        for (b in 0 until blocks) {
            val snap = when {
                b < 10 -> SynthControlSnapshot(
                    speedKmh = 18f,
                    throttleLoad = 0.6f,
                    preset = ExhaustPreset.SF_EV_TURBINE,
                    isExhaustMotionAudible = true,
                    masterOutputEnabled = true,
                )
                b < 20 -> SynthControlSnapshot(
                    speedKmh = Float.NaN,
                    throttleLoad = Float.POSITIVE_INFINITY,
                    decelOverrun = -50f,
                    userVolume = Float.NaN,
                    preset = ExhaustPreset.SF_HYPER_ION,
                    isExhaustMotionAudible = true,
                    masterOutputEnabled = true,
                )
                b < 35 -> SynthControlSnapshot(
                    speedKmh = Float.POSITIVE_INFINITY,
                    throttleLoad = -50f,
                    decelOverrun = Float.NaN,
                    userVolume = 50f,
                    preset = ExhaustPreset.SF_CYBER_PULSE,
                    isExhaustMotionAudible = true,
                    masterOutputEnabled = true,
                )
                b < 55 -> SynthControlSnapshot(
                    speedKmh = -50f,
                    throttleLoad = 0.8f,
                    decelOverrun = 0.9f,
                    userVolume = 1.0f,
                    preset = ExhaustPreset.SF_ORBITAL_WARP,
                    isExhaustMotionAudible = true,
                    masterOutputEnabled = true,
                )
                b < 80 -> SynthControlSnapshot(
                    speedKmh = 45f,
                    throttleLoad = Float.NaN,
                    decelOverrun = 0.9f,
                    userVolume = 1.0f,
                    preset = ExhaustPreset.SF_MECHA_SERVO,
                    isExhaustMotionAudible = true,
                    masterOutputEnabled = true,
                )
                b < 120 -> SynthControlSnapshot(
                    speedKmh = 65f,
                    throttleLoad = 0.8f,
                    decelOverrun = Float.POSITIVE_INFINITY,
                    userVolume = 1.0f,
                    preset = ExhaustPreset.SF_STEALTH_GLIDE,
                    isExhaustMotionAudible = true,
                    masterOutputEnabled = true,
                )
                else -> SynthControlSnapshot(
                    speedKmh = 80f,
                    throttleLoad = 1f,
                    decelOverrun = 1f,
                    userVolume = 1f,
                    preset = ExhaustPreset.SF_HEAVY_GLIDER,
                    isExhaustMotionAudible = true,
                    masterOutputEnabled = true,
                )
            }
            engine.updateControl(snap)


            engine.renderBlockFloat(floatBlock, 480)
            floatBlock.copyInto(audio, b * 480)
        }
        engine.renderBlock(pcmBlock, pcmBlock.size)

        assertTrue("PCM path should produce audio", pcmBlock.any { it != 0.toShort() })
        assertTrue("Failure QA audio contains NaN/Inf", SpectralAnalysis.hasAllFinite(audio))
        val peak = SpectralAnalysis.peakAbs(audio)
        val maxDelta = SpectralAnalysis.maxSampleDelta(audio)
        var maxDeltaIndex = 1
        var maxDeltaLocal = 0f
        for (i in 1 until audio.size) {
            val d = abs(audio[i] - audio[i - 1])
            if (d > maxDeltaLocal) {
                maxDeltaLocal = d
                maxDeltaIndex = i
            }
        }
        val maxDeltaBlock = maxDeltaIndex / 480
        assertTrue("Failure QA peak=$peak > ${PeakLimiter.CEILING_STRICT}", peak <= PeakLimiter.CEILING_STRICT)
        assertTrue("Failure QA maxDelta=$maxDelta at index=$maxDeltaIndex block=$maxDeltaBlock > 0.16f", maxDelta <= 0.16f)
        println("VERIFY_FAILURE_QA_OUTLIER: peak=$peak maxDelta=$maxDelta block=$maxDeltaBlock")
    }

    @Test
    fun failureQaMasterOutputDisabledSilencesStoppedAndMovingAudio() {
        val stoppedEngine = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.SF_EV_TURBINE))
        stoppedEngine.updateControl(
            SynthControlSnapshot(
                speedKmh = 0f,
                isExhaustMotionAudible = false,
                masterOutputEnabled = false,
            ),
        )
        val stoppedOut = FloatArray(4800)
        stoppedEngine.renderBlockFloat(stoppedOut, stoppedOut.size)
        assertEquals(0f, SpectralAnalysis.rms(stoppedOut, 0, stoppedOut.size), 0f)

        val movingEngine = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.SF_HYPER_ION))
        movingEngine.updateControl(
            SynthControlSnapshot(
                speedKmh = 22f,
                throttleLoad = 0.7f,
                preset = ExhaustPreset.SF_HYPER_ION,
                isExhaustMotionAudible = true,
                masterOutputEnabled = false,
            ),
        )
        val movingOut = FloatArray(4800)
        movingEngine.renderBlockFloat(movingOut, movingOut.size)
        assertEquals(0f, SpectralAnalysis.rms(movingOut, 0, movingOut.size), 0f)
        val pcmCheck = ShortArray(480)
        movingEngine.renderBlock(pcmCheck, pcmCheck.size)
        assertTrue(pcmCheck.all { it == 0.toShort() })
    }

    @Test
    fun peakLimiterGuaranteesStrictCeilingBelowMinus03DbfsForExtremeFiniteInputs() {
        val limiter = PeakLimiter(SampleScenario.SAMPLE_RATE_HZ)
        val probes = floatArrayOf(0f, 0.5f, 0.78f, 0.9f, 1.5f, 10f, 1000f, 1e6f, -1e6f, -50f, Float.MAX_VALUE * 0.25f)
        for (input in probes) {
            val out = limiter.process(input)
            assertTrue("Non-finite limiter output for $input", out.isFinite())
            assertTrue("Limiter output |$out| >= ${PeakLimiter.CEILING_STRICT} for $input", abs(out) < PeakLimiter.CEILING_STRICT)
        }
    }
}
