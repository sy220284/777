package com.labteto.dshmobile.ui.screens.local

import androidx.compose.runtime.saveable.SaverScope
import com.labteto.dshmobile.local.presentation.LocalArtifactUiItem
import com.labteto.dshmobile.local.work.LocalRequirementEvidenceLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceFileOriginTest {
    private val path = "报告/正文.md"
    private val latest = mapOf(path to "b".repeat(64))

    @Test fun earlierWriteKeepsItsOwnReceiptAndNeverBorrowsFromTheCurrentPath() {
        val selected = workspaceArtifactOrigin("s", LocalArtifactUiItem(
            path, "file", "first", 13, versionAtCreation = "a".repeat(64),
            versionNow = latest.getValue(path), sourceExecutionId = "run-1",
        ))
        assertEquals("first", selected.sourceCallId)
        assertEquals("run-1", selected.sourceExecutionId)
        assertEquals(13L, selected.artifactSequence)
        assertTrue(selected.matches("s", path))
        assertFalse(selected.matches("other", path))
        assertFalse(selected.matches("s", "other.md"))
        assertEquals("a".repeat(64), workspacePreviewVersion("s", path, selected, latest))
        assertEquals("b".repeat(64), workspacePreviewVersion("s", path, null, latest))
        assertNull(workspacePreviewVersion("other", path, selected, latest))
        assertNull(workspacePreviewVersion("s", path, selected.copy(versionAtSource = null), latest))
        assertEquals("工作记录 #13 · 生成时版本：未记录 · 预览为当前文件", workspaceVersionLabel(selected, null))
        assertNull(workspaceVersionLabel(null, null))
    }

    @Test fun evidenceUsesTheSelectedLinkNotTheCurrentObservation() {
        val link = LocalRequirementEvidenceLink(0, "报告", path, 8, "old", "c".repeat(64), 11, latest.getValue(path))
        val selected = workspaceEvidenceOrigin("s", link)
        assertEquals(11L, selected.linkSequence)
        assertEquals(8L, selected.artifactSequence)
        assertEquals(link.versionAtLink, workspacePreviewVersion("s", path, selected, latest))
        assertEquals("需求关联 #11 · 原记录 #8 · 关联时版本：cccccccccccc… · 预览为当前文件",
            workspaceVersionLabel(selected, selected.versionAtSource))
    }

    @Test fun restorationRetainsNullableFieldsAndRejectsAnIncompleteEnvelope() {
        val scope = object : SaverScope { override fun canBeSaved(value: Any): Boolean = true }
        val saver = workspaceFileOriginSaver
        val old = WorkspaceFileOrigin("s", path, 5, null, null)
        for (origin in listOf(old, old.copy(sourceCallId = "id", linkSequence = 7, versionAtSource = "a".repeat(64)),
            old.copy(sourceCallId = "id", sourceExecutionId = "execution"))) {
            val saved = with(saver) { scope.save(origin) }!!
            assertEquals(origin, saver.restore(saved))
        }
        assertNull(with(saver) { scope.save(null) })
        assertNull(saver.restore(listOf("s", path)))
    }
}
