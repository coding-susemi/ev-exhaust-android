package com.evexhaust.android.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.avas.core.fusion.BleCscDecoder
import com.avas.core.telemetry.MonotonicClock
import com.avas.core.telemetry.RawBleCscMeasurement
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

data class BleCscDeviceCandidate(
    val address: String,
    val name: String?,
    val rssi: Int,
)

sealed interface BleCscConnectionState {
    data object Disconnected : BleCscConnectionState
    data object PermissionMissing : BleCscConnectionState
    data object BluetoothDisabled : BleCscConnectionState
    data object BluetoothUnavailable : BleCscConnectionState
    data object Scanning : BleCscConnectionState
    data class Connecting(val address: String) : BleCscConnectionState
    data class Connected(val address: String) : BleCscConnectionState
    data class Error(val reason: String, val address: String? = null) : BleCscConnectionState
}

sealed interface BleCscActionResult {
    data object Started : BleCscActionResult
    data object PermissionMissing : BleCscActionResult
    data object BluetoothDisabled : BleCscActionResult
    data object BluetoothUnavailable : BleCscActionResult
    data class InvalidAddress(val address: String) : BleCscActionResult
    data class Error(val reason: String) : BleCscActionResult
}

interface BleCscScanner {
    fun startScan(
        serviceUuid: UUID,
        onCandidate: (BleCscDeviceCandidate) -> Unit,
        onFailure: (Int) -> Unit,
    ): Boolean

    fun stopScan()
}

interface BleCscGattEvents {
    fun onConnectionStateChange(status: Int, newState: Int)
    fun onServicesDiscovered(status: Int)
    fun onDescriptorWrite(descriptorUuid: UUID, status: Int)
    fun onCharacteristicChanged(characteristicUuid: UUID, value: ByteArray?)
}

interface BleCscGattConnection {
    val transport: Int
    fun discoverServices(): Boolean
    fun enableNotifications(
        serviceUuid: UUID,
        characteristicUuid: UUID,
        cccdUuid: UUID,
    ): Boolean

    fun disconnect()
    fun close()
}

fun interface BleCscGattConnector {
    fun connect(
        context: Context,
        device: BluetoothDevice,
        transport: Int,
        events: BleCscGattEvents,
    ): BleCscGattConnection?
}

/**
 * Foreground-only Android BLE Cycling Speed and Cadence (CSC, 0x1816 / 0x2A5B) adapter.
 * Connects via BluetoothDevice.TRANSPORT_LE only while a ride session is active and guards
 * all GATT callbacks with a monotonic generation counter so stale callbacks are discarded.
 */
class AndroidBleCscAdapter(
    private val context: Context,
    private val clock: MonotonicClock = AndroidMonotonicClock(),
    private val bluetoothManager: BluetoothManager? = context.getSystemService(BluetoothManager::class.java),
    private val scannerFactory: (BluetoothAdapter) -> BleCscScanner = { adapter ->
        AndroidBleCscScanner(adapter)
    },
    private val gattConnector: BleCscGattConnector = AndroidBleCscGattConnector(),
    private val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT },
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
    private val scanTimeoutMs: Long = SCAN_TIMEOUT_MS,
) {
    private val lock = Any()
    private val generation = AtomicLong(0L)
    private val scanGeneration = AtomicLong(0L)

    private val _scannedDevices = MutableStateFlow<List<BleCscDeviceCandidate>>(emptyList())
    val scannedDevices: StateFlow<List<BleCscDeviceCandidate>> = _scannedDevices.asStateFlow()

    private val _connectionState = MutableStateFlow<BleCscConnectionState>(BleCscConnectionState.Disconnected)
    val connectionState: StateFlow<BleCscConnectionState> = _connectionState.asStateFlow()

    private val discoveredByAddress = LinkedHashMap<String, BleCscDeviceCandidate>()

    private var activeScanner: BleCscScanner? = null
    private var activeScanTimeoutRunnable: Runnable? = null
    private var activeConnection: BleCscGattConnection? = null
    private var activeAddress: String? = null
    private var activeOnMeasurement: ((RawBleCscMeasurement) -> Unit)? = null

    val currentGeneration: Long
        get() = generation.get()

    val isScanning: Boolean
        get() = synchronized(lock) { activeScanner != null }

    val isConnected: Boolean
        get() = _connectionState.value is BleCscConnectionState.Connected

    fun requiredPermissions(sdkInt: Int = sdkIntProvider()): List<String> =
        if (sdkInt >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
            )
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun hasRequiredPermissions(sdkInt: Int = sdkIntProvider()): Boolean =
        requiredPermissions(sdkInt).all { permission ->
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }

    fun startScan(): BleCscActionResult {
        if (!hasRequiredPermissions()) {
            _connectionState.value = BleCscConnectionState.PermissionMissing
            return BleCscActionResult.PermissionMissing
        }

        val adapter = resolveBluetoothAdapter()
        if (adapter == null) {
            _connectionState.value = BleCscConnectionState.BluetoothUnavailable
            return BleCscActionResult.BluetoothUnavailable
        }
        if (!isAdapterEnabled(adapter)) {
            _connectionState.value = BleCscConnectionState.BluetoothDisabled
            return BleCscActionResult.BluetoothDisabled
        }

        stopScanInternal(resetScanningState = false)

        val currentScanGen = scanGeneration.incrementAndGet()
        synchronized(lock) {
            discoveredByAddress.clear()
        }
        _scannedDevices.value = emptyList()

        val scanner = scannerFactory(adapter)
        val timeoutRunnable = Runnable {
            if (scanGeneration.get() == currentScanGen) {
                stopScan()
            }
        }

        synchronized(lock) {
            activeScanner = scanner
            activeScanTimeoutRunnable = timeoutRunnable
        }
        _connectionState.value = BleCscConnectionState.Scanning

        val started = try {
            scanner.startScan(
                serviceUuid = CSC_SERVICE_UUID,
                onCandidate = { candidate ->
                    if (scanGeneration.get() != currentScanGen) return@startScan
                    recordDiscoveredCandidate(candidate)
                },
                onFailure = { errorCode ->
                    if (scanGeneration.get() != currentScanGen) return@startScan
                    stopScanInternal(resetScanningState = false)
                    _connectionState.value = BleCscConnectionState.Error("BLE scan failed ($errorCode)")
                },
            )
        } catch (_: SecurityException) {
            stopScanInternal(resetScanningState = false)
            _connectionState.value = BleCscConnectionState.PermissionMissing
            return BleCscActionResult.PermissionMissing
        } catch (t: RuntimeException) {
            stopScanInternal(resetScanningState = false)
            val reason = t.message ?: "BLE scan failed"
            _connectionState.value = BleCscConnectionState.Error(reason)
            return BleCscActionResult.Error(reason)
        }

        if (!started) {
            stopScanInternal(resetScanningState = false)
            _connectionState.value = BleCscConnectionState.Error("BLE scanner unavailable")
            return BleCscActionResult.Error("BLE scanner unavailable")
        }

        mainHandler.postDelayed(timeoutRunnable, scanTimeoutMs.coerceAtLeast(1L))
        return BleCscActionResult.Started
    }

    fun stopScan() {
        stopScanInternal(resetScanningState = true)
    }

    @SuppressLint("MissingPermission")
    fun connect(
        address: String,
        onMeasurement: (RawBleCscMeasurement) -> Unit,
    ): BleCscActionResult {
        if (!hasRequiredPermissions()) {
            _connectionState.value = BleCscConnectionState.PermissionMissing
            return BleCscActionResult.PermissionMissing
        }

        val adapter = resolveBluetoothAdapter()
        if (adapter == null) {
            _connectionState.value = BleCscConnectionState.BluetoothUnavailable
            return BleCscActionResult.BluetoothUnavailable
        }
        if (!isAdapterEnabled(adapter)) {
            _connectionState.value = BleCscConnectionState.BluetoothDisabled
            return BleCscActionResult.BluetoothDisabled
        }

        val normalizedAddress = address.trim().uppercase(Locale.US)
        val device = try {
            if (normalizedAddress.isEmpty()) {
                throw IllegalArgumentException("Empty BLE address")
            }
            adapter.getRemoteDevice(normalizedAddress)
        } catch (_: IllegalArgumentException) {
            _connectionState.value = BleCscConnectionState.Error("Invalid BLE address", normalizedAddress)
            return BleCscActionResult.InvalidAddress(address)
        }

        stopScanInternal(resetScanningState = false)

        val previousConnection = detachActiveConnection()
        closeQuietly(previousConnection, callDisconnectFirst = true)

        val gen = generation.incrementAndGet()
        synchronized(lock) {
            activeAddress = normalizedAddress
            activeOnMeasurement = onMeasurement
        }
        _connectionState.value = BleCscConnectionState.Connecting(normalizedAddress)

        val events = createGattEvents(gen = gen, address = normalizedAddress)

        val connection = try {
            gattConnector.connect(
                context = context,
                device = device,
                transport = BluetoothDevice.TRANSPORT_LE,
                events = events,
            )
        } catch (_: SecurityException) {
            clearIfCurrentGeneration(gen)
            _connectionState.value = BleCscConnectionState.PermissionMissing
            return BleCscActionResult.PermissionMissing
        } catch (t: RuntimeException) {
            clearIfCurrentGeneration(gen)
            val reason = t.message ?: "BLE GATT connect failed"
            _connectionState.value = BleCscConnectionState.Error(reason, normalizedAddress)
            return BleCscActionResult.Error(reason)
        }

        if (connection == null) {
            clearIfCurrentGeneration(gen)
            _connectionState.value = BleCscConnectionState.Error("Unable to open BLE GATT connection", normalizedAddress)
            return BleCscActionResult.Error("Unable to open BLE GATT connection")
        }

        val accepted = synchronized(lock) {
            if (generation.get() == gen) {
                activeConnection = connection
                true
            } else {
                false
            }
        }
        if (!accepted) {
            closeQuietly(connection, callDisconnectFirst = true)
            return BleCscActionResult.Error("Connection superseded")
        }

        return BleCscActionResult.Started
    }

    fun disconnect() {
        stopScanInternal(resetScanningState = false)
        generation.incrementAndGet()
        val connectionToClose = detachActiveConnection()
        closeQuietly(connectionToClose, callDisconnectFirst = true)
        _connectionState.value = BleCscConnectionState.Disconnected
    }

    private fun createGattEvents(gen: Long, address: String): BleCscGattEvents = object : BleCscGattEvents {
        override fun onConnectionStateChange(status: Int, newState: Int) {
            if (gen != generation.get()) return

            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                val conn = synchronized(lock) {
                    if (gen == generation.get()) activeConnection else null
                } ?: return

                val discoveryStarted = try {
                    conn.discoverServices()
                } catch (_: SecurityException) {
                    failActiveGeneration(gen, BleCscConnectionState.PermissionMissing)
                    return
                } catch (t: RuntimeException) {
                    failActiveGeneration(
                        gen,
                        BleCscConnectionState.Error(t.message ?: "Service discovery failed", address),
                    )
                    return
                }

                if (!discoveryStarted) {
                    failActiveGeneration(
                        gen,
                        BleCscConnectionState.Error("Failed to start GATT service discovery", address),
                    )
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                val nextState = if (status == BluetoothGatt.GATT_SUCCESS) {
                    BleCscConnectionState.Disconnected
                } else {
                    BleCscConnectionState.Error("GATT disconnected (status=$status)", address)
                }
                failActiveGeneration(gen, nextState)
            }
        }

        override fun onServicesDiscovered(status: Int) {
            if (gen != generation.get()) return

            if (status != BluetoothGatt.GATT_SUCCESS) {
                failActiveGeneration(
                    gen,
                    BleCscConnectionState.Error("GATT service discovery failed (status=$status)", address),
                )
                return
            }

            val conn = synchronized(lock) {
                if (gen == generation.get()) activeConnection else null
            } ?: return

            val enabled = try {
                conn.enableNotifications(
                    serviceUuid = CSC_SERVICE_UUID,
                    characteristicUuid = CSC_MEASUREMENT_CHARACTERISTIC_UUID,
                    cccdUuid = CLIENT_CHARACTERISTIC_CONFIG_UUID,
                )
            } catch (_: SecurityException) {
                failActiveGeneration(gen, BleCscConnectionState.PermissionMissing)
                return
            } catch (t: RuntimeException) {
                failActiveGeneration(
                    gen,
                    BleCscConnectionState.Error(t.message ?: "Failed to enable CSC notifications", address),
                )
                return
            }

            if (!enabled) {
                failActiveGeneration(
                    gen,
                    BleCscConnectionState.Error("CSC 0x1816/0x2A5B/0x2902 setup failed", address),
                )
                return
            }

            if (gen == generation.get()) {
                _connectionState.value = BleCscConnectionState.Connected(address)
            }
        }

        override fun onDescriptorWrite(descriptorUuid: UUID, status: Int) {
            if (gen != generation.get()) return
            if (descriptorUuid != CLIENT_CHARACTERISTIC_CONFIG_UUID) return

            if (status == BluetoothGatt.GATT_SUCCESS) {
                _connectionState.value = BleCscConnectionState.Connected(address)
            } else {
                failActiveGeneration(
                    gen,
                    BleCscConnectionState.Error("CCCD write failed (status=$status)", address),
                )
            }
        }

        override fun onCharacteristicChanged(characteristicUuid: UUID, value: ByteArray?) {
            if (gen != generation.get()) return
            if (characteristicUuid != CSC_MEASUREMENT_CHARACTERISTIC_UUID) return
            val bytes = value ?: return
            val measurement = BleCscDecoder.parseCscMeasurementPayload(bytes, clock.nowNanos()) ?: return
            val callback = synchronized(lock) {
                if (gen == generation.get()) activeOnMeasurement else null
            } ?: return
            callback(measurement)
        }
    }

    private fun failActiveGeneration(gen: Long, targetState: BleCscConnectionState) {
        val connectionToClose = synchronized(lock) {
            if (gen != generation.get()) return
            val conn = activeConnection
            activeConnection = null
            activeAddress = null
            activeOnMeasurement = null
            conn
        }
        closeQuietly(connectionToClose, callDisconnectFirst = false)
        if (gen == generation.get()) {
            _connectionState.value = targetState
        }
    }

    private fun clearIfCurrentGeneration(gen: Long) {
        synchronized(lock) {
            if (gen == generation.get()) {
                activeConnection = null
                activeAddress = null
                activeOnMeasurement = null
            }
        }
    }

    private fun detachActiveConnection(): BleCscGattConnection? = synchronized(lock) {
        val conn = activeConnection
        activeConnection = null
        activeAddress = null
        activeOnMeasurement = null
        conn
    }

    private fun stopScanInternal(resetScanningState: Boolean) {
        scanGeneration.incrementAndGet()
        val (scannerToStop, runnableToRemove) = synchronized(lock) {
            val scanner = activeScanner
            val runnable = activeScanTimeoutRunnable
            activeScanner = null
            activeScanTimeoutRunnable = null
            scanner to runnable
        }
        if (runnableToRemove != null) {
            mainHandler.removeCallbacks(runnableToRemove)
        }
        if (scannerToStop != null) {
            try {
                scannerToStop.stopScan()
            } catch (_: SecurityException) {
            } catch (_: RuntimeException) {
            }
        }
        if (resetScanningState && _connectionState.value == BleCscConnectionState.Scanning) {
            _connectionState.value = BleCscConnectionState.Disconnected
        }
    }

    private fun recordDiscoveredCandidate(candidate: BleCscDeviceCandidate) {
        val normalizedAddress = candidate.address.trim().uppercase(Locale.US)
        if (normalizedAddress.isEmpty()) return
        val normalizedName = candidate.name?.trim()?.takeIf { it.isNotEmpty() }

        val updatedList = synchronized(lock) {
            val existing = discoveredByAddress[normalizedAddress]
            val merged = BleCscDeviceCandidate(
                address = normalizedAddress,
                name = normalizedName ?: existing?.name,
                rssi = candidate.rssi,
            )
            discoveredByAddress[normalizedAddress] = merged
            discoveredByAddress.values.sortedWith(
                compareByDescending<BleCscDeviceCandidate> { it.rssi }
                    .thenBy { it.address },
            )
        }
        _scannedDevices.value = updatedList
    }

    private fun resolveBluetoothAdapter(): BluetoothAdapter? = try {
        bluetoothManager?.adapter
    } catch (_: SecurityException) {
        null
    }

    private fun isAdapterEnabled(adapter: BluetoothAdapter): Boolean = try {
        adapter.isEnabled
    } catch (_: SecurityException) {
        false
    }

    private fun closeQuietly(connection: BleCscGattConnection?, callDisconnectFirst: Boolean) {
        if (connection == null) return
        if (callDisconnectFirst) {
            try {
                connection.disconnect()
            } catch (_: SecurityException) {
            } catch (_: RuntimeException) {
            }
        }
        try {
            connection.close()
        } catch (_: SecurityException) {
        } catch (_: RuntimeException) {
        }
    }

    companion object {
        val CSC_SERVICE_UUID: UUID = UUID.fromString("00001816-0000-1000-8000-00805f9b34fb")
        val CSC_MEASUREMENT_CHARACTERISTIC_UUID: UUID =
            UUID.fromString("00002a5b-0000-1000-8000-00805f9b34fb")
        val CLIENT_CHARACTERISTIC_CONFIG_UUID: UUID =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val SCAN_TIMEOUT_MS: Long = 12_000L

        internal fun createBluetoothGattCallback(
            events: BleCscGattEvents,
            sdkInt: Int = Build.VERSION.SDK_INT,
        ): BluetoothGattCallback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                events.onConnectionStateChange(status, newState)
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                events.onServicesDiscovered(status)
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                events.onDescriptorWrite(descriptor.uuid, status)
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                events.onCharacteristicChanged(characteristic.uuid, value)
            }

            @Suppress("DEPRECATION")
            @Deprecated("Deprecated in Java")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                if (sdkInt >= Build.VERSION_CODES.TIRAMISU) return
                events.onCharacteristicChanged(characteristic.uuid, characteristic.value)
            }
        }
    }
}

private class AndroidBleCscScanner(
    private val adapter: BluetoothAdapter,
) : BleCscScanner {
    private var activeCallback: ScanCallback? = null

    @SuppressLint("MissingPermission")
    override fun startScan(
        serviceUuid: UUID,
        onCandidate: (BleCscDeviceCandidate) -> Unit,
        onFailure: (Int) -> Unit,
    ): Boolean {
        val scanner = adapter.bluetoothLeScanner ?: return false
        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(serviceUuid))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                emitResult(result, onCandidate)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                for (result in results) {
                    emitResult(result, onCandidate)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                onFailure(errorCode)
            }
        }
        activeCallback = callback
        scanner.startScan(listOf(filter), settings, callback)
        return true
    }

    @SuppressLint("MissingPermission")
    override fun stopScan() {
        val callback = activeCallback ?: return
        activeCallback = null
        adapter.bluetoothLeScanner?.stopScan(callback)
    }

    @SuppressLint("MissingPermission")
    private fun emitResult(
        result: ScanResult,
        onCandidate: (BleCscDeviceCandidate) -> Unit,
    ) {
        val device = result.device ?: return
        val address = device.address ?: return
        val name = try {
            device.name ?: result.scanRecord?.deviceName
        } catch (_: SecurityException) {
            result.scanRecord?.deviceName
        }
        onCandidate(
            BleCscDeviceCandidate(
                address = address,
                name = name,
                rssi = result.rssi,
            ),
        )
    }
}

internal class AndroidBleCscGattConnector(
    private val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT },
) : BleCscGattConnector {
    @SuppressLint("MissingPermission")
    override fun connect(
        context: Context,
        device: BluetoothDevice,
        transport: Int,
        events: BleCscGattEvents,
    ): BleCscGattConnection? {
        val sdkInt = sdkIntProvider()
        val callback = AndroidBleCscAdapter.createBluetoothGattCallback(events, sdkInt)
        val gatt = device.connectGatt(context, false, callback, transport) ?: return null
        return AndroidBleCscGattConnection(gatt = gatt, transport = transport, sdkInt = sdkInt)
    }
}

private class AndroidBleCscGattConnection(
    private val gatt: BluetoothGatt,
    override val transport: Int,
    private val sdkInt: Int,
) : BleCscGattConnection {
    @SuppressLint("MissingPermission")
    override fun discoverServices(): Boolean = gatt.discoverServices()

    @SuppressLint("MissingPermission")
    override fun enableNotifications(
        serviceUuid: UUID,
        characteristicUuid: UUID,
        cccdUuid: UUID,
    ): Boolean {
        val service = gatt.getService(serviceUuid) ?: return false
        val characteristic = service.getCharacteristic(characteristicUuid) ?: return false
        if (!gatt.setCharacteristicNotification(characteristic, true)) return false
        val cccd = characteristic.getDescriptor(cccdUuid) ?: return false
        return writeCccdEnableNotification(gatt, cccd, sdkInt)
    }

    @SuppressLint("MissingPermission")
    override fun disconnect() {
        gatt.disconnect()
    }

    @SuppressLint("MissingPermission")
    override fun close() {
        gatt.close()
    }
}

@SuppressLint("MissingPermission")
internal fun writeCccdEnableNotification(
    gatt: BluetoothGatt,
    cccd: BluetoothGattDescriptor,
    sdkInt: Int = Build.VERSION.SDK_INT,
): Boolean = if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
    gatt.writeDescriptor(
        cccd,
        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE,
    ) == BluetoothStatusCodes.SUCCESS
} else {
    @Suppress("DEPRECATION")
    cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
    @Suppress("DEPRECATION")
    gatt.writeDescriptor(cccd)
}
