package com.roman.zemzeme.services

import android.content.Context
import com.roman.zemzeme.model.ZemzemeMessage
import com.roman.zemzeme.model.DeliveryStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide state store that survives Activity recreation.
 * The foreground Mesh service updates this store; UI subscribes/hydrates from it.
 *
 * When [init] has been called, every mutation is mirrored asynchronously to
 * [SecureMessageStore] so chat history survives process death and is encrypted
 * at rest with an Android Keystore key.
 */
object AppStateStore {
    // Timestamp of last account refresh — messages older than this are ignored
    @Volatile
    private var resetTimestamp: Long = 0L

    @Volatile
    private var secureStore: SecureMessageStore? = null

    // Keep in-memory history bounded (same cap as the encrypted on-disk archive)
    private const val MAX_MESSAGES_PER_CONVERSATION = 500
    private const val MAX_SEEN_IDS = 5000

    // Global de-dup set by message id to avoid duplicate keys in Compose lists.
    // Insertion-ordered so the oldest ids are evicted once the cap is reached.
    private val seenMessageIds = LinkedHashSet<String>()

    private fun markSeenLocked(id: String) {
        seenMessageIds.add(id)
        while (seenMessageIds.size > MAX_SEEN_IDS) {
            val iterator = seenMessageIds.iterator()
            if (!iterator.hasNext()) break
            iterator.next()
            iterator.remove()
        }
    }

    private fun <T> appendCapped(list: List<T>, item: T): List<T> {
        val base = if (list.size >= MAX_MESSAGES_PER_CONVERSATION) {
            list.takeLast(MAX_MESSAGES_PER_CONVERSATION - 1)
        } else {
            list
        }
        return base + item
    }
    // Connected peer IDs (mesh ephemeral IDs)
    private val _peers = MutableStateFlow<List<String>>(emptyList())
    val peers: StateFlow<List<String>> = _peers.asStateFlow()

    // Public mesh timeline messages (non-channel)
    private val _publicMessages = MutableStateFlow<List<ZemzemeMessage>>(emptyList())
    val publicMessages: StateFlow<List<ZemzemeMessage>> = _publicMessages.asStateFlow()

    // Private messages by peerID
    private val _privateMessages = MutableStateFlow<Map<String, List<ZemzemeMessage>>>(emptyMap())
    val privateMessages: StateFlow<Map<String, List<ZemzemeMessage>>> = _privateMessages.asStateFlow()

    // Channel messages by channel name
    private val _channelMessages = MutableStateFlow<Map<String, List<ZemzemeMessage>>>(emptyMap())
    val channelMessages: StateFlow<Map<String, List<ZemzemeMessage>>> = _channelMessages.asStateFlow()

    fun setPeers(ids: List<String>) {
        _peers.value = ids
    }

    /**
     * Initialize encrypted local persistence and hydrate previously stored history.
     * Safe to call multiple times.
     */
    fun init(context: Context) {
        synchronized(this) {
            if (secureStore != null) return
            val store = SecureMessageStore(context.applicationContext)
            secureStore = store
            val snapshot = runCatching { store.load() }
                .getOrDefault(MessageSnapshot())
            _publicMessages.value = snapshot.publicMessages.takeLast(MAX_MESSAGES_PER_CONVERSATION)
            _privateMessages.value = snapshot.privateMessages.mapValues { (_, list) ->
                list.takeLast(MAX_MESSAGES_PER_CONVERSATION)
            }
            _channelMessages.value = snapshot.channelMessages.mapValues { (_, list) ->
                list.takeLast(MAX_MESSAGES_PER_CONVERSATION)
            }
            snapshot.publicMessages.forEach { markSeenLocked(it.id) }
            snapshot.privateMessages.values.forEach { list -> list.forEach { markSeenLocked(it.id) } }
            snapshot.channelMessages.values.forEach { list -> list.forEach { markSeenLocked(it.id) } }
        }
    }

    private fun persistAsync() {
        val store = secureStore ?: return
        val snapshot = MessageSnapshot(
            publicMessages = _publicMessages.value,
            privateMessages = _privateMessages.value,
            channelMessages = _channelMessages.value
        )
        store.saveAsync(snapshot)
    }

    fun addPublicMessage(msg: ZemzemeMessage) {
        synchronized(this) {
            if (msg.timestamp.time < resetTimestamp) return
            if (seenMessageIds.contains(msg.id)) return
            markSeenLocked(msg.id)
            _publicMessages.value = appendCapped(_publicMessages.value, msg)
        }
        persistAsync()
    }

    /** Ensure an (possibly empty) private chat exists for [peerID], e.g. after a QR scan. */
    fun ensurePrivateChat(peerID: String) {
        synchronized(this) {
            if (_privateMessages.value.containsKey(peerID)) return
            val map = _privateMessages.value.toMutableMap()
            map[peerID] = emptyList()
            _privateMessages.value = map
        }
        persistAsync()
    }

    fun addPrivateMessage(peerID: String, msg: ZemzemeMessage) {        synchronized(this) {
            if (msg.timestamp.time < resetTimestamp) return
            if (seenMessageIds.contains(msg.id)) return
            markSeenLocked(msg.id)
            val map = _privateMessages.value.toMutableMap()
            map[peerID] = appendCapped(map[peerID] ?: emptyList(), msg)
            _privateMessages.value = map
        }
        persistAsync()
    }

    private fun statusPriority(status: DeliveryStatus?): Int = when (status) {
        null -> 0
        is DeliveryStatus.Sending -> 1
        is DeliveryStatus.Sent -> 2
        is DeliveryStatus.PartiallyDelivered -> 3
        is DeliveryStatus.Delivered -> 4
        is DeliveryStatus.Read -> 5
        is DeliveryStatus.Failed -> 0
    }

    fun updatePrivateMessageStatus(messageID: String, status: DeliveryStatus) {
        synchronized(this) {
            val map = _privateMessages.value.toMutableMap()
            var changed = false
            map.keys.toList().forEach { peer ->
                val list = map[peer]?.toMutableList() ?: mutableListOf()
                val idx = list.indexOfFirst { it.id == messageID }
                if (idx >= 0) {
                    val current = list[idx].deliveryStatus
                    // Do not downgrade (e.g., Read -> Delivered)
                    if (statusPriority(status) >= statusPriority(current)) {
                        list[idx] = list[idx].copy(deliveryStatus = status)
                        map[peer] = list
                        changed = true
                    }
                }
            }
            if (changed) {
                _privateMessages.value = map
            }
        }
        persistAsync()
    }

    fun addChannelMessage(channel: String, msg: ZemzemeMessage) {
        synchronized(this) {
            if (msg.timestamp.time < resetTimestamp) return
            if (seenMessageIds.contains(msg.id)) return
            markSeenLocked(msg.id)
            val map = _channelMessages.value.toMutableMap()
            map[channel] = appendCapped(map[channel] ?: emptyList(), msg)
            _channelMessages.value = map
        }
        persistAsync()
    }

    fun clearPublicMessages() {
        synchronized(this) {
            _publicMessages.value = emptyList()
        }
        persistAsync()
    }

    fun clearPrivateMessages(peerID: String) {
        synchronized(this) {
            val map = _privateMessages.value.toMutableMap()
            map.remove(peerID)
            _privateMessages.value = map
        }
        persistAsync()
    }

    fun clearChannelMessages(channel: String) {
        synchronized(this) {
            val map = _channelMessages.value.toMutableMap()
            map.remove(channel)
            _channelMessages.value = map
        }
        persistAsync()
    }

    fun clearAllChannelMessages() {
        synchronized(this) {
            _channelMessages.value = emptyMap()
        }
        persistAsync()
    }

    // Clear all in-memory state and the encrypted on-disk archive (panic mode)
    fun clear() {
        val store: SecureMessageStore?
        synchronized(this) {
            resetTimestamp = System.currentTimeMillis()
            seenMessageIds.clear()
            _peers.value = emptyList()
            _publicMessages.value = emptyList()
            _privateMessages.value = emptyMap()
            _channelMessages.value = emptyMap()
            store = secureStore
        }
        try { store?.clear() } catch (_: Exception) { }
    }
}
