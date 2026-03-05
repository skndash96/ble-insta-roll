import CoreBluetooth
import ExpoModulesCore

class BleStateChecker: NSObject, CBCentralManagerDelegate {
    private var centralManager: CBCentralManager!
    private var resolve: ((Bool) -> Void)?
    
    func check(showPrompt: Bool, completion: @escaping (Bool) -> Void) {
        self.resolve = completion
        self.centralManager = CBCentralManager(delegate: self, queue: nil, options: [CBCentralManagerOptionShowPowerAlertKey: showPrompt])
        
        if centralManager.state != .unknown && centralManager.state != .resetting {
            completion(centralManager.state == .poweredOn)
            self.resolve = nil
        }
    }
    
    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        if central.state != .unknown && central.state != .resetting {
            resolve?(central.state == .poweredOn)
            resolve = nil
        }
    }
}

public class BleModule: Module {
  private var hubLogic: HubAppLogic?
  private var nodeLogic: NodeAppLogic?
  private var stateChecker: BleStateChecker?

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

    AsyncFunction("isBluetoothEnabled") { (promise: Promise) in
      self.stateChecker = BleStateChecker()
      self.stateChecker?.check(showPrompt: false) { isEnabled in
        promise.resolve(isEnabled)
        self.stateChecker = nil
      }
    }

    AsyncFunction("requestEnableBluetooth") { (promise: Promise) in
      self.stateChecker = BleStateChecker()
      self.stateChecker?.check(showPrompt: true) { isEnabled in
        promise.resolve(isEnabled)
        self.stateChecker = nil
      }
    }

    AsyncFunction("startHubFlow") { (sessionId: String, startedAt: Int, endsAt: Int, nodeCount: Int, promise: Promise) in
      if self.hubLogic == nil {
        self.hubLogic = HubAppLogic { [weak self] eventName, params in
          self?.sendEvent(eventName, params)
        }
      }
      self.hubLogic?.startHubFlow(
        sessionIdStr: sessionId,
        startedAt: Int64(startedAt),
        endsAt: Int64(endsAt),
        nodeCount: nodeCount,
        promise: promise
      )
    }

    AsyncFunction("stopHubFlow") { (promise: Promise) in
      self.hubLogic?.stopHubFlow(promise: promise)
      self.hubLogic = nil
    }

    AsyncFunction("startNodeFlow") { (sessionId: String, myIdHash: String, bitmapIndex: Int, promise: Promise) in
      if self.nodeLogic == nil {
        self.nodeLogic = NodeAppLogic { [weak self] eventName, params in
          self?.sendEvent(eventName, params)
        }
      }
      self.nodeLogic?.startNodeFlow(
        sessionIdStr: sessionId,
        myIdHashStr: myIdHash,
        bitmapIndex: bitmapIndex,
        promise: promise
      )
    }

    AsyncFunction("stopNodeFlow") { (promise: Promise) in
      self.nodeLogic?.stopNodeFlow(promise: promise)
      self.nodeLogic = nil
    }
  }
}
