package com.labteto.dshmobile.local.memory

import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.session.LocalConversationMode
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

internal data class LocalMemoryToolContext(
    val usageMode: LocalUsageMode,
    val conversationMode: LocalConversationMode,
    val projectId: String?,
    val lineageId: String,
)

internal class LocalMemoryTools(
    private val store: MemoryStore,
    private val manager: MemoryManager,
    private val context: () -> LocalMemoryToolContext,
    private val sessionId: () -> String,
) {
    fun execute(name: String, args: JsonObject, allowMutation: Boolean): String { return when (name) {
            "memory_search" -> {
                val state = context()
                val records = store.search(
                    query = args.string("query"),
                    allowedScopes = allowedMemoryScopes(state.conversationMode),
                    projectId = state.projectId,
                    lineageId = state.lineageId,
                    allowedKinds = allowedMemoryKinds(state.usageMode),
                    maxItems = 12,
                    maxChars = 8_000,
                )
                if (records.isEmpty()) {
                    "未找到当前作用域内的相关长期记忆"
                } else {
                    records.joinToString("\n") {
                        "[id=${it.id} ${it.scope.name.lowercase()}/${it.kind.name.lowercase()}] ${it.content}"
                    }
                }
            }
            "memory_list" -> {
                val state = context()
                val records = store.listActive(
                    allowedScopes = allowedMemoryScopes(state.conversationMode),
                    projectId = state.projectId,
                    lineageId = state.lineageId,
                    allowedKinds = allowedMemoryKinds(state.usageMode),
                    limit = 20,
                )
                if (records.isEmpty()) {
                    "当前作用域没有长期记忆"
                } else {
                    records.joinToString("\n") {
                        "[id=${it.id} ${it.scope.name.lowercase()}/${it.kind.name.lowercase()}] ${it.content.take(500)}"
                    }.take(10_000)
                }
            }
            "memory_remember" -> {
                if (!allowMutation) return "该子任务无权写入长期记忆"
                val state = context()
                val scope = when (args.string("scope").lowercase()) {
                    "global" -> MemoryScope.GLOBAL
                    "project" -> MemoryScope.PROJECT
                    "lineage" -> MemoryScope.LINEAGE
                    else -> return "记忆作用域必须为 global、project 或 lineage"
                }
                if (scope == MemoryScope.PROJECT && state.projectId == null) {
                    return "当前是独立对话，没有可写入的项目作用域"
                }
                if (
                    scope == MemoryScope.LINEAGE &&
                    state.conversationMode != LocalConversationMode.CONTINUATION
                ) {
                    return "只有“继续当前任务”对话可以写入 lineage 记忆，避免产生无法召回的幽灵记忆"
                }
                val requestedKind = args.optionalString("kind")
                val kind = if (requestedKind == null) {
                    MemoryKind.FACT
                } else {
                    runCatching { MemoryKind.valueOf(requestedKind.uppercase()) }.getOrNull()
                        ?: return "记忆类型无效：$requestedKind"
                }
                if (kind !in allowedMemoryKinds(state.usageMode)) return "当前作用域不允许写入该记忆类型"
                val record = runCatching {
                    manager.remember(
                        content = args.string("content"),
                        scope = scope,
                        kind = kind,
                        projectId = state.projectId,
                        lineageId = state.lineageId,
                        sourceSessionId = sessionId(),
                        importance = if (kind in setOf(MemoryKind.RULE, MemoryKind.CONSTRAINT, MemoryKind.DECISION)) 85 else 60,
                    )
                }.getOrElse { error ->
                    return error.message ?: "长期记忆写入失败"
                }
                "已保存长期记忆：${record.content}"
            }
            "memory_update" -> {
                if (!allowMutation) return "该子任务无权修改长期记忆"
                val requestedKind = args.optionalString("kind")?.let { raw ->
                    runCatching { MemoryKind.valueOf(raw.uppercase()) }.getOrNull()
                        ?: return "记忆类型无效：$raw"
                }
                if (
                    args.optionalString("content") == null &&
                    requestedKind == null &&
                    args["importance"] == null &&
                    args["pinned"] == null
                ) {
                    return "memory_update 至少需要 content、kind、importance 或 pinned 之一"
                }
                withVisibleRecord(args.string("id")) { current, kinds ->
                    if (requestedKind != null && requestedKind !in kinds) return "当前作用域不允许写入该记忆类型"
                    val updated = manager.update(
                        existing = current,
                        content = args.optionalString("content"),
                        kind = requestedKind,
                        importance = args.optionalInt("importance"),
                        pinned = args.optionalBoolean("pinned"),
                    )
                    "已更新长期记忆：id=${updated.id} ${updated.content}"
                }
            }
            "memory_forget" -> {
                if (!allowMutation) return "该子任务无权停用长期记忆"
                withVisibleRecord(args.string("id")) { current, _ ->
                    if (store.forget(current.id, expectedUpdatedAt = current.updatedAt)) {
                        "已停用长期记忆：id=${current.id}"
                    } else {
                        "长期记忆已经停用：id=${current.id}"
                    }
                }
            }
            else -> error("未知记忆工具：$name")
        }
    }

    private inline fun withVisibleRecord(
        rawId: String,
        action: (MemoryRecord, Set<MemoryKind>) -> String,
    ): String {
        val state = context()
        val kinds = allowedMemoryKinds(state.usageMode)
        return try {
            val current = store.resolveActiveId(
                rawId = rawId,
                allowedScopes = allowedMemoryScopes(state.conversationMode),
                projectId = state.projectId,
                lineageId = state.lineageId,
                allowedKinds = kinds,
            ) ?: return "没有找到当前作用域内匹配的长期记忆"
            action(current, kinds)
        } catch (error: IllegalArgumentException) {
            error.message ?: "长期记忆操作失败"
        }
    }

    private fun JsonObject.string(key: String): String = optionalString(key)?.takeIf { it.isNotBlank() } ?: error("缺少参数：$key")
    private fun JsonObject.optionalString(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.optionalInt(key: String): Int? = this[key]?.jsonPrimitive?.intOrNull
    private fun JsonObject.optionalBoolean(key: String): Boolean? = this[key]?.jsonPrimitive?.booleanOrNull
    private fun allowedMemoryKinds(usageMode: LocalUsageMode): Set<MemoryKind> {
        val relationshipKinds = setOf(
            MemoryKind.RELATIONSHIP_FACT,
            MemoryKind.RELATIONSHIP_STATE,
            MemoryKind.RELATIONSHIP_PREFERENCE,
        )
        return if (usageMode == LocalUsageMode.CHAT) {
            relationshipKinds
        } else {
            MemoryKind.values().filterNot(relationshipKinds::contains).toSet()
        }
    }

    private fun allowedMemoryScopes(mode: LocalConversationMode): Set<MemoryScope> = when (mode) {
        LocalConversationMode.INDEPENDENT -> setOf(MemoryScope.GLOBAL)
        LocalConversationMode.PROJECT -> setOf(MemoryScope.GLOBAL, MemoryScope.PROJECT)
        LocalConversationMode.CONTINUATION -> MemoryScope.values().toSet()
    }
}
