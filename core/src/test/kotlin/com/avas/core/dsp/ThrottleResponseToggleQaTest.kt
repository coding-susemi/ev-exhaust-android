package com.avas.core.dsp

import com.avas.core.telemetry.ExhaustPreset
import com.avas.core.telemetry.SynthConfig
import com.avas.core.telemetry.SynthControlSnapshot
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ThrottleResponseToggleQaTest {

    private fun renderSamples(engine: ExhaustSynthEngine, frames: Int): FloatArray {
        val out = FloatArray(frames)
        val block = FloatArray(480)
        var offset = 0
        while (offset < frames) {
            val count = minOf(block.size, frames - offset)
            engine.renderBlockFloat(block, count)
            block.copyInto(out, offset, 0, count)
            offset += count
        }
        return out
    }

    private fun steadySnapshot(
        preset: ExhaustPreset,
        speedKmh: Float,
        throttleLoad: Float = 0f,
        decelOverrun: Float = 0f,
        throttleResponseEnabled: Boolean = false,
        virtualShiftEnabled: Boolean = false,
    ): SynthControlSnapshot = SynthControlSnapshot(
        speedKmh = speedKmh,
        throttleLoad = throttleLoad,
        decelOverrun = decelOverrun,
        preset = preset,
        isExhaustMotionAudible = speedKmh > 0f,
        masterOutputEnabled = true,
        virtualShiftEnabled = virtualShiftEnabled,
        throttleResponseEnabled = throttleResponseEnabled,
    )

    @Test
    fun allSevenVoicesAreStrictlyInvariantToThrottleLoadAndOverrunWhenDisabled() {
        for (preset in ExhaustPreset.entries) {
            val engineCalm = ExhaustSynthEngine(SynthConfig(preset = preset, throttleResponseEnabled = false))
            val engineAggressive = ExhaustSynthEngine(SynthConfig(preset = preset, throttleResponseEnabled = false))

            engineCalm.updateControl(
                steadySnapshot(
                    preset = preset,
                    speedKmh = 32f,
                    throttleLoad = 0f,
                    decelOverrun = 0f,
                    throttleResponseEnabled = false,
                ),
            )
            engineAggressive.updateControl(
                steadySnapshot(
                    preset = preset,
                    speedKmh = 32f,
                    throttleLoad = 1.0f,
                    decelOverrun = 1.0f,
                    throttleResponseEnabled = false,
                ),
            )

            val calmAudio = renderSamples(engineCalm, 24_000)
            val aggressiveAudio = renderSamples(engineAggressive, 24_000)

            assertTrue("Preset $preset must remain audible", SpectralAnalysis.rms(calmAudio, 9_600, 24_000) > 0.01f)
            assertArrayEquals("Preset $preset audio must be invariant to load/overrun when OFF", calmAudio, aggressiveAudio, 0f)
            assertEquals("Preset $preset RPM must be invariant when OFF", engineCalm.currentRpm, engineAggressive.currentRpm, 0f)
        }
    }

    @Test
    fun pureSpeedModeRisesMonotonicallyAcrossSpeedsWithNoisyThrottleInputs() {
        val speeds = floatArrayOf(10f, 25f, 45f, 60f)
        val noisyLoads = floatArrayOf(1.0f, 0.1f, 0.9f, 0.0f)
        val noisyOverruns = floatArrayOf(0.8f, 0.0f, 1.0f, 0.5f)

        for (preset in ExhaustPreset.entries) {
            val engine = ExhaustSynthEngine(SynthConfig(preset = preset, throttleResponseEnabled = false))
            val rpms = FloatArray(speeds.size)
            val fundamentals = DoubleArray(speeds.size)

            for (idx in speeds.indices) {
                engine.updateControl(
                    steadySnapshot(
                        preset = preset,
                        speedKmh = speeds[idx],
                        throttleLoad = noisyLoads[idx],
                        decelOverrun = noisyOverruns[idx],
                        throttleResponseEnabled = false,
                    ),
                )
                val samples = renderSamples(engine, 36_000)
                rpms[idx] = engine.currentRpm
                val spectrum = SpectralAnalysis.averagedMagnitudeSpectrum(samples, 12_000, samples.size)
                fundamentals[idx] = SpectralAnalysis.estimateFundamentalHss(spectrum, 48_000, minHz = 25.0, maxHz = 360.0)
            }

            for (i in 1 until speeds.size) {
                assertTrue(
                    "Preset $preset RPM must rise strictly from ${speeds[i - 1]} to ${speeds[i]} km/h: ${rpms.toList()}",
                    rpms[i] > rpms[i - 1],
                )
            }
            if (preset == ExhaustPreset.SF_EV_TURBINE || preset == ExhaustPreset.SF_CYBER_PULSE || preset == ExhaustPreset.SF_HYPER_ION) {
                for (i in 1 until speeds.size) {
                    assertTrue(
                        "Preset $preset HSS pitch must rise from ${speeds[i - 1]} to ${speeds[i]} km/h: ${fundamentals.toList()}",
                        fundamentals[i] > fundamentals[i - 1],
                    )
                }
            }
        }
    }

    @Test
    fun disabledThrottleSuppressesTakeoffConsumesSeqPreventsDelayedPunchAndKeepsCeremony() {
        val engine = ExhaustSynthEngine(
            SynthConfig(
                preset = ExhaustPreset.SF_EV_TURBINE,
                ignitionCeremonyEnabled = true,
                throttleResponseEnabled = false,
            ),
        )

        engine.updateControl(
            SynthControlSnapshot(
                speedKmh = 0f,
                throttleLoad = 0.95f,
                isTakeoffActive = true,
                isExhaustMotionAudible = false,
                masterOutputEnabled = true,
                ignitionCeremonyEnabled = true,
                ignitionTriggerSeq = 1L,
                throttleResponseEnabled = false,
            ),
        )
        val ceremonyAudio = renderSamples(engine, 48_000)
        assertTrue(
            "Ignition ceremony must still play when throttle response is OFF",
            SpectralAnalysis.rms(ceremonyAudio, 0, 24_000) > 0.005f,
        )
        renderSamples(engine, 48_000)

        for (seq in 1L..3L) {
            engine.updateControl(
                SynthControlSnapshot(
                    speedKmh = 0f,
                    throttleLoad = 1.0f,
                    isTakeoffActive = true,
                    isExhaustMotionAudible = false,
                    masterOutputEnabled = true,
                    ignitionCeremonyEnabled = true,
                    ignitionTriggerSeq = 1L,
                    takeoffTriggerSeq = seq,
                    throttleResponseEnabled = false,
                ),
            )
            val suppressed = renderSamples(engine, 12_000)
            assertEquals("Takeoff punch seq=$seq must be silent when throttle OFF", 0f, SpectralAnalysis.peakAbs(suppressed), 0f)
        }

        engine.updateControl(
            SynthControlSnapshot(
                speedKmh = 0f,
                throttleLoad = 0f,
                isTakeoffActive = true,
                isExhaustMotionAudible = false,
                masterOutputEnabled = true,
                ignitionCeremonyEnabled = true,
                ignitionTriggerSeq = 1L,
                takeoffTriggerSeq = 3L,
                throttleResponseEnabled = true,
            ),
        )
        val afterReEnable = renderSamples(engine, 12_000)
        assertEquals(
            "Re-enabling throttle must not fire accumulated past takeoff sequences",
            0f,
            SpectralAnalysis.peakAbs(afterReEnable),
            0f,
        )

        engine.updateControl(
            SynthControlSnapshot(
                speedKmh = 0f,
                isTakeoffActive = false,
                isExhaustMotionAudible = false,
                masterOutputEnabled = true,
                ignitionCeremonyEnabled = true,
                ignitionTriggerSeq = 1L,
                takeoffTriggerSeq = 3L,
                throttleResponseEnabled = true,
            ),
        )
        renderSamples(engine, 36_000)

        engine.updateControl(
            SynthControlSnapshot(
                speedKmh = 0f,
                isTakeoffActive = true,
                isExhaustMotionAudible = false,
                masterOutputEnabled = true,
                ignitionCeremonyEnabled = true,
                ignitionTriggerSeq = 1L,
                takeoffTriggerSeq = 4L,
                throttleResponseEnabled = true,
            ),
        )
        val livePunch = renderSamples(engine, 9_600)
        assertTrue(
            "Fresh takeoff sequence after re-enabling throttle must trigger normally",
            SpectralAnalysis.rms(livePunch, 0, 7_200) > 0.01f,
        )
    }

    @Test
    fun disabledThrottlePreventsVirtualShiftTakeoffGearReset() {
        val engine = ExhaustSynthEngine(
            SynthConfig(
                preset = ExhaustPreset.SF_EV_TURBINE,
                virtualShiftEnabled = true,
                throttleResponseEnabled = false,
            ),
        )
        engine.updateControl(
            SynthControlSnapshot(
                speedKmh = 36f,
                peakSpeedKmh = 60,
                isExhaustMotionAudible = true,
                masterOutputEnabled = true,
                virtualShiftEnabled = true,
                throttleResponseEnabled = false,
            ),
        )
        renderSamples(engine, 24_000)
        val cruisingGear = engine.currentGear
        assertTrue("Expected gear >= 2 at 36 km/h, got $cruisingGear", cruisingGear >= 2)

        engine.updateControl(
            SynthControlSnapshot(
                speedKmh = 36f,
                peakSpeedKmh = 60,
                isTakeoffActive = true,
                isExhaustMotionAudible = true,
                masterOutputEnabled = true,
                virtualShiftEnabled = true,
                throttleResponseEnabled = false,
            ),
        )
        renderSamples(engine, 12_000)
        assertEquals("isTakeoffActive must not drop gear when throttle response is OFF", cruisingGear, engine.currentGear)
    }

    @Test
    fun defaultEnabledPreservesThrottlePitchBoostAndOverrunModulation() {
        val engineCalm = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.SF_EV_TURBINE))
        val engineLoaded = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.SF_EV_TURBINE))

        engineCalm.updateControl(
            steadySnapshot(
                preset = ExhaustPreset.SF_EV_TURBINE,
                speedKmh = 30f,
                throttleLoad = 0f,
                decelOverrun = 0f,
                throttleResponseEnabled = true,
            ),
        )
        engineLoaded.updateControl(
            steadySnapshot(
                preset = ExhaustPreset.SF_EV_TURBINE,
                speedKmh = 30f,
                throttleLoad = 1.0f,
                decelOverrun = 0f,
                throttleResponseEnabled = true,
            ),
        )
        renderSamples(engineCalm, 24_000)
        renderSamples(engineLoaded, 24_000)
        assertTrue(
            "Enabled throttle must raise RPM under full load: calm=${engineCalm.currentRpm}, loaded=${engineLoaded.currentRpm}",
            engineLoaded.currentRpm > engineCalm.currentRpm + 200f,
        )

        val pulseCalm = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.SF_CYBER_PULSE))
        val pulseOverrun = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.SF_CYBER_PULSE))
        pulseCalm.updateControl(
            steadySnapshot(
                preset = ExhaustPreset.SF_CYBER_PULSE,
                speedKmh = 30f,
                throttleLoad = 0f,
                decelOverrun = 0f,
                throttleResponseEnabled = true,
            ),
        )
        pulseOverrun.updateControl(
            steadySnapshot(
                preset = ExhaustPreset.SF_CYBER_PULSE,
                speedKmh = 30f,
                throttleLoad = 0f,
                decelOverrun = 1.0f,
                throttleResponseEnabled = true,
            ),
        )
        val a = renderSamples(pulseCalm, 24_000)
        val b = renderSamples(pulseOverrun, 24_000)
        val maxDiff = a.indices.maxOf { abs(a[it] - b[it]) }
        assertTrue("Enabled throttle must preserve decel overrun audio modulation (maxDiff=$maxDiff)", maxDiff > 0.02f)
    }

    @Test
    fun liveMidRideToggleConvergesSmoothlyWithoutNanOrClicks() {
        val engine = ExhaustSynthEngine(SynthConfig(preset = ExhaustPreset.SF_EV_TURBINE))
        val chunks = mutableListOf<FloatArray>()

        engine.updateControl(steadySnapshot(ExhaustPreset.SF_EV_TURBINE, 35f, throttleLoad = 0.9f, throttleResponseEnabled = true))
        chunks += renderSamples(engine, 19_200)
        val rpmOn = engine.currentRpm

        engine.updateControl(steadySnapshot(ExhaustPreset.SF_EV_TURBINE, 35f, throttleLoad = 0.9f, throttleResponseEnabled = false))
        chunks += renderSamples(engine, 19_200)
        val rpmOff = engine.currentRpm

        engine.updateControl(steadySnapshot(ExhaustPreset.SF_EV_TURBINE, 35f, throttleLoad = 0.9f, throttleResponseEnabled = true))
        chunks += renderSamples(engine, 19_200)
        val rpmRestored = engine.currentRpm

        val combined = FloatArray(chunks.sumOf { it.size })
        var cursor = 0
        for (chunk in chunks) {
            chunk.copyInto(combined, cursor)
            cursor += chunk.size
        }

        assertTrue("Combined stream must contain only finite samples", SpectralAnalysis.hasAllFinite(combined))
        assertTrue("Combined peak must stay within [-1, 1]", SpectralAnalysis.peakAbs(combined) <= 1.0f)
        assertTrue("Live toggle must not introduce sample discontinuity click", SpectralAnalysis.maxSampleDelta(combined) < 0.35f)
        assertTrue("RPM must drop when toggling throttle OFF: on=$rpmOn off=$rpmOff", rpmOn > rpmOff + 150f)
        assertEquals("RPM must converge back when toggling throttle ON", rpmOn, rpmRestored, 25f)
    }
}
