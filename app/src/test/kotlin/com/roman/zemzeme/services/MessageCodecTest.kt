package com.roman.zemzeme.services

import com.roman.zemzeme.model.DeliveryStatus
import com.roman.zemzeme.model.ZemzemeMessage
import com.roman.zemzeme.model.ZemzemeMessageType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class MessageCodecTest {

    private val message = ZemzemeMessage(
        id = "MSG-1",
        sender = "ali",
        content = "سلام",
        type = ZemzemeMessageType.Message,
        timestamp = Date(1_700_000_000_000L),
        isRelay = true,
        originalSender = "reza",
        isPrivate = true,
        recipientNickname = "sara",
        senderPeerID = "peer-123",
        mentions = listOf("sara", "reza"),
        channel = "family",
        encryptedContent = byteArrayOf(1, 2, 3, 4),
        isEncrypted = true,
        deliveryStatus = DeliveryStatus.Delivered("sara", Date(1_700_000_001_000L)),
        powDifficulty = 12
    )

    @Test
    fun `roundtrips all message fields`() {
        val snapshot = MessageSnapshot(
            publicMessages = listOf(message.copy(isPrivate = false, deliveryStatus = null)),
            privateMessages = mapOf("peer-123" to listOf(message)),
            channelMessages = mapOf("family" to listOf(
                message.copy(deliveryStatus = DeliveryStatus.Read("sara", Date(1_700_000_002_000L)))
            ))
        )

        val decoded = MessageCodec.decode(MessageCodec.encode(snapshot))

        assertEquals(1, decoded.publicMessages.size)
        val pub = decoded.publicMessages.first()
        assertEquals("MSG-1", pub.id)
        assertEquals("سلام", pub.content)
        assertEquals(ZemzemeMessageType.Message, pub.type)
        assertEquals(message.timestamp, pub.timestamp)
        assertTrue(pub.isRelay)
        assertEquals("reza", pub.originalSender)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), pub.encryptedContent)
        assertEquals(12, pub.powDifficulty)

        val direct = decoded.privateMessages["peer-123"]?.first()
        assertEquals(DeliveryStatus.Delivered("sara", Date(1_700_000_001_000L)), direct?.deliveryStatus)
        assertEquals(listOf("sara", "reza"), direct?.mentions)

        val channel = decoded.channelMessages["family"]?.first()
        assertEquals(DeliveryStatus.Read("sara", Date(1_700_000_002_000L)), channel?.deliveryStatus)
    }

    @Test
    fun `roundtrips every delivery status variant`() {
        val statuses = listOf(
            DeliveryStatus.Sending,
            DeliveryStatus.Sent,
            DeliveryStatus.Delivered("a", Date(10L)),
            DeliveryStatus.Read("b", Date(20L)),
            DeliveryStatus.Failed("offline"),
            DeliveryStatus.PartiallyDelivered(1, 3)
        )
        statuses.forEach { status ->
            val snapshot = MessageSnapshot(privateMessages = mapOf("p" to listOf(message.copy(deliveryStatus = status))))
            val decoded = MessageCodec.decode(MessageCodec.encode(snapshot))
            assertEquals(status, decoded.privateMessages["p"]?.first()?.deliveryStatus)
        }
    }

    @Test
    fun `rejects unknown format version and corrupt JSON`() {
        assertEquals(MessageSnapshot(), MessageCodec.decode("{\"version\":99}"))
        assertEquals(MessageSnapshot(), MessageCodec.decode("not json"))
        assertEquals(MessageSnapshot(), MessageCodec.decode(""))
    }

    @Test
    fun `skips malformed entries but keeps valid ones`() {
        val valid = MessageCodec.encode(MessageSnapshot(publicMessages = listOf(message)))
        val corrupted = valid.replaceFirst("\"public\":[", "\"public\":[{\"broken\":true},")
        // Re-encode through a fake array is hard; instead verify missing required id is rejected
        val decoded = MessageCodec.decode("""{"version":1,"public":[{"content":"no id"}],"private":{},"channels":{}}""")
        assertTrue(decoded.publicMessages.isEmpty())
        assertEquals(1, MessageCodec.decode(corrupted).publicMessages.size)
    }
}
