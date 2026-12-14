package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.local.agent.LOCAL_FOREGROUND_ACTION_KEY
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * A transient provider projection, not a second transcript. Omit task prompts and tool exchanges:
 * a model without tool support must be able to answer even after an earlier task in this session.
 */
internal fun replyOnlyHistory(history: List<JsonObject>): List<JsonObject> = buildList {
    add(buildJsonObject {
        put("role", "system")
        put("content", "本轮只用文字回复。不要调用工具、运行命令、修改文件、执行或续办任务，不能声称已执行这些操作。")
    })
    history.forEach { message ->
        when (message["role"]) {
            JsonPrimitive("user") -> add(JsonObject(message - LOCAL_FOREGROUND_ACTION_KEY))
            JsonPrimitive("assistant") -> if ("tool_calls" !in message && "function_call" !in message) {
                add(JsonObject(message - LOCAL_FOREGROUND_ACTION_KEY))
            }
            else -> Unit
        }
    }
}
