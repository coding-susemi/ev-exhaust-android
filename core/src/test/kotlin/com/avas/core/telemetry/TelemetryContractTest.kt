package com.avas.core.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Public API, safe-default, and privacy-boundary contract tests for `:core` telemetry and synth types.
 */
class TelemetryContractTest {

    @Test
    fun speedSampleZeroReturnsFiniteZeroesAndConvertsSpeedToKmh() {
        val zero = SpeedSample.zero()

        assertTrue(zero.speedMps.isFinite())
        assertTrue(zero.speedKmh.isFinite())
        assertTrue(zero.accelMps2.isFinite())
        assertTrue(zero.confidence.isFinite())
        assertEquals(0f, zero.speedMps, 0f)
        assertEquals(0f, zero.speedKmh, 0f)
        assertEquals(0f, zero.accelMps2, 0f)
        assertEquals(0f, zero.confidence, 0f)
        assertEquals(0L, zero.timestampNanos)
        assertEquals(SpeedSourceKind.GPS_IMU, zero.sourceKind)
        assertFalse(zero.isTakeoffActive)
        assertFalse(zero.isStale)

        val moving = zero.copy(speedMps = 10f, sourceKind = SpeedSourceKind.SIMULATOR)
        assertEquals(36f, moving.speedKmh, 1e-4f)
        assertEquals(SpeedSourceKind.SIMULATOR, moving.sourceKind)
    }

    @Test
    fun motionTelemetryStoppedDefaultsToMutedFiniteState() {
        val stopped = MotionTelemetry.stopped(sourceKind = SpeedSourceKind.BLE_CSC, timestampNanos = 123L)

        assertEquals(123L, stopped.timestampNanos)
        assertEquals(MotionState.STOPPED_MUTED, stopped.motionState)
        assertEquals(SpeedSourceKind.BLE_CSC, stopped.sourceKind)
        assertFalse(stopped.isExhaustMotionAudible)
        assertFalse(stopped.isTakeoffActive)
        assertFalse(stopped.isStale)
        assertEquals(0f, stopped.speedMps, 0f)
        assertEquals(0f, stopped.speedKmh, 0f)
        assertEquals(0f, stopped.accelMps2, 0f)
        assertEquals(0f, stopped.throttleLoad, 0f)
        assertEquals(0f, stopped.decelOverrun, 0f)
        assertEquals(0f, stopped.confidence, 0f)
    }

    @Test
    fun volumeModeGainsMatchDayAndNightSpecification() {
        assertEquals(1.0f, VolumeMode.DAY.gainLinear, 1e-6f)
        assertEquals(0.5623413f, VolumeMode.NIGHT.gainLinear, 1e-6f)
    }

    @Test
    fun contractEnumsExposeRequiredValues() {
        assertEquals(
            listOf(SpeedSourceKind.GPS_IMU, SpeedSourceKind.SIMULATOR, SpeedSourceKind.BLE_CSC),
            SpeedSourceKind.entries,
        )
        assertEquals(
            listOf(
                MotionState.STOPPED_MUTED,
                MotionState.TAKEOFF_ANTICIPATION,
                MotionState.MOVING,
                MotionState.COASTING_DECEL,
                MotionState.STALE_FALLBACK,
            ),
            MotionState.entries,
        )
        assertEquals(
            listOf(
                ExhaustPreset.SF_EV_TURBINE,
                ExhaustPreset.SF_HYPER_ION,
                ExhaustPreset.SF_CYBER_PULSE,
                ExhaustPreset.SF_ORBITAL_WARP,
                ExhaustPreset.SF_MECHA_SERVO,
                ExhaustPreset.SF_STEALTH_GLIDE,
                ExhaustPreset.SF_HEAVY_GLIDER,
            ),
            ExhaustPreset.entries,
        )
        assertEquals(
            listOf(HighSpeedTaperMode.GENTLE_PLATEAU, HighSpeedTaperMode.STANDARD_TAPER, HighSpeedTaperMode.NONE),
            HighSpeedTaperMode.entries,
        )
    }

    @Test
    fun rawGpsFixOmitsCoordinatesAndAltitudePrivacyBoundary() {
        val forbiddenFieldFragments = listOf("lat", "lon", "lng", "alt")
        val fieldNames = RawGpsFix::class.java.declaredFields.map { it.name.lowercase() }

        for (fragment in forbiddenFieldFragments) {
            assertTrue(
                "RawGpsFix must not store coordinate/altitude field matching '$fragment', found: $fieldNames",
                fieldNames.none { it.contains(fragment) },
            )
        }
        assertTrue(fieldNames.contains("speedmps"))
        assertTrue(fieldNames.contains("horizontalaccuracym"))
    }

    @Test
    fun synthConfigAndControlSnapshotDefaultToSafeSilentValues() {
        val config = SynthConfig()
        assertEquals(48_000, config.sampleRateHz)
        assertEquals(480, config.blockSizeFrames)
        assertEquals(ExhaustPreset.SF_EV_TURBINE, config.preset)
        assertEquals(VolumeMode.DAY, config.volumeMode)
        assertEquals(0.8f, config.userVolume, 1e-6f)
        assertEquals(HighSpeedTaperMode.GENTLE_PLATEAU, config.highSpeedTaperMode)

        val snapshot = SynthControlSnapshot()
        assertEquals(0f, snapshot.speedKmh, 0f)
        assertEquals(0f, snapshot.throttleLoad, 0f)
        assertEquals(0f, snapshot.decelOverrun, 0f)
        assertEquals(ExhaustPreset.SF_EV_TURBINE, snapshot.preset)
        assertEquals(VolumeMode.DAY, snapshot.volumeMode)
        assertEquals(0.8f, snapshot.userVolume, 1e-6f)
        assertEquals(HighSpeedTaperMode.GENTLE_PLATEAU, snapshot.highSpeedTaperMode)
        assertFalse(snapshot.isExhaustMotionAudible)
        assertFalse(snapshot.masterOutputEnabled)
    }
}
