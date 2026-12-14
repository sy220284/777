package com.labteto.dshmobile.ui.screens.local

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.files.LocalWorkspaceDirectoryEntry
import com.labteto.dshmobile.local.session.LocalConversationFiles
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.tools.LocalWorkspaceFilePreview
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WorkspaceBrowserScopeUiTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun waitFor(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
    private fun waitForLocation() = compose.waitUntil(5_000) {
        compose.onAllNodesWithTag("workspace_located_file").fetchSemanticsNodes().isNotEmpty()
    }
    private fun backToFiles() {
        compose.onNodeWithContentDescription(context.getString(R.string.local_files_back_to_files)).performClick()
    }
    private fun back() {
        compose.onNodeWithContentDescription(context.getString(R.string.local_files_back)).performClick()
    }

    @Test fun workspaceConversationSearchAndFolderBackShareOneFileAndKeepTheLabel() {
        val file = LocalWorkspaceFile(".dsh/attachments/d6724.pdf", 12, 1)
        val label = "审阅资料.pdf"
        val previews = mutableListOf<String>()
        val folders = mutableListOf<String>()
        val owners = mutableListOf<String>()
        val shortcut = context.getString(R.string.local_files_conversation_title)
        var dismissals = 0
        compose.setContent {
            DshTheme {
                LocalWorkspaceFilesDialog(
                    mode = LocalFilesMode.WORKSPACE, sessionId = "s",
                    workspacePath = context.filesDir.absolutePath,
                    loadWorkspace = { error("no scan") },
                    loadConversation = { owner ->
                        owners += owner
                        LocalConversationFiles(involved = listOf(file), attachmentNames = mapOf(file.path to label))
                    },
                    loadDirectory = { folder ->
                        folders += folder
                        listOf(LocalWorkspaceDirectoryEntry(file.path, false, file.bytes, file.modifiedAt))
                    },
                    loadPreview = { path ->
                        previews += path
                        LocalWorkspaceFilePreview(file, "这就是原件")
                    },
                    onDismiss = { dismissals++ },
                )
            }
        }
        waitFor(shortcut)
        compose.onNodeWithText(shortcut).performScrollTo().performClick()
        waitFor(label)
        compose.onNode(hasSetTextAction()).performTextInput("审阅")
        compose.onNodeWithText(label).performClick()
        waitFor("这就是原件")
        compose.onNodeWithText("所在目录").performClick()
        waitForLocation()
        compose.onNodeWithText("d6724.pdf").assertExists()
        backToFiles()
        waitFor("这就是原件")
        backToFiles()
        waitFor(label)
        compose.onNodeWithText("审阅").assertExists()
        back()
        waitFor("对话附件")
        back()
        waitFor(context.getString(R.string.local_workspace_tasks))
        compose.runOnIdle {
            assertEquals(listOf("s", "s"), owners)
            assertEquals(listOf(file.path, file.path), previews)
            assertEquals(listOf(".dsh/attachments"), folders)
            assertEquals(0, dismissals)
        }
    }

    @Test fun locatingAReviewedVersionAndRestoringNeverSubstitutesTheNewReceipt() {
        val file = LocalWorkspaceFile("交付成果/决议.md", 12, 1)
        val request = mutableStateOf<String?>(file.path)
        val origin = WorkspaceFileOrigin("s", file.path, 41, "original", "a".repeat(64))
        val restoration = StateRestorationTester(compose)
        val historical = "工作记录 #41 · 生成时版本：aaaaaaaaaaaa… · 预览为当前文件"
        val latest = "生成时版本：bbbbbbbbbbbb… · 预览为当前文件"
        restoration.setContent {
            DshTheme {
                LocalWorkspaceFilesDialog(
                    mode = LocalFilesMode.CONVERSATION, sessionId = "s",
                    workspacePath = context.filesDir.absolutePath,
                    initialFilePath = request.value, initialFileOrigin = origin.takeIf { request.value != null },
                    onInitialFilePathConsumed = { request.value = null },
                    loadWorkspace = { error("no scan") },
                    loadConversation = { LocalConversationFiles(
                        artifacts = listOf(file), versionsAtCreation = mapOf(file.path to "b".repeat(64)),
                    ) },
                    loadDirectory = { folder ->
                        assertEquals("交付成果", folder)
                        listOf(LocalWorkspaceDirectoryEntry(file.path, false, file.bytes, file.modifiedAt))
                    },
                    loadPreview = { LocalWorkspaceFilePreview(file, "当前文件正文") },
                    onDismiss = { error("must return to original preview") },
                )
            }
        }
        waitFor(historical)
        compose.onNodeWithText("所在目录").performClick()
        waitForLocation()
        restoration.emulateSavedInstanceStateRestore()
        waitForLocation()
        backToFiles()
        waitFor(historical)
        compose.onNodeWithText(latest).assertDoesNotExist()
        compose.onNodeWithText("当前文件正文").assertExists()
        backToFiles()
        waitFor(context.getString(R.string.panel_artifacts))
        compose.onNodeWithText("决议.md").performClick()
        waitFor(latest)
        compose.onNodeWithText(historical).assertDoesNotExist()
    }

    @Test fun switchingSessionsCannotRestoreThePreviousFolderOrSelection() {
        val file = LocalWorkspaceFile("源目录/旧.md", 12, 1)
        val owner = mutableStateOf("a")
        var reads = 0
        compose.setContent {
            DshTheme {
                LocalWorkspaceFilesDialog(
                    mode = LocalFilesMode.CONVERSATION, sessionId = owner.value,
                    workspacePath = context.filesDir.absolutePath,
                    loadWorkspace = { error("no scan") },
                    loadConversation = { if (it == "a") LocalConversationFiles(artifacts = listOf(file))
                        else LocalConversationFiles() },
                    loadDirectory = {
                        reads++
                        listOf(LocalWorkspaceDirectoryEntry(file.path, false, file.bytes, file.modifiedAt))
                    },
                    loadPreview = { LocalWorkspaceFilePreview(file, "旧资料") },
                    onDismiss = {},
                )
            }
        }
        waitFor("旧.md")
        compose.onNodeWithText("旧.md").performClick()
        waitFor("旧资料")
        compose.onNodeWithText("所在目录").performClick()
        waitForLocation()
        compose.runOnIdle { owner.value = "b" }
        waitFor(context.getString(R.string.local_empty_conversation_files_title))
        compose.onNodeWithText("旧.md").assertDoesNotExist()
        compose.onNodeWithText("旧资料").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, reads) }
    }

    @Test fun zeroMatchesStillShowsTheHiddenSelectionAndItsTransferScope() {
        val file = LocalWorkspaceFile("项目/原稿.md", 12, 1)
        compose.setContent {
            DshTheme {
                LocalWorkspaceFilesDialog(
                    mode = LocalFilesMode.CONVERSATION, sessionId = "s",
                    workspacePath = context.filesDir.absolutePath, loadWorkspace = { error("no scan") },
                    loadConversation = { LocalConversationFiles(artifacts = listOf(file)) },
                    loadPreview = { error("do not open a selection") },
                    onDismiss = {},
                )
            }
        }
        waitFor("原稿.md")
        compose.onNodeWithText(context.getString(R.string.local_files_select)).performClick()
        compose.onNodeWithText("原稿.md").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("没有结果")
        val hidden = "其中 1 个不在当前列表，分享和保存仍会包含它们。"
        waitFor(hidden)
        compose.onNodeWithText(context.getString(R.string.local_files_selected_count, 1)).assertExists()
        compose.onNodeWithText(context.getString(R.string.local_files_share_selected)).assertExists()
        compose.onNode(hasSetTextAction()).performTextClearance()
        waitFor("原稿.md")
        compose.onNodeWithText(hidden).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.local_files_selected_count, 1)).assertExists()
    }
}
