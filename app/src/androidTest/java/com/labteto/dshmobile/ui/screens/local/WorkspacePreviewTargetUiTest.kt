package com.labteto.dshmobile.ui.screens.local

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.ExperimentalTestApi
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.files.LocalWorkspaceDirectoryEntry
import com.labteto.dshmobile.local.session.LocalConversationFiles
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.tools.LocalWorkspaceFilePreview
import com.labteto.dshmobile.ui.theme.DshTheme
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WorkspacePreviewTargetUiTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun waitFor(label: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun assistantMarkdownOpensVerifiedConversationPreviewWithoutAnInjectedLinkHandler() {
        val file = LocalWorkspaceFile("out/report.md", 12, 1)
        val listing = LocalConversationFiles(artifacts = listOf(file))
        val selected = mutableStateOf<ConversationFileTarget?>(null)
        val owner = UiSessionIdentity("a", "first", 1, null, null)
        compose.setContent {
            DshTheme {
                val target = selected.value
                if (target == null) ConversationFileLinks(
                    identity = owner, workspacePath = context.filesDir.absolutePath,
                    ownsFrame = { it == owner }, files = { listing }, receipts = { emptyList() },
                    onOpen = { _, route -> selected.value = route },
                ) {
                    LocalMessageRow(
                        message = LocalHarnessMessage("reply", "assistant", "[查看结论](out/report.md#intro)", createdAt = 1L),
                        workspacePath = context.filesDir.absolutePath,
                        canEdit = false, canRegenerate = false, onEdit = {}, onRegenerate = { false },
                    )
                } else LocalWorkspaceFilesDialog(
                    mode = LocalFilesMode.CONVERSATION, sessionId = owner.sessionId,
                    workspacePath = context.filesDir.absolutePath, initialFilePath = target.path,
                    initialFileOrigin = target.origin, loadWorkspace = { error("no global search") },
                    loadConversation = { listing },
                    loadPreview = { path ->
                        assertEquals(file.path, path)
                        LocalWorkspaceFilePreview(file, "链接对应的文件内容")
                    },
                    onDismiss = { selected.value = null },
                )
            }
        }
        compose.onNodeWithText("查看结论").performFirstLinkClick()
        waitFor("链接对应的文件内容")
        compose.onNodeWithText("链接对应的文件内容").assertIsDisplayed()
        com.labteto.dshmobile.ui.audit.captureUiAudit(
            compose, "warm-preview-verified", visibleTarget = compose.onNodeWithText("链接对应的文件内容"),
        )
        compose.onNodeWithText("链接对应的文件内容").assertIsDisplayed()
        compose.runOnIdle { assertEquals(file.path, selected.value?.path) }
    }

    @Test fun locatedMovedFileReturnsToOriginalReceiptAndRejectsAnExpiredMappingBeforeSave() {
        val source = WorkspaceFileOrigin("a", "原目录/结论.md", 13L, "write-1", "a".repeat(64))
        val requested = mutableStateOf<String?>(source.path)
        val file = LocalWorkspaceFile("新目录/结论.md", 12, 1)
        val linked = AtomicBoolean(true)
        val saves = AtomicInteger()
        val reads = AtomicInteger()
        compose.setContent {
            DshTheme {
                LocalWorkspaceFilesDialog(
                    mode = LocalFilesMode.CONVERSATION, sessionId = "a",
                    workspacePath = context.filesDir.absolutePath,
                    initialFilePath = requested.value,
                    initialFileOrigin = source.takeIf { requested.value != null },
                    onInitialFilePathConsumed = { requested.value = null },
                    loadWorkspace = { error("no scan") },
                    loadConversation = { LocalConversationFiles(versionsAtCreation = mapOf(file.path to "b".repeat(64))) },
                    loadDirectory = { folder ->
                        assertEquals("新目录", folder)
                        listOf(LocalWorkspaceDirectoryEntry(file.path, false, file.bytes, file.modifiedAt))
                    },
                    relocatedReadPath = { owner, path ->
                        assertEquals("a", owner)
                        assertEquals(source.path, path)
                        file.path.takeIf { linked.get() }
                    },
                    loadPreview = { path ->
                        assertEquals(file.path, path)
                        reads.incrementAndGet()
                        LocalWorkspaceFilePreview(file, "当前正文")
                    },
                    saveToDownloads = { saves.incrementAndGet(); "synthetic" },
                    onDismiss = {},
                )
            }
        }
        val receipt = "工作记录 #13 · 生成时版本：aaaaaaaaaaaa… · 预览为当前文件"
        waitFor(receipt)
        compose.onNodeWithText("来源路径：" + source.path).assertExists()
        compose.onNodeWithText("所在目录").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("workspace_located_file").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(context.getString(R.string.local_files_back_to_files)).performClick()
        waitFor(receipt)
        compose.onNodeWithText("当前正文").assertExists()
        linked.set(false)
        compose.onNodeWithText("保存到下载").performClick()
        waitFor("文件位置已变化，请重新读取当前文件。")
        compose.onNodeWithText("保存到下载").assertDoesNotExist()
        compose.onNodeWithText("当前正文").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(2, reads.get())
            assertEquals(0, saves.get())
        }
    }
}
