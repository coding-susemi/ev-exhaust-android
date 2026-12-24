package com.evexhaust.android.session

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.avas.core.dsp.ExhaustSynthEngine
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.MotionState
import com.avas.core.telemetry.SpeedSourceKind
import com.evexhaust.android.sensors.AndroidBleCscAdapter
import com.evexhaust.android.sensors.AndroidGpsLocationAdapter
import com.evexhaust.android.sensors.AndroidImuSensorAdapter
import com.evexhaust.android.sensors.BleCscDeviceCandidate
import com.evexhaust.android.sensors.BleCscGattConnection
import com.evexhaust.android.sensors.BleCscGattConnector
import com.evexhaust.android.sensors.BleCscGattEvents
import com.evexhaust.android.sensors.BleCscScanner
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor
import kotlin.math.abs
import kotlin.math.sqrt

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RideSessionCoordinatorTest {

    private lateinit var app: Application
    private lateinit var locationManager: LocationManager
    private lateinit var sensorManager: SensorManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        locationManager = app.getSystemService(LocationManager::class.java)
        sensorManager = app.getSystemService(SensorManager::class.java)
    }

    @Test
    fun simulatorTripMaxAndDurationAccumulateFromRealTicksAndResetOnRestart() {
        var nowNanos = 1_000_000_000L
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher) { nowNanos }

        assertEquals(SessionError.NONE, coordinator.start(RideMode.SIMULATOR))
        coordinator.setSimulatorTargetKmh(36f)
        repeat(250) {
            nowNanos += STEP_20MS_NANOS
            coordinator.stepOnce(nowNanos)
        }

        val live = coordinator.telemetry.value
        assertEquals(5L, live.rideElapsedSeconds)
        assertTrue("Expected positive max speed, got ${live.maxSpeedKmh}", live.maxSpeedKmh > 25f)
        assertTrue("Expected positive trip distance, got ${live.tripDistanceKm}", live.tripDistanceKm > 0.02f)

        coordinator.stop()
        val parked = coordinator.telemetry.value
        assertEquals(live.rideElapsedSeconds, parked.rideElapsedSeconds)
        assertEquals(live.maxSpeedKmh, parked.maxSpeedKmh, 0.001f)
        assertEquals(live.tripDistanceKm, parked.tripDistanceKm, 0.0001f)

        assertEquals(SessionError.NONE, coordinator.start(RideMode.SIMULATOR))
        val restarted = coordinator.telemetry.value
        assertEquals(0L, restarted.rideElapsedSeconds)
        assertEquals(0f, restarted.maxSpeedKmh, 0.001f)
        assertEquals(0f, restarted.tripDistanceKm, 0.0001f)
        coordinator.stop()
    }

    @Test
    fun gpsRideHappyPathTransitionsToMovingDrivesSynthAndUnregistersOnStop() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val shadowLm = shadowOf(locationManager)
        shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val linearSensor = ShadowSensor.newInstance(Sensor.TYPE_LINEAR_ACCELERATION)
        val shadowSm = shadowOf(sensorManager)
        shadowSm.addSensor(linearSensor)

        var nowNanos = 1_000_000_000L
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher) { nowNanos }

        val startError = coordinator.start(RideMode.GPS_RIDE)
        assertEquals(SessionError.NONE, startError)
        assertTrue(coordinator.telemetry.value.isRunning)
        assertTrue(coordinator.telemetry.value.gpsActive)
        assertTrue(coordinator.telemetry.value.imuActive)
        assertTrue(coordinator.telemetry.value.imuLinearAccelActive)

        val movingFix = Location(LocationManager.GPS_PROVIDER).apply {
            elapsedRealtimeNanos = nowNanos
            speed = 4.2f
            accuracy = 6.0f
            speedAccuracyMetersPerSecond = 0.5f
        }
        shadowLm.simulateLocation(movingFix)
        shadowOf(Looper.getMainLooper()).idle()

        val imuEvent = SensorEventBuilder.newBuilder()
            .setSensor(linearSensor)
            .setTimestamp(nowNanos)
            .setValues(floatArrayOf(0.8f, 0.2f, 0.1f))
            .build()
        shadowSm.sendSensorEventToListeners(imuEvent)

        repeat(20) {
            nowNanos += STEP_20MS_NANOS
            coordinator.stepOnce(nowNanos)
        }

        val movingTelemetry = coordinator.telemetry.value
        assertEquals(MotionState.MOVING, movingTelemetry.motionTelemetry.motionState)
        assertTrue(movingTelemetry.motionTelemetry.isExhaustMotionAudible)
        assertTrue(movingTelemetry.isMasterOutputEnabled)
        coordinator.updateAudioSettings(AudioControlSettings(peakSpeedKmh = 35))
        val adjusted = coordinator.telemetry.value
        assertEquals(movingTelemetry.motionTelemetry, adjusted.motionTelemetry)
        val live = adjusted.audioSettings.toLiveSnapshot(adjusted.motionTelemetry, adjusted.isMasterOutputEnabled)
        assertEquals(35, live.peakSpeedKmh)
        assertEquals(movingTelemetry.motionTelemetry.speedKmh, live.speedKmh, 0f)

        val activeRms = renderRms(coordinator.synthEngine, blocks = 40)
        assertTrue("Expected audible synth energy when moving, got $activeRms", activeRms > 0.001f)
        assertTrue(
            "Expected positive RPM, got ${coordinator.synthEngine.currentRpm}",
            coordinator.synthEngine.currentRpm > 0f,
        )

        coordinator.stop()

        val stoppedTelemetry = coordinator.telemetry.value
        assertFalse(stoppedTelemetry.isRunning)
        assertFalse(stoppedTelemetry.isMasterOutputEnabled)
        assertFalse(stoppedTelemetry.gpsActive)
        assertFalse(stoppedTelemetry.imuActive)
        assertTrue(shadowLm.locationUpdateListeners.isEmpty())

        renderRms(coordinator.synthEngine, blocks = 5)
        assertEquals(0f, renderMaxAbs(coordinator.synthEngine, blocks = 5), 0f)
    }

    @Test
    fun revokedPermissionSurfacesErrorStaysOutOfSimulatorAndSilencesOutput() {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)

        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher) { 1_000_000_000L }

        val error = coordinator.start(RideMode.GPS_RIDE)
        val state = coordinator.telemetry.value

        assertEquals(SessionError.GPS_PERMISSION_MISSING, error)
        assertEquals(SessionError.GPS_PERMISSION_MISSING, state.sessionError)
        assertEquals(RideMode.GPS_RIDE, state.mode)
        assertNotEquals(RideMode.SIMULATOR, state.mode)
        assertFalse(state.isRunning)
        assertFalse(state.isMasterOutputEnabled)
        assertFalse(state.gpsActive)
        assertEquals(0f, renderMaxAbs(coordinator.synthEngine, blocks = 5), 0f)
    }

    @Test
    fun disabledGpsProviderSurfacesErrorStaysOutOfSimulatorAndSilencesOutput() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(locationManager).setProviderEnabled(LocationManager.GPS_PROVIDER, false)

        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher) { 1_000_000_000L }

        val error = coordinator.start(RideMode.GPS_RIDE)
        val state = coordinator.telemetry.value

        assertEquals(SessionError.GPS_PROVIDER_DISABLED, error)
        assertEquals(SessionError.GPS_PROVIDER_DISABLED, state.sessionError)
        assertEquals(RideMode.GPS_RIDE, state.mode)
        assertNotEquals(RideMode.SIMULATOR, state.mode)
        assertFalse(state.isRunning)
        assertFalse(state.isMasterOutputEnabled)
        assertFalse(state.gpsActive)
        assertEquals(0f, renderMaxAbs(coordinator.synthEngine, blocks = 5), 0f)
    }

    @Test
    fun gpsOnlyKalmanV2CoastsThroughFivePointFiveSecondOverpassAndTurnsStaleAfterSixSeconds() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val shadowLm = shadowOf(locationManager)
        shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, true)

        var nowNanos = 1_000_000_000L
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher) { nowNanos }

        assertEquals(SessionError.NONE, coordinator.start(RideMode.GPS_RIDE))

        // Establish steady 18 km/h (5.0 m/s) ride with two 1 Hz GPS fixes.
        repeat(2) { fixIdx ->
            val fixTime = nowNanos
            val fix = Location(LocationManager.GPS_PROVIDER).apply {
                elapsedRealtimeNanos = fixTime
                speed = 5.0f
                accuracy = 5.0f
                speedAccuracyMetersPerSecond = 0.4f
            }
            shadowLm.simulateLocation(fix)
            shadowOf(Looper.getMainLooper()).idle()
            repeat(50) {
                nowNanos += STEP_20MS_NANOS
                coordinator.stepOnce(nowNanos)
            }
            if (fixIdx == 1) {
                assertEquals(MotionState.MOVING, coordinator.telemetry.value.motionTelemetry.motionState)
                assertTrue(coordinator.telemetry.value.motionTelemetry.speedKmh > 14f)
            }
        }

        // Last fix was at t = 2.0 s, and we already stepped to t = 3.0 s (age = 1.0 s).
        // Advance another 4.5 s (225 ticks of 20 ms -> age = 5.5 s) with zero GPS fixes (overpass).
        repeat(225) {
            nowNanos += STEP_20MS_NANOS
            coordinator.stepOnce(nowNanos)
        }
        val at5_5s = coordinator.telemetry.value
        assertFalse("Expected KALMAN_V2 to coast without stale at 5.5 s", at5_5s.motionTelemetry.isStale)
        assertEquals(MotionState.MOVING, at5_5s.motionTelemetry.motionState)
        assertTrue(at5_5s.motionTelemetry.isExhaustMotionAudible)
        assertTrue("Expected coast speed > 10 km/h at 5.5 s, got ${at5_5s.motionTelemetry.speedKmh}", at5_5s.motionTelemetry.speedKmh > 10f)

        // Advance past 6.0 s coast ceiling (another 1.5 s -> age = 7.0 s).
        repeat(75) {
            nowNanos += STEP_20MS_NANOS
            coordinator.stepOnce(nowNanos)
        }
        val at7_0s = coordinator.telemetry.value
        assertTrue("Expected stale after >6.0 s GPS dropout", at7_0s.motionTelemetry.isStale)
        assertEquals(MotionState.STALE_FALLBACK, at7_0s.motionTelemetry.motionState)
        coordinator.stop()
    }

    @Test
    fun bleCscPriorityOverridesGpsAndFallsBackToGpsInOneTickOnDisconnect() {
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
        val shadowLm = shadowOf(locationManager)
        shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val bluetoothManager = app.getSystemService(BluetoothManager::class.java)
        shadowOf(bluetoothManager.adapter).setEnabled(true)

        var nowNanos = 1_000_000_000L
        val clock = MonotonicClock { nowNanos }
        val fakeConnector = TestBleGattConnector()
        val bleAdapter = AndroidBleCscAdapter(
            context = app,
            clock = clock,
            bluetoothManager = bluetoothManager,
            scannerFactory = { TestBleScanner() },
            gattConnector = fakeConnector,
        )

        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher, clock, bleAdapter)
        coordinator.updateAudioSettings(
            AudioControlSettings(
                bleCscEnabled = true,
                bleCscDeviceAddress = "AA:BB:CC:DD:EE:01",
                wheelCircumferenceMm = 798,
            ),
        )

        assertEquals(SessionError.NONE, coordinator.start(RideMode.GPS_RIDE))
        val session = fakeConnector.sessions.single()
        assertEquals(BluetoothDevice.TRANSPORT_LE, session.transport)

        // Complete GATT connection + CSC notification enablement.
        session.events.onConnectionStateChange(BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        session.events.onServicesDiscovered(BluetoothGatt.GATT_SUCCESS)

        // Feed GPS at 4.0 m/s (14.4 km/h) AND BLE CSC at ~7.98 m/s (28.7 km/h: 10 revs / 1024 ticks).
        val gpsFix = Location(LocationManager.GPS_PROVIDER).apply {
            elapsedRealtimeNanos = nowNanos
            speed = 4.0f
            accuracy = 5.0f
            speedAccuracyMetersPerSecond = 0.4f
        }
        shadowLm.simulateLocation(gpsFix)
        shadowOf(Looper.getMainLooper()).idle()

        session.events.onCharacteristicChanged(
            AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID,
            buildCscPayload(cumulativeRevs = 100L, eventTime1024 = 1000),
        )
        nowNanos += 1_000_000_000L
        session.events.onCharacteristicChanged(
            AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID,
            buildCscPayload(cumulativeRevs = 110L, eventTime1024 = 2024),
        )
        // Also refresh GPS fix at the same timestamp so GPS is warm at ~14.4 km/h.
        val gpsFix2 = Location(LocationManager.GPS_PROVIDER).apply {
            elapsedRealtimeNanos = nowNanos
            speed = 4.0f
            accuracy = 5.0f
            speedAccuracyMetersPerSecond = 0.4f
        }
        shadowLm.simulateLocation(gpsFix2)
        shadowOf(Looper.getMainLooper()).idle()

        repeat(10) {
            nowNanos += STEP_20MS_NANOS
            coordinator.stepOnce(nowNanos)
        }
        val bleState = coordinator.telemetry.value
        assertTrue(bleState.bleCscConnected)
        assertEquals(SpeedSourceKind.BLE_CSC, bleState.motionTelemetry.sourceKind)
        assertTrue(
            "Expected BLE speed ~28.7 km/h taking priority over GPS, got ${bleState.motionTelemetry.speedKmh}",
            bleState.motionTelemetry.speedKmh > 25f,
        )

        // Disconnect BLE -> 1 single 20 ms tick immediately falls back to GPS_IMU without stale.
        session.events.onConnectionStateChange(BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_DISCONNECTED)
        nowNanos += STEP_20MS_NANOS
        val fallbackOneTick = coordinator.stepOnce(nowNanos)
        assertFalse(fallbackOneTick.bleCscConnected)
        assertEquals(SpeedSourceKind.GPS_IMU, fallbackOneTick.motionTelemetry.sourceKind)
        assertFalse(fallbackOneTick.motionTelemetry.isStale)
        assertTrue(fallbackOneTick.isRunning)

        coordinator.stop()
        assertFalse(bleAdapter.isConnected)
    }

    @Test
    fun gpsProviderDisabledMidRideKeepsBleRunningUntilBleDisconnectsToStaleSilence() {
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
        val shadowLm = shadowOf(locationManager)
        shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val bluetoothManager = app.getSystemService(BluetoothManager::class.java)
        shadowOf(bluetoothManager.adapter).setEnabled(true)

        var nowNanos = 1_000_000_000L
        val clock = MonotonicClock { nowNanos }
        val fakeConnector = TestBleGattConnector()
        val bleAdapter = AndroidBleCscAdapter(
            context = app,
            clock = clock,
            bluetoothManager = bluetoothManager,
            scannerFactory = { TestBleScanner() },
            gattConnector = fakeConnector,
        )

        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val coordinator = createCoordinator(scope, dispatcher, clock, bleAdapter)
        coordinator.updateAudioSettings(
            AudioControlSettings(
                bleCscEnabled = true,
                bleCscDeviceAddress = "AA:BB:CC:DD:EE:02",
                wheelCircumferenceMm = 798,
            ),
        )

        assertEquals(SessionError.NONE, coordinator.start(RideMode.GPS_RIDE))
        val session = fakeConnector.sessions.single()
        session.events.onConnectionStateChange(BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        session.events.onServicesDiscovered(BluetoothGatt.GATT_SUCCESS)

        // Establish active BLE speed ~28.7 km/h.
        session.events.onCharacteristicChanged(
            AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID,
            buildCscPayload(cumulativeRevs = 200L, eventTime1024 = 1000),
        )
        nowNanos += 1_000_000_000L
        session.events.onCharacteristicChanged(
            AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID,
            buildCscPayload(cumulativeRevs = 210L, eventTime1024 = 2024),
        )
        repeat(10) {
            nowNanos += STEP_20MS_NANOS
            coordinator.stepOnce(nowNanos)
        }
        assertEquals(SpeedSourceKind.BLE_CSC, coordinator.telemetry.value.motionTelemetry.sourceKind)
        assertTrue(coordinator.telemetry.value.motionTelemetry.isExhaustMotionAudible)

        // Disable GPS provider mid-ride -> BLE keeps the ride alive seamlessly!
        shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, false)
        shadowOf(Looper.getMainLooper()).idle()

        val afterGpsOff = coordinator.telemetry.value
        assertTrue("Ride must stay running on active BLE when GPS turns off", afterGpsOff.isRunning)
        assertEquals(SessionError.NONE, afterGpsOff.sessionError)
        assertFalse(afterGpsOff.gpsActive)
        assertTrue(afterGpsOff.bleCscConnected)

        nowNanos += 500_000_000L
        session.events.onCharacteristicChanged(
            AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID,
            buildCscPayload(cumulativeRevs = 215L, eventTime1024 = 2536),
        )
        nowNanos += STEP_20MS_NANOS
        val stillBle = coordinator.stepOnce(nowNanos)
        assertEquals(SpeedSourceKind.BLE_CSC, stillBle.motionTelemetry.sourceKind)
        assertFalse(stillBle.motionTelemetry.isStale)
        assertTrue(stillBle.motionTelemetry.isExhaustMotionAudible)
        assertTrue(renderRms(coordinator.synthEngine, blocks = 20) > 0.001f)

        // Now BLE disconnects while GPS is disabled -> immediate isStale = true, 0 speed, silence!
        session.events.onConnectionStateChange(BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_DISCONNECTED)
        nowNanos += STEP_20MS_NANOS
        val afterBleDrop = coordinator.stepOnce(nowNanos)
        assertFalse(afterBleDrop.bleCscConnected)
        assertTrue("Expected stale fallback when both GPS and BLE are gone", afterBleDrop.motionTelemetry.isStale)
        assertEquals(0f, afterBleDrop.motionTelemetry.speedKmh, 0f)
        assertFalse(afterBleDrop.motionTelemetry.isExhaustMotionAudible)
        assertEquals(MotionState.STALE_FALLBACK, afterBleDrop.motionTelemetry.motionState)

        // Allow 260 ms exhaust release gate to complete, then verify silence (exact 0 in PCM16 stereo).
        renderRms(coordinator.synthEngine, blocks = 35)
        assertTrue(
            "Expected float residual < 1e-6 after stale release",
            renderMaxAbs(coordinator.synthEngine, blocks = 10) < 1e-6f,
        )
        val stereoPcm = ShortArray(BLOCK_FRAMES * 2)
        repeat(5) {
            coordinator.synthEngine.renderBlockStereo(stereoPcm, BLOCK_FRAMES)
            assertTrue(
                "Expected exact 0 PCM16 on both L and R channels during stale silence",
                stereoPcm.all { it == 0.toShort() },
            )
        }
        coordinator.stop()

        // Contrast: GPS-only ride (BLE disabled) still shuts down on mid-ride GPS provider disable.
        shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        coordinator.updateAudioSettings(AudioControlSettings(bleCscEnabled = false))
        assertEquals(SessionError.NONE, coordinator.start(RideMode.GPS_RIDE))
        shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, false)
        shadowOf(Looper.getMainLooper()).idle()
        val gpsOnlyAfterDisable = coordinator.telemetry.value
        assertFalse(gpsOnlyAfterDisable.isRunning)
        assertEquals(SessionError.GPS_PROVIDER_DISABLED, gpsOnlyAfterDisable.sessionError)
    }

    private fun createCoordinator(
        scope: TestScope,
        dispatcher: TestDispatcher,
        bleCscAdapter: AndroidBleCscAdapter? = null,
        clock: MonotonicClock,
    ): RideSessionCoordinator {
        val deps = RideSessionDependencies(
            gpsAdapter = AndroidGpsLocationAdapter(app, clock, locationManager),
            imuAdapter = AndroidImuSensorAdapter(app, clock, sensorManager),
            exhaustSynthEngine = ExhaustSynthEngine(),
            clock = clock,
            bleCscAdapter = bleCscAdapter,
        )
        return RideSessionCoordinator(deps, scope, dispatcher)
    }

    private fun createCoordinator(
        scope: TestScope,
        dispatcher: TestDispatcher,
        clock: MonotonicClock,
        bleCscAdapter: AndroidBleCscAdapter? = null,
    ): RideSessionCoordinator = createCoordinator(scope, dispatcher, bleCscAdapter, clock)

    private fun buildCscPayload(cumulativeRevs: Long, eventTime1024: Int): ByteArray = byteArrayOf(
        0x01,
        (cumulativeRevs and 0xFFL).toByte(),
        ((cumulativeRevs ushr 8) and 0xFFL).toByte(),
        ((cumulativeRevs ushr 16) and 0xFFL).toByte(),
        ((cumulativeRevs ushr 24) and 0xFFL).toByte(),
        (eventTime1024 and 0xFF).toByte(),
        ((eventTime1024 ushr 8) and 0xFF).toByte(),
    )

    private class TestBleScanner : BleCscScanner {
        override fun startScan(
            serviceUuid: UUID,
            onCandidate: (BleCscDeviceCandidate) -> Unit,
            onFailure: (Int) -> Unit,
        ): Boolean = true

        override fun stopScan() = Unit
    }

    private class TestBleGattConnection(
        override val transport: Int,
    ) : BleCscGattConnection {
        override fun discoverServices(): Boolean = true
        override fun enableNotifications(
            serviceUuid: UUID,
            characteristicUuid: UUID,
            cccdUuid: UUID,
        ): Boolean = true
        override fun disconnect() = Unit
        override fun close() = Unit
    }

    private data class RecordedBleSession(
        val device: BluetoothDevice,
        val transport: Int,
        val events: BleCscGattEvents,
        val connection: TestBleGattConnection,
    )

    private class TestBleGattConnector : BleCscGattConnector {
        val sessions = mutableListOf<RecordedBleSession>()

        override fun connect(
            context: Context,
            device: BluetoothDevice,
            transport: Int,
            events: BleCscGattEvents,
        ): BleCscGattConnection {
            val connection = TestBleGattConnection(transport)
            sessions.add(RecordedBleSession(device, transport, events, connection))
            return connection
        }
    }

    internal companion object {
        const val STEP_20MS_NANOS = 20_000_000L
        const val BLOCK_FRAMES = 480

        fun renderRms(engine: ExhaustSynthEngine, blocks: Int): Float {
            val buffer = FloatArray(BLOCK_FRAMES)
            var sumSq = 0.0
            var totalSamples = 0
            repeat(blocks) {
                engine.renderBlockFloat(buffer, BLOCK_FRAMES)
                for (s in buffer) {
                    sumSq += (s * s).toDouble()
                }
                totalSamples += BLOCK_FRAMES
            }
            return sqrt(sumSq / totalSamples.toDouble()).toFloat()
        }

        fun renderMaxAbs(engine: ExhaustSynthEngine, blocks: Int): Float {
            val buffer = FloatArray(BLOCK_FRAMES)
            var peak = 0f
            repeat(blocks) {
                engine.renderBlockFloat(buffer, BLOCK_FRAMES)
                for (s in buffer) {
                    val a = abs(s)
                    if (a > peak) peak = a
                }
            }
            return peak
        }
    }
}
