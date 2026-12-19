package com.avas.core.dsp

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Additive two-tone pedestrian alert chime ("tti-ring") with 1.20 s lock-free cooldown
 * managed via AtomicInteger. Mixed post-exhaustMotionGate and pre-masterOutputEnabled/limiter.
 */
class PedestrianChimeVoice(private val sampleRateHz: Int) {
    private val cooldownDurationSamples: Int = (COOLDOWN_SEC * sampleRateHz).toInt()
    private val note1AttackSamples: Int = (ATTACK_SEC * sampleRateHz).toInt().coerceAtLeast(1)
    private val note2OffsetSamples: Int = (NOTE2_DELAY_SEC * sampleRateHz).toInt()
    private val totalChimeSamples: Int = (TOTAL_RENDER_SEC * sampleRateHz).toInt()

    private val note1FundDecay: Double = exp(-1.0 / (NOTE1_FUND_TAU_SEC * sampleRateHz.toDouble()))
    private val note1OverDecay: Double = exp(-1.0 / (NOTE1_OVER_TAU_SEC * sampleRateHz.toDouble()))
    private val note2FundDecay: Double = exp(-1.0 / (NOTE2_FUND_TAU_SEC * sampleRateHz.toDouble()))
    private val note2OverDecay: Double = exp(-1.0 / (NOTE2_OVER_TAU_SEC * sampleRateHz.toDouble()))

    private val note1Omega: Double = 2.0 * PI * NOTE1_HZ / sampleRateHz.toDouble()
    private val note2Omega: Double = 2.0 * PI * NOTE2_HZ / sampleRateHz.toDouble()

    private val cooldownSamplesRemaining = AtomicInteger(0)
    private val acceptedTriggers = AtomicInteger(0)
    private val pendingStart = AtomicBoolean(false)

    private var playing: Boolean = false
    private var sampleCursor: Int = 0
    private var note1FundEnv: Double = 0.0
    private var note1OverEnv: Double = 0.0
    private var note2FundEnv: Double = 0.0
    private var note2OverEnv: Double = 0.0

    val acceptedChimeCount: Int
        get() = acceptedTriggers.get()

    val isCooldownActive: Boolean
        get() = cooldownSamplesRemaining.get() > 0

    fun trigger(): Boolean {
        while (true) {
            val remaining = cooldownSamplesRemaining.get()
            if (remaining > 0) return false
            if (cooldownSamplesRemaining.compareAndSet(0, cooldownDurationSamples)) {
                acceptedTriggers.incrementAndGet()
                pendingStart.set(true)
                return true
            }
        }
    }

    fun advanceCooldown(frameCount: Int) {
        if (frameCount <= 0) return
        while (true) {
            val current = cooldownSamplesRemaining.get()
            if (current <= 0) return
            val next = (current - frameCount).coerceAtLeast(0)
            if (cooldownSamplesRemaining.compareAndSet(current, next)) return
        }
    }

    fun renderSample(): Float {
        if (pendingStart.getAndSet(false)) {
            playing = true
            sampleCursor = 0
            note1FundEnv = 1.0
            note1OverEnv = 1.0
            note2FundEnv = 1.0
            note2OverEnv = 1.0
        }
        if (!playing) return 0f

        var sum = 0.0
        val n1 = sampleCursor
        val n1Attack = attackEnvelope(n1)
        val p1 = note1Omega * n1
        val tone1 = sin(p1) * note1FundEnv +
            (OVERTONE_2X_GAIN * sin(2.0 * p1) + OVERTONE_INHARMONIC_GAIN * sin(INHARMONIC_RATIO * p1)) * note1OverEnv
        sum += tone1 * n1Attack
        note1FundEnv = flushSubnormal(note1FundEnv * note1FundDecay)
        note1OverEnv = flushSubnormal(note1OverEnv * note1OverDecay)

        val n2 = sampleCursor - note2OffsetSamples
        if (n2 >= 0) {
            val n2Attack = attackEnvelope(n2)
            val p2 = note2Omega * n2
            val tone2 = sin(p2) * note2FundEnv +
                (OVERTONE_2X_GAIN * sin(2.0 * p2) + OVERTONE_INHARMONIC_GAIN * sin(INHARMONIC_RATIO * p2)) * note2OverEnv
            sum += tone2 * n2Attack
            note2FundEnv = flushSubnormal(note2FundEnv * note2FundDecay)
            note2OverEnv = flushSubnormal(note2OverEnv * note2OverDecay)
        }

        sampleCursor++
        if (sampleCursor >= totalChimeSamples) {
            playing = false
        }
        return flushSubnormal((sum * CHIME_OUTPUT_GAIN).toFloat())
    }

    fun reset() {
        cooldownSamplesRemaining.set(0)
        pendingStart.set(false)
        playing = false
        sampleCursor = 0
        note1FundEnv = 0.0
        note1OverEnv = 0.0
        note2FundEnv = 0.0
        note2OverEnv = 0.0
    }

    private fun attackEnvelope(noteSample: Int): Double =
        if (noteSample < note1AttackSamples) {
            noteSample.toDouble() / note1AttackSamples.toDouble()
        } else {
            1.0
        }

    companion object {
        const val NOTE1_HZ = 1046.50
        const val NOTE2_HZ = 1318.51
        const val OVERTONE_2X_GAIN = 0.30
        const val OVERTONE_INHARMONIC_GAIN = 0.12
        const val INHARMONIC_RATIO = 2.756
        const val ATTACK_SEC = 0.004
        const val NOTE1_FUND_TAU_SEC = 0.24
        const val NOTE1_OVER_TAU_SEC = 0.07
        const val NOTE2_DELAY_SEC = 0.110
        const val NOTE2_FUND_TAU_SEC = 0.38
        const val NOTE2_OVER_TAU_SEC = 0.08
        const val COOLDOWN_SEC = 1.20
        private const val TOTAL_RENDER_SEC = 2.60
        private const val CHIME_OUTPUT_GAIN = 0.28
    }
}
