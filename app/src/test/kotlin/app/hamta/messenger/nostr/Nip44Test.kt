package app.hamta.messenger.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Standard NIP-44 v2 test vectors (nostr-protocol/nips) plus round-trip and tamper checks.
 */
class Nip44Test {

    private val sec1 = "0".repeat(63) + "1"
    private val sec2 = "0".repeat(63) + "2"
    private val pub1 = NostrCrypto.derivePublicKey(sec1)
    private val pub2 = NostrCrypto.derivePublicKey(sec2)
    private val expectedConversationKey =
        "c41c775356fd92eadc63ff5a0dc1da211b268cbea22316767095b2871ea1412d"
    private val nonce = "0".repeat(63) + "1"
    private val vectorPayload =
        "AgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABee0G5VSK0/9YypIObAtDKfYEAjD35uVkHyB0F4DwrcNaCXlCWZKaArsGrY6M9wnuTMxWfp1RTN9Xga8no+kF5Vsb"

    private fun hex(value: String): ByteArray =
        value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun toHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    @Test
    fun `conversation key matches NIP-44 vector in both directions`() {
        assertEquals(
            expectedConversationKey,
            toHex(NostrCrypto.deriveNip44ConversationKey(sec1, pub2))
        )
        assertEquals(
            expectedConversationKey,
            toHex(NostrCrypto.deriveNip44ConversationKey(sec2, pub1))
        )
    }

    @Test
    fun `decrypts the published NIP-44 vector`() {
        assertEquals("a", NostrCrypto.decryptNIP44(vectorPayload, pub1, sec2))
    }

    @Test
    fun `encrypts the published NIP-44 vector byte for byte`() {
        assertEquals(
            vectorPayload,
            NostrCrypto.encryptNIP44WithNonce("a", pub2, sec1, hex(nonce))
        )
    }

    @Test
    fun `standard encryption uses standard payload format and round trips`() {
        val plaintext = "سلام خانواده — حمدا 2.0.5"
        val encrypted = NostrCrypto.encryptNIP44(plaintext, pub2, sec1)
        assertFalse(encrypted.startsWith("v2:"))
        assertNotEquals(encrypted, NostrCrypto.encryptNIP44(plaintext, pub2, sec1))
        assertEquals(plaintext, NostrCrypto.decryptNIP44(encrypted, pub1, sec2))
    }

    @Test
    fun `long message uses extended padding and round trips`() {
        val plaintext = "a".repeat(70_000)
        val encrypted = NostrCrypto.encryptNIP44(plaintext, pub2, sec1)
        assertEquals(plaintext, NostrCrypto.decryptNIP44(encrypted, pub1, sec2))
    }

    @Test
    fun `NIP-17 private message round trips and authenticates sender`() {
        val sender = NostrIdentity.fromPrivateKey(sec1)
        val recipient = NostrIdentity.fromPrivateKey(sec2)
        val giftWraps = NostrProtocol.createPrivateMessage("hello private", recipient.publicKeyHex, sender)
        assertEquals(1, giftWraps.size)
        val giftWrap = giftWraps.first()
        assertEquals(NostrKind.GIFT_WRAP, giftWrap.kind)
        assertEquals(recipient.publicKeyHex, giftWrap.tags.first().last())
        // Outer wrap must be a fresh ephemeral identity, not the real sender.
        assertNotEquals(sender.publicKeyHex, giftWrap.pubkey)

        val result = NostrProtocol.decryptPrivateMessage(giftWrap, recipient)
        assertEquals("hello private", result?.first)
        assertEquals(sender.publicKeyHex, result?.second)
    }

    @Test
    fun `tampered payload and wrong key are rejected`() {
        val encrypted = NostrCrypto.encryptNIP44("secret", pub2, sec1)
        val tampered = encrypted.dropLast(1) + if (encrypted.last() == 'A') 'B' else 'A'
        assertThrows(Exception::class.java) {
            NostrCrypto.decryptNIP44(tampered, pub1, sec2)
        }
        // Same-side key (ECDH(sec1, pub1) instead of ECDH(sec2, pub1)) must not decrypt.
        assertThrows(Exception::class.java) {
            NostrCrypto.decryptNIP44(encrypted, pub1, sec1)
        }
    }
}
