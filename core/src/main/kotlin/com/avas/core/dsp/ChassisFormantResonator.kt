package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** Two fixed body modes followed by a smoothly gated, idle-only breathing envelope. */
class ChassisFormantResonator(sampleRateHz: Int = 48_000) {
    init {
        require(sampleRateHz > 0)
    }

    private val low = BiquadFilter(sampleRateHz).apply { setPeakingEq(164.0, 1.2, 1.5) }
    private val high = BiquadFilter(sampleRateHz).apply { setPeakingEq(342.0, 1.45, 1.0) }
    private val slowStep = 0.67 / sampleRateHz
    private val fastStep = 1.09 / sampleRateHz
    private val fadeLength = (0.120 * sampleRateHz).roundToInt().coerceAtLeast(1)
    private val recoveryLength = (0.002 * sampleRateHz).roundToInt().coerceAtLeast(1)
    private var slowPhase = 0.0
    private var fastPhase = 0.0
    private var idleFrames = 0
    private var trimmedFrames = 0
    private var lastInput = 0f
    private var dropoutLevel = 0f
    private var recovery = 0

    fun processSample(
        input: Float,
        preset: ExhaustPreset,
        idleActive: Boolean = false,
        speakerProfileEnabled: Boolean = false,
    ): Float {
        val x = recoverInput(input)
        val r = if (preset == ExhaustPreset.SF_HEAVY_GLIDER) 0.26f else 0.60f
        val body = 0.94f * ((1f - r) * x + r * high.process(low.process(x)))

        idleFrames = advanceFade(idleFrames, idleActive)
        trimmedFrames = advanceFade(trimmedFrames, idleActive && speakerProfileEnabled)
        val gain = if (idleFrames == 0) {
            1.0
        } else {
            val breath = 0.987 + 0.009 * sin(2.0 * PI * slowPhase) + 0.004 * sin(2.0 * PI * fastPhase)
            val wet = AvasControlCurves.raisedCosine(idleFrames.toDouble() / fadeLength)
            val trimmed = AvasControlCurves.raisedCosine(trimmedFrames.toDouble() / fadeLength)
            1.0 - wet + (wet - 0.20 * trimmed) * breath
        }
        slowPhase = wrapPhase(slowPhase + slowStep)
        fastPhase = wrapPhase(fastPhase + fastStep)
        return flushSubnormal(body * gain.toFloat())
    }

    private fun advanceFade(position: Int, enabled: Boolean): Int =
        if (enabled) (position + 1).coerceAtMost(fadeLength) else (position - 1).coerceAtLeast(0)

    // A dropout can end on the opposite half-cycle. Fade back to the live signal over 2 ms.
    private fun recoverInput(input: Float): Float {
        lastInput = when {
            !input.isFinite() -> {
                recovery = recoveryLength
                dropoutLevel = flushSubnormal(lastInput * 0.98f)
                dropoutLevel
            }
            recovery > 0 -> {
                recovery--
                val wet = AvasControlCurves.raisedCosine(recovery.toDouble() / recoveryLength).toFloat()
                flushSubnormal(input * (1f - wet) + dropoutLevel * wet)
            }
            else -> flushSubnormal(input)
        }
        return lastInput
    }

    fun reset() {
        low.reset()
        high.reset()
        slowPhase = 0.0
        fastPhase = 0.0
        idleFrames = 0
        trimmedFrames = 0
        lastInput = 0f
        dropoutLevel = 0f
        recovery = 0
    }
}
