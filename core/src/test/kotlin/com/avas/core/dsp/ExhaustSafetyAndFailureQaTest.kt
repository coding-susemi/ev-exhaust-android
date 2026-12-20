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
    fun streetBikeGearboxShiftsWithHysteresisAndExposesRpmAndGear() {
        val engine = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.STREET_BIKE))
        val buf = FloatArray(480)

        fun stepAt(speedKmh: Float, blocks: Int = 5) {
            engine.updateControl(
                SynthControlSnapshot(
                    speedKmh = speedKmh,
                    throttleLoad = 0.35f,
                    preset = ExhaustPreset.STREET_BIKE,
                    isExhaustMotionAudible = true,
                    masterOutputEnabled = true,
                ),
            )
            repeat(blocks) { engine.renderBlockFloat(buf, buf.size) }
        }

        stepAt(5f, blocks = 10)
        assertEquals(1, engine.currentGear)
        assertTrue(engine.currentRpm > 2500f)

        stepAt(19f)
        assertEquals(2, engine.currentGear)
        // Hysteresis: 15.5 km/h (> 14.0 downshift threshold) stays in Gear 2
        stepAt(15.5f)
        assertEquals(2, engine.currentGear)

        stepAt(37f)
        assertEquals(3, engine.currentGear)
        stepAt(57f)
        assertEquals(4, engine.currentGear)

        stepAt(47f)
        assertEquals(3, engine.currentGear)
        stepAt(29f)
        assertEquals(2, engine.currentGear)
        stepAt(13f)
        assertEquals(1, engine.currentGear)
    }

    @Test
    fun chimeDuringActiveCruiseExceedsTwelveDbAndHonorsCooldown() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val engine = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.SCOOTER_SINGLE))
        engine.updateControl(
            SynthControlSnapshot(
                speedKmh = 15f,
                throttleLoad = 0.30f,
                preset = ExhaustPreset.SCOOTER_SINGLE,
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
        val engine = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.SCOOTER_SINGLE))
        val blocks = 120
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
                    preset = ExhaustPreset.SCOOTER_SINGLE,
                    isExhaustMotionAudible = true,
                    masterOutputEnabled = true,
                )
                b < 20 -> SynthControlSnapshot(
                    speedKmh = Float.NaN,
                    throttleLoad = Float.POSITIVE_INFINITY,
                    decelOverrun = -50f,
                    userVolume = Float.NaN,
                    preset = ExhaustPreset.DEEP_V8,
                    isExhaustMotionAudible = true,
                    masterOutputEnabled = true,
                )
                b < 22 -> SynthControlSnapshot(
                    speedKmh = Float.POSITIVE_INFINITY,
                    throttleLoad = -50f,
                    decelOverrun = Float.NaN,
                    userVolume = 50f,
                    preset = ExhaustPreset.STREET_BIKE,
                    isExhaustMotionAudible = true,
                    masterOutputEnabled = true,
                )
                else -> SynthControlSnapshot(
                    speedKmh = -50f,
                    throttleLoad = 0.8f,
                    decelOverrun = 0.9f,
                    userVolume = 1.0f,
                    preset = ExhaustPreset.STREET_BIKE,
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
            if (b == 50) {
                engine.renderBlock(pcmBlock, 480)
            }
        }

        assertTrue("Failure QA audio contains NaN/Inf", SpectralAnalysis.hasAllFinite(audio))
        val peak = SpectralAnalysis.peakAbs(audio)
        val maxDelta = SpectralAnalysis.maxSampleDelta(audio)
        assertTrue("Failure QA peak=$peak > 0.892f", peak <= 0.892f)
        assertTrue("Failure QA maxDelta=$maxDelta > 0.16f", maxDelta <= 0.16f)
        assertTrue("First chime should succeed", firstChime)
        assertFalse("Rapid duplicate chime must be rejected", rapidDupChime)
        assertEquals(1, engine.acceptedChimeCount)
        println("VERIFY_FAILURE_QA_OUTLIER: peak=%.4f maxDelta=%.4f acceptedChime=%d".format(peak, maxDelta, engine.acceptedChimeCount))
    }

    @Test
    fun failureQaMasterOutputDisabledSilencesBothExhaustAndChimeAndRejectsChimeTrigger() {
        val stoppedEngine = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.STREET_BIKE))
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

        val movingEngine = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.DEEP_V8))
        movingEngine.updateControl(
            SynthControlSnapshot(
                speedKmh = 22f,
                throttleLoad = 0.7f,
                preset = ExhaustPreset.DEEP_V8,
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
