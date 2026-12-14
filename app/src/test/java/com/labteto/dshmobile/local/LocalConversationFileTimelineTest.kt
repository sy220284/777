package com.labteto.dshmobile.local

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
}
