package com.labteto.dshmobile.ui.screens.tasks

import com.labteto.dshmobile.automation.AutomationScheduleType
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.uicontract.AppServerUiPort
import com.labteto.dshmobile.uicontract.AutomationUiCommand
import com.labteto.dshmobile.uicontract.AutomationUiPort
import com.labteto.dshmobile.uicontract.AutomationUiReceipt
import com.labteto.dshmobile.uicontract.UiAutomationContext
import com.labteto.dshmobile.uicontract.UiAutomationSnapshot
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TaskReceiptRefreshTest {
    @Test fun staleNotificationCannotFollowTheSamePlanToAnotherReviewOrConversation() {
        val grant = com.labteto.dshmobile.automation.AutomationPendingApproval("run", 3L, "one", 19L, false, "review")
        val original = AutomationTask(
            "plan", "task", 1L, 2L, scheduleGeneration = 3L, workSessionId = "one",
            status = com.labteto.dshmobile.automation.AutomationStatus.BLOCKED, pendingApproval = grant,
        )
        val token = requireNotNull(original.reviewKey).reference
        check(resolveReviewTask(listOf(original), "one", token) == original)
        check(resolveReviewTask(listOf(original), "two", token) == null)
        for (changed in listOf(
            original.copy(pendingApproval = grant.copy(blockedSequence = 20L)),
            original.copy(pendingApproval = grant.copy(executionId = "new")),
            original.copy(activeManualRunId = "queued"),
            original.copy(workSessionId = "two", pendingApproval = grant.copy(sessionId = "two")),
        )) check(resolveReviewTask(listOf(changed), "one", token) == null)
    }

    @Test fun acceptedActionsBlockReplaysUntilAnExplicitReadAndDoNotSpreadToOtherTasks() = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        try {
            withTimeout(10_000L) {
                val a = AutomationTask("a", "A", 1, 2, scheduleGeneration = 3)
                val b = a.copy(id = "b")
                val submitted = CopyOnWriteArrayList<AutomationUiCommand>()
                val unavailable = java.util.concurrent.atomic.AtomicBoolean(false)
                val port = object : AutomationUiPort {
                    override val snapshots = emptyFlow<UiAutomationSnapshot>()
                    override fun snapshot(): UiAutomationSnapshot {
                        check(!unavailable.get()) { "internal storage diagnostics" }
                        return UiAutomationSnapshot(UiAutomationContext(null, LocalUsageMode.WORK), listOf(a, b))
                    }
                    override fun submit(command: AutomationUiCommand): AutomationUiReceipt {
                        submitted += command
                        return AutomationUiReceipt.Applied(if (command is AutomationUiCommand.Create) "new" else null)
                    }
                    override suspend fun exportArchive(id: String, destination: android.net.Uri) = error("no export")
                }
                val server = Proxy.newProxyInstance(
                    AppServerUiPort::class.java.classLoader, arrayOf(AppServerUiPort::class.java),
                ) { _, method, _ ->
                    check(method.name == "getAutomation")
                    port
                } as AppServerUiPort
                val vm = TasksViewModel(server)
                vm.state.first { !it.loading && it.tasks.size == 2 }
                unavailable.set(true)
                vm.runNow(a)
                val pending = vm.state.first { it.busyIds.isEmpty() }
                check(pending.unrefreshed == mapOf("a" to TaskManagementAction.RUN_NOW))
                check(pending.notice == null && !pending.managementFailed && pending.managementError == null)
                check(pending.failedAction == null && pending.busy("a") && !pending.busy("b"))
                vm.runNow(a)
                vm.cancel(a)
                check(submitted.size == 1)

                suspend fun save(id: String?, expected: Boolean) {
                    val completed = kotlinx.coroutines.CompletableDeferred<Boolean>()
                    vm.saveManualWorkTask(id, if (id != null) 3L else null,
                        "edited", 100L, null, AutomationScheduleType.ONCE, true) { completed.complete(it) }
                    check(completed.await() == expected)
                    vm.state.first { !it.savingEditor }
                }
                save("a", false)
                save("b", true)
                save("b", false)
                save(null, true)
                save(null, false)
                check(submitted.size == 3)
                val receipts = mapOf(
                    "a" to TaskManagementAction.RUN_NOW, "b" to TaskManagementAction.UPDATE,
                    "new" to TaskManagementAction.CREATE,
                )
                check(vm.state.value.unrefreshed == receipts)
                vm.refresh().join()
                check(vm.state.value.unrefreshed == receipts)
                unavailable.set(false)
                vm.refresh().join()
                val fresh = vm.state.value
                check(fresh.unrefreshed.isEmpty() && !fresh.listLoadFailed && !fresh.awaitingCreate)
                check(submitted.size == 3)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
