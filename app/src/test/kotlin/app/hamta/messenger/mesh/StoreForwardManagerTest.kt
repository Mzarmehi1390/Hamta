package app.hamta.messenger.mesh

import app.hamta.messenger.protocol.HamtaPacket
import app.hamta.messenger.protocol.MessageType
import app.hamta.messenger.protocol.SpecialRecipients
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class StoreForwardManagerTest {

    private fun packetFor(recipientHex: String): HamtaPacket {
        val recipient = ByteArray(8)
        val clean = recipientHex.replace("\u0000", "")
        for (i in 0 until 8) {
            val start = i * 2
            if (start + 2 <= clean.length) {
                recipient[i] = clean.substring(start, start + 2).toInt(16).toByte()
            }
        }
        return HamtaPacket(
            version = 1u,
            type = MessageType.MESSAGE.value,
            senderID = ByteArray(8) { 0x11 },
            recipientID = recipient,
            timestamp = System.currentTimeMillis().toULong(),
            payload = "hello".toByteArray(),
            signature = null,
            ttl = 3u
        )
    }

    @Test
    fun cachedMessageStaysQueuedUntilDeliveryAck() {
        val manager = StoreForwardManager(null)
        val peerID = "1122334455667788"
        val sent = CountDownLatch(1)
        var favorite = true
        manager.delegate = object : StoreForwardManagerDelegate {
            override fun isFavorite(peerID: String): Boolean = favorite
            override fun isPeerOnline(peerID: String): Boolean = true
            override fun sendPacket(packet: HamtaPacket) {
                assertArrayEquals(packetFor(peerID).recipientID, packet.recipientID)
                sent.countDown()
            }
        }

        try {
            manager.cacheMessage(packetFor(peerID), "msg-1")
            assertEquals(1, manager.getCachedMessageCount(peerID))

            manager.sendCachedMessages(peerID)
            assertTrue("message should be sent on reconnect", sent.await(2, TimeUnit.SECONDS))
            // Still queued until an ACK arrives; no early removal or early "delivered" mark.
            assertEquals(1, manager.getCachedMessageCount(peerID))

            manager.markMessageAsDelivered("msg-1")
            assertEquals(0, manager.getCachedMessageCount(peerID))
        } finally {
            manager.shutdown()
        }
    }

    @Test
    fun broadcastAndHandshakePacketsAreNotQueued() {
        val manager = StoreForwardManager(null)
        manager.delegate = object : StoreForwardManagerDelegate {
            override fun isFavorite(peerID: String): Boolean = true
            override fun isPeerOnline(peerID: String): Boolean = false
            override fun sendPacket(packet: HamtaPacket) = Unit
        }
        try {
            val broadcast = packetFor("1122334455667788").copy(recipientID = SpecialRecipients.BROADCAST)
            manager.cacheMessage(broadcast, "broadcast-1")
            assertEquals(0, manager.getCachedMessageCount("1122334455667788"))

            val handshake = packetFor("1122334455667788").copy(type = MessageType.NOISE_HANDSHAKE.value)
            manager.cacheMessage(handshake, "handshake-1")
            assertEquals(0, manager.getCachedMessageCount("1122334455667788"))
        } finally {
            manager.shutdown()
        }
    }
}
