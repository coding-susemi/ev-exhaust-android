package com.avas.core.wav

import com.avas.core.dsp.ExhaustSynthEngine
import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.HighSpeedTaperMode
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import com.avas.core.telemetry.VolumeMode
import java.io.File

data class ScenarioRenderResult(
    val preset: ExhaustPreset,
    val pcmSamples: ShortArray,
    val floatSamples: FloatArray,
    val acceptedChimeCount: Int,
    val firstChimeAccepted: Boolean,
    val duplicateChimeAccepted: Boolean,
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
    const val CHIME_FIRST_SEC = 23.20
    const val CHIME_DUPLICATE_SEC = 23.50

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
        val chimeFirstBlock = (CHIME_FIRST_SEC * 100.0).toInt()
        val chimeDuplicateBlock = (CHIME_DUPLICATE_SEC * 100.0).toInt()

        var firstChimeAccepted = false
        var duplicateChimeAccepted = false

        for (block in 0 until totalBlocks) {
            val timeSec = block * (BLOCK_FRAMES.toDouble() / SAMPLE_RATE_HZ.toDouble())
            val snapshot = snapshotAt(timeSec, preset)
            engine.updateControl(snapshot)

            if (block == chimeFirstBlock) {
                firstChimeAccepted = engine.triggerChime()
            } else if (block == chimeDuplicateBlock) {
                duplicateChimeAccepted = engine.triggerChime()
            }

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
            acceptedChimeCount = engine.acceptedChimeCount,
            firstChimeAccepted = firstChimeAccepted,
            duplicateChimeAccepted = duplicateChimeAccepted,
        )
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
    }
}
