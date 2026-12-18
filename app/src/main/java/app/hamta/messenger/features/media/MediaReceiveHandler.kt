package app.hamta.messenger.features.media

import android.content.Context
import android.util.Log
import app.hamta.messenger.features.file.FileUtils
import app.hamta.messenger.model.DeliveryStatus
import app.hamta.messenger.model.HamtaFilePacket
import app.hamta.messenger.model.HamtaMessage
import java.util.Date
import java.util.UUID

/**
 * Shared receive-side media handler for P2P and Nostr transports.
 *
 * Decodes raw TLV bytes as a [HamtaFilePacket], saves the file to disk, and
 * returns a [HamtaMessage] ready to be inserted into the conversation.
 * Called by both the P2P and Nostr incoming message handlers.
 */
object MediaReceiveHandler {

    private const val TAG = "MediaReceiveHandler"

    /**
     * Decode [fileBytes] as TLV, save to device storage, and build a [HamtaMessage].
     *
     * @param context         App/activity context used for file operations.
     * @param fileBytes       Raw TLV-encoded bytes (output of [HamtaFilePacket.encode]).
     * @param senderKey       Conversation key for the sender: "p2p:<id>" or "nostr_<pubkey>".
     * @param senderNickname  Display name shown in the chat bubble.
     * @param timestamp       Timestamp to stamp the message with.
     * @param channelOrNull   Channel name for channel messages; null for private DMs.
     * @return A ready-to-insert [HamtaMessage], or null if decode/save fails.
     */
    fun handle(
        context: Context,
        fileBytes: ByteArray,
        senderKey: String,
        senderNickname: String,
        timestamp: Date = Date(),
        channelOrNull: String? = null
    ): HamtaMessage? {
        val file = HamtaFilePacket.decode(fileBytes)
        if (file == null) {
            Log.w(TAG, "Failed to decode HamtaFilePacket from $senderKey")
            return null
        }

        val savedPath = FileUtils.saveIncomingFile(context, file)
        val msgType = FileUtils.messageTypeForMime(file.mimeType)
        Log.d(TAG, "Saved incoming ${file.mimeType} (${file.fileSize} bytes) from $senderKey → $savedPath")

        return HamtaMessage(
            id = UUID.randomUUID().toString().uppercase(),
            sender = senderNickname,
            content = savedPath,
            type = msgType,
            timestamp = timestamp,
            isRelay = false,
            isPrivate = channelOrNull == null,
            senderPeerID = senderKey,
            channel = channelOrNull,
            deliveryStatus = DeliveryStatus.Delivered(to = "me", at = Date())
        )
    }
}
