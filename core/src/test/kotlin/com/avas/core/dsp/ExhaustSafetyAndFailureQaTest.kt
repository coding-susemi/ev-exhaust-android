package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import com.avas.core.telemetry.VolumeMode
import com.avas.core.wav.SampleScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

// Failure-mode, safety-gate, hysteresis, cruise-chime, and limiter boundary tests.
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
    fun chimeDuringActiveCruiseExceedsTwelveDbAndHonorsCooldown() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val engine = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.SF_EV_TURBINE))
        engine.updateControl(
            SynthControlSnapshot(
                speedKmh = 15f,
                throttleLoad = 0.30f,
                preset = ExhaustPreset.SF_EV_TURBINE,
                volumeMode = VolumeMode.DAY,
                userVolume = 0.8f,
                isExhaustMotionAudible = true,
                masterOutputEnabled = true,
            ),
        )

        val totalSamples = (2.6 * sr).toInt()
        val audio = FloatArray(totalSamples)
        val block = FloatArray(480)
        var firstOk = false
        var dupOk = true
        var afterCooldownOk = false

        var offset = 0
        var blockIdx = 0
        while (offset < totalSamples) {
            if (blockIdx == 60) firstOk = engine.triggerChime()
            if (blockIdx == 90) dupOk = engine.triggerChime()
            if (blockIdx == 185) afterCooldownOk = engine.triggerChime()

            engine.renderBlockFloat(block, block.size)
            val copyLen = minOf(block.size, totalSamples - offset)
            block.copyInto(audio, offset, 0, copyLen)
            offset += copyLen
            blockIdx++
        }

        val winLen = (0.10 * sr).toInt()
        val base1046 = SpectralAnalysis.goertzelMagnitude(audio, (0.35 * sr).toInt(), winLen, PedestrianChimeVoice.NOTE1_HZ, sr)
        val base1318 = SpectralAnalysis.goertzelMagnitude(audio, (0.35 * sr).toInt(), winLen, PedestrianChimeVoice.NOTE2_HZ, sr)
        val chime1046 = SpectralAnalysis.goertzelMagnitude(audio, (0.60 * sr).toInt(), winLen, PedestrianChimeVoice.NOTE1_HZ, sr)
        val chime1318 = SpectralAnalysis.goertzelMagnitude(audio, (0.71 * sr).toInt(), winLen, PedestrianChimeVoice.NOTE2_HZ, sr)

        assertTrue(firstOk)
        assertFalse(dupOk)
        assertTrue(afterCooldownOk)
        assertEquals(2, engine.acceptedChimeCount)
        assertTrue("Cruise chime 1046.5Hz gain < 12 dB", SpectralAnalysis.dbRatio(chime1046, base1046) >= 12.0)
        assertTrue("Cruise chime 1318.5Hz gain < 12 dB", SpectralAnalysis.dbRatio(chime1318, base1318) >= 12.0)
    }

    @Test
    fun failureQaSanitizesNonFiniteAndNegativeInputsAndPreventsClicksOnMidRampPresetSwitch() {
        val engine = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.SF_EV_TURBINE))
        val blocks = 160
        val audio = FloatArray(blocks * 480)
        val pcmBlock = ShortArray(480)
        val floatBlock = FloatArray(480)

        var firstChime = false
        var rapidDupChime = true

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

            if (b == 12) {
                firstChime = engine.triggerChime()
                rapidDupChime = engine.triggerChime()
            }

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
        assertTrue("Failure QA peak=$peak > 0.892f", peak <= 0.892f)
        assertTrue("Failure QA maxDelta=$maxDelta at index=$maxDeltaIndex block=$maxDeltaBlock > 0.16f", maxDelta <= 0.16f)
        assertTrue("First chime should succeed", firstChime)
        assertFalse("Rapid duplicate chime must be rejected", rapidDupChime)
        assertEquals(1, engine.acceptedChimeCount)
        println("VERIFY_FAILURE_QA_OUTLIER: peak=%.4f maxDelta=%.4f block=%d acceptedChime=%d".format(peak, maxDelta, maxDeltaBlock, engine.acceptedChimeCount))
    }

    @Test
    fun failureQaMasterOutputDisabledSilencesBothExhaustAndChimeAndRejectsChimeTrigger() {
        val stoppedEngine = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.SF_EV_TURBINE))
        stoppedEngine.updateControl(
            SynthControlSnapshot(
                speedKmh = 0f,
                isExhaustMotionAudible = false,
                masterOutputEnabled = false,
            ),
        )
        assertFalse(stoppedEngine.triggerChime())
        assertEquals(0, stoppedEngine.acceptedChimeCount)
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
        assertFalse(movingEngine.triggerChime())
        assertEquals(0, movingEngine.acceptedChimeCount)
        val movingOut = FloatArray(4800)
        movingEngine.renderBlockFloat(movingOut, movingOut.size)
        assertEquals(0f, SpectralAnalysis.rms(movingOut, 0, movingOut.size), 0f)
        val pcmCheck = ShortArray(480)
        movingEngine.renderBlock(pcmCheck, pcmCheck.size)
        assertTrue(pcmCheck.all { it == 0.toShort() })
    }

    @Test
    fun peakLimiterGuaranteesStrictCeilingBelow0891ForExtremeFiniteInputs() {
        val limiter = PeakLimiter(SampleScenario.SAMPLE_RATE_HZ)
        val probes = floatArrayOf(0f, 0.5f, 0.78f, 0.9f, 1.5f, 10f, 1000f, 1e6f, -1e6f, -50f, Float.MAX_VALUE * 0.25f)
        for (input in probes) {
            val out = limiter.process(input)
            assertTrue("Non-finite limiter output for $input", out.isFinite())
            assertTrue("Limiter output |$out| >= 0.891f for $input", abs(out) < PeakLimiter.CEILING_STRICT)
        }
    }
}
