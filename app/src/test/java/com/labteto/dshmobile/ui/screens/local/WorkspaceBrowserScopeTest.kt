package com.labteto.dshmobile.ui.screens.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceBrowserScopeTest {
    private val workspace = WorkspaceBrowserFrame(LocalFilesMode.WORKSPACE)
    private val conversation = WorkspaceBrowserFrame(LocalFilesMode.CONVERSATION)

    @Test fun backReturnsThroughTheExactSourceAndNeverAddsAnotherBrowserRoot() {
        val nested = workspace.openConversation()
        assertEquals(LocalFilesMode.CONVERSATION, nested.mode)
        val located = nested.locate("交付成果/本周/记录.md")
        assertEquals(LocalFilesMode.WORKSPACE, located.mode)
        assertEquals("交付成果/本周", located.directory)
        assertEquals(1, located.section)
        assertEquals(located, located.locate("任务/其他.md"))
        assertEquals(located, located.openConversation())
        assertEquals(nested, located.parent())
        assertEquals(workspace, nested.parent())
        assertNull(workspace.parent())
        assertNull(conversation.parent())
        assertEquals(conversation, conversation.locate("任务/项目/草稿.md").parent())
        assertEquals(workspace, workspace.locate("草稿.md").parent())
    }

    @Test fun locatingUsesTheRealParentAndRejectsUntrustedOrPrivatePaths() {
        for ((path, section) in mapOf(
            "任务/文件" to 0, "交付成果/文件" to 1, "任务外/文件" to 2, "根文件" to 2,
            ".dsh/attachments/文件" to 2,
        )) {
            val frame = conversation.locate(path)
            assertEquals(path.substringBeforeLast('/', ""), frame.directory)
            assertEquals(section, frame.section)
            assertTrue(frame.returnsToSource(frame.directory))
            assertFalse(frame.returnsToSource((frame.directory + "/子目录").trimStart('/')))
        }
        for (path in listOf("", "/sdcard/x", "../x", "a/../b", "a//b", ".adsh/x", "a\\b", "file:x", "a\nb")) {
            assertEquals(path, conversation, conversation.locate(path))
        }
    }

    @Test fun restorationRequiresTheSameSessionWorkspaceModeAndEntry() {
        val owner = WorkspaceBrowserOwner(LocalFilesMode.WORKSPACE, "a", "folder", 42)
        val frame = workspace.openConversation().locate("项目/结论.txt")
        val saved = owner.encode(frame)
        assertEquals(frame, owner.restore(saved))
        assertNull(owner.copy(sessionId = "b").restore(saved))
        assertNull(owner.copy(workspacePath = "other").restore(saved))
        assertNull(owner.copy(entryRequest = 43).restore(saved))
        assertNull(owner.copy(origin = LocalFilesMode.CONVERSATION).restore(saved))
        assertNull(owner.restore(saved.dropLast(1) + "../untrusted"))
    }

    @Test fun attachmentNameIsASearchAliasAndNotASecondPath() {
        val path = ".dsh/attachments/d6724.bin"
        val names = mapOf(path to "随附资料.PDF")
        assertTrue(workspaceConversationMatch(path, "资料.pdf", names))
        assertTrue(workspaceConversationMatch(path, "D6724", names))
        assertTrue(workspaceConversationMatch(path, "", names))
        assertFalse(workspaceConversationMatch("other/d6724.bin", "随附", names))
        assertFalse(workspaceConversationMatch(path, "随附", emptyMap()))
    }

    @Test fun anEmptyFilterAndVirtualRootCannotEraseSelectionsFromOtherFolders() {
        val selected = listOf("任务/a.md", "任务/readme.md", "其他/b.pdf")
        val available = setOf("任务/readme.md")
        assertEquals(selected, retainedWorkspaceFiles(selected, emptySet(), true, workspace.mode, -1, ""))
        assertEquals(selected, retainedWorkspaceFiles(selected, available, false, workspace.mode, 0, "任务"))
        assertEquals(listOf("任务/readme.md", "其他/b.pdf"),
            retainedWorkspaceFiles(selected, available, true, workspace.mode, 0, "任务"))
        assertEquals(listOf("任务/readme.md"),
            retainedWorkspaceFiles(selected, available, true, conversation.mode, 1, ""))
    }
}
