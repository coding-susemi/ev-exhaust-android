package com.avas.core.wav

import com.avas.core.dsp.AvasControlCurves
import com.avas.core.dsp.ExhaustSynthEngine
import com.avas.core.dsp.PeakLimiter
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SpeakerProfile
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import com.avas.core.telemetry.VolumeMode
import java.io.File
import kotlin.math.abs

data class ScenarioRenderResult(
    val preset: ExhaustPreset,
    val pcmSamples: ShortArray,
    val floatSamples: FloatArray,
)

/**
 * Canonical 35-second 6-phase ride scenario shared by SampleWavCliMain and spectral verification tests.
 */
object SampleScenario {
    const val SAMPLE_RATE_HZ = 48_000
    const val DURATION_SEC = 35
    const val TOTAL_SAMPLES = SAMPLE_RATE_HZ * DURATION_SEC
    const val EXPECTED_WAV_BYTES = WavWriter.HEADER_BYTES + TOTAL_SAMPLES * WavWriter.BYTES_PER_SAMPLE
    const val BLOCK_FRAMES = 480

    fun fileNameFor(preset: ExhaustPreset): String =
        when (preset) {
            ExhaustPreset.SF_EV_TURBINE -> "sf_ev_turbine.wav"
            ExhaustPreset.SF_HYPER_ION -> "sf_hyper_ion.wav"
            ExhaustPreset.SF_CYBER_PULSE -> "sf_cyber_pulse.wav"
            ExhaustPreset.SF_ORBITAL_WARP -> "sf_orbital_warp.wav"
            ExhaustPreset.SF_MECHA_SERVO -> "sf_mecha_servo.wav"
            ExhaustPreset.SF_STEALTH_GLIDE -> "sf_stealth_glide.wav"
            ExhaustPreset.SF_HEAVY_GLIDER -> "sf_heavy_glider.wav"
        }

    fun renderPreset35s(preset: ExhaustPreset): ScenarioRenderResult {
        val config = SynthConfig(
            sampleRateHz = SAMPLE_RATE_HZ,
            blockSizeFrames = BLOCK_FRAMES,
            preset = preset,
            volumeMode = VolumeMode.DAY,
            userVolume = 0.8f,
            highSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
        )
        val engine = ExhaustSynthEngine(config)
        val pcmSamples = ShortArray(TOTAL_SAMPLES)
        val floatSamples = FloatArray(TOTAL_SAMPLES)
        val blockFloats = FloatArray(BLOCK_FRAMES)

        val totalBlocks = TOTAL_SAMPLES / BLOCK_FRAMES

        for (block in 0 until totalBlocks) {
            val timeSec = block * (BLOCK_FRAMES.toDouble() / SAMPLE_RATE_HZ.toDouble())
            val snapshot = snapshotAt(timeSec, preset)
            engine.updateControl(snapshot)

            engine.renderBlockFloat(blockFloats, BLOCK_FRAMES)
            val baseOffset = block * BLOCK_FRAMES
            for (i in 0 until BLOCK_FRAMES) {
                val sample = blockFloats[i]
                floatSamples[baseOffset + i] = sample
                val scaled = (sample.coerceIn(-1f, 1f) * 32767f).toInt().coerceIn(-32768, 32767)
                pcmSamples[baseOffset + i] = scaled.toShort()
            }
        }

        return ScenarioRenderResult(
            preset = preset,
            pcmSamples = pcmSamples,
            floatSamples = floatSamples,
        )
    }

    // Same low-speed run for all three modes. At a 20 km/h knee the 1→2 and 2→1
    // thresholds are 4.4 and 3.2 km/h; allow both dwell timers to expire naturally.
    fun renderShiftComparison(mode: ShiftFeelMode): ShortArray {
        val engine = ExhaustSynthEngine()
        val control = SynthControlSnapshot(
            peakSpeedKmh = 20, throttleLoad = 0.45f, masterOutputEnabled = true,
            virtualShiftEnabled = true, shiftFeelMode = mode, chassisResonanceEnabled = true,
            speakerProfileEnabled = true, speakerProfile = SpeakerProfile.COMPACT_EXTERNAL,
        )
        val pcm = ShortArray(3 * SAMPLE_RATE_HZ)
        val block = ShortArray(BLOCK_FRAMES)
        for (i in 0 until pcm.size / BLOCK_FRAMES) {
            val speed = when {
                i < 80 -> 4f
                i < 180 -> 5f
                i < 240 -> 3f
                else -> 0f
            }
            engine.updateControl(control.copy(speedKmh = speed, isExhaustMotionAudible = speed > 0f))
            engine.renderBlock(block, BLOCK_FRAMES)
            block.copyInto(pcm, i * BLOCK_FRAMES)
        }
        return pcm
    }

    private fun snapshotAt(timeSec: Double, preset: ExhaustPreset): SynthControlSnapshot {
        val speedKmh: Float
        val load: Float
        val overrun: Float
        val exhaustAudible: Boolean

        when {
            timeSec < 3.0 -> {
                speedKmh = 0f
                load = 0f
                overrun = 0f
                exhaustAudible = false
            }
            timeSec < 4.0 -> {
                val frac = ((timeSec - 3.0) / 1.0).toFloat()
                speedKmh = 5.0f * frac
                load = 0.45f
                overrun = 0f
                exhaustAudible = true
            }
            timeSec < 7.0 -> {
                speedKmh = 5.0f
                load = 0.20f
                overrun = 0f
                exhaustAudible = true
            }
            timeSec < 10.0 -> {
                val frac = ((timeSec - 7.0) / 3.0).toFloat()
                speedKmh = 5.0f + 10.0f * frac
                load = 0.65f
                overrun = 0f
                exhaustAudible = true
            }
            timeSec < 13.0 -> {
                speedKmh = 15.0f
                load = 0.30f
                overrun = 0f
                exhaustAudible = true
            }
            timeSec < 14.0 -> {
                val frac = ((timeSec - 13.0) / 1.0).toFloat()
                speedKmh = 15.0f + 10.0f * frac
                load = 0.75f
                overrun = 0f
                exhaustAudible = true
            }
            timeSec < 17.5 -> {
                speedKmh = 25.0f
                load = 0.40f
                overrun = 0f
                exhaustAudible = true
            }
            timeSec < 20.5 -> {
                val frac = ((timeSec - 17.5) / 3.0).toFloat()
                speedKmh = 25.0f * (1.0f - frac)
                load = 0f
                overrun = 0.65f
                exhaustAudible = true
            }
            timeSec < 25.0 -> {
                speedKmh = 0f
                load = 0f
                overrun = 0f
                exhaustAudible = false
            }
            timeSec < 27.0 -> {
                val frac = ((timeSec - 25.0) / 2.0).toFloat()
                speedKmh = 18.0f * frac
                load = 0.55f
                overrun = 0f
                exhaustAudible = true
            }
            timeSec < 30.0 -> {
                speedKmh = 18.0f
                load = 0.30f
                overrun = 0f
                exhaustAudible = true
            }
            timeSec < 32.5 -> {
                val frac = ((timeSec - 30.0) / 2.5).toFloat()
                speedKmh = 18.0f - 10.0f * frac
                load = 0f
                overrun = 0.30f
                exhaustAudible = true
            }
            else -> {
                speedKmh = 0f
                load = 0f
                overrun = 0f
                exhaustAudible = false
            }
        }

        return SynthControlSnapshot(
            speedKmh = speedKmh,
            throttleLoad = load,
            decelOverrun = overrun,
            preset = preset,
            volumeMode = VolumeMode.DAY,
            userVolume = 0.8f,
            highSpeedTaperMode = HighSpeedTaperMode.GENTLE_PLATEAU,
            isExhaustMotionAudible = exhaustAudible,
            masterOutputEnabled = true,
        )
    }
}

/**
 * CLI entrypoint invoked by Gradle `:core:renderSampleWavs`.
 */
object SampleWavCliMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val outDir = File(args.firstOrNull() ?: "dist/sample-wavs")
        outDir.mkdirs()

        for (preset in ExhaustPreset.entries) {
            val result = SampleScenario.renderPreset35s(preset)
            val file = File(outDir, SampleScenario.fileNameFor(preset))
            WavWriter.writeMonoPcm16(file, SampleScenario.SAMPLE_RATE_HZ, result.pcmSamples)
            println("Rendered ${file.name} (${file.length()} bytes)")
        }
        for (mode in ShiftFeelMode.entries) {
            val file = File(outDir, "shift/${mode.name.lowercase()}.wav")
            WavWriter.writeMonoPcm16(file, SampleScenario.SAMPLE_RATE_HZ, SampleScenario.renderShiftComparison(mode))
            println("Rendered shift/${file.name} (${file.length()} bytes)")
        }
    }
}

/** Six seconds at 10 ms per block. The CLI and JVM QA exercise exactly the same controls. */
internal object V2AuditScenario {
    const val BLOCKS = 600
    const val FRAMES = BLOCKS * SampleScenario.BLOCK_FRAMES
    private const val TAKEOFF = 110
    private const val LAUNCH = 125
    private const val STRESS = 365
    private const val REGEN = 405
    private const val IDLE = 525
    private const val STOP = 555
    private const val MUTE = 585

    data class Case(
        val preset: ExhaustPreset,
        val profile: SpeakerProfile,
        val boost: Float,
        val shift: Boolean,
        val ignition: Boolean,
        val takeoff: Boolean,
        val shiftFeelMode: ShiftFeelMode = ShiftFeelMode.SPORTY,
    ) {
        val representative: Boolean get() = shift && ignition && takeoff && boost == 5f
    }

    val cases = buildList {
        val flags = booleanArrayOf(false, true)
        for (preset in ExhaustPreset.entries)
            for (profile in SpeakerProfile.entries)
                for (boost in floatArrayOf(1f, 2f, 5f))
                    for (shift in flags)
                        for (ignition in flags)
                            for (takeoff in flags)
                                add(Case(preset, profile, boost, shift, ignition, takeoff))
    }

    private fun snapshotAt(c: Case, block: Int): SynthControlSnapshot {
        val speed = when (block) {
            in LAUNCH until STRESS -> 80f * (block - LAUNCH) / (STRESS - LAUNCH)
            in STRESS until REGEN -> 80f
            in REGEN until IDLE -> 80f * (IDLE - block) / (IDLE - REGEN)
            else -> 0f
        }
        return SynthControlSnapshot(
            preset = c.preset,
            speakerProfile = c.profile,
            speakerProfileEnabled = true,
            chassisResonanceEnabled = true,
            outputBoostMultiplier = c.boost,
            userVolume = 1f,
            highSpeedTaperMode = HighSpeedTaperMode.NONE,
            speedKmh = speed,
            throttleLoad = if (block in TAKEOFF until REGEN) 1f else 0f,
            decelOverrun = if (block in STRESS until IDLE) 1f else 0f,
            masterOutputEnabled = block < MUTE,
            isExhaustMotionAudible = block in LAUNCH until IDLE,
            // Let a normal stop release the engine path before testing the hard interlock.
            idleEngineSoundEnabled = block in IDLE until STOP,
            virtualShiftEnabled = c.shift,
            shiftFeelMode = c.shiftFeelMode,
            ignitionCeremonyEnabled = c.ignition,
            ignitionTriggerSeq = if (block > MUTE) 2L else 1L,
            isTakeoffActive = c.takeoff && block in TAKEOFF until LAUNCH,
            // At 80 km/h fire a second punch on the same frame as a manual downshift.
            // A held IMU flag would force first gear and suppress that shift.
            takeoffTriggerSeq = when {
                !c.takeoff || block < TAKEOFF -> 0L
                block < STRESS -> 1L
                block <= MUTE -> 2L
                else -> 3L
            },
            manualShiftSeq = if (block >= STRESS) 1L else 0L,
            manualShiftDelta = -1,
        )
    }

    data class Result(
        val case: Case,
        val maxPeak: Float,
        val maxDelta: Float,
        val maxAbsDc: Double,
        val maxMonoFolddownError: Float,
        val nanOrInfCount: Int,
        val clipCount: Int,
        val mutedNonZeroCount: Int,
        val gearsObserved: List<Int>,
        val stressGear: Int,
        val channelDifference: Float,
        val ignitionPeak: Float,
        val takeoffPeak: Float,
        val motionPeak: Float,
    ) {
        private val compact = case.profile == SpeakerProfile.COMPACT_EXTERNAL
        val stereoVerified = if (compact) channelDifference == 0f else channelDifference > 1e-5f
        val passed = maxPeak < PeakLimiter.CEILING_STRICT && maxPeak <= (if (compact) 0.858f else 0.958f) &&
            maxDelta <= 0.16f && maxAbsDc < 1e-3 && maxMonoFolddownError < 1e-5f &&
            nanOrInfCount == 0 && clipCount == 0 && mutedNonZeroCount == 0 && stereoVerified &&
            gearsObserved == (if (case.shift) listOf(1, 2, 3, 4) else listOf(1)) &&
            stressGear == (if (case.shift) 3 else 1) && motionPeak > 1e-3f &&
            (ignitionPeak > 1e-3f) == case.ignition && (takeoffPeak > 1e-3f) == case.takeoff
    }

    fun render(c: Case, pcm: ShortArray? = null): Result {
        val engine = ExhaustSynthEngine(SynthConfig(preset = c.preset, userVolume = 1f, outputBoostMultiplier = c.boost))
        val mid = FloatArray(SampleScenario.BLOCK_FRAMES)
        val stereo = FloatArray(mid.size * 2)
        val gears = linkedSetOf<Int>()
        var stressGear = 0
        var maxPeak = 0f
        var maxDelta = 0f
        var previousLeft = 0f
        var previousRight = 0f
        var sumLeft = 0.0
        var sumRight = 0.0
        var maxFoldError = 0f
        var channelDifference = 0f
        var nonFinite = 0
        var clips = 0
        var muteLeaks = 0
        var ignitionPeak = 0f
        var takeoffPeak = 0f
        var motionPeak = 0f
        for (block in 0 until BLOCKS) {
            engine.updateControl(snapshotAt(c, block))
            engine.renderBlockStereoFloat(stereo, mid.size, mid)
            gears.add(engine.currentGear)
            if (block == STRESS) stressGear = engine.currentGear
            var blockPeak = 0f
            for (i in mid.indices) {
                val l = stereo[2 * i]
                val r = stereo[2 * i + 1]
                if (!l.isFinite() || !r.isFinite() || !mid[i].isFinite()) {
                    if (!l.isFinite()) nonFinite++
                    if (!r.isFinite()) nonFinite++
                    if (!mid[i].isFinite()) nonFinite++
                    continue
                }
                blockPeak = maxOf(blockPeak, abs(l), abs(r))
                maxDelta = maxOf(maxDelta, abs(l - previousLeft), abs(r - previousRight))
                previousLeft = l
                previousRight = r
                sumLeft += l
                sumRight += r
                maxFoldError = maxOf(maxFoldError, abs(0.5f * (l + r) - mid[i]))
                channelDifference = maxOf(channelDifference, abs(l - r))
                val left = AvasControlCurves.floatToPcm16(l)
                val right = AvasControlCurves.floatToPcm16(r)
                if (abs(left.toInt()) >= Short.MAX_VALUE) clips++
                if (abs(right.toInt()) >= Short.MAX_VALUE) clips++
                if (pcm != null) {
                    val offset = block * stereo.size + 2 * i
                    pcm[offset] = left
                    pcm[offset + 1] = right
                }
                if (block >= MUTE && (l != 0f || r != 0f)) muteLeaks++
            }
            maxPeak = maxOf(maxPeak, blockPeak)
            when (block) {
                in 0 until TAKEOFF -> ignitionPeak = maxOf(ignitionPeak, blockPeak)
                in TAKEOFF until LAUNCH -> takeoffPeak = maxOf(takeoffPeak, blockPeak)
                in LAUNCH until IDLE -> motionPeak = maxOf(motionPeak, blockPeak)
            }
        }
        return Result(
            c, maxPeak, maxDelta, maxOf(abs(sumLeft), abs(sumRight)) / FRAMES, maxFoldError,
            nonFinite, clips, muteLeaks, gears.toList(), stressGear, channelDifference,
            ignitionPeak, takeoffPeak, motionPeak,
        )
    }
}

object V2AuditWavCliMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val outDir = File(args.single())
        val wavDir = File(outDir, "wavs")
        val results = V2AuditScenario.cases.map { case ->
            val pcm = if (case.representative) ShortArray(V2AuditScenario.FRAMES * 2) else null
            val result = V2AuditScenario.render(case, pcm)
            if (pcm != null) {
                val file = File(wavDir, "${case.preset}_${case.profile}_5x.wav".lowercase())
                WavWriter.writeStereoPcm16(file, SampleScenario.SAMPLE_RATE_HZ, pcm)
                println("Rendered ${file.name} (${file.length()} bytes)")
            }
            result
        }
        val report = File(outDir, "v2-wav-metrics.json")
        report.writeText(reportJson(results))
        val failures = results.filterNot { it.passed }
        println("V2 audit: ${results.size} cases, ${failures.size} failures. Report: $report")
        check(failures.isEmpty()) { "V2 safety check failed: ${failures.first()}" }
    }

    // Strings are fixed JSON keys or enum identifiers, never user-supplied paths or labels.
    internal fun reportJson(results: List<V2AuditScenario.Result>): String = """
        {
          "overallPass": ${results.all { it.passed }},
          "caseCount": ${results.size},
          "wavCount": ${results.count { it.case.representative }},
          "sampleRateHz": ${SampleScenario.SAMPLE_RATE_HZ},
          "framesPerCase": ${V2AuditScenario.FRAMES},
          "maxPeak": ${results.maxOf { it.maxPeak }},
          "maxDelta": ${results.maxOf { it.maxDelta }},
          "maxAbsDc": ${results.maxOf { it.maxAbsDc }},
          "maxMonoFolddownError": ${results.maxOf { it.maxMonoFolddownError }},
          "nanOrInfCount": ${results.sumOf { it.nanOrInfCount }},
          "clipCount": ${results.sumOf { it.clipCount }},
          "mutedNonZeroCount": ${results.sumOf { it.mutedNonZeroCount }},
          "gearsObserved": ${results.flatMap { it.gearsObserved }.toSortedSet()},
          "stereoVerified": ${results.all { it.stereoVerified }},
          "cases": [
            ${results.joinToString(",\n            ") { it.caseJson() }}
          ]
        }
    """.trimIndent()

    private fun V2AuditScenario.Result.caseJson(): String =
        """{"preset":"${case.preset}","speakerProfile":"${case.profile}","boost":${case.boost},""" +
            """"virtualShiftEnabled":${case.shift},"ignitionCeremonyEnabled":${case.ignition},"takeoff":${case.takeoff},""" +
            """"maxPeak":$maxPeak,"maxDelta":$maxDelta,"maxAbsDc":$maxAbsDc,"maxMonoFolddownError":$maxMonoFolddownError,""" +
            """"nanOrInfCount":$nanOrInfCount,"clipCount":$clipCount,"mutedNonZeroCount":$mutedNonZeroCount,""" +
            """"gearsObserved":$gearsObserved,"stressGear":$stressGear,"stereoVerified":$stereoVerified,""" +
            """"channelDifference":$channelDifference,"ignitionPeak":$ignitionPeak,"takeoffPeak":$takeoffPeak,""" +
            """"motionPeak":$motionPeak,"representative":${case.representative},"pass":$passed}"""
}
