package app.hamta.messenger.ui

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import app.hamta.messenger.model.HamtaMessage
import app.hamta.messenger.util.DebugLogger
import java.util.*

/**
 * Handles channel management including creation, joining, leaving, and encryption
 */
class ChannelManager(
    private val state: ChatState,
    private val messageManager: MessageManager,
    private val dataManager: DataManager,
    private val coroutineScope: CoroutineScope
) {

    companion object {
        private const val TAG = "ChannelManager"

        /**
         * Wire marker for password-protected channel messages. The payload carries
         * the channel tag and AES-GCM ciphertext (IV + ct) so receivers without the
         * channel key cannot read the message.
         */
        const val ENCRYPTED_WIRE_PREFIX = "!ch1!"

        /** Envelope carrying channel + mentions around a mesh message. */
        const val MESSAGE_ENVELOPE_PREFIX = "!h1!"

        /** Channel metadata control packet (password-protected announcement). */
        const val CHANNEL_META_PREFIX = "!chm!"

        data class MessageEnvelope(
            val channel: String?,
            val mentions: List<String>,
            val content: String
        )

        private fun b64(data: ByteArray): String =
            Base64.encodeToString(data, Base64.URL_SAFE or Base64.NO_WRAP)

        private fun unb64(text: String): ByteArray? = try {
            Base64.decode(text, Base64.URL_SAFE or Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }

        /**
         * Wrap a channel/mentions context around message content. Content without
         * channel or mentions is returned unchanged for backward compatibility.
         */
        fun wrapMessageEnvelope(content: String, channel: String?, mentions: List<String>): String {
            if (channel.isNullOrBlank() && mentions.isEmpty()) return content
            val channelB64 = b64((channel ?: "").toByteArray(Charsets.UTF_8))
            val mentionsB64 = b64(mentions.joinToString("\n").toByteArray(Charsets.UTF_8))
            return "$MESSAGE_ENVELOPE_PREFIX$channelB64!$mentionsB64!$content"
        }

        fun parseMessageEnvelope(payload: String): MessageEnvelope? {
            if (!payload.startsWith(MESSAGE_ENVELOPE_PREFIX)) return null
            return try {
                val rest = payload.removePrefix(MESSAGE_ENVELOPE_PREFIX)
                val sep1 = rest.indexOf('!')
                if (sep1 <= 0) return null
                val sep2 = rest.indexOf('!', sep1 + 1)
                if (sep2 < 0) return null
                val channel = unb64(rest.substring(0, sep1))
                    ?.let { String(it, Charsets.UTF_8) }
                    ?.takeIf { it.isNotBlank() }
                val mentionsRaw = unb64(rest.substring(sep1 + 1, sep2))
                    ?.let { String(it, Charsets.UTF_8) }
                    ?: ""
                val mentions = if (mentionsRaw.isBlank()) emptyList()
                else mentionsRaw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                val content = rest.substring(sep2 + 1)
                MessageEnvelope(channel, mentions, content)
            } catch (_: Exception) {
                null
            }
        }

        fun createChannelMetaPayload(channel: String, keyCommitment: String): String {
            return "$CHANNEL_META_PREFIX${b64(channel.toByteArray(Charsets.UTF_8))}!$keyCommitment"
        }

        fun parseChannelMetaPayload(payload: String): Pair<String, String>? {
            if (!payload.startsWith(CHANNEL_META_PREFIX)) return null
            return try {
                val rest = payload.removePrefix(CHANNEL_META_PREFIX)
                val sep = rest.indexOf('!')
                if (sep <= 0) return null
                val channel = unb64(rest.substring(0, sep))?.let { String(it, Charsets.UTF_8) }
                    ?: return null
                val commitment = rest.substring(sep + 1)
                if (channel.isBlank()) null else Pair(channel, commitment)
            } catch (_: Exception) {
                null
            }
        }

        /**
         * Parse an encrypted channel wire payload into (channelTag, ciphertextBytes).
         * Returns null for ordinary (plaintext) messages.
         */
        fun parseEncryptedWirePayload(payload: String): Pair<String, ByteArray>? {
            if (!payload.startsWith(ENCRYPTED_WIRE_PREFIX)) return null
            return try {
                val rest = payload.removePrefix(ENCRYPTED_WIRE_PREFIX)
                val sep = rest.indexOf('!')
                if (sep <= 0 || sep >= rest.length - 1) return null
                val channelBytes = Base64.decode(
                    rest.substring(0, sep),
                    Base64.URL_SAFE or Base64.NO_WRAP
                )
                val data = Base64.decode(
                    rest.substring(sep + 1),
                    Base64.URL_SAFE or Base64.NO_WRAP
                )
                Pair(String(channelBytes, Charsets.UTF_8), data)
            } catch (_: Exception) {
                null
            }
        }
    }

    // Channel encryption and security
    private val channelKeys = mutableMapOf<String, SecretKeySpec>()
    private val channelKeyCommitments = mutableMapOf<String, String>()
    private val retentionEnabledChannels = mutableSetOf<String>()

    // MARK: - Channel Lifecycle

    fun joinChannel(channel: String, password: String? = null, myPeerID: String): Boolean {
        val channelTag = if (channel.startsWith("#")) channel else "#$channel"

        // Check if already joined
        if (state.getJoinedChannelsValue().contains(channelTag)) {
            if (state.getPasswordProtectedChannelsValue().contains(channelTag) && !channelKeys.containsKey(channelTag)) {
                // Need password verification
                if (password != null) {
                    return verifyChannelPassword(channelTag, password)
                } else {
                    state.setPasswordPromptChannel(channelTag)
                    state.setShowPasswordPrompt(true)
                    return false
                }
            }
            switchToChannel(channelTag)
            return true
        }

        // If password protected (or a password was supplied) and we don't have a key yet
        if (!channelKeys.containsKey(channelTag)) {
            val isProtected = state.getPasswordProtectedChannelsValue().contains(channelTag)
            if (password != null) {
                if (!verifyChannelPassword(channelTag, password)) {
                    return false
                }
            } else if (isProtected) {
                // Keys live only in RAM, so even the creator must re-enter the
                // password after an app restart before joining.
                state.setPasswordPromptChannel(channelTag)
                state.setShowPasswordPrompt(true)
                return false
            }
        }

        // Join the channel
        val updatedChannels = state.getJoinedChannelsValue().toMutableSet()
        updatedChannels.add(channelTag)
        state.setJoinedChannels(updatedChannels)

        // Set as creator if new channel
        if (!dataManager.channelCreators.containsKey(channelTag) && !state.getPasswordProtectedChannelsValue().contains(channelTag)) {
            dataManager.addChannelCreator(channelTag, myPeerID)
        }

        // Add ourselves as member
        dataManager.addChannelMember(channelTag, myPeerID)

        // Initialize channel messages if needed
        if (!state.getChannelMessagesValue().containsKey(channelTag)) {
            val updatedChannelMessages = state.getChannelMessagesValue().toMutableMap()
            updatedChannelMessages[channelTag] = emptyList()
            state.setChannelMessages(updatedChannelMessages)
        }

        DebugLogger.log(
            action = "GROUP_OPEN",
            srcName = null,
            srcId = myPeerID,
            destName = channelTag,
            destId = channelTag,
            protocol = "BLE_MESH",
            content = if (password != null) "[password-protected]" else "[open]"
        )
        switchToChannel(channelTag)
        saveChannelData()
        return true
    }

    fun leaveChannel(channel: String) {
        val updatedChannels = state.getJoinedChannelsValue().toMutableSet()
        updatedChannels.remove(channel)
        state.setJoinedChannels(updatedChannels)

        // Exit channel if currently in it
        if (state.getCurrentChannelValue() == channel) {
            state.setCurrentChannel(null)
        }

        // Cleanup
        messageManager.removeChannelMessages(channel)
        dataManager.removeChannelMembers(channel)
        channelKeys.remove(channel)
        dataManager.removeChannelCreator(channel)

        saveChannelData()
    }

    fun switchToChannel(channel: String?) {
        state.setCurrentChannel(channel)
        state.setSelectedPrivateChatPeer(null)

        // Clear unread count
        channel?.let { ch ->
            messageManager.clearChannelUnreadCount(ch)
        }
    }

    // MARK: - Channel Password and Encryption

    /**
     * Derive and remember the AES key for [channel] from [password].
     * The plaintext password itself is never kept in memory.
     */
    private fun verifyChannelPassword(channel: String, password: String): Boolean {
        if (password.isEmpty()) return false
        return try {
            val key = deriveChannelKey(password, channel)
            channelKeys[channel] = key
            channelKeyCommitments[channel] = sha256Hex(key.encoded)
            state.setPasswordProtectedChannels(
                state.getPasswordProtectedChannelsValue().toMutableSet().apply { add(channel) }
            )
            saveChannelData()
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to derive channel key for $channel: ${e.message}")
            false
        }
    }

    private fun sha256Hex(bytes: ByteArray): String = try {
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
    } catch (_: Exception) {
        ""
    }

    /** Mark a channel as password-protected (e.g. after receiving its metadata). */
    fun markChannelProtected(channel: String) {
        if (channel.isBlank()) return
        val current = state.getPasswordProtectedChannelsValue()
        if (!current.contains(channel)) {
            state.setPasswordProtectedChannels(current + channel)
            saveChannelData()
        }
    }

    /** SHA-256 commitment of the derived channel key, or null when no key is set. */
    fun getKeyCommitment(channel: String): String? {
        val key = channelKeys[channel] ?: return null
        return sha256Hex(key.encoded).takeIf { it.isNotEmpty() }
    }

    private fun deriveChannelKey(password: String, channelName: String): SecretKeySpec {
        // PBKDF2 key derivation (same as iOS version)
        val factory = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = javax.crypto.spec.PBEKeySpec(
            password.toCharArray(),
            channelName.toByteArray(Charsets.UTF_8),
            100000, // 100,000 iterations (same as iOS)
            256 // 256-bit key
        )
        val secretKey = factory.generateSecret(spec)
        return SecretKeySpec(secretKey.encoded, "AES")
    }

    fun decryptChannelMessage(encryptedContent: ByteArray, channel: String): String? {
        return decryptChannelMessage(encryptedContent, channel, null)
    }

    private fun decryptChannelMessage(encryptedContent: ByteArray, channel: String, testKey: SecretKeySpec?): String? {
        val key = testKey ?: channelKeys[channel] ?: return null

        try {
            if (encryptedContent.size < 16) return null // 12 bytes IV + minimum ciphertext

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val iv = encryptedContent.sliceArray(0..11)
            val ciphertext = encryptedContent.sliceArray(12 until encryptedContent.size)

            val gcmSpec = GCMParameterSpec(128, iv)
            cipher.init(Cipher.DECRYPT_MODE, key, gcmSpec)

            val decryptedData = cipher.doFinal(ciphertext)
            return String(decryptedData, Charsets.UTF_8)

        } catch (e: Exception) {
            return null
        }
    }

    /**
     * Encrypt [content] for a channel that already has a key.
     * Output format: 12-byte random IV + AES-GCM ciphertext/tag.
     */
    private fun encryptChannelBytes(content: String, key: SecretKeySpec): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(content.toByteArray(Charsets.UTF_8))
        val out = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, out, 0, iv.size)
        System.arraycopy(ciphertext, 0, out, iv.size, ciphertext.size)
        return out
    }

    /**
     * Build a self-describing encrypted payload safe to send over plaintext mesh
     * transport: `!ch1!<channelTagBase64>!<ciphertextBase64>`.
     * Returns null if the channel has no key or encryption fails.
     */
    fun createEncryptedWirePayload(content: String, channel: String): String? {
        val key = channelKeys[channel] ?: return null
        return try {
            val encrypted = encryptChannelBytes(content, key)
            val channelB64 = Base64.encodeToString(
                channel.toByteArray(Charsets.UTF_8),
                Base64.URL_SAFE or Base64.NO_WRAP
            )
            val dataB64 = Base64.encodeToString(
                encrypted,
                Base64.URL_SAFE or Base64.NO_WRAP
            )
            "$ENCRYPTED_WIRE_PREFIX$channelB64!$dataB64"
        } catch (e: Exception) {
            Log.w(TAG, "Failed to encrypt channel payload for $channel: ${e.message}")
            null
        }
    }

    /**
     * Decrypt an encrypted wire payload, returning (channelTag, plaintext) or null.
     */
    fun decryptEncryptedWirePayload(payload: String): Pair<String, String>? {
        val parsed = parseEncryptedWirePayload(payload) ?: return null
        val plain = decryptChannelMessage(parsed.second, parsed.first) ?: return null
        return Pair(parsed.first, plain)
    }

    fun sendEncryptedChannelMessage(
        content: String,
        mentions: List<String>,
        channel: String,
        senderNickname: String?,
        myPeerID: String,
        onEncryptedPayload: (ByteArray) -> Unit,
        onFallback: () -> Unit
    ) {
        val key = channelKeys[channel]
        if (key == null) {
            onFallback()
            return
        }
        try {
            onEncryptedPayload(encryptChannelBytes(content, key))
        } catch (e: Exception) {
            Log.w(TAG, "Channel encryption failed for $channel: ${e.message}")
            onFallback()
        }
    }

    // MARK: - Channel Management

    fun addChannelMessage(channel: String, message: HamtaMessage, senderPeerID: String?) {
        messageManager.addChannelMessage(channel, message)

        // Track as channel member
        senderPeerID?.let { peerID ->
            dataManager.addChannelMember(channel, peerID)
        }
    }

    fun removeChannelMember(channel: String, peerID: String) {
        dataManager.removeChannelMember(channel, peerID)
    }

    fun cleanupDisconnectedMembers(connectedPeers: List<String>, myPeerID: String) {
        dataManager.cleanupAllDisconnectedMembers(connectedPeers, myPeerID)
    }

    // MARK: - Channel Information

    fun isChannelPasswordProtected(channel: String): Boolean {
        return state.getPasswordProtectedChannelsValue().contains(channel)
    }

    fun hasChannelKey(channel: String): Boolean {
        return channelKeys.containsKey(channel)
    }

    /**
     * Plaintext channel passwords are no longer retained in memory; the derived
     * AES key is all that is needed. Kept for source compatibility.
     */
    fun getChannelPassword(channel: String): String? = null

    fun isChannelCreator(channel: String, peerID: String): Boolean {
        return dataManager.isChannelCreator(channel, peerID)
    }

    fun getJoinedChannelsList(): List<String> {
        return state.getJoinedChannelsValue().toList().sorted()
    }

    // MARK: - Data Persistence

    private fun saveChannelData() {
        dataManager.saveChannelData(state.getJoinedChannelsValue(), state.getPasswordProtectedChannelsValue())
    }

    fun loadChannelData(): Pair<Set<String>, Set<String>> {
        return dataManager.loadChannelData()
    }

    // MARK: - Password Management

    fun hidePasswordPrompt() {
        state.setShowPasswordPrompt(false)
        state.setPasswordPromptChannel(null)
    }

    fun setChannelPassword(channel: String, password: String): String? {
        val key = deriveChannelKey(password, channel)
        channelKeys[channel] = key
        val commitment = sha256Hex(key.encoded)
        channelKeyCommitments[channel] = commitment

        state.setPasswordProtectedChannels(
            state.getPasswordProtectedChannelsValue().toMutableSet().apply { add(channel) }
        )

        dataManager.saveChannelData(
            state.getJoinedChannelsValue(),
            state.getPasswordProtectedChannelsValue()
        )
        return commitment.takeIf { it.isNotEmpty() }
    }

    // MARK: - Emergency Clear

    fun clearAllChannels() {
        state.setJoinedChannels(emptySet())
        state.setCurrentChannel(null)
        state.setPasswordProtectedChannels(emptySet())
        state.setShowPasswordPrompt(false)
        state.setPasswordPromptChannel(null)

        channelKeys.clear()
        channelKeyCommitments.clear()
        retentionEnabledChannels.clear()
    }
}
