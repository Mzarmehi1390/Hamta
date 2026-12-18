package app.hamta.messenger.services

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted on-device message archive.
 *
 * The JSON snapshot produced by [MessageCodec] is encrypted with AES-256-GCM
 * using a key that never leaves the Android Keystore, then written atomically
 * to a private app file. Writes happen on a dedicated background thread and
 * coalesce bursts so message handling never blocks on disk I/O.
 */
class SecureMessageStore(private val context: Context) {

    companion object {
        private const val TAG = "SecureMessageStore"
        private const val FILE_NAME = "hamta_messages.enc"
        private const val KEY_ALIAS = "hamta_local_message_store_v1"
        private const val GCM_TAG_BITS = 128
    }

    private val file = File(context.filesDir, FILE_NAME)
    private val tempFile = File(context.filesDir, "$FILE_NAME.tmp")
    private val fileLock = Any()

    private val queueLock = Any()
    private var workerRunning = false
    private var pendingSnapshot: Pair<Long, MessageSnapshot>? = null

    @Volatile
    private var generation: Long = 0L

    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "hamta-message-store").apply { isDaemon = true }
    }

    fun load(): MessageSnapshot {
        synchronized(fileLock) {
            if (!file.exists() || file.length() == 0L) return MessageSnapshot()
            return try {
                val raw = file.readBytes()
                if (raw.size < 2) return MessageSnapshot()
                val ivLength = raw[0].toInt() and 0xFF
                if (ivLength <= 0 || raw.size < 1 + ivLength + 16) return MessageSnapshot()
                val iv = raw.copyOfRange(1, 1 + ivLength)
                val ciphertext = raw.copyOfRange(1 + ivLength, raw.size)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
                val plain = cipher.doFinal(ciphertext)
                MessageCodec.decode(String(plain, Charsets.UTF_8))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read encrypted message store: ${e.message}")
                quarantineCorruptFile()
                MessageSnapshot()
            }
        }
    }

    fun saveAsync(snapshot: MessageSnapshot) {
        synchronized(queueLock) {
            pendingSnapshot = generation to snapshot
            if (workerRunning) return
            workerRunning = true
        }
        executor.execute {
            while (true) {
                val next = synchronized(queueLock) {
                    val snapshotToWrite = pendingSnapshot
                    pendingSnapshot = null
                    if (snapshotToWrite == null) workerRunning = false
                    snapshotToWrite
                } ?: break
                try {
                    writeEncrypted(next.first, next.second)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to persist message store: ${e.message}")
                }
            }
        }
    }

    fun clear() {
        synchronized(queueLock) { pendingSnapshot = null }
        synchronized(fileLock) {
            // Bump the generation under the file lock so an in-flight writer cannot
            // resurrect messages that were cleared (panic mode / account reset).
            generation += 1
            runCatching { file.delete() }
            runCatching { tempFile.delete() }
        }
    }

    private fun writeEncrypted(expectedGeneration: Long, snapshot: MessageSnapshot) {
        synchronized(fileLock) {
            if (expectedGeneration != generation) return
            val plain = MessageCodec.encode(snapshot).toByteArray(Charsets.UTF_8)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plain)
            val out = ByteArray(1 + iv.size + ciphertext.size)
            out[0] = iv.size.toByte()
            System.arraycopy(iv, 0, out, 1, iv.size)
            System.arraycopy(ciphertext, 0, out, 1 + iv.size, ciphertext.size)

            tempFile.outputStream().use { output ->
                output.write(out)
                output.flush()
                output.fd.sync()
            }
            if (file.exists() && !file.delete()) {
                // Fall through to rename; renameTo below replaces atomically on Android.
            }
            if (!tempFile.renameTo(file)) {
                tempFile.delete()
                throw IOException("Unable to commit encrypted message store")
            }
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun quarantineCorruptFile() {
        try {
            val quarantined = File(context.filesDir, "$FILE_NAME.corrupt")
            if (quarantined.exists()) quarantined.delete()
            file.renameTo(quarantined)
        } catch (_: Exception) {
        }
    }
}
