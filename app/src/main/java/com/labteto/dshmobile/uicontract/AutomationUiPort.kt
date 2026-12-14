package com.labteto.dshmobile.uicontract

import com.labteto.dshmobile.automation.AutomationDelivery
import com.labteto.dshmobile.automation.AutomationReviewKey
import com.labteto.dshmobile.automation.AutomationMode
import com.labteto.dshmobile.automation.AutomationScheduleType
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.local.LocalUsageMode
import kotlinx.coroutines.flow.Flow

/** A projection of the existing scheduler and foreground binding, never another task ledger. */
data class UiAutomationContext(
    val identity: UiSessionIdentity?,
    val usageMode: LocalUsageMode,
)
data class UiAutomationSnapshot(val context: UiAutomationContext, val tasks: List<AutomationTask>)
data class UiAutomationSchedule(
    val prompt: String, val firstRunAt: Long, val recurringMinutes: Long?,
    val mode: AutomationMode, val scheduleType: AutomationScheduleType,
    val notify: Boolean = true,
)
sealed interface AutomationUiCommand {
    data class Create(val identity: UiSessionIdentity?, val schedule: UiAutomationSchedule) : AutomationUiCommand
    data class Update(
        val id: String, val expectedGeneration: Long, val schedule: UiAutomationSchedule,
        val expectedNotify: Boolean? = null,
    ) : AutomationUiCommand
    data class SetNotification(
        val id: String, val expectedGeneration: Long, val expectedNotify: Boolean, val notify: Boolean,
    ) : AutomationUiCommand
    data class Delete(val id: String, val expectedGeneration: Long) : AutomationUiCommand
    data class Pause(val id: String, val expectedGeneration: Long) : AutomationUiCommand
    data class Resume(val id: String, val expectedGeneration: Long) : AutomationUiCommand
    data class RunNow(val id: String, val expectedGeneration: Long) : AutomationUiCommand
    data class PauseAfter(val delivery: AutomationDelivery) : AutomationUiCommand
    data class StopDelivery(val delivery: AutomationDelivery) : AutomationUiCommand
    data class ApproveBlocked(val review: AutomationReviewKey) : AutomationUiCommand
    data class RejectBlocked(val review: AutomationReviewKey) : AutomationUiCommand
}
enum class UiAutomationRejection { STALE_CONTEXT, STALE_TASK, INVALID_INPUT, MISSING, OWNER_REJECTED }
sealed interface AutomationUiReceipt {
    /** RunNow admission is distinct from a completed/verified run. */
    data class Applied(val taskId: String? = null) : AutomationUiReceipt
    data class Rejected(val reason: UiAutomationRejection) : AutomationUiReceipt
    data class Failed(val message: String?) : AutomationUiReceipt
}
interface AutomationUiPort {
    val snapshots: Flow<UiAutomationSnapshot>
    /** Foreground context only; implementations must not read task files here. */
    fun context(): UiAutomationContext = snapshot().context
    fun snapshot(): UiAutomationSnapshot
    fun reviewSummary(review: AutomationReviewKey): UiTaskApproval? = null
    fun submit(command: AutomationUiCommand): AutomationUiReceipt
    suspend fun exportArchive(id: String, destination: android.net.Uri)
}
