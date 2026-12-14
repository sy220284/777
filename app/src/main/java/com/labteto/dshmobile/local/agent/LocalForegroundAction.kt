package com.labteto.dshmobile.local.agent

import com.labteto.dshmobile.harness.agent.AgentInputQueue
import com.labteto.dshmobile.harness.agent.QueuedAgentInput
import com.labteto.dshmobile.harness.agent.QueuedAgentInputKind
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Existing private inbox field. Never infer authority from text, settings or a previous user turn. */
internal const val LOCAL_FOREGROUND_ACTION_KEY = "777_execution_mode"

internal enum class LocalForegroundAction(val wire: String) {
    REPLY("reply"), TASK("explicit_task"), TEAM("agent_team"), STEER("steer_task");

    /** Tool eligibility only. Individual registrations, mutations and approvals are checked separately. */
    val policy: LocalAgentRunPolicy get() = LocalAgentRunPolicy(
        toolsEnabled = this != REPLY,
        allowToolExecution = this != REPLY,
        foregroundAction = this,
    )

    fun mark(message: JsonObject): JsonObject {
        require(message["role"] == JsonPrimitive("user"))
        return if (this == REPLY) JsonObject(message - LOCAL_FOREGROUND_ACTION_KEY)
        else JsonObject(message + (LOCAL_FOREGROUND_ACTION_KEY to JsonPrimitive(wire)))
    }
}

/** Only for the just-admitted user message or its own persisted queue envelope, never model history. */
internal fun foregroundActionOf(message: JsonObject?): LocalForegroundAction {
    if (message == null || message["role"] != JsonPrimitive("user")) return LocalForegroundAction.REPLY
    return LocalForegroundAction.entries.firstOrNull {
        message[LOCAL_FOREGROUND_ACTION_KEY] == JsonPrimitive(it.wire)
    } ?: LocalForegroundAction.REPLY
}

/** A checkpoint may narrow an explicit task, never mint one from a legacy session or an output. */
internal fun recoveredForegroundMessage(checkpoint: JsonObject, prompt: String): JsonObject? {
    val action = LocalForegroundAction.entries.firstOrNull {
        checkpoint["foreground_action"] == JsonPrimitive(it.wire)
    } ?: return null
    if (action == LocalForegroundAction.REPLY ||
        checkpoint["tools_enabled"] != JsonPrimitive(true) ||
        checkpoint["allow_tool_execution"] != JsonPrimitive(true) ||
        checkpoint["allow_mutation"] != JsonPrimitive(true)) return null
    val resumed = if (action == LocalForegroundAction.STEER) LocalForegroundAction.TASK else action
    return resumed.mark(buildJsonObject { put("role", "user"); put("content", prompt) })
}

/** System-origin continuations require a typed reference and an explicit action on this command. */
internal fun QueuedAgentInput.foregroundAction(): LocalForegroundAction = when (kind) {
    QueuedAgentInputKind.USER -> foregroundActionOf(modelMessage)
    QueuedAgentInputKind.AGENT_MESSAGE -> LocalForegroundAction.REPLY
    QueuedAgentInputKind.WORK_CONTINUATION -> {
        val message = modelMessage
        if (continuation == null || message?.get("role") != JsonPrimitive("system")) LocalForegroundAction.REPLY
        else when (message[LOCAL_FOREGROUND_ACTION_KEY]) {
            JsonPrimitive(LocalForegroundAction.TASK.wire) -> LocalForegroundAction.TASK
            JsonPrimitive(LocalForegroundAction.TEAM.wire) -> LocalForegroundAction.TEAM
            else -> LocalForegroundAction.REPLY
        }
    }
}

private fun QueuedAgentInput.isTaskUpdate(): Boolean = when (kind) {
    QueuedAgentInputKind.USER -> foregroundActionOf(modelMessage) == LocalForegroundAction.STEER
    // Agent mail can inform an already-authorized task, never open a task or steer a reply.
    QueuedAgentInputKind.AGENT_MESSAGE -> agentSource != null && memoryInput.isEmpty()
    QueuedAgentInputKind.WORK_CONTINUATION -> false
}

private class QueueHeadChanged : RuntimeException(null, null, false, false)

/** Do not consume future replies/tasks as extra instructions for this turn. Preserve FIFO on edits. */
internal fun AgentInputQueue.claimTaskSteering(
    active: LocalForegroundAction,
    commit: (QueuedAgentInput, List<QueuedAgentInput>) -> Unit,
): QueuedAgentInput? {
    if (active == LocalForegroundAction.REPLY || snapshot().firstOrNull()?.isTaskUpdate() != true) return null
    return try {
        pollCommitted { next, remaining ->
            // Recheck under the existing queue commit lock. pollCommitted restores the head on failure.
            if (!next.isTaskUpdate()) throw QueueHeadChanged()
            commit(next, remaining)
        }
    } catch (_: QueueHeadChanged) {
        null
    }
}
