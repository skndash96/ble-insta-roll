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

  private var bluetoothAdapter: BluetoothAdapter? = null
  private var scanCallback: ScanCallback? = null
  private var advertiseCallback: AdvertiseCallback? = null
  private var advertisingSetCallback: AdvertisingSetCallback? = null

  private var hubLogic: expo.modules.blemodule.logic.HubAppLogic? = null
  private var nodeLogic: expo.modules.blemodule.logic.NodeAppLogic? = null

  private var enableBtPromise: Promise? = null
  private val REQUEST_ENABLE_BT = 6767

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

    OnActivityResult { _, payload ->
      if (payload.requestCode == REQUEST_ENABLE_BT) {
        val isGranted = payload.resultCode == android.app.Activity.RESULT_OK
        enableBtPromise?.resolve(isGranted)
        enableBtPromise = null
      }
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

    AsyncFunction("isBluetoothEnabled") { promise: Promise ->
      val isEnabled = bluetoothAdapter?.isEnabled == true
      promise.resolve(isEnabled)
    }

    AsyncFunction("requestEnableBluetooth") { promise: Promise ->
      val activity = appContext.currentActivity
      if (activity != null) {
        enableBtPromise = promise
        val intent = android.content.Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
        activity.startActivityForResult(intent, REQUEST_ENABLE_BT)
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
      if (hubLogic == null) {
        hubLogic = expo.modules.blemodule.logic.HubAppLogic(bluetoothAdapter) { name, args -> sendEvent(name, args) }
      }
      hubLogic?.startHubFlow(sessionId, startedAt, endsAt, nodeCount, promise)
    }

    AsyncFunction("stopHubFlow") { promise: Promise ->
      hubLogic?.stopHubFlow(promise)
      hubLogic = null
    }

    AsyncFunction("startNodeFlow") {
            sessionId: String,
            myIdHash: String,
            bitmapIndex: Int,
            promise: Promise ->
      if (nodeLogic == null) {
        nodeLogic = expo.modules.blemodule.logic.NodeAppLogic(bluetoothAdapter) { name, args -> sendEvent(name, args) }
      }
      nodeLogic?.startNodeFlow(sessionId, myIdHash, bitmapIndex, promise)
    }

    AsyncFunction("stopNodeFlow") { promise: Promise ->
      nodeLogic?.stopNodeFlow(promise)
      nodeLogic = null
    }
  }
}
