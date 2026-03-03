package expo.modules.blemodule

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import expo.modules.kotlin.Promise
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import java.util.UUID

class BleModule : Module() {
  private val SERVICE_UUID = UUID.fromString("0000180D-0000-1000-8000-00805f9b34fb")
  private val MANUFACTURER_ID = 0xFFFF

  private var bluetoothAdapter: BluetoothAdapter? = null
  private var scanCallback: ScanCallback? = null
  private var advertiseCallback: AdvertiseCallback? = null
  private var advertisingSetCallback: AdvertisingSetCallback? = null

  @SuppressLint("MissingPermission")
  override fun definition() = ModuleDefinition {
    Name("BleModule")

    Events("onPacketReceived", "onBleError")

    OnCreate {
      val bluetoothManager =
              appContext.reactContext?.getSystemService(Context.BLUETOOTH_SERVICE) as?
                      BluetoothManager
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

      val notGranted =
              permissions.filter {
                ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED
              }

      if (notGranted.isEmpty()) {
        promise.resolve(true)
      } else {
        ActivityCompat.requestPermissions(activity, notGranted.toTypedArray(), 1)
        promise.resolve(true)
      }
    }

    AsyncFunction("isExtendedAdvertisingSupported") { promise: Promise ->
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val supported = bluetoothAdapter?.isLeExtendedAdvertisingSupported == true
        promise.resolve(supported)
      } else {
        promise.resolve(false)
      }
    }

    AsyncFunction("startAdvertising") { slaveId: Int, promise: Promise ->
      try {
        val advertiser = bluetoothAdapter?.bluetoothLeAdvertiser
        if (advertiser == null) {
          promise.reject("ERR_BLE", "Bluetooth LE Advertiser not available", null)
          return@AsyncFunction
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                        bluetoothAdapter?.isLeExtendedAdvertisingSupported == true
        ) {
          val parameters =
                  AdvertisingSetParameters.Builder()
                          .setLegacyMode(false)
                          .setConnectable(false)
                          .setInterval(AdvertisingSetParameters.INTERVAL_LOW)
                          .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
                          .build()

          val buffer = ByteArray(1)
          buffer[0] = slaveId.toByte()

          val data =
                  AdvertiseData.Builder()
                          .setIncludeDeviceName(false)
                          .addServiceUuid(ParcelUuid(SERVICE_UUID))
                          .addManufacturerData(MANUFACTURER_ID, buffer)
                          .build()

          advertisingSetCallback =
                  object : AdvertisingSetCallback() {
                    override fun onAdvertisingSetStarted(
                            advertisingSet: AdvertisingSet?,
                            txPower: Int,
                            status: Int
                    ) {
                      super.onAdvertisingSetStarted(advertisingSet, txPower, status)
                      if (status == AdvertisingSetCallback.ADVERTISE_SUCCESS) {
                        promise.resolve(true)
                      } else {
                        val errorMsg = "Extended Advertising failed with status: $status"
                        System.err.println(errorMsg)
                        promise.reject("ERR_ADV_FAIL", errorMsg, null)
                        sendEvent(
                                "onBleError",
                                mapOf("message" to errorMsg, "code" to "ERR_ADV_FAIL")
                        )
                        advertisingSetCallback = null
                      }
                    }

                    override fun onAdvertisingSetStopped(advertisingSet: AdvertisingSet?) {
                      super.onAdvertisingSetStopped(advertisingSet)
                    }
                  }

          advertiser.startAdvertisingSet(parameters, data, null, null, null, advertisingSetCallback)
        } else {
          promise.reject(
                  "ERR_UNSUPPORTED",
                  "Extended advertising not supported on this device",
                  null
          )
          sendEvent(
                  "onBleError",
                  mapOf(
                          "message" to "Extended advertising not supported on this device",
                          "code" to "ERR_UNSUPPORTED"
                  )
          )
        }
      } catch (e: Exception) {
        val errorMsg = e.message ?: "Unknown error"
        promise.reject("ERR_ADV_EXC", errorMsg, e)
        sendEvent("onBleError", mapOf("message" to errorMsg, "code" to "ERR_ADV_EXC"))
      }
    }

    AsyncFunction("stopAdvertising") { promise: Promise ->
      try {
        val advertiser = bluetoothAdapter?.bluetoothLeAdvertiser
        if (advertiseCallback != null) {
          advertiser?.stopAdvertising(advertiseCallback)
          advertiseCallback = null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && advertisingSetCallback != null) {
          advertiser?.stopAdvertisingSet(advertisingSetCallback)
          advertisingSetCallback = null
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

        val settings =
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()

        scanCallback =
                object : ScanCallback() {
                  override fun onScanFailed(errorCode: Int) {
                    super.onScanFailed(errorCode)
                    val errorMsg = "Scan failed with error code: $errorCode"
                    System.err.println(errorMsg)
                    sendEvent("onBleError", mapOf("message" to errorMsg, "code" to "ERR_SCAN_FAIL"))
                    scanCallback = null
                  }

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
        val errorMsg = e.message ?: "Unknown error"
        promise.reject("ERR_SCAN_EXC", errorMsg, e)
        sendEvent("onBleError", mapOf("message" to errorMsg, "code" to "ERR_SCAN_EXC"))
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
