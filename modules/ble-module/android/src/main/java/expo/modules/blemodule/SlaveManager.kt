package expo.modules.blemodule

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.bluetooth.le.ScanFilter
import android.os.Build
import android.os.ParcelUuid
import expo.modules.kotlin.Promise
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.*

@SuppressLint("MissingPermission")
class SlaveManager(
        private val bluetoothAdapter: BluetoothAdapter?,
        private val eventEmitter: (String, Map<String, Any>) -> Unit
) {
    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("0000180D-0000-1000-8000-00805f9b34fb")
        const val MANUFACTURER_ID = 0xFFFF
        const val BURST_DURATION_MS = 100L
        const val SCAN_TIMEOUT_MS = 2000L
    }

    private var advertisingSetCallback: AdvertisingSetCallback? = null
    private var scanCallback: ScanCallback? = null
    private var loopJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default + Job())

    private var masterSessionId: UUID? = null
    private var myIdHash: ByteArray? = null
    private var myIndex: Int = -1

    fun startSlaveFlow(
            sessionIdStr: String,
            myIdHashStr: String,
            bitmapIndex: Int,
            promise: Promise
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                        bluetoothAdapter?.isLeExtendedAdvertisingSupported != true
        ) {
            promise.reject("ERR_UNSUPPORTED", "Extended advertising not supported", null)
            return
        }

        try {
            masterSessionId = UUID.fromString(sessionIdStr)
            myIdHash = myIdHashStr.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            if (myIdHash!!.size != 32)
                    throw IllegalArgumentException("Hash must be 32 bytes (64 hex chars)")
            myIndex = bitmapIndex
        } catch (e: Exception) {
            promise.reject("ERR_ARGS", "Invalid arguments: ${e.message}", e)
            return
        }

        promise.resolve(true)
        eventEmitter("onLog", mapOf("message" to "Slave Flow started"))
        startRetryLoop()
    }

    fun stopSlaveFlow(promise: Promise) {
        loopJob?.cancel()
        loopJob = null
        stopScanningAndAdvertising()
        promise.resolve(true)
    }

    private fun startRetryLoop() {
        loopJob =
                scope.launch {
                    while (isActive) {
                        val delayMs =
                        (Math.random() * 2000).toLong() +
                        (Math.random() * myIndex * 100).toLong()
                        eventEmitter("onLog", mapOf("message" to "Slave retrying in $delayMs ms"))
                        delay(delayMs)

                        // 1. Advertise 3 times (approx 60-80ms)
                        eventEmitter("onLog", mapOf("message" to "Slave starting burst"))
                        advertiseBurst()

                        // Wait for burst to finish and master to process
                        delay(200)

                        // 2. Scan for master ACK
                        eventEmitter("onLog", mapOf("message" to "Slave scanning for ACK"))
                        val acked = scanForMasterAck()

                        if (acked) {
                            eventEmitter("onSlaveAcked", mapOf("index" to myIndex))
                            break
                        } else {
                            eventEmitter("onLog", mapOf("message" to "Slave did not receive ACK"))
                            delay((Math.random() * 1000).toLong())
                        }
                    }
                    stopScanningAndAdvertising()
                }
    }

    private suspend fun advertiseBurst() {
        val advertiser = bluetoothAdapter?.bluetoothLeAdvertiser ?: return

        val parameters =
                AdvertisingSetParameters.Builder()
                        .setLegacyMode(false)
                        .setConnectable(false)
                        .setInterval(AdvertisingSetParameters.INTERVAL_MIN) // Fastest possible
                        .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
                        .build()

        val buffer = ByteBuffer.allocate(32) // 32 bytes SHA256
        buffer.put(myIdHash!!)

        val data =
                AdvertiseData.Builder()
                        .setIncludeDeviceName(false)
                        .addServiceUuid(ParcelUuid(SERVICE_UUID))
                        .addManufacturerData(MANUFACTURER_ID, buffer.array())
                        .build()

        advertisingSetCallback = object : AdvertisingSetCallback() {}
        advertiser.startAdvertisingSet(parameters, data, null, null, null, advertisingSetCallback)

        // Let it run for ~100ms to send around 3-4 packets
        delay(BURST_DURATION_MS)

        advertiser.stopAdvertisingSet(advertisingSetCallback)
        advertisingSetCallback = null
    }

    private suspend fun scanForMasterAck(): Boolean = suspendCancellableCoroutine { continuation ->
        val scanner = bluetoothAdapter?.bluetoothLeScanner
        if (scanner == null) {
            eventEmitter("onLog", mapOf("message" to "Slave failed to scan for ACK"))
            if (continuation.isActive) continuation.resumeWith(Result.success(false))
            return@suspendCancellableCoroutine
        }

        val settings =
                ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
                .setLegacy(false)
                .build()

        val filter = ScanFilter.Builder()
                .setManufacturerData(MANUFACTURER_ID, ByteArray(0), ByteArray(0))
                .build()

        var isAcked = false

        scanCallback =
                object : ScanCallback() {
                    override fun onScanResult(callbackType: Int, result: ScanResult?) {
                        eventEmitter("onLog", mapOf("message" to "FOUND master ${result?.scanRecord?.getManufacturerSpecificData(MANUFACTURER_ID)?.size}"))
                        result?.scanRecord?.let { record ->
                            val mfData = record.getManufacturerSpecificData(MANUFACTURER_ID)
                            if (mfData != null && mfData.size >= 34
                            ) { // Needs to be at least 33 + bitmap size
                                val buffer = ByteBuffer.wrap(mfData)
                                val mostSigBits = buffer.long
                                val leastSigBits = buffer.long
                                val scannedUuid = UUID(mostSigBits, leastSigBits)

                                if (scannedUuid == masterSessionId) {
                                    buffer.long // skip startedAt
                                    buffer.long // skip endsAt
                                    val slaveCount = buffer.get().toInt()

                                    if (myIndex < slaveCount) {
                                        val bitmapBytes =
                                                ByteArray(Math.ceil(slaveCount / 8.0).toInt())
                                        buffer.get(bitmapBytes)

                                        val byteIndex = myIndex / 8
                                        val bitIndex = myIndex % 8

                                        if (byteIndex < bitmapBytes.size) {
                                            val isSet =
                                                    (bitmapBytes[byteIndex].toInt() and
                                                            (1 shl bitIndex)) != 0
                                            if (isSet && !isAcked && continuation.isActive) {
                                                isAcked = true
                                                continuation.resumeWith(Result.success(true))
                                                stopScanning()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

        scanner.startScan(listOf(filter), settings, scanCallback)

        // Timeout scan
        scope.launch {
            delay(SCAN_TIMEOUT_MS)
            if (continuation.isActive && !isAcked) {
                stopScanning()
                continuation.resumeWith(Result.success(false))
            }
        }
    }

    private fun stopScanning() {
        bluetoothAdapter?.bluetoothLeScanner?.let { scanner ->
            scanCallback?.let {
                scanner.stopScan(it)
                scanCallback = null
            }
        }
    }

    private fun stopScanningAndAdvertising() {
        stopScanning()
        bluetoothAdapter?.bluetoothLeAdvertiser?.let { advertiser ->
            advertisingSetCallback?.let {
                advertiser.stopAdvertisingSet(it)
                advertisingSetCallback = null
            }
        }
    }
}
