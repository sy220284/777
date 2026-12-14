package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * Rebuild the current local session's file view from its durable event log.
 *
 * Only paths that still exist in the workspace are returned, so stale/deleted results never create
 * dead rows in the UI.
 */
internal fun localConversationFiles(
    events: Sequence<LocalSessionEventLog.Event>,
    workspaceFiles: List<LocalWorkspaceFile>,
): LocalConversationFiles {
    val existing = workspaceFiles.associateBy(LocalWorkspaceFile::path)
    return localConversationFiles(events) { existing[it] }
}

/** Resolve only paths actually mentioned by durable session events. */
internal fun localConversationFiles(
    events: Sequence<LocalSessionEventLog.Event>,
    fileAt: (String) -> LocalWorkspaceFile?,
): LocalConversationFiles {
    val index = LocalConversationFileIndex()
    events.forEach(index::apply)
    return index.snapshot(fileAt)
}

/** Keep the owner of each reference, not just the last occurrence of its path. A queue edit
 * replaces a single row; it must not revoke another message's or a tool's reference. */
internal class LocalConversationFileIndex {
    private data class MessageRefs(val sequence: Long, val paths: Set<String>, val artifact: Boolean)
    private data class ToolRefs(val paths: Map<String, Boolean>, val resultIds: Set<String>)
    private data class Order(val artifacts: List<String>, val involved: List<String>)

    // Only compact, immutable references are shared with a detached incremental replay.
    private val messages = linkedMapOf<String, MessageRefs>()
    private val legacy = linkedMapOf<String, Long>()
    private val tools = linkedMapOf<Long, ToolRefs>()
    @Volatile private var order: Order? = null

    fun copy(): LocalConversationFileIndex = LocalConversationFileIndex().also {
        it.messages.putAll(messages)
        it.legacy.putAll(legacy)
        it.tools.putAll(tools)
    }

    private fun messageRefs(message: LocalHarnessMessage, sequence: Long): MessageRefs {
        val paths = buildSet {
            if (message.role == "user") {
                ATTACHMENT_PATH.findAll(message.content).forEach { match ->
                    normalizeLocalWorkspacePath(match.groupValues[1])?.let(::add)
                }
            }
            for (block in message.blocks) {
                val raw = when (block) {
                    is LocalMessageBlock.Image -> block.relativePath
                    is LocalMessageBlock.File -> block.relativePath
                    else -> null
                }
                normalizeLocalWorkspacePath(raw)?.let(::add)
            }
        }
        return MessageRefs(sequence, paths, message.role != "user")
    }

    fun apply(event: LocalSessionEventLog.Event) {
        order = null
        val delta = decodeQueuedUserTranscriptDelta(event)
        if (delta != null) {
            val before = messages[delta.messageId] ?: return
            val replacement = delta.replacement
            if (replacement == null) messages.remove(delta.messageId)
            else messages[delta.messageId] = messageRefs(replacement, before.sequence)
            return
        }
        val rows = checkNotNull(decodeTranscriptMessages(event.data)) { "会话文件历史损坏，请重新读取" }
        if (event.isActiveTranscriptBoundary() || event.type == "session/transcript-projection-baseline" ||
            event.type == LOCAL_TRANSCRIPT_MIGRATION_BASELINE_EVENT
        ) {
            messages.clear()
            legacy.clear()
            // A provider call ID can repeat. Retain only declarations and results proven by
            // surviving tool rows, never all the outputs of the discarded future.
            val kept = rows.filter { it.role == "tool" }
            val declarations = kept.mapNotNullTo(hashSetOf()) { it.toolDeclaredSequence }
            val resultIds = kept.mapTo(hashSetOf()) { it.id }
            tools.entries.removeAll { (sequence, tool) ->
                sequence !in declarations && tool.resultIds.none { it in resultIds }
            }
        }
        if (event.type == "assistant/message") {
            (event.data["replaces"] as? JsonPrimitive)?.contentOrNull?.let { old ->
                messages.remove(old)
                messages.remove(chatReasoningTranscriptId(old))
            }
        }
        val legacyText = if (event.type == "user/message") {
            (event.data["content"] as? JsonPrimitive)?.contentOrNull
        } else null
        for (message in rows) {
            if (message.id in messages) continue
            val refs = messageRefs(message, event.sequence).let { typed ->
                // Older producers only exposed attachment paths in the outer event text.
                if (legacyText != null && rows.size == 1 && message.role == "user" && typed.paths.isEmpty()) {
                    messageRefs(message.copy(content = legacyText), event.sequence)
                } else typed
            }
            // Keep empty user rows as valid targets for later queued edits.
            if (message.role == "user" || refs.paths.isNotEmpty()) messages[message.id] = refs
        }
        if (legacyText != null && rows.isEmpty()) {
            // Legacy rows have no stable ID. Never index the same typed message a second time.
            ATTACHMENT_PATH.findAll(legacyText).forEach { match ->
                normalizeLocalWorkspacePath(match.groupValues[1])?.let { legacy[it] = event.sequence }
            }
        }
        if (event.type == "tool/call" || event.type == "tool/result") rememberTool(event, rows)
    }

    private fun rememberTool(event: LocalSessionEventLog.Event, rows: List<LocalHarnessMessage>) {
        val paths = linkedMapOf<String, Boolean>()
        fun remember(raw: String?, artifact: Boolean) {
            val path = normalizeLocalWorkspacePath(raw) ?: return
            paths[path] = artifact || paths[path] == true
        }
        when (event.type) {
            "tool/call" -> {
                val name = (event.data["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val args = event.data["arguments"] as? JsonObject ?: return
                val artifactTool = isLocalArtifactTool(name)
                for (key in LOCAL_FILE_KEYS) {
                    if (key == "path" && name.lowercase() in LOCAL_DIRECTORY_PATH_TOOLS) continue
                    val path = (args[key] as? JsonPrimitive)?.contentOrNull
                    remember(path, artifactTool || key in LOCAL_ARTIFACT_PATH_KEYS)
                }
            }
            "tool/result" -> {
                val name = (event.data["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val text = (event.data["content"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                LOCAL_ARTIFACT_RESULT.findAll(text).forEach { match ->
                    remember(match.groupValues[1].substringBefore('（').trim(), true)
                }
                LOCAL_WRITE_RESULT.findAll(text).forEach { match ->
                    remember(match.groupValues[1].substringBefore('（').trim(), isLocalArtifactTool(name))
                }
                if (name.lowercase() in LOCAL_GLOB_TOOLS) {
                    text.lineSequence()
                        .map(String::trim)
                        .filter { it.isNotBlank() && !it.startsWith("未找到") }
                        .forEach { remember(it, false) }
                }
                if (name.lowercase() in LOCAL_SEARCH_TOOLS) {
                    text.lineSequence().forEach { line ->
                        LOCAL_SEARCH_RESULT.find(line)?.groupValues?.getOrNull(1)?.let {
                            remember(it, false)
                        }
                    }
                }
            }
        }
        if (paths.isNotEmpty()) {
            tools[event.sequence] = ToolRefs(paths, rows.filter { it.role == "tool" }.mapTo(hashSetOf()) { it.id })
        }
    }

    private fun orderedPaths(): Order {
        val artifacts = mutableMapOf<String, Long>()
        val involved = legacy.toMutableMap()
        fun add(path: String, artifact: Boolean, sequence: Long) {
            val target = if (artifact) artifacts else involved
            target[path] = maxOf(target[path] ?: Long.MIN_VALUE, sequence)
        }
        for (refs in messages.values) for (path in refs.paths) add(path, refs.artifact, refs.sequence)
        for ((seq, tool) in tools) for ((path, artifact) in tool.paths) add(path, artifact, seq)
        involved.keys.removeAll(artifacts.keys)
        fun sorted(paths: Map<String, Long>) = paths.entries
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
            .map { it.key }
        return Order(sorted(artifacts), sorted(involved))
    }

    fun snapshot(fileAt: (String) -> LocalWorkspaceFile?): LocalConversationFiles {
        val paths = order ?: orderedPaths().also { order = it }
        return LocalConversationFiles(paths.artifacts.mapNotNull(fileAt), paths.involved.mapNotNull(fileAt))
    }
}

private fun normalizeLocalWorkspacePath(raw: String?): String? {
    val value = raw?.trim()?.trim('"', '\'', '`')?.replace('\\', '/') ?: return null
    if (value.isBlank() || value.startsWith("/") || Regex("^[A-Za-z]:/").containsMatchIn(value)) return null
    val parts = ArrayDeque<String>()
    for (segment in value.split('/')) {
        when (segment) {
            "", "." -> Unit
            ".." -> if (parts.isEmpty()) return null else parts.removeLast()
            else -> parts.addLast(segment)
        }
    }
    return parts.joinToString("/").takeIf(String::isNotBlank)
}

private fun isLocalArtifactTool(name: String): Boolean {
    val tool = name.lowercase()
    return tool == "present" || "download" in tool || "export" in tool || "generate_file" in tool
}

private val LOCAL_FILE_KEYS = setOf(
    "path", "file_path", "filePath", "relative_path", "relativePath",
    "output_path", "outputPath", "destination", "destination_path", "destinationPath",
    "save_path", "savePath", "target_path", "targetPath",
)
private val LOCAL_ARTIFACT_PATH_KEYS = setOf(
    "output_path", "outputPath", "destination", "destination_path", "destinationPath",
    "save_path", "savePath",
)
private val LOCAL_DIRECTORY_PATH_TOOLS = setOf(
    "list", "list_files", "ls",
    "glob", "glob_files",
    "grep", "search", "search_text", "file_search",
)
private val LOCAL_GLOB_TOOLS = setOf("glob", "glob_files")
private val LOCAL_SEARCH_TOOLS = setOf("grep", "search", "search_text", "file_search")

private val ATTACHMENT_PATH = Regex("""(?m)^\s*-[^\n]*→\s*([^（\r\n]+)（""")
private val LOCAL_ARTIFACT_RESULT = Regex(
    """(?im)(?:工作区文件|下载完成|完整结果已保存|成果已确认)[:：]\s*([^\r\n]+)"""
)
private val LOCAL_WRITE_RESULT = Regex("""(?im)(?:已写入|已编辑)\s+([^\r\n]+)""")
private val LOCAL_SEARCH_RESULT = Regex("""^([^:\r\n]+):\d+:""")
