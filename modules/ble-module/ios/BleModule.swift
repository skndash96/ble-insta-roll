import ExpoModulesCore
import CoreBluetooth

public class BleModule: Module, CBCentralManagerDelegate, CBPeripheralManagerDelegate {
  private var centralManager: CBCentralManager?
  private var peripheralManager: CBPeripheralManager?

  private let serviceUUIDStr = "0000180D-0000-1000-8000-00805F9B34FB"
  private var currentSlaveId: UInt8 = 0
  
  private var startAdvertisingPromise: Promise?
  private var startScanningPromise: Promise?

  public func definition() -> ModuleDefinition {
    Name("BleModule")
    Events("onPacketReceived", "onBleError")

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

    AsyncFunction("startAdvertising") { (slaveId: Int, promise: Promise) in
      self.currentSlaveId = UInt8(slaveId & 0xFF)
      self.startAdvertisingPromise = promise
      
      if self.peripheralManager == nil {
        self.peripheralManager = CBPeripheralManager(delegate: self, queue: nil)
      } else {
        self.startActualAdvertising()
      }
    }

    AsyncFunction("stopAdvertising") { (promise: Promise) in
      self.peripheralManager?.stopAdvertising()
      promise.resolve(true)
    }

    AsyncFunction("startScanning") { (promise: Promise) in
      self.startScanningPromise = promise
      if self.centralManager == nil {
        self.centralManager = CBCentralManager(delegate: self, queue: nil)
      } else {
        self.startActualScanning()
      }
    }

    AsyncFunction("stopScanning") { (promise: Promise) in
      self.centralManager?.stopScan()
      promise.resolve(true)
    }
  }

  private func startActualAdvertising() {
    guard let pm = self.peripheralManager, pm.state == .poweredOn else {
      self.startAdvertisingPromise?.reject("ERR_ADV", "Bluetooth not ready")
      self.startAdvertisingPromise = nil
      return
    }
    
    // CoreBluetooth only natively supports ServiceUUIDsKey and LocalNameKey in foreground
    let serviceUUID = CBUUID(string: serviceUUIDStr)
    let localName = "SLAVE_\(currentSlaveId)"
    
    let advertisementData: [String: Any] = [
      CBAdvertisementDataServiceUUIDsKey: [serviceUUID],
      CBAdvertisementDataLocalNameKey: localName
    ]
    
    pm.startAdvertising(advertisementData)
  }

  public func peripheralManagerDidStartAdvertising(_ peripheral: CBPeripheralManager, error: Error?) {
    if let error = error {
      self.startAdvertisingPromise?.reject("ERR_ADV_FAIL", "Advertising failed: \(error.localizedDescription)")
      self.sendEvent("onBleError", [
        "message": "Advertising failed: \(error.localizedDescription)",
        "code": "ERR_ADV_FAIL"
      ])
    } else {
      self.startAdvertisingPromise?.resolve(true)
    }
    self.startAdvertisingPromise = nil
  }

  private func startActualScanning() {
    guard let cm = self.centralManager, cm.state == .poweredOn else {
      self.startScanningPromise?.reject("ERR_SCAN", "Bluetooth not ready")
      self.startScanningPromise = nil
      return
    }
    
    let serviceUUID = CBUUID(string: serviceUUIDStr)
    cm.scanForPeripherals(withServices: [serviceUUID], options: [CBCentralManagerScanOptionAllowDuplicatesKey: true])
    self.startScanningPromise?.resolve(true)
    self.startScanningPromise = nil
  }

  public func centralManagerDidUpdateState(_ central: CBCentralManager) {
    if central.state == .poweredOn && self.startScanningPromise != nil {
      startActualScanning()
    }
  }

  public func peripheralManagerDidUpdateState(_ peripheral: CBPeripheralManager) {
    if peripheral.state == .poweredOn && self.startAdvertisingPromise != nil {
      startActualAdvertising()
    }
  }

  public func centralManager(_ central: CBCentralManager, didDiscover peripheral: CBPeripheral, advertisementData: [String : Any], rssi RSSI: NSNumber) {
    // Extract the slave ID (From Manufacturer Data for Android slaves, or Local Name for iOS slaves)
    var parsedSlaveId: Int? = nil

    if let manufacturerData = advertisementData[CBAdvertisementDataManufacturerDataKey] as? Data {
      if manufacturerData.count >= 3 {
        parsedSlaveId = Int(manufacturerData[2])
      }
    }
    
    if parsedSlaveId == nil, let localName = advertisementData[CBAdvertisementDataLocalNameKey] as? String {
      if localName.hasPrefix("SLAVE_") {
        let idString = localName.replacingOccurrences(of: "SLAVE_", with: "")
        if let id = Int(idString) {
          parsedSlaveId = id
        }
      }
    }

    if let slaveId = parsedSlaveId {
      self.sendEvent("onPacketReceived", ["slaveId": slaveId])
    }
  }
}
