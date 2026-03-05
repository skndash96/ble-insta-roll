import ExpoModulesCore
import Foundation

class NodeAppLogic {
    private let BURST_DURATION_MS = 100
    private let SCAN_TIMEOUT_MS = 2000
    
    private let eventEmitter: (String, [String: Any]) -> Void
    private var scanner: BleScanner!
    private var advertiser: BleAdvertiser!
    
    private var hubSessionId: UUID?
    private var myIdHashBytes: [UInt8] = []
    private var myIndex: Int = -1
    
    private var isLooping = false
    private var isAcked = false
    
    init(eventEmitter: @escaping (String, [String: Any]) -> Void) {
        self.eventEmitter = eventEmitter
        
        self.scanner = BleScanner(onDeviceFound: { [weak self] rssi, data in
            self?.handleDeviceFound(rssi: rssi, manufacturerData: data)
        }, onStateChanged: { _ in })
        
        self.advertiser = BleAdvertiser(onStateChanged: { _ in })
    }
    
    func startNodeFlow(sessionIdStr: String, myIdHashStr: String, bitmapIndex: Int, promise: Promise) {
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
        
        self.hubSessionId = uuid
        self.myIdHashBytes = hashBytes
        self.myIndex = bitmapIndex
        self.isAcked = false
        self.isLooping = true
        
        promise.resolve(true)
        eventEmitter("onLog", ["message": "Node Flow started"])
        runRetryLoop()
    }
    
    func stopNodeFlow(promise: Promise) {
        isLooping = false
        scanner.stopScanning()
        advertiser.stopAdvertising()
        promise.resolve(true)
    }
    
    private func runRetryLoop() {
        guard isLooping && !isAcked else { return }
        
        let delayMs = Int.random(in: 0...2000) + (Int.random(in: 0...100) * myIndex)
        
        DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(delayMs)) { [weak self] in
            guard let self = self, self.isLooping, !self.isAcked else { return }
            self.eventEmitter("onLog", ["message": "Node retrying"])
            self.advertiseBurst()
        }
    }
    
    private func advertiseBurst() {
        guard let _ = hubSessionId else {
            scheduleNextLoopIteration(delayMs: 1000)
            return
        }
        
        eventEmitter("onLog", ["message": "Node starting burst"])
        
        let payload = BlePayload.buildNodePayload(nodeIdHash: myIdHashBytes)
        advertiser.startAdvertising(payload: payload)
        
        DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(BURST_DURATION_MS)) { [weak self] in
            guard let self = self, self.isLooping, !self.isAcked else { return }
            self.advertiser.stopAdvertising()
            self.startScanningForAck()
        }
    }
    
    private func startScanningForAck() {
        eventEmitter("onLog", ["message": "Node scanning for ACK"])
        
        scanner.startScanning()
        
        // Timeout
        DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(SCAN_TIMEOUT_MS)) { [weak self] in
            guard let self = self, self.isLooping else { return }
            
            if !self.isAcked {
                self.scanner.stopScanning()
                self.scheduleNextLoopIteration(delayMs: Int.random(in: 0...1000))
            }
        }
    }
    
    private func scheduleNextLoopIteration(delayMs: Int) {
        DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(delayMs)) { [weak self] in
            self?.runRetryLoop()
        }
    }
    
    private func handleDeviceFound(rssi: NSNumber, manufacturerData: Data) {
        guard !isAcked, isLooping, let hubSessionId = hubSessionId else { return }
        
        if let hubInfo = BlePayload.parseHubPayload(manufacturerData: manufacturerData) {
            if hubInfo.sessionId == hubSessionId {
                if myIndex < hubInfo.nodeCount {
                    let byteIndex = myIndex / 8
                    let bitIndex = myIndex % 8
                    
                    if byteIndex < hubInfo.bitmap.count {
                        let isSet = (hubInfo.bitmap[byteIndex] & (1 << bitIndex)) != 0
                        if isSet {
                            isAcked = true
                            isLooping = false
                            scanner.stopScanning()
                            eventEmitter("onNodeAcked", ["index": myIndex])
                        }
                    }
                }
            }
        }
    }
}
