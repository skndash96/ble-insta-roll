import CoreBluetooth
import ExpoModulesCore

public class BleModule: Module {
  private var hubManager: HubManager?
  private var nodeManager: NodeManager?

  public func definition() -> ModuleDefinition {
    Name("BleModule")
    Events("onNodeFound", "onBleError", "onNodeAcked", "onLog")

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

    AsyncFunction("startHubFlow") { (sessionId: String, startedAt: Int, endsAt: Int, nodeCount: Int, promise: Promise) in
      if self.hubManager == nil {
        self.hubManager = HubManager { [weak self] eventName, params in
          self?.sendEvent(eventName, params)
        }
      }
      self.hubManager?.startHubFlow(
        sessionIdStr: sessionId,
        startedAt: Int64(startedAt),
        endsAt: Int64(endsAt),
        nodeCount: nodeCount,
        promise: promise
      )
    }

    AsyncFunction("stopHubFlow") { (promise: Promise) in
      self.hubManager?.stopHubFlow(promise: promise)
      self.hubManager = nil
    }

    AsyncFunction("startNodeFlow") { (sessionId: String, myIdHash: String, bitmapIndex: Int, promise: Promise) in
      if self.nodeManager == nil {
        self.nodeManager = NodeManager { [weak self] eventName, params in
          self?.sendEvent(eventName, params)
        }
      }
      self.nodeManager?.startNodeFlow(
        sessionIdStr: sessionId,
        myIdHashStr: myIdHash,
        bitmapIndex: bitmapIndex,
        promise: promise
      )
    }

    AsyncFunction("stopNodeFlow") { (promise: Promise) in
      self.nodeManager?.stopNodeFlow(promise: promise)
      self.nodeManager = nil
    }
  }
}
