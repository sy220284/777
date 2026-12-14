package com.labteto.dshmobile.local

import com.labteto.dshmobile.harness.session.ModelHistoryCheckpointCodec
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.chat.timelineRewriteModelHistory
import com.labteto.dshmobile.local.model.LocalCanonicalModelCodec
import com.labteto.dshmobile.local.model.LocalModelPromptUpdateMode
import com.labteto.dshmobile.local.model.reorderInterleavedSystemPromptUpdates
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import com.labteto.dshmobile.local.session.LocalSessionReplayHead
import com.labteto.dshmobile.local.session.assistantModelMessageFromEvent
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The model-history reducer consumes only these semantic event kinds.
 * Keep synchronized with applyModelHistoryEvent and checkpoint invalidation.
 * Native SQL can skip unrelated Work/tool lifecycle rows before JSON decoding.
 */
internal val LOCAL_MODEL_HISTORY_REPLAY_TYPES = setOf(
    ModelHistoryCheckpointCodec.EVENT_TYPE,
    "system/prompt", "chat/active-transcript", "work/active-transcript",
    "user/message", "user/queue", LOCAL_AGENT_INBOX_EVENT_TYPE,
    "assistant/message", "tool/result",
)

internal data class LocalModelHistoryRestore(
    val messages: List<JsonObject>,
    val replayedTail: Boolean,
    val usedLegacyFallback: Boolean,
    val checkpointRecommended: Boolean,
)

/**
 * Restore model-visible history from the latest valid durable checkpoint and semantic tail events.
 *
 * Legacy JSON history is used only when no valid checkpoint exists. Because old snapshots do not
 * carry a precise model-history event cursor, their overlapping event tail is deliberately not
 * replayed; the caller should immediately write a durable checkpoint and rewrite the snapshot.
 */
internal fun restoreLocalModelHistory(
    events: List<LocalSessionEventLog.Event>,
    legacyFallback: List<JsonObject>,
    codec: ModelHistoryCheckpointCodec,
): LocalModelHistoryRestore {
    val seed = selectHistorySeed(
        events.asReversed().asSequence().filter { it.type == ModelHistoryCheckpointCodec.EVENT_TYPE },
        legacyFallback, codec,
    )
    return seed.replay(events.asSequence().filter { it.sequence > seed.after })
}

/** Foreground restore never constructs a list of all semantic events. */
internal fun restorePagedModelHistory(
    eventLog: LocalSessionEventLog,
    head: LocalSessionReplayHead,
    legacyFallback: List<JsonObject>,
    codec: ModelHistoryCheckpointCodec,
): LocalModelHistoryRestore {
    val checkpoints = generateSequence(
        { eventLog.latest(ModelHistoryCheckpointCodec.EVENT_TYPE, head.through + 1L) },
        { olderThan -> eventLog.latest(ModelHistoryCheckpointCodec.EVENT_TYPE, olderThan.sequence) },
    )
    val seed = selectHistorySeed(checkpoints, legacyFallback, codec)
    if (seed.usedLegacyFallback) return seed.replay(emptySequence())
    // The chosen checkpoint is already decoded. Do not fetch another copy or decode
    // skipped checkpoint payloads when replaying an earlier explicit watermark.
    return eventLog.withReplayPages(
        head, seed.after, LOCAL_MODEL_HISTORY_REPLAY_TYPES - ModelHistoryCheckpointCodec.EVENT_TYPE,
    ) { pages -> seed.replay(pages.flatten()) }
}

private data class ModelHistorySeed(
    val messages: List<JsonObject>,
    val after: Long,
    val usedLegacyFallback: Boolean,
    val needsCheckpoint: Boolean,
)

private fun selectHistorySeed(
    newestFirst: Sequence<LocalSessionEventLog.Event>,
    legacyFallback: List<JsonObject>,
    codec: ModelHistoryCheckpointCodec,
): ModelHistorySeed {
    var skippedInvalid = false
    for (event in newestFirst) {
        val decoded = try {
            codec.decodeCheckpoint(event.data)
        } catch (_: IllegalArgumentException) {
            null // Invalid JSON shape; only this disposable checkpoint is unusable.
        }
        val asOf = decoded?.asOfSequence
        if (decoded == null || (asOf == null && "as_of_sequence" in event.data) ||
            (asOf != null && asOf >= event.sequence)
        ) {
            skippedInvalid = true
            continue
        }
        return ModelHistorySeed(decoded.messages, asOf ?: event.sequence, false, skippedInvalid || asOf == null)
    }
    return ModelHistorySeed(legacyFallback, -1L, legacyFallback.isNotEmpty(), skippedInvalid)
}

/** Incomplete tool batches and prompt updates may span pages. Finalize exactly once. */
private fun ModelHistorySeed.replay(events: Sequence<LocalSessionEventLog.Event>): LocalModelHistoryRestore {
    val history = messages.toMutableList()
    var replayed = false
    if (!usedLegacyFallback) for (event in events) {
        if (applyModelHistoryEvent(history, event)) replayed = true
    }
    val reorderedHistory = reorderInterleavedSystemPromptUpdates(history)
    val (sanitizedHistory, repairedStructure) = sanitizeRestoredModelHistory(reorderedHistory)
    return LocalModelHistoryRestore(
        messages = sanitizedHistory,
        replayedTail = replayed,
        usedLegacyFallback = usedLegacyFallback,
        checkpointRecommended =
            usedLegacyFallback ||
                replayed ||
                needsCheckpoint ||
                repairedStructure ||
                reorderedHistory != history,
    )
}

private fun sanitizeRestoredModelHistory(source: List<JsonObject>): Pair<List<JsonObject>, Boolean> {
    val restored = mutableListOf<JsonObject>()
    var pendingBatch = mutableListOf<JsonObject>()
    var pendingCallIds = linkedSetOf<String>()
    var changed = false

    fun discardPendingBatch() {
        if (pendingBatch.isNotEmpty()) changed = true
        pendingBatch = mutableListOf()
        pendingCallIds = linkedSetOf()
    }

    source.forEach { message ->
        when (message["role"]?.jsonPrimitive?.contentOrNull) {
            "assistant" -> {
                if (pendingCallIds.isNotEmpty()) discardPendingBatch()
                val callIds = modelToolCallIds(message)
                if (callIds == null) {
                    changed = true
                } else if (callIds.isEmpty()) {
                    restored += message
                } else if (callIds.size != callIds.toSet().size) {
                    changed = true
                } else {
                    pendingBatch += message
                    pendingCallIds += callIds
                }
            }
            "tool" -> {
                val callId = message["tool_call_id"]?.jsonPrimitive?.contentOrNull
                if (callId != null && pendingCallIds.remove(callId)) {
                    pendingBatch += message
                    if (pendingCallIds.isEmpty()) {
                        restored += pendingBatch
                        pendingBatch = mutableListOf()
                    }
                } else {
                    changed = true
                }
            }
            else -> {
                if (pendingCallIds.isNotEmpty()) discardPendingBatch()
                restored += message
            }
        }
    }
    if (pendingCallIds.isNotEmpty()) discardPendingBatch()
    return restored to (changed || restored.size != source.size)
}

private fun modelToolCallIds(message: JsonObject): List<String>? {
    val rawCalls = message["tool_calls"] ?: message["model_tool_calls"] ?: return emptyList()
    val calls = rawCalls as? JsonArray ?: return null
    return calls.map { raw ->
        (raw as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
            ?: return null
    }
}

private fun applyModelHistoryEvent(
    history: MutableList<JsonObject>,
    event: LocalSessionEventLog.Event,
): Boolean {
    return when (event.type) {
        "system/prompt" -> {
            val content = event.data["content"]?.jsonPrimitive?.contentOrNull ?: return false
            val updateMode = event.data["update_mode"]?.jsonPrimitive?.contentOrNull
            val modelContent = event.data["model_content"]?.jsonPrimitive?.contentOrNull ?: content
            val message = buildJsonObject {
                put("role", "system")
                put("content", modelContent)
                event.data[com.labteto.dshmobile.local.model.LOCAL_INSTRUCTION_SCOPE]?.let {
                    put(com.labteto.dshmobile.local.model.LOCAL_INSTRUCTION_SCOPE, it)
                }
            }
            val hasSystem = history.firstOrNull()?.get("role")?.jsonPrimitive?.contentOrNull == "system"
            if (hasSystem && updateMode == LocalModelPromptUpdateMode.APPEND_ONLY.name.lowercase()) {
                history += message
            } else if (hasSystem) {
                history[0] = message
            } else {
                history.add(0, message)
            }
            true
        }
        "chat/active-transcript", "work/active-transcript" -> {
            val rewritten = if (event.type == "chat/active-transcript") {
                timelineRewriteModelHistory(event.data)
            } else {
                val encoded = event.data["model_history"] as? JsonArray ?: return false
                encoded.map { it as? JsonObject ?: return false }
            } ?: return false
            history.clear()
            history += rewritten
            true
        }
        "user/message" -> {
            // queued=true records the human-visible transcript immediately. It becomes model-visible
            // only when a later user/queue consumed or resumed event carries model_messages.
            // Ignoring the original queued row prevents stop/crash/restart from resurrecting
            // a message the user already cancelled.
            if (event.data["queued"]?.jsonPrimitive?.booleanOrNull == true) return false
            val structured = event.data["model_message"] as? JsonObject
            if (structured != null) {
                history += structured
                true
            } else {
                val content = event.data["content"]?.jsonPrimitive?.contentOrNull ?: return false
                history += buildJsonObject {
                    put("role", "user")
                    put("content", content)
                }
                true
            }
        }
        "user/queue", LOCAL_AGENT_INBOX_EVENT_TYPE -> {
            val action = event.data["action"]?.jsonPrimitive?.contentOrNull
            val modelVisible = when (event.type) {
                "user/queue" -> action in setOf("consumed", "resumed")
                LOCAL_AGENT_INBOX_EVENT_TYPE -> action in setOf("claimed", "resumed")
                else -> false
            }
            if (!modelVisible) return false
            val messages = event.data["model_messages"] as? JsonArray ?: return false
            var changed = false
            messages.forEach { element ->
                val message = element as? JsonObject ?: return@forEach
                if (message["role"]?.jsonPrimitive?.contentOrNull != "user") return@forEach
                history += message
                changed = true
            }
            changed
        }
        "assistant/message" -> {
            val message = assistantModelMessageFromEvent(event.data)
            if (message["role"]?.jsonPrimitive?.contentOrNull != "assistant") return false
            if (event.data["replaces"]?.jsonPrimitive?.contentOrNull != null &&
                history.lastOrNull()?.get("role")?.jsonPrimitive?.contentOrNull == "assistant"
            ) history.removeAt(history.lastIndex)
            history += message
            true
        }
        "tool/result" -> {
            val nested = event.data["message"] as? JsonObject
            val callId = nested?.get("tool_call_id")?.jsonPrimitive?.contentOrNull
                ?: event.data["id"]?.jsonPrimitive?.contentOrNull
                ?: return false

            // A tool result is valid only inside the currently open assistant tool batch. Recovery
            // must never manufacture an orphan result when an assistant event was lost/corrupted.
            var ownerIndex = history.lastIndex
            val currentBatchResults = linkedSetOf<String>()
            // Older runs interleaved system/prompt with an unfinished tool batch.
            // Accept its matching receipts during replay, then reorder the override after
            // the completed batch before any request is constructed.
            while (ownerIndex >= 0 &&
                history[ownerIndex]["role"]?.jsonPrimitive?.contentOrNull in setOf("tool", "system")
            ) {
                if (history[ownerIndex]["role"]?.jsonPrimitive?.contentOrNull == "tool") {
                    history[ownerIndex]["tool_call_id"]?.jsonPrimitive?.contentOrNull
                        ?.let(currentBatchResults::add)
                }
                ownerIndex -= 1
            }
            val owner = history.getOrNull(ownerIndex)
                ?.takeIf { it["role"]?.jsonPrimitive?.contentOrNull == "assistant" }
                ?: return false
            val ownerCalls = runCatching {
                LocalCanonicalModelCodec.canonicalToolCalls(owner).mapTo(linkedSetOf()) { it.id }
            }.getOrNull() ?: return false
            if (callId !in ownerCalls || callId in currentBatchResults) return false

            val message = if (nested?.get("role")?.jsonPrimitive?.contentOrNull == "tool") {
                nested
            } else {
                buildJsonObject {
                    put("role", "tool")
                    put("tool_call_id", callId)
                    (event.data["tool_images"] as? JsonArray)?.let { put("_dsh_tool_images", it) }
                    put(
                        "content",
                        event.data["model_content"]?.jsonPrimitive?.contentOrNull
                            ?: event.data["content"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    )
                }
            }
            history += message
            true
        }
        else -> false
    }
}
