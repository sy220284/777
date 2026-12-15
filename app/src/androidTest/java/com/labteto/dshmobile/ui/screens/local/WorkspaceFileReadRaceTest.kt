package com.labteto.dshmobile.ui.screens.local

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.files.LocalWorkspaceDirectoryEntry
import com.labteto.dshmobile.local.files.LocalWorkspaceDirectoryPage
import com.labteto.dshmobile.local.files.LocalWorkspaceFileChange
import com.labteto.dshmobile.local.files.LocalWorkspaceChangeKind
import com.labteto.dshmobile.local.files.LocalWorkspaceSearchPage
import com.labteto.dshmobile.local.session.LocalConversationFiles
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.tools.LocalWorkspaceFilePreview
import com.labteto.dshmobile.ui.theme.DshTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WorkspaceFileReadRaceTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = LocalWorkspaceFile("任务/原稿.md", 10, 1)

    private fun waitFor(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun assertTransfersHidden() {
        compose.onNodeWithText(context.getString(R.string.local_files_share_one)).assertDoesNotExist()
        compose.onNodeWithText("保存到下载").assertDoesNotExist()
    }

    @Test fun typingDuringFirstConversationReadFiltersTheSingleCompletedSnapshot() {
        val pending = CompletableDeferred<LocalConversationFiles>()
        var reads = 0
        compose.setContent {
            DshTheme {
                LocalWorkspaceFilesDialog(
                    mode = LocalFilesMode.CONVERSATION, sessionId = "current",
                    workspacePath = context.filesDir.absolutePath,
                    loadWorkspace = { error("no scan") },
                    loadConversation = { reads++; pending.await() },
                    loadPreview = { error("not requested") }, onDismiss = {},
                )
            }
        }
        compose.runOnIdle { assertEquals(1, reads) }
        compose.onNode(hasSetTextAction()).performTextInput("原稿")
        pending.complete(LocalConversationFiles(artifacts = listOf(file, file.copy(path = "任务/其他.md"))))
        waitFor("原稿.md")
        compose.onNodeWithText("其他.md").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextClearance()
        waitFor("其他.md")
        compose.runOnIdle { assertEquals(1, reads) }
    }

    @Test fun clearingOrBackingOutDuringSlowReadsKeepsOnlyTheCurrentFolder() {
        val oldFolder = CompletableDeferred<Unit>()
        val oldSearch = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        var folders = 0
        var searches = 0
        try {
            compose.setContent {
                DshTheme {
                    LocalWorkspaceFilesDialog(
                        mode = LocalFilesMode.WORKSPACE, sessionId = "current",
                        workspacePath = context.filesDir.absolutePath,
                        loadWorkspace = { error("no global scan") },
                        loadDirectoryPage = { path, offset ->
                            assertEquals("任务", path)
                            assertEquals(0, offset)
                            val old = ++folders == 1
                            if (old) withContext(NonCancellable) { oldFolder.await() }
                            val name = if (old) "任务/旧目录.md" else file.path
                            LocalWorkspaceDirectoryPage(listOf(LocalWorkspaceDirectoryEntry(name, false, 1, 1)), null)
                        },
                        loadSearchPage = { _, _ ->
                            searches++
                            started.complete(Unit)
                            withContext(NonCancellable) { oldSearch.await() }
                            LocalWorkspaceSearchPage(listOf(file.copy(path = "任务/迟到.md")), null)
                        },
                        loadConversation = { error("not a conversation") },
                        loadPreview = { error("not requested") }, onDismiss = { error("not the root") },
                    )
                }
            }
            compose.onNodeWithText(context.getString(R.string.local_workspace_tasks)).performClick()
            compose.onNode(hasSetTextAction()).performTextInput("迟到")
            compose.waitUntil(5_000) { started.isCompleted }
            compose.onNode(hasSetTextAction()).performTextClearance()
            waitFor("原稿.md")
            oldFolder.complete(Unit)
            oldSearch.complete(Unit)
            compose.waitForIdle()
            compose.onNodeWithText("旧目录.md").assertDoesNotExist()
            compose.onNodeWithText("迟到.md").assertDoesNotExist()
            compose.runOnIdle { assertEquals(1, searches); assertEquals(2, folders) }
            compose.onNode(hasSetTextAction()).performTextInput("撤销")
            compose.onNodeWithContentDescription(context.getString(R.string.local_files_back_to_files)).performClick()
            waitFor("原稿.md")
            compose.runOnIdle { assertEquals(3, folders) }
        } finally {
            oldFolder.complete(Unit)
            oldSearch.complete(Unit)
        }
    }

    @Test fun changedPageCannotBeSavedOrSharedWhileReadingOrAfterItFails() {
        val next = CompletableDeferred<LocalWorkspaceFilePreview>()
        val started = CompletableDeferred<Unit>()
        var reads = 0
        var exports = 0
        compose.setContent {
            DshTheme {
                LocalWorkspaceFilesDialog(
                    mode = LocalFilesMode.CONVERSATION, sessionId = "current",
                    workspacePath = context.filesDir.absolutePath, initialFilePath = file.path,
                    loadWorkspace = { error("no scan") },
                    loadConversation = { LocalConversationFiles(artifacts = listOf(file)) },
                    loadPreview = {
                        if (++reads == 1) LocalWorkspaceFilePreview(file, "第一页", true, nextOffset = 2)
                        else LocalWorkspaceFilePreview(file.copy(modifiedAt = 2), "已重新读取")
                    },
                    loadPreviewPage = { _, offset ->
                        if (offset == 2L) { started.complete(Unit); next.await() }
                        else LocalWorkspaceFilePreview(file.copy(modifiedAt = 2), "同长度但已改写")
                    },
                    saveToDownloads = { exports++; "not expected" }, onDismiss = {},
                )
            }
        }
        waitFor("继续阅读")
        compose.onNodeWithText("继续阅读").performClick()
        compose.waitUntil(5_000) { started.isCompleted }
        assertTransfersHidden()
        next.complete(LocalWorkspaceFilePreview(file.copy(modifiedAt = 2), "第二页", offset = 2))
        waitFor(context.getString(R.string.common_retry))
        assertTransfersHidden()
        compose.onNodeWithText(context.getString(R.string.common_retry)).performClick()
        waitFor("已重新读取")
        compose.onNodeWithText("保存到下载").performClick()
        waitFor(context.getString(R.string.common_retry))
        assertTransfersHidden()
        compose.runOnIdle { assertEquals(0, exports); assertEquals(2, reads) }
    }

    @Test fun conversationPreviewIsInvalidatedWhenItsFileChanges() {
        val events = MutableSharedFlow<LocalWorkspaceFileChange>(extraBufferCapacity = 1)
        compose.setContent {
            DshTheme {
                LocalWorkspaceFilesDialog(
                    mode = LocalFilesMode.CONVERSATION, sessionId = "current",
                    workspacePath = context.filesDir.absolutePath, initialFilePath = file.path,
                    loadWorkspace = { error("no scan") },
                    observeChanges = { paths -> assertEquals(listOf(file.path), paths); events },
                    loadConversation = { LocalConversationFiles(artifacts = listOf(file)) },
                    loadPreview = { LocalWorkspaceFilePreview(file, "原文") }, onDismiss = {},
                )
            }
        }
        waitFor("原文")
        compose.waitUntil(5_000) { events.subscriptionCount.value > 0 }
        compose.runOnIdle { check(events.tryEmit(LocalWorkspaceFileChange(file.path, LocalWorkspaceChangeKind.UPDATED))) }
        waitFor(context.getString(R.string.common_retry))
        assertTransfersHidden()
        compose.onNodeWithText("原文").assertDoesNotExist()
    }
}
