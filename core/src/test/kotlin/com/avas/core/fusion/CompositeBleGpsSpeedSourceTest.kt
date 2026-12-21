package com.avas.core.fusion

import com.avas.core.telemetry.RawBleCscMeasurement
import com.avas.core.telemetry.RawGpsFix
import com.avas.core.telemetry.RawImuSample
import com.avas.core.telemetry.SpeedSample
import com.avas.core.telemetry.SpeedSourceKind
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompositeBleGpsSpeedSourceTest {

    private val tiltRad = Math.toRadians(35.0)
    private val gY = (9.81 * sin(tiltRad)).toFloat()
    private val gZ = (9.81 * cos(tiltRad)).toFloat()

    @Test
    fun bleFreshValidDeltaWinsOverGpsImuAndSuppressesTakeoff() {
        val clock = FakeMonotonicClock()
        val gpsSource = GpsImuFusionSource(clock)
        val bleDecoder = BleCscDecoder(wheelCircumferenceM = 0.638f)
        val composite = CompositeBleGpsSpeedSource(gpsSource, bleDecoder)
        composite.setBleConnected(true)

        // Establish stationary gravity baseline first, then drive GPS+IMU into active takeoff
        for (step in 0 until 10) {
            val now = clock.advanceMillis(20L)
            if (step == 0) {
                composite.onGpsFix(gpsFix(now, speedMps = 0f))
            }
            composite.onImuSample(RawImuSample(now, ax = 0f, ay = gY, az = gZ, isLinearAcceleration = false))
            composite.tick(now)
        }
        for (step in 0 until 25) {
            val now = clock.advanceMillis(20L)
            composite.onImuSample(RawImuSample(now, ax = 1.6f, ay = gY, az = gZ, isLinearAcceleration = false))
            composite.tick(now)
        }
        val gpsTakeoffSample = composite.tick(clock.advanceMillis(20L))
        assertEquals(SpeedSourceKind.GPS_IMU, gpsTakeoffSample.sourceKind)
        assertTrue("Expected GPS+IMU takeoff active before BLE valid delta", gpsTakeoffSample.isTakeoffActive)

        // First BLE packet establishes baseline only -> GPS_IMU remains active
        val tBase = clock.advanceMillis(20L)
        composite.onBleMeasurement(RawBleCscMeasurement(tBase, cumulativeWheelRevolutions = 100L, lastWheelEventTime1024 = 1000))
        val afterBaseline = composite.tick(tBase)
        assertEquals(SpeedSourceKind.GPS_IMU, afterBaseline.sourceKind)

        // Second BLE packet gives valid delta (~10.0 m/s = 36 km/h) -> BLE wins immediately and clears takeoff
        val tValid = clock.advanceMillis(319L)
        composite.onBleMeasurement(RawBleCscMeasurement(tValid, cumulativeWheelRevolutions = 105L, lastWheelEventTime1024 = 1327))
        val bleActive = composite.tick(tValid)
        assertEquals(SpeedSourceKind.BLE_CSC, bleActive.sourceKind)
        assertEquals(SpeedSourceKind.BLE_CSC, composite.kind)
        assertEquals(9.989f, bleActive.speedMps, 0.05f)
        assertFalse(bleActive.isTakeoffActive)
        assertFalse(bleActive.isStale)
    }

    @Test
    fun bleFreshStationaryZeroKmhOverridesGpsDriftAndCoast() {
        val clock = FakeMonotonicClock()
        val gpsSource = GpsImuFusionSource(clock)
        val bleDecoder = BleCscDecoder(wheelCircumferenceM = 0.798f)
        val composite = CompositeBleGpsSpeedSource(gpsSource, bleDecoder)
        composite.setBleConnected(true)

        // GPS reports 20 km/h (5.56 m/s) while BLE decelerates to a confirmed fresh 0 km/h stop
        var now = clock.advanceMillis(500L)
        composite.onGpsFix(gpsFix(now, speedMps = 5.56f))
        composite.onBleMeasurement(RawBleCscMeasurement(now, cumulativeWheelRevolutions = 50L, lastWheelEventTime1024 = 1000))

        now = clock.advanceMillis(500L)
        composite.onGpsFix(gpsFix(now, speedMps = 5.56f))
        composite.onBleMeasurement(RawBleCscMeasurement(now, cumulativeWheelRevolutions = 53L, lastWheelEventTime1024 = 1512))
        val bleMoving = composite.tick(now)
        assertEquals(SpeedSourceKind.BLE_CSC, bleMoving.sourceKind)

        // BLE stops (no-rev packets every 500 ms for 4.5s) while GPS continues reporting 5.56 m/s
        var latest = bleMoving
        for (i in 0 until 9) {
            for (tickIdx in 0 until 25) {
                now = clock.advanceMillis(20L)
                latest = composite.tick(now)
            }
            composite.onGpsFix(gpsFix(now, speedMps = 5.56f))
            composite.onBleMeasurement(RawBleCscMeasurement(now, cumulativeWheelRevolutions = 53L, lastWheelEventTime1024 = 1512))
            latest = composite.tick(now)
        }

        assertEquals(SpeedSourceKind.BLE_CSC, latest.sourceKind)
        assertEquals(0f, latest.speedMps, 0f)
        assertFalse(latest.isStale)
        assertFalse(latest.isTakeoffActive)

        // Also verify fresh stationary BLE from scratch (baseline + >=2s no-rev) overrides GPS drift
        composite.reset()
        composite.setBleConnected(true)
        var t = clock.advanceMillis(500L)
        composite.onGpsFix(gpsFix(t, speedMps = 4.2f))
        composite.onBleMeasurement(RawBleCscMeasurement(t, cumulativeWheelRevolutions = 10L, lastWheelEventTime1024 = 200))
        val baselineOnly = composite.tick(t)
        assertEquals(SpeedSourceKind.GPS_IMU, baselineOnly.sourceKind)

        var confirmedStationary = baselineOnly
        for (i in 0 until 5) {
            t = clock.advanceMillis(500L)
            composite.onGpsFix(gpsFix(t, speedMps = 4.2f))
            composite.onBleMeasurement(RawBleCscMeasurement(t, cumulativeWheelRevolutions = 10L, lastWheelEventTime1024 = 200))
            confirmedStationary = composite.tick(t)
        }
        assertEquals(SpeedSourceKind.BLE_CSC, confirmedStationary.sourceKind)
        assertEquals(0f, confirmedStationary.speedMps, 0f)
        assertFalse(confirmedStationary.isStale)
    }

    @Test
    fun bleDisconnectFallsBackInOneTickWith6Mps2SlewClampAndReconnectPromotesAfterValidDelta() {
        val clock = FakeMonotonicClock()
        val gpsSource = GpsImuFusionSource(clock)
        val bleDecoder = BleCscDecoder(wheelCircumferenceM = 0.638f)
        val composite = CompositeBleGpsSpeedSource(gpsSource, bleDecoder)
        composite.setBleConnected(true)

        // Warm GPS+IMU to steady 10.0 m/s (36 km/h)
        for (fixIdx in 0 until 5) {
            val nowFix = clock.nowNanos()
            composite.onGpsFix(gpsFix(nowFix, speedMps = 10.0f, speedAccMps = 0.5f))
            for (step in 0 until 25) {
                val now = clock.advanceMillis(20L)
                composite.tick(now)
            }
        }

        // Bring BLE online at ~15.0 m/s (54 km/h): 8 revs * 0.638 / (348 / 1024) = 15.018 m/s
        val tBase = clock.advanceMillis(20L)
        composite.onBleMeasurement(RawBleCscMeasurement(tBase, cumulativeWheelRevolutions = 200L, lastWheelEventTime1024 = 2000))
        composite.tick(tBase)

        val tDelta = clock.advanceMillis(340L)
        composite.onBleMeasurement(RawBleCscMeasurement(tDelta, cumulativeWheelRevolutions = 208L, lastWheelEventTime1024 = 2348))
        val bleActive = composite.tick(tDelta)
        assertEquals(SpeedSourceKind.BLE_CSC, bleActive.sourceKind)
        assertEquals(15.018f, bleActive.speedMps, 0.05f)

        // Disconnect BLE -> within 1 tick falls back to GPS_IMU with +/-6 m/s^2 slew clamp
        composite.setBleConnected(false)
        var prevSpeed = bleActive.speedMps
        val firstFallbackTick = composite.tick(clock.advanceMillis(20L))
        assertEquals(
            "Disconnect must fall back to GPS_IMU within 1 tick",
            SpeedSourceKind.GPS_IMU,
            firstFallbackTick.sourceKind,
        )
        assertFalse(firstFallbackTick.isStale)
        val firstStepDelta = abs(firstFallbackTick.speedMps - prevSpeed)
        assertTrue(
            "First fallback tick exceeded 6 m/s^2 slew limit: delta=$firstStepDelta m/s in 20ms",
            firstStepDelta <= CompositeBleGpsSpeedSource.HANDOFF_SLEW_LIMIT_MPS2 * 0.02f + 1e-4f,
        )
        prevSpeed = firstFallbackTick.speedMps

        // Continue ticking 60 times (1.2s) with fresh GPS at 10 m/s: every tick obeys +/-6 m/s^2 and converges to ~10 m/s
        var converged = firstFallbackTick
        for (i in 1..60) {
            val now = clock.advanceMillis(20L)
            if (i % 25 == 0) {
                composite.onGpsFix(gpsFix(now, speedMps = 10.0f, speedAccMps = 0.5f))
            }
            converged = composite.tick(now)
            assertEquals(SpeedSourceKind.GPS_IMU, converged.sourceKind)
            val delta = abs(converged.speedMps - prevSpeed)
            assertTrue(
                "Fallback slew step $i exceeded 6 m/s^2: delta=$delta m/s",
                delta <= CompositeBleGpsSpeedSource.HANDOFF_SLEW_LIMIT_MPS2 * 0.02f + 0.02f,
            )
            prevSpeed = converged.speedMps
        }
        assertEquals(10.0f, converged.speedMps, 0.25f)

        // Reconnect BLE: first packet establishes baseline only (remains GPS_IMU at ~10 m/s, no drop to 0)
        composite.setBleConnected(true)
        val tReconnectBase = clock.advanceMillis(20L)
        composite.onBleMeasurement(
            RawBleCscMeasurement(tReconnectBase, cumulativeWheelRevolutions = 400L, lastWheelEventTime1024 = 5000),
        )
        val afterReconnectBaseline = composite.tick(tReconnectBase)
        assertEquals(SpeedSourceKind.GPS_IMU, afterReconnectBaseline.sourceKind)
        assertTrue("Baseline packet must not drop speed to 0", afterReconnectBaseline.speedMps > 9.0f)

        // Next valid BLE delta (~11.11 m/s = 40 km/h): 6 revs * 0.638 / (353 / 1024) = 11.104 m/s
        val tReconnectDelta = clock.advanceMillis(345L)
        composite.onBleMeasurement(
            RawBleCscMeasurement(tReconnectDelta, cumulativeWheelRevolutions = 406L, lastWheelEventTime1024 = 5353),
        )
        val promoted = composite.tick(tReconnectDelta)
        assertEquals(SpeedSourceKind.BLE_CSC, promoted.sourceKind)
        assertEquals(11.104f, promoted.speedMps, 0.05f)
    }

    @Test
    fun bleStaleTimeoutFallsBackInOneTickAndImplicitReconnectRequiresValidDelta() {
        val clock = FakeMonotonicClock()
        val gpsSource = GpsImuFusionSource(clock)
        val bleDecoder = BleCscDecoder(wheelCircumferenceM = 0.798f)
        val composite = CompositeBleGpsSpeedSource(gpsSource, bleDecoder)

        // Warm GPS at 8.0 m/s
        for (i in 0 until 4) {
            composite.onGpsFix(gpsFix(clock.nowNanos(), speedMps = 8.0f))
            for (s in 0 until 25) composite.tick(clock.advanceMillis(20L))
        }

        // Stream BLE at ~12.0 m/s (6 revs * 0.798 / (409 / 1024) = 11.988 m/s)
        val t0 = clock.advanceMillis(20L)
        composite.onBleMeasurement(RawBleCscMeasurement(t0, 100L, 1000))
        composite.tick(t0)
        val t1 = clock.advanceMillis(400L)
        composite.onBleMeasurement(RawBleCscMeasurement(t1, 106L, 1409))
        val activeBle = composite.tick(t1)
        assertEquals(SpeedSourceKind.BLE_CSC, activeBle.sourceKind)

        // Advance right up to 2.50s (still fresh BLE), keeping GPS fresh
        var sample = activeBle
        for (step in 1..125) {
            val now = clock.advanceMillis(20L)
            if (step % 25 == 0) composite.onGpsFix(gpsFix(now, speedMps = 8.0f))
            sample = composite.tick(now)
        }
        assertEquals(SpeedSourceKind.BLE_CSC, sample.sourceKind)

        // One more 20ms tick crosses 2.50s stale threshold -> falls back to GPS_IMU on that exact tick
        val fallbackTick = composite.tick(clock.advanceMillis(20L))
        assertEquals(SpeedSourceKind.GPS_IMU, fallbackTick.sourceKind)
        assertFalse(fallbackTick.isStale)

        // Implicit reconnect (no setBleConnected toggle): first packet is baseline only -> stays GPS_IMU
        val tRejoin1 = clock.advanceMillis(20L)
        composite.onBleMeasurement(RawBleCscMeasurement(tRejoin1, 200L, 4000))
        val rejoinBaseline = composite.tick(tRejoin1)
        assertEquals(SpeedSourceKind.GPS_IMU, rejoinBaseline.sourceKind)

        // Next valid delta promotes back to BLE_CSC
        val tRejoin2 = clock.advanceMillis(400L)
        composite.onBleMeasurement(RawBleCscMeasurement(tRejoin2, 206L, 4409))
        val rejoinPromoted = composite.tick(tRejoin2)
        assertEquals(SpeedSourceKind.BLE_CSC, rejoinPromoted.sourceKind)
    }

    @Test
    fun handoffSyncsTakeoffTrackerAcrossMidSpeedAndStandstillDisconnects() {
        val clock = FakeMonotonicClock()
        val gpsSource = GpsImuFusionSource(clock)
        val bleDecoder = BleCscDecoder(wheelCircumferenceM = 0.638f)
        val composite = CompositeBleGpsSpeedSource(gpsSource, bleDecoder)
        composite.setBleConnected(true)

        // Part A: Mid-speed BLE (10 m/s) while GPS stays at 0 and IMU pushes takeoff -> disconnect must NOT emit takeoff
        val t0 = clock.advanceMillis(20L)
        composite.onGpsFix(gpsFix(t0, speedMps = 0f))
        composite.onBleMeasurement(RawBleCscMeasurement(t0, 100L, 1000))
        composite.onImuSample(RawImuSample(t0, ax = 0f, ay = gY, az = gZ, isLinearAcceleration = false))
        composite.tick(t0)

        for (step in 1..15) {
            val now = clock.advanceMillis(20L)
            composite.onImuSample(RawImuSample(now, ax = 1.6f, ay = gY, az = gZ, isLinearAcceleration = false))
            composite.tick(now)
        }
        val tMoving = clock.advanceMillis(20L)
        composite.onBleMeasurement(RawBleCscMeasurement(tMoving, 105L, 1327))
        val bleMoving = composite.tick(tMoving)
        assertEquals(SpeedSourceKind.BLE_CSC, bleMoving.sourceKind)
        assertTrue(bleMoving.speedMps > 9.0f)

        composite.setBleConnected(false)
        val midSpeedFallback = composite.tick(clock.advanceMillis(20L))
        assertEquals(SpeedSourceKind.GPS_IMU, midSpeedFallback.sourceKind)
        assertFalse(
            "Mid-speed BLE->GPS handoff must suppress spurious takeoff",
            midSpeedFallback.isTakeoffActive,
        )

        // Part B: Standstill BLE (0 km/h) keeps IMU gravity baseline warm -> disconnect + takeoff works within <= 0.6s
        composite.reset()
        composite.setBleConnected(true)
        val tStand0 = clock.advanceMillis(20L)
        composite.onGpsFix(gpsFix(tStand0, speedMps = 0f))
        composite.onBleMeasurement(RawBleCscMeasurement(tStand0, 10L, 500))
        for (i in 0 until 110) {
            val now = clock.advanceMillis(20L)
            composite.onImuSample(RawImuSample(now, ax = 0f, ay = gY, az = gZ, isLinearAcceleration = false))
            if (i % 25 == 0) {
                composite.onGpsFix(gpsFix(now, speedMps = 0f))
                composite.onBleMeasurement(RawBleCscMeasurement(now, 10L, 500))
            }
            composite.tick(now)
        }
        val standstillBle = composite.tick(clock.advanceMillis(20L))
        assertEquals(SpeedSourceKind.BLE_CSC, standstillBle.sourceKind)
        assertEquals(0f, standstillBle.speedMps, 0f)

        // Disconnect at standstill and immediately accelerate -> pre-synced IMU takeoff activates promptly
        composite.setBleConnected(false)
        var sawTakeoff = false
        for (i in 1..25) {
            val now = clock.advanceMillis(20L)
            composite.onImuSample(RawImuSample(now, ax = 1.6f, ay = gY, az = gZ, isLinearAcceleration = false))
            val sample = composite.tick(now)
            assertEquals(SpeedSourceKind.GPS_IMU, sample.sourceKind)
            if (sample.isTakeoffActive) {
                sawTakeoff = true
                break
            }
        }
        assertTrue("Expected synced IMU takeoff after standstill BLE disconnect", sawTakeoff)
    }

    @Test
    fun gpsUnavailableKeepsFreshBleAliveAndEmitsImmediateStaleZeroOnBleLoss() {
        val clock = FakeMonotonicClock()
        val gpsSource = GpsImuFusionSource(clock)
        val bleDecoder = BleCscDecoder(wheelCircumferenceM = 0.638f)
        val composite = CompositeBleGpsSpeedSource(gpsSource, bleDecoder)
        composite.setBleConnected(true)

        // Start with GPS warm and BLE active at ~10 m/s
        val t0 = clock.advanceMillis(500L)
        composite.onGpsFix(gpsFix(t0, speedMps = 10.0f))
        composite.onBleMeasurement(RawBleCscMeasurement(t0, 100L, 1000))
        composite.tick(t0)

        val t1 = clock.advanceMillis(319L)
        composite.onBleMeasurement(RawBleCscMeasurement(t1, 105L, 1327))
        val activeBle = composite.tick(t1)
        assertEquals(SpeedSourceKind.BLE_CSC, activeBle.sourceKind)

        // GPS becomes unavailable mid-ride -> fresh BLE keeps ride running smoothly
        composite.setGpsAvailable(false)
        assertFalse(composite.isGpsAvailable)
        val t2 = clock.advanceMillis(319L)
        composite.onBleMeasurement(RawBleCscMeasurement(t2, 110L, 1654))
        val bleStillAlive = composite.tick(t2)
        assertEquals(SpeedSourceKind.BLE_CSC, bleStillAlive.sourceKind)
        assertFalse(bleStillAlive.isStale)
        assertTrue(bleStillAlive.speedMps > 9.0f)

        // Case A: Explicit BLE disconnect while gpsAvailable == false -> immediate isStale = true, speedMps = 0f
        composite.setBleConnected(false)
        val staleOnDisconnect = composite.tick(clock.advanceMillis(20L))
        assertTrue("Expected immediate isStale=true when GPS unavailable and BLE disconnected", staleOnDisconnect.isStale)
        assertEquals(0f, staleOnDisconnect.speedMps, 0f)
        assertEquals(0f, staleOnDisconnect.confidence, 0f)
        assertFalse(staleOnDisconnect.isTakeoffActive)

        // Case B: Reconnect BLE, then let BLE time out (> 2.5s) while gpsAvailable == false -> immediate isStale = true, speedMps = 0f
        composite.setBleConnected(true)
        val t3 = clock.advanceMillis(20L)
        composite.onBleMeasurement(RawBleCscMeasurement(t3, 200L, 2000))
        composite.tick(t3)
        val t4 = clock.advanceMillis(319L)
        composite.onBleMeasurement(RawBleCscMeasurement(t4, 205L, 2327))
        val bleBack = composite.tick(t4)
        assertEquals(SpeedSourceKind.BLE_CSC, bleBack.sourceKind)
        assertFalse(bleBack.isStale)

        var staleOnTimeout = bleBack
        for (i in 1..126) {
            staleOnTimeout = composite.tick(clock.advanceMillis(20L))
        }
        assertTrue("Expected immediate isStale=true when GPS unavailable and BLE timed out", staleOnTimeout.isStale)
        assertEquals(0f, staleOnTimeout.speedMps, 0f)
        assertEquals(0f, staleOnTimeout.confidence, 0f)
    }

    @Test
    fun listenerReceivesExactlyOneSamplePerTickAndResetRestoresDefaults() {
        val clock = FakeMonotonicClock()
        val gpsSource = GpsImuFusionSource(clock)
        val bleDecoder = BleCscDecoder(wheelCircumferenceM = 0.798f)
        val composite = CompositeBleGpsSpeedSource(gpsSource, bleDecoder)
        val received = mutableListOf<SpeedSample>()

        composite.start { received.add(it) }
        composite.tick(clock.advanceMillis(20L))
        composite.tick(clock.advanceMillis(20L))
        assertEquals(2, received.size)

        composite.stop()
        composite.tick(clock.advanceMillis(20L))
        assertEquals(2, received.size)

        composite.setGpsAvailable(false)
        composite.setBleConnected(false)
        composite.reset()
        assertTrue(composite.isGpsAvailable)
        assertTrue(composite.isBleConnected)
        assertEquals(SpeedSourceKind.GPS_IMU, composite.kind)
    }

    private fun gpsFix(
        timestampNanos: Long,
        speedMps: Float,
        horizontalAccuracyM: Float = 5.0f,
        speedAccMps: Float = 0.5f,
    ): RawGpsFix = RawGpsFix(
        timestampNanos = timestampNanos,
        hasSpeed = true,
        speedMps = speedMps,
        horizontalAccuracyM = horizontalAccuracyM,
        hasSpeedAccuracy = true,
        speedAccuracyMps = speedAccMps,
    )
}
