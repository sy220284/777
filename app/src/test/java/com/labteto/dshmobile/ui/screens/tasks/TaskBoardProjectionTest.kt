package com.labteto.dshmobile.ui.screens.tasks

import com.labteto.dshmobile.automation.AutomationPendingApproval
import com.labteto.dshmobile.automation.AutomationRunReceipt
import com.labteto.dshmobile.automation.AutomationStatus
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.uicontract.UiActiveWork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskBoardProjectionTest {
    private val plan = AutomationTask("plan", "job", 10, 100, 15, workSessionId = "current")
    private val live = UiActiveWork("current", "activation", "p1", "edit")
    private val blocked = plan.copy(
        status = AutomationStatus.BLOCKED,
        pendingApproval = AutomationPendingApproval("delivery", 0, "current", 9, false, "private"),
    )

    @Test fun oneOwnerHasExactlyOneActionableRowAndQueuedApprovalIsNotReviewable() {
        val occupied = blocked.copy(activeManualRunId = "resume")
        val queue = blocked.copy(status = AutomationStatus.QUEUED, pendingApproval = blocked.pendingApproval?.copy(manual = true))
        for (task in listOf(occupied, queue, plan.copy(status = AutomationStatus.RUNNING))) {
            assertNull(task.reviewKey)
            assertEquals(TaskBoardSection.RUNNING, task.boardSection)
            assertTrue(task.occurrenceOwnsPlan)
        }
        assertEquals(AutomationStatus.QUEUED, occupied.boardStatus)
        val manual = plan.copy(activeManualRunId = "manual", activeManualStartedAt = 211, activeExecutionId = "run")
        assertEquals(AutomationStatus.RUNNING, manual.boardStatus)
        assertEquals(AutomationStatus.SCHEDULED, manual.status)
        val board = taskBoardRows(listOf(blocked), listOf(live, live))
        assertEquals(2, board.size)
        assertEquals(1, board.count { it.section == TaskBoardSection.PENDING })
        assertEquals(1, board.count { it.section == TaskBoardSection.RUNNING })
        assertEquals(TaskBoardSection.PENDING, taskBoardRows(emptyList(), listOf(live.copy(questionId = "q"))).single().section)
        assertEquals(TaskBoardSection.PENDING, taskBoardRows(emptyList(), listOf(live.copy(approvalId = "a"))).single().section)
    }

    @Test fun recurringPlanKeepsOneActiveRowAndHistoryOpensOnlyTheExactSettledReceipt() {
        val old = AutomationRunReceipt(1, 2, AutomationStatus.COMPLETED, "original", executionId = "old")
        val newer = old.copy(startedAt = 3, finishedAt = 4, sessionId = "current", executionId = "delivery",
            status = AutomationStatus.BLOCKED)
        val board = taskBoardRows(listOf(blocked.copy(runReceipts = listOf(old, newer))), emptyList())
        assertEquals(2, board.size)
        assertEquals(old, board.filterIsInstance<TaskBoardRow.Result>().single().receipt)
        assertEquals("original", board.filterIsInstance<TaskBoardRow.Result>().single().receipt.sessionId)
        assertEquals(2, board.distinctBy { it.key }.size)
        val scheduled = plan.copy(status = AutomationStatus.PAUSED, runReceipts = listOf(old, old))
        assertEquals(1, taskBoardRows(listOf(scheduled), emptyList()).count { it.section == TaskBoardSection.SCHEDULED })
        val terminal = scheduled.copy(status = AutomationStatus.COMPLETED)
        assertEquals(1, taskBoardRows(listOf(terminal), emptyList()).size)
        assertEquals("original", terminal.boardSourceSession)
        assertEquals("current", scheduled.boardSourceSession)
        val archive = terminal.copy(targetSessionId = "old")
        assertTrue(taskBoardRows(listOf(archive), emptyList()).single() is TaskBoardRow.Plan)
        assertEquals(TaskBoardSection.HISTORY, archive.boardSection)
        assertNull(archive.boardSourceSession)
    }

    @Test fun frozenProjectDoesNotFollowReassignmentAndOldRecordsOnlyShowCurrentAssociation() {
        val labels = TaskBoardSources(
            mapOf("current" to "原会话"), mapOf("p1" to "甲项目", "p2" to "乙项目"), mapOf("current" to "p2"),
        )
        assertEquals("原会话 · 甲项目", labels.live(live))
        assertEquals("原会话", labels.live(live.copy(projectId = null)))
        assertEquals("原会话 · 当前关联：乙项目", labels.record("current"))
        assertFalse(labels.live(live.copy(projectId = "deleted")).contains("乙项目"))
        assertNull(labels.record(null))
    }

    @Test fun reviewLabelsNeverEchoCommandsPathsTokensOrIdValues() {
        for (unsafe in listOf("cat /private/secret", "https://site", "sk_secret", "密码令牌", "a\nb", "rm -rf", "0123456789", "agent@example.org")) {
            val labels = TaskBoardSources(mapOf(unsafe to unsafe), mapOf(unsafe to unsafe), mapOf(unsafe to unsafe))
            val source = requireNotNull(labels.record(unsafe))
            assertFalse(source.contains(unsafe))
            assertTrue(source.matches(Regex("会话 #[a-f0-9]{8} · 当前关联：项目 #[a-f0-9]{8}")))
        }
        assertEquals("文件 #1234abcd", safeReviewTarget("文件 #1234abcd"))
        assertNull(safeReviewTarget("文件 /data/key"))
        assertNull(safeReviewTarget("cat /etc"))
    }
}
