package expo.modules.blemodule.hw

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings

@SuppressLint("MissingPermission")
class BleScanner(
        private val bluetoothAdapter: BluetoothAdapter?,
        private val onDeviceFound: (Int, ByteArray) -> Unit,
        private val onScanFailedCallback: (Int) -> Unit
) {
    private var scanCallback: ScanCallback? = null

    fun startScanning(manufacturerId: Int) {
        val scanner = bluetoothAdapter?.bluetoothLeScanner ?: return

        val settings =
                ScanSettings.Builder()
                        .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                        .setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
                        .setLegacy(false)
                        .build()

        val filter =
                ScanFilter.Builder()
                        .setManufacturerData(manufacturerId, ByteArray(0), ByteArray(0))
                        .build()

        scanCallback =
                object : ScanCallback() {
                    override fun onScanResult(callbackType: Int, result: ScanResult?) {
                        result?.scanRecord?.let { record ->
                            val mfData = record.getManufacturerSpecificData(manufacturerId)
                            if (mfData != null) {
                                onDeviceFound(result.rssi, mfData)
                            }
                        }
                    }

                    override fun onScanFailed(errorCode: Int) {
                        onScanFailedCallback(errorCode)
                    }
                }

        scanner.startScan(listOf(filter), settings, scanCallback)
    }

    fun stopScanning() {
        bluetoothAdapter?.bluetoothLeScanner?.let { scanner ->
            scanCallback?.let {
                scanner.stopScan(it)
                scanCallback = null
            }
        }
    }
}
