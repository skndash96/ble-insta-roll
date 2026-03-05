package expo.modules.blemodule.logic

import java.nio.ByteBuffer
import java.util.UUID

object BlePayload {
    fun buildHubPayload(
            sessionId: UUID,
            startedAt: Long,
            endsAt: Long,
            nodeCount: Int,
            bitmap: ByteArray
    ): ByteArray {
        val buffer = ByteBuffer.allocate(33 + bitmap.size) // 16+8+8+1 = 33
        buffer.putLong(sessionId.mostSignificantBits)
        buffer.putLong(sessionId.leastSignificantBits)
        buffer.putLong(startedAt)
        buffer.putLong(endsAt)
        buffer.put(nodeCount.toByte())
        buffer.put(bitmap)
        return buffer.array()
    }

    fun buildNodePayload(nodeIdHash: ByteArray): ByteArray {
        val buffer = ByteBuffer.allocate(32) // 32 bytes SHA256
        buffer.put(nodeIdHash)
        return buffer.array()
    }

    data class HubPayloadInfo(
            val sessionId: UUID,
            val startedAt: Long,
            val endsAt: Long,
            val nodeCount: Int,
            val bitmap: ByteArray
    )

    fun parseHubPayload(data: ByteArray): HubPayloadInfo? {
        if (data.size < 34) return null // Needs to be at least 33 + minimum bitmap size of 1

        val buffer = ByteBuffer.wrap(data)
        val mostSigBits = buffer.long
        val leastSigBits = buffer.long
        val sessionId = UUID(mostSigBits, leastSigBits)
        val startedAt = buffer.long
        val endsAt = buffer.long
        val nodeCount = buffer.get().toInt()
        
        val bitmapBytes = ByteArray(Math.ceil(nodeCount / 8.0).toInt())
        if (data.size >= 33 + bitmapBytes.size) {
            buffer.get(bitmapBytes)
        } else {
            return null
        }

        return HubPayloadInfo(sessionId, startedAt, endsAt, nodeCount, bitmapBytes)
    }
}
