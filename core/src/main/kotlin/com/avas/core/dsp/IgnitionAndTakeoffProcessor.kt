package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
import kotlin.math.roundToInt

/** Independent one-shots for the motion-gate bypass. The caller still applies master gain/gate. */
class IgnitionAndTakeoffProcessor(sampleRateHz: Int = 48_000) {
    init {
        require(sampleRateHz > 0)
    }

    private val msPerFrame = 1000.0 / sampleRateHz
    private val preemptLength = frames(15)
    private var lastIgnitionSeq = 0L
    private var ceremonyFrame = 0
    private var ceremonyLength = 0
    private var fadeRemaining = 0
    private var signature = SIGNATURES[0]
    private var previousCeremony = 0f
    private var restartTail = 0f
    private val punchLength = frames(150)
    private val refractoryLength = frames(600)
    private val rearmLength = frames(120)
    private var lastTakeoffSeq = 0L
    private var wasTakingOff = false
    private var inactiveFrames = rearmLength
    private var refractory = 0
    private var punchFrame = punchLength

    val isCeremonyActive: Boolean
        get() = ceremonyFrame < ceremonyLength

    val isTakeoffPunchActive: Boolean
        get() = punchFrame < punchLength

    /** [enabled] controls the ceremony only; the IMU punch has its own edge and safety timers. */
    fun processSample(
        preset: ExhaustPreset,
        enabled: Boolean,
        speedKmh: Float,
        throttleLoad: Float,
        isTakeoffActive: Boolean = false,
        ignitionTriggerSeq: Long = 0L,
        takeoffTriggerSeq: Long = 0L,
        takeoffEnabled: Boolean = true,
    ): Float {
        val ceremony = ignition(preset, enabled, speedKmh, throttleLoad, takeoffEnabled && isTakeoffActive, ignitionTriggerSeq)
        val newRequest = takeoffTriggerSeq > lastTakeoffSeq
        if (newRequest) lastTakeoffSeq = takeoffTriggerSeq
        val rising = isTakeoffActive && !wasTakingOff
        wasTakingOff = isTakeoffActive
        if (takeoffEnabled && (rising || newRequest) && refractory == 0 && inactiveFrames >= rearmLength) {
            punchFrame = 0
            refractory = refractoryLength
            inactiveFrames = 0
        }
        if (refractory > 0) refractory--
        if (isTakeoffActive) {
            inactiveFrames = 0
        } else if (inactiveFrames < rearmLength) {
            inactiveFrames++
        }
        if (!isTakeoffPunchActive) return ceremony
        val ms = punchFrame++ * msPerFrame
        val punch = 0.135f * pulseEnvelope(ms, 4, 12, 104) * sweptSine(ms, 166, 102, 86) +
            0.036f * pulseEnvelope(ms, 7, 18, 125) * sweptSine(ms, 430, 1340, 110)
        return flushSubnormal(ceremony + punch)
    }

    fun reset() {
        lastIgnitionSeq = 0L
        ceremonyFrame = 0
        ceremonyLength = 0
        fadeRemaining = 0
        signature = SIGNATURES[0]
        previousCeremony = 0f
        restartTail = 0f
        lastTakeoffSeq = 0L
        wasTakingOff = false
        inactiveFrames = rearmLength
        refractory = 0
        punchFrame = punchLength
    }

    private fun frames(ms: Int): Int = (ms / msPerFrame).roundToInt().coerceAtLeast(1)

    private fun ignition(
        preset: ExhaustPreset,
        enabled: Boolean,
        speedKmh: Float,
        throttleLoad: Float,
        isTakeoffActive: Boolean,
        seq: Long,
    ): Float {
        val safe = enabled && !isTakeoffActive && throttleLoad.isFinite() && throttleLoad < 0.08f &&
            speedKmh.isFinite()
        if (seq > lastIgnitionSeq) {
            // A blocked request is consumed, not deferred until the rider stops.
            lastIgnitionSeq = seq
            if (safe && speedKmh <= 2f) {
                restartTail = if (isCeremonyActive) previousCeremony else 0f
                signature = SIGNATURES[preset.ordinal]
                ceremonyFrame = 0
                ceremonyLength = frames(signature.durationMs)
                fadeRemaining = 0
            }
        }
        if (!isCeremonyActive) return 0f
        if (fadeRemaining == 0 && (!safe || speedKmh > 2.5f)) fadeRemaining = preemptLength

        val ms = ceremonyFrame++ * msPerFrame
        val restartMix = AvasControlCurves.raisedCosine(ms / 5.0).toFloat()
        var sample = restartTail * (1f - restartMix) + signature.sample(ms) * restartMix
        if (fadeRemaining > 0) {
            fadeRemaining--
            sample *= AvasControlCurves.raisedCosine(fadeRemaining.toDouble() / preemptLength).toFloat()
            if (fadeRemaining == 0) ceremonyLength = 0
        }
        previousCeremony = flushSubnormal(sample)
        return previousCeremony
    }

    // Freeze the two pitches and timing at the trigger, even through a live preset crossfade.
    private class Signature(
        val durationMs: Int,
        val firstStart: Int,
        val firstEnd: Int,
        val secondStart: Int,
        val secondEnd: Int,
    ) {
        private val firstLength = durationMs * 2 / 5
        private val secondOffset = firstLength + 36
        private val secondLength = durationMs - secondOffset

        fun sample(ms: Double): Float = when {
            ms < firstLength -> 0.145f * pulseEnvelope(ms, 28, 72, firstLength - 100) *
                sweptSine(ms, firstStart, firstEnd, firstLength)
            ms < secondOffset -> 0f
            else -> {
                val t = ms - secondOffset
                0.175f * pulseEnvelope(t, 35, 95, secondLength - 130) *
                    sweptSine(t, secondStart, secondEnd, secondLength)
            }
        }
    }

    private companion object {
        // Build the complete mapping off the audio path, including the first enum dispatch.
        val SIGNATURES = Array(ExhaustPreset.entries.size) {
            when (ExhaustPreset.entries[it]) {
                ExhaustPreset.SF_EV_TURBINE -> Signature(880, 145, 348, 232, 580)
                ExhaustPreset.SF_HYPER_ION -> Signature(840, 124, 372, 310, 930)
                ExhaustPreset.SF_CYBER_PULSE -> Signature(800, 432, 216, 288, 576)
                ExhaustPreset.SF_ORBITAL_WARP -> Signature(960, 168, 504, 672, 252)
                ExhaustPreset.SF_MECHA_SERVO -> Signature(780, 312, 468, 624, 780)
                ExhaustPreset.SF_STEALTH_GLIDE -> Signature(990, 108, 180, 144, 216)
                ExhaustPreset.SF_HEAVY_GLIDER -> Signature(1020, 118, 89, 147, 103)
            }
        }
    }
}
