package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.local.work.LocalWorkProject
import com.labteto.dshmobile.local.work.LocalWorkProjectSnapshot
import com.labteto.dshmobile.ui.theme.DshTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WorkspaceProjectActionsUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun registeringFolderDoesNotRebindAndAChangeFromAToBRequiresFreshConfirmation() {
        fun item(key: String, name: String) = LocalWorkProject(key, name, name, 1, 1, key)
        val a = item("a", "甲项目")
        val b = item("b", "乙项目")
        val c = item("c", "丙项目")
        val links = mapOf("s" to a.id, "other" to a.id)
        val state = MutableStateFlow(LocalWorkProjectSnapshot(listOf(a), links))
        val writes = mutableListOf<String?>()
        val actions = LocalWorkProjectsUiActions(
            snapshots = state, create = { _, _ -> error("no create") },
            importExisting = { name, folder ->
                assertEquals("乙项目", name)
                assertEquals("folder-b", folder)
                state.value = state.value.copy(projects = listOf(a, b), revision = 1)
            },
            rename = { _, _ -> false }, update = { _, _, _ -> false }, changeRoot = { _, _ -> false },
            moveDirectory = { _, _, _ -> error("no relocation") }, move = { _, _ -> false },
            delete = { error("no deletion") },
            assignCurrentSession = { session, target, revision ->
                assertEquals(state.value.revision, revision)
                writes += target
                state.value = state.value.copy(sessionProjects = links + (session to requireNotNull(target)))
                true
            },
        )
        compose.setContent { DshTheme { LocalWorkProjectsSheet(actions, "s", "folder-b", {}, {}) } }
        fun tap(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()
        tap("将当前文件夹登记为项目")
        compose.onNodeWithTag("work_project_name").performTextInput("乙项目")
        tap("保存项目")
        compose.runOnIdle { assertEquals(links, state.value.sessionProjects) }
        tap("关联会话")
        compose.onNodeWithText("甲项目 → 乙项目", substring = true).assertIsDisplayed()
        com.labteto.dshmobile.ui.audit.captureUiAudit(
            compose, "journey-project-rebind", visibleTarget = compose.onNodeWithText("甲项目 → 乙项目", substring = true),
        )
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle { assertTrue(writes.isEmpty()) }
        tap("关联会话")
        val stale = compose.captureAttachedClick(compose.onNodeWithText("确认改绑"))
        compose.runOnIdle {
            state.value = state.value.copy(projects = listOf(a, b, c), sessionProjects = links + ("s" to c.id), revision = 2)
        }
        compose.waitForIdle()
        compose.runOnIdle {
            stale()
            assertTrue(writes.isEmpty())
            state.value = LocalWorkProjectSnapshot(listOf(a, b), links, revision = 3)
        }
        tap("关联会话")
        compose.onNodeWithText("确认改绑").performClick()
        compose.runOnIdle {
            assertEquals(listOf("b"), writes)
            assertEquals(mapOf("s" to b.id, "other" to a.id), state.value.sessionProjects)
        }
    }

    @Test fun narrowProjectActionsWrapWithoutClippingOrCoveringEachOther() {
        var lastAction = ""
        compose.setContent {
            DshTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.4f)) {
                    Box(Modifier.width(320.dp).testTag("screen").padding(horizontal = 24.dp)) {
                        WorkspaceProjectActions(
                            associated = true, canAssign = true, onAssign = { lastAction = "assign" },
                            onEdit = { lastAction = "edit" }, onMoveUp = { lastAction = "move" },
                            onRemove = { lastAction = "remove" },
                        )
                    }
                }
            }
        }
        val screen = compose.onNodeWithTag("screen").fetchSemanticsNode().boundsInRoot
        val boxes = listOf("取消关联", "编辑", "上移", "移除登记").map { label ->
            compose.onNodeWithText(label).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        assertTrue(boxes.all { it.width > 0 && it.left >= screen.left && it.right <= screen.right })
        assertTrue(boxes.last().top >= boxes.first().bottom)
        for (i in boxes.indices) for (j in i + 1 until boxes.size) assertTrue(!boxes[i].overlaps(boxes[j]))
        compose.onNodeWithText("上移").performClick()
        compose.runOnIdle { assertEquals("move", lastAction) }
        compose.onNodeWithText("移除登记").performClick()
        compose.runOnIdle { assertEquals("remove", lastAction) }
    }

    @Test fun unlinkOnlyChangesAssociationAndRemovingTheRegistrationStillRequiresConfirmation() {
        val id = "11111111-1111-1111-1111-111111111111"
        val project = LocalWorkProject(id = id, name = "资料", root = "资料", createdAtMs = 1, updatedAtMs = 1, requestId = id)
        val state = MutableStateFlow(LocalWorkProjectSnapshot(listOf(project), mapOf("s" to id)))
        val calls = mutableListOf<String>()
        val actions = LocalWorkProjectsUiActions(
            snapshots = state,
            create = { _, _ -> error("no create") },
            importExisting = { _, _ -> error("no import") },
            rename = { _, _ -> false }, update = { _, _, _ -> false }, changeRoot = { _, _ -> false },
            moveDirectory = { _, _, _ -> error("no relocation") }, move = { _, _ -> false },
            delete = { key -> calls += "remove:$key"; true },
            assignCurrentSession = { session, projectId, _ ->
                calls += "assign:$session:$projectId"
                state.value = state.value.copy(sessionProjects = emptyMap())
                true
            },
        )
        compose.setContent {
            DshTheme {
                LocalWorkspaceFilesDialog(
                    mode = LocalFilesMode.WORKSPACE,
                    sessionId = "s", workspacePath = "/project-fixture",
                    loadWorkspace = { emptyList() }, projectActions = actions,
                    loadConversation = { error("Opening project management must not open a conversation") },
                    loadPreview = { error("Opening project management must not open a file") },
                    onDismiss = { error("The workspace must stay open") },
                )
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("work_project_current").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("会话关联：资料").assertIsDisplayed()
        compose.onNodeWithTag("work_project_current").performClick()
        compose.runOnIdle { assertTrue(calls.isEmpty()) }
        compose.onNodeWithText("取消关联").performScrollTo().performClick()
        compose.onNodeWithText("关联会话").assertExists()
        compose.onNodeWithTag("work_project_current").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf("assign:s:null"), calls)
            assertEquals(project, state.value.projects.single())
        }
        compose.onNodeWithText("移除登记").performScrollTo().performClick()
        compose.onNodeWithText("仅删除项目登记和会话关联，工作文件、Git 仓库与会话历史都会保留。").assertExists()
        compose.runOnIdle { assertEquals(listOf("assign:s:null"), calls) }
        compose.onNodeWithText("确认移除").performClick()
        compose.runOnIdle { assertEquals(listOf("assign:s:null", "remove:$id"), calls) }
    }
}
