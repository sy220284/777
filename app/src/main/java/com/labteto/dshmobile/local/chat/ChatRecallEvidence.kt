package com.labteto.dshmobile.local.chat

import com.labteto.dshmobile.local.session.LocalSessionEventLog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** A read-only trace of recalled facts sent in a confirmed assistant turn. */
internal data class ChatRecallEvidence(
    val kind: String,
    val content: String,
    val sourceSessionId: String = "",
    val sourceMessageId: String = "",
)

/** Read only the latest evidence for the exact assistant message. No parallel fact store. */
internal fun readChatRecallEvidence(log: LocalSessionEventLog, assistantMessageId: String): List<ChatRecallEvidence> {
    if (assistantMessageId.isBlank()) return emptyList()
    val latest = log.latestMatching(setOf("chat/recall-used")) { data ->
        data["assistant_message_id"]?.jsonPrimitive?.contentOrNull == assistantMessageId
    } ?: return emptyList()
    val items = latest.data["references"] as? JsonArray ?: return emptyList()
    return items.mapNotNull { element ->
        val data = element as? JsonObject ?: return@mapNotNull null
        val content = data["content"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val kind = data["kind"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (content.isBlank() || kind !in setOf("fact", "diary")) return@mapNotNull null
        ChatRecallEvidence(
            kind = kind, content = content,
            sourceSessionId = data["source_session_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            sourceMessageId = data["source_message_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }.distinct()
}
