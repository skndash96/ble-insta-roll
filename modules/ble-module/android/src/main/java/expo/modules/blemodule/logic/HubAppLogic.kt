package expo.modules.blemodule.logic

import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.AdvertisingSetParameters
import android.os.Build
import expo.modules.blemodule.hw.BleAdvertiser
import expo.modules.blemodule.hw.BleScanner
import expo.modules.kotlin.Promise
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.*

class HubAppLogic(
        private val bluetoothAdapter: BluetoothAdapter?,
        private val eventEmitter: (String, Map<String, Any>) -> Unit
) {
    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("0000180D-0000-1000-8000-00805f9b34fb")
        const val MANUFACTURER_ID = 0xFFFF
        const val PAYLOAD_UPDATE_INTERVAL_MS = 500L
    }

    private var scanner: BleScanner? = null
    private var advertiser: BleAdvertiser? = null
    private var updateJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default + Job())

    // State
    private var sessionId: UUID? = null
    private var startedAt: Long = 0
    private var endsAt: Long = 0
    private var nodeCount: Int = 0
    private lateinit var bitmap: ByteArray

    // Hardcoded roster for now: map of hash(sessionId + email) -> Pair(email, bitmapIndex)
    private val nodeRoster =
            mapOf(
                    "543b0cd3544d4fa7a450a5d904cd5c6dd1ee61ea2ba79118814b021ea1e03938" to
                            Pair("test1@example.com", 0),
                    "4f2178db8eaf3f495bcbff48c9a417365c6baa435c2820a878fc72ba3c393005" to
                            Pair("test2@example.com", 1)
            )

    fun startHubFlow(
            sessionIdStr: String,
            startedAt: Long,
            endsAt: Long,
            nodeCount: Int,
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
        this.nodeCount = nodeCount

        val bitmapSize = Math.ceil(nodeCount / 8.0).toInt()
        this.bitmap = ByteArray(bitmapSize)

        scanner = BleScanner(bluetoothAdapter, ::onDeviceFound, ::onScanFailed)
        advertiser = BleAdvertiser(bluetoothAdapter, SERVICE_UUID, MANUFACTURER_ID)

        eventEmitter("onLog", mapOf("message" to "Hub Flow started"))

        startActualScanning()
        startActualAdvertising(promise)
    }

    fun stopHubFlow(promise: Promise) {
        updateJob?.cancel()
        updateJob = null

        try {
            scanner?.stopScanning()
            advertiser?.stopAdvertising()
            scanner = null
            advertiser = null
            promise.resolve(true)
        } catch (e: Exception) {
            promise.reject("ERR_STOP", e.message, e)
        }
    }

    private fun startActualScanning() {
        eventEmitter("onLog", mapOf("message" to "Hub started scanning"))
        scanner?.startScanning(MANUFACTURER_ID)
    }

    private fun onDeviceFound(rssi: Int, mfData: ByteArray) {
        eventEmitter("onLog", mapOf("message" to "Node found (RSSI: $rssi)"))
        if (mfData.size >= 32) { // 32 bytes SHA256
            val buffer = ByteBuffer.wrap(mfData)
            val nodeHashBytes = ByteArray(32)
            buffer.get(nodeHashBytes)
            val nodeHashString = nodeHashBytes.joinToString("") { "%02x".format(it) }

            val studentInfo = nodeRoster[nodeHashString]
            if (studentInfo != null) {
                val email = studentInfo.first
                val index = studentInfo.second

                if (index < nodeCount) {
                    setBitmapBit(index)
                    eventEmitter(
                            "onNodeFound",
                            mapOf("nodeId" to nodeHashString, "email" to email, "index" to index)
                    )
                } else {
                    eventEmitter("onLog", mapOf("message" to "Node index out of bounds"))
                }
            } else {
                eventEmitter("onLog", mapOf("message" to "Node not found in roster"))
            }
        }
    }

    private fun onScanFailed(errorCode: Int) {
        eventEmitter(
                "onBleError",
                mapOf("message" to "Scan failed", "code" to errorCode.toString())
        )
    }

    private fun startActualAdvertising(promise: Promise) {
        val payload = BlePayload.buildHubPayload(sessionId!!, startedAt, endsAt, nodeCount, bitmap)
        
        advertiser?.startAdvertising(
                payload = payload,
                interval = AdvertisingSetParameters.INTERVAL_LOW,
                onSuccess = {
                    promise.resolve(true)
                    startPeriodicPayloadUpdate()
                },
                onError = { status ->
                    promise.reject("ERR_ADV", "Status $status", null)
                }
        )

        eventEmitter("onLog", mapOf("message" to "Hub started advertising"))
    }

    private fun startPeriodicPayloadUpdate() {
        updateJob =
                scope.launch {
                    while (isActive) {
                        delay(PAYLOAD_UPDATE_INTERVAL_MS)
                        val payload = BlePayload.buildHubPayload(
                                sessionId!!, startedAt, endsAt, nodeCount, bitmap
                        )
                        advertiser?.updatePayload(payload)
                    }
                }
    }

    private fun setBitmapBit(index: Int) {
        val byteIndex = index / 8
        val bitIndex = index % 8
        bitmap[byteIndex] = (bitmap[byteIndex].toInt() or (1 shl bitIndex)).toByte()
    }
}
