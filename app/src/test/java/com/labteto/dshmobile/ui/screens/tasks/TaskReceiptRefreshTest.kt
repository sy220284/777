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
import kotlinx.coroutines.async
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

    @Test fun freshReviewFillsOnlyItsOldListRowWithoutClearingAnotherReceipt() =
        verifyNotificationFirstFrame(newSnapshotFirst = false)

    @Test fun aNewerListObservedDuringNotificationResolutionCannotBeOverwritten() =
        verifyNotificationFirstFrame(newSnapshotFirst = true)

    private fun verifyNotificationFirstFrame(newSnapshotFirst: Boolean) = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        try {
            withTimeout(10_000L) {
                val old = AutomationTask("plan", "old", 1L, 2L)
                val unrelated = old.copy(id = "other")
                val request = com.labteto.dshmobile.automation.AutomationPendingApproval(
                    "delivery", 0, "original", 17, false, "private",
                )
                val target = old.copy(status = com.labteto.dshmobile.automation.AutomationStatus.BLOCKED,
                    workSessionId = "original", pendingApproval = request)
                val replacement = target.copy(pendingApproval = request.copy(blockedSequence = 18))
                val context = UiAutomationContext(null, LocalUsageMode.WORK)
                val observed = kotlinx.coroutines.flow.MutableStateFlow(UiAutomationSnapshot(context, listOf(old, unrelated)))
                val storage = java.util.concurrent.atomic.AtomicReference<UiAutomationSnapshot?>(observed.value)
                val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
                val release = java.util.concurrent.CountDownLatch(1)
                val commands = CopyOnWriteArrayList<AutomationUiCommand>()
                val port = object : AutomationUiPort {
                    override val snapshots = observed
                    override fun snapshot(): UiAutomationSnapshot {
                        val read = checkNotNull(storage.get())
                        if (read.tasks.first() == target && newSnapshotFirst) {
                            entered.complete(Unit)
                            check(release.await(5L, java.util.concurrent.TimeUnit.SECONDS))
                        }
                        return read
                    }
                    override fun submit(command: AutomationUiCommand): AutomationUiReceipt {
                        commands += command
                        return AutomationUiReceipt.Applied()
                    }
                    override suspend fun exportArchive(id: String, destination: android.net.Uri) = error("no export")
                }
                val server = Proxy.newProxyInstance(
                    AppServerUiPort::class.java.classLoader, arrayOf(AppServerUiPort::class.java),
                ) { _, method, _ -> check(method.name == "getAutomation"); port } as AppServerUiPort
                val vm = TasksViewModel(server)
                observed.subscriptionCount.first { it > 0 }
                storage.set(null)
                vm.runNow(unrelated)
                val pending = vm.state.first { it.busyIds.isEmpty() && it.unrefreshed.isNotEmpty() }.unrefreshed
                storage.set(UiAutomationSnapshot(context, listOf(target, unrelated.copy(prompt = "unrelated read"))))
                val token = requireNotNull(target.reviewKey).reference
                val resolution = async { vm.findReview("original", token) }
                if (newSnapshotFirst) {
                    try {
                        entered.await()
                        observed.value = UiAutomationSnapshot(context, listOf(replacement, unrelated))
                        vm.state.first { it.tasks.first() == replacement }
                    } finally { release.countDown() }
                    check(resolution.await() == null)
                    check(vm.state.value.tasks == listOf(replacement, unrelated))
                } else {
                    check(resolution.await() == old.id)
                    check(vm.state.value.tasks == listOf(target, unrelated))
                }
                check(vm.state.value.unrefreshed == pending)
                check(commands == listOf(AutomationUiCommand.RunNow(unrelated.id, unrelated.scheduleGeneration)))
            }
        } finally { Dispatchers.resetMain() }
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

                val running = a.copy(
                    status = com.labteto.dshmobile.automation.AutomationStatus.RUNNING,
                    activeExecutionId = "execution", lastRunAt = 81L, recurringMinutes = 15L,
                )
                val delivery = requireNotNull(running.delivery)
                val pendingApproval = a.copy(
                    status = com.labteto.dshmobile.automation.AutomationStatus.BLOCKED,
                    workSessionId = "source",
                    pendingApproval = com.labteto.dshmobile.automation.AutomationPendingApproval(
                        "execution", 3L, "source", 88L, false, "private",
                    ),
                )
                val review = requireNotNull(pendingApproval.reviewKey)
                vm.pauseAfter(running)
                check(vm.state.first { it.busyIds.isEmpty() }.notice == TasksNotice.PAUSE_AFTER_SET)
                vm.stopDelivery(running.copy(pauseAfterRun = true))
                check(vm.state.first { it.busyIds.isEmpty() }.notice == TasksNotice.STOPPED)
                unavailable.set(true)
                vm.rejectBlocked(pendingApproval)
                val declined = vm.state.first { it.busyIds.isEmpty() }
                check(declined.unrefreshed == mapOf(a.id to TaskManagementAction.REJECT) && declined.notice == null)
                vm.rejectBlocked(pendingApproval)
                vm.approveBlocked(pendingApproval)
                vm.stopDelivery(a)
                vm.pauseAfter(a)
                check(submitted.drop(3) == listOf(
                    AutomationUiCommand.PauseAfter(delivery), AutomationUiCommand.StopDelivery(delivery),
                    AutomationUiCommand.RejectBlocked(review),
                ))
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
