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
    fun allSevenPresetsMonotonicallyBoostAcross1xTo5xWithoutClippingOrDcOffset() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        for (preset in ExhaustPreset.entries) {
            val r1 = renderSteady(preset, speedKmh = 60f, boostMultiplier = 1.0f)
            val r2 = renderSteady(preset, speedKmh = 60f, boostMultiplier = 2.0f)
            val r3 = renderSteady(preset, speedKmh = 60f, boostMultiplier = 3.0f)
            val r5 = renderSteady(preset, speedKmh = 60f, boostMultiplier = 5.0f)
            val start = sr / 2
            val end = r1.size

            for ((label, buf) in listOf("1x" to r1, "2x" to r2, "3x" to r3, "5x" to r5)) {
                assertTrue("$preset $label contains NaN/Inf", SpectralAnalysis.hasAllFinite(buf))
                val peak = SpectralAnalysis.peakAbs(buf)
                val dc = meanAbs(buf, start, end)
                assertTrue("$preset $label peak=$peak > ${PeakLimiter.CEILING_STRICT}", peak <= PeakLimiter.CEILING_STRICT)
                assertTrue("$preset $label DC offset=$dc >= 1e-3", dc < 1e-3)
            }

            val rms1 = SpectralAnalysis.rms(r1, start, end)
            val rms2 = SpectralAnalysis.rms(r2, start, end)
            val rms3 = SpectralAnalysis.rms(r3, start, end)
            val rms5 = SpectralAnalysis.rms(r5, start, end)
            val baselineRms = baselineRms60.getValue(preset)

            val gain2VsBaselineDb = SpectralAnalysis.dbRatio(rms2.toDouble(), baselineRms.toDouble())
            val gain3Vs1Db = SpectralAnalysis.dbRatio(rms3.toDouble(), rms1.toDouble())
            val gain5Vs1Db = SpectralAnalysis.dbRatio(rms5.toDouble(), rms1.toDouble())
            val peak2 = SpectralAnalysis.peakAbs(r2)
            val peak5 = SpectralAnalysis.peakAbs(r5)

            println(
                "VERIFY_BOOST %-17s 1x=%.5f 2x=%.5f (+%.2fdB) 3x=%.5f (+%.2fdB) 5x=%.5f (+%.2fdB) peak2=%.4f peak5=%.4f"
                    .format(
                        preset.name,
                        rms1,
                        rms2,
                        gain2VsBaselineDb,
                        rms3,
                        gain3Vs1Db,
                        rms5,
                        gain5Vs1Db,
                        peak2,
                        peak5,
                    ),
            )

            assertTrue("$preset 2x gainVsBaselineDb=$gain2VsBaselineDb outside [5.0, 7.0] dB", gain2VsBaselineDb in 5.0..7.0)
            assertTrue(
                "$preset expected strict monotonic RMS 1x < 2x < 3x < 5x: $rms1, $rms2, $rms3, $rms5",
                rms1 < rms2 && rms2 < rms3 && rms3 < rms5,
            )
            assertTrue("$preset 5x peak=$peak5 >= ${PeakLimiter.CEILING_STRICT}", peak5 < PeakLimiter.CEILING_STRICT)
        }
    }

    @Test
    fun heavyGliderPreservesWarmLowEndCharacterAt5xBoost() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val start = sr / 2
        val end = (1.5 * sr).toInt()
        val heavy1x = renderSteady(ExhaustPreset.SF_HEAVY_GLIDER, speedKmh = 30f, boostMultiplier = 1.0f)
        val heavy5x = renderSteady(ExhaustPreset.SF_HEAVY_GLIDER, speedKmh = 30f, boostMultiplier = 5.0f)
        val turbine5x = renderSteady(ExhaustPreset.SF_EV_TURBINE, speedKmh = 30f, boostMultiplier = 5.0f)

        val specHeavy1 = SpectralAnalysis.averagedMagnitudeSpectrum(heavy1x, start, end)
        val specHeavy5 = SpectralAnalysis.averagedMagnitudeSpectrum(heavy5x, start, end)
        val specTurbine5 = SpectralAnalysis.averagedMagnitudeSpectrum(turbine5x, start, end)
        val centroidHeavy1 = SpectralAnalysis.spectralCentroidHz(specHeavy1, sr)
        val centroidHeavy5 = SpectralAnalysis.spectralCentroidHz(specHeavy5, sr)
        val centroidTurbine5 = SpectralAnalysis.spectralCentroidHz(specTurbine5, sr)

        assertTrue(
            "SF_HEAVY_GLIDER at 5x must stay darker than SF_EV_TURBINE: heavy5=$centroidHeavy5 vs turbine5=$centroidTurbine5",
            centroidHeavy5 < centroidTurbine5,
        )
        assertTrue(
            "SF_HEAVY_GLIDER centroid shift from 1x ($centroidHeavy1) to 5x ($centroidHeavy5) should stay warm (< 650 Hz)",
            centroidHeavy5 < 650.0,
        )
    }

    @Test
    fun fullVolumeExtremeLoadAndOverrunAt5xProduceZeroHardClipsAndZeroNonFinite() {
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
                    outputBoostMultiplier = 5.0f,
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
                    outputBoostMultiplier = 5.0f,
                ),
            )
            var peakFloat = 0f
            var hardClips = 0
            repeat(120) {
                engine.renderBlockFloat(floatBlock, floatBlock.size)
                assertTrue("$preset non-finite in extreme 5x float block", SpectralAnalysis.hasAllFinite(floatBlock))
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
            assertEquals("$preset 5x hard clip count must be 0", 0, hardClips)
            assertTrue("$preset 5x extreme peak=$peakFloat >= ${PeakLimiter.CEILING_STRICT}", peakFloat < PeakLimiter.CEILING_STRICT)
            assertTrue("$preset 5x extreme peak=$peakFloat > 0.99f", peakFloat <= 0.99f)
        }
    }

    @Test
    fun liveTransitionsAcrossIdleHighSpeedDayNightAnd1xTo5xBoostHaveNoClicksOrNans() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val block = FloatArray(480)
        for (preset in ExhaustPreset.entries) {
            val engine = ExhaustSynthEngine(SynthConfig(sampleRateHz = sr, preset = preset, outputBoostMultiplier = 2.0f))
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
                        outputBoostMultiplier = 2.0f,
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
                        outputBoostMultiplier = 3.0f,
                    )
                    b < 100 -> SynthControlSnapshot(
                        speedKmh = 70f,
                        throttleLoad = 0.85f,
                        preset = preset,
                        volumeMode = VolumeMode.DAY,
                        userVolume = 0.9f,
                        isExhaustMotionAudible = true,
                        masterOutputEnabled = true,
                        outputBoostMultiplier = 5.0f,
                    )
                    b < 130 -> SynthControlSnapshot(
                        speedKmh = 70f,
                        throttleLoad = 0.85f,
                        preset = preset,
                        volumeMode = VolumeMode.DAY,
                        userVolume = 0.9f,
                        isExhaustMotionAudible = true,
                        masterOutputEnabled = true,
                        outputBoostMultiplier = 1.0f,
                    )
                    b < 160 -> SynthControlSnapshot(
                        speedKmh = 40f,
                        throttleLoad = 0.45f,
                        preset = preset,
                        volumeMode = VolumeMode.NIGHT,
                        userVolume = 0.9f,
                        isExhaustMotionAudible = true,
                        masterOutputEnabled = true,
                        outputBoostMultiplier = 4.0f,
                    )
                    b < 190 -> SynthControlSnapshot(
                        speedKmh = 40f,
                        throttleLoad = 0.45f,
                        preset = preset,
                        volumeMode = VolumeMode.DAY,
                        userVolume = 0.9f,
                        isExhaustMotionAudible = true,
                        masterOutputEnabled = false,
                        outputBoostMultiplier = 5.0f,
                    )
                    else -> SynthControlSnapshot(
                        speedKmh = 0f,
                        preset = preset,
                        volumeMode = VolumeMode.DAY,
                        userVolume = 0.8f,
                        isExhaustMotionAudible = false,
                        masterOutputEnabled = true,
                        idleEngineSoundEnabled = true,
                        outputBoostMultiplier = Float.NaN,
                    )
                }
                engine.updateControl(snap)
                engine.renderBlockFloat(block, block.size)
                block.copyInto(timeline, b * block.size)
            }
            assertTrue("$preset transition contains NaN/Inf", SpectralAnalysis.hasAllFinite(timeline))
            val peak = SpectralAnalysis.peakAbs(timeline)
            assertTrue("$preset transition peak=$peak > ${PeakLimiter.CEILING_STRICT}", peak <= PeakLimiter.CEILING_STRICT)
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
        boostMultiplier: Float,
    ): FloatArray {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val engine = ExhaustSynthEngine(
            SynthConfig(
                sampleRateHz = sr,
                preset = preset,
                volumeMode = VolumeMode.DAY,
                userVolume = 0.8f,
                highSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
                outputBoostMultiplier = boostMultiplier,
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
                outputBoostMultiplier = boostMultiplier,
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
