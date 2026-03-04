import CoreBluetooth
import ExpoModulesCore
import Foundation

class SlaveManager: NSObject, CBCentralManagerDelegate, CBPeripheralManagerDelegate {
    // Top-Level Constants
    private let SERVICE_UUID_STR = "0000180D-0000-1000-8000-00805F9B34FB"
    private let MANUFACTURER_ID: UInt16 = 0xFFFF
    private let BURST_DURATION_MS = 100 // Updated to match Android
    private let SCAN_TIMEOUT_MS = 2000
    
    private var centralManager: CBCentralManager!
    private var peripheralManager: CBPeripheralManager!
    private let eventEmitter: (String, [String: Any]) -> Void
    private var masterSessionId: UUID?
    private var myIdHashBytes: [UInt8] = []
    private var myIndex: Int = -1
    
    private var isLooping = false
    private var isAcked = false
    
    init(eventEmitter: @escaping (String, [String: Any]) -> Void) {
        self.eventEmitter = eventEmitter
        super.init()
        self.centralManager = CBCentralManager(delegate: self, queue: nil)
        self.peripheralManager = CBPeripheralManager(delegate: self, queue: nil)
    }
    
    func startSlaveFlow(sessionIdStr: String, myIdHashStr: String, bitmapIndex: Int, promise: Promise) {
        guard let uuid = UUID(uuidString: sessionIdStr) else {
            promise.reject("ERR_ARGS", "Invalid UUID")
            return
        }
        
        let hashStrRaw = myIdHashStr.replacingOccurrences(of: " ", with: "")
        var hashBytes = [UInt8]()
        for i in stride(from: 0, to: hashStrRaw.count, by: 2) {
            let start = hashStrRaw.index(hashStrRaw.startIndex, offsetBy: i)
            let end = hashStrRaw.index(start, offsetBy: 2)
            if let byte = UInt8(hashStrRaw[start..<end], radix: 16) {
                hashBytes.append(byte)
            }
        }
        
        if hashBytes.count != 32 {
            promise.reject("ERR_ARGS", "Hash must be 32 bytes")
            return
        }
        
        self.masterSessionId = uuid
        self.myIdHashBytes = hashBytes
        self.myIndex = bitmapIndex
        self.isAcked = false
        self.isLooping = true
        
        promise.resolve(true)
        eventEmitter("onLog", ["message": "Slave Flow started"])
        runRetryLoop()
    }
    
    func stopSlaveFlow(promise: Promise) {
        isLooping = false
        centralManager.stopScan()
        peripheralManager.stopAdvertising()
        promise.resolve(true)
    }
    
    private func runRetryLoop() {
        guard isLooping && !isAcked else { return }
        
        let delayMs = Int.random(in: 0...2000) + (Int.random(in: 0...100) * myIndex)
        
        DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(delayMs)) { [weak self] in
            guard let self = self, self.isLooping, !self.isAcked else { return }
            self.eventEmitter("onLog", ["message": "Slave retrying"])
            self.advertiseBurst()
        }
    }
    
    private func advertiseBurst() {
        guard peripheralManager.state == .poweredOn, let _ = masterSessionId else {
            // BLE maybe not ready, just reschedule
            scheduleNextLoopIteration(delayMs: 1000)
            return
        }
        
        eventEmitter("onLog", ["message": "Slave starting burst"])
        
        var mfData = Data()
        
        // 🚨 iOS FIX: Apple requires the Manufacturer ID (0xFFFF) to be prepended in order to match Android!
        var manufacturerIdLe = MANUFACTURER_ID.littleEndian
        mfData.append(Data(bytes: &manufacturerIdLe, count: MemoryLayout<UInt16>.size))
        
        mfData.append(contentsOf: myIdHashBytes)
        
        let serviceUUID = CBUUID(string: SERVICE_UUID_STR)
        let advertisementData: [String: Any] = [
            CBAdvertisementDataServiceUUIDsKey: [serviceUUID],
            CBAdvertisementDataManufacturerDataKey: mfData
        ]
        
        peripheralManager.startAdvertising(advertisementData)
        
        DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(BURST_DURATION_MS)) { [weak self] in
            guard let self = self, self.isLooping, !self.isAcked else { return }
            self.peripheralManager.stopAdvertising()
            self.startScanningForAck()
        }
    }
    
    private func startScanningForAck() {
        guard centralManager.state == .poweredOn else {
            scheduleNextLoopIteration(delayMs: 1000)
            return
        }
        
        eventEmitter("onLog", ["message": "Slave scanning for ACK"])
        
        let serviceUUID = CBUUID(string: SERVICE_UUID_STR)
        centralManager.scanForPeripherals(withServices: [serviceUUID], options: [CBCentralManagerScanOptionAllowDuplicatesKey: true])
        
        // Timeout
        DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(SCAN_TIMEOUT_MS)) { [weak self] in
            guard let self = self, self.isLooping else { return }
            self.centralManager.stopScan()
            if !self.isAcked {
                self.scheduleNextLoopIteration(delayMs: Int.random(in: 0...1000))
            }
        }
    }
    
    private func scheduleNextLoopIteration(delayMs: Int) {
        DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(delayMs)) { [weak self] in
            self?.runRetryLoop()
        }
    }
    
    // MARK: - CBCentralManagerDelegate
    
    func centralManagerDidUpdateState(_ central: CBCentralManager) {}
    
    func centralManager(_ central: CBCentralManager, didDiscover peripheral: CBPeripheral, advertisementData: [String : Any], rssi RSSI: NSNumber) {
        guard !isAcked, isLooping, let masterSessionId = masterSessionId else { return }
        
        if let manufacturerData = advertisementData[CBAdvertisementDataManufacturerDataKey] as? Data {
            if manufacturerData.count >= 36 { // Min size (34 in Android + 2 byte prepended ID)
                // Offset by 2 to skip the Manufacturer ID
                let uuidData = manufacturerData.subdata(in: 2..<18)
                let uuidBytes = [UInt8](uuidData)
                let scannedUuidStr = String(format: "%02x%02x%02x%02x-%02x%02x-%02x%02x-%02x%02x-%02x%02x%02x%02x%02x%02x",
                                            uuidBytes[0], uuidBytes[1], uuidBytes[2], uuidBytes[3],
                                            uuidBytes[4], uuidBytes[5], uuidBytes[6], uuidBytes[7],
                                            uuidBytes[8], uuidBytes[9], uuidBytes[10], uuidBytes[11],
                                            uuidBytes[12], uuidBytes[13], uuidBytes[14], uuidBytes[15])
                
                if scannedUuidStr.uppercased() == masterSessionId.uuidString.uppercased() {
                    let slaveCountOffset = 34 // 2 (MF_ID) + 16 (uuid) + 8 (start) + 8 (end)
                    if manufacturerData.count > slaveCountOffset {
                        let slaveCount = Int(manufacturerData[slaveCountOffset])
                        
                        if myIndex < slaveCount {
                            let bitmapOffset = slaveCountOffset + 1
                            let bitmapSize = Int(ceil(Double(slaveCount) / 8.0))
                            
                            if manufacturerData.count >= bitmapOffset + bitmapSize {
                                let bitmapData = manufacturerData.subdata(in: bitmapOffset..<bitmapOffset+bitmapSize)
                                let bitmapBytes = [UInt8](bitmapData)
                                
                                let byteIndex = myIndex / 8
                                let bitIndex = myIndex % 8
                                
                                if byteIndex < bitmapBytes.count {
                                    let isSet = (bitmapBytes[byteIndex] & (1 << bitIndex)) != 0
                                    if isSet {
                                        isAcked = true
                                        isLooping = false
                                        centralManager.stopScan()
                                        eventEmitter("onSlaveAcked", ["index": myIndex])
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    
    // MARK: - CBPeripheralManagerDelegate
    
    func peripheralManagerDidUpdateState(_ peripheral: CBPeripheralManager) {}
}
