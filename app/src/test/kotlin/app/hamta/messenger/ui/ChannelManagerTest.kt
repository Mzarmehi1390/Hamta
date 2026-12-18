package app.hamta.messenger.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChannelManagerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun newManager(): Pair<ChannelManager, ChatState> {
        val scope = TestScope(UnconfinedTestDispatcher())
        val state = ChatState(scope = scope)
        val manager = ChannelManager(
            state = state,
            messageManager = MessageManager(state = state),
            dataManager = DataManager(context = context),
            coroutineScope = scope
        )
        return Pair(manager, state)
    }

    @Test
    fun `message envelope round trips channel and mentions`() {
        val wrapped = ChannelManager.wrapMessageEnvelope(
            content = "hello world",
            channel = "#general",
            mentions = listOf("alice", "bob")
        )
        assertTrue(wrapped.startsWith(ChannelManager.MESSAGE_ENVELOPE_PREFIX))

        val parsed = ChannelManager.parseMessageEnvelope(wrapped)
        assertNotNull(parsed)
        assertEquals("#general", parsed!!.channel)
        assertEquals(listOf("alice", "bob"), parsed.mentions)
        assertEquals("hello world", parsed.content)
    }

    @Test
    fun `message without channel or mentions is unchanged`() {
        assertEquals("plain", ChannelManager.wrapMessageEnvelope("plain", null, emptyList()))
        assertNull(ChannelManager.parseMessageEnvelope("plain"))
    }

    @Test
    fun `channel meta payload round trips`() {
        val payload = ChannelManager.createChannelMetaPayload("#secret", "abc123")
        val parsed = ChannelManager.parseChannelMetaPayload(payload)
        assertEquals(Pair("#secret", "abc123"), parsed)
        assertNull(ChannelManager.parseChannelMetaPayload("not-meta"))
    }

    @Test
    fun `encrypted wire payload decrypts with same key and fails with another`() {
        val (manager, _) = newManager()
        val commitment = manager.setChannelPassword("#secret", "hunter2")
        assertNotNull(commitment)

        val wire = manager.createEncryptedWirePayload("top secret", "#secret")
        assertNotNull(wire)
        assertTrue(wire!!.startsWith(ChannelManager.ENCRYPTED_WIRE_PREFIX))
        assertFalse(wire.contains("top secret"))

        val decrypted = manager.decryptEncryptedWirePayload(wire)
        assertEquals(Pair("#secret", "top secret"), decrypted)

        val (other, _) = newManager()
        assertNull(other.decryptEncryptedWirePayload(wire))
    }

    @Test
    fun `same password derives same channel key across managers`() {
        val (first, _) = newManager()
        val (second, _) = newManager()

        val commitment = first.setChannelPassword("#room", "pass1234")
        second.joinChannel("#room", "pass1234", "peer2")

        assertEquals(commitment, second.getKeyCommitment("#room"))
    }

    @Test
    fun `protected channel asks for password when none supplied`() {
        val (manager, state) = newManager()
        manager.markChannelProtected("#private")

        val joined = manager.joinChannel("#private", null, "peer1")
        assertFalse(joined)
        assertTrue(state.getShowPasswordPromptValue())
    }
}
