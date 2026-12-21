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
import kotlin.math.abs

class VolumeBoostAndClippingQaTest {

    private val baselineRms60 = mapOf(
        ExhaustPreset.SF_EV_TURBINE to 0.10032f,
        ExhaustPreset.SF_HYPER_ION to 0.06780f,
        ExhaustPreset.SF_CYBER_PULSE to 0.06862f,
        ExhaustPreset.SF_ORBITAL_WARP to 0.08659f,
        ExhaustPreset.SF_MECHA_SERVO to 0.07158f,
        ExhaustPreset.SF_STEALTH_GLIDE to 0.14244f,
        ExhaustPreset.SF_HEAVY_GLIDER to 0.22860f,
    )

    @Test
    fun allSevenPresetsBoostRmsByFiveToSevenDbWithoutClippingOrDcOffset() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        for (preset in ExhaustPreset.entries) {
            val boosted = renderSteady(preset, speedKmh = 60f, outputBoostEnabled = true)
            val normal = renderSteady(preset, speedKmh = 60f, outputBoostEnabled = false)
            val start = sr / 2
            val end = boosted.size

            assertTrue("$preset boosted contains NaN/Inf", SpectralAnalysis.hasAllFinite(boosted))
            assertTrue("$preset normal contains NaN/Inf", SpectralAnalysis.hasAllFinite(normal))

            val rmsBoosted = SpectralAnalysis.rms(boosted, start, end)
            val rmsNormal = SpectralAnalysis.rms(normal, start, end)
            val baselineRms = baselineRms60.getValue(preset)

            val gainVsBaseline = rmsBoosted / baselineRms
            val gainVsBaselineDb = SpectralAnalysis.dbRatio(rmsBoosted.toDouble(), baselineRms.toDouble())
            val boostToggleRatio = rmsBoosted / rmsNormal
            val boostToggleDb = SpectralAnalysis.dbRatio(rmsBoosted.toDouble(), rmsNormal.toDouble())
            val peak = SpectralAnalysis.peakAbs(boosted)
            val dcOffset = meanAbs(boosted, start, end)

            println(
                "VERIFY_BOOST %-17s before=%.5f normal1x=%.5f boost2x=%.5f ratioVsBefore=%.3fx (+%.2fdB) toggle=%.3fx (+%.2fdB) peak=%.4f dc=%.2e"
                    .format(
                        preset.name,
                        baselineRms,
                        rmsNormal,
                        rmsBoosted,
                        gainVsBaseline,
                        gainVsBaselineDb,
                        boostToggleRatio,
                        boostToggleDb,
                        peak,
                        dcOffset,
                    ),
            )

            assertTrue("$preset gainVsBaselineDb=$gainVsBaselineDb outside [5.0, 7.0] dB", gainVsBaselineDb in 5.0..7.0)
            assertTrue("$preset gainVsBaseline=$gainVsBaseline outside [1.78, 2.24]", gainVsBaseline in 1.78f..2.24f)
            assertTrue("$preset boostToggleDb=$boostToggleDb outside [4.7, 6.6] dB", boostToggleDb in 4.7..6.6)
            assertTrue("$preset peak=$peak > ${PeakLimiter.CEILING_STRICT}", peak <= PeakLimiter.CEILING_STRICT)
            assertTrue("$preset peak=$peak > 0.99f", peak <= 0.99f)
            assertTrue("$preset DC offset=$dcOffset >= 1e-3", dcOffset < 1e-3)
        }
    }

    @Test
    fun fullVolumeExtremeLoadAndOverrunProduceZeroHardClipsAndZeroNonFinite() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val pcmBlock = ShortArray(480)
        val floatBlock = FloatArray(480)
        for (preset in ExhaustPreset.entries) {
            val engine = ExhaustSynthEngine(
                SynthConfig(
                    sampleRateHz = sr,
                    preset = preset,
                    volumeMode = VolumeMode.DAY,
                    userVolume = 1.0f,
                    highSpeedTaperMode = HighSpeedTaperMode.NONE,
                    outputBoostEnabled = true,
                ),
            )
            engine.updateControl(
                SynthControlSnapshot(
                    speedKmh = 75f,
                    throttleLoad = 1.0f,
                    decelOverrun = 1.0f,
                    preset = preset,
                    volumeMode = VolumeMode.DAY,
                    userVolume = 1.0f,
                    highSpeedTaperMode = HighSpeedTaperMode.NONE,
                    isExhaustMotionAudible = true,
                    masterOutputEnabled = true,
                    outputBoostEnabled = true,
                ),
            )
            var peakFloat = 0f
            var hardClips = 0
            repeat(120) {
                engine.renderBlockFloat(floatBlock, floatBlock.size)
                assertTrue("$preset non-finite in extreme float block", SpectralAnalysis.hasAllFinite(floatBlock))
                for (s in floatBlock) {
                    val a = abs(s)
                    if (a > peakFloat) peakFloat = a
                    val pcm = AvasControlCurves.floatToPcm16(s)
                    if (pcm == Short.MAX_VALUE || pcm == Short.MIN_VALUE) hardClips++
                }
            }
            engine.renderBlock(pcmBlock, pcmBlock.size)
            for (s in pcmBlock) {
                if (s == Short.MAX_VALUE || s == Short.MIN_VALUE) hardClips++
            }
            assertEquals("$preset hard clip count must be 0", 0, hardClips)
            assertTrue("$preset extreme peak=$peakFloat >= ${PeakLimiter.CEILING_STRICT}", peakFloat < PeakLimiter.CEILING_STRICT)
            assertTrue("$preset extreme peak=$peakFloat > 0.99f", peakFloat <= 0.99f)
        }
    }

    @Test
    fun liveTransitionsAcrossIdleHighSpeedDayNightAndBoostToggleHaveNoClicksOrNans() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val block = FloatArray(480)
        for (preset in ExhaustPreset.entries) {
            val engine = ExhaustSynthEngine(SynthConfig(sampleRateHz = sr, preset = preset, outputBoostEnabled = true))
            val blocks = 240
            val timeline = FloatArray(blocks * block.size)
            for (b in 0 until blocks) {
                val snap = when {
                    b < 30 -> SynthControlSnapshot(
                        speedKmh = 0f,
                        preset = preset,
                        volumeMode = VolumeMode.DAY,
                        userVolume = 0.8f,
                        isExhaustMotionAudible = false,
                        masterOutputEnabled = true,
                        idleEngineSoundEnabled = true,
                        outputBoostEnabled = true,
                    )
                    b < 60 -> SynthControlSnapshot(
                        speedKmh = 5f,
                        throttleLoad = 0.4f,
                        preset = preset,
                        volumeMode = VolumeMode.DAY,
                        userVolume = 0.8f,
                        isExhaustMotionAudible = true,
                        masterOutputEnabled = true,
                        idleEngineSoundEnabled = true,
                        outputBoostEnabled = true,
                    )
                    b < 100 -> SynthControlSnapshot(
                        speedKmh = 70f,
                        throttleLoad = 0.85f,
                        preset = preset,
                        volumeMode = VolumeMode.DAY,
                        userVolume = 0.9f,
                        isExhaustMotionAudible = true,
                        masterOutputEnabled = true,
                        outputBoostEnabled = true,
                    )
                    b < 130 -> SynthControlSnapshot(
                        speedKmh = 70f,
                        throttleLoad = 0.85f,
                        preset = preset,
                        volumeMode = VolumeMode.DAY,
                        userVolume = 0.9f,
                        isExhaustMotionAudible = true,
                        masterOutputEnabled = true,
                        outputBoostEnabled = false,
                    )
                    b < 160 -> SynthControlSnapshot(
                        speedKmh = 40f,
                        throttleLoad = 0.45f,
                        preset = preset,
                        volumeMode = VolumeMode.NIGHT,
                        userVolume = 0.9f,
                        isExhaustMotionAudible = true,
                        masterOutputEnabled = true,
                        outputBoostEnabled = true,
                    )
                    b < 190 -> SynthControlSnapshot(
                        speedKmh = 40f,
                        throttleLoad = 0.45f,
                        preset = preset,
                        volumeMode = VolumeMode.DAY,
                        userVolume = 0.9f,
                        isExhaustMotionAudible = true,
                        masterOutputEnabled = false,
                        outputBoostEnabled = true,
                    )
                    else -> SynthControlSnapshot(
                        speedKmh = 0f,
                        preset = preset,
                        volumeMode = VolumeMode.DAY,
                        userVolume = 0.8f,
                        isExhaustMotionAudible = false,
                        masterOutputEnabled = true,
                        idleEngineSoundEnabled = true,
                        outputBoostEnabled = true,
                    )
                }
                engine.updateControl(snap)
                engine.renderBlockFloat(block, block.size)
                block.copyInto(timeline, b * block.size)
            }
            assertTrue("$preset transition contains NaN/Inf", SpectralAnalysis.hasAllFinite(timeline))
            val peak = SpectralAnalysis.peakAbs(timeline)
            val maxDelta = SpectralAnalysis.maxSampleDelta(timeline)
            assertTrue("$preset transition peak=$peak > ${PeakLimiter.CEILING_STRICT}", peak <= PeakLimiter.CEILING_STRICT)
            assertTrue("$preset transition maxDelta=$maxDelta > 0.16f", maxDelta <= 0.16f)
            val mutedWindowStart = 165 * block.size
            val mutedWindowEnd = 190 * block.size
            assertEquals("$preset muted window must be silent", 0f, SpectralAnalysis.rms(timeline, mutedWindowStart, mutedWindowEnd), 0f)
        }
    }

    @Test
    fun lowSpeedAndIdleGainsAreLiftedWhilePreservingMonotonicity() {
        val taper = HighSpeedTaperMode.GENTLE_PLATEAU
        val gIdle = AvasControlCurves.IDLE_SPEED_GAIN_FLOOR
        val g0 = AvasControlCurves.computeSpeedGain(0f, taper)
        val g2 = AvasControlCurves.computeSpeedGain(2f, taper)
        val g5 = AvasControlCurves.computeSpeedGain(5f, taper)
        val g10 = AvasControlCurves.computeSpeedGain(10f, taper)
        val g25 = AvasControlCurves.computeSpeedGain(25f, taper)

        assertTrue("Idle floor $gIdle outside [0.38, 0.42]", gIdle in 0.38f..0.42f)
        assertTrue("Expected monotonic low-speed gain: $gIdle <= $g0 < $g2 < $g5 < $g10 < $g25", gIdle <= g0 && g0 < g2 && g2 < g5 && g5 < g10 && g10 < g25)
        assertEquals(1.0f, g25, 1e-6f)
    }

    private fun renderSteady(
        preset: ExhaustPreset,
        speedKmh: Float,
        outputBoostEnabled: Boolean,
    ): FloatArray {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val engine = ExhaustSynthEngine(
            SynthConfig(
                sampleRateHz = sr,
                preset = preset,
                volumeMode = VolumeMode.DAY,
                userVolume = 0.8f,
                highSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
                outputBoostEnabled = outputBoostEnabled,
            ),
        )
        engine.updateControl(
            SynthControlSnapshot(
                speedKmh = speedKmh,
                throttleLoad = 0.30f,
                preset = preset,
                volumeMode = VolumeMode.DAY,
                userVolume = 0.8f,
                highSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
                isExhaustMotionAudible = true,
                masterOutputEnabled = true,
                outputBoostEnabled = outputBoostEnabled,
            ),
        )
        val total = (1.5 * sr).toInt()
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

    private fun meanAbs(samples: FloatArray, start: Int, end: Int): Double {
        val len = end - start
        if (len <= 1) return 0.0
        var weightedSum = 0.0
        var weightTotal = 0.0
        val denom = (len - 1).toDouble()
        for (i in 0 until len) {
            val w = 0.5 * (1.0 - kotlin.math.cos(2.0 * kotlin.math.PI * i.toDouble() / denom))
            weightedSum += samples[start + i].toDouble() * w
            weightTotal += w
        }
        return abs(weightedSum / weightTotal)
    }
}
