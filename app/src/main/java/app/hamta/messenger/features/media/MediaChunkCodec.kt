package app.hamta.messenger.features.media

import android.util.Base64
import android.util.Log
import app.hamta.messenger.p2p.P2PChunkAssembler
import java.security.MessageDigest

/**
 * Wire encoding for media sent to geohash topics (P2P GossipSub + Nostr).
 *
 * Small payloads keep the original single-message format:
 *   `bitchat1:<base64url(tlv)>`
 *
 * Larger payloads (almost every photo) are split so each message stays well
 * below typical relay limits (64 KiB) and is less likely to be dropped:
 *   `bitchat1c:<chunkId>:<index>:<total>:<base64url(chunk)>`
 *
 * Both transports share one assembler, so chunks arriving over P2P and Nostr
 * are merged into a single file instead of producing duplicate messages.
 */
object MediaChunkCodec {

    private const val TAG = "MediaChunkCodec"

    const val SINGLE_PREFIX = "bitchat1:"
    const val CHUNK_PREFIX = "bitchat1c:"

    /** Raw bytes per chunk — base64 + envelope stays under ~12 KiB. */
    private const val CHUNK_SIZE = 8 * 1024

    /** Payloads up to this size are sent as one legacy message. */
    private const val MAX_SINGLE_SIZE = 12 * 1024

    sealed class DecodeResult {
        data class Complete(val bytes: ByteArray) : DecodeResult()
        object Pending : DecodeResult()
        object Invalid : DecodeResult()
    }

    private val assembler = P2PChunkAssembler()

    fun encode(bytes: ByteArray): List<String> {
        if (bytes.size <= MAX_SINGLE_SIZE) {
            return listOf(SINGLE_PREFIX + encodeBase64Url(bytes))
        }
        val chunkId = shortHash(bytes)
        val total = (bytes.size + CHUNK_SIZE - 1) / CHUNK_SIZE
        return (0 until total).map { index ->
            val start = index * CHUNK_SIZE
            val end = minOf(start + CHUNK_SIZE, bytes.size)
            val chunk = bytes.copyOfRange(start, end)
            "$CHUNK_PREFIX$chunkId:$index:$total:${encodeBase64Url(chunk)}"
        }
    }

    fun decodeOrReassemble(content: String): DecodeResult {
        if (content.startsWith(CHUNK_PREFIX)) {
            val parts = content.removePrefix(CHUNK_PREFIX).split(':', limit = 4)
            if (parts.size != 4) return DecodeResult.Invalid
            val chunkId = parts[0]
            val index = parts[1].toIntOrNull() ?: return DecodeResult.Invalid
            val total = parts[2].toIntOrNull() ?: return DecodeResult.Invalid
            if (chunkId.isBlank() || total <= 0 || index < 0 || index >= total) {
                return DecodeResult.Invalid
            }
            val chunk = decodeBase64Url(parts[3]) ?: return DecodeResult.Invalid
            val assembled = assembler.addChunk(
                chunkId = chunkId,
                chunkIndex = index,
                totalChunks = total,
                contentType = "application/octet-stream",
                fileName = "media",
                chunkData = chunk
            ) ?: return DecodeResult.Pending
            Log.d(TAG, "Reassembled media ${assembled.bytes.size} bytes from $total chunk(s)")
            return DecodeResult.Complete(assembled.bytes)
        }
        if (content.startsWith(SINGLE_PREFIX)) {
            val bytes = decodeBase64Url(content.removePrefix(SINGLE_PREFIX))
                ?: return DecodeResult.Invalid
            return DecodeResult.Complete(bytes)
        }
        return DecodeResult.Invalid
    }

    private fun encodeBase64Url(data: ByteArray): String =
        Base64.encodeToString(data, Base64.URL_SAFE or Base64.NO_WRAP)

    private fun decodeBase64Url(input: String): ByteArray? = try {
        val padded = input.replace("-", "+").replace("_", "/")
            .let { it + "=".repeat((4 - it.length % 4) % 4) }
        Base64.decode(padded, Base64.DEFAULT)
    } catch (_: Exception) {
        null
    }

    private fun shortHash(bytes: ByteArray): String = try {
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .take(6)
            .joinToString("") { "%02x".format(it) }
    } catch (_: Exception) {
        System.currentTimeMillis().toString(16)
    }
}
