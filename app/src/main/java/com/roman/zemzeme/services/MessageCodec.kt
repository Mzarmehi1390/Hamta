package com.roman.zemzeme.services

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.roman.zemzeme.model.DeliveryStatus
import com.roman.zemzeme.model.ZemzemeMessage
import com.roman.zemzeme.model.ZemzemeMessageType
import java.util.Base64
import java.util.Date

/**
 * Immutable snapshot of locally stored message history.
 */
data class MessageSnapshot(
    val publicMessages: List<ZemzemeMessage> = emptyList(),
    val privateMessages: Map<String, List<ZemzemeMessage>> = emptyMap(),
    val channelMessages: Map<String, List<ZemzemeMessage>> = emptyMap()
)

/**
 * JSON codec for [MessageSnapshot]. Kept free of Android framework APIs so it
 * can be used both by the on-device encrypted store and by JVM unit tests.
 */
object MessageCodec {

    private const val VERSION = 1
    private const val MAX_MESSAGES_PER_CONVERSATION = 500

    fun encode(snapshot: MessageSnapshot): String {
        val root = JsonObject()
        root.addProperty("version", VERSION)

        val publicArray = JsonArray()
        snapshot.publicMessages.takeLast(MAX_MESSAGES_PER_CONVERSATION)
            .forEach { publicArray.add(encodeMessage(it)) }
        root.add("public", publicArray)

        val privateObj = JsonObject()
        snapshot.privateMessages.forEach { (peer, messages) ->
            val arr = JsonArray()
            messages.takeLast(MAX_MESSAGES_PER_CONVERSATION).forEach { arr.add(encodeMessage(it)) }
            privateObj.add(peer, arr)
        }
        root.add("private", privateObj)

        val channelObj = JsonObject()
        snapshot.channelMessages.forEach { (channel, messages) ->
            val arr = JsonArray()
            messages.takeLast(MAX_MESSAGES_PER_CONVERSATION).forEach { arr.add(encodeMessage(it)) }
            channelObj.add(channel, arr)
        }
        root.add("channels", channelObj)

        return root.toString()
    }

    fun decode(json: String): MessageSnapshot {
        val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull()
            ?: return MessageSnapshot()
        if (root.optInt("version", 0) != VERSION) return MessageSnapshot()

        val publicMessages = decodeList(root.optJsonArray("public"))
        val privateMessages = decodeMap(root.optJsonObject("private"))
        val channelMessages = decodeMap(root.optJsonObject("channels"))
        return MessageSnapshot(publicMessages, privateMessages, channelMessages)
    }

    private fun decodeList(array: JsonArray?): List<ZemzemeMessage> {
        if (array == null) return emptyList()
        val out = ArrayList<ZemzemeMessage>(array.size())
        for (i in 0 until array.size()) {
            val obj = array.get(i)?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            runCatching { decodeMessage(obj) }.getOrNull()?.let { out.add(it) }
        }
        return out
    }

    private fun decodeMap(obj: JsonObject?): Map<String, List<ZemzemeMessage>> {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, List<ZemzemeMessage>>()
        for ((key, value) in obj.entrySet()) {
            val array = value?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
            out[key] = decodeList(array)
        }
        return out
    }

    private fun encodeMessage(message: ZemzemeMessage): JsonObject {
        val obj = JsonObject()
        obj.addProperty("id", message.id)
        obj.addProperty("sender", message.sender)
        obj.addProperty("content", message.content)
        obj.addProperty("type", message.type.name)
        obj.addProperty("timestamp", message.timestamp.time)
        obj.addProperty("isRelay", message.isRelay)
        obj.addProperty("isPrivate", message.isPrivate)
        obj.addProperty("isEncrypted", message.isEncrypted)
        message.originalSender?.let { obj.addProperty("originalSender", it) }
        message.recipientNickname?.let { obj.addProperty("recipientNickname", it) }
        message.senderPeerID?.let { obj.addProperty("senderPeerID", it) }
        message.channel?.let { obj.addProperty("channel", it) }
        message.powDifficulty?.let { obj.addProperty("powDifficulty", it) }
        message.mentions?.let { mentions ->
            val arr = JsonArray()
            mentions.forEach { arr.add(it) }
            obj.add("mentions", arr)
        }
        message.encryptedContent?.let { bytes ->
            obj.addProperty("encryptedContent", Base64.getEncoder().encodeToString(bytes))
        }
        message.deliveryStatus?.let { obj.add("deliveryStatus", encodeStatus(it)) }
        return obj
    }

    private fun decodeMessage(obj: JsonObject): ZemzemeMessage? {
        val id = obj.get("id")?.takeIf { it.isJsonPrimitive }?.asString ?: return null
        val sender = obj.get("sender")?.takeIf { it.isJsonPrimitive }?.asString ?: return null
        val content = obj.optString("content", "")
        val typeName = obj.optString("type", ZemzemeMessageType.Message.name)
        val type = runCatching { ZemzemeMessageType.valueOf(typeName) }
            .getOrDefault(ZemzemeMessageType.Message)
        val timestamp = obj.optLong("timestamp", 0L)
        val mentions = obj.get("mentions")?.takeIf { it.isJsonArray }?.asJsonArray?.let { arr ->
            List(arr.size()) { idx ->
                arr.get(idx)?.takeIf { it.isJsonPrimitive }?.asString
            }.filterNotNull()
        }
        val encryptedContent = obj.optString("encryptedContent", "")
            .takeIf { it.isNotEmpty() }
            ?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
        val deliveryStatus = obj.get("deliveryStatus")?.takeIf { it.isJsonObject }?.asJsonObject
            ?.let { decodeStatus(it) }

        return ZemzemeMessage(
            id = id,
            sender = sender,
            content = content,
            type = type,
            timestamp = Date(timestamp),
            isRelay = obj.optBoolean("isRelay", false),
            originalSender = obj.optStringOrNull("originalSender"),
            isPrivate = obj.optBoolean("isPrivate", false),
            recipientNickname = obj.optStringOrNull("recipientNickname"),
            senderPeerID = obj.optStringOrNull("senderPeerID"),
            mentions = mentions,
            channel = obj.optStringOrNull("channel"),
            encryptedContent = encryptedContent,
            isEncrypted = obj.optBoolean("isEncrypted", false),
            deliveryStatus = deliveryStatus,
            powDifficulty = if (obj.has("powDifficulty") && !obj.get("powDifficulty").isJsonNull) obj.get("powDifficulty").asInt else null
        )
    }

    private fun encodeStatus(status: DeliveryStatus): JsonObject {
        val obj = JsonObject()
        when (status) {
            is DeliveryStatus.Sending -> obj.addProperty("kind", "sending")
            is DeliveryStatus.Sent -> obj.addProperty("kind", "sent")
            is DeliveryStatus.Delivered -> {
                obj.addProperty("kind", "delivered")
                obj.addProperty("to", status.to)
                obj.addProperty("at", status.at.time)
            }
            is DeliveryStatus.Read -> {
                obj.addProperty("kind", "read")
                obj.addProperty("by", status.by)
                obj.addProperty("at", status.at.time)
            }
            is DeliveryStatus.Failed -> {
                obj.addProperty("kind", "failed")
                obj.addProperty("reason", status.reason)
            }
            is DeliveryStatus.PartiallyDelivered -> {
                obj.addProperty("kind", "partial")
                obj.addProperty("reached", status.reached)
                obj.addProperty("total", status.total)
            }
        }
        return obj
    }

    private fun decodeStatus(obj: JsonObject): DeliveryStatus? = when (obj.optString("kind")) {
        "sending" -> DeliveryStatus.Sending
        "sent" -> DeliveryStatus.Sent
        "delivered" -> DeliveryStatus.Delivered(
            obj.optString("to", ""),
            Date(obj.optLong("at", 0L))
        )
        "read" -> DeliveryStatus.Read(
            obj.optString("by", ""),
            Date(obj.optLong("at", 0L))
        )
        "failed" -> DeliveryStatus.Failed(obj.optString("reason", ""))
        "partial" -> DeliveryStatus.PartiallyDelivered(
            obj.optInt("reached", 0),
            obj.optInt("total", 0)
        )
        else -> null
    }

    private fun JsonObject.optStringOrNull(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString
}
