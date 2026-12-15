package com.labteto.dshmobile.ui.screens.local

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.presentation.LocalArtifactUiItem
import com.labteto.dshmobile.local.presentation.LocalWorkUiState
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.tools.LocalWorkspaceFilePreview
import com.labteto.dshmobile.ui.theme.DshTheme
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkArtifactTransferUiTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val temp = TemporaryFolder()
    private val path = "synthetic.md"
    private val first = LocalWorkspaceFilePreview(LocalWorkspaceFile(path, 2L, 20L), "v1")
    private val second = first.copy(text = "v2")
    private val saves = AtomicInteger()
    private val opened = AtomicInteger()
    private val share get() = text(R.string.media_action_share)
    private fun text(res: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(res)

    @Test fun changedVersionAndFailedRefreshRequireAnotherReadBeforeANewSave() {
        val reads = AtomicInteger()
        show(actions(load = {
            if (reads.incrementAndGet() == 1) error("unavailable")
            second
        }), changed = true)
        blocked()
        assertEquals(0, reads.get())
        compose.onNodeWithText("重新读取文件").performClick()
        waitFor("暂时无法读取，请重试后再保存或分享。")
        blocked()
        compose.onNodeWithText("重新读取文件").performClick()
        waitFor("v2")
        compose.onNodeWithText(share).assertIsEnabled()
        assertEquals(0, saves.get())
        compose.onNodeWithText("保存到下载").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { saves.get() == 1 }
        assertEquals(2, reads.get())
    }

    @Test fun changedBytesDuringTheSaveCheckDoNotPublishOrReplayTheTap() {
        val page = CompletableDeferred<LocalWorkspaceFilePreview>()
        val checks = AtomicInteger()
        val reads = AtomicInteger()
        show(actions(
            load = { if (reads.incrementAndGet() == 1) first else second },
            checkPage = { checks.incrementAndGet(); page.await() },
        ))
        waitFor("v1")
        compose.onNodeWithText("保存到下载").performClick()
        compose.waitUntil(5_000) { checks.get() == 1 }
        blocked()
        page.complete(second)
        waitFor("重新读取文件")
        blocked()
        compose.onNodeWithText("重新读取文件").performClick()
        waitFor("v2")
        compose.onNodeWithText("保存到下载").assertIsEnabled()
        assertEquals(0, saves.get())
        assertEquals(1, checks.get())
    }

    @Test fun inlineFailureKeepsTheFullFileOwnerButDisablesSaveAndShare() {
        show(actions(load = { error("unavailable") }), inline = true)
        waitFor("重新读取文件")
        compose.onNodeWithTag("inlineArtifactActions").performClick()
        compose.onNodeWithText("文件尚未核验，请重新读取后再保存或分享。").assertExists()
        blocked()
        compose.onNodeWithText(text(R.string.media_chat_view_entire_file)).performClick()
        compose.runOnIdle {
            assertEquals(1, opened.get())
            assertEquals(0, saves.get())
        }
    }

    @Test fun relocatedCardChecksAndSavesOnlyTheApprovedCurrentFile() {
        val current = "archive/$path"
        val page = second.copy(file = second.file.copy(path = current))
        val actions = actions(load = { page }, checkPage = { page }, activePath = current)
        temp.newFolder("archive").resolve(path).writeText("v2")
        val item = LocalArtifactUiItem(path, "file", "write", 101L, currentlyAvailable = false)
        compose.setContent {
            DshTheme {
                LocalWorkArtifactMessageRow(item, temp.root.path, actions, {}, "work-1")
            }
        }
        waitFor("v2")
        compose.onNodeWithText("当前文件：$current\n来源路径：$path").assertExists()
        compose.onNodeWithText("保存到下载").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { saves.get() == 1 }
    }

    private fun waitFor(label: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun blocked() {
        compose.onNodeWithText("保存到下载").assertIsNotEnabled()
        compose.onNodeWithText(share).assertIsNotEnabled()
        assertEquals(0, saves.get())
    }

    private fun show(actions: LocalWorkFeatureUiActions, changed: Boolean = false, inline: Boolean = false) {
        temp.newFile(path).writeText("v2")
        val item = LocalArtifactUiItem(
            path, "file", "write", 101L, currentlyAvailable = true,
            versionAtCreation = "a".repeat(64), versionNow = if (changed) "b".repeat(64) else null,
        )
        compose.setContent {
            DshTheme {
                LocalWorkArtifactMessageRow(item, temp.root.path, actions, { opened.incrementAndGet() }, "work-1", inline)
            }
        }
    }

    private fun actions(
        load: suspend () -> LocalWorkspaceFilePreview,
        checkPage: suspend () -> LocalWorkspaceFilePreview = { second },
        activePath: String = path,
    ) = LocalWorkFeatureUiActions(
        workState = MutableStateFlow(LocalWorkUiState(sessionId = "work-1")),
        agentAction = { _, _, _ -> error("展示文件不应触发智能体操作") },
        workspaceFiles = { emptyList() },
        saveWorkspaceFileToDownloads = { assertEquals(activePath, it); saves.incrementAndGet(); "Downloads/synthetic.md" },
        publishedWorkspaceFile = { null },
        workspaceDirectory = { error("Card test cannot browse directories") },
        workspaceDirectoryPage = { _, _ -> error("Card test cannot page directories") },
        searchWorkspaceFiles = { error("Card test cannot search files") },
        searchWorkspacePage = { _, _ -> error("Card test cannot page searches") },
        stopWorkspaceSearch = { error("Card test cannot cancel searches") },
        observeWorkspaceFiles = { error("Card test cannot subscribe to workspace changes") },
        conversationFiles = { error("not used by card") },
        previewWorkspaceFile = { assertEquals(activePath, it); load() },
        previewWorkspaceFilePage = { actual, offset ->
            assertEquals(activePath, actual)
            assertEquals(0L, offset)
            checkPage()
        },
        artifactsForUi = { emptyList() },
        eventSequenceForUi = { 0L },
        artifactRevision = { null },
        refreshArtifactFiles = { _, files -> files },
        inspectArtifact = { _, artifact -> artifact },
        historyPage = { _, _ -> error("not used") },
        toolActivities = { emptyList() },
        toolEvidence = { _, _, _ -> null },
        requirementEvidence = { emptyList() },
        linkRequirementEvidence = { _, _, _ -> true },
        eventChanges = { MutableStateFlow(0L) },
        artifactFileChanges = { _, _ -> kotlinx.coroutines.flow.emptyFlow() },
        relocatedReadPath = { session, requested ->
            assertEquals("work-1", session)
            assertEquals(path, requested)
            activePath.takeIf { it != requested }
        },
    )
}
