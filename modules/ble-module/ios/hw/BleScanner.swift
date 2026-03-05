import CoreBluetooth
import Foundation

class BleScanner: NSObject, CBCentralManagerDelegate {
    private let SERVICE_UUID_STR = "0000180D-0000-1000-8000-00805F9B34FB"
    private var centralManager: CBCentralManager!
    private let onDeviceFound: (NSNumber, Data) -> Void
    private let onStateChanged: (CBManagerState) -> Void
    private var isScanningReq = false

    init(onDeviceFound: @escaping (NSNumber, Data) -> Void, onStateChanged: @escaping (CBManagerState) -> Void) {
        self.onDeviceFound = onDeviceFound
        self.onStateChanged = onStateChanged
        super.init()
        self.centralManager = CBCentralManager(delegate: self, queue: nil)
    }

    func startScanning() {
        isScanningReq = true
        if centralManager.state == .poweredOn {
            let serviceUUID = CBUUID(string: SERVICE_UUID_STR)
            centralManager.scanForPeripherals(withServices: [serviceUUID], options: [CBCentralManagerScanOptionAllowDuplicatesKey: true])
        }
    }

    func stopScanning() {
        isScanningReq = false
        centralManager.stopScan()
    }

    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        onStateChanged(central.state)
        if central.state == .poweredOn && isScanningReq {
            startScanning()
        }
    }

    func centralManager(_ central: CBCentralManager, didDiscover peripheral: CBPeripheral, advertisementData: [String : Any], rssi RSSI: NSNumber) {
        if let manufacturerData = advertisementData[CBAdvertisementDataManufacturerDataKey] as? Data {
            onDeviceFound(RSSI, manufacturerData)
        }
    }
}
