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
    @Test fun onlyTheSuccessfulSourceVisitCanReturnOnceToTheOriginalTask() {
        val visit = TaskSessionVisit(7, TaskBoardSection.SCHEDULED, plan)
        assertNull(visit.arrived("other", 7))
        assertNull(visit.arrived("current", 8))
        val link = requireNotNull(visit.arrived("current", 7))
        visit.retire()
        assertNull(visit.arrived("current", 7))
        assertFalse(link.matches("other", 7))
        assertFalse(link.matches("current", 8))
        assertTrue(link.matches("current", 7))
        val destination = requireNotNull(link.consume("current", 7, listOf(plan)))
        assertEquals(TaskBoardSection.SCHEDULED, destination.section)
        assertEquals(plan.id, destination.taskId)
        assertNull(link.consume("current", 7, listOf(plan)))
    }

    @Test fun missingOrReplacedSourceFallsBackToItsSectionWithoutRestoringAnOldReview() {
        fun returned(task: AutomationTask, current: List<AutomationTask>): TaskReturnDestination {
            val visit = TaskSessionVisit(1, task.boardSection, task)
            val link = requireNotNull(visit.arrived("current", 1))
            return requireNotNull(link.consume("current", 1, current))
        }
        assertNull(returned(plan, emptyList()).taskId)
        assertNull(returned(plan, listOf(plan.copy(scheduleGeneration = 5))).taskId)
        assertNull(returned(plan, listOf(plan.copy(workSessionId = "another"))).taskId)
        val replaced = blocked.copy(pendingApproval = blocked.pendingApproval!!.copy(blockedSequence = 40))
        val fallback = returned(blocked, listOf(replaced))
        assertNull(fallback.taskId)
        assertEquals(TaskBoardSection.PENDING, fallback.section)
        val recent = AutomationRunReceipt(1, 2, AutomationStatus.COMPLETED, "original", executionId = "old")
        val source = plan.copy(runReceipts = listOf(recent))
        val history = TaskSessionVisit(2, TaskBoardSection.SCHEDULED, source)
        val receiptLink = requireNotNull(history.arrived("original", 2))
        assertEquals(plan.id, receiptLink.consume("original", 2, listOf(source))?.taskId)
        val listLink = requireNotNull(TaskSessionVisit(4, TaskBoardSection.HISTORY, null).arrived("original", 4))
        assertEquals(TaskReturnDestination(TaskBoardSection.HISTORY, null),
            listLink.consume("original", 4, listOf(source)))
    }

    @Test fun listReturnOnlyCarriesAReadPositionForTheExactRunningActivation() {
        val original = checkNotNull(TaskBoardRow.Live(live).listSource())
        val origin = TaskListOrigin(original, 118)
        val visit = TaskSessionVisit(5, TaskBoardSection.RUNNING, task = null, listOrigin = origin)
        assertNull(visit.arrived("different", 5))
        val link = requireNotNull(visit.arrived(live.sessionId, 5))
        val destination = requireNotNull(link.consume(live.sessionId, 5, listOf(plan)))
        assertNull(destination.taskId)
        assertEquals(origin, destination.listOrigin)
        assertNull(link.consume(live.sessionId, 5, listOf(plan)))

        assertEquals(original, TaskBoardRow.Live(live.copy(title = "another render of the same run")).listSource())
        assertFalse(original == TaskBoardRow.Live(live.copy(activationId = "new-activation")).listSource())
        assertNull(TaskBoardRow.Live(live.copy(questionId = "new-question")).listSource())
    }

    @Test fun historyRowReusesItsLayoutKeyButNotItsReceiptIdentity() {
        val receipt = AutomationRunReceipt(222, 333, AutomationStatus.COMPLETED, "source", executionId = "run-a")
        val current = plan.copy(status = AutomationStatus.PAUSED, runReceipts = listOf(receipt))
        fun result(task: AutomationTask) = taskBoardRows(listOf(task), emptyList()).filterIsInstance<TaskBoardRow.Result>().single()
        val source = result(current)
        val replacement = result(current.copy(runReceipts = listOf(receipt.copy(executionId = "run-b"))))
        assertEquals(source.key, replacement.key)
        assertFalse(source.listSource() == replacement.listSource())
        assertFalse(source.listSource() == result(current.copy(scheduleGeneration = current.scheduleGeneration + 1)).listSource())
    }

    @Test fun onlyTheReceiptCanNameAHistoricalProjectAfterReassignment() {
        val labels = TaskBoardSources(
            mapOf("s" to "原会话"), mapOf("a" to "甲项目", "b" to "乙项目"), mapOf("s" to "b"),
        )
        val old = kotlinx.serialization.json.Json.decodeFromString(
            AutomationRunReceipt.serializer(),
            """{"startedAt":1,"finishedAt":2,"status":"completed","sessionId":"s"}""",
        )
        assertNull(old.projectId)
        assertEquals("原会话", labels.receipt(old))
        val original = old.copy(projectId = "a")
        assertEquals("原会话 · 甲项目", labels.receipt(original))
        assertFalse(labels.receipt(original.copy(projectId = "gone")).orEmpty().contains("乙项目"))
        assertNull(labels.receipt(original.copy(sessionId = null)))
        val terminal = plan.copy(workSessionId = "s", status = AutomationStatus.COMPLETED, runReceipts = listOf(original))
        assertEquals("原会话 · 甲项目", labels.forTask(terminal))
        assertEquals("原会话", labels.forTask(terminal.copy(runReceipts = emptyList())))
        val active = terminal.copy(status = AutomationStatus.RUNNING, activeExecutionId = "e", activeRunProjectId = "a")
        assertEquals("原会话 · 甲项目", labels.forTask(active))
        assertEquals("原会话", labels.forTask(active.copy(activeRunProjectId = null)))
        assertEquals("原会话 · 当前关联：乙项目", labels.record("s"))
    }

    @Test fun manualActionOnlyAppliesToReadyUnoccupiedWork() {
        assertTrue(plan.canRequestManualRun)
        assertFalse(blocked.canRequestManualRun)
        assertFalse(blocked.copy(pendingApproval = null).canRequestManualRun)
        assertFalse(plan.copy(activeManualRunId = "enqueued").canRequestManualRun)
        assertFalse(plan.copy(activeExecutionId = "started").canRequestManualRun)
        assertFalse(plan.copy(status = AutomationStatus.QUEUED).canRequestManualRun)
        assertFalse(plan.copy(targetSessionId = "archive").canRequestManualRun)
    }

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
