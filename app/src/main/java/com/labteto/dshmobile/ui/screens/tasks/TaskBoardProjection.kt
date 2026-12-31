package com.labteto.dshmobile.ui.screens.tasks

import com.labteto.dshmobile.automation.AutomationRunReceipt
import com.labteto.dshmobile.automation.AutomationStatus
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.uicontract.UiActiveWork
import java.security.MessageDigest

internal enum class TaskBoardSection { PENDING, RUNNING, SCHEDULED, HISTORY }

private fun AutomationTask.linksTo(sessionId: String) =
    !isReadOnlyArchive && (boardSourceSession == sessionId || runReceipts.any { it.sessionId == sessionId })

/** Exists only while the displayed task/tab still owns the navigation request. */
internal class TaskSessionVisit(
    private val entry: Int,
    private val section: TaskBoardSection,
    private val task: AutomationTask?,
    private val listOrigin: TaskListOrigin? = null,
) {
    private var active = true
    fun retire() { active = false }
    fun canOpen(sessionId: String, currentEntry: Int) =
        active && entry == currentEntry && sessionId.isNotBlank() &&
            task?.linksTo(sessionId) != false && (listOrigin == null || listOrigin.source.sessionId == sessionId)

    fun arrived(sessionId: String, currentEntry: Int): TaskReturnLink? {
        if (!canOpen(sessionId, currentEntry)) return null
        retire()
        return TaskReturnLink(sessionId, entry, section, task, listOrigin)
    }
}

internal data class TaskReturnDestination(
    val section: TaskBoardSection,
    val taskId: String?,
    val listOrigin: TaskListOrigin? = null,
)

/** Layout position plus the identity of a read-only link, not a plan, receipt body or approval. */
internal data class TaskListOrigin(val source: TaskListSource, val rowOffsetPx: Int)
internal class TaskListReturn(val entry: Int, val origin: TaskListOrigin)

internal sealed interface TaskListSource {
    val sessionId: String

    data class Live(
        override val sessionId: String, val activationId: String, val projectId: String?,
    ) : TaskListSource

    data class Receipt(
        override val sessionId: String, val planId: String, val planCreatedAt: Long, val planGeneration: Long,
        val startedAt: Long, val finishedAt: Long, val executionId: String?, val status: AutomationStatus,
        val projectId: String?,
    ) : TaskListSource
}

/** One in-memory navigation link. Never retain a prompt, approval, editor or executable callback. */
internal class TaskReturnLink(
    private val sessionId: String,
    private val entry: Int,
    private val section: TaskBoardSection,
    task: AutomationTask?,
    private val listOrigin: TaskListOrigin? = null,
) {
    private val id = task?.id
    private val createdAt = task?.createdAt
    private val generation = task?.scheduleGeneration
    private val review = task?.reviewKey?.reference
    private var used = false

    fun matches(visibleSession: String, currentEntry: Int) =
        !used && sessionId == visibleSession && entry == currentEntry

    fun consume(visibleSession: String, currentEntry: Int, tasks: List<AutomationTask>): TaskReturnDestination? {
        if (!matches(visibleSession, currentEntry)) return null
        used = true
        val current = tasks.firstOrNull {
            it.id == id && it.createdAt == createdAt && it.scheduleGeneration == generation &&
                it.reviewKey?.reference == review && it.linksTo(sessionId)
        }
        return TaskReturnDestination(section, current?.id, listOrigin)
    }
}

internal val AutomationTask.canRequestManualRun: Boolean
    get() = !isReadOnlyArchive && !occurrenceOwnsPlan && status != AutomationStatus.BLOCKED

internal val AutomationTask.occurrenceOwnsPlan: Boolean
    get() = activeExecutionId != null || activeManualRunId != null || activeManualStartedAt != null ||
        pendingApproval != null || status == AutomationStatus.RUNNING || status == AutomationStatus.QUEUED

/** Old terminal plans can point at a different current session than their recorded outcome. */
internal val AutomationTask.boardSourceSession: String?
    get() = when {
        isReadOnlyArchive -> null
        reviewKey != null -> reviewKey?.sessionId
        boardSection == TaskBoardSection.HISTORY ->
            runReceipts.lastOrNull()?.sessionId?.takeIf(String::isNotBlank) ?: workSessionId
        else -> workSessionId
    }

/** A manual run may leave the schedule itself paused or scheduled. Label its live occurrence. */
internal val AutomationTask.boardStatus: AutomationStatus
    get() = when {
        isReadOnlyArchive -> status
        delivery != null -> AutomationStatus.RUNNING
        activeManualRunId != null -> AutomationStatus.QUEUED
        reviewKey != null -> AutomationStatus.BLOCKED
        else -> status
    }

internal val AutomationTask.boardSection: TaskBoardSection
    get() = when {
        isReadOnlyArchive -> TaskBoardSection.HISTORY
        activeExecutionId != null || activeManualRunId != null || activeManualStartedAt != null ||
            status == AutomationStatus.RUNNING || status == AutomationStatus.QUEUED -> TaskBoardSection.RUNNING
        pendingApproval != null || status == AutomationStatus.WAITING_USER ||
            status == AutomationStatus.BLOCKED -> TaskBoardSection.PENDING
        status == AutomationStatus.SCHEDULED || status == AutomationStatus.PAUSED -> TaskBoardSection.SCHEDULED
        else -> TaskBoardSection.HISTORY
    }

/** Read-only projections. A plan and a live foreground turn are not the same owner just because
 * their session matches. A result row is a link to a settled receipt, never another plan control. */
internal sealed interface TaskBoardRow {
    val key: String
    val section: TaskBoardSection

    data class Live(val work: UiActiveWork) : TaskBoardRow {
        override val key = "live:" + work.sessionId
        override val section = if (work.needsUserAction) TaskBoardSection.PENDING else TaskBoardSection.RUNNING
    }

    data class Plan(val task: AutomationTask) : TaskBoardRow {
        override val key = "plan:" + task.id
        override val section = task.boardSection
    }

    data class Result(
        val taskId: String, val receipt: AutomationRunReceipt, val taskCreatedAt: Long, val taskGeneration: Long,
    ) : TaskBoardRow {
        override val key = "result:" + taskId
        override val section = TaskBoardSection.HISTORY
    }
}

internal fun taskBoardRows(tasks: List<AutomationTask>, active: List<UiActiveWork>): List<TaskBoardRow> =
    buildList {
        active.distinctBy { it.sessionId }.forEach { add(TaskBoardRow.Live(it)) }
        for (task in tasks) {
            val plan = TaskBoardRow.Plan(task)
            add(plan)
            val receipt = task.boardReceipt()
            if (receipt != null) add(TaskBoardRow.Result(task.id, receipt, task.createdAt, task.scheduleGeneration))
        }
    }


/** Only the latest settled occurrence owns this continuing plan's history-list row. */
internal fun AutomationTask.boardReceipt(): AutomationRunReceipt? =
    if (boardSection == TaskBoardSection.HISTORY) null
    else runReceipts.lastOrNull { receipt ->
        !receipt.sessionId.isNullOrBlank() && receipt.status in terminalStatuses &&
            (receipt.executionId == null || receipt.executionId != activeExecutionId &&
                receipt.executionId != pendingApproval?.executionId)
    }

/** An approval/question or a newer live activation is not the original running row. */
internal fun TaskBoardRow.listSource(): TaskListSource? = when (this) {
    is TaskBoardRow.Live -> if (section != TaskBoardSection.RUNNING) null
        else TaskListSource.Live(work.sessionId, work.activationId, work.projectId)
    is TaskBoardRow.Result -> receipt.sessionId?.takeIf(String::isNotBlank)?.let { session ->
        TaskListSource.Receipt(
            session, taskId, taskCreatedAt, taskGeneration, receipt.startedAt, receipt.finishedAt,
            receipt.executionId, receipt.status, receipt.projectId,
        )
    }
    is TaskBoardRow.Plan -> null
}

private val terminalStatuses = setOf(
    AutomationStatus.COMPLETED, AutomationStatus.FAILED, AutomationStatus.SKIPPED, AutomationStatus.CANCELLED,
)

private val safeTitle = Regex("[\\p{IsHan}]{1,20}")
private val sensitiveTitle = Regex("密码|口令|密钥|秘钥|令牌|验证码|私钥|授权码|凭据")
private val safeTarget = Regex("(文件|站点|应用|目标) #[0-9a-f]{8}")

internal fun safeReviewTarget(value: String): String? = value.takeIf { safeTarget.matches(it) }

private fun readableName(title: String?, kind: String, id: String): String {
    val name = title?.trim()
    if (name != null && safeTitle.matches(name) && !sensitiveTitle.containsMatchIn(name)) return name
    val label = MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
        .take(4).joinToString("") { "%02x".format(it) }
    return "$kind #$label"
}

/** Only the plan itself may describe today's association. Past work never borrows that label. */
data class TaskBoardSources(
    val sessionTitles: Map<String, String> = emptyMap(),
    val projectNames: Map<String, String> = emptyMap(),
    val currentAssociations: Map<String, String> = emptyMap(),
) {
    private fun session(id: String) = readableName(sessionTitles[id], "会话", id)
    private fun project(id: String) = readableName(projectNames[id], "项目", id)

    internal fun live(work: UiActiveWork): String =
        listOfNotNull(session(work.sessionId), work.projectId?.takeIf(String::isNotBlank)?.let(::project))
            .joinToString(" · ")

    private fun captured(sessionId: String?, projectId: String?): String? {
        if (sessionId.isNullOrBlank()) return null
        return listOfNotNull(session(sessionId), projectId?.takeIf(String::isNotBlank)?.let(::project))
            .joinToString(" · ")
    }

    internal fun receipt(value: AutomationRunReceipt): String? = captured(value.sessionId, value.projectId)

    internal fun forTask(task: AutomationTask): String? = when {
        task.isReadOnlyArchive -> null
        task.boardSection == TaskBoardSection.HISTORY -> task.runReceipts.lastOrNull()?.let(::receipt)
            ?: captured(task.boardSourceSession, null)
        task.occurrenceOwnsPlan || task.boardSection == TaskBoardSection.PENDING ->
            captured(task.boardSourceSession, task.activeRunProjectId)
        else -> record(task.boardSourceSession)
    }

    internal fun record(sessionId: String?): String? {
        if (sessionId.isNullOrBlank()) return null
        val current = currentAssociations[sessionId]?.takeIf { it.isNotBlank() && it in projectNames }
        return listOfNotNull(session(sessionId), current?.let { "当前关联：" + project(it) }).joinToString(" · ")
    }
}
