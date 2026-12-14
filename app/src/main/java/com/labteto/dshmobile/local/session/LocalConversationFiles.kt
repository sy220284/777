package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.local.files.isSafeLocalArtifactPath
import com.labteto.dshmobile.local.files.workspaceToolResultFiles
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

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
    private data class MessageRefs(val sequence: Long, val paths: Map<String, String>, val artifact: Boolean)
    private data class ToolRefs(
        val paths: Map<String, Boolean>,
        val resultIds: Set<String>,
        val declaration: Boolean,
        val versions: Map<String, String?>?,
    )
    private data class Order(
        val artifacts: List<String>,
        val involved: List<String>,
        val attachmentNames: Map<String, String>,
        val versions: Map<String, String>,
    )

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
        val paths = buildMap {
            if (message.role == "user") {
                ATTACHMENT_PATH.findAll(message.content).forEach { match ->
                    normalizeLocalWorkspacePath(match.groupValues[1])?.let { put(it, it.substringAfterLast('/')) }
                }
            }
            for (block in message.blocks) {
                val (raw, label) = when (block) {
                    is LocalMessageBlock.Image -> block.relativePath to block.name
                    is LocalMessageBlock.File -> block.relativePath to block.name
                    else -> continue
                }
                val path = normalizeLocalWorkspacePath(raw) ?: continue
                put(path, label.substringAfterLast('/').substringAfterLast('\\')
                    .filterNot(Char::isISOControl).trim().ifBlank { path.substringAfterLast('/') })
            }
        }
        return MessageRefs(sequence, paths, message.role != "user")
    }

    fun apply(event: LocalSessionEventLog.Event) {
        order = null
        // A child can publish a receipt, never replace the parent's transcript.
        if (event.type == "subagent/tool-result") {
            rememberTool(event, emptyList(), workspaceToolResultFiles(event.data))
            return
        }
        val delta = decodeQueuedUserTranscriptDelta(event)
        if (delta != null) {
            val before = messages[delta.messageId] ?: return
            val replacement = delta.replacement
            if (replacement == null) messages.remove(delta.messageId)
            else messages[delta.messageId] = messageRefs(replacement, before.sequence)
            return
        }
        val rows = checkNotNull(decodeTranscriptMessages(event.data)) { "会话文件历史损坏，请重新读取" }
        val result = if (event.type == "tool/result") workspaceToolResultFiles(event.data) else emptyMap()
        var retainedToolSequences = emptyMap<String, Long>()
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
            // A replay is not another write. Match the retained row by message ID, not by path.
            retainedToolSequences = buildMap {
                for ((sequence, tool) in tools) for (id in tool.resultIds) put(id, sequence)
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
            val retained = if (message.role == "tool") retainedToolSequences[message.id] else null
            if (message.role == "tool" && (message.toolIsError == true || !message.toolErrorCode.isNullOrBlank() ||
                    result == null || retained != null && tools[retained]?.versions == null)
            ) continue
            val refs = messageRefs(message, retained ?: event.sequence).let { typed ->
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
        if (event.type == "tool/call" || event.type == "tool/result") rememberTool(event, rows, result)
    }

    private fun rememberTool(
        event: LocalSessionEventLog.Event,
        rows: List<LocalHarnessMessage>,
        result: Map<String, String?>?,
    ) {
        val paths = linkedMapOf<String, Boolean>()
        fun remember(raw: String?, artifact: Boolean) {
            val path = normalizeLocalWorkspacePath(raw) ?: return
            paths[path] = artifact || paths[path] == true
        }
        when (event.type) {
            "tool/call" -> {
                val name = (event.data["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val args = event.data["arguments"] as? JsonObject ?: return
                // Background receipts carry no declaration sequence. A planned destination is only
                // a reference until a successful receipt actually identifies the produced file.
                val automated = (event.data["automation"] as? JsonPrimitive)?.booleanOrNull == true
                val artifactTool = isLocalArtifactTool(name)
                for (key in LOCAL_FILE_KEYS) {
                    if (key == "path" && name.lowercase() in LOCAL_DIRECTORY_PATH_TOOLS) continue
                    val path = (args[key] as? JsonPrimitive)?.contentOrNull
                    remember(path, !automated && (artifactTool || key in LOCAL_ARTIFACT_PATH_KEYS))
                }
            }
            "tool/result", "subagent/tool-result" -> {
                if (result == null) {
                    if (event.type == "tool/result") {
                        val seq = (event.data["tool_declared_sequence"] as? JsonPrimitive)?.longOrNull
                            ?: rows.singleOrNull { it.role == "tool" }?.toolDeclaredSequence
                        val call = seq?.let(tools::get)
                        if (seq != null && call?.declaration == true) {
                            // Only downgrade this attempt. Other successes for the path remain valid.
                            tools[seq] = call.copy(paths = call.paths.mapValues { false })
                        }
                        val failed = rows.filter { it.role == "tool" }.mapTo(hashSetOf()) { it.id }
                        if (failed.isNotEmpty()) tools[event.sequence] = ToolRefs(emptyMap(), failed, false, null)
                    }
                    return
                }
                for (path in result.keys) paths[path] = true
                val name = (event.data["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val text = (event.data["content"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                webResultPath(name, text)?.takeIf(::isSafeLocalArtifactPath)?.let { paths[it] = true }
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
            tools[event.sequence] = ToolRefs(
                paths, rows.filter { it.role == "tool" }.mapTo(hashSetOf()) { it.id },
                declaration = event.type == "tool/call", versions = result,
            )
        }
    }

    private fun orderedPaths(): Order {
        val artifacts = mutableMapOf<String, Long>()
        val involved = legacy.toMutableMap()
        fun add(path: String, artifact: Boolean, sequence: Long) {
            val target = if (artifact) artifacts else involved
            target[path] = maxOf(target[path] ?: Long.MIN_VALUE, sequence)
        }
        val labels = legacy.keys.associateWith { it.substringAfterLast('/') }.toMutableMap()
        for (refs in messages.values) for ((path, label) in refs.paths) {
            add(path, refs.artifact, refs.sequence)
            if (!refs.artifact) labels[path] = label
        }
        for ((seq, tool) in tools) for ((path, artifact) in tool.paths) add(path, artifact, seq)
        involved.keys.removeAll(artifacts.keys)
        fun sorted(paths: Map<String, Long>) = paths.entries
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
            .map { it.key }
        val versions = buildMap {
            for ((path, sequence) in artifacts) tools[sequence]?.versions?.get(path)?.let { put(path, it) }
        }
        return Order(sorted(artifacts), sorted(involved), labels, versions)
    }

    fun snapshot(fileAt: (String) -> LocalWorkspaceFile?): LocalConversationFiles {
        val paths = order ?: orderedPaths().also { order = it }
        val labels = mutableMapOf<String, String>()
        val versions = mutableMapOf<String, String>()
        fun resolve(path: String): LocalWorkspaceFile? {
            val file = fileAt(path) ?: return null
            paths.attachmentNames[path]?.let { labels[file.path] = it }
            paths.versions[path]?.let { versions[file.path] = it }
            return file
        }
        return LocalConversationFiles(
            paths.artifacts.mapNotNull(::resolve), paths.involved.mapNotNull(::resolve), labels, versions,
        )
    }
}

/** Only the producer's header is a receipt; fetched content and JSON previews are untrusted. */
private fun webResultPath(name: String, content: String): String? = when (name) {
    "download_file" -> content.lineSequence().first().takeIf { it.startsWith("下载完成：") }
        ?.removePrefix("下载完成：")
    "json_query" -> content.lineSequence().first()
        .takeIf { it.startsWith("JSON 查询结果过大，完整结果已保存：.dsh/queries/") }
        ?.substringAfter("完整结果已保存：")
    "web_fetch" -> {
        val lines = content.lineSequence().take(5).toList()
        lines.getOrNull(4)?.takeIf {
            it.startsWith("工作区文件：.dsh/fetches/") &&
                (lines[3].startsWith("完整抓取内容已落盘") || lines[3].startsWith("响应超过本次 max_bytes"))
        }?.removePrefix("工作区文件：")
    }
    else -> null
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

private val ATTACHMENT_PATH = Regex("""(?m)^\s*-[^\n]*→\s*([^\r\n]+)（""")
private val LOCAL_SEARCH_RESULT = Regex("""^([^:\r\n]+):\d+:""")
