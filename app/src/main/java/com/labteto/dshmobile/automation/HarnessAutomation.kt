package com.labteto.dshmobile.automation

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json

internal fun appendAutomationReceipt(
    current: List<AutomationRunReceipt>,
    receipt: AutomationRunReceipt,
): List<AutomationRunReceipt> {
    val cutoff = receipt.finishedAt - AUTOMATION_HISTORY_DAYS * 24L * 60L * 60L * 1000L
    return (current + receipt)
        .filter { it.finishedAt >= cutoff }
        .takeLast(AUTOMATION_HISTORY_RECORDS)
}

private const val AUTOMATION_HISTORY_DAYS = 30L
private const val AUTOMATION_HISTORY_RECORDS = 200

internal fun Int.saturatingIncrement(): Int =
    if (this >= Int.MAX_VALUE) Int.MAX_VALUE else (this + 1).coerceAtLeast(0)

internal fun normalizeAutomationTask(task: AutomationTask): AutomationTask {
    if (task.isReadOnlyArchive) return task
    return task.copy(
        recurringMinutes = task.recurringMinutes?.coerceAtLeast(15L),
        failureStreak = task.failureStreak.coerceAtLeast(0),
    )
}

internal data class AutomationTaskAdmission(val admitted: AutomationTask, val replaced: AutomationTask?)

@Singleton
class AutomationStore internal constructor(
    private val file: File,
    private val json: Json,
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        json: Json,
    ) : this(File(context.filesDir, "local-harness/automations.json"), json)

    private val documents = AutomationDocumentStore(file, json)
    private val taskState by lazy { kotlinx.coroutines.flow.MutableStateFlow(list()) }
    val tasks: kotlinx.coroutines.flow.StateFlow<List<AutomationTask>> get() = taskState

    @Synchronized
    fun list(): List<AutomationTask> = read().tasks.sortedBy { it.nextRunAt }

    @Synchronized
    fun get(id: String): AutomationTask? = read().tasks.firstOrNull { it.id == id }

    /** Export one selected historical definition; no other task, side effect or rescheduling. */
    internal fun exportArchive(id: String): ByteArray {
        val task = requireNotNull(get(id)?.takeIf { it.isReadOnlyArchive }) { "只读记录不存在" }
        return archiveJson.encodeToString(
            AutomationArchive.serializer(), AutomationArchive(tasks = listOf(task)),
        ).encodeToByteArray()
    }

    @Synchronized
    internal fun upsert(task: AutomationTask): AutomationTaskAdmission {
        val document = read()
        val replaced = document.tasks.firstOrNull { it.id == task.id }
        require(!task.isReadOnlyArchive && replaced?.isReadOnlyArchive != true) {
            "历史互动任务只读，请为新任务使用独立编号"
        }
        val watermark = maxOf(document.generationWatermark,
            document.tasks.maxOfOrNull { it.scheduleGeneration } ?: -1L)
        require(watermark < Long.MAX_VALUE) { "自动任务排程 generation 已耗尽" }
        val admitted = normalizeAutomationTask(task).copy(
            scheduleGeneration = maxOf(task.scheduleGeneration, watermark + 1L),
            // A schedule edit creates a new run generation; never inherit a
            // WorkManager request identity claimed by the previous generation.
            activeManualRunId = null,
            activeManualStartedAt = null,
            activeExecutionId = null,
            activeRunProjectId = null,
            pendingApproval = null,
            pauseAfterRun = false,
        )
        val current = document.tasks.filterNot { it.id == task.id } + admitted
        write(document.copy(tasks = current, generationWatermark = admitted.scheduleGeneration))
        return AutomationTaskAdmission(admitted, replaced)
    }

    /**
     * Serializes the durable manual WorkManager claim AND the enqueue request against
     * subsequent manual claims and schedule edits. A generation alone cannot order two
     * manual submissions: claim(A), claim(B), enqueue(B), enqueue(A) used to lose B.
     *
     * WorkManager's asynchronous Operation completion is observed separately by the
     * scheduler and may compensate only if this exact request still owns the claim.
     */
    @Synchronized
    internal fun <T : Any> claimAndSubmitManualRun(
        id: String,
        generation: Long,
        requestId: String,
        expectedApproval: AutomationPendingApproval? = null,
        submit: () -> T,
    ): T? {
        require(requestId.isNotBlank()) { "手动执行请求身份不能为空" }
        val current = read().tasks.firstOrNull { it.id == id } ?: return null
        if (current.isReadOnlyArchive || current.scheduleGeneration != generation ||
            current.status == AutomationStatus.RUNNING || current.activeManualStartedAt != null) return null
        if (expectedApproval != null && current.reviewKey == null) return null
        if (current.pendingApproval != expectedApproval || current.reviewableApproval != expectedApproval ||
            (expectedApproval == null && current.status == AutomationStatus.BLOCKED)) return null
        updateIf(id, predicate = { it.scheduleGeneration == generation }) {
            it.copy(activeManualRunId = requestId, activeManualStartedAt = null)
        } ?: return null
        return try {
            submit()
        } catch (error: Throwable) {
            updateIf(id, predicate = {
                it.scheduleGeneration == generation && it.activeManualRunId == requestId
            }) { it.copy(activeManualRunId = null, activeManualStartedAt = null) }
            throw error
        }
    }

    /** Commit the failure of an async WorkManager admission only for its exact owner. */
    @Synchronized
    internal fun compensateManualEnqueueFailure(
        id: String,
        generation: Long,
        requestId: String,
        reason: String,
    ): Boolean = updateIf(id, predicate = {
        it.scheduleGeneration == generation && it.activeManualRunId == requestId &&
            it.activeManualStartedAt == null && it.activeExecutionId == null
    }) { task ->
        task.copy(activeManualRunId = null, activeManualStartedAt = null, lastError = reason.take(4000))
    } != null

    @Synchronized
    fun remove(id: String): Boolean {
        val document = read()
        if (document.tasks.any { it.id == id && it.isReadOnlyArchive }) return false
        val remaining = document.tasks.filterNot { it.id == id }
        if (remaining.size == document.tasks.size) return false
        write(document.copy(tasks = remaining, generationWatermark = maxOf(document.generationWatermark,
            document.tasks.maxOfOrNull { it.scheduleGeneration } ?: -1L)))
        return true
    }

    /**
     * The editor, pause and resume all use the generation actually shown to the user.
     * Check occupancy inside the same store transaction as the generation change: a manual
     * WorkRequest may have been admitted or reached approval since the UI snapshot.
     */
    internal fun updateSchedule(
        id: String,
        expectedGeneration: Long,
        expectedStatus: AutomationStatus? = null,
        expectedNotify: Boolean? = null,
        transform: (AutomationTask) -> AutomationTask,
    ): AutomationTask? = updateIf(id, predicate = { current ->
        current.canEditSchedule(expectedGeneration, expectedStatus, expectedNotify)
    }) { current ->
        val candidate = transform(current)
        if (candidate == current) current else {
            require(expectedGeneration < Long.MAX_VALUE) { "自动任务排程 generation 已耗尽" }
            candidate.copy(scheduleGeneration = expectedGeneration + 1L)
        }
    }

    private fun AutomationTask.canEditSchedule(
        generation: Long, expectedStatus: AutomationStatus?, expectedNotify: Boolean?,
    ): Boolean = scheduleGeneration == generation &&
        (expectedStatus == null || status == expectedStatus) &&
        (expectedNotify == null || notify == expectedNotify) &&
        status != AutomationStatus.BLOCKED && status != AutomationStatus.RUNNING &&
        pendingApproval == null && activeExecutionId == null &&
        activeManualRunId == null && activeManualStartedAt == null

    /** Notifications are not a new execution schedule. Keep the WorkManager identity and anchor. */
    internal fun updateNotification(
        id: String, generation: Long, expectedNotify: Boolean, notify: Boolean,
    ): AutomationTask? = updateIf(id, predicate = {
        it.canEditSchedule(generation, null, expectedNotify)
    }) { it.copy(notify = notify) }

    @Synchronized
    fun removeIfGeneration(id: String, generation: Long): Boolean {
        val document = read()
        val task = document.tasks.firstOrNull { it.id == id } ?: return false
        if (task.scheduleGeneration != generation) return false
        return remove(id)
    }

    @Synchronized
    fun update(id: String, transform: (AutomationTask) -> AutomationTask): AutomationTask? =
        updateIf(id, predicate = { true }, transform = transform)

    @Synchronized
    fun updateIf(
        id: String,
        predicate: (AutomationTask) -> Boolean,
        transform: (AutomationTask) -> AutomationTask,
    ): AutomationTask? {
        val document = read()
        val task = document.tasks.firstOrNull { it.id == id } ?: return null
        if (task.isReadOnlyArchive || !predicate(task)) return null
        val updated = transform(task)
        require(!updated.isReadOnlyArchive && updated.id == task.id && updated.scheduleGeneration >= task.scheduleGeneration) { "自动任务身份不能回退或替换" }
        // No semantic change: skip journal append, backup write and UI refresh.
        if (updated == task) return task
        write(document.copy(tasks = document.tasks.map { if (it.id == id) updated else it }))
        return updated
    }

    /** Submit a bounded, non-suspending effect only while the captured generation still owns it. */
    @Synchronized
    internal fun withCurrentGeneration(
        id: String,
        generation: Long,
        submit: (AutomationTask) -> Unit,
    ): Boolean {
        val current = read().tasks.firstOrNull { it.id == id } ?: return false
        if (current.isReadOnlyArchive || current.scheduleGeneration != generation) return false
        submit(current)
        return true
    }

    private fun read(): AutomationDocument =
        documents.read().let { document ->
            document.copy(tasks = document.tasks.map(::normalizeAutomationTask))
        }

    private fun write(document: AutomationDocument) {
        val durable = document.copy(generationWatermark = maxOf(document.generationWatermark,
            document.tasks.maxOfOrNull { it.scheduleGeneration } ?: -1L))
        documents.write(durable)
        taskState.value = durable.tasks.map(::normalizeAutomationTask).sortedBy { it.nextRunAt }
    }

}


@kotlinx.serialization.Serializable
private data class AutomationArchive(
    val version: Int = 1,
    val readOnly: Boolean = true,
    val tasks: List<AutomationTask>,
)

private val archiveJson = Json { encodeDefaults = true; prettyPrint = true }
