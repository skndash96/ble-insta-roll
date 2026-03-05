import CoreBluetooth
import Foundation

class BleAdvertiser: NSObject, CBPeripheralManagerDelegate {
    private let SERVICE_UUID_STR = "0000180D-0000-1000-8000-00805F9B34FB"
    private var peripheralManager: CBPeripheralManager!
    private var isAdvertisingReq = false
    private var currentPayload: Data?
    private let onStateChanged: (CBManagerState) -> Void

    init(onStateChanged: @escaping (CBManagerState) -> Void) {
        self.onStateChanged = onStateChanged
        super.init()
        self.peripheralManager = CBPeripheralManager(delegate: self, queue: nil)
    }

    func startAdvertising(payload: Data) {
        isAdvertisingReq = true
        currentPayload = payload
        startActualAdvertising()
    }
    
    func updatePayload(payload: Data) {
        currentPayload = payload
        if isAdvertisingReq {
            peripheralManager.stopAdvertising()
            startActualAdvertising()
        }
    }

    func stopAdvertising() {
        isAdvertisingReq = false
        peripheralManager.stopAdvertising()
    }
    
    private func startActualAdvertising() {
        guard peripheralManager.state == .poweredOn, let payload = currentPayload else { return }
        
        let serviceUUID = CBUUID(string: SERVICE_UUID_STR)
        let advertisementData: [String: Any] = [
            CBAdvertisementDataServiceUUIDsKey: [serviceUUID],
            CBAdvertisementDataManufacturerDataKey: payload
        ]
        
        peripheralManager.startAdvertising(advertisementData)
    }

    func peripheralManagerDidUpdateState(_ peripheral: CBPeripheralManager) {
        onStateChanged(peripheral.state)
        if peripheral.state == .poweredOn && isAdvertisingReq {
            startActualAdvertising()
        }
    }
}
