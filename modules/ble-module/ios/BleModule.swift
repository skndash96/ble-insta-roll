import CoreBluetooth
import ExpoModulesCore

public class BleModule: Module {
  private var masterManager: MasterManager?
  private var slaveManager: SlaveManager?

  public func definition() -> ModuleDefinition {
    Name("BleModule")
    Events("onSlaveFound", "onBleError", "onSlaveAcked", "onLog")

    AsyncFunction("requestPermissions") { (promise: Promise) in
      // iOS permissions are handled automatically via Info.plist and system prompts
      promise.resolve(true)
    }

    AsyncFunction("isExtendedAdvertisingSupported") { (promise: Promise) in
      if #available(iOS 13.0, *) {
        let supported = CBCentralManager.supports(.extendedScanAndConnect)
        promise.resolve(supported)
      } else {
        promise.resolve(false)
      }
    }

    AsyncFunction("startMasterFlow") { (sessionId: String, startedAt: Int, endsAt: Int, slaveCount: Int, promise: Promise) in
      if self.masterManager == nil {
        self.masterManager = MasterManager { [weak self] eventName, params in
          self?.sendEvent(eventName, params)
        }
      }
      self.masterManager?.startMasterFlow(
        sessionIdStr: sessionId,
        startedAt: Int64(startedAt),
        endsAt: Int64(endsAt),
        slaveCount: slaveCount,
        promise: promise
      )
    }

    AsyncFunction("stopMasterFlow") { (promise: Promise) in
      self.masterManager?.stopMasterFlow(promise: promise)
      self.masterManager = nil
    }

    AsyncFunction("startSlaveFlow") { (sessionId: String, myIdHash: String, bitmapIndex: Int, promise: Promise) in
      if self.slaveManager == nil {
        self.slaveManager = SlaveManager { [weak self] eventName, params in
          self?.sendEvent(eventName, params)
        }
      }
      self.slaveManager?.startSlaveFlow(
        sessionIdStr: sessionId,
        myIdHashStr: myIdHash,
        bitmapIndex: bitmapIndex,
        promise: promise
      )
    }

    AsyncFunction("stopSlaveFlow") { (promise: Promise) in
      self.slaveManager?.stopSlaveFlow(promise: promise)
      self.slaveManager = nil
    }
  }
}
