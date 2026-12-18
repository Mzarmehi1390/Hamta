package app.hamta.messenger.services

import app.hamta.messenger.noise.NoiseChannelEncryption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VerificationServiceValidationTest {

    private val keyHex = "a".repeat(64)
    private val sigHex = "b".repeat(128)

    private fun sampleQr(
        ts: Long = 1_000L,
        version: Int = 1,
        noise: String = keyHex,
        sign: String = keyHex,
        sig: String = sigHex,
        nonce: String = "YWJjZGVmZ2hpamts",
        nickname: String = "ali"
    ) = VerificationService.VerificationQR(
        v = version,
        noiseKeyHex = noise,
        signKeyHex = sign,
        npub = null,
        nickname = nickname,
        ts = ts,
        nonceB64 = nonce,
        sigHex = sig
    )

    @Test
    fun `accepts fresh well-formed payload`() {
        assertTrue(VerificationService.isValidQRFieldsAndTime(sampleQr(), nowSeconds = 1_050L, maxAgeSeconds = 300L))
    }

    @Test
    fun `rejects expired payload`() {
        assertFalse(VerificationService.isValidQRFieldsAndTime(sampleQr(ts = 100L), nowSeconds = 1_000L, maxAgeSeconds = 300L))
    }

    @Test
    fun `rejects timestamps far in the future`() {
        assertFalse(VerificationService.isValidQRFieldsAndTime(sampleQr(ts = 5_000L), nowSeconds = 1_000L, maxAgeSeconds = 300L))
    }

    @Test
    fun `rejects unknown protocol version`() {
        assertFalse(VerificationService.isValidQRFieldsAndTime(sampleQr(version = 2), nowSeconds = 1_050L, maxAgeSeconds = 300L))
    }

    @Test
    fun `rejects malformed noise or signing key`() {
        assertFalse(VerificationService.isValidQRFieldsAndTime(sampleQr(noise = "zz"), nowSeconds = 1_050L, maxAgeSeconds = 300L))
        assertFalse(VerificationService.isValidQRFieldsAndTime(sampleQr(sign = "abcd"), nowSeconds = 1_050L, maxAgeSeconds = 300L))
    }

    @Test
    fun `rejects malformed signature length`() {
        assertFalse(VerificationService.isValidQRFieldsAndTime(sampleQr(sig = "c".repeat(64)), nowSeconds = 1_050L, maxAgeSeconds = 300L))
    }

    @Test
    fun `rejects blank nonce`() {
        assertFalse(VerificationService.isValidQRFieldsAndTime(sampleQr(nonce = ""), nowSeconds = 1_050L, maxAgeSeconds = 300L))
    }
}

class NoiseChannelEncryptionTest {

    @Test
    fun `roundtrips a channel message`() {
        val encryption = NoiseChannelEncryption()
        encryption.setChannelPassword("hamta-family-secret", "family")
        val ciphertext = encryption.encryptChannelMessage("سلام خانواده", "family")
        assertEquals("سلام خانواده", encryption.decryptChannelMessage(ciphertext, "family"))
    }

    @Test
    fun `uses a fresh nonce for each message`() {
        val encryption = NoiseChannelEncryption()
        encryption.setChannelPassword("hamta-family-secret", "family")
        val first = encryption.encryptChannelMessage("same", "family")
        val second = encryption.encryptChannelMessage("same", "family")
        assertFalse(first.contentEquals(second))
    }

    @Test
    fun `rejects tampered ciphertext`() {
        val encryption = NoiseChannelEncryption()
        encryption.setChannelPassword("hamta-family-secret", "family")
        val ciphertext = encryption.encryptChannelMessage("secret", "family")
        ciphertext[ciphertext.lastIndex] = (ciphertext.last().toInt() xor 0x01).toByte()
        assertThrows(Exception::class.java) {
            encryption.decryptChannelMessage(ciphertext, "family")
        }
    }

    @Test
    fun `wrong password cannot decrypt`() {
        val sender = NoiseChannelEncryption()
        sender.setChannelPassword("correct-password", "family")
        val ciphertext = sender.encryptChannelMessage("private", "family")

        val receiver = NoiseChannelEncryption()
        receiver.setChannelPassword("wrong-password", "family")
        assertThrows(Exception::class.java) {
            receiver.decryptChannelMessage(ciphertext, "family")
        }
    }

    @Test
    fun `key commitment is stable and key-bound`() {
        val a = NoiseChannelEncryption().apply { setChannelPassword("shared-password", "family") }
        val b = NoiseChannelEncryption().apply { setChannelPassword("shared-password", "family") }
        val c = NoiseChannelEncryption().apply { setChannelPassword("other-password", "family") }

        val commitment = a.calculateKeyCommitment("family")
        assertEquals(commitment, b.calculateKeyCommitment("family"))
        assertTrue(a.verifyKeyCommitment("family", commitment!!))
        assertNotEquals(commitment, c.calculateKeyCommitment("family"))
        assertFalse(a.verifyKeyCommitment("family", c.calculateKeyCommitment("family")!!))
    }

    @Test
    fun `removing password clears channel key`() {
        val encryption = NoiseChannelEncryption()
        encryption.setChannelPassword("pw", "family")
        assertTrue(encryption.hasChannelKey("family"))
        encryption.removeChannelPassword("family")
        assertFalse(encryption.hasChannelKey("family"))
        assertThrows(Exception::class.java) {
            encryption.encryptChannelMessage("hello", "family")
        }
    }
}
