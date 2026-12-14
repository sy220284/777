package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.files.LocalWorkspace
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.session.LOCAL_QUEUED_USER_TIMELINE_ACTION
import com.labteto.dshmobile.local.session.LocalConversationFileIndex
import com.labteto.dshmobile.local.session.LocalConversationFilesCoordinator
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.local.session.LocalMessageBlock
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import com.labteto.dshmobile.local.session.encodeQueuedUserTranscriptDelta
import com.labteto.dshmobile.local.session.encodeTranscriptMessages
import com.labteto.dshmobile.local.session.localConversationFiles
import com.labteto.dshmobile.local.session.projectSessionTranscriptTail
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.work.localWorkArtifactFileVersion
import com.labteto.dshmobile.local.work.projectLocalWorkArtifacts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalConversationFileTimelineTest {
    @get:Rule val temp = TemporaryFolder()
    private fun user(id: String, vararg paths: String) = LocalHarnessMessage(
        id, "user", "正文", createdAt = 1,
        blocks = paths.map { LocalMessageBlock.File(it, "text/plain", it, 1) },
    )
    private fun transcript(vararg rows: LocalHarnessMessage) = buildJsonObject {
        put("transcript", encodeTranscriptMessages(rows.toList()))
    }
    private fun delta(id: String, message: LocalHarnessMessage?) = buildJsonObject {
        put("action", LOCAL_QUEUED_USER_TIMELINE_ACTION)
        put("transcript_delta", encodeQueuedUserTranscriptDelta(id, message))
    }
    private fun event(seq: Long, type: String, data: JsonObject) = LocalSessionEventLog.Event(seq, type, seq, data)
    private fun file(path: String) = LocalWorkspaceFile(path, 1L, 1L)
    private fun tool(path: String) = buildJsonObject {
        put("id", "reused-id")
        put("name", "present")
        put("arguments", buildJsonObject { put("path", path) })
    }

    @Test fun workRewriteKeepsOnlyRetainedToolDeclarationsAndCurrentAttachments() {
        val kept = user("a", "shared.txt")
        val held = LocalHarnessMessage("tool-a", "tool", "完成", toolName = "present",
            createdAt = 2, toolCallId = "reused-id", toolDeclaredSequence = 2L)
        val events = listOf(
            event(1, "user/message", transcript(kept)),
            event(2, "tool/call", tool("retained.txt")),
            event(3, "tool/result", transcript(held)),
            event(4, "user/message", transcript(user("discarded", "future.txt"))),
            event(5, "tool/call", tool("future-output.txt")),
            event(6, "work/active-transcript", transcript(kept, held)),
        )
        val files = localConversationFiles(events.asSequence(), ::file)
        assertEquals(listOf("retained.txt"), files.artifacts.map { it.path })
        assertEquals(listOf("shared.txt"), files.involved.map { it.path })
    }

    @Test fun fullQueuedSnapshotAndDeltasKeepSharedReferencesAndPreserveDetachedCopies() {
        val index = LocalConversationFileIndex()
        index.apply(event(1, "user/message", transcript(user("ignored", "starting.txt"))))
        index.apply(event(2, LOCAL_AGENT_INBOX_EVENT_TYPE, buildJsonObject {
            put("action", LOCAL_QUEUED_USER_TIMELINE_ACTION)
            put("transcript", encodeTranscriptMessages(listOf(user("a", "shared.txt"), user("b", "shared.txt", "b.txt"))))
        }))
        val fork = index.copy()
        fork.apply(event(3, LOCAL_AGENT_INBOX_EVENT_TYPE, delta("b", user("b", "new.txt"))))
        fork.apply(event(4, LOCAL_AGENT_INBOX_EVENT_TYPE, delta("missing", user("missing", "ghost.txt"))))
        assertEquals(setOf("shared.txt", "new.txt"), fork.snapshot(::file).involved.map { it.path }.toSet())
        fork.apply(event(5, LOCAL_AGENT_INBOX_EVENT_TYPE, delta("a", null)))
        assertEquals(listOf("new.txt"), fork.snapshot(::file).involved.map { it.path })
        assertEquals(setOf("shared.txt", "b.txt"), index.snapshot(::file).involved.map { it.path }.toSet())
    }

    @Test fun coldAndWarmIndexesMatchMainTimelineAfterEveryChangeWithoutDeletingSharedBytes() {
        val root = temp.newFolder()
        val source = root.resolve("shared.txt").apply { writeText("保留原件") }
        val log = LocalSessionEventLog(root.resolve("stream.jsonl"), Json)
        fun coordinator() = LocalConversationFilesCoordinator(
            workspaceFilesProvider = { error("cannot scan workspace") },
            workspaceFileAt = ::file, previewWorkspaceFile = { error("cannot open preview") },
            eventLogFor = { id -> assertEquals("a", id); log },
        )
        val warm = coordinator()
        fun append(type: String, data: JsonObject) {
            log.append(type, data)
            val active = projectSessionTranscriptTail(emptyList(), log.snapshot(), -1L).messages
            val expected = active.flatMap { it.blocks.filterIsInstance<LocalMessageBlock.File>() }
                .map { it.relativePath }.toSet()
            val files = warm.conversationFiles("a")
            assertEquals(expected, files.involved.map { it.path }.toSet())
            assertEquals(files, coordinator().conversationFiles("a"))
            assertEquals(files, warm.conversationFiles("a"))
        }
        try {
            append("user/message", transcript(user("first", "shared.txt")))
            append(LOCAL_AGENT_INBOX_EVENT_TYPE, transcript(user("queue", "shared.txt", "old.txt")))
            append(LOCAL_AGENT_INBOX_EVENT_TYPE, delta("queue", user("queue", "edited.txt")))
            append(LOCAL_AGENT_INBOX_EVENT_TYPE, delta("queue", null))
            append("work/active-transcript", transcript())
            append("user/message", transcript(user("new-id", "final.txt")))
            assertEquals("保留原件", source.readText())
        } finally { log.close() }
    }

    @Test fun removingAQueuedReferenceDoesNotRemoveAnIndependentToolOutputAtTheSamePath() {
        val index = LocalConversationFileIndex()
        index.apply(event(1, LOCAL_AGENT_INBOX_EVENT_TYPE, transcript(user("q", "shared.txt"))))
        index.apply(event(2, "tool/call", tool("shared.txt")))
        index.apply(event(3, LOCAL_AGENT_INBOX_EVENT_TYPE, delta("q", null)))
        assertEquals(listOf("shared.txt"), index.snapshot(::file).artifacts.map { it.path })
        assertTrue(index.snapshot(::file).involved.isEmpty())
        index.apply(event(4, "work/active-transcript", transcript(user("new", "shared.txt"))))
        assertTrue(index.snapshot(::file).artifacts.isEmpty())
        assertEquals(listOf("shared.txt"), index.snapshot(::file).involved.map { it.path })
    }

    @Test fun legacyOuterPathsRemainOwnedByTheMessageAndCannotSurviveItsRemoval() {
        val index = LocalConversationFileIndex()
        index.apply(event(1, "user/message", buildJsonObject {
            put("transcript", encodeTranscriptMessages(listOf(user("old"))))
            put("content", "- 文件：旧稿 → legacy.md（1 B）")
        }))
        assertEquals(listOf("legacy.md"), index.snapshot(::file).involved.map { it.path })
        index.apply(event(2, LOCAL_AGENT_INBOX_EVENT_TYPE, delta("old", null)))
        assertTrue(index.snapshot(::file).isEmpty)
    }

    @Test fun aReplacementReleasesOnlyItsOriginalImageNotAUserReferenceToTheSameBytes() {
        val artifact = LocalHarnessMessage("answer", "assistant", "图片", createdAt = 2,
            blocks = listOf(LocalMessageBlock.Image("image.png", "image/png", "image.png", 3)))
        val index = LocalConversationFileIndex()
        index.apply(event(1, "user/message", transcript(user("a", "image.png"))))
        index.apply(event(2, "assistant/message", transcript(artifact)))
        assertEquals(listOf("image.png"), index.snapshot(::file).artifacts.map { it.path })
        index.apply(event(3, "assistant/message", buildJsonObject {
            put("replaces", "answer")
            put("transcript", encodeTranscriptMessages(listOf(artifact.copy(id = "new", blocks = emptyList()))))
        }))
        assertTrue(index.snapshot(::file).artifacts.isEmpty())
        assertEquals(listOf("image.png"), index.snapshot(::file).involved.map { it.path })
    }

    @Test fun aResetDuringResolutionCannotPublishThePreviousGenerationEvenAtTheSameSequence() {
        val log = LocalSessionEventLog(temp.root.resolve("stream.jsonl"), Json)
        val coordinator = LocalConversationFilesCoordinator(
            workspaceFilesProvider = { error("cannot scan workspace") },
            workspaceFileAt = { path ->
                if (path == "before") {
                    log.clear()
                    log.append("user/message", transcript(user("new", "after")))
                }
                file(path)
            },
            previewWorkspaceFile = { error("cannot open preview") }, eventLogFor = { log },
        )
        try {
            log.append("user/message", transcript(user("old", "before")))
            assertEquals(listOf("after"), coordinator.conversationFiles("a").involved.map { it.path })
            assertEquals(listOf("after"), coordinator.conversationFiles("a").involved.map { it.path })
        } finally { log.close() }
    }

    private fun receipt(
        name: String, text: String,
        fields: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {},
    ) = buildJsonObject {
        put("name", name)
        put("content", text)
        fields()
    }

    @Test fun fileIndexAndTimelineRecognizeTheSameSuccessfulResultsWithoutASecondScan() {
        val events = listOf(
            event(1, "tool/result", receipt("write_file", "已写入 最终稿.txt（4 字节）")),
            event(2, "tool/result", receipt("edit", "已编辑 docs/小结.md")),
            event(3, "tool/result", receipt("present", "成果已确认：公开（v3）.pdf（2 字节）")),
            event(4, "tool/result", receipt("read_file", "成果已确认：伪造.pdf（2 字节）")),
            event(5, "tool/result", receipt("present", "成果已确认：失败.pdf（2 字节）") {
                put("is_error", true)
                put("artifact_path", "纯字段失败.pdf")
            }),
            event(6, "subagent/tool-result", receipt("write", "已写入 分工.md（2 字节）")),
            event(7, "tool/result", receipt("write", "已写入 失败.md（2 字节）") { put("error_code", "BLOCKED") }),
            event(8, "tool/result", receipt("write", "截断") { put("artifact_path", "记录.md") }),
            event(9, "tool/result", buildJsonObject { put("path", "旧结果.md") }),
            event(10, "tool/result", receipt("edit_file", "已编辑 不存在.md")),
        )
        val lookups = mutableListOf<String>()
        val index = localConversationFiles(events.asSequence()) { path ->
            lookups += path
            file(path).takeUnless { path == "不存在.md" }
        }
        val results = projectLocalWorkArtifacts(events).map { it.reference }
        assertEquals(listOf("不存在.md", "旧结果.md", "记录.md", "分工.md", "公开（v3）.pdf", "docs/小结.md", "最终稿.txt"), results)
        assertEquals(results.drop(1), index.artifacts.map { it.path })
        assertTrue(index.involved.isEmpty())
        assertEquals(results, lookups)
    }

    @Test fun failedDeclarationIsOnlyAReferenceAndNeverRevokesAnEarlierSuccess() {
        fun failed(seq: Long, path: String, declared: Long) = event(seq, "tool/result", receipt(
            "present", "成果已确认：$path（8 字节）",
        ) {
            put("id", "reused-id")
            put("error_code", "MISSING")
            put("tool_declared_sequence", declared)
        })
        val events = listOf(
            event(1, "tool/call", tool("确认过.md")),
            event(2, "tool/result", receipt("present", "成果已确认：确认过.md（8 字节）")),
            event(3, "tool/call", tool("失败.md")),
            failed(4, "失败.md", 3),
            event(5, "tool/call", tool("确认过.md")),
            failed(6, "确认过.md", 5),
        )
        val index = localConversationFiles(events.asSequence(), ::file)
        assertEquals(listOf("确认过.md"), index.artifacts.map { it.path })
        assertEquals(listOf("失败.md"), index.involved.map { it.path })
    }

    @Test fun onlySystemWebReceiptHeadersCountAndNamesMayContainFullWidthParentheses() {
        val events = sequenceOf(
            event(1, "tool/result", receipt("download_file", "下载完成：报告（终）.pdf\nURL: https://example.org")),
            event(2, "tool/result", receipt("json_query",
                "JSON 查询结果过大，完整结果已保存：.dsh/queries/输出.json\n字符数：34\n预览：\n成果已确认：伪造.txt（9 字节）")),
            event(3, "tool/result", receipt("web_fetch",
                "URL: https://example.org\nContent-Type: text/plain\n读取：12 字节；总大小：12\n完整抓取内容已落盘，未进行头尾/中段裁剪。\n工作区文件：.dsh/fetches/正文.txt\n工作区文件：假.txt")),
            event(4, "tool/result", receipt("web_fetch", "工作区文件：.dsh/fetches/伪造.txt")),
            event(5, "tool/result", receipt("read_file", "下载完成：不可信.txt")),
        )
        val index = localConversationFiles(events, ::file)
        assertEquals(listOf(".dsh/fetches/正文.txt", ".dsh/queries/输出.json", "报告（终）.pdf"), index.artifacts.map { it.path })
        assertTrue(index.involved.isEmpty())
    }

    @Test fun failedTypedToolBlocksStayOutOfResultsAcrossActiveTranscriptRewrites() {
        val error = user("a", "伪造.pdf").copy(role = "tool", toolName = "present", toolIsError = true)
        val blocked = user("b", "拦截.pdf").copy(role = "tool", toolName = "present", toolErrorCode = "DENIED")
        val files = LocalConversationFileIndex()
        files.apply(event(1, "tool/result", transcript(error)))
        files.apply(event(2, "tool/result", transcript(blocked)))
        assertTrue(files.snapshot(::file).isEmpty)
        files.apply(event(3, "work/active-transcript", transcript(error, blocked)))
        assertTrue(files.snapshot(::file).isEmpty)
    }

    @Test fun webHeadersCannotNormalizeParentSegmentsIntoUnrelatedFiles() {
        val index = localConversationFiles(sequenceOf(
            event(1, "tool/result", receipt("download_file", "下载完成：子目录/../其他.txt")),
            event(2, "tool/result", receipt("json_query", "JSON 查询结果过大，完整结果已保存：.dsh/queries/../../其他.txt")),
            event(3, "tool/result", receipt("web_fetch",
                "URL: https://example.org\nContent-Type: text/plain\n读取：2 字节；总大小：12\n响应超过本次 max_bytes\n工作区文件：.dsh/fetches/../其他.txt")),
        )) { path -> error("invalid receipt resolved as $path") }
        assertTrue(index.isEmpty)
    }

    @Test fun childOutputRefreshesTheWarmIndexAndDoesNotLeakIntoTheRewrittenBranch() {
        val log = LocalSessionEventLog(temp.root.resolve("log.jsonl"), Json)
        val files = LocalConversationFilesCoordinator(
            workspaceFilesProvider = { error("no workspace scan") },
            workspaceFileAt = ::file, previewWorkspaceFile = { error("no preview") }, eventLogFor = { log },
        )
        try {
            val row = user("parent", "保留.pdf")
            log.append("user/message", transcript(row))
            assertEquals(listOf("保留.pdf"), files.conversationFiles("a").involved.map { it.path })
            log.append("subagent/tool-result", receipt("write_file", "已写入 分工.txt（9 字节）") {
                put("transcript", encodeTranscriptMessages(listOf(user("child", "不应混入.pdf"))))
            })
            assertEquals(listOf("分工.txt"), files.conversationFiles("a").artifacts.map { it.path })
            assertEquals(listOf("保留.pdf"), files.conversationFiles("a").involved.map { it.path })
            log.append("work/active-transcript", transcript(row))
            assertTrue(files.conversationFiles("a").artifacts.isEmpty())
            assertEquals(listOf("保留.pdf"), files.conversationFiles("a").involved.map { it.path })
        } finally { log.close() }
    }

    @Test fun attachmentLabelsFollowTheActiveMessageAndNeverBecomeLookupPaths() {
        val path = ".dsh/attachments/a-17.pdf"
        fun attached(id: String, label: String) =
            user(id).copy(blocks = listOf(LocalMessageBlock.File(path, "application/pdf", label, 9)))
        val index = LocalConversationFileIndex()
        index.apply(event(1, "user/message", transcript(attached("a", "原名.pdf"))))
        index.apply(event(2, LOCAL_AGENT_INBOX_EVENT_TYPE, transcript(attached("b", "目录\\新\n标题.pdf"))))
        val lookups = mutableListOf<String>()
        assertEquals(mapOf(path to "新标题.pdf"), index.snapshot { lookups += it; file(it) }.attachmentNames)
        assertEquals(listOf(path), lookups)
        assertTrue(index.snapshot { null }.attachmentNames.isEmpty())
        val fork = index.copy()
        fork.apply(event(3, LOCAL_AGENT_INBOX_EVENT_TYPE, delta("b", null)))
        assertEquals(mapOf(path to "原名.pdf"), fork.snapshot(::file).attachmentNames)
        assertEquals(mapOf(path to "新标题.pdf"), index.snapshot(::file).attachmentNames)
        fork.apply(event(4, "work/active-transcript", transcript()))
        assertTrue(fork.snapshot(::file).attachmentNames.isEmpty())
    }

    @Test fun latestUnversionedOutputDoesNotInheritAHashFromAnOlderFile() {
        val path = "共享.md"
        val index = LocalConversationFileIndex()
        val hash = "c".repeat(64)
        index.apply(event(1, "tool/result", receipt("write", "已写入 $path（1 字节）") {
            put("path", "其他.md")
            put("artifact_path", path)
            put("artifact_sha256", hash)
        }))
        assertEquals(mapOf(path to hash), index.snapshot(::file).versionsAtCreation)
        assertTrue(index.snapshot { null }.versionsAtCreation.isEmpty())
        index.apply(event(2, "tool/call", tool(path)))
        index.apply(event(3, "tool/result", receipt("present", "成果已确认：$path（8 字节）") {
            put("is_error", true)
            put("tool_declared_sequence", 2)
        }))
        assertEquals(mapOf(path to hash), index.snapshot(::file).versionsAtCreation)
        index.apply(event(4, "tool/result", receipt("edit_file", "已编辑 $path")))
        assertTrue(index.snapshot(::file).versionsAtCreation.isEmpty())
        index.apply(event(5, "tool/result", receipt("write", "截断") {
            put("artifact_path", path)
            put("artifact_sha256", "not-a-digest")
        }))
        assertTrue(index.snapshot(::file).versionsAtCreation.isEmpty())
    }

    @Test fun retainedToolBlockKeepsItsOriginalReceiptVersionAfterRewritingTheActiveTranscript() {
        val path = "复用.md"
        val index = LocalConversationFileIndex()
        val first = user("first", path).copy(role = "tool", toolName = "write_file")
        val last = first.copy(id = "last")
        fun result(seq: Long, row: LocalHarnessMessage, digit: String) =
            event(seq, "tool/result", receipt("write_file", "已写入 $path（4 字节）") {
                put("id", "reused-id")
                put("transcript", encodeTranscriptMessages(listOf(row)))
                put("artifact_path", path)
                put("artifact_sha256", digit.repeat(64))
            })
        index.apply(result(1, first, "1"))
        index.apply(result(2, last, "2"))
        assertEquals(mapOf(path to "2".repeat(64)), index.snapshot(::file).versionsAtCreation)
        index.apply(event(3, "work/active-transcript", transcript(first)))
        assertEquals(listOf(path), index.snapshot(::file).artifacts.map { it.path })
        assertEquals(mapOf(path to "1".repeat(64)), index.snapshot(::file).versionsAtCreation)
    }

    @Test fun errorMarkersOnLegacyToolRowsAndMalformedStatusOverrideSuccessText() {
        val failedRow = user("legacy", "legacy.md").copy(role = "tool", toolName = "present",
            toolErrorCode = "FAILED", toolDeclaredSequence = 1L)
        val events = listOf(
            event(1, "tool/call", tool("legacy.md")),
            event(2, "tool/result", receipt("present", "成果已确认：legacy.md（1 字节）") {
                put("transcript", encodeTranscriptMessages(listOf(failedRow)))
            }),
            event(3, "tool/result", receipt("write", "已写入 wrong.md（2 字节）") {
                put("is_error", buildJsonObject { put("code", "FAILED") })
            }),
            event(4, "tool/result", receipt("edit", "已编辑 bad.md") {
                put("error_code", buildJsonObject { put("message", "FAILED") })
            }),
        )
        val index = localConversationFiles(events.asSequence(), ::file)
        assertTrue(projectLocalWorkArtifacts(events).isEmpty())
        assertTrue(index.artifacts.isEmpty())
        assertEquals(listOf("legacy.md"), index.involved.map { it.path })
    }

    // Background calls/results have automation=true and no transcript or tool_declared_sequence.
    private fun backgroundCall(path: String, name: String = "present", key: String = "path") = buildJsonObject {
        put("id", "reused-id")
        put("name", name)
        put("arguments", buildJsonObject { put(key, path) })
        put("execution_started", false)
        put("automation", true)
    }

    @Test fun backgroundDeclarationNeverPresentsAFileJustBecauseItAlreadyExists() {
        val root = temp.newFolder()
        val workspace = LocalWorkspace(root)
        val paths = listOf("原稿.txt", "旧下载.txt", "旧导出.txt")
        paths.forEach { workspace.write(it, "原有内容") }
        val declarations = sequenceOf(
            event(1, "tool/call", backgroundCall(paths[0])),
            event(2, "tool/call", backgroundCall(paths[1], "download_file")),
            event(3, "tool/call", backgroundCall(paths[2], "export", "output_path")),
        )
        val snapshot = localConversationFiles(declarations, workspace::workspaceFileAt)
        assertTrue(snapshot.artifacts.isEmpty())
        assertEquals(paths.reversed(), snapshot.involved.map { it.path })
        assertTrue(paths.all { root.resolve(it).readText() == "原有内容" })
    }

    @Test fun failedBackgroundResultCannotHideAnEarlierReceiptWithTheSameCallId() {
        val path = "复用.md"
        val digest = "f".repeat(64)
        val events = listOf(
            event(1, "tool/result", receipt("write", "已写入 $path（1 字节）") {
                put("id", "reused-id")
                put("artifact_path", path)
                put("artifact_sha256", digest)
            }),
            event(2, "tool/call", backgroundCall(path)),
            event(3, "tool/result", receipt("present", "产物未获确认") {
                put("id", "reused-id")
                put("automation", true)
                put("is_error", true)
                put("error_code", "AUTOMATION_TOOL_ERROR")
            }),
        )
        val snapshot = localConversationFiles(events.asSequence(), ::file)
        assertEquals(listOf(path), snapshot.artifacts.map { it.path })
        assertEquals(mapOf(path to digest), snapshot.versionsAtCreation)
        assertEquals(1L, projectLocalWorkArtifacts(events).single().asOfSequence)
    }

    @Test fun successfulBackgroundReceiptPromotesOnlyTheActualFileAndItsVersionInBothIndexes() {
        val root = temp.newFolder()
        val workspace = LocalWorkspace(root)
        val path = "确认.md"
        workspace.write(path, "本地内容")
        val content = workspace.present(path)
        val version = checkNotNull(localWorkArtifactFileVersion(root, "present", content))
        val log = LocalSessionEventLog(temp.newFolder().resolve("events.jsonl"), Json)
        try {
            val files = LocalConversationFilesCoordinator(
                workspaceFilesProvider = { error("no workspace scan") },
                workspaceFileAt = workspace::workspaceFileAt, previewWorkspaceFile = { error("no preview") },
                eventLogFor = { log },
            )
            log.append("tool/call", backgroundCall(path))
            assertEquals(listOf(path), files.conversationFiles("s").involved.map { it.path })
            val result = log.append("tool/result", receipt("present", content) {
                put("id", "reused-id")
                put("automation", true)
                put("is_error", false)
                put("artifact_path", version.path)
                put("artifact_sha256", version.sha256)
                put("artifact_bytes", version.bytes)
            })
            val warm = files.conversationFiles("s")
            assertEquals(listOf(path), warm.artifacts.map { it.path })
            assertTrue(warm.involved.isEmpty())
            assertEquals(mapOf(path to version.sha256), warm.versionsAtCreation)
            assertEquals(warm, localConversationFiles(log.snapshot().asSequence(), workspace::workspaceFileAt))
            val item = projectLocalWorkArtifacts(log.snapshot()).single()
            assertEquals(result.sequence, item.asOfSequence)
            assertEquals(version.sha256, item.versionAtCreation)
        } finally { log.close() }
    }
}
