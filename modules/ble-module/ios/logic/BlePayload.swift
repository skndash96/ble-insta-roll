import Foundation

class BlePayload {
    static let MANUFACTURER_ID: UInt16 = 0xFFFF
    
    struct HubPayloadInfo {
        let sessionId: UUID
        let startedAt: Int64
        let endsAt: Int64
        let nodeCount: Int
        let bitmap: [UInt8]
    }

    static func buildHubPayload(sessionId: UUID, startedAt: Int64, endsAt: Int64, nodeCount: Int, bitmap: [UInt8]) -> Data {
        var mfData = Data()
        
        // Android requires Manufacturer ID to be prepended in iOS advertisement data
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
        
        var sc = UInt8(nodeCount)
        mfData.append(Data(bytes: &sc, count: 1))
        
        mfData.append(contentsOf: bitmap)
        
        return mfData
    }
    
    static func buildNodePayload(nodeIdHash: [UInt8]) -> Data {
        var mfData = Data()
        var manufacturerIdLe = MANUFACTURER_ID.littleEndian
        mfData.append(Data(bytes: &manufacturerIdLe, count: MemoryLayout<UInt16>.size))
        mfData.append(contentsOf: nodeIdHash)
        return mfData
    }
    
    static func parseHubPayload(manufacturerData: Data) -> HubPayloadInfo? {
        if manufacturerData.count >= 36 { // 2 bytes ID + 34 bytes standard payload
            let uuidData = manufacturerData.subdata(in: 2..<18)
            let uuidBytes = [UInt8](uuidData)
            let scannedUuidStr = String(format: "%02x%02x%02x%02x-%02x%02x-%02x%02x-%02x%02x-%02x%02x%02x%02x%02x%02x",
                                        uuidBytes[0], uuidBytes[1], uuidBytes[2], uuidBytes[3],
                                        uuidBytes[4], uuidBytes[5], uuidBytes[6], uuidBytes[7],
                                        uuidBytes[8], uuidBytes[9], uuidBytes[10], uuidBytes[11],
                                        uuidBytes[12], uuidBytes[13], uuidBytes[14], uuidBytes[15])
            
            guard let sessionId = UUID(uuidString: scannedUuidStr) else { return nil }
            
            let nodeCountOffset = 34 // 2 (MF_ID) + 16 (uuid) + 8 (start) + 8 (end)
            if manufacturerData.count > nodeCountOffset {
                let nodeCount = Int(manufacturerData[nodeCountOffset])
                let bitmapOffset = nodeCountOffset + 1
                let bitmapSize = Int(ceil(Double(nodeCount) / 8.0))
                
                if manufacturerData.count >= bitmapOffset + bitmapSize {
                    let bitmapData = manufacturerData.subdata(in: bitmapOffset..<bitmapOffset+bitmapSize)
                    let bitmapBytes = [UInt8](bitmapData)
                    
                    return HubPayloadInfo(
                        sessionId: sessionId,
                        startedAt: 0, // Ignored for node parsing for now
                        endsAt: 0,
                        nodeCount: nodeCount,
                        bitmap: bitmapBytes
                    )
                }
            }
        }
        return nil
    }

    static func parseNodePayload(manufacturerData: Data) -> String? {
        if manufacturerData.count >= 34 { // 2 bytes ID + 32 bytes SHA256
            let hashData = manufacturerData.subdata(in: 2..<34)
            return hashData.map { String(format: "%02x", $0) }.joined()
        }
        return nil
    }
}
