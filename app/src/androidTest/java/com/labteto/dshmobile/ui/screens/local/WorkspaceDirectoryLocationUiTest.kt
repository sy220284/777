package com.labteto.dshmobile.ui.screens.local

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.files.LocalWorkspaceDirectoryEntry
import com.labteto.dshmobile.local.files.LocalWorkspaceDirectoryPage
import com.labteto.dshmobile.local.session.LocalConversationFiles
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.tools.LocalWorkspaceFilePreview
import com.labteto.dshmobile.ui.theme.DshTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WorkspaceDirectoryLocationUiTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = LocalWorkspaceFile("项目/文稿.md", 12, 1)
    private val original = LocalWorkspaceDirectoryEntry(file.path, false, file.bytes, file.modifiedAt)
    private val calls = mutableListOf<Pair<String, Int>>()
    private fun waitFor(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
    private fun waitForLocation() = compose.waitUntil(5_000) {
        compose.onAllNodesWithTag("workspace_located_file").fetchSemanticsNodes().isNotEmpty()
    }

    private fun page(offset: Int) = LocalWorkspaceDirectoryPage(List(96) { i ->
        if (i + offset == 0) LocalWorkspaceDirectoryEntry("项目/子目录", true, 0, 1)
        else LocalWorkspaceDirectoryEntry("项目/文件${offset + i}.md", false, 1, 1)
    }, offset + 96)

    private fun locate(load: suspend (String, Int) -> LocalWorkspaceDirectoryPage) {
        compose.setContent {
            DshTheme {
                LocalWorkspaceFilesDialog(
                    mode = LocalFilesMode.CONVERSATION, sessionId = "s", initialFilePath = file.path,
                    workspacePath = context.filesDir.absolutePath,
                    loadWorkspace = { error("not a workspace search") },
                    loadConversation = { LocalConversationFiles(artifacts = listOf(file)) },
                    loadDirectoryPage = { parent, offset -> calls += parent to offset; load(parent, offset) },
                    loadPreview = { LocalWorkspaceFilePreview(file, "随附文件正文") },
                    onDismiss = { error("must return to preview") },
                )
            }
        }
        waitFor("随附文件正文")
        compose.onNodeWithText("所在目录").performClick()
    }

    @Test fun secondPageIsLocatedWithoutManualScrollingAndBackReturnsToTheSourcePreview() {
        locate { _, offset ->
            if (offset == 0) page(offset)
            else LocalWorkspaceDirectoryPage(listOf(original), null)
        }
        waitForLocation()
        compose.onNodeWithText("文稿.md").assertExists()
        compose.onNodeWithContentDescription(context.getString(R.string.local_files_back_to_files)).performClick()
        waitFor("随附文件正文")
        compose.runOnIdle { assertEquals(listOf("项目" to 0, "项目" to 96), calls) }
    }

    @Test fun boundedLocationWaitsForAnotherClickAndRetryResumesOnlyTheFailedWindow() {
        var fail = true
        locate { _, offset ->
            if (offset < 288) page(offset)
            else if (fail) {
                fail = false
                error("目录读取中断")
            } else LocalWorkspaceDirectoryPage(listOf(original), null)
        }
        waitFor("继续定位")
        compose.onNodeWithTag("workspace_located_file").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(0, 96, 192), calls.map { it.second }) }
        compose.onNodeWithText("继续定位").performClick()
        waitFor("暂时无法定位：目录读取中断")
        compose.onNodeWithTag("workspace_located_file").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.common_retry)).performClick()
        waitForLocation()
        compose.runOnIdle { assertEquals(listOf(0, 96, 192, 288, 288), calls.map { it.second }) }
    }

    @Test fun enteringAnotherDirectoryCancelsTheOldLocationAndCannotPublishALatePage() {
        val started = CompletableDeferred<Unit>()
        val delayed = CompletableDeferred<Unit>()
        val completed = CompletableDeferred<Unit>()
        try {
            locate { parent, offset ->
                when {
                    parent == "项目/子目录" -> LocalWorkspaceDirectoryPage(
                        listOf(LocalWorkspaceDirectoryEntry("项目/子目录/新.md", false, 1, 1)), null,
                    )
                    offset < 288 -> page(offset)
                    else -> {
                        started.complete(Unit)
                        try { withContext(NonCancellable) { delayed.await() } }
                        finally { completed.complete(Unit) }
                        LocalWorkspaceDirectoryPage(listOf(original), 384)
                    }
                }
            }
            waitFor("继续定位")
            compose.onNodeWithText("继续定位").performClick()
            compose.waitUntil(5_000) { started.isCompleted }
            compose.onNodeWithText("子目录").performClick()
            waitFor("新.md")
            delayed.complete(Unit)
            compose.waitUntil(5_000) { completed.isCompleted }
            compose.onNodeWithText("新.md").assertExists()
            compose.onNodeWithTag("workspace_located_file").assertDoesNotExist()
            compose.runOnIdle {
                assertEquals(listOf("项目" to 0, "项目" to 96, "项目" to 192, "项目" to 288, "项目/子目录" to 0), calls)
            }
        } finally { delayed.complete(Unit) }
    }
    @Test fun exhaustedDirectoryDoesNotMarkASameNamedFolderAsTheFile() {
        locate { _, _ -> LocalWorkspaceDirectoryPage(listOf(original.copy(isDirectory = true)), null) }
        waitFor("当前目录未找到原文件，它可能已移动或删除。")
        compose.onNodeWithTag("workspace_located_file").assertDoesNotExist()
        compose.onNodeWithText("继续定位").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("项目" to 0), calls) }
    }
}
