package expo.modules.blemodule

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.Build
import android.os.ParcelUuid
import expo.modules.kotlin.Promise
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.*

@SuppressLint("MissingPermission")
class MasterManager(
        private val bluetoothAdapter: BluetoothAdapter?,
        private val eventEmitter: (String, Map<String, Any>) -> Unit
) {
    private val SERVICE_UUID = UUID.fromString("0000180D-0000-1000-8000-00805f9b34fb")
    private val MANUFACTURER_ID = 0xFFFF

    private var advertisingSetCallback: AdvertisingSetCallback? = null
    private var scanCallback: ScanCallback? = null
    private var updateJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default + Job())

    // State
    private var sessionId: UUID? = null
    private var startedAt: Long = 0
    private var endsAt: Long = 0
    private var slaveCount: Int = 0
    private lateinit var bitmap: ByteArray
    private val slaveIdToBitmapIndex = mutableMapOf<String, Int>()

    fun startMasterFlow(
            sessionIdStr: String,
            startedAt: Long,
            endsAt: Long,
            slaveCount: Int,
            promise: Promise
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                        bluetoothAdapter?.isLeExtendedAdvertisingSupported != true
        ) {
            promise.reject("ERR_UNSUPPORTED", "Extended advertising not supported", null)
            return
        }

        this.sessionId =
                try {
                    UUID.fromString(sessionIdStr)
                } catch (e: Exception) {
                    promise.reject("ERR_ARGS", "Invalid UUID", e)
                    return
                }
        this.startedAt = startedAt
        this.endsAt = endsAt
        this.slaveCount = slaveCount

        val bitmapSize = Math.ceil(slaveCount / 8.0).toInt()
        this.bitmap = ByteArray(bitmapSize)
        this.slaveIdToBitmapIndex.clear()

        startScanning()
        startAdvertising(promise)
    }

    fun stopMasterFlow(promise: Promise) {
        updateJob?.cancel()
        updateJob = null

        try {
            val scanner = bluetoothAdapter?.bluetoothLeScanner
            if (scanCallback != null) {
                scanner?.stopScan(scanCallback)
                scanCallback = null
            }

            val advertiser = bluetoothAdapter?.bluetoothLeAdvertiser
            if (advertisingSetCallback != null) {
                advertiser?.stopAdvertisingSet(advertisingSetCallback)
                advertisingSetCallback = null
            }
            promise.resolve(true)
        } catch (e: Exception) {
            promise.reject("ERR_STOP", e.message, e)
        }
    }

    private fun startScanning() {
        val scanner = bluetoothAdapter?.bluetoothLeScanner ?: return

        val settings =
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()

        scanCallback =
                object : ScanCallback() {
                    override fun onScanResult(callbackType: Int, result: ScanResult?) {
                        result?.scanRecord?.let { record ->
                            val mfData = record.getManufacturerSpecificData(MANUFACTURER_ID)
                            if (mfData != null && mfData.size >= 48
                            ) { // 16 bytes UUID + 32 bytes SHA256
                                val buffer = ByteBuffer.wrap(mfData)
                                val mostSigBits = buffer.long
                                val leastSigBits = buffer.long
                                val scannedUuid = UUID(mostSigBits, leastSigBits)

                                if (scannedUuid == sessionId) {
                                    val slaveHashBytes = ByteArray(32)
                                    buffer.get(slaveHashBytes)
                                    val slaveHashString =
                                            slaveHashBytes.joinToString("") { "%02x".format(it) }

                                    // Check map. If new slave, assign next index if < slaveCount
                                    if (!slaveIdToBitmapIndex.containsKey(slaveHashString)) {
                                        val nextIndex = slaveIdToBitmapIndex.size
                                        if (nextIndex < slaveCount) {
                                            slaveIdToBitmapIndex[slaveHashString] = nextIndex
                                        }
                                    }

                                    val index = slaveIdToBitmapIndex[slaveHashString]
                                    if (index != null && index < slaveCount) {
                                        setBitmapBit(index)
                                        eventEmitter(
                                                "onPacketReceived",
                                                mapOf(
                                                        "slaveId" to slaveHashString,
                                                        "index" to index
                                                )
                                        )
                                    }
                                }
                            }
                        }
                    }
                    override fun onScanFailed(errorCode: Int) {
                        eventEmitter(
                                "onBleError",
                                mapOf("message" to "Scan failed", "code" to errorCode.toString())
                        )
                    }
                }
        scanner.startScan(null, settings, scanCallback)
    }

    private fun startAdvertising(promise: Promise) {
        val advertiser = bluetoothAdapter?.bluetoothLeAdvertiser ?: return

        val parameters =
                AdvertisingSetParameters.Builder()
                        .setLegacyMode(false)
                        .setConnectable(false)
                        .setInterval(AdvertisingSetParameters.INTERVAL_LOW)
                        .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
                        .build()

        advertisingSetCallback =
                object : AdvertisingSetCallback() {
                    override fun onAdvertisingSetStarted(
                            advertisingSet: AdvertisingSet?,
                            txPower: Int,
                            status: Int
                    ) {
                        if (status == AdvertisingSetCallback.ADVERTISE_SUCCESS) {
                            promise.resolve(true)
                            startPeriodicPayloadUpdate(advertisingSet)
                        } else {
                            promise.reject("ERR_ADV", "Status $status", null)
                        }
                    }
                }

        advertiser.startAdvertisingSet(
                parameters,
                buildAdvertiseData(),
                null,
                null,
                null,
                advertisingSetCallback
        )
    }

    private fun startPeriodicPayloadUpdate(advertisingSet: AdvertisingSet?) {
        updateJob =
                scope.launch {
                    while (isActive) {
                        delay(300)
                        advertisingSet?.setAdvertisingData(buildAdvertiseData())
                    }
                }
    }

    private fun buildAdvertiseData(): AdvertiseData {
        val buffer = ByteBuffer.allocate(33 + bitmap.size) // 16+8+8+1 = 33
        buffer.putLong(sessionId!!.mostSignificantBits)
        buffer.putLong(sessionId!!.leastSignificantBits)
        buffer.putLong(startedAt)
        buffer.putLong(endsAt)
        buffer.put(slaveCount.toByte())
        buffer.put(bitmap)

        return AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .addServiceUuid(ParcelUuid(SERVICE_UUID))
                .addManufacturerData(MANUFACTURER_ID, buffer.array())
                .build()
    }

    private fun setBitmapBit(index: Int) {
        val byteIndex = index / 8
        val bitIndex = index % 8
        bitmap[byteIndex] = (bitmap[byteIndex].toInt() or (1 shl bitIndex)).toByte()
    }
}
