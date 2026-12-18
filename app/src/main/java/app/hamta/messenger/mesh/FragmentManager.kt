package app.hamta.messenger.mesh

import android.util.Log
import app.hamta.messenger.protocol.HamtaPacket
import app.hamta.messenger.protocol.MessageType
import app.hamta.messenger.protocol.MessagePadding
import app.hamta.messenger.model.FragmentPayload
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages message fragmentation and reassembly - 100% iOS Compatible
 * 
 * This implementation exactly matches iOS SimplifiedBluetoothService fragmentation:
 * - Same fragment payload structure (13-byte header + data)
 * - Same MTU thresholds and fragment sizes
 * - Same reassembly logic and timeout handling
 * - Uses new FragmentPayload model for type safety
 */
class FragmentManager {
    
    companion object {
        private const val TAG = "FragmentManager"
        // iOS values: 512 MTU threshold, 469 max fragment size (512 MTU - headers)
        private const val FRAGMENT_SIZE_THRESHOLD = app.hamta.messenger.util.AppConstants.Fragmentation.FRAGMENT_SIZE_THRESHOLD // Matches iOS: if data.count > 512
        private const val MAX_FRAGMENT_SIZE = app.hamta.messenger.util.AppConstants.Fragmentation.MAX_FRAGMENT_SIZE        // Matches iOS: maxFragmentSize = 469 
        private const val FRAGMENT_TIMEOUT = app.hamta.messenger.util.AppConstants.Fragmentation.FRAGMENT_TIMEOUT_MS     // Matches iOS: 30 seconds cleanup
        private const val CLEANUP_INTERVAL = app.hamta.messenger.util.AppConstants.Fragmentation.CLEANUP_INTERVAL_MS     // 10 seconds cleanup check

        /** Largest single payload accepted for fragmentation / reassembly. */
        private val MAX_PAYLOAD_BYTES = app.hamta.messenger.util.AppConstants.Media.MAX_FILE_SIZE_BYTES.toInt()

        /**
         * Upper bound for one fragment set. BLE carries ~450 useful bytes per
         * frame; this allows payloads up to roughly 3.5 MB and rejects anything
         * larger before it can queue tens of thousands of frames or allocate a
         * huge reassembly buffer.
         */
        private const val MAX_TOTAL_FRAGMENTS = 8192
    }
    
    // Fragment storage - iOS equivalent: incomingFragments: [String: [Int: Data]]
    private val incomingFragments = ConcurrentHashMap<String, MutableMap<Int, ByteArray>>()
    // iOS equivalent: fragmentMetadata: [String: (type: UInt8, total: Int, timestamp: Date)]
    private val fragmentMetadata = ConcurrentHashMap<String, Triple<UByte, Int, Long>>() // originalType, totalFragments, timestamp
    
    // Delegate for callbacks
    var delegate: FragmentManagerDelegate? = null
    
    // Coroutines
    private val managerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    
    init {
        startPeriodicCleanup()
    }
    
    /**
     * Create fragments from a large packet - 100% iOS Compatible
     * Matches iOS sendFragmentedPacket() implementation exactly
     */
    fun createFragments(packet: HamtaPacket, maxFragmentBytes: Int = MAX_FRAGMENT_SIZE, mtu: Int = 512): List<HamtaPacket> {
        try {
            Log.d(TAG, "🔀 Creating fragments for packet type ${packet.type}, payload: ${packet.payload.size} bytes")
        val encoded = packet.toBinaryData()
            if (encoded == null) {
                Log.e(TAG, "❌ Failed to encode packet to binary data")
                return emptyList()
            }
            Log.d(TAG, "📦 Encoded to ${encoded.size} bytes")
        
        // Fragment the unpadded frame; each fragment will be encoded (and padded) independently - iOS fix
        val fullData = try {
                MessagePadding.unpad(encoded)
            } catch (e: Exception) {
                Log.e(TAG, "❌ Failed to unpad data: ${e.message}", e)
                return emptyList()
            }
            Log.d(TAG, "📏 Unpadded to ${fullData.size} bytes")
        
        // iOS logic: if data.count > 512 && packet.type != MessageType.fragment.rawValue
        if (fullData.size <= FRAGMENT_SIZE_THRESHOLD) {
            return listOf(packet) // No fragmentation needed
        }
        
        val fragments = mutableListOf<HamtaPacket>()
        
        // iOS: let fragmentID = Data((0..<8).map { _ in UInt8.random(in: 0...255) })
        val fragmentID = FragmentPayload.generateFragmentID()
        
        if (fullData.size > MAX_PAYLOAD_BYTES) {
            Log.e(TAG, "Packet too large to fragment: ${fullData.size} bytes (max $MAX_PAYLOAD_BYTES)")
            return emptyList()
        }

        // iOS: stride(from: 0, to: fullData.count, by: maxFragmentSize)
        // Calculate dynamic fragment size to fit in MTU (512)
        // Packet = Header + Sender + Recipient + Route + FragmentHeader + Payload + PaddingBuffer
        val hasRoute = packet.route != null
        // v2 headers are longer; packet.version can be 2 even without a route.
        val headerSize = if (hasRoute || packet.version >= 2u.toUByte()) 15 else 13
        val senderSize = 8
        val recipientSize = if (packet.recipientID != null) 8 else 0
        // Route: 1 byte count + 8 bytes per hop
        val routeSize = if (hasRoute) (1 + (packet.route?.size ?: 0) * 8) else 0
        val fragmentHeaderSize = 13 // FragmentPayload header

        // Raw bytes of one fragment frame without padding.
        val baseOverhead = headerSize + senderSize + recipientSize + routeSize + fragmentHeaderSize
        val safeMtu = mtu.coerceAtLeast(64)
        val sendable = safeMtu - 3 // ATT header takes 3 bytes

        // Transports with larger frames (Nostr gift wraps) can ask for bigger
        // fragments; BLE keeps the tight MTU-derived limit. The receiver only
        // reads the fragment header, so any size reassembles the same way.
        // For BLE, the fragment size must also keep the PADDED frame within the
        // ATT payload: MessagePadding rounds frames up to 256/512/1024/2048
        // bytes, and a frame one byte larger than the MTU is dropped by the
        // stack (this silently broke transfers on MTU 247 links).
        val maxDataSize = if (maxFragmentBytes > MAX_FRAGMENT_SIZE) {
            maxFragmentBytes
        } else {
            var candidate = (sendable - baseOverhead).coerceAtMost(MAX_FRAGMENT_SIZE)
            while (candidate > 20 && paddedFragmentFrameSize(baseOverhead + candidate) > sendable) {
                candidate--
            }
            candidate.coerceIn(20, MAX_FRAGMENT_SIZE)
        }
        
        if (maxDataSize <= 0) {
            Log.e(TAG, "❌ Calculated maxDataSize is non-positive ($maxDataSize). Route too large?")
            return emptyList()
        }

        Log.d(TAG, "📏 Dynamic fragment size: $maxDataSize (MAX: $MAX_FRAGMENT_SIZE, Overhead: $baseOverhead, MTU: $safeMtu)")

        val fragmentChunks = stride(0, fullData.size, maxDataSize) { offset ->
            val endOffset = minOf(offset + maxDataSize, fullData.size)
            fullData.sliceArray(offset..<endOffset)
        }
        
        if (fragmentChunks.size > MAX_TOTAL_FRAGMENTS) {
            Log.e(TAG, "Packet needs ${fragmentChunks.size} fragments (max $MAX_TOTAL_FRAGMENTS); refusing to send")
            return emptyList()
        }

        Log.d(TAG, "Creating ${fragmentChunks.size} fragments for ${fullData.size} byte packet (iOS compatible)")
        
        // iOS: for (index, fragment) in fragments.enumerated()
        for (index in fragmentChunks.indices) {
            val fragmentData = fragmentChunks[index]
            
            // Create iOS-compatible fragment payload
            val fragmentPayload = FragmentPayload(
                fragmentID = fragmentID,
                index = index,
                total = fragmentChunks.size,
                originalType = packet.type,
                data = fragmentData
            )
            
            // iOS: MessageType.fragment.rawValue (single fragment type)
            // Fix: Fragments must inherit source route and use v2 if routed
            val fragmentPacket = HamtaPacket(
                version = if (packet.route != null) 2u else 1u,
                type = MessageType.FRAGMENT.value,
                ttl = packet.ttl,
                senderID = packet.senderID,
                recipientID = packet.recipientID,
                timestamp = packet.timestamp,
                payload = fragmentPayload.encode(),
                route = packet.route,
                signature = null // iOS: signature: nil
            )
            
            fragments.add(fragmentPacket)
        }
        
        Log.d(TAG, "✅ Created ${fragments.size} fragments successfully")
            return fragments
        } catch (e: Exception) {
            Log.e(TAG, "❌ Fragment creation failed: ${e.message}", e)
            Log.e(TAG, "❌ Packet type: ${packet.type}, payload: ${packet.payload.size} bytes")
            return emptyList()
        }
    }
    
    /**
     * Handle incoming fragment - 100% iOS Compatible  
     * Matches iOS handleFragment() implementation exactly
     */
    fun handleFragment(packet: HamtaPacket): HamtaPacket? {
        // iOS: guard packet.payload.count > 13 else { return }
        if (packet.payload.size < FragmentPayload.HEADER_SIZE) {
            Log.w(TAG, "Fragment packet too small: ${packet.payload.size}")
            return null
        }
        
        // Don't process our own fragments - iOS equivalent check
        // This would be done at a higher level but we'll include for safety
        
        try {
            // Use FragmentPayload for type-safe decoding
            val fragmentPayload = FragmentPayload.decode(packet.payload)
            if (fragmentPayload == null || !fragmentPayload.isValid()) {
                Log.w(TAG, "Invalid fragment payload")
                return null
            }
            if (fragmentPayload.total <= 0 || fragmentPayload.total > MAX_TOTAL_FRAGMENTS) {
                Log.w(TAG, "Rejecting fragment set with invalid total: ${fragmentPayload.total}")
                return null
            }
            
            // iOS: let fragmentID = packet.payload[0..<8].map { String(format: "%02x", $0) }.joined()
            val fragmentIDString = fragmentPayload.getFragmentIDString()
            
            Log.d(TAG, "Received fragment ${fragmentPayload.index}/${fragmentPayload.total} for fragmentID: $fragmentIDString, originalType: ${fragmentPayload.originalType}")
            
            // iOS: if incomingFragments[fragmentID] == nil
            if (!incomingFragments.containsKey(fragmentIDString)) {
                incomingFragments[fragmentIDString] = mutableMapOf()
                fragmentMetadata[fragmentIDString] = Triple(
                    fragmentPayload.originalType, 
                    fragmentPayload.total, 
                    System.currentTimeMillis()
                )
            }
            
            // iOS: incomingFragments[fragmentID]?[index] = Data(fragmentData)
            incomingFragments[fragmentIDString]?.put(fragmentPayload.index, fragmentPayload.data)

            // Refresh the inactivity stamp on every fragment. A photo sent over
            // BLE arrives as hundreds of fragments over many seconds; expiring the
            // whole set 30 s after its first fragment silently dropped big images.
            fragmentMetadata[fragmentIDString]?.let { (type, total, _) ->
                fragmentMetadata[fragmentIDString] = Triple(type, total, System.currentTimeMillis())
            }
            
            // iOS: if let fragments = incomingFragments[fragmentID], fragments.count == total
            val fragmentMap = incomingFragments[fragmentIDString]
            if (fragmentMap != null && fragmentMap.size == fragmentPayload.total) {
                Log.d(TAG, "All fragments received for $fragmentIDString, reassembling...")
                
                // iOS reassembly logic: for i in 0..<total { if let fragment = fragments[i] { reassembled.append(fragment) } }
                // Use a single growable byte stream instead of boxed bytes: a
                // large photo would otherwise create one boxed Byte per byte.
                val totalBytes = (0 until fragmentPayload.total).sumOf { i -> fragmentMap[i]?.size ?: 0 }
                val reassembledData = java.io.ByteArrayOutputStream(totalBytes.coerceAtLeast(0))
                for (i in 0 until fragmentPayload.total) {
                    fragmentMap[i]?.let { data -> reassembledData.write(data) }
                }
                
                // Decode the original packet bytes we reassembled, so flags/compression are preserved - iOS fix
                val originalPacket = HamtaPacket.fromBinaryData(reassembledData.toByteArray())
                // The set is finished either way: never keep a broken set around
                // where it can block the same fragment ID from being retried.
                incomingFragments.remove(fragmentIDString)
                fragmentMetadata.remove(fragmentIDString)
                if (originalPacket != null) {
                    // Suppress re-broadcast of the reassembled packet by zeroing TTL.
                    // We already relayed the incoming fragments; setting TTL=0 ensures
                    // PacketRelayManager will skip relaying this reconstructed packet.
                    val suppressedTtlPacket = originalPacket.copy(ttl = 0u.toUByte())
                    Log.d(TAG, "Successfully reassembled original (${reassembledData.size()} bytes); set TTL=0 to suppress relay")
                    return suppressedTtlPacket
                } else {
                    Log.e(TAG, "Failed to decode reassembled packet (${reassembledData.size()} bytes)")
                }
            } else {
                val received = fragmentMap?.size ?: 0
                Log.d(TAG, "Fragment ${fragmentPayload.index} stored, have $received/${fragmentPayload.total} fragments for $fragmentIDString")
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to handle fragment: ${e.message}")
        }
        
        return null
    }
    
    /**
     * Size of a fragment frame after BinaryProtocol padding (see
     * MessagePadding.optimalBlockSize / pad), so it can be compared to the
     * negotiated ATT payload size.
     */
    private fun paddedFragmentFrameSize(rawSize: Int): Int {
        val total = rawSize + 16
        val block = when {
            total <= 256 -> 256
            total <= 512 -> 512
            total <= 1024 -> 1024
            total <= 2048 -> 2048
            else -> return rawSize
        }
        val paddingNeeded = block - rawSize
        return if (paddingNeeded in 1..255) block else rawSize
    }

    /**
     * Helper function to match iOS stride functionality
     * stride(from: 0, to: fullData.count, by: maxFragmentSize)
     */
    private fun <T> stride(from: Int, to: Int, by: Int, transform: (Int) -> T): List<T> {
        val result = mutableListOf<T>()
        var current = from
        while (current < to) {
            result.add(transform(current))
            current += by
        }
        return result
    }
    
    /**
     * iOS cleanup - exactly matching performCleanup() implementation
     * Clean old fragments (> 30 seconds old)
     */
    private fun cleanupOldFragments() {
        val now = System.currentTimeMillis()
        val cutoff = now - FRAGMENT_TIMEOUT
        
        // iOS: let oldFragments = fragmentMetadata.filter { $0.value.timestamp < cutoff }.map { $0.key }
        val oldFragments = fragmentMetadata.filter { it.value.third < cutoff }.map { it.key }
        
        // iOS: for fragmentID in oldFragments { incomingFragments.removeValue(forKey: fragmentID) }
        for (fragmentID in oldFragments) {
            incomingFragments.remove(fragmentID)
            fragmentMetadata.remove(fragmentID)
        }
        
        if (oldFragments.isNotEmpty()) {
            Log.d(TAG, "Cleaned up ${oldFragments.size} old fragment sets (iOS compatible)")
        }
    }
    
    /**
     * Get debug information - matches iOS debugging
     */
    fun getDebugInfo(): String {
        return buildString {
            appendLine("=== Fragment Manager Debug Info (iOS Compatible) ===")
            appendLine("Active Fragment Sets: ${incomingFragments.size}")
            appendLine("Fragment Size Threshold: $FRAGMENT_SIZE_THRESHOLD bytes")
            appendLine("Max Fragment Size: $MAX_FRAGMENT_SIZE bytes")
            
            fragmentMetadata.forEach { (fragmentID, metadata) ->
                val (originalType, totalFragments, timestamp) = metadata
                val received = incomingFragments[fragmentID]?.size ?: 0
                val ageSeconds = (System.currentTimeMillis() - timestamp) / 1000
                appendLine("  - $fragmentID: $received/$totalFragments fragments, type: $originalType, age: ${ageSeconds}s")
            }
        }
    }
    
    /**
     * Start periodic cleanup of old fragments - matches iOS maintenance timer
     */
    private fun startPeriodicCleanup() {
        managerScope.launch {
            while (isActive) {
                delay(CLEANUP_INTERVAL)
                cleanupOldFragments()
            }
        }
    }
    
    /**
     * Clear all fragments
     */
    fun clearAllFragments() {
        incomingFragments.clear()
        fragmentMetadata.clear()
    }
    
    /**
     * Shutdown the manager
     */
    fun shutdown() {
        managerScope.cancel()
        clearAllFragments()
    }
}

/**
 * Delegate interface for fragment manager callbacks
 */
interface FragmentManagerDelegate {
    fun onPacketReassembled(packet: HamtaPacket)
}
