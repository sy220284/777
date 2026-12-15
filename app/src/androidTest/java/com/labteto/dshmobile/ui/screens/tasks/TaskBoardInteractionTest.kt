package com.labteto.dshmobile.ui.screens.tasks

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.automation.AutomationPendingApproval
import com.labteto.dshmobile.automation.AutomationStatus
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.uicontract.UiTaskApproval
import com.labteto.dshmobile.uicontract.UiTaskEffect
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TaskBoardInteractionTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val task = AutomationTask("plan", "cat /private/key", 10, 20, 15, workSessionId = "source")
    private fun node(id: Int) = compose.onNodeWithText(context.getString(id))

    @Test fun changeOfWaiterDismissesTheOldPromptAndRejectAndDismissAreDistinct() {
        val old = AutomationPendingApproval("run", 0, "source", 11, false, "sk_secret")
        val current = mutableStateOf(task.copy(
            status = AutomationStatus.BLOCKED, pendingApproval = old, lastError = "private details",
        ))
        val receipts = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val value = current.value
                    TaskCard(
                        value, onCancel = { receipts += "delete" }, onPause = {}, onResume = {},
                        onRunNow = {}, onEdit = {}, onOpenSession = {}, source = "甲会话",
                        approval = UiTaskApproval("文件 #aabbccdd", UiTaskEffect.WORKSPACE_WRITE),
                        onApproveBlocked = { receipts += "approved" },
                        onRejectBlocked = { receipts += "reject:" + value.reviewKey?.blockedSequence },
                    )
                }
            }
        }
        fun open() = node(R.string.tasks_review_request).performScrollTo().performClick()
        open()
        node(R.string.tasks_approve_resume_title).assertExists()
        for (privateValue in listOf(task.prompt, old.detail, "private details")) {
            compose.onNodeWithText(privateValue, substring = true).assertDoesNotExist()
        }
        compose.runOnIdle { current.value = current.value.copy(pendingApproval = old.copy(blockedSequence = 12)) }
        node(R.string.tasks_approve_resume_title).assertDoesNotExist()
        open()
        node(R.string.common_cancel).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(emptyList<String>(), receipts) }
        open()
        node(R.string.tasks_reject_once).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("reject:12"), receipts) }
    }

    @Test fun pauseLeavesStopAvailableForTheSameDeliveryAndDoesNotDeleteThePlan() {
        val current = mutableStateOf(task.copy(
            activeExecutionId = "run", lastRunAt = 17L, status = AutomationStatus.RUNNING,
        ))
        val receipts = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val value = current.value
                    TaskCard(
                        value, onCancel = { receipts += "delete" }, onPause = { receipts += "pause-all" },
                        onResume = {}, onRunNow = {}, onEdit = {}, onOpenSession = {},
                        onPauseAfter = {
                            receipts += "pause:" + value.delivery?.executionId
                            current.value = value.copy(pauseAfterRun = true)
                        },
                        onStopDelivery = { receipts += "stop:" + value.delivery?.executionId },
                    )
                }
            }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.tasks_actions)).assertDoesNotExist()
        node(R.string.tasks_pause_after).performScrollTo().performClick()
        node(R.string.tasks_pause_after).assertDoesNotExist()
        node(R.string.tasks_pause_after_set).assertExists()
        node(R.string.tasks_stop_once).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("pause:run", "stop:run"), receipts) }
    }
}
