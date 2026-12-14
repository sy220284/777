package com.labteto.dshmobile.ui.screens.tasks

import com.labteto.dshmobile.automation.AutomationScheduleType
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TaskEditorVisitTest {
    @Test fun acceptedSaveFromAAfterBackCannotClearDraftB() = exercise("B", accepted = true)
    @Test fun sameIdAndGenerationReopenedWhileSavingStillOwnsANewDraft() = exercise("A", accepted = true)
    @Test fun rejectedEarlierVisitCannotBeMistakenForAFailureOfTheNewDraft() = exercise("B", accepted = false)
    @Test fun rejectionLeavesTheOriginalDraftEditable() = exercise(null, accepted = false)
    @Test fun acceptanceClosesOnlyTheSubmittingVisit() = exercise(null, accepted = true)

    @Test fun repeatedReceiptOfARejectedSaveCannotCloseOrUnlockItsRetry() {
        val visit = TaskEditorVisit()
        val callbacks = mutableListOf<(Boolean) -> Unit>()
        var resets = 0
        fun save() = visit.submit(onReset = { resets++ }) { callbacks += it }
        save()
        save()
        assertEquals(1, callbacks.size)
        callbacks.first()(false)
        save()
        assertEquals(2, callbacks.size)
        callbacks.first()(true)
        assertTrue(visit.saving)
        assertEquals(0, resets)
        callbacks.last()(true)
        callbacks.last()(true)
        assertEquals(1, resets)
        visit.edit { resets++ }
        assertEquals(1, resets)
    }

    private fun exercise(reopenId: String?, accepted: Boolean) = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val result = CompletableDeferred<AutomationUiReceipt>()
        try {
            withTimeout(10_000L) {
                val started = CompletableDeferred<Unit>()
                val commands = CopyOnWriteArrayList<AutomationUiCommand>()
                val port = object : AutomationUiPort {
                    override val snapshots = emptyFlow<UiAutomationSnapshot>()
                    override fun snapshot() = UiAutomationSnapshot(UiAutomationContext(null, LocalUsageMode.WORK), emptyList())
                    override fun submit(command: AutomationUiCommand): AutomationUiReceipt {
                        commands += command
                        started.complete(Unit)
                        return runBlocking { withTimeout(5_000L) { result.await() } }
                    }
                    override suspend fun exportArchive(id: String, destination: android.net.Uri) = error("no export")
                }
                val server = Proxy.newProxyInstance(
                    AppServerUiPort::class.java.classLoader, arrayOf(AppServerUiPort::class.java),
                ) { _, method, _ -> check(method.name == "getAutomation"); port } as AppServerUiPort
                val vm = TasksViewModel(server)
                vm.state.first { !it.loading }
                val visit = TaskEditorVisit()
                var visible = visit
                var currentId: String? = "A"
                var prompt = "original draft"
                var resets = 0
                fun save() = visit.submit(onReset = { resets++; currentId = null; prompt = "" }) { receipt ->
                    vm.saveManualWorkTask(currentId, 7L, prompt, 100L, 45L, AutomationScheduleType.INTERVAL,
                        notify = true, onComplete = receipt)
                }
                save()
                started.await()
                assertTrue(visit.saving)
                save()
                visit.edit { prompt = "uncommitted edit" }
                assertEquals("original draft", prompt)
                if (reopenId != null) {
                    visit.retire()
                    currentId = reopenId
                    visible = TaskEditorVisit()
                    visible.edit { prompt = "new draft" }
                    visit.edit { prompt = "stale input" }
                }
                result.complete(if (accepted) AutomationUiReceipt.Applied()
                    else AutomationUiReceipt.Rejected(UiAutomationRejection.STALE_TASK))
                vm.state.first { !it.savingEditor }
                assertEquals(1, commands.size)
                val sent = commands.single() as AutomationUiCommand.Update
                assertEquals("A", sent.id)
                assertEquals(7L, sent.expectedGeneration)
                assertEquals("original draft", sent.schedule.prompt)
                assertEquals(45L, sent.schedule.recurringMinutes)
                when {
                    reopenId != null -> {
                        assertFalse(visible.attempted)
                        assertEquals(reopenId, currentId)
                        assertEquals("new draft", prompt)
                        assertEquals(0, resets)
                    }
                    accepted -> {
                        assertEquals(1, resets)
                        assertEquals("", prompt)
                    }
                    else -> {
                        assertTrue(visible.attempted)
                        assertEquals("original draft", prompt)
                        assertEquals(0, resets)
                        assertFalse(visit.saving)
                        visit.edit { prompt = "corrected" }
                        assertEquals("corrected", prompt)
                    }
                }
            }
        } finally {
            result.cancel()
            Dispatchers.resetMain()
        }
    }
}
