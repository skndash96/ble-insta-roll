import CoreBluetooth
import ExpoModulesCore
import Foundation

class MasterManager: NSObject, CBCentralManagerDelegate, CBPeripheralManagerDelegate {
    // Top-Level Constants
    private let SERVICE_UUID_STR = "0000180D-0000-1000-8000-00805F9B34FB"
    private let MANUFACTURER_ID: UInt16 = 0xFFFF
    private let PAYLOAD_UPDATE_INTERVAL: TimeInterval = 0.5
    
    private var centralManager: CBCentralManager!
    private var peripheralManager: CBPeripheralManager!
    private let eventEmitter: (String, [String: Any]) -> Void
    
    // State
    private var sessionId: UUID?
    private var startedAt: Int64 = 0
    private var endsAt: Int64 = 0
    private var slaveCount: Int = 0
    private var bitmap: [UInt8] = []
    
    // Hardcoded roster for now: map of hash(sessionId + email) -> (email, bitmapIndex)
    private let slaveRoster: [String: (String, Int)] = [
        "543b0cd3544d4fa7a450a5d904cd5c6dd1ee61ea2ba79118814b021ea1e03938": ("test1@example.com", 0),
        "4f2178db8eaf3f495bcbff48c9a417365c6baa435c2820a878fc72ba3c393005": ("test2@example.com", 1)
    ]
    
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
        
        self.startPromise = promise
        
        eventEmitter("onLog", ["message": "Master Flow started"])
        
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
        eventEmitter("onLog", ["message": "Master started scanning"])
        // We scan for specific service to catch manufacturer data and reduce wakeups
        let serviceUUID = CBUUID(string: SERVICE_UUID_STR)
        centralManager.scanForPeripherals(withServices: [serviceUUID], options: [CBCentralManagerScanOptionAllowDuplicatesKey: true])
    }
    
    private func startActualAdvertising() {
        eventEmitter("onLog", ["message": "Master started advertising"])
        // Will start initially, then timer updates it
        updateAdvertisement()
        
        DispatchQueue.main.async { [weak self] in
            self?.updateTimer?.invalidate()
            self?.updateTimer = Timer.scheduledTimer(withTimeInterval: self?.PAYLOAD_UPDATE_INTERVAL ?? 0.5, repeats: true) { _ in
                self?.updateAdvertisement()
            }
        }
        
        startPromise?.resolve(true)
        startPromise = nil
    }
    
    private func updateAdvertisement() {
        guard peripheralManager.state == .poweredOn, let sessionId = sessionId else { return }
        
        eventEmitter("onLog", ["message": "Master payload tick"])
        
        peripheralManager.stopAdvertising()
        
        var mfData = Data()
        
        // 🚨 iOS FIX: Apple requires the Manufacturer ID (0xFFFF) to be prepended in order to match Android!
        var manufacturerIdLe = MANUFACTURER_ID.littleEndian
        mfData.append(Data(bytes: &manufacturerIdLe, count: MemoryLayout<UInt16>.size))
        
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
        
        let serviceUUID = CBUUID(string: SERVICE_UUID_STR)
        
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
        guard let _ = sessionId else { return }
        
        if let manufacturerData = advertisementData[CBAdvertisementDataManufacturerDataKey] as? Data {
            if manufacturerData.count >= 34 { // 2 bytes ID + 32 bytes SHA256
                let hashData = manufacturerData.subdata(in: 2..<34)
                let hashStr = hashData.map { String(format: "%02x", $0) }.joined()
                
                if let studentInfo = slaveRoster[hashStr] {
                    let email = studentInfo.0
                    let index = studentInfo.1
                    
                    if index < slaveCount {
                        setBitmapBit(index)
                        eventEmitter("onSlaveFound", [
                            "slaveId": hashStr,
                            "email": email,
                            "index": index
                        ])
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
