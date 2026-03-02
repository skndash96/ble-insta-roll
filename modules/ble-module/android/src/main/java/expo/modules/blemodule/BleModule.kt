package expo.modules.blemodule

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import expo.modules.kotlin.Promise
import java.util.UUID

class BleModule : Module() {
  private val SERVICE_UUID = UUID.fromString("0000180D-0000-1000-8000-00805f9b34fb")
  private val MANUFACTURER_ID = 0xFFFF

  private var bluetoothAdapter: BluetoothAdapter? = null
  private var scanCallback: ScanCallback? = null
  private var advertiseCallback: AdvertiseCallback? = null

  @SuppressLint("MissingPermission")
  override fun definition() = ModuleDefinition {
    Name("BleModule")

    Events("onPacketReceived")

    OnCreate {
      val bluetoothManager = appContext.reactContext?.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
      bluetoothAdapter = bluetoothManager?.adapter
    }

    AsyncFunction("requestPermissions") { promise: Promise ->
      val activity = appContext.currentActivity
      if (activity == null) {
        promise.reject("ERR_NO_ACTIVITY", "Current activity not found", null)
        return@AsyncFunction
      }

      val permissions = mutableListOf<String>()
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        permissions.add(Manifest.permission.BLUETOOTH_SCAN)
        permissions.add(Manifest.permission.BLUETOOTH_ADVERTISE)
        permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
      } else {
        permissions.add(Manifest.permission.BLUETOOTH)
        permissions.add(Manifest.permission.BLUETOOTH_ADMIN)
      }
      permissions.add(Manifest.permission.ACCESS_FINE_LOCATION)

      val notGranted = permissions.filter {
        ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED
      }

      if (notGranted.isEmpty()) {
        promise.resolve(true)
      } else {
        ActivityCompat.requestPermissions(activity, notGranted.toTypedArray(), 1)
        promise.resolve(true)
      }
    }

    AsyncFunction("startAdvertising") { slaveId: Int, promise: Promise ->
      try {
        val advertiser = bluetoothAdapter?.bluetoothLeAdvertiser
        if (advertiser == null) {
          promise.reject("ERR_BLE", "Bluetooth LE Advertiser not available", null)
          return@AsyncFunction
        }

        val settings = AdvertiseSettings.Builder()
          .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
          .setConnectable(false)
          .build()

        val buffer = ByteArray(1)
        buffer[0] = slaveId.toByte()

        val data = AdvertiseData.Builder()
          .setIncludeDeviceName(false)
          .addServiceUuid(ParcelUuid(SERVICE_UUID))
          .addManufacturerData(MANUFACTURER_ID, buffer)
          .build()

        advertiseCallback = object : AdvertiseCallback() {
          override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            super.onStartSuccess(settingsInEffect)
          }

          override fun onStartFailure(errorCode: Int) {
            super.onStartFailure(errorCode)
            System.err.println("Advertising failed: $errorCode")
          }
        }

        advertiser.startAdvertising(settings, data, advertiseCallback)
        promise.resolve(true)
      } catch (e: Exception) {
        promise.reject("ERR_ADV", e.message, e)
      }
    }

    AsyncFunction("stopAdvertising") { promise: Promise ->
      try {
        val advertiser = bluetoothAdapter?.bluetoothLeAdvertiser
        if (advertiseCallback != null) {
          advertiser?.stopAdvertising(advertiseCallback)
          advertiseCallback = null
        }
        promise.resolve(true)
      } catch (e: Exception) {
        promise.reject("ERR_STOP_ADV", e.message, e)
      }
    }

    AsyncFunction("startScanning") { promise: Promise ->
      try {
        val scanner = bluetoothAdapter?.bluetoothLeScanner
        if (scanner == null) {
          promise.reject("ERR_BLE", "Bluetooth LE Scanner not available", null)
          return@AsyncFunction
        }

        val settings = ScanSettings.Builder()
          .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
          .build()

        scanCallback = object : ScanCallback() {
          override fun onScanResult(callbackType: Int, result: ScanResult?) {
            super.onScanResult(callbackType, result)
            result?.scanRecord?.let { record ->
              val mfData = record.getManufacturerSpecificData(MANUFACTURER_ID)
              if (mfData != null && mfData.isNotEmpty()) {
                val slaveId = mfData[0].toInt() and 0xFF
                sendEvent("onPacketReceived", mapOf("slaveId" to slaveId))
              }
            }
          }
        }

        scanner.startScan(null, settings, scanCallback)
        promise.resolve(true)
      } catch (e: Exception) {
        promise.reject("ERR_SCAN", e.message, e)
      }
    }

    AsyncFunction("stopScanning") { promise: Promise ->
      try {
        val scanner = bluetoothAdapter?.bluetoothLeScanner
        if (scanCallback != null) {
          scanner?.stopScan(scanCallback)
          scanCallback = null
        }
        promise.resolve(true)
      } catch (e: Exception) {
        promise.reject("ERR_STOP_SCAN", e.message, e)
      }
    }
  }
}
