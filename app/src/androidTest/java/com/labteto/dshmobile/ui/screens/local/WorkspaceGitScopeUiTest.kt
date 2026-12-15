package com.labteto.dshmobile.ui.screens.local

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.files.LocalWorkspaceDirectoryEntry
import com.labteto.dshmobile.local.presentation.LocalRemoteGitDiffUi
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WorkspaceGitScopeUiTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun waitFor(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun openReview() {
        compose.onNodeWithContentDescription("更多文件操作").performClick()
        compose.onNodeWithTag("work_git_review_entry").performClick()
        waitFor("仅跟踪文件")
        compose.onNodeWithTag("work_git_include_untracked")
            .assertTextEquals("同时审查新建文件").assertIsOff()
        assertEquals(1, compose.onAllNodes(isToggleable()).fetchSemanticsNodes().size)
    }

    private fun closeReview() {
        compose.onNodeWithContentDescription("关闭面板").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("work_git_include_untracked").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test fun changingRepositoryOrReopeningStartsTrackedOnlyAndNeverAutomaticallyReviews() {
        val checks = mutableListOf<Pair<String, Boolean>>()
        var reviews = 0
        compose.setContent {
            DshTheme {
                LocalWorkspaceFilesDialog(
                    mode = LocalFilesMode.WORKSPACE, sessionId = "git-scope",
                    workspacePath = context.filesDir.absolutePath,
                    loadWorkspace = { error("no full scan") },
                    loadDirectory = { path ->
                        if (path == "任务") listOf(
                            LocalWorkspaceDirectoryEntry("任务/A", true, 0, 1),
                            LocalWorkspaceDirectoryEntry("任务/B", true, 0, 1),
                        ) else listOf(LocalWorkspaceDirectoryEntry("$path/文件.txt", false, 1, 1))
                    },
                    compareLocalGit = { repository, untracked ->
                        checks += repository to untracked
                        LocalRemoteGitDiffUi(
                            "worktree/" + "a".repeat(40), if (untracked) "已包含新文件" else "仅跟踪文件",
                            "+change", false, untrackedFileCount = 1, includesUntrackedFiles = untracked,
                        )
                    },
                    runIndependentCodeReview = { _, _, _ -> reviews++; error("unexpected review") },
                    runIndependentSecurityReview = { _, _, _ -> reviews++; error("unexpected review") },
                    loadConversation = { error("no conversation read") },
                    loadPreview = { error("no preview") },
                    onDismiss = { error("must remain in the workspace") },
                )
            }
        }
        val tasks = context.getString(R.string.local_workspace_tasks)
        waitFor(tasks)
        compose.onNodeWithText(tasks).performClick()
        for (name in listOf("A", "B")) {
            waitFor(name)
            compose.onNodeWithText(name).performClick()
            waitFor("文件.txt")
            openReview()
            compose.onNodeWithTag("work_git_include_untracked").performScrollTo().performClick()
            waitFor("已包含新文件")
            compose.onNodeWithTag("work_git_include_untracked").assertIsOn()
            closeReview()
            if (name == "A") {
                compose.onNodeWithContentDescription(context.getString(R.string.local_files_back_to_files)).performClick()
            }
        }
        openReview()
        compose.runOnIdle {
            assertEquals(listOf(
                "任务/A" to false, "任务/A" to true, "任务/B" to false, "任务/B" to true, "任务/B" to false,
            ), checks)
            assertEquals(0, reviews)
        }
    }
}
