package com.avas.core.dsp

import com.avas.core.telemetry.ShiftFeelMode
import com.avas.core.telemetry.SoundPeak
import com.avas.core.telemetry.SoundResponseCurve
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/** Sample-clocked four-speed transmission. All outputs describe the same rendered frame. */
class VirtualShiftEngine(sampleRateHz: Int = 48_000) {
    init {
        require(sampleRateHz > 0)
    }

    private val msPerFrame = 1000.0 / sampleRateHz
    private val upHold = frames(120)
    private val downHold = frames(180)
    private val lockout = frames(350)
    private val syncLength = frames(80)
    private val takeoffHold = frames(180)
    private val manualHold = frames(4000)
    private val noise = Xorshift32Noise()
    private val whoosh = BiquadFilter(sampleRateHz).apply { setBandPassZeroPeak(1420.0, 1.1) }
    private val airBand = BiquadFilter(sampleRateHz).apply { setBandPassZeroPeak(1420.0, 1.1) }

    var currentGear = 1
        private set
    var effectiveProgress = 0f
        private set
    var torqueCutGain = 1f
        private set
    var transientSample = 0f
        private set
    // A rev match competes with the uncut engine. Compensate at mixdown, not on the voice bus.
    private val impactGain: Float get() = if (direction < 0) 2.1f else 1.3f
    internal val mixedImpact: Float get() = transientSample * impactGain

    private var lastSpeed = 0f
    private var lastPeak = 0
    private var activeCurve = SoundResponseCurve.RESPONSIVE
    private var lastCurve = SoundResponseCurve.RESPONSIVE
    private var speedProgress = 0f
    private var ratioRecovery = 0f
    private var tuning = ShiftTuning.SPORTY
    private var held = 0
    private var locked = 0
    private var takeoffRemaining = 0
    private var manualRemaining = 0
    private var lastManualShiftSeq = 0L
    private var direction = 0
    private var elapsed = 0
    private var duration = 0
    private var blendLength = 0
    private var fromProgress = 0f
    private var fromCut = 1f
    private var fromTransient = 0f

    fun processSample(
        speedKmh: Float,
        peakSpeedKmh: Int = SoundPeak.DEFAULT_KMH,
        isTakeoffActive: Boolean = false,
        manualShiftSeq: Long = 0L,
        manualShiftDelta: Int = 0,
        shiftFeelMode: ShiftFeelMode = ShiftFeelMode.SPORTY,
        responseCurve: SoundResponseCurve = SoundResponseCurve.RESPONSIVE,
    ): Float {
        val speed = flushSubnormal(AvasControlCurves.sanitizeSpeed(speedKmh))
        val peak = if (peakSpeedKmh in SoundPeak.rangeKmh) peakSpeedKmh else SoundPeak.DEFAULT_KMH
        if (lastPeak == 0) {
            activeCurve = responseCurve
        } else if (responseCurve != activeCurve && elapsed >= duration) {
            activeCurve = responseCurve
            beginBlend(0, syncLength)
        }
        // Keep a pulse on one envelope even if the rider changes the setting mid-shift.
        if (tuning.mode != shiftFeelMode && elapsed >= duration) {
            tuning = when (shiftFeelMode) {
                ShiftFeelMode.SOFT -> ShiftTuning.SOFT
                ShiftFeelMode.SPORTY -> ShiftTuning.SPORTY
                ShiftFeelMode.HARD -> ShiftTuning.HARD
            }
            if (lastPeak != 0) beginBlend(0, syncLength)
        }
        val manual = if (manualShiftSeq > lastManualShiftSeq) {
            lastManualShiftSeq = manualShiftSeq
            manualShiftDelta.coerceIn(-1, 1)
        } else {
            0
        }
        when {
            isTakeoffActive || takeoffRemaining > 0 || speed <= 1.5f -> {
                takeoffRemaining = if (isTakeoffActive) takeoffHold else (takeoffRemaining - 1).coerceAtLeast(0)
                if (currentGear != 1) beginChange(1, syncLength, audible = false)
                held = 0
                locked = 0
                manualRemaining = 0
            }
            manual != 0 -> {
                val target = (currentGear + manual).coerceIn(1, 4)
                if (target != currentGear) beginChange(target, frames(if (manual > 0) tuning.blendMs else 36), audible = true)
                manualRemaining = manualHold - 1
                held = 0
            }
            // Allow one gear of driver discretion; crossing the next ratio ends the override.
            manualRemaining > 0 && abs(scheduledGear(speed, peak) - currentGear) <= 1 -> {
                manualRemaining--
                if (locked > 0) locked--
            }
            else -> {
                manualRemaining = 0
                advanceAutomatic(speed, peak)
            }
        }
        // Snapshots normally span a whole render block. Only redo the power curve on a change.
        if (speed != lastSpeed || peak != lastPeak || activeCurve != lastCurve) {
            lastSpeed = speed
            lastPeak = peak
            lastCurve = activeCurve
            val x = (speed / peak).coerceIn(0f, 1f)
            speedProgress = sfSpeedProgress(speed, peak, activeCurve)
            // Recover exactly three drops by the knee, independently of shift strength.
            ratioRecovery = smooth((x - 0.08f) / 0.14f) +
                smooth((x - 0.45f) / 0.25f) + smooth((x - 0.70f) / 0.30f)
        }
        val target = if (currentGear == 4 && speed >= peak) {
            speedProgress // Avoid rounding the exact knee and cap through the sum of offsets.
        } else {
            (speedProgress + tuning.drop * (ratioRecovery - (currentGear - 1))).coerceIn(0f, 1f)
        }
        renderChange(target)
        return effectiveProgress
    }

    private fun smooth(u: Float): Float {
        val t = u.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun frames(ms: Int): Int = (ms / msPerFrame).roundToInt().coerceAtLeast(1)

    // The dead bands deliberately keep the existing gear, including after a peak change.
    private fun scheduledGear(speed: Float, peak: Int): Int {
        var gear = currentGear
        while (gear < 4 && speed >= UP[gear - 1] * peak) gear++
        while (gear > 1 && speed <= DOWN[gear - 2] * peak) gear--
        return gear
    }

    private fun advanceAutomatic(speed: Float, peak: Int) {
        val target = scheduledGear(speed, peak)
        val peakChanged = lastPeak != 0 && peak != lastPeak
        // A telemetry step skipping a ratio is not a series of audible gear changes.
        val jumped = abs(speed - lastSpeed) >= 0.20f * peak && abs(target - currentGear) > 1
        if (peakChanged || jumped) {
            beginChange(target, syncLength, audible = false)
            return
        }
        if (locked > 0) {
            locked--
            return
        }
        // Signed dwell counts only consecutive samples on the same side of a threshold.
        held = when {
            target > currentGear -> held.coerceAtLeast(0) + 1
            target < currentGear -> held.coerceAtMost(0) - 1
            else -> 0
        }
        when {
            held >= upHold -> beginChange(currentGear + 1, frames(tuning.blendMs), audible = true)
            held <= -downHold -> beginChange(currentGear - 1, frames(36), audible = true)
        }
    }

    private fun beginChange(target: Int, blendFrames: Int, audible: Boolean) {
        beginBlend(if (audible) target - currentGear else 0, blendFrames)
        currentGear = target
        held = 0
        locked = if (audible) lockout else 0
    }

    private fun beginBlend(delta: Int, blendFrames: Int) {
        val previousImpact = mixedImpact
        direction = delta
        elapsed = 0
        duration = when {
            direction > 0 -> frames(maxOf(90, 8 + tuning.holdMs + 34))
            direction < 0 -> frames(110)
            else -> blendFrames
        }
        blendLength = blendFrames
        fromProgress = effectiveProgress
        fromCut = torqueCutGain
        fromTransient = previousImpact / impactGain
        whoosh.reset()
        airBand.reset()
    }

    private fun renderChange(target: Float) {
        if (elapsed >= duration) {
            effectiveProgress = flushSubnormal(target)
            torqueCutGain = 1f
            transientSample = 0f
            return
        }
        val ms = elapsed * msPerFrame
        val blend = smooth((elapsed + 1).toFloat() / blendLength)
        var progress = if (blend >= 1f) target else fromProgress + (target - fromProgress) * blend
        // A second manual tap or forced G1 can interrupt a pulse before it decays.
        val tail = 1f - smooth((ms / 5.0).toFloat())
        var pulse = fromTransient * tail
        var gain = 1f - (1f - fromCut) * tail
        if (direction > 0) {
            gain = minOf(gain, 1f - tuning.depth * pulseEnvelope(ms, 8, tuning.holdMs, 34))
            val punch = 0.13f * pulseEnvelope(ms, 4, 14, 72) * sweptSine(ms, 155, 92, 60)
            val crack = 0.08f * pulseEnvelope(ms, 3, 10, 45) *
                (sweptSine(ms, 360, 220, 42) - 0.28f * sweptSine(ms, 720, 440, 42))
            val air = 0.035f * pulseEnvelope(ms, 7, 13, 65) * airBand.process(whoosh.process(noise.nextFloat()))
            pulse += tuning.impact * (punch + crack + air)
        } else if (direction < 0) {
            progress += tuning.blip * pulseEnvelope(ms, 12, 30, 68)
            pulse += tuning.impact * 0.078f * pulseEnvelope(ms, 5, 35, 56) *
                (sweptSine(ms, 165, 300, 60) - 0.1f * sweptSine(ms, 495, 900, 60))
        }
        elapsed++
        effectiveProgress = flushSubnormal(progress.coerceIn(0f, 1f))
        torqueCutGain = gain
        transientSample = flushSubnormal(pulse)
    }

    internal fun bypass(manualShiftSeq: Long) {
        if (lastPeak != 0) reset()
        lastManualShiftSeq = manualShiftSeq
    }

    fun reset() {
        currentGear = 1
        effectiveProgress = 0f
        torqueCutGain = 1f
        transientSample = 0f
        lastSpeed = 0f
        lastPeak = 0
        activeCurve = SoundResponseCurve.RESPONSIVE
        lastCurve = SoundResponseCurve.RESPONSIVE
        speedProgress = 0f
        ratioRecovery = 0f
        tuning = ShiftTuning.SPORTY
        held = 0
        locked = 0
        takeoffRemaining = 0
        manualRemaining = 0
        lastManualShiftSeq = 0L
        direction = 0
        elapsed = 0
        duration = 0
        blendLength = 0
        fromProgress = 0f
        fromCut = 1f
        fromTransient = 0f
        whoosh.reset()
        airBand.reset()
        noise.reset()
    }

    private companion object {
        val UP = floatArrayOf(0.22f, 0.45f, 0.70f)
        val DOWN = floatArrayOf(0.16f, 0.37f, 0.61f)
    }
}

private enum class ShiftTuning(
    val mode: ShiftFeelMode,
    val depth: Float,
    val holdMs: Int,
    val blendMs: Int,
    val drop: Float,
    val blip: Float,
    val impact: Float,
) {
    SOFT(ShiftFeelMode.SOFT, 0.55f, 32, 32, 0.17f, 0.08f, 0.46f),
    SPORTY(ShiftFeelMode.SPORTY, 0.75f, 52, 24, 0.235f, 0.13f, 1f),
    HARD(ShiftFeelMode.HARD, 0.88f, 70, 18, 0.28f, 0.18f, 1.55f),
}

/** Shared raised-cosine attack/hold/release window for sample-clocked one-shots. */
internal fun pulseEnvelope(ms: Double, attack: Int, hold: Int, release: Int): Float = when {
    ms <= 0.0 || ms >= attack + hold + release -> 0f
    ms < attack -> AvasControlCurves.raisedCosine(ms / attack).toFloat()
    ms < attack + hold -> 1f
    else -> AvasControlCurves.raisedCosine((attack + hold + release - ms) / release).toFloat()
}

/** Integrated linear frequency ramp, continuing at the final frequency during the tail. */
internal fun sweptSine(ms: Double, startHz: Int, endHz: Int, sweepMs: Int): Float {
    val rampMs = minOf(ms, sweepMs.toDouble())
    val cycles = (rampMs * (startHz + 0.5 * (endHz - startHz) * rampMs / sweepMs) +
        endHz * (ms - rampMs)) * 0.001
    return flushSubnormal(sin(2.0 * PI * (cycles - floor(cycles))).toFloat())
}
