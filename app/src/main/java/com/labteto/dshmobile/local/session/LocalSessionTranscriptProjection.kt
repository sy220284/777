package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.local.model.LOCAL_MODEL_TOOL_CALLS_EVENT_KEY
import com.labteto.dshmobile.local.tools.optionalString
import com.labteto.dshmobile.observability.AppLog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.intOrNull

/** The durable Session event discriminators are shared facts: Agent writes queue
 * payloads, while Session owns their exact wire identity for replay and paging.
 */
internal const val LOCAL_AGENT_INBOX_EVENT_TYPE = "agent/inbox/spliced"
internal const val LOCAL_QUEUED_USER_TIMELINE_ACTION = "queued-user-timeline"

/** Full timeline replacements. Per-message deltas must be decoded and applied before this check. */
internal fun LocalSessionEventLog.Event.isActiveTranscriptBoundary(): Boolean =
    type == "chat/active-transcript" || type == "work/active-transcript" ||
        (type == LOCAL_AGENT_INBOX_EVENT_TYPE && "transcript_delta" !in data &&
            (data["action"] as? JsonPrimitive)?.contentOrNull == LOCAL_QUEUED_USER_TIMELINE_ACTION)

/** Shared durable event contract for visible Chat checkpoints (never model history). */
internal const val CHAT_STREAM_CHECKPOINT_EVENT = "chat/stream-checkpoint"

/** Stable reasoning row identity tied to its visible Chat assistant answer. */
internal fun chatReasoningTranscriptId(assistantId: String): String = "reasoning:$assistantId"

internal data class LocalSessionTranscriptProjection(
    val messages: List<LocalHarnessMessage>,
    val projectedThroughSequence: Long,
    val index: LocalTranscriptRuntimeIndex? = null,
)

internal fun transcriptProjectionReplayCursor(
    snapshot: LocalHarnessSession,
    persistedSnapshotExists: Boolean,
    legacyBaselineSequence: Long?,
): Long = snapshot.transcriptProjectedThroughSequence
    ?: when {
        !persistedSnapshotExists -> -1L
        legacyBaselineSequence != null -> legacyBaselineSequence
        else -> error("旧会话缺少对话投影迁移基线")
    }

internal fun encodeTranscriptMessages(messages: List<LocalHarnessMessage>): JsonArray =
    JsonArray(messages.map(::encodeTranscriptMessage))

private fun encodeTranscriptMessage(message: LocalHarnessMessage): JsonObject =
    JsonObject(
        buildMap {
            put("id", JsonPrimitive(message.id))
            put("role", JsonPrimitive(message.role))
            put("content", JsonPrimitive(message.content))
            if (message.blocks.isNotEmpty()) put("blocks", encodeTranscriptBlocks(message.blocks))
            put("created_at", JsonPrimitive(message.createdAt))
            message.toolName?.let { put("tool_name", JsonPrimitive(it)) }
            message.toolIsError?.let { put("tool_is_error", JsonPrimitive(it)) }
            message.toolErrorCode?.let { put("tool_error_code", JsonPrimitive(it)) }
            message.toolExecutionId?.let { put("tool_execution_id", JsonPrimitive(it)) }
            message.toolCallId?.let { put("tool_call_id", JsonPrimitive(it)) }
            message.toolDeclaredAt?.let { put("tool_declared_at", JsonPrimitive(it)) }
            message.toolDeclaredSequence?.let { put("tool_declared_sequence", JsonPrimitive(it)) }
            message.speakerId?.let { put("speaker_id", JsonPrimitive(it)) }
            message.speakerName?.let { put("speaker_name", JsonPrimitive(it)) }
            if (message.proactive) put("proactive", JsonPrimitive(true))
        },
    )

private fun encodeTranscriptBlocks(blocks: List<LocalMessageBlock>): JsonArray =
    JsonArray(blocks.map { block ->
        when (block) {
            is LocalMessageBlock.Text -> JsonObject(buildMap {
                put("kind", JsonPrimitive("text"))
                put("text", JsonPrimitive(block.text))
            })
            is LocalMessageBlock.Image -> JsonObject(buildMap {
                put("kind", JsonPrimitive("image"))
                put("path", JsonPrimitive(block.relativePath))
                put("media_type", JsonPrimitive(block.mediaType))
                put("name", JsonPrimitive(block.name))
                put("bytes", JsonPrimitive(block.bytes))
                block.attachmentId?.let { put("attachment_id", JsonPrimitive(it)) }
                block.width?.let { put("width", JsonPrimitive(it)) }
                block.height?.let { put("height", JsonPrimitive(it)) }
                put("source", JsonPrimitive(block.source.name.lowercase()))
            })
            is LocalMessageBlock.File -> JsonObject(buildMap {
                put("kind", JsonPrimitive("file"))
                put("path", JsonPrimitive(block.relativePath))
                put("media_type", JsonPrimitive(block.mediaType))
                put("name", JsonPrimitive(block.name))
                put("bytes", JsonPrimitive(block.bytes))
                block.attachmentId?.let { put("attachment_id", JsonPrimitive(it)) }
                if (block.pdfPages.isNotEmpty()) put("pdf_pages", JsonArray(block.pdfPages.map { JsonPrimitive(it) }))
                put("source", JsonPrimitive(block.source.name.lowercase()))
            })
            is LocalMessageBlock.Unknown -> block.payload
        }
    })

private fun decodeTranscriptBlocks(value: JsonArray?): List<LocalMessageBlock>? {
    if (value == null) return emptyList()
    val blocks = mutableListOf<LocalMessageBlock>()
    for (element in value) {
        val item = element as? JsonObject ?: return null
        val kind = (item["kind"] as? JsonPrimitive)?.contentOrNull ?: return null
        fun string(key: String): String? =
            (item[key] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.contentOrNull
        fun long(key: String): Long? = (item[key] as? JsonPrimitive)?.longOrNull
        val source = string("source")
            ?.let { name ->
                runCatching { LocalMessageMediaSource.valueOf(name.uppercase()) }
                    .onFailure { error ->
                        AppLog.warn("TranscriptRestore",
                            "failure=true operation=decode_media_source cause_type=${error.javaClass.simpleName}")
                    }.getOrNull()
            }
            ?: LocalMessageMediaSource.USER
        when (kind) {
            "text" -> blocks += LocalMessageBlock.Text(string("text") ?: return null)
            "image" -> blocks += LocalMessageBlock.Image(
                relativePath = string("path") ?: return null,
                mediaType = string("media_type") ?: return null,
                name = string("name") ?: return null,
                bytes = long("bytes") ?: return null,
                attachmentId = string("attachment_id"),
                width = long("width")?.toInt(),
                height = long("height")?.toInt(),
                source = source,
            )
            "file" -> blocks += LocalMessageBlock.File(
                relativePath = string("path") ?: return null,
                mediaType = string("media_type") ?: return null,
                name = string("name") ?: return null,
                bytes = long("bytes") ?: return null,
                attachmentId = string("attachment_id"),
                source = source,
                pdfPages = (item["pdf_pages"] as? JsonArray)?.map {
                    (it as? JsonPrimitive)?.intOrNull ?: return null
                }.orEmpty(),
            )
            else -> blocks += LocalMessageBlock.Unknown(
                kind = kind,
                payload = item,
            )
        }
    }
    return blocks
}


/** Compact, durable replacement/removal of one unconsumed user message. */
internal data class LocalQueuedUserTranscriptDelta(
    val messageId: String,
    val replacement: LocalHarnessMessage?,
)

internal fun encodeQueuedUserTranscriptDelta(
    messageId: String, replacement: LocalHarnessMessage?,
): JsonObject {
    require(messageId.isNotBlank() && (replacement == null ||
        (replacement.id == messageId && replacement.role == "user")))
    return JsonObject(buildMap {
        put("message_id", JsonPrimitive(messageId))
        put("operation", JsonPrimitive(if (replacement == null) "remove" else "edit"))
        replacement?.let { put("message", encodeTranscriptMessages(listOf(it)).single()) }
    })
}

/** Invalid persisted deltas fail closed rather than silently replaying a stale user turn. */
internal fun decodeQueuedUserTranscriptDelta(event: LocalSessionEventLog.Event): LocalQueuedUserTranscriptDelta? {
    // Only the owning queued-user timeline action can mutate a committed transcript.
    // Arbitrary tool payloads must never be interpreted as Session control events.
    if (event.type != LOCAL_AGENT_INBOX_EVENT_TYPE ||
        (event.data["action"] as? JsonPrimitive)?.contentOrNull != LOCAL_QUEUED_USER_TIMELINE_ACTION) {
        return null
    }
    val encoded = event.data["transcript_delta"] ?: return null
    val delta = encoded as? JsonObject ?: error("持久消息变更结构损坏")
    val messageId = (delta["message_id"] as? JsonPrimitive)?.contentOrNull
        ?.takeIf(String::isNotBlank) ?: error("持久消息变更缺少消息编号")
    val replacement = when ((delta["operation"] as? JsonPrimitive)?.contentOrNull) {
        "remove" -> {
            check("message" !in delta) { "删除事件含有意外消息正文" }
            null
        }
        "edit" -> {
            val message = delta["message"] as? JsonObject
                ?: error("编辑事件缺少完整消息内容")
            val decoded = decodeTranscriptMessages(
                JsonObject(mapOf("transcript" to JsonArray(listOf(message)))),
            )?.singleOrNull() ?: error("编辑事件包含无法解析的消息")
            check(decoded.id == messageId && decoded.role == "user") {
                "编辑事件与原用户消息身份不一致"
            }
            decoded
        }
        else -> error("未知持久消息变更动作")
    }
    return LocalQueuedUserTranscriptDelta(messageId, replacement)
}

internal fun assistantModelMessageFromEvent(data: JsonObject): JsonObject =
    (data["message"] as? JsonObject) ?: JsonObject(
        data - "transcript" - "replaces" - LOCAL_MODEL_TOOL_CALLS_EVENT_KEY,
    )

internal fun projectSessionTranscriptTail(
    snapshotMessages: List<LocalHarnessMessage>,
    events: List<LocalSessionEventLog.Event>,
    sequenceExclusive: Long,
    maxMessages: Int? = null,
): LocalSessionTranscriptProjection = projectOrderedSessionTranscriptTail(
    snapshotMessages, events.asSequence().filter { it.sequence > sequenceExclusive }.sortedBy { it.sequence },
    sequenceExclusive, maxMessages, strict = false,
)

/** Maintain the same identity set across every page, including full timeline rewrites. */
internal fun projectOrderedSessionTranscriptTail(
    snapshotMessages: List<LocalHarnessMessage>,
    events: Sequence<LocalSessionEventLog.Event>,
    sequenceExclusive: Long,
    maxMessages: Int? = null,
    strict: Boolean = true,
    baseIndex: LocalTranscriptRuntimeIndex? = null,
): LocalSessionTranscriptProjection {
    var index = baseIndex
    val messages = snapshotMessages
        .let { source -> maxMessages?.let(source::takeLast) ?: source }
        .toMutableList()
    val knownIds = messages.mapTo(linkedSetOf(), LocalHarnessMessage::id)
    var projectedThrough = sequenceExclusive
    var undecodableTranscript = false

    events.forEach { event ->
        // An unreadable transcript cannot be marked as durably projected.
        if (undecodableTranscript) return@forEach
        val delta = decodeQueuedUserTranscriptDelta(event)
        if (delta != null) {
            if (index != null) index = queuedTranscriptIndex(event)
            // The durable Event contains a single change, not a duplicate of the whole
            // conversation. Historical rows stay in their original order.
            val position = messages.indexOfFirst { it.id == delta.messageId }
            if (position >= 0) {
                if (delta.replacement == null) {
                    messages.removeAt(position)
                    knownIds.remove(delta.messageId)
                } else {
                    messages[position] = delta.replacement
                }
            }
            projectedThrough = maxOf(projectedThrough, event.sequence)
            return@forEach
        }
        val boundary = event.isActiveTranscriptBoundary()
        if (strict && ("transcript" in event.data || boundary)) {
            check(event.data["transcript"] is JsonArray) { "对话记录格式无效，已停止恢复并保留原记录" }
        }
        val decoded = decodeTranscriptMessages(event.data)
        if (decoded == null) {
            check(!strict) { "对话记录无法读取，已停止恢复并保留原记录" }
            AppLog.warn("TranscriptRestore",
                "failure=true operation=replay_transcript_event event_type=${event.type.take(64)} " +
                    "event_seq=${event.sequence} cause_type=InvalidTranscript")
            undecodableTranscript = true
            return@forEach
        }
        // The index consumes the full decoded change, before trimming the visible runtime window.
        index = index?.let { projectDecodedTranscriptIndex(it, event, decoded) }
        if (boundary) {
            messages.clear()
            messages += maxMessages?.let(decoded::takeLast) ?: decoded
            knownIds.clear()
            decoded.mapTo(knownIds, LocalHarnessMessage::id)
            projectedThrough = event.sequence
            return@forEach
        }
        if (event.type == "assistant/message") {
            val replacedId = (event.data["replaces"] as? JsonPrimitive)?.contentOrNull
            if (replacedId != null) {
                val replacedThinkingId = chatReasoningTranscriptId(replacedId)
                messages.removeAll { it.id == replacedId || it.id == replacedThinkingId }
                knownIds.remove(replacedId)
                knownIds.remove(replacedThinkingId)
            }
        }
        decoded.forEach { message ->
            if (knownIds.add(message.id)) messages += message
        }
        maxMessages?.let { limit ->
            while (messages.size > limit) {
                knownIds.remove(messages.removeAt(0).id)
            }
        }
        projectedThrough = maxOf(projectedThrough, event.sequence)
    }

    return LocalSessionTranscriptProjection(
        messages = messages,
        projectedThroughSequence = projectedThrough,
        index = index,
    )
}

internal fun decodeTranscriptMessages(data: JsonObject): List<LocalHarnessMessage>? {
    val encoded = data["transcript"] as? JsonArray ?: return emptyList()
    val decoded = mutableListOf<LocalHarnessMessage>()
    for (element in encoded) {
        val item = element as? JsonObject ?: return null
        val idValue = item["id"] as? JsonPrimitive ?: return null
        val roleValue = item["role"] as? JsonPrimitive ?: return null
        val contentValue = item["content"] as? JsonPrimitive ?: return null
        val createdAtValue = item["created_at"] as? JsonPrimitive ?: return null
        if (!idValue.isString || !roleValue.isString || !contentValue.isString) return null

        val id = idValue.contentOrNull?.takeIf(String::isNotBlank) ?: return null
        val role = roleValue.contentOrNull?.takeIf {
            it in setOf("user", "reasoning", "assistant", "progress", "tool", "system")
        } ?: return null
        val content = contentValue.contentOrNull ?: return null
        val blocks = decodeTranscriptBlocks(item["blocks"] as? JsonArray) ?: return null
        val createdAt = createdAtValue.longOrNull ?: return null
        fun optionalString(key: String): String? {
            val value = item[key] ?: return null
            if (value !is JsonPrimitive || !value.isString) return null
            return value.contentOrNull
        }
        val toolName = optionalString("tool_name")
        val speakerId = optionalString("speaker_id")
        val speakerName = optionalString("speaker_name")
        val proactive = (item["proactive"] as? JsonPrimitive)?.booleanOrNull ?: false

        decoded += LocalHarnessMessage(
            id = id,
            role = role,
            content = content,
            toolName = toolName,
            toolIsError = (item["tool_is_error"] as? JsonPrimitive)?.booleanOrNull
                ?: (data["is_error"] as? JsonPrimitive)?.booleanOrNull,
            toolErrorCode = optionalString("tool_error_code")
                ?: (data["error_code"] as? JsonPrimitive)?.contentOrNull,
            toolCallId = optionalString("tool_call_id"),
            toolExecutionId = optionalString("tool_execution_id")
                ?: (data["execution_id"] as? JsonPrimitive)?.contentOrNull,
            toolDeclaredAt = (item["tool_declared_at"] as? JsonPrimitive)?.longOrNull,
            toolDeclaredSequence = (item["tool_declared_sequence"] as? JsonPrimitive)?.longOrNull,
            speakerId = speakerId,
            speakerName = speakerName,
            createdAt = createdAt,
            proactive = proactive,
            blocks = blocks,
        )
    }
    return decoded
}
