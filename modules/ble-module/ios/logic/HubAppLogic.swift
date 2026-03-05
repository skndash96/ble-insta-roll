import ExpoModulesCore
import Foundation

class HubAppLogic {
    private let PAYLOAD_UPDATE_INTERVAL: TimeInterval = 0.5
    
    private let eventEmitter: (String, [String: Any]) -> Void
    private var scanner: BleScanner!
    private var advertiser: BleAdvertiser!
    
    // State
    private var sessionId: UUID?
    private var startedAt: Int64 = 0
    private var endsAt: Int64 = 0
    private var nodeCount: Int = 0
    private var bitmap: [UInt8] = []
    
    private let nodeRoster: [String: (String, Int)] = [
        "543b0cd3544d4fa7a450a5d904cd5c6dd1ee61ea2ba79118814b021ea1e03938": ("test1@example.com", 0),
        "4f2178db8eaf3f495bcbff48c9a417365c6baa435c2820a878fc72ba3c393005": ("test2@example.com", 1)
    ]
    
    private var startPromise: Promise?
    private var updateTimer: Timer?
    
    init(eventEmitter: @escaping (String, [String: Any]) -> Void) {
        self.eventEmitter = eventEmitter
        
        self.scanner = BleScanner(onDeviceFound: { [weak self] rssi, data in
            self?.handleDeviceFound(rssi: rssi, manufacturerData: data)
        }, onStateChanged: { _ in })
        
        self.advertiser = BleAdvertiser(onStateChanged: { _ in })
    }
    
    func startHubFlow(sessionIdStr: String, startedAt: Int64, endsAt: Int64, nodeCount: Int, promise: Promise) {
        guard let uuid = UUID(uuidString: sessionIdStr) else {
            promise.reject("ERR_ARGS", "Invalid session UUID")
            return
        }
        
        self.sessionId = uuid
        self.startedAt = startedAt
        self.endsAt = endsAt
        self.nodeCount = nodeCount
        
        let bitmapSize = Int(ceil(Double(nodeCount) / 8.0))
        self.bitmap = Array(repeating: 0, count: bitmapSize)
        
        self.startPromise = promise
        
        eventEmitter("onLog", ["message": "Hub Flow started"])
        
        startScanningAndAdvertising()
    }
    
    func stopHubFlow(promise: Promise) {
        updateTimer?.invalidate()
        updateTimer = nil
        
        scanner.stopScanning()
        advertiser.stopAdvertising()
        
        promise.resolve(true)
    }
    
    private func startScanningAndAdvertising() {
        eventEmitter("onLog", ["message": "Hub started scanning"])
        scanner.startScanning()
        
        eventEmitter("onLog", ["message": "Hub started advertising"])
        updateAdvertisement()
        
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            self.updateTimer?.invalidate()
            self.updateTimer = Timer.scheduledTimer(withTimeInterval: self.PAYLOAD_UPDATE_INTERVAL, repeats: true) { _ in
                self.updateAdvertisement()
            }
        }
        
        startPromise?.resolve(true)
        startPromise = nil
    }
    
    private func updateAdvertisement() {
        guard let sessionId = sessionId else { return }
        // eventEmitter("onLog", ["message": "Hub payload tick"])
        
        let payload = BlePayload.buildHubPayload(sessionId: sessionId, startedAt: startedAt, endsAt: endsAt, nodeCount: nodeCount, bitmap: bitmap)
        advertiser.updatePayload(payload: payload)
        // Ensure advertising is active
        advertiser.startAdvertising(payload: payload)
    }
    
    private func handleDeviceFound(rssi: NSNumber, manufacturerData: Data) {
        guard sessionId != nil else { return }
        
        if let hashStr = BlePayload.parseNodePayload(manufacturerData: manufacturerData) {
            if let studentInfo = nodeRoster[hashStr] {
                let email = studentInfo.0
                let index = studentInfo.1
                
                if index < nodeCount {
                    setBitmapBit(index)
                    eventEmitter("onNodeFound", [
                        "nodeId": hashStr,
                        "email": email,
                        "index": index
                    ])
                }
            }
        }
    }
    
    private func setBitmapBit(_ index: Int) {
        let byteIndex = index / 8
        let bitIndex = index % 8
        if byteIndex < bitmap.count {
            bitmap[byteIndex] |= (1 << bitIndex)
        }
    }
}
