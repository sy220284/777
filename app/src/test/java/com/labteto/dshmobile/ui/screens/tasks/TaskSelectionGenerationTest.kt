package com.labteto.dshmobile.ui.screens.tasks

import com.labteto.dshmobile.automation.AutomationScheduleType
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.uicontract.AppServerUiPort
import com.labteto.dshmobile.uicontract.AutomationUiCommand
import com.labteto.dshmobile.uicontract.AutomationUiPort
import com.labteto.dshmobile.uicontract.AutomationUiReceipt
import com.labteto.dshmobile.uicontract.UiAutomationContext
import com.labteto.dshmobile.uicontract.UiAutomationRejection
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
class TaskSelectionGenerationTest {
    @Test fun managementAndEditingUseTheDisplayedGenerationEvenAfterRefresh() = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        try {
            withTimeout(10_000L) { verifySelection() }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private suspend fun verifySelection() {
        val displayed = AutomationTask("task", "original", 1, 2, scheduleGeneration = 3)
        val replacement = displayed.copy(prompt = "replacement", scheduleGeneration = 4)
        val submitted = CopyOnWriteArrayList<AutomationUiCommand>()
        val port = object : AutomationUiPort {
            override val snapshots = emptyFlow<UiAutomationSnapshot>()
            override fun snapshot() = UiAutomationSnapshot(
                UiAutomationContext(null, LocalUsageMode.WORK), listOf(replacement),
            )
            override fun submit(command: AutomationUiCommand): AutomationUiReceipt {
                submitted += command
                return AutomationUiReceipt.Rejected(UiAutomationRejection.STALE_TASK)
            }
            override suspend fun exportArchive(id: String, destination: android.net.Uri) = error("unexpected export")
        }
        val server = Proxy.newProxyInstance(
            AppServerUiPort::class.java.classLoader, arrayOf(AppServerUiPort::class.java),
        ) { _, method, _ ->
            check(method.name == "getAutomation")
            port
        } as AppServerUiPort
        val vm = TasksViewModel(server)
        vm.state.first { it.tasks == listOf(replacement) && !it.loading }

        suspend fun save(id: String?, generation: Long?) {
            vm.saveManualWorkTask(id, generation, "edited", 100L, null, AutomationScheduleType.ONCE, true) {
                check(!it)
            }
            vm.state.first { !it.savingEditor }
        }
        save(displayed.id, displayed.scheduleGeneration)
        check((submitted.single() as AutomationUiCommand.Update).expectedGeneration == displayed.scheduleGeneration)
        save(displayed.id, null)
        save(null, displayed.scheduleGeneration)
        check(submitted.size == 1) // Incomplete restored edits never become creates or retargeted updates.
        save(null, null)
        check(submitted.last() is AutomationUiCommand.Create)

        for (action in listOf(vm::cancel, vm::pause, vm::resume)) {
            action(displayed)
            vm.state.first { it.busyIds.isEmpty() }
        }
        check(submitted.drop(2) == listOf(
            AutomationUiCommand.Delete("task", 3), AutomationUiCommand.Pause("task", 3),
            AutomationUiCommand.Resume("task", 3),
        ))
        // A confirmed one-off run must not target either the stale prompt or its replacement.
        val before = submitted.size
        vm.runNow(displayed)
        vm.state.first { it.busyIds.isEmpty() }
        check(submitted.size == before)
        check(submitted.none { it is AutomationUiCommand.RunNow })
        // Only a new decision against the exact visible task can issue a single command.
        vm.runNow(replacement)
        vm.state.first { it.busyIds.isEmpty() }
        check(submitted.drop(before) == listOf(AutomationUiCommand.RunNow("task", 4)))
        check(vm.state.value.notice == TasksNotice.OPERATION_REJECTED)
        check(vm.state.value.tasks == listOf(replacement))
    }
}
