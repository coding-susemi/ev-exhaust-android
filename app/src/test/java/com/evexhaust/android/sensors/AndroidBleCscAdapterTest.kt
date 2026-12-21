package com.evexhaust.android.sensors

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.RawBleCscMeasurement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidBleCscAdapterTest {

    private lateinit var app: Application
    private lateinit var bluetoothManager: BluetoothManager
    private lateinit var bluetoothAdapter: BluetoothAdapter
    private var fakeNowNanos: Long = 12_345_678_900L
    private val fakeClock = MonotonicClock { fakeNowNanos }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        bluetoothManager = app.getSystemService(BluetoothManager::class.java)
        bluetoothAdapter = bluetoothManager.adapter
        shadowOf(bluetoothAdapter).setEnabled(true)
    }

    @Test
    @Config(sdk = [35])
    fun api35HappyPathPermissionScanConnectNotifyAndDisconnect() {
        assertEquals(35, Build.VERSION.SDK_INT)

        val fakeScanner = FakeBleCscScanner()
        val fakeConnector = FakeBleCscGattConnector()
        val adapter = createAdapter(fakeScanner, fakeConnector)

        assertEquals(
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT),
            adapter.requiredPermissions(),
        )

        // Fine location alone is not enough on API 35.
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertFalse(adapter.hasRequiredPermissions())
        assertEquals(BleCscActionResult.PermissionMissing, adapter.startScan())
        assertEquals(BleCscConnectionState.PermissionMissing, adapter.connectionState.value)

        // Grant API 31+ Bluetooth permissions.
        shadowOf(app).grantPermissions(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
        assertTrue(adapter.hasRequiredPermissions())

        // Bounded 12s foreground scan.
        assertEquals(BleCscActionResult.Started, adapter.startScan())
        assertTrue(adapter.isScanning)
        assertEquals(BleCscConnectionState.Scanning, adapter.connectionState.value)
        assertEquals(AndroidBleCscAdapter.CSC_SERVICE_UUID, fakeScanner.lastServiceUuid)

        fakeScanner.emitCandidate(BleCscDeviceCandidate("aa:bb:cc:dd:ee:02", "Wheel B", -72))
        fakeScanner.emitCandidate(BleCscDeviceCandidate("aa:bb:cc:dd:ee:01", "Wheel A", -55))
        fakeScanner.emitCandidate(BleCscDeviceCandidate("aa:bb:cc:dd:ee:01", null, -51))

        val candidates = adapter.scannedDevices.value
        assertEquals(2, candidates.size)
        assertEquals("AA:BB:CC:DD:EE:01", candidates[0].address)
        assertEquals("Wheel A", candidates[0].name)
        assertEquals(-51, candidates[0].rssi)
        assertEquals("AA:BB:CC:DD:EE:02", candidates[1].address)

        // Advancing main looper by 12 seconds stops the bounded scan cleanly.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(AndroidBleCscAdapter.SCAN_TIMEOUT_MS))
        assertFalse(adapter.isScanning)
        assertEquals(1, fakeScanner.stopCount)
        assertEquals(BleCscConnectionState.Disconnected, adapter.connectionState.value)
        assertEquals(2, adapter.scannedDevices.value.size)

        // GATT connect via TRANSPORT_LE.
        val received = mutableListOf<RawBleCscMeasurement>()
        val connectResult = adapter.connect("aa:bb:cc:dd:ee:01") { received.add(it) }
        assertEquals(BleCscActionResult.Started, connectResult)
        assertEquals(BleCscConnectionState.Connecting("AA:BB:CC:DD:EE:01"), adapter.connectionState.value)

        val session = fakeConnector.sessions.single()
        assertEquals(BluetoothDevice.TRANSPORT_LE, session.transport)
        assertEquals("AA:BB:CC:DD:EE:01", session.device.address)

        // Exercise real Android BluetoothGattCallback API 33+ dispatch path.
        val gattCallback = AndroidBleCscAdapter.createBluetoothGattCallback(session.events, sdkInt = 35)
        val realGatt = session.device.connectGatt(app, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        assertNotNull(realGatt)

        gattCallback.onConnectionStateChange(realGatt!!, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        assertEquals(1, session.connection.discoverServicesCount)

        gattCallback.onServicesDiscovered(realGatt, BluetoothGatt.GATT_SUCCESS)
        assertEquals(1, session.connection.enableNotificationsCount)
        assertEquals(AndroidBleCscAdapter.CSC_SERVICE_UUID, session.connection.enabledServiceUuid)
        assertEquals(
            AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID,
            session.connection.enabledCharacteristicUuid,
        )
        assertEquals(
            AndroidBleCscAdapter.CLIENT_CHARACTERISTIC_CONFIG_UUID,
            session.connection.enabledCccdUuid,
        )
        assertEquals(BleCscConnectionState.Connected("AA:BB:CC:DD:EE:01"), adapter.connectionState.value)
        assertTrue(adapter.isConnected)

        val cscCharacteristic = BluetoothGattCharacteristic(
            AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            0,
        )
        val payload = buildWheelMeasurementPayload(cumulativeRevs = 1025L, eventTime1024 = 2048)

        // API 33+ 3-arg callback delivers parsed measurement.
        gattCallback.onCharacteristicChanged(realGatt, cscCharacteristic, payload)
        assertEquals(1, received.size)
        assertEquals(
            RawBleCscMeasurement(
                timestampNanos = fakeNowNanos,
                cumulativeWheelRevolutions = 1025L,
                lastWheelEventTime1024 = 2048,
            ),
            received.single(),
        )

        // Legacy 2-arg callback must NOT double-deliver on API 33+.
        @Suppress("DEPRECATION")
        cscCharacteristic.value = payload
        @Suppress("DEPRECATION")
        gattCallback.onCharacteristicChanged(realGatt, cscCharacteristic)
        assertEquals(1, received.size)

        // disconnect() calls gatt.disconnect() + gatt.close() and advances generation.
        val genBeforeDisconnect = adapter.currentGeneration
        adapter.disconnect()
        assertEquals(genBeforeDisconnect + 1L, adapter.currentGeneration)
        assertEquals(1, session.connection.disconnectCount)
        assertEquals(1, session.connection.closeCount)
        assertEquals(BleCscConnectionState.Disconnected, adapter.connectionState.value)
        assertFalse(adapter.isConnected)
    }

    @Test
    @Config(sdk = [30])
    fun api30HappyPathFineLocationBranchLegacyCallbackAndDisconnect() {
        assertEquals(30, Build.VERSION.SDK_INT)

        val fakeScanner = FakeBleCscScanner()
        val fakeConnector = FakeBleCscGattConnector()
        val adapter = createAdapter(fakeScanner, fakeConnector)

        assertEquals(listOf(Manifest.permission.ACCESS_FINE_LOCATION), adapter.requiredPermissions())

        // Without ACCESS_FINE_LOCATION -> PermissionMissing without crash.
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertFalse(adapter.hasRequiredPermissions())
        assertEquals(BleCscActionResult.PermissionMissing, adapter.startScan())
        assertEquals(BleCscConnectionState.PermissionMissing, adapter.connectionState.value)

        // Grant ACCESS_FINE_LOCATION only (no API 31+ BT permissions needed on API 30).
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertTrue(adapter.hasRequiredPermissions())

        assertEquals(BleCscActionResult.Started, adapter.startScan())
        assertTrue(adapter.isScanning)
        fakeScanner.emitCandidate(BleCscDeviceCandidate("11:22:33:44:55:66", "Scooter CSC", -60))
        assertEquals(1, adapter.scannedDevices.value.size)

        adapter.stopScan()
        assertFalse(adapter.isScanning)
        assertEquals(1, fakeScanner.stopCount)
        assertEquals(BleCscConnectionState.Disconnected, adapter.connectionState.value)

        val received = mutableListOf<RawBleCscMeasurement>()
        assertEquals(
            BleCscActionResult.Started,
            adapter.connect("11:22:33:44:55:66") { received.add(it) },
        )
        val session = fakeConnector.sessions.single()
        assertEquals(BluetoothDevice.TRANSPORT_LE, session.transport)

        val gattCallback = AndroidBleCscAdapter.createBluetoothGattCallback(session.events, sdkInt = 30)
        val realGatt = session.device.connectGatt(app, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        assertNotNull(realGatt)

        gattCallback.onConnectionStateChange(realGatt!!, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        assertEquals(1, session.connection.discoverServicesCount)

        gattCallback.onServicesDiscovered(realGatt, BluetoothGatt.GATT_SUCCESS)
        assertEquals(1, session.connection.enableNotificationsCount)
        assertEquals(BleCscConnectionState.Connected("11:22:33:44:55:66"), adapter.connectionState.value)

        // API 29-32 legacy 2-arg onCharacteristicChanged delivers parsed measurement.
        val cscCharacteristic = BluetoothGattCharacteristic(
            AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            0,
        )
        val payload = buildWheelMeasurementPayload(cumulativeRevs = 42L, eventTime1024 = 512)
        @Suppress("DEPRECATION")
        cscCharacteristic.value = payload
        @Suppress("DEPRECATION")
        gattCallback.onCharacteristicChanged(realGatt, cscCharacteristic)

        assertEquals(1, received.size)
        assertEquals(
            RawBleCscMeasurement(
                timestampNanos = fakeNowNanos,
                cumulativeWheelRevolutions = 42L,
                lastWheelEventTime1024 = 512,
            ),
            received.single(),
        )

        adapter.disconnect()
        assertEquals(1, session.connection.disconnectCount)
        assertEquals(1, session.connection.closeCount)
        assertEquals(BleCscConnectionState.Disconnected, adapter.connectionState.value)
    }

    @Test
    @Config(sdk = [35])
    fun missingPermissionsOrBluetoothDisabledEmitTypedStatesWithoutCrash() {
        val fakeScanner = FakeBleCscScanner()
        val fakeConnector = FakeBleCscGattConnector()
        val adapter = createAdapter(fakeScanner, fakeConnector)

        // Missing BLUETOOTH_CONNECT only -> PermissionMissing.
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_SCAN)
        shadowOf(app).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        assertEquals(BleCscActionResult.PermissionMissing, adapter.connect("AA:BB:CC:DD:EE:FF") {})
        assertEquals(BleCscConnectionState.PermissionMissing, adapter.connectionState.value)
        assertTrue(fakeConnector.sessions.isEmpty())

        // Both permissions granted, but Bluetooth OFF -> BluetoothDisabled.
        shadowOf(app).grantPermissions(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
        shadowOf(bluetoothAdapter).setEnabled(false)

        assertEquals(BleCscActionResult.BluetoothDisabled, adapter.startScan())
        assertEquals(BleCscConnectionState.BluetoothDisabled, adapter.connectionState.value)
        assertFalse(adapter.isScanning)

        assertEquals(BleCscActionResult.BluetoothDisabled, adapter.connect("AA:BB:CC:DD:EE:FF") {})
        assertEquals(BleCscConnectionState.BluetoothDisabled, adapter.connectionState.value)
        assertTrue(fakeConnector.sessions.isEmpty())

        // Absent BluetoothManager -> BluetoothUnavailable.
        val unavailableAdapter = AndroidBleCscAdapter(
            context = app,
            clock = fakeClock,
            bluetoothManager = null,
            scannerFactory = { fakeScanner },
            gattConnector = fakeConnector,
        )
        assertEquals(BleCscActionResult.BluetoothUnavailable, unavailableAdapter.startScan())
        assertEquals(BleCscConnectionState.BluetoothUnavailable, unavailableAdapter.connectionState.value)
    }

    @Test
    @Config(sdk = [35])
    fun staleGenerationCallbacksAreDiscardedAfterDisconnectAndReconnect() {
        shadowOf(app).grantPermissions(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
        val fakeScanner = FakeBleCscScanner()
        val fakeConnector = FakeBleCscGattConnector()
        val adapter = createAdapter(fakeScanner, fakeConnector)

        val gen1Received = mutableListOf<RawBleCscMeasurement>()
        assertEquals(
            BleCscActionResult.Started,
            adapter.connect("AA:BB:CC:DD:EE:01") { gen1Received.add(it) },
        )
        val session1 = fakeConnector.sessions[0]
        session1.events.onConnectionStateChange(BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        session1.events.onServicesDiscovered(BluetoothGatt.GATT_SUCCESS)
        assertEquals(BleCscConnectionState.Connected("AA:BB:CC:DD:EE:01"), adapter.connectionState.value)

        // Disconnect advances generation; stale callbacks from session1 must be ignored.
        adapter.disconnect()
        val payload = buildWheelMeasurementPayload(cumulativeRevs = 99L, eventTime1024 = 1024)
        session1.events.onConnectionStateChange(BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        session1.events.onServicesDiscovered(BluetoothGatt.GATT_SUCCESS)
        session1.events.onDescriptorWrite(AndroidBleCscAdapter.CLIENT_CHARACTERISTIC_CONFIG_UUID, BluetoothGatt.GATT_FAILURE)
        session1.events.onCharacteristicChanged(AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID, payload)

        assertEquals(BleCscConnectionState.Disconnected, adapter.connectionState.value)
        assertTrue(gen1Received.isEmpty())
        assertEquals(1, session1.connection.discoverServicesCount)
        assertEquals(1, session1.connection.enableNotificationsCount)

        // Reconnect creates generation 3; session1 callbacks remain ignored while session2 succeeds.
        val gen2Received = mutableListOf<RawBleCscMeasurement>()
        assertEquals(
            BleCscActionResult.Started,
            adapter.connect("AA:BB:CC:DD:EE:02") { gen2Received.add(it) },
        )
        val session2 = fakeConnector.sessions[1]
        session1.events.onCharacteristicChanged(AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID, payload)
        assertTrue(gen1Received.isEmpty())
        assertTrue(gen2Received.isEmpty())

        session2.events.onConnectionStateChange(BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        session2.events.onServicesDiscovered(BluetoothGatt.GATT_SUCCESS)
        session2.events.onCharacteristicChanged(AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID, payload)

        assertEquals(BleCscConnectionState.Connected("AA:BB:CC:DD:EE:02"), adapter.connectionState.value)
        assertEquals(1, gen2Received.size)
        assertEquals(99L, gen2Received.single().cumulativeWheelRevolutions)
    }

    @Test
    @Config(sdk = [35])
    fun malformedAndCrankOnlyPayloadsAreSafelyIgnoredAndRepeatedDisconnectIsIdempotent() {
        shadowOf(app).grantPermissions(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
        val fakeScanner = FakeBleCscScanner()
        val fakeConnector = FakeBleCscGattConnector()
        val adapter = createAdapter(fakeScanner, fakeConnector)

        val received = mutableListOf<RawBleCscMeasurement>()
        assertEquals(
            BleCscActionResult.Started,
            adapter.connect("AA:BB:CC:DD:EE:10") { received.add(it) },
        )
        val session = fakeConnector.sessions.single()
        session.events.onConnectionStateChange(BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
        session.events.onServicesDiscovered(BluetoothGatt.GATT_SUCCESS)

        // Null, empty, truncated, reserved-flag, crank-only (0x02), and wrong characteristic UUID payloads.
        session.events.onCharacteristicChanged(AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID, null)
        session.events.onCharacteristicChanged(AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID, byteArrayOf())
        session.events.onCharacteristicChanged(
            AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID,
            byteArrayOf(0x01, 0x01, 0x00),
        )
        session.events.onCharacteristicChanged(
            AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID,
            byteArrayOf(0x05, 0x01, 0x00, 0x00, 0x00, 0x10, 0x00),
        )
        session.events.onCharacteristicChanged(
            AndroidBleCscAdapter.CSC_MEASUREMENT_CHARACTERISTIC_UUID,
            byteArrayOf(0x02, 0x05, 0x00, 0x20, 0x00),
        )
        session.events.onCharacteristicChanged(
            UUID.fromString("00002a5c-0000-1000-8000-00805f9b34fb"),
            buildWheelMeasurementPayload(cumulativeRevs = 10L, eventTime1024 = 256),
        )

        assertTrue("Expected malformed/crank-only payloads to be ignored", received.isEmpty())
        assertEquals(BleCscConnectionState.Connected("AA:BB:CC:DD:EE:10"), adapter.connectionState.value)

        // Repeated disconnect() is idempotent and closes the GATT handle exactly once.
        adapter.disconnect()
        adapter.disconnect()
        adapter.disconnect()
        assertEquals(1, session.connection.disconnectCount)
        assertEquals(1, session.connection.closeCount)
        assertEquals(BleCscConnectionState.Disconnected, adapter.connectionState.value)
    }

    @Test
    @Config(sdk = [30])
    fun api30BluetoothDisabledAndInvalidAddressDoNotCrash() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val fakeScanner = FakeBleCscScanner()
        val fakeConnector = FakeBleCscGattConnector()
        val adapter = createAdapter(fakeScanner, fakeConnector)

        shadowOf(bluetoothAdapter).setEnabled(false)
        assertEquals(BleCscActionResult.BluetoothDisabled, adapter.startScan())
        assertEquals(BleCscConnectionState.BluetoothDisabled, adapter.connectionState.value)

        shadowOf(bluetoothAdapter).setEnabled(true)
        assertEquals(
            BleCscActionResult.InvalidAddress("not-a-mac"),
            adapter.connect("not-a-mac") {},
        )
        assertTrue(adapter.connectionState.value is BleCscConnectionState.Error)
        assertTrue(fakeConnector.sessions.isEmpty())
    }

    private fun createAdapter(
        scanner: FakeBleCscScanner,
        connector: FakeBleCscGattConnector,
    ): AndroidBleCscAdapter = AndroidBleCscAdapter(
        context = app,
        clock = fakeClock,
        bluetoothManager = bluetoothManager,
        scannerFactory = { scanner },
        gattConnector = connector,
    )

    private fun buildWheelMeasurementPayload(
        cumulativeRevs: Long,
        eventTime1024: Int,
    ): ByteArray = byteArrayOf(
        0x01,
        (cumulativeRevs and 0xFFL).toByte(),
        ((cumulativeRevs ushr 8) and 0xFFL).toByte(),
        ((cumulativeRevs ushr 16) and 0xFFL).toByte(),
        ((cumulativeRevs ushr 24) and 0xFFL).toByte(),
        (eventTime1024 and 0xFF).toByte(),
        ((eventTime1024 ushr 8) and 0xFF).toByte(),
    )

    private class FakeBleCscScanner : BleCscScanner {
        var lastServiceUuid: UUID? = null
        var stopCount: Int = 0
        private var candidateCallback: ((BleCscDeviceCandidate) -> Unit)? = null

        override fun startScan(
            serviceUuid: UUID,
            onCandidate: (BleCscDeviceCandidate) -> Unit,
            onFailure: (Int) -> Unit,
        ): Boolean {
            lastServiceUuid = serviceUuid
            candidateCallback = onCandidate
            return true
        }

        override fun stopScan() {
            stopCount++
            candidateCallback = null
        }

        fun emitCandidate(candidate: BleCscDeviceCandidate) {
            candidateCallback?.invoke(candidate)
        }
    }

    private class FakeBleCscGattConnection(
        override val transport: Int,
    ) : BleCscGattConnection {
        var discoverServicesCount: Int = 0
        var enableNotificationsCount: Int = 0
        var enabledServiceUuid: UUID? = null
        var enabledCharacteristicUuid: UUID? = null
        var enabledCccdUuid: UUID? = null
        var disconnectCount: Int = 0
        var closeCount: Int = 0

        override fun discoverServices(): Boolean {
            discoverServicesCount++
            return true
        }

        override fun enableNotifications(
            serviceUuid: UUID,
            characteristicUuid: UUID,
            cccdUuid: UUID,
        ): Boolean {
            enableNotificationsCount++
            enabledServiceUuid = serviceUuid
            enabledCharacteristicUuid = characteristicUuid
            enabledCccdUuid = cccdUuid
            return true
        }

        override fun disconnect() {
            disconnectCount++
        }

        override fun close() {
            closeCount++
        }
    }

    private data class RecordedSession(
        val device: BluetoothDevice,
        val transport: Int,
        val events: BleCscGattEvents,
        val connection: FakeBleCscGattConnection,
    )

    private class FakeBleCscGattConnector : BleCscGattConnector {
        val sessions = mutableListOf<RecordedSession>()

        override fun connect(
            context: Context,
            device: BluetoothDevice,
            transport: Int,
            events: BleCscGattEvents,
        ): BleCscGattConnection {
            val connection = FakeBleCscGattConnection(transport)
            sessions.add(RecordedSession(device, transport, events, connection))
            return connection
        }
    }
}
