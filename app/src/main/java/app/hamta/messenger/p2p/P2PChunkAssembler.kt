package app.hamta.messenger.p2p

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Reassembles multi-chunk P2P media transfers.
 * Mirrors BLE FragmentManager logic with a 30-second timeout.
 */
class P2PChunkAssembler {

    companion object {
        private const val TAG = "P2PChunkAssembler"

        /** Base inactivity window before a half-received transfer is dropped. */
        private const val BASE_TIMEOUT_MS = 30_000L

        /** Extra time granted per chunk so large photos are not cut off. */
        private const val PER_CHUNK_TIMEOUT_MS = 400L

        private const val CLEANUP_INTERVAL_MS = 10_000L

        /**
         * Hard ceiling on one assembled payload, to bound memory use. It matches
         * the sender-side file limit so a valid large photo or document is not
         * dropped after every chunk has already crossed the network.
         */
        private val MAX_ASSEMBLED_BYTES = app.hamta.messenger.util.AppConstants.Media.MAX_FILE_SIZE_BYTES.toInt()

        /** Simultaneous partial transfers we keep in memory. */
        private const val MAX_PENDING_TRANSFERS = 6
    }

    private data class ChunkState(
        val chunks: MutableMap<Int, ByteArray> = mutableMapOf(),
        val contentType: String,
        val fileName: String,
        val totalChunks: Int,
        @Volatile var lastActivityAt: Long = System.currentTimeMillis()
    ) {
        fun timeoutMs(): Long =
            BASE_TIMEOUT_MS + totalChunks.toLong() * PER_CHUNK_TIMEOUT_MS
    }

    // Completed result tuple: (raw bytes, contentType, fileName)
    data class AssembledMedia(val bytes: ByteArray, val contentType: String, val fileName: String)

    private val pending = ConcurrentHashMap<String, ChunkState>()
    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)

    init {
        scope.launch {
            while (isActive) {
                delay(CLEANUP_INTERVAL_MS)
                cleanup()
            }
        }
    }

    /**
     * Add a received chunk.
     * @return AssembledMedia when all chunks have arrived; null otherwise.
     */
    fun addChunk(
        chunkId: String,
        chunkIndex: Int,
        totalChunks: Int,
        contentType: String,
        fileName: String,
        chunkData: ByteArray
    ): AssembledMedia? {
        if (chunkId.isBlank() || totalChunks <= 0 || chunkIndex !in 0 until totalChunks) return null

        evictOldestIfNeeded(chunkId)

        val state = pending.getOrPut(chunkId) {
            ChunkState(contentType = contentType, fileName = fileName, totalChunks = totalChunks)
        }

        synchronized(state.chunks) {
            // Every arrival refreshes the inactivity window: a big photo that
            // trickles in over a slow radio must not be dropped half-way, which
            // is what used to make "some images never arrive".
            state.lastActivityAt = System.currentTimeMillis()
            state.chunks[chunkIndex] = chunkData
            Log.d(TAG, "Chunk $chunkIndex/$totalChunks received for $chunkId")

            if (state.chunks.size == totalChunks) {
                // Reassemble in index order
                val result = (0 until totalChunks).mapNotNull { i -> state.chunks[i] }
                if (result.size < totalChunks) {
                    Log.w(TAG, "Missing chunks for $chunkId")
                    return null
                }
                val totalSize = result.sumOf { it.size }
                if (totalSize > MAX_ASSEMBLED_BYTES) {
                    Log.w(TAG, "Dropping oversized transfer $chunkId ($totalSize bytes)")
                    pending.remove(chunkId)
                    return null
                }
                val assembled = ByteArray(totalSize)
                var offset = 0
                for (bytes in result) {
                    System.arraycopy(bytes, 0, assembled, offset, bytes.size)
                    offset += bytes.size
                }
                pending.remove(chunkId)
                Log.d(TAG, "Reassembled ${assembled.size} bytes for $chunkId")
                return AssembledMedia(assembled, state.contentType, state.fileName)
            }
        }
        return null
    }

    /** Keep the number of in-flight transfers bounded so memory cannot grow. */
    private fun evictOldestIfNeeded(incomingId: String) {
        if (pending.containsKey(incomingId) || pending.size < MAX_PENDING_TRANSFERS) return
        val oldest = pending.entries.minByOrNull { it.value.lastActivityAt } ?: return
        pending.remove(oldest.key)
        Log.d(TAG, "Evicted stale transfer ${oldest.key} to make room for $incomingId")
    }

    private fun cleanup() {
        val now = System.currentTimeMillis()
        val expired = pending.entries
            .filter { now - it.value.lastActivityAt > it.value.timeoutMs() }
            .map { it.key }
        expired.forEach { key ->
            pending.remove(key)
            Log.d(TAG, "Expired incomplete chunk transfer: $key")
        }
    }

    fun shutdown() {
        job.cancel()
    }
}
