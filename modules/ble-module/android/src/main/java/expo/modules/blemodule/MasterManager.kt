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
import android.bluetooth.le.ScanFilter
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

    // Hardcoded roster for now: map of hash(sessionId + email) -> Pair(email, bitmapIndex)
    private val slaveRoster =
            mapOf(
                    "543b0cd3544d4fa7a450a5d904cd5c6dd1ee61ea2ba79118814b021ea1e03938" to
                            Pair("test1@example.com", 0),
                    "4f2178db8eaf3f495bcbff48c9a417365c6baa435c2820a878fc72ba3c393005" to
                            Pair("test2@example.com", 1)
            )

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

        // TODO: bitmapSize restriction
        val bitmapSize = Math.ceil(slaveCount / 8.0).toInt()
        this.bitmap = ByteArray(bitmapSize)

        eventEmitter("onLog", mapOf("message" to "Master Flow started"))

        startScanning()
        startAdvertising(promise)
        // promise.resolve(true)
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
                ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
                .setLegacy(false)
                .build()

        val filter = ScanFilter.Builder()
                .setManufacturerData(MANUFACTURER_ID, ByteArray(0), ByteArray(0))
                .build()

        eventEmitter("onLog", mapOf("message" to "Master started scanning"))

        scanCallback =
                object : ScanCallback() {
                    override fun onScanResult(callbackType: Int, result: ScanResult?) {
                        eventEmitter("onLog", mapOf("message" to "FOUND slave ${result?.scanRecord?.getManufacturerSpecificData(MANUFACTURER_ID)?.size}"))   
                        result?.scanRecord?.let { record ->
                            val mfData = record.getManufacturerSpecificData(MANUFACTURER_ID)
                            if (mfData != null && mfData.size >= 32) { // 32 bytes SHA256
                                val buffer = ByteBuffer.wrap(mfData)
                                val slaveHashBytes = ByteArray(32)
                                buffer.get(slaveHashBytes)
                                val slaveHashString =
                                        slaveHashBytes.joinToString("") { "%02x".format(it) }

                                eventEmitter("onLog", mapOf("message" to "Slave hash: $slaveHashString ${slaveRoster[slaveHashString]} ${slaveRoster.keys}"))
                                val studentInfo = slaveRoster[slaveHashString]
                                if (studentInfo != null) {
                                    val email = studentInfo.first
                                    val index = studentInfo.second

                                    if (index < slaveCount) {
                                        setBitmapBit(index)
                                        eventEmitter(
                                                "onSlaveFound",
                                                mapOf(
                                                        "slaveId" to slaveHashString,
                                                        "email" to email,
                                                        "index" to index
                                                )
                                        )
                                    } else {
                                        eventEmitter("onLog", mapOf("message" to "Slave index out of bounds"))
                                    }
                                } else {
                                    eventEmitter("onLog", mapOf("message" to "Slave not found in roster"))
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

        scanner.startScan(listOf(filter), settings, scanCallback)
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

        eventEmitter("onLog", mapOf("message" to "Master started advertising"))
    }

    private fun startPeriodicPayloadUpdate(advertisingSet: AdvertisingSet?) {
        updateJob =
                scope.launch {
                    while (isActive) {
                        delay(500)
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
