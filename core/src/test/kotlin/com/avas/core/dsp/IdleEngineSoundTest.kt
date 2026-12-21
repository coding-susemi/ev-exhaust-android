package com.avas.core.dsp

import com.avas.core.telemetry.SynthControlSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdleEngineSoundTest {
    private val stopped = SynthControlSnapshot(masterOutputEnabled = true)
    private val idle = stopped.copy(idleEngineSoundEnabled = true)
    private val engine = ExhaustSynthEngine()
    private val block = FloatArray(480)

    private fun render(control: SynthControlSnapshot, blocks: Int): FloatArray {
        engine.updateControl(control)
        val audio = FloatArray(blocks * block.size)
        repeat(blocks) {
            engine.renderBlockFloat(block, block.size)
            block.copyInto(audio, it * block.size)
        }
        assertTrue(SpectralAnalysis.hasAllFinite(audio))
        return audio
    }

    private fun settled(label: String, control: SynthControlSnapshot): FloatArray {
        render(control, 200) // 2 seconds at 48 kHz
        val audio = render(control, 20)
        println("$label rms=${rms(audio)} peak=${SpectralAnalysis.peakAbs(audio)}")
        return audio
    }

    private fun rms(audio: FloatArray) = SpectralAnalysis.rms(audio, 0, audio.size)

    @Test
    fun stoppedIsSilentByDefault() {
        assertFalse(SynthControlSnapshot().idleEngineSoundEnabled)
        assertTrue(settled("OFF", stopped).all { it == 0f })
    }

    @Test
    fun enabledIdleIsAudibleAndGentle() {
        val audio = settled("ON", idle)
        assertTrue(rms(audio) > 0.002f)
        assertTrue(SpectralAnalysis.peakAbs(audio) <= 0.35f)
        val pcm = ShortArray(block.size)
        engine.renderBlock(pcm, pcm.size)
        assertTrue(pcm.any { it != 0.toShort() })
    }

    @Test
    fun idleIsClearlyQuieterThanCruising() {
        val low = settled("idle", idle)
        val cruise = settled("60kmh", idle.copy(speedKmh = 60f, isExhaustMotionAudible = true))
        assertTrue(rms(low) > 0.002f)
        assertTrue(rms(low) <= 0.6f * rms(cruise))
        assertTrue(SpectralAnalysis.peakAbs(low) <= 0.6f * SpectralAnalysis.peakAbs(cruise))
    }

    @Test
    fun masterMuteOverridesIdle() {
        assertTrue(rms(render(idle, 50)) > 0.002f)
        val muted = idle.copy(masterOutputEnabled = false)
        engine.updateControl(muted)
        val pcm = ShortArray(960)
        engine.renderBlock(pcm, pcm.size)
        assertTrue((480 until pcm.size).all { pcm[it] == 0.toShort() })
        assertTrue(settled("master-disabled", muted).all { it == 0f })
    }

    @Test
    fun idleToMotionAndBackIsSmoothAcrossBlocks() {
        val before = render(idle, 200)
        val moving = render(idle.copy(speedKmh = 30f, isExhaustMotionAudible = true), 200)
        val after = render(idle, 220)
        val delta = SpectralAnalysis.maxSampleDelta(before + moving + after)
        println("0-30-0 maxDelta=$delta")
        assertTrue(delta <= 0.16f)
        val tail = after.copyOfRange(after.size - block.size * 20, after.size)
        assertTrue(rms(tail) > 0.002f)
        assertTrue(SpectralAnalysis.peakAbs(tail) <= 0.35f)
    }

    @Test
    fun idleStopsAtTwoWithoutChangingSpeedCurve() {
        val taper = idle.highSpeedTaperMode
        assertEquals(0.42f, AvasControlCurves.computeSpeedGain(0f, taper), 0f)
        assertEquals(0.76f, AvasControlCurves.computeSpeedGain(5f, taper), 0f)
        assertEquals(0.82f, AvasControlCurves.computeSpeedGain(10f, taper), 0f)
        assertEquals(0.40f, AvasControlCurves.IDLE_SPEED_GAIN_FLOOR, 0f)
        assertTrue(rms(settled("boundary", idle.copy(speedKmh = 2f))) > 0.002f)
        assertTrue(settled("above", idle.copy(speedKmh = 2.01f)).all { it == 0f })
    }

    @Test
    fun malformedSpeedSanitizesToZeroAndPreservesIdle() {
        for (speed in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -1f)) {
            val control = idle.copy(speedKmh = speed)
            assertEquals(idle, AvasControlCurves.sanitizeSnapshot(control))
            assertTrue(rms(settled("speed=$speed", control)) > 0.002f)
        }
    }

    @Test
    fun repeatedUpdatesAndResetDoNotLeakIdle() {
        assertTrue(rms(render(idle, 50)) > 0.002f)
        repeat(50) { render(stopped, 1) }
        assertTrue(settled("OFF-again", stopped).all { it == 0f })
        assertTrue(rms(render(idle, 50)) > 0.002f)
        engine.reset()
        assertTrue(render(stopped, 1).all { it == 0f })
    }
}
