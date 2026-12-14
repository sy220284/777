package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.session.LocalSessionEventLog
import com.labteto.dshmobile.local.session.localConversationFiles
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.work.LocalTodoItem
import com.labteto.dshmobile.local.work.projectLocalWorkHistoryPage
import com.labteto.dshmobile.local.work.projectRequirementEvidenceLinks
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkspaceOriginHistoryProjectionTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun historyAndLinkedRequirementSurviveASecondWriteToTheSameFile() {
        val path = "报告/正文.md"
        val log = LocalSessionEventLog(temp.root.resolve("events.jsonl"), Json)
        val first = "a".repeat(64)
        val second = "b".repeat(64)
        val atLink = "c".repeat(64)
        fun write(id: String, digest: String?) = log.append("tool/result", buildJsonObject {
            put("name", "write_file")
            put("id", id)
            put("execution_id", "run-$id")
            put("content", "已写入 $path（9 字节）")
            if (digest != null) {
                put("artifact_path", path)
                put("artifact_sha256", digest)
            }
        })
        try {
            val legacy = write("legacy", null)
            val one = write("first", first)
            val evidence = log.append("work/requirement-evidence", buildJsonObject {
                put("requirement_index", 0)
                put("requirement", "整理报告")
                put("origin_sequence", one.sequence)
                put("source_call_id", "first")
                put("artifact_path", path)
                put("sha256", atLink)
            })
            val two = write("second", second)
            val records = projectLocalWorkHistoryPage(log, null).records
            val events = log.snapshot()
            val latest = localConversationFiles(events.asSequence()) { LocalWorkspaceFile(it, 9, 1) }
            val link = projectRequirementEvidenceLinks(events, listOf(LocalTodoItem("整理报告", "done"))).single()
            val selected = records.map { workspaceArtifactOrigin("s", it.artifacts.single()) }
            val attached = workspaceEvidenceOrigin("s", link)
            assertEquals(listOf(two.sequence, one.sequence, legacy.sequence), selected.map { it.artifactSequence })
            assertEquals(listOf("run-second", "run-first", "run-legacy"), selected.map { it.sourceExecutionId })
            assertEquals(one.sequence, attached.artifactSequence)
            assertEquals(evidence.sequence, attached.linkSequence)
            assertEquals(mapOf(path to second), latest.versionsAtCreation)
            assertEquals(listOf(second, first, null, atLink), (selected + attached).map {
                workspacePreviewVersion("s", path, it, latest.versionsAtCreation)
            })
        } finally { log.close() }
    }
}
