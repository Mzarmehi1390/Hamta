package app.hamta.messenger.nostr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NostrEventSignatureTest {

    private val aliceKey = "01".repeat(32)
    private val bobKey = "02".repeat(32)

    private fun signedEvent(): NostrEvent {
        val identity = NostrIdentity.fromPrivateKey(aliceKey)
        val event = NostrEvent(
            pubkey = identity.publicKeyHex,
            createdAt = 1_700_000_000,
            kind = NostrKind.EPHEMERAL_EVENT,
            tags = listOf(listOf("g", "tjr5n")),
            content = "hello"
        )
        return identity.signEvent(event)
    }

    @Test
    fun `valid signed event verifies`() {
        val event = signedEvent()
        assertTrue(event.isValidSignature())
    }

    @Test
    fun `tampered content is rejected`() {
        val event = signedEvent()
        assertFalse(event.copy(content = "forged").isValidSignature())
    }

    @Test
    fun `tampered pubkey is rejected`() {
        val event = signedEvent()
        val bob = NostrIdentity.fromPrivateKey(bobKey)
        assertFalse(event.copy(pubkey = bob.publicKeyHex).isValidSignature())
    }

    @Test
    fun `missing signature is rejected`() {
        val event = signedEvent()
        assertFalse(event.copy(sig = null).isValidSignature())
    }
}
