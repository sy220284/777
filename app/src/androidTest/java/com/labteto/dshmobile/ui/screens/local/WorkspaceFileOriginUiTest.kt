package com.labteto.dshmobile.ui.screens.local

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.local.presentation.LocalArtifactUiItem
import com.labteto.dshmobile.local.session.LocalConversationFiles
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.tools.LocalWorkspaceFilePreview
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WorkspaceFileOriginUiTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = LocalWorkspaceFile("项目/结论.md", 12, 1)

    @Test fun restoredHistoricalSelectionKeepsOldDigestWhileOpeningCurrentBytes() {
        val requested = mutableStateOf<String?>(file.path)
        val origin = workspaceArtifactOrigin("s",
            LocalArtifactUiItem(file.path, "file", "a", 13, versionAtCreation = "a".repeat(64)))
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DshTheme {
                LocalWorkspaceFilesDialog(
                    mode = LocalFilesMode.CONVERSATION, sessionId = "s",
                    workspacePath = context.filesDir.absolutePath, initialFilePath = requested.value,
                    initialFileOrigin = origin.takeIf { requested.value != null },
                    onInitialFilePathConsumed = { requested.value = null },
                    loadWorkspace = { error("no scan") },
                    loadConversation = { LocalConversationFiles(
                        artifacts = listOf(file), versionsAtCreation = mapOf(file.path to "b".repeat(64)),
                    ) },
                    loadPreview = { path ->
                        assertEquals(file.path, path)
                        LocalWorkspaceFilePreview(file, "现在的正文")
                    },
                    onDismiss = {},
                )
            }
        }
        fun verifyPreview() {
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("现在的正文").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("工作记录 #13 · 生成时版本：aaaaaaaaaaaa… · 预览为当前文件").assertExists()
            compose.onNodeWithText("生成时版本：bbbbbbbbbbbb… · 预览为当前文件").assertDoesNotExist()
            compose.runOnIdle { assertEquals(null, requested.value) }
        }
        verifyPreview()
        restoration.emulateSavedInstanceStateRestore()
        verifyPreview()
    }

    @Test fun similarPathFromAnotherConversationCannotOpenAPreview() {
        val source = workspaceArtifactOrigin("old", LocalArtifactUiItem(file.path, "file", "a", 13))
        var previews = 0
        compose.setContent {
            DshTheme {
                LocalWorkspaceFilesDialog(
                    mode = LocalFilesMode.CONVERSATION, sessionId = "new",
                    workspacePath = context.filesDir.absolutePath, initialFilePath = file.path,
                    initialFileOrigin = source, loadWorkspace = { error("no scan") },
                    loadConversation = { LocalConversationFiles(artifacts = listOf(file)) },
                    loadPreview = { previews++; LocalWorkspaceFilePreview(file, "不可见") },
                    onDismiss = {},
                )
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("结论.md").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("不可见").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, previews) }
    }
}
