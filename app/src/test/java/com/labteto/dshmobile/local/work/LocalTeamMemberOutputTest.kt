package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.harness.jobs.JobMessageAdmission
import com.labteto.dshmobile.harness.jobs.JobStartResult
import com.labteto.dshmobile.harness.session.SessionProjectionRegistry
import com.labteto.dshmobile.local.LocalHarnessState
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.ui.screens.local.TeamOutputKey
import com.labteto.dshmobile.ui.screens.local.TeamOutputState
import com.labteto.dshmobile.ui.screens.local.readMemberOutput
import com.labteto.dshmobile.uicontract.UiCommandReceipt
import com.labteto.dshmobile.uicontract.UiWorkTeamResult
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class LocalTeamMemberOutputTest {
    private class Fixture {
        private val state = LocalRuntimeStateStore()
        private val member = LocalAgentTeamMemberUiState(
            id = "member", jobId = "job", name = "helper", description = "",
            phase = "active", activity = "completed",
        )
        init {
            state.initialize(LocalHarnessState(sessionId = "a", loading = false))
            show()
        }
        fun show(id: String = "member", job: String = "job") {
            state.projection.update { current ->
                current.copy(work = current.work.copy(team = LocalAgentTeamUiState(
                    members = listOf(member.copy(id = id, jobId = job)),
                )))
            }
        }
        fun remove() = state.projection.update { current ->
            current.copy(work = current.work.copy(team = LocalAgentTeamUiState()))
        }
        fun reactivate() {
            state.activateSession("b")
            state.activateSession("a")
        }
        var reads = 0
        var read: () -> String = { "first result" }
        private val control = Proxy.newProxyInstance(
            LocalAgentControlPort::class.java.classLoader, arrayOf(LocalAgentControlPort::class.java),
        ) { _, method, args ->
            check(method.name == "teamReadOutput")
            check(args?.toList() == listOf("a", "member", "job"))
            reads++
            read()
        } as LocalAgentControlPort
        val controller = LocalWorkAgentController(state, control, LocalWorkTeamUiProjection(
            LocalAgentTeamRuntime(
                state.jobManager,
                { _, _, _, _, _, _, _, _, _, _ -> JobStartResult(false, null, "unused") },
                { _, _, _ -> JobMessageAdmission(false, false, false, "unused") },
                { error("No durable output in a synthetic read") },
                SessionProjectionRegistry(),
            ),
            LocalWorkRunRegistry(state), state,
        ))
        val identity = requireNotNull(controller.snapshot().identity)
        fun result() = controller.readOutput(identity, "member", "job")
    }

    @Test fun removedOrReassignedMemberIsRejectedWithoutLookingUpAnotherRun() {
        val f = Fixture()
        f.remove()
        assertTrue(f.result().receipt is UiCommandReceipt.Rejected)
        f.show(job = "new-job")
        assertTrue(f.result().receipt is UiCommandReceipt.Rejected)
        f.show(id = "other")
        assertTrue(f.result().receipt is UiCommandReceipt.Rejected)
        assertEquals(0, f.reads)
    }

    @Test fun ownerRechecksMembershipWhenReadFinishes() {
        val f = Fixture()
        f.read = { f.show(job = "new-job"); "obsolete result" }
        val late = f.result()
        assertTrue(late.receipt is UiCommandReceipt.Rejected)
        assertFalse(late.message.contains("obsolete result"))
        assertEquals(1, f.reads)
    }

    @Test fun failedAndRejectedReceiptsKeepLastGoodTextAndManualRetryWorksAfterCompletion() {
        val f = Fixture()
        val key = TeamOutputKey(f.identity, "member", "job")
        var panel = TeamOutputState(key)
        fun refresh() {
            panel = panel.receive(key, readMemberOutput(f.controller, key))
        }
        refresh()
        assertEquals("first result", panel.body)
        assertFalse(panel.failed)
        f.read = { error("not output text") }
        refresh()
        assertEquals("first result", panel.body)
        assertTrue(panel.failed)
        f.read = { "recovered" }
        refresh()
        assertEquals("recovered", panel.body)
        assertFalse(panel.failed)
        f.reactivate()
        refresh()
        assertEquals("recovered", panel.body)
        assertTrue(panel.failed)
        assertEquals(3, f.reads)
    }

    @Test fun resultsDoNotCrossMemberJobOrActivationAndNoBindingDoesNotRead() {
        val f = Fixture()
        val key = TeamOutputKey(f.identity, "member", "job")
        val latest = TeamOutputState(key, "latest")
        val old = UiWorkTeamResult(UiCommandReceipt.Accepted, "old")
        for (other in listOf(
            key.copy(memberId = "different"),
            key.copy(jobId = "different"),
            key.copy(identity = f.identity.copy(activationId = "different")),
        )) {
            assertSame(latest, latest.receive(other, old))
            assertSame(latest, latest.receive(other, UiWorkTeamResult(UiCommandReceipt.Failed("read"), "error")))
        }
        assertTrue(readMemberOutput(f.controller, key.copy(identity = null)).receipt is UiCommandReceipt.Rejected)
        assertEquals(0, f.reads)
    }
}
