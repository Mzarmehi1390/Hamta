package app.hamta.messenger.mesh

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import android.util.Log
import app.hamta.messenger.protocol.HamtaPacket
import app.hamta.messenger.protocol.MessageType
import app.hamta.messenger.protocol.SpecialRecipients
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages store-and-forward messaging for offline peers.
 *
 * The queue is persisted to private app storage so messages survive process death
 * and app restarts. A cached message stays in the queue until the receiver's
 * delivery ACK arrives ([markMessageAsDelivered]); failed or unacknowledged
 * deliveries are retried when the peer reconnects or on the periodic maintenance
 * pass.
 */
class StoreForwardManager(
    context: Context? = null
) {

    companion object {
        private const val TAG = "StoreForwardManager"
        private const val PREFS_NAME = "store_forward_queue"
        private const val KEY_QUEUE_JSON = "queue_json"
        private const val MESSAGE_CACHE_TIMEOUT = app.hamta.messenger.util.AppConstants.StoreForward.MESSAGE_CACHE_TIMEOUT_MS  // 12 hours for regular peers
        private const val MAX_CACHED_MESSAGES = app.hamta.messenger.util.AppConstants.StoreForward.MAX_CACHED_MESSAGES  // For regular peers
        private const val MAX_CACHED_MESSAGES_FAVORITES = app.hamta.messenger.util.AppConstants.StoreForward.MAX_CACHED_MESSAGES_FAVORITES  // For favorites
        private const val CLEANUP_INTERVAL = app.hamta.messenger.util.AppConstants.StoreForward.CLEANUP_INTERVAL_MS // 10 minutes
        private const val RETRY_INTERVAL_MS = 30_000L
    }

    /**
     * Data class for stored messages
     */
    private data class StoredMessage(
        val packet: HamtaPacket,
        val timestamp: Long,
        val messageID: String,
        val isForFavorite: Boolean,
        var lastAttemptAt: Long = 0L
    )

    // Message storage
    private val cacheLock = Any()
    private val messageCache = mutableListOf<StoredMessage>()
    private val favoriteMessageQueue = ConcurrentHashMap<String, MutableList<StoredMessage>>()
    private val deliveredMessages = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val sendingPeers = ConcurrentHashMap.newKeySet<String>()

    // Delegate for callbacks
    var delegate: StoreForwardManagerDelegate? = null

    // Optional persistence (null in unit tests without Android context)
    private val prefs: SharedPreferences? = context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // Coroutines
    private val managerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    init {
        restorePersistedMessages()
        startPeriodicCleanup()
    }

    /**
     * Cache message for offline delivery
     */
    fun cacheMessage(packet: HamtaPacket, messageID: String) {
        // Skip certain message types (same as iOS)
        if (packet.type == MessageType.NOISE_HANDSHAKE.value ||
            packet.type == MessageType.NOISE_ENCRYPTED.value ||
            packet.type == MessageType.ANNOUNCE.value ||
            packet.type == MessageType.LEAVE.value) {
            Log.d(TAG, "Skipping cache for message type: ${packet.type}")
            return
        }

        // Don't cache broadcast messages
        if (packet.recipientID != null && packet.recipientID.contentEquals(SpecialRecipients.BROADCAST)) {
            Log.d(TAG, "Skipping cache for broadcast message")
            return
        }

        // Determine if this is for a favorite peer (peer IDs are the 16-char hex form)
        val recipientPeerID = packet.recipientID?.let { recipientID ->
            recipientID.joinToString("") { "%02x".format(it) }
        }?.lowercase()

        if (recipientPeerID.isNullOrEmpty()) {
            Log.w(TAG, "Cannot cache message without valid recipient")
            return
        }

        if (deliveredMessages.contains(messageID)) {
            Log.d(TAG, "Skipping cache for already delivered message $messageID")
            return
        }

        val isForFavorite = delegate?.isFavorite(recipientPeerID) ?: false

        val storedMessage = StoredMessage(
            packet = packet,
            timestamp = System.currentTimeMillis(),
            messageID = messageID,
            isForFavorite = isForFavorite
        )

        synchronized(cacheLock) {
            if (isForFavorite) {
                val queue = favoriteMessageQueue.getOrPut(recipientPeerID) { mutableListOf() }
                if (queue.none { it.messageID == messageID }) {
                    queue.add(storedMessage)
                    if (queue.size > MAX_CACHED_MESSAGES_FAVORITES) {
                        queue.removeAt(0)
                    }
                }
                Log.d(TAG, "Cached message for favorite peer $recipientPeerID (${queue.size} total)")
            } else {
                cleanupMessageCacheLocked()
                if (messageCache.none { it.messageID == messageID }) {
                    messageCache.add(storedMessage)
                    if (messageCache.size > MAX_CACHED_MESSAGES) {
                        messageCache.removeAt(0)
                    }
                }
                Log.d(TAG, "Cached message for peer $recipientPeerID (${messageCache.size} total in cache)")
            }
            persistLocked()
        }
    }

    /**
     * Send cached messages to peer when they come online.
     *
     * Messages are NOT removed here. They stay in the durable queue and are
     * retried until [markMessageAsDelivered] receives the delivery ACK.
     */
    fun sendCachedMessages(peerID: String) {
        val peerKey = peerID.lowercase()
        if (!sendingPeers.add(peerKey)) {
            return
        }

        managerScope.launch {
            try {
                cleanupMessageCache()
                val now = System.currentTimeMillis()

                val messagesToSend = synchronized(cacheLock) {
                    val favoriteMessages = favoriteMessageQueue[peerKey]
                        ?.filter { !deliveredMessages.contains(it.messageID) }
                        .orEmpty()
                    val regularMessages = messageCache.filter { storedMessage ->
                        !deliveredMessages.contains(storedMessage.messageID) &&
                            recipientIdOf(storedMessage) == peerKey
                    }
                    (favoriteMessages + regularMessages)
                        .distinctBy { it.messageID }
                        .sortedBy { it.timestamp }
                }

                var attempted = 0
                for (storedMessage in messagesToSend) {
                    if (deliveredMessages.contains(storedMessage.messageID)) continue
                    val last = storedMessage.lastAttemptAt
                    if (last != 0L && now - last < RETRY_INTERVAL_MS) continue

                    storedMessage.lastAttemptAt = System.currentTimeMillis()
                    delegate?.sendPacket(storedMessage.packet)
                    attempted++
                    delay(10L)
                }

                if (attempted > 0) {
                    Log.i(TAG, "Attempted delivery of $attempted cached message(s) to $peerID; awaiting ACK")
                }
                synchronized(cacheLock) { persistLocked() }
            } finally {
                sendingPeers.remove(peerKey)
            }
        }
    }

    /**
     * Check if message should be cached for peer
     */
    fun shouldCacheForPeer(recipientPeerID: String): Boolean {
        // Check if recipient is offline and should cache for favorites
        val isOffline = !(delegate?.isPeerOnline(recipientPeerID) ?: false)
        val isRecipientFavorite = delegate?.isFavorite(recipientPeerID) ?: false

        return isOffline && isRecipientFavorite
    }

    /**
     * Mark message as delivered (called when a delivery ACK is received).
     * Only now is the message removed from the durable queue.
     */
    fun markMessageAsDelivered(messageID: String) {
        deliveredMessages.add(messageID)
        synchronized(cacheLock) {
            val before = messageCache.size + favoriteMessageQueue.values.sumOf { it.size }
            messageCache.removeAll { it.messageID == messageID }
            val emptyPeers = mutableListOf<String>()
            favoriteMessageQueue.forEach { (peer, queue) ->
                queue.removeAll { it.messageID == messageID }
                if (queue.isEmpty()) emptyPeers.add(peer)
            }
            emptyPeers.forEach { favoriteMessageQueue.remove(it) }
            val after = messageCache.size + favoriteMessageQueue.values.sumOf { it.size }
            if (after != before || prefs != null) {
                persistLocked()
            }
            if (after != before) {
                Log.d(TAG, "Removed delivered message $messageID from store-and-forward queue")
            }
        }
    }

    /**
     * Get cached message count for peer
     */
    fun getCachedMessageCount(peerID: String): Int {
        val peerKey = peerID.lowercase()
        synchronized(cacheLock) {
            val favoriteCount = favoriteMessageQueue[peerKey]?.size ?: 0
            val regularCount = messageCache.count { recipientIdOf(it) == peerKey }
            return favoriteCount + regularCount
        }
    }

    /**
     * Get debug information
     */
    fun getDebugInfo(): String {
        synchronized(cacheLock) {
            return buildString {
                appendLine("=== Store-Forward Manager Debug Info ===")
                appendLine("Regular Cache: ${messageCache.size}/$MAX_CACHED_MESSAGES")
                appendLine("Favorite Queues: ${favoriteMessageQueue.size}")

                favoriteMessageQueue.forEach { (peerID, messages) ->
                    appendLine("  - $peerID: ${messages.size} messages")
                }

                appendLine("Delivered Messages: ${deliveredMessages.size}")

                // Cache age analysis
                val now = System.currentTimeMillis()
                val regularCacheAges = messageCache.map { (now - it.timestamp) / 1000 }
                if (regularCacheAges.isNotEmpty()) {
                    val avgAge = regularCacheAges.average().toInt()
                    val maxAge = regularCacheAges.maxOrNull() ?: 0
                    appendLine("Regular Cache Age: avg ${avgAge}s, max ${maxAge}s")
                }
            }
        }
    }

    /**
     * Start periodic cleanup and retry pass
     */
    private fun startPeriodicCleanup() {
        managerScope.launch {
            while (isActive) {
                delay(CLEANUP_INTERVAL)
                cleanupMessageCache()
                cleanupDeliveredMessages()
                retryOnlinePeers()
            }
        }
    }

    private fun retryOnlinePeers() {
        val peers = synchronized(cacheLock) {
            val ids = mutableSetOf<String>()
            ids.addAll(favoriteMessageQueue.keys)
            messageCache.forEach { recipientIdOf(it)?.let(ids::add) }
            ids.toList()
        }
        peers.forEach { peerID ->
            try {
                if (delegate?.isPeerOnline(peerID) == true) {
                    sendCachedMessages(peerID)
                }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Clean up old cached messages (not for favorites)
     */
    private fun cleanupMessageCache() {
        synchronized(cacheLock) {
            cleanupMessageCacheLocked()
        }
    }

    private fun cleanupMessageCacheLocked() {
        val cutoffTime = System.currentTimeMillis() - MESSAGE_CACHE_TIMEOUT
        val sizeBefore = messageCache.size
        val removed = messageCache.removeAll { msg ->
            deliveredMessages.contains(msg.messageID) || (!msg.isForFavorite && msg.timestamp < cutoffTime)
        }
        if (removed) {
            val removedCount = sizeBefore - messageCache.size
            Log.d(TAG, "Cleaned up $removedCount old cached messages")
            persistLocked()
        }
    }

    /**
     * Clean up delivered messages set (prevent memory leak)
     */
    private fun cleanupDeliveredMessages() {
        if (deliveredMessages.size > 1000) {
            Log.d(TAG, "Clearing delivered messages set (${deliveredMessages.size} entries)")
            deliveredMessages.clear()
        }
    }

    /**
     * Clear all cached data
     */
    fun clearAllCache() {
        synchronized(cacheLock) {
            messageCache.clear()
            favoriteMessageQueue.clear()
            deliveredMessages.clear()
            sendingPeers.clear()
            persistLocked()
        }
        Log.d(TAG, "Cleared all cached message data")
    }

    /**
     * Force cleanup for testing
     */
    fun forceCleanup() {
        cleanupMessageCache()
        cleanupDeliveredMessages()
    }

    /**
     * Shutdown the manager. Persist the queue so messages survive process death;
     * do not wipe durable storage.
     */
    fun shutdown() {
        try {
            synchronized(cacheLock) { persistLocked() }
        } catch (_: Exception) { }
        managerScope.cancel()
    }

    // ============== Persistence ==============

    private fun recipientIdOf(message: StoredMessage): String? {
        return message.packet.recipientID?.let { recipientID ->
            recipientID.joinToString("") { "%02x".format(it) }
        }?.lowercase()
    }

    private fun restorePersistedMessages() {
        val prefs = prefs ?: return
        try {
            val raw = prefs.getString(KEY_QUEUE_JSON, null) ?: return
            if (raw.isBlank()) return
            val array = JSONArray(raw)
            val now = System.currentTimeMillis()
            synchronized(cacheLock) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val messageID = obj.optString("id", "")
                    val packetB64 = obj.optString("packet", "")
                    if (messageID.isBlank() || packetB64.isBlank()) continue
                    val packet = try {
                        HamtaPacket.fromBinaryData(Base64.decode(packetB64, Base64.NO_WRAP))
                    } catch (_: Exception) {
                        null
                    } ?: continue
                    val timestamp = obj.optLong("timestamp", now)
                    val isForFavorite = obj.optBoolean("favorite", false)
                    val lastAttemptAt = obj.optLong("lastAttemptAt", 0L)
                    if (!isForFavorite && timestamp < now - MESSAGE_CACHE_TIMEOUT) continue
                    val stored = StoredMessage(packet, timestamp, messageID, isForFavorite, lastAttemptAt)
                    val recipient = recipientIdOf(stored)
                    if (isForFavorite && !recipient.isNullOrEmpty()) {
                        val queue = favoriteMessageQueue.getOrPut(recipient) { mutableListOf() }
                        if (queue.none { it.messageID == messageID }) {
                            queue.add(stored)
                        }
                    } else {
                        if (messageCache.none { it.messageID == messageID }) {
                            messageCache.add(stored)
                        }
                    }
                }
                while (messageCache.size > MAX_CACHED_MESSAGES) messageCache.removeAt(0)
                favoriteMessageQueue.forEach { (_, queue) ->
                    while (queue.size > MAX_CACHED_MESSAGES_FAVORITES) queue.removeAt(0)
                }
            }
            val restored = messageCache.size + favoriteMessageQueue.values.sumOf { it.size }
            if (restored > 0) {
                Log.i(TAG, "Restored $restored pending message(s) from durable store-and-forward queue")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to restore store-and-forward queue: ${e.message}")
        }
    }

    private fun persistLocked() {
        val prefs = prefs ?: return
        try {
            val array = JSONArray()
            fun append(message: StoredMessage) {
                if (deliveredMessages.contains(message.messageID)) return
                val bytes = message.packet.toBinaryData() ?: return
                val obj = JSONObject()
                obj.put("id", message.messageID)
                obj.put("packet", Base64.encodeToString(bytes, Base64.NO_WRAP))
                obj.put("timestamp", message.timestamp)
                obj.put("favorite", message.isForFavorite)
                obj.put("lastAttemptAt", message.lastAttemptAt)
                array.put(obj)
            }
            messageCache.forEach(::append)
            favoriteMessageQueue.values.forEach { queue -> queue.forEach(::append) }
            prefs.edit().putString(KEY_QUEUE_JSON, array.toString()).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist store-and-forward queue: ${e.message}")
        }
    }
}

/**
 * Delegate interface for store-forward manager callbacks
 */
interface StoreForwardManagerDelegate {
    fun isFavorite(peerID: String): Boolean
    fun isPeerOnline(peerID: String): Boolean
    fun sendPacket(packet: HamtaPacket)
}
