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

  private var hubManager: HubManager? = null
  private var nodeManager: NodeManager? = null

  @SuppressLint("MissingPermission")
  override fun definition() = ModuleDefinition {
    Name("BleModule")

    Events("onNodeFound", "onBleError", "onNodeAcked", "onLog")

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

    AsyncFunction("startHubFlow") {
            sessionId: String,
            startedAt: Long,
            endsAt: Long,
            nodeCount: Int,
            promise: Promise ->
      if (hubManager == null) {
        hubManager = HubManager(bluetoothAdapter) { name, args -> sendEvent(name, args) }
      }
      hubManager?.startHubFlow(sessionId, startedAt, endsAt, nodeCount, promise)
    }

    AsyncFunction("stopHubFlow") { promise: Promise ->
      hubManager?.stopHubFlow(promise)
      hubManager = null
    }

    AsyncFunction("startNodeFlow") {
            sessionId: String,
            myIdHash: String,
            bitmapIndex: Int,
            promise: Promise ->
      if (nodeManager == null) {
        nodeManager = NodeManager(bluetoothAdapter) { name, args -> sendEvent(name, args) }
      }
      nodeManager?.startNodeFlow(sessionId, myIdHash, bitmapIndex, promise)
    }

    AsyncFunction("stopNodeFlow") { promise: Promise ->
      nodeManager?.stopNodeFlow(promise)
      nodeManager = null
    }
  }
}
