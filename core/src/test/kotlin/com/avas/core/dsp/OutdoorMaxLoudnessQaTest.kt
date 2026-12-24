package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import com.avas.core.telemetry.VolumeMode
import com.avas.core.wav.SampleScenario
import com.avas.core.wav.WavWriter
import com.sun.management.ThreadMXBean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.management.ManagementFactory
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class OutdoorMaxLoudnessQaTest {

    @Test
    fun fullMatrixSevenPresetsSpeedsBoostsAndProfilesMeetsLoudnessAndSafetyInvariants() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val boosts = floatArrayOf(1.0f, 2.0f, 5.0f)
        val speeds = floatArrayOf(0f, 10f, 60f)
        val profiles = listOf(
            null to false,
            SpeakerProfile.COMPACT_EXTERNAL to true,
            SpeakerProfile.CAR_AUDIO to true,
            SpeakerProfile.HEADPHONES_HELMET to true,
        )

        val failures = mutableListOf<String>()
        for ((profileOpt, profileEnabled) in profiles) {
            val profile = profileOpt ?: SpeakerProfile.CAR_AUDIO
            val profileLabel = if (profileEnabled) profile.name else "LEGACY_RAW"
            for (preset in ExhaustPreset.entries) {
                for (speed in speeds) {
                    val isIdle = speed == 0f
                    for (boost in boosts) {
                        val off = renderSteadyStereo(
                            preset = preset,
                            speedKmh = speed,
                            boostMultiplier = boost,
                            speakerProfileEnabled = profileEnabled,
                            speakerProfile = profile,
                            outdoorMaxLoudness = false,
                            idleEnabled = isIdle,
                        )
                        val on = renderSteadyStereo(
                            preset = preset,
                            speedKmh = speed,
                            boostMultiplier = boost,
                            speakerProfileEnabled = profileEnabled,
                            speakerProfile = profile,
                            outdoorMaxLoudness = true,
                            idleEnabled = isIdle,
                        )

                        for ((tag, res) in listOf("OFF" to off, "ON" to on)) {
                            val id = "$profileLabel/$preset/${speed.toInt()}kmh/${boost}x/$tag"
                            if (res.nonFiniteCount != 0) failures.add("$id NaN/Inf=${res.nonFiniteCount}")
                            if (res.hardClipCount != 0) failures.add("$id hardClips=${res.hardClipCount}")
                            if (res.peak >= PeakLimiter.CEILING_STRICT) failures.add("$id peak=${res.peak} >= ${PeakLimiter.CEILING_STRICT}")
                            if (tag == "ON" && res.dc >= 1e-3) {
                                failures.add("$id dc=${res.dc} >= 1e-3")
                            }
                        }

                        val offDb = toDbfs(off.rms)
                        val onDb = toDbfs(on.rms)
                        val deltaDb = onDb - offDb

                        if (speed == 60f && (boost == 2.0f || boost == 5.0f)) {
                            println(
                                String.format(
                                    Locale.US,
                                    "OUTDOOR_MATRIX %-17s %-17s %2.0fkmh %1.0fx OFF=%6.2fdBFS ON=%6.2fdBFS delta=%+5.2fdB peakOn=%.4f clips=%d dc=%.2e",
                                    profileLabel,
                                    preset.name,
                                    speed,
                                    boost,
                                    offDb,
                                    onDb,
                                    deltaDb,
                                    on.peak,
                                    on.hardClipCount,
                                    on.dc,
                                ),
                            )
                        }

                        val isHelmet = profileEnabled && profile == SpeakerProfile.HEADPHONES_HELMET
                        if (isHelmet) {
                            if (abs(deltaDb) >= 1e-4) {
                                failures.add("$profileLabel $preset ${speed}kmh ${boost}x helmet diff=${abs(deltaDb)}")
                            }
                        } else {
                            if (speed == 60f && boost == 2.0f) {
                                if (onDb < -10.0) failures.add("$profileLabel $preset 2x 60kmh ON rms=${onDb}dBFS < -10.0")
                                if (deltaDb <= 0.8) failures.add("$profileLabel $preset 2x 60kmh ON delta=${deltaDb}dB <= 0.8")
                            }
                            if (speed == 60f && boost == 5.0f) {
                                if (onDb < -8.0) failures.add("$profileLabel $preset 5x 60kmh ON rms=${onDb}dBFS < -8.0")
                                if (deltaDb <= 0.5) failures.add("$profileLabel $preset 5x 60kmh ON delta=${deltaDb}dB <= 0.5")
                            }
                            if (speed <= 10f && boost >= 2.0f) {
                                if (deltaDb < 1.0) failures.add("$profileLabel $preset ${speed}kmh ${boost}x low-speed ON delta=${deltaDb}dB < 1.0")
                            }
                        }
                    }
                }
            }
        }
        assertTrue("Matrix failures (${failures.size}):\n" + failures.joinToString("\n"), failures.isEmpty())
        assertTrue(sr == 48_000)
    }

    @Test
    fun lowSpeedFloorAndHighSpeedTaperReliefHoldInOutdoorMode() {
        assertTrue(AvasControlCurves.OUTDOOR_IDLE_SPEED_GAIN_FLOOR >= 0.78f)
        for (speed in floatArrayOf(0f, 1f, 2f, 5f, 10f, 20f, 25f)) {
            val outdoor = AvasControlCurves.computeSpeedGain(speed, HighSpeedTaperMode.STANDARD_TAPER, outdoorMaxLoudness = true)
            val normal = AvasControlCurves.computeSpeedGain(speed, HighSpeedTaperMode.STANDARD_TAPER, outdoorMaxLoudness = false)
            assertTrue("speed=$speed outdoor=$outdoor must be >= 0.78", outdoor >= 0.78f)
            assertTrue("speed=$speed outdoor=$outdoor must be >= normal=$normal", outdoor >= normal)
        }
        val outdoorGentle80 = AvasControlCurves.computeSpeedGain(80f, HighSpeedTaperMode.GENTLE_PLATEAU, outdoorMaxLoudness = true)
        val outdoorStd80 = AvasControlCurves.computeSpeedGain(80f, HighSpeedTaperMode.STANDARD_TAPER, outdoorMaxLoudness = true)
        val normalStd80 = AvasControlCurves.computeSpeedGain(80f, HighSpeedTaperMode.STANDARD_TAPER, outdoorMaxLoudness = false)
        assertTrue("80kmh gentle outdoor=$outdoorGentle80 must be >= 0.96", outdoorGentle80 >= 0.96f)
        assertTrue("80kmh standard outdoor=$outdoorStd80 must be >= 0.92", outdoorStd80 >= 0.92f)
        assertTrue("80kmh standard outdoor=$outdoorStd80 must exceed normal=$normalStd80", outdoorStd80 > normalStd80 + 0.30f)
    }

    @Test
    fun presenceEqBoosts800HzTo3500HzAndCutsSubBassUnder95Hz() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        fun measureToneDb(hz: Double, outdoor: Boolean, preset: ExhaustPreset): Double {
            val eq = SpeakerProfileProcessor(sr)
            var sumSq = 0.0
            val warmup = sr / 2
            val measure = sr / 2
            for (i in 0 until warmup + measure) {
                val x = (0.25 * sin(2.0 * PI * hz * i / sr)).toFloat()
                val y = eq.processOutputEq(x, true, SpeakerProfile.COMPACT_EXTERNAL, preset, outdoor)
                if (i >= warmup) sumSq += y.toDouble() * y.toDouble()
            }
            val rmsOut = sqrt(sumSq / measure)
            val rmsIn = 0.25 / sqrt(2.0)
            return 20.0 * log10(rmsOut / rmsIn)
        }

        val sub50 = measureToneDb(50.0, outdoor = true, ExhaustPreset.SF_EV_TURBINE)
        val mid1200 = measureToneDb(1200.0, outdoor = true, ExhaustPreset.SF_STEALTH_GLIDE)
        val hi2400 = measureToneDb(2400.0, outdoor = true, ExhaustPreset.SF_ORBITAL_WARP)
        val offGlide550 = measureToneDb(550.0, outdoor = false, ExhaustPreset.SF_STEALTH_GLIDE)
        val onGlide550 = measureToneDb(550.0, outdoor = true, ExhaustPreset.SF_STEALTH_GLIDE)

        assertTrue("50 Hz sub-bass must be attenuated: $sub50 dB", sub50 <= -10.0)
        assertTrue("1200 Hz presence must boost >= +2.5 dB: $mid1200 dB", mid1200 >= 2.5)
        assertTrue("2400 Hz presence must boost >= +2.5 dB: $hi2400 dB", hi2400 >= 2.5)
        assertTrue("Outdoor glide must drop legacy 550 Hz cut: on=$onGlide550 vs off=$offGlide550", onGlide550 > offGlide550 + 2.5)
    }

    @Test
    fun headphonesHelmetAutoRestrictsOutdoorModeBitForBit() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val a = ExhaustSynthEngine(SynthConfig(sampleRateHz = sr, speakerProfileEnabled = true, speakerProfile = SpeakerProfile.HEADPHONES_HELMET))
        val b = ExhaustSynthEngine(SynthConfig(sampleRateHz = sr, speakerProfileEnabled = true, speakerProfile = SpeakerProfile.HEADPHONES_HELMET, outdoorMaxLoudnessEnabled = true))
        val base = SynthControlSnapshot(
            speedKmh = 60f,
            throttleLoad = 0.8f,
            preset = ExhaustPreset.SF_EV_TURBINE,
            userVolume = 1.0f,
            isExhaustMotionAudible = true,
            masterOutputEnabled = true,
            outputBoostMultiplier = 5.0f,
            speakerProfileEnabled = true,
            speakerProfile = SpeakerProfile.HEADPHONES_HELMET,
        )
        a.updateControl(base.copy(outdoorMaxLoudnessEnabled = false))
        b.updateControl(base.copy(outdoorMaxLoudnessEnabled = true))
        val bufA = FloatArray(960)
        val bufB = FloatArray(960)
        repeat(60) {
            a.renderBlockStereoFloat(bufA, 480)
            b.renderBlockStereoFloat(bufB, 480)
            for (i in bufA.indices) {
                assertEquals("Sample mismatch at $i", bufA[i], bufB[i], 0f)
            }
        }
    }

    @Test
    fun liveOutdoorToggleAndProfileTransitionsProduceNoClicksOrNans() {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val block = FloatArray(960)
        for (preset in ExhaustPreset.entries) {
            val engine = ExhaustSynthEngine(
                SynthConfig(
                    sampleRateHz = sr,
                    preset = preset,
                    userVolume = 1.0f,
                    outputBoostMultiplier = 5.0f,
                    speakerProfileEnabled = true,
                    speakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
                ),
            )
            val base = SynthControlSnapshot(
                speedKmh = 60f,
                throttleLoad = 0.85f,
                preset = preset,
                userVolume = 1.0f,
                isExhaustMotionAudible = true,
                masterOutputEnabled = true,
                outputBoostMultiplier = 5.0f,
                speakerProfileEnabled = true,
                speakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
            )
            val phases = listOf(
                base.copy(outdoorMaxLoudnessEnabled = false),
                base.copy(outdoorMaxLoudnessEnabled = true),
                base.copy(outdoorMaxLoudnessEnabled = true, speakerProfile = SpeakerProfile.HEADPHONES_HELMET),
                base.copy(outdoorMaxLoudnessEnabled = true, speakerProfile = SpeakerProfile.CAR_AUDIO),
                base.copy(outdoorMaxLoudnessEnabled = false, speakerProfile = SpeakerProfile.COMPACT_EXTERNAL),
            )
            var prevL = 0f
            var prevR = 0f
            var maxDelta = 0f
            for (phase in phases) {
                engine.updateControl(phase)
                repeat(25) {
                    engine.renderBlockStereoFloat(block, 480)
                    assertTrue("$preset non-finite on live transition", SpectralAnalysis.hasAllFinite(block))
                    for (i in 0 until 480) {
                        val l = block[2 * i]
                        val r = block[2 * i + 1]
                        assertTrue("$preset peak >= ${PeakLimiter.CEILING_STRICT}", abs(l) < PeakLimiter.CEILING_STRICT && abs(r) < PeakLimiter.CEILING_STRICT)
                        maxDelta = maxOf(maxDelta, abs(l - prevL), abs(r - prevR))
                        prevL = l
                        prevR = r
                    }
                }
            }
            assertTrue("$preset transition slew click maxDelta=$maxDelta > 0.16", maxDelta <= 0.16f)
        }
    }

    @Test
    fun warmedRenderersAllocateZeroBytesWithOutdoorModeAndLiveToggles() {
        val bean = ManagementFactory.getThreadMXBean() as ThreadMXBean
        assertTrue(bean.isThreadAllocatedMemorySupported)
        if (!bean.isThreadAllocatedMemoryEnabled) bean.isThreadAllocatedMemoryEnabled = true

        val engine = ExhaustSynthEngine(
            SynthConfig(
                speakerProfileEnabled = true,
                speakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
                outdoorMaxLoudnessEnabled = true,
            ),
        )
        val controls = Array(14) { i ->
            SynthControlSnapshot(
                speedKmh = if (i % 2 == 0) 60f else 15f,
                throttleLoad = 0.8f,
                preset = ExhaustPreset.entries[i % ExhaustPreset.entries.size],
                userVolume = 1.0f,
                isExhaustMotionAudible = true,
                masterOutputEnabled = true,
                outputBoostMultiplier = if (i % 3 == 0) 5.0f else 2.0f,
                speakerProfileEnabled = true,
                speakerProfile = SpeakerProfile.entries[i % SpeakerProfile.entries.size],
                outdoorMaxLoudnessEnabled = i % 2 == 0,
            )
        }
        val monoPcm = ShortArray(480)
        val monoFloat = FloatArray(480)
        val stereoPcm = ShortArray(960)
        val stereoFloat = FloatArray(960)

        fun renderCycle() {
            for (c in controls) {
                engine.updateControl(c)
                engine.renderBlock(monoPcm, 480)
                engine.renderBlockFloat(monoFloat, 480)
                engine.renderBlockStereo(stereoPcm, 480)
                engine.renderBlockStereoFloat(stereoFloat, 480)
            }
        }

        repeat(4) { renderCycle() }
        val before = bean.currentThreadAllocatedBytes
        renderCycle()
        val allocated = bean.currentThreadAllocatedBytes - before
        println("OUTDOOR_ZERO_ALLOC bytes=$allocated")
        assertEquals("Warm outdoor render path must allocate 0 bytes", 0L, allocated)
    }

    @Test
    fun exportComparisonWavsWhenRequestedByEnv() {
        val dirPath = System.getenv("EV_OUTDOOR_WAV_DIR")?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val outDir = File(dirPath)
        outDir.mkdirs()
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val totalFrames = sr * 8
        val targets = listOf(
            ExhaustPreset.SF_EV_TURBINE to "sf_ev_turbine",
            ExhaustPreset.SF_HYPER_ION to "sf_hyper_ion",
            ExhaustPreset.SF_HEAVY_GLIDER to "sf_heavy_glider",
        )
        val stereoBlock = ShortArray(960)
        for ((preset, slug) in targets) {
            for (outdoor in listOf(false, true)) {
                val engine = ExhaustSynthEngine(
                    SynthConfig(
                        sampleRateHz = sr,
                        preset = preset,
                        volumeMode = VolumeMode.DAY,
                        userVolume = 1.0f,
                        highSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
                        outputBoostMultiplier = 2.0f,
                        virtualShiftEnabled = true,
                        chassisResonanceEnabled = true,
                        speakerProfileEnabled = true,
                        speakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
                        outdoorMaxLoudnessEnabled = outdoor,
                    ),
                )
                val outSamples = ShortArray(totalFrames * 2)
                var offset = 0
                val blocks = totalFrames / 480
                for (b in 0 until blocks) {
                    val sec = b * 0.01f
                    val speed = when {
                        sec < 1.5f -> 0f
                        sec < 3.5f -> 15f * ((sec - 1.5f) / 2.0f)
                        sec < 6.0f -> 15f + 45f * ((sec - 3.5f) / 2.5f)
                        else -> 60f
                    }
                    val load = if (sec < 1.5f) 0f else if (sec < 6.0f) 0.85f else 0.55f
                    engine.updateControl(
                        SynthControlSnapshot(
                            speedKmh = speed,
                            throttleLoad = load,
                            preset = preset,
                            volumeMode = VolumeMode.DAY,
                            userVolume = 1.0f,
                            highSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
                            isExhaustMotionAudible = speed > 0.5f,
                            masterOutputEnabled = true,
                            idleEngineSoundEnabled = true,
                            outputBoostMultiplier = 2.0f,
                            virtualShiftEnabled = true,
                            chassisResonanceEnabled = true,
                            speakerProfileEnabled = true,
                            speakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
                            outdoorMaxLoudnessEnabled = outdoor,
                        ),
                    )
                    engine.renderBlockStereo(stereoBlock, 480)
                    System.arraycopy(stereoBlock, 0, outSamples, offset, stereoBlock.size)
                    offset += stereoBlock.size
                }
                val modeTag = if (outdoor) "outdoor_on" else "outdoor_off"
                val file = File(outDir, "${slug}_${modeTag}_compact_2x_48k_stereo.wav")
                WavWriter.writeStereoPcm16(file, sr, outSamples)
                assertTrue(file.isFile && file.length() > WavWriter.HEADER_BYTES)
            }
        }
    }

    private data class SteadyMetrics(
        val rms: Double,
        val peak: Float,
        val dc: Double,
        val hardClipCount: Int,
        val nonFiniteCount: Int,
    )

    private fun renderSteadyStereo(
        preset: ExhaustPreset,
        speedKmh: Float,
        boostMultiplier: Float,
        speakerProfileEnabled: Boolean,
        speakerProfile: SpeakerProfile,
        outdoorMaxLoudness: Boolean,
        idleEnabled: Boolean,
    ): SteadyMetrics {
        val sr = SampleScenario.SAMPLE_RATE_HZ
        val engine = ExhaustSynthEngine(
            SynthConfig(
                sampleRateHz = sr,
                preset = preset,
                volumeMode = VolumeMode.DAY,
                userVolume = 1.0f,
                highSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
                outputBoostMultiplier = boostMultiplier,
                speakerProfileEnabled = speakerProfileEnabled,
                speakerProfile = speakerProfile,
                outdoorMaxLoudnessEnabled = outdoorMaxLoudness,
            ),
        )
        engine.updateControl(
            SynthControlSnapshot(
                speedKmh = speedKmh,
                throttleLoad = if (idleEnabled) 0f else 0.7f,
                preset = preset,
                volumeMode = VolumeMode.DAY,
                userVolume = 1.0f,
                highSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
                isExhaustMotionAudible = !idleEnabled,
                masterOutputEnabled = true,
                idleEngineSoundEnabled = idleEnabled,
                outputBoostMultiplier = boostMultiplier,
                speakerProfileEnabled = speakerProfileEnabled,
                speakerProfile = speakerProfile,
                outdoorMaxLoudnessEnabled = outdoorMaxLoudness,
            ),
        )
        val block = FloatArray(960)
        val warmupBlocks = 50
        val measureBlocks = 150
        val totalSamples = measureBlocks * 480
        var sumSq = 0.0
        var sumHannL = 0.0
        var sumHannR = 0.0
        var sumHannW = 0.0
        var peak = 0f
        var hardClips = 0
        var nonFinite = 0
        var count = 0

        repeat(warmupBlocks + measureBlocks) { b ->
            engine.renderBlockStereoFloat(block, 480)
            if (b >= warmupBlocks) {
                for (i in 0 until 480) {
                    val l = block[2 * i]
                    val r = block[2 * i + 1]
                    if (!l.isFinite() || !r.isFinite()) {
                        nonFinite++
                    } else {
                        val aL = abs(l)
                        val aR = abs(r)
                        if (aL > peak) peak = aL
                        if (aR > peak) peak = aR
                        val pcmL = AvasControlCurves.floatToPcm16(l)
                        val pcmR = AvasControlCurves.floatToPcm16(r)
                        if (pcmL == Short.MAX_VALUE || pcmL == Short.MIN_VALUE || pcmR == Short.MAX_VALUE || pcmR == Short.MIN_VALUE) {
                            hardClips++
                        }
                        sumSq += 0.5 * (l.toDouble() * l.toDouble() + r.toDouble() * r.toDouble())
                        val w = 0.5 * (1.0 - cos(2.0 * PI * count / totalSamples))
                        sumHannL += w * l.toDouble()
                        sumHannR += w * r.toDouble()
                        sumHannW += w
                        count++
                    }
                }
            }
        }
        val rms = if (count > 0) sqrt(sumSq / count) else 0.0
        val dc = if (sumHannW > 0.0) maxOf(abs(sumHannL / sumHannW), abs(sumHannR / sumHannW)) else 0.0
        return SteadyMetrics(rms, peak, dc, hardClips, nonFinite)
    }

    private fun toDbfs(rms: Double): Double =
        if (rms > 1e-12) 20.0 * log10(rms) else -120.0
}
