package expo.modules.blemodule

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.ScanCallback
import android.content.Context
import android.os.Build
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

  private var masterManager: MasterManager? = null
  private var slaveManager: SlaveManager? = null

  @SuppressLint("MissingPermission")
  override fun definition() = ModuleDefinition {
    Name("BleModule")

    Events("onSlaveFound", "onBleError", "onSlaveAcked", "onLog")

    OnCreate {
      val bluetoothManager =
              appContext.reactContext?.getSystemService(Context.BLUETOOTH_SERVICE) as?
                      BluetoothManager
      bluetoothAdapter = bluetoothManager?.adapter
    }

    AsyncFunction("requestPermissions") { promise: Promise ->
      val permissionsManager = appContext.permissions
      if (permissionsManager == null) {
        promise.reject("ERR_NO_PERMISSIONS", "Permissions module not found", null)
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

      permissionsManager.askForPermissions(
              { permissionsResponse ->
                val allGranted =
                        permissionsResponse.all {
                          it.value.status ==
                                  expo.modules.interfaces.permissions.PermissionsStatus.GRANTED
                        }
                promise.resolve(allGranted)
              },
              *permissions.toTypedArray()
      )
    }

    AsyncFunction("isExtendedAdvertisingSupported") { promise: Promise ->
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val supported = bluetoothAdapter?.isLeExtendedAdvertisingSupported == true
        promise.resolve(supported)
      } else {
        promise.resolve(false)
      }
    }

    AsyncFunction("startMasterFlow") {
            sessionId: String,
            startedAt: Long,
            endsAt: Long,
            slaveCount: Int,
            promise: Promise ->
      if (masterManager == null) {
        masterManager = MasterManager(bluetoothAdapter) { name, args -> sendEvent(name, args) }
      }
      masterManager?.startMasterFlow(sessionId, startedAt, endsAt, slaveCount, promise)
    }

    AsyncFunction("stopMasterFlow") { promise: Promise ->
      masterManager?.stopMasterFlow(promise)
      masterManager = null
    }

    AsyncFunction("startSlaveFlow") {
            sessionId: String,
            myIdHash: String,
            bitmapIndex: Int,
            promise: Promise ->
      if (slaveManager == null) {
        slaveManager = SlaveManager(bluetoothAdapter) { name, args -> sendEvent(name, args) }
      }
      slaveManager?.startSlaveFlow(sessionId, myIdHash, bitmapIndex, promise)
    }

    AsyncFunction("stopSlaveFlow") { promise: Promise ->
      slaveManager?.stopSlaveFlow(promise)
      slaveManager = null
    }
  }
}
