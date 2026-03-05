package expo.modules.blemodule.logic

import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.AdvertisingSetParameters
import android.os.Build
import expo.modules.blemodule.hw.BleAdvertiser
import expo.modules.blemodule.hw.BleScanner
import expo.modules.kotlin.Promise
import java.util.UUID
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

class NodeAppLogic(
        private val bluetoothAdapter: BluetoothAdapter?,
        private val eventEmitter: (String, Map<String, Any>) -> Unit
) {
    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("0000180D-0000-1000-8000-00805f9b34fb")
        const val MANUFACTURER_ID = 0xFFFF
        const val BURST_DURATION_MS = 500L
        const val SCAN_TIMEOUT_MS = 2000L
    }

    private var scanner: BleScanner? = null
    private var advertiser: BleAdvertiser? = null
    private var loopJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default + Job())

    private var hubSessionId: UUID? = null
    private var myIdHash: ByteArray? = null
    private var myIndex: Int = -1

    fun startNodeFlow(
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
            hubSessionId = UUID.fromString(sessionIdStr)
            myIdHash = myIdHashStr.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            if (myIdHash!!.size != 32)
                    throw IllegalArgumentException("Hash must be 32 bytes (64 hex chars)")
            myIndex = bitmapIndex
        } catch (e: Exception) {
            promise.reject("ERR_ARGS", "Invalid arguments: ${e.message}", e)
            return
        }

        scanner = BleScanner(bluetoothAdapter, { _, _ -> }, { _ -> }) // Generic instance for now
        advertiser = BleAdvertiser(bluetoothAdapter, SERVICE_UUID, MANUFACTURER_ID)

        promise.resolve(true)
        eventEmitter("onLog", mapOf("message" to "Node Flow started"))
        startRetryLoop()
    }

    fun stopNodeFlow(promise: Promise) {
        loopJob?.cancel()
        loopJob = null
        stopScanningAndAdvertising()
        scanner = null
        advertiser = null
        promise.resolve(true)
    }

    private fun startRetryLoop() {
        loopJob =
                scope.launch {
                    while (isActive) {
                        val delayMs =
                                (Math.random() * 2000).toLong() +
                                        (Math.random() * myIndex * 100).toLong()
                        eventEmitter("onLog", mapOf("message" to "Node retrying in $delayMs ms"))
                        delay(delayMs)

                        eventEmitter("onLog", mapOf("message" to "Node starting burst"))
                        advertiseBurst()

                        delay(200)

                        eventEmitter("onLog", mapOf("message" to "Node scanning for ACK"))
                        val acked = scanForHubAck()

                        if (acked) {
                            eventEmitter("onNodeAcked", mapOf("index" to myIndex))
                            break
                        } else {
                            eventEmitter("onLog", mapOf("message" to "Node did not receive ACK"))
                            delay((Math.random() * 1000).toLong())
                        }
                    }
                    stopScanningAndAdvertising()
                }
    }

    private suspend fun advertiseBurst() = suspendCoroutine<Unit> { continuation ->
        val payload = BlePayload.buildNodePayload(myIdHash!!)
        
        advertiser?.startAdvertising(
                payload = payload,
                interval = AdvertisingSetParameters.INTERVAL_MIN,
                onSuccess = {
                    scope.launch {
                        delay(BURST_DURATION_MS)
                        advertiser?.stopAdvertising()
                        // Ensure continuation is only called once
                        continuation.resume(Unit)
                    }
                },
                onError = {
                    continuation.resume(Unit)
                }
        )
    }

    private suspend fun scanForHubAck(): Boolean = suspendCancellableCoroutine { continuation ->
        var isAcked = false

        val scanScanner = BleScanner(
            bluetoothAdapter,
            onDeviceFound = { _, mfData ->
                eventEmitter("onLog", mapOf("message" to "FOUND hub ${mfData.size}"))
                val hubInfo = BlePayload.parseHubPayload(mfData)
                if (hubInfo != null && hubInfo.sessionId == hubSessionId) {
                    if (myIndex < hubInfo.nodeCount) {
                        val byteIndex = myIndex / 8
                        val bitIndex = myIndex % 8
                        
                        if (byteIndex < hubInfo.bitmap.size) {
                            val isSet = (hubInfo.bitmap[byteIndex].toInt() and (1 shl bitIndex)) != 0
                            if (isSet && !isAcked && continuation.isActive) {
                                isAcked = true
                                stopScanning()
                                continuation.resume(true)
                            }
                        }
                    }
                }
            },
            onScanFailedCallback = { _ ->
                eventEmitter("onLog", mapOf("message" to "Node failed to scan for ACK"))
                if (continuation.isActive) continuation.resume(false)
            }
        )
        
        // Retain reference so it can be stopped via timeout or success
        this.scanner = scanScanner
        scanScanner.startScanning(MANUFACTURER_ID)

        scope.launch {
            delay(SCAN_TIMEOUT_MS)
            if (continuation.isActive && !isAcked) {
                stopScanning()
                continuation.resume(false)
            }
        }
    }

    private fun stopScanning() {
        scanner?.stopScanning()
    }

    private fun stopScanningAndAdvertising() {
        scanner?.stopScanning()
        advertiser?.stopAdvertising()
    }
}
