package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
            importExisting = { _, _, _ -> error("no import") },
            rename = { _, _ -> false }, update = { _, _, _ -> false }, changeRoot = { _, _ -> false },
            moveDirectory = { _, _, _ -> error("no relocation") }, move = { _, _ -> false },
            delete = { key -> calls += "remove:$key"; true },
            assignCurrentSession = { session, projectId ->
                calls += "assign:$session:$projectId"
                state.value = state.value.copy(sessionProjects = emptyMap())
                true
            },
        )
        compose.setContent {
            DshTheme {
                LocalWorkProjectsSheet(actions, "s", ".", onOpenProject = {}, onDismiss = {})
            }
        }
        compose.onNodeWithText("取消关联").performScrollTo().performClick()
        compose.onNodeWithText("关联会话").assertExists()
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
