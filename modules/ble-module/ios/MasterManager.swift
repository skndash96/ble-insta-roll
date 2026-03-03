import CoreBluetooth
import ExpoModulesCore
import Foundation

class MasterManager: NSObject, CBCentralManagerDelegate, CBPeripheralManagerDelegate {
    private var centralManager: CBCentralManager!
    private var peripheralManager: CBPeripheralManager!
    private let eventEmitter: (String, [String: Any]) -> Void
    
    // State
    private let serviceUUIDStr = "0000180D-0000-1000-8000-00805F9B34FB"
    private var sessionId: UUID?
    private var startedAt: Int64 = 0
    private var endsAt: Int64 = 0
    private var slaveCount: Int = 0
    private var bitmap: [UInt8] = []
    private var slaveIdToBitmapIndex: [String: Int] = [:]
    
    private var startPromise: Promise?
    private var updateTimer: Timer?
    
    init(eventEmitter: @escaping (String, [String: Any]) -> Void) {
        self.eventEmitter = eventEmitter
        super.init()
        self.centralManager = CBCentralManager(delegate: self, queue: nil)
        self.peripheralManager = CBPeripheralManager(delegate: self, queue: nil)
    }
    
    func startMasterFlow(sessionIdStr: String, startedAt: Int64, endsAt: Int64, slaveCount: Int, promise: Promise) {
        guard let uuid = UUID(uuidString: sessionIdStr) else {
            promise.reject("ERR_ARGS", "Invalid session UUID")
            return
        }
        
        self.sessionId = uuid
        self.startedAt = startedAt
        self.endsAt = endsAt
        self.slaveCount = slaveCount
        
        let bitmapSize = Int(ceil(Double(slaveCount) / 8.0))
        self.bitmap = Array(repeating: 0, count: bitmapSize)
        self.slaveIdToBitmapIndex.removeAll()
        
        self.startPromise = promise
        
        startScanningAndAdvertising()
    }
    
    func stopMasterFlow(promise: Promise) {
        updateTimer?.invalidate()
        updateTimer = nil
        
        centralManager.stopScan()
        peripheralManager.stopAdvertising()
        
        promise.resolve(true)
    }
    
    private func startScanningAndAdvertising() {
        if centralManager.state == .poweredOn {
            startActualScanning()
        }
        if peripheralManager.state == .poweredOn {
            startActualAdvertising()
        }
    }
    
    private func startActualScanning() {
        // We scan for all peripherals to catch manufacturer data
        centralManager.scanForPeripherals(withServices: nil, options: [CBCentralManagerScanOptionAllowDuplicatesKey: true])
    }
    
    private func startActualAdvertising() {
        // Will start initially, then timer updates it
        updateAdvertisement()
        
        DispatchQueue.main.async { [weak self] in
            self?.updateTimer?.invalidate()
            self?.updateTimer = Timer.scheduledTimer(withTimeInterval: 0.3, repeats: true) { _ in
                self?.updateAdvertisement()
            }
        }
        
        startPromise?.resolve(true)
        startPromise = nil
    }
    
    private func updateAdvertisement() {
        guard peripheralManager.state == .poweredOn, let sessionId = sessionId else { return }
        
        peripheralManager.stopAdvertising()
        
        var mfData = Data()
        var uuidBytes = [UInt8](repeating: 0, count: 16)
        let sessionUuidStr = sessionId.uuidString.replacingOccurrences(of: "-", with: "")
        for i in 0..<16 {
            let start = sessionUuidStr.index(sessionUuidStr.startIndex, offsetBy: i * 2)
            let end = sessionUuidStr.index(start, offsetBy: 2)
            if let byte = UInt8(sessionUuidStr[start..<end], radix: 16) {
                uuidBytes[i] = byte
            }
        }
        
        mfData.append(contentsOf: uuidBytes)
        
        var startedAtBe = startedAt.bigEndian
        mfData.append(Data(bytes: &startedAtBe, count: MemoryLayout<Int64>.size))
        
        var endsAtBe = endsAt.bigEndian
        mfData.append(Data(bytes: &endsAtBe, count: MemoryLayout<Int64>.size))
        
        var sc = UInt8(slaveCount)
        mfData.append(Data(bytes: &sc, count: 1))
        
        mfData.append(contentsOf: bitmap)
        
        let serviceUUID = CBUUID(string: serviceUUIDStr)
        
        let advertisementData: [String: Any] = [
            CBAdvertisementDataServiceUUIDsKey: [serviceUUID],
            CBAdvertisementDataManufacturerDataKey: mfData
        ]
        
        peripheralManager.startAdvertising(advertisementData)
    }
    
    private func setBitmapBit(_ index: Int) {
        let byteIndex = index / 8
        let bitIndex = index % 8
        if byteIndex < bitmap.count {
            bitmap[byteIndex] |= (1 << bitIndex)
        }
    }
    
    // MARK: - CBCentralManagerDelegate
    
    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        if central.state == .poweredOn && sessionId != nil {
            startActualScanning()
        }
    }
    
    func centralManager(_ central: CBCentralManager, didDiscover peripheral: CBPeripheral, advertisementData: [String : Any], rssi RSSI: NSNumber) {
        guard let sessionId = sessionId else { return }
        
        if let manufacturerData = advertisementData[CBAdvertisementDataManufacturerDataKey] as? Data {
            if manufacturerData.count >= 48 { // UUID(16) + SHA256(32)
                let uuidData = manufacturerData.subdata(in: 0..<16)
                let uuidBytes = [UInt8](uuidData)
                let scannedUuidStr = String(format: "%02x%02x%02x%02x-%02x%02x-%02x%02x-%02x%02x-%02x%02x%02x%02x%02x%02x",
                                            uuidBytes[0], uuidBytes[1], uuidBytes[2], uuidBytes[3],
                                            uuidBytes[4], uuidBytes[5], uuidBytes[6], uuidBytes[7],
                                            uuidBytes[8], uuidBytes[9], uuidBytes[10], uuidBytes[11],
                                            uuidBytes[12], uuidBytes[13], uuidBytes[14], uuidBytes[15])
                
                if scannedUuidStr.uppercased() == sessionId.uuidString.uppercased() {
                    let hashData = manufacturerData.subdata(in: 16..<48)
                    let hashStr = hashData.map { String(format: "%02x", $0) }.joined()
                    
                    if slaveIdToBitmapIndex[hashStr] == nil {
                        let nextIndex = slaveIdToBitmapIndex.count
                        if nextIndex < slaveCount {
                            slaveIdToBitmapIndex[hashStr] = nextIndex
                        }
                    }
                    
                    if let index = slaveIdToBitmapIndex[hashStr], index < slaveCount {
                        setBitmapBit(index)
                        eventEmitter("onPacketReceived", ["slaveId": hashStr, "index": index])
                    }
                }
            }
        }
    }
    
    // MARK: - CBPeripheralManagerDelegate
    
    func peripheralManagerDidUpdateState(_ peripheral: CBPeripheralManager) {
        if peripheral.state == .poweredOn && sessionId != nil {
            startActualAdvertising()
        }
    }
}
