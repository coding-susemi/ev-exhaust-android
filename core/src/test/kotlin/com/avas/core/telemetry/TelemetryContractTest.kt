package com.avas.core.telemetry

import com.avas.core.dsp.AvasControlCurves
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

    @Test
    fun synthV2FieldsDefaultToLegacyOffAndEnumsExposeExpectedEntries() {
        assertEquals(
            listOf(
                SpeakerProfile.COMPACT_EXTERNAL,
                SpeakerProfile.CAR_AUDIO,
                SpeakerProfile.HEADPHONES_HELMET,
            ),
            SpeakerProfile.entries,
        )
        assertEquals(
            listOf(
                HandlebarRemoteMode.OFF,
                HandlebarRemoteMode.PRESET_SWITCH,
                HandlebarRemoteMode.MANUAL_SHIFT,
            ),
            HandlebarRemoteMode.entries,
        )

        val config = SynthConfig()
        assertFalse(config.virtualShiftEnabled)
        assertFalse(config.ignitionCeremonyEnabled)
        assertFalse(config.chassisResonanceEnabled)
        assertFalse(config.speakerProfileEnabled)
        assertEquals(SpeakerProfile.CAR_AUDIO, config.speakerProfile)

        val snapshot = SynthControlSnapshot()
        assertFalse(snapshot.virtualShiftEnabled)
        assertFalse(snapshot.ignitionCeremonyEnabled)
        assertFalse(snapshot.chassisResonanceEnabled)
        assertFalse(snapshot.speakerProfileEnabled)
        assertEquals(SpeakerProfile.CAR_AUDIO, snapshot.speakerProfile)
        assertFalse(snapshot.isTakeoffActive)
        assertEquals(0L, snapshot.manualShiftSeq)
        assertEquals(0, snapshot.manualShiftDelta)
        assertEquals(0L, snapshot.ignitionTriggerSeq)
        assertEquals(0L, snapshot.takeoffTriggerSeq)
    }

    @Test
    fun gpsImuFusionConfigPresetsAndSanitizationHold() {
        val defaultConfig = GpsImuFusionConfig()
        assertEquals(GpsImuFusionConfig.LEGACY, defaultConfig)
        assertFalse(GpsImuFusionConfig.LEGACY.kalmanFusionEnabled)
        assertEquals(6.0f, GpsImuFusionConfig.LEGACY.overpassCoastSec, 0f)
        assertEquals(0.80f, GpsImuFusionConfig.LEGACY.maxGpsLatencySec, 0f)

        assertTrue(GpsImuFusionConfig.KALMAN_V2.kalmanFusionEnabled)
        assertEquals(6.0f, GpsImuFusionConfig.KALMAN_V2.overpassCoastSec, 0f)
        assertEquals(0.80f, GpsImuFusionConfig.KALMAN_V2.maxGpsLatencySec, 0f)

        assertSame(GpsImuFusionConfig.KALMAN_V2, GpsImuFusionConfig.KALMAN_V2.sanitized())

        val malformed = GpsImuFusionConfig(
            kalmanFusionEnabled = true,
            overpassCoastSec = Float.NaN,
            maxGpsLatencySec = -3.0f,
        ).sanitized()
        assertTrue(malformed.kalmanFusionEnabled)
        assertEquals(GpsImuFusionConfig.DEFAULT_OVERPASS_COAST_SEC, malformed.overpassCoastSec, 0f)
        assertEquals(GpsImuFusionConfig.MIN_MAX_GPS_LATENCY_SEC, malformed.maxGpsLatencySec, 0f)
    }

    @Test
    fun rawImuSampleFiveArgConstructorDefaultsQuaternionIdentityWithoutRotation() {
        val sample = RawImuSample(1_234_567L, 0.25f, -0.5f, 9.81f, false)

        assertEquals(1_234_567L, sample.timestampNanos)
        assertEquals(0.25f, sample.ax, 0f)
        assertEquals(-0.5f, sample.ay, 0f)
        assertEquals(9.81f, sample.az, 0f)
        assertFalse(sample.isLinearAcceleration)
        assertFalse(sample.hasRotation)
        assertEquals(0f, sample.qx, 0f)
        assertEquals(0f, sample.qy, 0f)
        assertEquals(0f, sample.qz, 0f)
        assertEquals(1f, sample.qw, 0f)
    }

    @Test
    fun wheelCircumferencePresetsAndSanitizeMmClampOutOfRangeValues() {
        assertEquals(
            listOf(638, 678, 798, 878, 2096),
            WheelCircumferencePreset.entries.map { it.circumferenceMm },
        )
        assertEquals(638, WheelCircumferencePreset.SCOOTER_8_IN.circumferenceMm)
        assertEquals(678, WheelCircumferencePreset.SCOOTER_8_5_IN.circumferenceMm)
        assertEquals(798, WheelCircumferencePreset.SCOOTER_10_IN.circumferenceMm)
        assertEquals(878, WheelCircumferencePreset.SCOOTER_11_IN.circumferenceMm)
        assertEquals(2096, WheelCircumferencePreset.BIKE_700C.circumferenceMm)
        assertEquals(0.798f, WheelCircumferencePreset.SCOOTER_10_IN.circumferenceM, 1e-6f)
        assertEquals(400, WheelCircumferencePreset.MIN_MM)
        assertEquals(2600, WheelCircumferencePreset.MAX_MM)
        assertEquals(798, WheelCircumferencePreset.DEFAULT_MM)
        assertEquals(WheelCircumferencePreset.SCOOTER_10_IN, WheelCircumferencePreset.fromMmOrNull(798))
        assertNull(WheelCircumferencePreset.fromMmOrNull(999))

        assertEquals(400, WheelCircumferencePreset.sanitizeMm(0))
        assertEquals(400, WheelCircumferencePreset.sanitizeMm(-50))
        assertEquals(2600, WheelCircumferencePreset.sanitizeMm(99999))
        assertEquals(798, WheelCircumferencePreset.sanitizeMm(798))
    }

    @Test
    fun sanitizeSnapshotClampsMalformedV2ControlFieldsAndKeepsCleanFastPath() {
        val clean = SynthControlSnapshot(
            speedKmh = 32f,
            throttleLoad = 0.5f,
            decelOverrun = 0.2f,
            userVolume = 0.8f,
            outputBoostMultiplier = 2.0f,
            manualShiftSeq = 4L,
            manualShiftDelta = -1,
            ignitionTriggerSeq = 2L,
            takeoffTriggerSeq = 3L,
        )
        assertSame(clean, AvasControlCurves.sanitizeSnapshot(clean))

        val highDeltaAndNegativeSeq = SynthControlSnapshot(
            speedKmh = Float.NaN,
            throttleLoad = Float.NaN,
            decelOverrun = Float.POSITIVE_INFINITY,
            userVolume = Float.NEGATIVE_INFINITY,
            outputBoostMultiplier = Float.NaN,
            manualShiftSeq = -5L,
            manualShiftDelta = 99,
            ignitionTriggerSeq = -1L,
            takeoffTriggerSeq = -9L,
        )
        val sanitizedHigh = AvasControlCurves.sanitizeSnapshot(highDeltaAndNegativeSeq)
        assertEquals(0f, sanitizedHigh.speedKmh, 0f)
        assertEquals(0f, sanitizedHigh.throttleLoad, 0f)
        assertEquals(0f, sanitizedHigh.decelOverrun, 0f)
        assertEquals(0f, sanitizedHigh.userVolume, 0f)
        assertEquals(OutputBoost.DEFAULT_MULTIPLIER, sanitizedHigh.outputBoostMultiplier, 0f)
        assertEquals(0L, sanitizedHigh.manualShiftSeq)
        assertEquals(1, sanitizedHigh.manualShiftDelta)
        assertEquals(0L, sanitizedHigh.ignitionTriggerSeq)
        assertEquals(0L, sanitizedHigh.takeoffTriggerSeq)

        val lowDelta = SynthControlSnapshot(manualShiftDelta = -99, throttleResponseEnabled = false)
        val sanitizedLow = AvasControlCurves.sanitizeSnapshot(lowDelta)
        assertEquals(-1, sanitizedLow.manualShiftDelta)
        assertFalse(sanitizedLow.throttleResponseEnabled)

        val cleanThrottleOff = clean.copy(throttleResponseEnabled = false)
        assertSame(cleanThrottleOff, AvasControlCurves.sanitizeSnapshot(cleanThrottleOff))
    }

    @Test
    fun soundPeakAndResponseCurveContractsExposeExpectedDefaultsAndRange() {
        assertEquals(60, SoundPeak.DEFAULT_KMH)
        assertEquals(110, SoundPeak.CAP_KMH)
        assertEquals(20..100, SoundPeak.rangeKmh)
        assertEquals(listOf(40, 60, 80, 100), SoundPeak.QUICK_PRESETS)
        assertEquals(
            listOf(SoundResponseCurve.RESPONSIVE, SoundResponseCurve.BALANCED, SoundResponseCurve.GRADUAL),
            SoundResponseCurve.entries,
        )
        val config = SynthConfig()
        assertEquals(SoundResponseCurve.RESPONSIVE, config.soundResponseCurve)
        assertFalse(config.volumeFollowsPeakSpeed)
        assertTrue(config.throttleResponseEnabled)
        val snapshot = SynthControlSnapshot()
        assertEquals(SoundResponseCurve.RESPONSIVE, snapshot.soundResponseCurve)
        assertFalse(snapshot.volumeFollowsPeakSpeed)
        assertTrue(snapshot.throttleResponseEnabled)
    }
}
