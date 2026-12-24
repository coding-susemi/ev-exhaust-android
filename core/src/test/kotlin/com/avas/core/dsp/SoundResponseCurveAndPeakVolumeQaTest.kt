package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SoundResponseCurve
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.pow

class SoundResponseCurveAndPeakVolumeQaTest {

    @Test
    fun soundPeakRange20To100BoundariesStayFiniteMonotonicAndExactAtKneeAndCap() {
        for (curve in SoundResponseCurve.entries) {
            assertEquals(0.0, curve.apply(Double.NaN), 0.0)
            assertEquals(0.0, curve.apply(Double.NEGATIVE_INFINITY), 0.0)
            assertEquals(1.0, curve.apply(Double.POSITIVE_INFINITY), 0.0)
        }
        val peaks = listOf(20, 40, 60, 80, 100)
        val cap = SoundPeak.CAP_KMH.toFloat()
        for (peak in peaks) {
            assertTrue(peak in SoundPeak.rangeKmh)
            for (curve in SoundResponseCurve.entries) {
                assertEquals(0f, sfSpeedProgress(0f, peak, curve), 0f)
                assertEquals(0f, sfSpeedProgress(-5f, peak, curve), 0f)
                assertEquals(0f, sfSpeedProgress(Float.NaN, peak, curve), 0f)
                assertEquals(0f, sfSpeedProgress(Float.POSITIVE_INFINITY, peak, curve), 0f)
                assertEquals(0.95f, sfSpeedProgress(peak.toFloat(), peak, curve), 1e-6f)
                assertEquals(0.95f, sfSpeedProgress(peak - 0.001f, peak, curve), 1e-3f)
                assertEquals(0.95f, sfSpeedProgress(peak + 0.001f, peak, curve), 1e-3f)
                assertEquals(1f, sfSpeedProgress(cap, peak, curve), 0f)
                assertEquals(1f, sfSpeedProgress(120f, peak, curve), 0f)

                var prev = 0f
                for (speed in 0..120) {
                    val p = sfSpeedProgress(speed.toFloat(), peak, curve)
                    assertTrue("peak=$peak curve=$curve speed=$speed p=$p", p.isFinite() && p in prev..1f)
                    prev = p
                }
            }
        }
    }

    @Test
    fun responseCurvesPreserveLegacyResponsiveFormulaAndOrderGradualBelowBalancedBelowResponsive() {
        for (peak in listOf(40, 60, 80, 100)) {
            for (fraction in listOf(0.15f, 0.25f, 0.333333f, 0.50f, 0.70f, 0.85f)) {
                val speed = peak * fraction
                val gradual = sfSpeedProgress(speed, peak, SoundResponseCurve.GRADUAL)
                val balanced = sfSpeedProgress(speed, peak, SoundResponseCurve.BALANCED)
                val responsive = sfSpeedProgress(speed, peak, SoundResponseCurve.RESPONSIVE)
                val expectedLegacy = (0.95 * (1.0 - (1.0 - (speed / peak).toDouble()).pow(1.45))).toFloat()
                assertEquals("legacy parity peak=$peak speed=$speed", expectedLegacy, responsive, 1e-6f)
                assertTrue(
                    "expected GRADUAL($gradual) < BALANCED($balanced) < RESPONSIVE($responsive) at speed=$speed peak=$peak",
                    gradual < balanced && balanced < responsive,
                )
            }
        }

        val p20At60G = sfSpeedProgress(20f, 60, SoundResponseCurve.GRADUAL)
        val p20At60B = sfSpeedProgress(20f, 60, SoundResponseCurve.BALANCED)
        val p20At60R = sfSpeedProgress(20f, 60, SoundResponseCurve.RESPONSIVE)
        assertTrue(p20At60G < p20At60B && p20At60B < p20At60R)

        val p20At100G = sfSpeedProgress(20f, 100, SoundResponseCurve.GRADUAL)
        val p20At100B = sfSpeedProgress(20f, 100, SoundResponseCurve.BALANCED)
        val p20At100R = sfSpeedProgress(20f, 100, SoundResponseCurve.RESPONSIVE)
        assertTrue(p20At100G < p20At100B && p20At100B < p20At100R)
    }

    @Test
    fun virtualShiftEngineRespectsResponseCurvesAcross20To100AndBlendsMidRideCurveChange() {
        for (peak in listOf(20, 40, 60, 80, 100)) {
            val midSpeed = peak * 0.50f
            val settled = SoundResponseCurve.entries.associateWith { curve ->
                val shift = VirtualShiftEngine()
                repeat(48 * 600) { shift.processSample(midSpeed, peak, responseCurve = curve) }
                shift.effectiveProgress
            }
            assertTrue(
                "VirtualShift ordering peak=$peak: $settled",
                settled.getValue(SoundResponseCurve.GRADUAL) < settled.getValue(SoundResponseCurve.BALANCED) &&
                    settled.getValue(SoundResponseCurve.BALANCED) < settled.getValue(SoundResponseCurve.RESPONSIVE),
            )
            for (curve in SoundResponseCurve.entries) {
                val shift = VirtualShiftEngine()
                repeat(48 * 500) { shift.processSample(peak.toFloat(), peak, responseCurve = curve) }
                assertEquals(4, shift.currentGear)
                assertEquals(0.95f, shift.effectiveProgress, 1e-5f)
                assertEquals(1f, shift.processSample(SoundPeak.CAP_KMH.toFloat(), peak, responseCurve = curve), 0f)
            }
        }

        val live = VirtualShiftEngine()
        repeat(48 * 500) { live.processSample(35f, 100, responseCurve = SoundResponseCurve.RESPONSIVE) }
        var prev = live.effectiveProgress
        var maxStep = 0f
        repeat(48 * 120) {
            val cur = live.processSample(35f, 100, responseCurve = SoundResponseCurve.GRADUAL)
            assertTrue(cur.isFinite() && cur in 0f..1f)
            maxStep = maxOf(maxStep, abs(cur - prev))
            prev = cur
        }
        assertTrue("mid-ride curve switch must blend smoothly, maxStep=$maxStep", maxStep < 0.002f)
    }

    @Test
    fun volumeFollowsPeakSpeedFalsePreservesLegacy25KmhCurveInvariant() {
        for (outdoor in booleanArrayOf(false, true)) {
            for (taper in HighSpeedTaperMode.entries) {
                for (speed in floatArrayOf(0f, 1f, 2f, 5f, 10f, 15f, 25f, 40f, 60f, 80f, 100f, 120f)) {
                    val baseline = AvasControlCurves.computeSpeedGain(speed, taper, outdoorMaxLoudness = outdoor)
                    for (peak in listOf(20, 40, 60, 80, 100)) {
                        for (curve in SoundResponseCurve.entries) {
                            val actual = AvasControlCurves.computeSpeedGain(
                                speedKmh = speed,
                                taperMode = taper,
                                outdoorMaxLoudness = outdoor,
                                peakSpeedKmh = peak,
                                responseCurve = curve,
                                volumeFollowsPeakSpeed = false,
                            )
                            assertEquals(
                                "legacy invariance broken speed=$speed peak=$peak curve=$curve outdoor=$outdoor taper=$taper",
                                baseline,
                                actual,
                                0f,
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun volumeFollowsPeakSpeedTrueRisesAcrossZeroToPeakAndContinuouslyTapersAbovePeak() {
        for (outdoor in booleanArrayOf(false, true)) {
            val expectedFloor = if (outdoor) {
                AvasControlCurves.OUTDOOR_IDLE_SPEED_GAIN_FLOOR
            } else {
                AvasControlCurves.NORMAL_SPEED_GAIN_FLOOR
            }
            for (peak in listOf(40, 60, 100)) {
                for (taper in HighSpeedTaperMode.entries) {
                    for (curve in SoundResponseCurve.entries) {
                        val atZero = AvasControlCurves.computeSpeedGain(
                            0f, taper, outdoor, peak, curve, volumeFollowsPeakSpeed = true,
                        )
                        val atPeak = AvasControlCurves.computeSpeedGain(
                            peak.toFloat(), taper, outdoor, peak, curve, volumeFollowsPeakSpeed = true,
                        )
                        val justAbovePeak = AvasControlCurves.computeSpeedGain(
                            peak + 0.001f, taper, outdoor, peak, curve, volumeFollowsPeakSpeed = true,
                        )
                        assertEquals(expectedFloor, atZero, 1e-6f)
                        assertEquals(1.00f, atPeak, 1e-6f)
                        assertEquals(1.00f, justAbovePeak, 1e-3f)

                        var prev = expectedFloor
                        for (s in 1..peak) {
                            val g = AvasControlCurves.computeSpeedGain(
                                s.toFloat(), taper, outdoor, peak, curve, volumeFollowsPeakSpeed = true,
                            )
                            assertTrue(
                                "non-monotonic speed=$s peak=$peak curve=$curve g=$g prev=$prev",
                                g in prev..1.00001f && g > prev - 1e-6f,
                            )
                            prev = g
                        }
                        val atCap = AvasControlCurves.computeSpeedGain(
                            SoundPeak.CAP_KMH.toFloat(), taper, outdoor, peak, curve, volumeFollowsPeakSpeed = true,
                        )
                        when (taper) {
                            HighSpeedTaperMode.NONE -> assertEquals(1.00f, atCap, 1e-6f)
                            HighSpeedTaperMode.GENTLE_PLATEAU -> assertTrue(atCap < 1.00f && atCap >= 0.89f)
                            HighSpeedTaperMode.STANDARD_TAPER -> assertTrue(atCap < 1.00f && atCap >= 0.40f)
                        }
                    }

                    val mid = peak * 0.40f
                    val gGrad = AvasControlCurves.computeSpeedGain(mid, taper, outdoor, peak, SoundResponseCurve.GRADUAL, true)
                    val gBal = AvasControlCurves.computeSpeedGain(mid, taper, outdoor, peak, SoundResponseCurve.BALANCED, true)
                    val gResp = AvasControlCurves.computeSpeedGain(mid, taper, outdoor, peak, SoundResponseCurve.RESPONSIVE, true)
                    assertTrue("volume curve order peak=$peak: $gGrad < $gBal < $gResp", gGrad < gBal && gBal < gResp)
                }
            }
        }
    }

    @Test
    fun synthEngineLiveSwitchAcrossCurvesPeak100AndVolumeFollowsStaysClickFreeAndBounded() {
        val block = FloatArray(480)
        for (preset in ExhaustPreset.entries) {
            val engine = ExhaustSynthEngine(
                SynthConfig(
                    preset = preset,
                    userVolume = 1.0f,
                    outputBoostMultiplier = 5.0f,
                    virtualShiftEnabled = true,
                ),
            )
            val snapshots = listOf(
                SynthControlSnapshot(
                    speedKmh = 20f, peakSpeedKmh = 100, preset = preset, userVolume = 1f,
                    outputBoostMultiplier = 5f, isExhaustMotionAudible = true, masterOutputEnabled = true,
                    virtualShiftEnabled = true, soundResponseCurve = SoundResponseCurve.GRADUAL,
                    volumeFollowsPeakSpeed = true,
                ),
                SynthControlSnapshot(
                    speedKmh = 60f, peakSpeedKmh = 100, preset = preset, userVolume = 1f,
                    outputBoostMultiplier = 5f, isExhaustMotionAudible = true, masterOutputEnabled = true,
                    virtualShiftEnabled = true, soundResponseCurve = SoundResponseCurve.BALANCED,
                    volumeFollowsPeakSpeed = true, outdoorMaxLoudnessEnabled = true,
                ),
                SynthControlSnapshot(
                    speedKmh = 100f, peakSpeedKmh = 100, preset = preset, userVolume = 1f,
                    outputBoostMultiplier = 5f, isExhaustMotionAudible = true, masterOutputEnabled = true,
                    virtualShiftEnabled = true, soundResponseCurve = SoundResponseCurve.RESPONSIVE,
                    volumeFollowsPeakSpeed = true, outdoorMaxLoudnessEnabled = true,
                ),
                SynthControlSnapshot(
                    speedKmh = 45f, peakSpeedKmh = 100, preset = preset, userVolume = 1f,
                    outputBoostMultiplier = 5f, isExhaustMotionAudible = true, masterOutputEnabled = true,
                    virtualShiftEnabled = false, soundResponseCurve = SoundResponseCurve.RESPONSIVE,
                    volumeFollowsPeakSpeed = true,
                ),
                SynthControlSnapshot(
                    speedKmh = 45f, peakSpeedKmh = 100, preset = preset, userVolume = 1f,
                    outputBoostMultiplier = 5f, isExhaustMotionAudible = true, masterOutputEnabled = true,
                    virtualShiftEnabled = false, soundResponseCurve = SoundResponseCurve.GRADUAL,
                    volumeFollowsPeakSpeed = true,
                ),
                SynthControlSnapshot(
                    speedKmh = 120f, peakSpeedKmh = 40, preset = preset, userVolume = 1f,
                    outputBoostMultiplier = 5f, isExhaustMotionAudible = true, masterOutputEnabled = true,
                    virtualShiftEnabled = false, soundResponseCurve = SoundResponseCurve.GRADUAL,
                    volumeFollowsPeakSpeed = false, highSpeedTaperMode = HighSpeedTaperMode.STANDARD_TAPER,
                ),
            )
            val timeline = FloatArray(snapshots.size * 25 * block.size)
            var cursor = 0
            for (snap in snapshots) {
                engine.updateControl(snap)
                repeat(25) {
                    engine.renderBlockFloat(block, block.size)
                    block.copyInto(timeline, cursor)
                    cursor += block.size
                }
            }
            assertTrue("$preset non-finite sample", SpectralAnalysis.hasAllFinite(timeline))
            val peak = SpectralAnalysis.peakAbs(timeline)
            assertTrue("$preset peak=$peak > ${PeakLimiter.CEILING_STRICT}", peak <= PeakLimiter.CEILING_STRICT)
            val snapLen = 25 * block.size
            for (s in 1 until snapshots.size) {
                val boundary = s * snapLen
                var boundaryMax = 0f
                for (i in boundary until (boundary + 64).coerceAtMost(timeline.size)) {
                    val d = abs(timeline[i] - timeline[i - 1])
                    if (d > boundaryMax) boundaryMax = d
                }
                var steadyMax = 0f
                for (i in (boundary - 2400).coerceAtLeast(1) until boundary) {
                    val d = abs(timeline[i] - timeline[i - 1])
                    if (d > steadyMax) steadyMax = d
                }
                val limit = maxOf(steadyMax * 1.35f, 0.16f)
                assertTrue(
                    "$preset boundary click at snap=$s: boundaryMax=$boundaryMax steadyMax=$steadyMax limit=$limit",
                    boundaryMax <= limit,
                )
            }
        }

        for (preset in ExhaustPreset.entries) {
            val nominalEngine = ExhaustSynthEngine(
                SynthConfig(
                    preset = preset,
                    userVolume = 0.8f,
                    outputBoostMultiplier = 1.0f,
                    virtualShiftEnabled = false,
                ),
            )
            val nominalPhases = listOf(
                SynthControlSnapshot(
                    speedKmh = 45f, peakSpeedKmh = 100, preset = preset, userVolume = 0.8f,
                    outputBoostMultiplier = 1.0f, isExhaustMotionAudible = true, masterOutputEnabled = true,
                    virtualShiftEnabled = false, soundResponseCurve = SoundResponseCurve.RESPONSIVE,
                    volumeFollowsPeakSpeed = true,
                ),
                SynthControlSnapshot(
                    speedKmh = 45f, peakSpeedKmh = 100, preset = preset, userVolume = 0.8f,
                    outputBoostMultiplier = 1.0f, isExhaustMotionAudible = true, masterOutputEnabled = true,
                    virtualShiftEnabled = false, soundResponseCurve = SoundResponseCurve.GRADUAL,
                    volumeFollowsPeakSpeed = true,
                ),
                SynthControlSnapshot(
                    speedKmh = 45f, peakSpeedKmh = 100, preset = preset, userVolume = 0.8f,
                    outputBoostMultiplier = 1.0f, isExhaustMotionAudible = true, masterOutputEnabled = true,
                    virtualShiftEnabled = false, soundResponseCurve = SoundResponseCurve.BALANCED,
                    volumeFollowsPeakSpeed = false,
                ),
            )
            val nominalTimeline = FloatArray(nominalPhases.size * 20 * block.size)
            var nominalCursor = 0
            for (phase in nominalPhases) {
                nominalEngine.updateControl(phase)
                repeat(20) {
                    nominalEngine.renderBlockFloat(block, block.size)
                    block.copyInto(nominalTimeline, nominalCursor)
                    nominalCursor += block.size
                }
            }
            assertTrue("$preset nominal non-finite", SpectralAnalysis.hasAllFinite(nominalTimeline))
            val nominalPeak = SpectralAnalysis.peakAbs(nominalTimeline)
            assertTrue("$preset nominal peak=$nominalPeak", nominalPeak <= PeakLimiter.CEILING_STRICT)
            val nominalMaxDelta = SpectralAnalysis.maxSampleDelta(nominalTimeline)
            assertTrue("$preset nominal live curve switch maxDelta=$nominalMaxDelta > 0.16f", nominalMaxDelta <= 0.16f)
        }

        fun steadyRmsAndRpm(peak: Int, curve: SoundResponseCurve, followVol: Boolean): Pair<Float, Float> {
            val eng = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.SF_EV_TURBINE))
            eng.updateControl(
                SynthControlSnapshot(
                    speedKmh = 20f,
                    peakSpeedKmh = peak,
                    preset = ExhaustPreset.SF_EV_TURBINE,
                    isExhaustMotionAudible = true,
                    masterOutputEnabled = true,
                    soundResponseCurve = curve,
                    volumeFollowsPeakSpeed = followVol,
                ),
            )
            val audio = FloatArray(48_000)
            eng.renderBlockFloat(audio, audio.size)
            return SpectralAnalysis.rms(audio, 24_000, 48_000) to eng.currentRpm
        }

        val (rmsRelaxed, rpmRelaxed) = steadyRmsAndRpm(100, SoundResponseCurve.GRADUAL, true)
        val (rmsAggressive, rpmAggressive) = steadyRmsAndRpm(40, SoundResponseCurve.RESPONSIVE, false)
        assertTrue("20km/h peak100 gradual+followVol rms=$rmsRelaxed must be quieter than peak40 responsive rms=$rmsAggressive", rmsRelaxed < rmsAggressive * 0.80f)
        assertTrue("20km/h peak100 gradual rpm=$rpmRelaxed must be lower than peak40 responsive rpm=$rpmAggressive", rpmRelaxed < rpmAggressive - 500f)
    }
}
