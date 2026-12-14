package com.labteto.dshmobile.local.work

import android.content.SharedPreferences
import com.labteto.dshmobile.local.uiBindingIdentity
import com.labteto.dshmobile.uicontract.UiApprovalOrigin
import com.labteto.dshmobile.uicontract.UiApprovalScope
import com.labteto.dshmobile.uicontract.UiApprovalChange
import com.labteto.dshmobile.local.LocalHarnessState
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.interaction.LocalApproval
import com.labteto.dshmobile.local.interaction.LocalApprovalMode
import com.labteto.dshmobile.local.interaction.LocalApprovalPreferences
import com.labteto.dshmobile.local.runtime.LocalAgentRunHandle
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.session.LocalHarnessSession
import com.labteto.dshmobile.local.session.LocalSessionEventLogRegistry
import java.lang.reflect.Proxy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class LocalWorkApprovalCoordinatorTest {
    @get:Rule val temporary = TemporaryFolder()

    private class Preferences {
        var commitSucceeds = true
        var committed = emptyMap<String, String?>()
        private val values = mutableMapOf<String, Boolean>()
        private val strings = mutableMapOf<String, String?>()
        private val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "putBoolean" -> { values[args!![0] as String] = args[1] as Boolean; proxy }
                "putString" -> { strings[args!![0] as String] = args[1] as String?; proxy }
                "remove" -> {
                    val key = args!![0] as String
                    values.remove(key)
                    strings.remove(key)
                    proxy
                }
                "commit" -> commitSucceeds.also { if (it) committed = strings.toMap() }
                "apply" -> null
                else -> error("Unexpected editor call: ${method.name}")
            }
        } as SharedPreferences.Editor
        val shared = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader, arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "contains" -> {
                    val key = args!![0] as String
                    values.containsKey(key) || strings.containsKey(key)
                }
                "getBoolean" -> values[args!![0] as String] ?: args[1]
                "getString" -> strings[args!![0] as String] ?: args[1]
                "edit" -> editor
                else -> error("Unexpected preference call: ${method.name}")
            }
        } as SharedPreferences
        val store = LocalApprovalPreferences(shared).apply { setSafeAutoApprovalEnabled(false) }
    }

    private inner class Fixture {
        val storage = Preferences()
        val preferences = storage.store
        val events = LocalSessionEventLogRegistry(temporary.newFolder(), Json)
        val runtime = LocalRuntimeStateStore()
        init {
            runtime.initialize(LocalHarnessState(loading = false, sessionId = "a", safeAutoApprovalEnabled = false))
        }
        val runtimeOwnerState = runtime.projection
        val runs = LocalWorkRunRegistry(runtime)
        val approvals = LocalWorkApprovalCoordinator(preferences, events, runtime, runs)
        fun origin(binding: LocalWorkRunBinding? = null): UiApprovalOrigin {
            binding?.let(runs::mirrorVisible)
            return UiApprovalOrigin(
                requireNotNull(runtime.uiBindingIdentity(runtime.state.value)),
                requireNotNull(runtime.state.value.work.pendingApproval?.requestId),
            )
        }

        fun confirm(mode: LocalApprovalMode, origin: UiApprovalOrigin? = null): UiApprovalChange =
            approvals.confirm(requireNotNull(approvals.review(mode, origin)), UiApprovalScope.INCLUDE_LISTED)

        fun binding(id: String) = LocalWorkRunBinding(
            sessionId = id,
            initialState = LocalHarnessState(
                loading = false,
                sessionId = id,
                usageMode = LocalUsageMode.WORK,
                safeAutoApprovalEnabled = false,
            ).toLocalWorkRunState(),
            sessionBase = LocalHarnessSession(id = id, usageMode = LocalUsageMode.WORK),
            runHandle = LocalAgentRunHandle(
                initialSessionId = id,
                maxPendingInputs = 8,
            ),
            eventLog = events.get(id),
        ).also(runs::attach)
    }

    @Test fun unsuccessfulCommitKeepsWaitersAndReadBackConservative() = runTest {
        val f = Fixture()
        val a = f.binding("a")
        val b = f.binding("b")
        val first = async { a.interactions.awaitApproval(approval("one")) }
        val second = async { b.interactions.awaitApproval(approval("two")) }
        runCurrent()
        f.storage.commitSucceeds = false
        try {
            val result = runCatching { f.approvals.setApprovalModeFromUi(LocalApprovalMode.AUTO) }
            assertTrue(result.isFailure)
            assertEquals(LocalApprovalMode.MANUAL, f.preferences.currentMode())
            assertEquals(LocalApprovalMode.MANUAL, LocalApprovalPreferences(f.storage.shared).currentMode())
            assertEquals("manual", f.storage.committed["approval_mode"])
            assertFalse(f.runtime.state.value.safeAutoApprovalEnabled)
            assertFalse(a.state.value.safeAutoApprovalEnabled)
            assertFalse(b.state.value.safeAutoApprovalEnabled)
            assertFalse(first.isCompleted || second.isCompleted)
            assertNull(a.eventLog.latest("approval/mode"))
            f.storage.commitSucceeds = true
            f.preferences.setApprovalMode(LocalApprovalMode.AUTO)
            assertEquals("auto", f.storage.committed["approval_mode"])
            assertEquals(LocalApprovalMode.AUTO, LocalApprovalPreferences(f.storage.shared).currentMode())
        } finally {
            a.interactions.cancelAll()
            b.interactions.cancelAll()
        }
    }

    @Test fun changingFuturePolicyLeavesBothExistingWaitersForIndividualDecisions() = runTest {
        val f = Fixture()
        val a = f.binding("a")
        val b = f.binding("b")
        val first = async { a.interactions.awaitApproval(approval("first")) }
        val second = async { b.interactions.awaitApproval(approval("second")) }
        runCurrent()
        try {
            f.approvals.setApprovalModeFromUi(LocalApprovalMode.AUTO)
            assertEquals(LocalApprovalMode.AUTO, f.preferences.currentMode())
            assertNotNull(a.interactions.pendingApprovalForUi())
            assertNotNull(b.interactions.pendingApprovalForUi())
            assertNotNull(f.events.get("b").latest("approval/mode"))
        } finally {
            a.interactions.cancelAll()
            b.interactions.cancelAll()
        }
        assertFalse(first.await())
        assertFalse(second.await())
    }

    @Test fun futureOnlyFromAnOpenRequestDoesNotGrantItOrOtherRuns() = runTest {
        val f = Fixture()
        val a = f.binding("a")
        val b = f.binding("b")
        val first = async { a.interactions.awaitApproval(approval("duplicate")) }
        val second = async { b.interactions.awaitApproval(approval("duplicate")) }
        runCurrent()
        val request = f.origin(a)
        val review = requireNotNull(f.approvals.review(LocalApprovalMode.AUTO, request))
        assertEquals(2, review.pending.size)
        assertEquals(2, review.eligibleCount)
        assertEquals(UiApprovalChange.Applied(0), f.approvals.confirm(review, UiApprovalScope.FUTURE_ONLY))
        assertEquals(UiApprovalChange.Expired, f.approvals.confirm(review, UiApprovalScope.INCLUDE_LISTED))
        assertEquals(request.requestId, a.interactions.pendingApprovalForUi()?.requestId)
        assertNotNull(b.interactions.pendingApprovalForUi())
        a.interactions.cancelAll()
        b.interactions.cancelAll()
        assertFalse(first.await())
        assertFalse(second.await())
    }

    @Test fun changedSetWithSameModelIdNeedsFreshConsentAndFailedSaveGrantsNothing() = runTest {
        val f = Fixture()
        val a = f.binding("a")
        val b = f.binding("b")
        val first = async { a.interactions.awaitApproval(approval("first")) }
        val second = async { b.interactions.awaitApproval(approval("reuse")) }
        runCurrent()
        val review = requireNotNull(f.approvals.review(LocalApprovalMode.AUTO))
        b.interactions.cancelAll()
        assertFalse(second.await())
        val replacement = async { b.interactions.awaitApproval(approval("reuse")) }
        runCurrent()
        assertEquals(UiApprovalChange.Expired, f.approvals.confirm(review, UiApprovalScope.INCLUDE_LISTED))
        f.storage.commitSucceeds = false
        assertEquals(UiApprovalChange.SaveFailed, f.confirm(LocalApprovalMode.AUTO, f.origin(a)))
        assertFalse(f.preferences.isSafeAutoApprovalEnabled())
        assertNotNull(a.interactions.pendingApprovalForUi())
        assertNotNull(b.interactions.pendingApprovalForUi())
        f.storage.commitSucceeds = true
        assertEquals(UiApprovalChange.Applied(2), f.confirm(LocalApprovalMode.AUTO))
        assertTrue(first.await())
        assertTrue(replacement.await())
    }

    @Test fun reviewDistinguishesTargetsWithoutEchoingArgumentsOrSummaries() = runTest {
        val f = Fixture()
        val a = f.binding("a")
        val b = f.binding("b")
        fun example(path: String) = approval("same").copy(
            arguments = """{"path":"/private/$path.txt","text":"do not display"}""",
            summary = "do not display either",
        )
        val first = async { a.interactions.awaitApproval(example("orange")) }
        val second = async { b.interactions.awaitApproval(example("yellow")) }
        runCurrent()
        val review = requireNotNull(f.approvals.review(LocalApprovalMode.DEFAULT))
        assertEquals(2, review.pending.map { it.target }.distinct().size)
        assertEquals(0, review.eligibleCount)
        assertFalse(review.pending.toString().contains("private"))
        assertFalse(review.pending.toString().contains("do not display"))
        a.interactions.cancelAll()
        b.interactions.cancelAll()
        assertFalse(first.await())
        assertFalse(second.await())
    }

    @Test fun dialogReviewExpiresWhenTheVisibleRequestNoLongerMatchesItsOwner() = runTest {
        val f = Fixture()
        val a = f.binding("a")
        val waiting = async { a.interactions.awaitApproval(approval("dialog", true)) }
        runCurrent()
        val original = f.origin(a)
        val review = requireNotNull(f.approvals.review(LocalApprovalMode.AUTO, original))
        f.runtimeOwnerState.update { it.copy(work = it.work.copy(pendingApproval = null)) }
        try {
            assertFalse(f.approvals.grantDeviceTurn(original))
            assertEquals(UiApprovalChange.Expired, f.approvals.confirm(review, UiApprovalScope.INCLUDE_LISTED))
            assertFalse(f.preferences.isSafeAutoApprovalEnabled())
            assertNotNull(a.interactions.pendingApprovalForUi())
        } finally { a.interactions.cancelAll() }
        assertFalse(waiting.await())
    }

    @Test fun defaultScopeOnlyApprovesTheListedLowImpactWaiter() = runTest {
        val f = Fixture()
        val a = f.binding("a")
        val b = f.binding("b")
        val first = async { a.interactions.awaitApproval(approval("a").copy(canAutoApproveSafely = true)) }
        val second = async { b.interactions.awaitApproval(approval("b")) }
        runCurrent()
        val review = requireNotNull(f.approvals.review(LocalApprovalMode.DEFAULT))
        assertEquals(1, review.eligibleCount)
        assertEquals(UiApprovalChange.Applied(1), f.approvals.confirm(review, UiApprovalScope.INCLUDE_LISTED))
        assertTrue(first.await())
        assertNotNull(b.interactions.pendingApprovalForUi())
        b.interactions.cancelAll()
        assertFalse(second.await())
    }

    @Test fun oldForegroundCleanupCannotHideTheNewRunWithTheSameModelCall() = runTest {
        val f = Fixture()
        val old = f.runtime.foregroundInteractions
        val first = async { old.awaitApproval(approval("reused")) }
        runCurrent()
        val oldId = requireNotNull(old.pendingApprovalForUi()?.requestId)
        val binding = f.binding("a")
        val next = async { binding.interactions.awaitApproval(approval("reused")) }
        runCurrent()
        val newId = requireNotNull(binding.interactions.pendingApprovalForUi()?.requestId)
        assertNotEquals(oldId, newId)
        try {
            assertTrue(old.answerApprovalFromUi(oldId, false))
            // The current binding can be mirrored while the answered waiter is still unwinding.
            f.runs.mirrorVisible(binding)
            assertEquals(newId, f.runtime.state.value.work.pendingApproval?.requestId)
            runCurrent()
            assertFalse(first.await())
            assertEquals(newId, f.runtime.state.value.work.pendingApproval?.requestId)
            assertTrue(binding.interactions.answerApprovalFromUi(newId, true))
            assertTrue(next.await())
        } finally {
            old.cancelAll()
            binding.interactions.cancelAll()
        }
    }

    @Test fun preferenceFlowUpdatesExistingAndLateRunProjectionsWithoutCoordinatorFanOut() {
        val f = Fixture()
        val a = f.binding("a")
        f.preferences.setSafeAutoApprovalEnabled(true)

        assertTrue(f.preferences.enabled.value)
        assertTrue(f.runtime.state.value.safeAutoApprovalEnabled)
        assertTrue(a.state.value.safeAutoApprovalEnabled)

        val b = f.binding("b")
        assertTrue(b.state.value.safeAutoApprovalEnabled)
        f.preferences.setSafeAutoApprovalEnabled(false)
        assertFalse(a.state.value.safeAutoApprovalEnabled)
        assertFalse(b.state.value.safeAutoApprovalEnabled)
    }

    @Test fun defaultModeResolvesOnlySafePendingApproval() = runTest {
        val f = Fixture()
        val a = f.binding("a")
        val safe = async {
            a.interactions.awaitApproval(
                LocalApproval("safe", "read", "读取", "{}", "read_only", canAutoApproveSafely = true),
            )
        }
        runCurrent()
        f.confirm(LocalApprovalMode.DEFAULT)
        assertTrue(safe.await())
        assertEquals(LocalApprovalMode.DEFAULT, f.preferences.currentMode())

        val risky = async {
            a.interactions.awaitApproval(
                LocalApproval("risk", "bash", "执行", "{}", "process", canAutoApproveSafely = false),
            )
        }
        runCurrent()
        assertEquals(UiApprovalChange.Expired, f.confirm(LocalApprovalMode.DEFAULT))
        assertFalse(risky.isCompleted)
        a.interactions.cancelAll()
        assertFalse(risky.await())
    }

    @Test fun detachedRunStopsObservingGlobalApprovalProjection() {
        val f = Fixture()
        val a = f.binding("a")
        assertSame(a, f.runs.detach("a"))

        f.preferences.setSafeAutoApprovalEnabled(true)
        assertTrue(f.runtime.state.value.safeAutoApprovalEnabled)
        assertFalse(a.state.value.safeAutoApprovalEnabled)

        f.runs.attach(a)
        assertTrue(a.state.value.safeAutoApprovalEnabled)
    }

    @Test fun runtimeInitializationProjectsCurrentApprovalAuthority() {
        val preferences = Preferences().store
        preferences.setSafeAutoApprovalEnabled(true)
        val runtime = LocalRuntimeStateStore()
        runtime.bindApprovalPreferences(preferences)
        runtime.initialize(LocalHarnessState(
            loading = false, sessionId = "fresh", safeAutoApprovalEnabled = false,
        ))
        assertTrue(runtime.state.value.safeAutoApprovalEnabled)
    }

    private fun approval(id: String, device: Boolean = false) = LocalApproval(
        id, "tool", "执行工具", "{}", "device_write", canApproveDeviceTurn = device,
    )

    @Test fun globalEnableResolvesEveryWaitingRunAndDisableUpdatesEveryProjection() = runTest {
        val f = Fixture()
        val a = f.binding("a")
        val b = f.binding("b")
        val first = async { a.interactions.awaitApproval(approval("first")) }
        val second = async { b.interactions.awaitApproval(approval("second")) }
        runCurrent()

        f.confirm(LocalApprovalMode.AUTO, f.origin(a))

        assertTrue(first.await())
        assertTrue(second.await())
        assertTrue(f.preferences.isSafeAutoApprovalEnabled())
        assertTrue(a.state.value.safeAutoApprovalEnabled)
        assertTrue(b.state.value.safeAutoApprovalEnabled)
        assertTrue(f.runtime.state.value.safeAutoApprovalEnabled)
        assertNotNull(f.events.get("b").latest("approval/mode"))

        f.approvals.setApprovalModeFromUi(LocalApprovalMode.MANUAL)
        assertFalse(f.preferences.isSafeAutoApprovalEnabled())
        assertFalse(a.state.value.safeAutoApprovalEnabled)
        assertFalse(b.state.value.safeAutoApprovalEnabled)
        assertFalse(f.runtime.state.value.safeAutoApprovalEnabled)
    }

    @Test fun failedSessionAuditLogCannotStrandOtherRunsAfterGlobalPolicyCommits() = runTest {
        val f = Fixture()
        val a = f.binding("a")
        val blocked = temporary.newFolder("blocked")
        val eventFile = java.io.File(blocked, "events.jsonl")
        val brokenLog = com.labteto.dshmobile.local.session.LocalSessionEventLog(eventFile, Json)
        com.labteto.dshmobile.local.blockEventLogWritesAfterOpen(eventFile)
        val b = LocalWorkRunBinding(
            sessionId = "b",
            initialState = LocalHarnessState(
                loading = false,
                sessionId = "b",
                usageMode = LocalUsageMode.WORK,
            ).toLocalWorkRunState(),
            sessionBase = LocalHarnessSession(id = "b", usageMode = LocalUsageMode.WORK),
            runHandle = LocalAgentRunHandle(
                initialSessionId = "b",
                maxPendingInputs = 8,
            ),
            eventLog = brokenLog,
        ).also(f.runs::attach)
        val c = f.binding("c")
        val first = async { a.interactions.awaitApproval(approval("first")) }
        val second = async { b.interactions.awaitApproval(approval("second")) }
        val third = async { c.interactions.awaitApproval(approval("third")) }
        runCurrent()
        try {
            f.confirm(LocalApprovalMode.AUTO, f.origin(a))
            assertTrue(first.await())
            assertTrue(second.await())
            assertTrue(third.await())
            assertTrue(f.preferences.isSafeAutoApprovalEnabled())
            assertNotNull(f.runtime.state.value.error)
            assertNotNull(c.eventLog.latest("approval/mode"))
        } finally { brokenLog.close() }
    }

    @Test fun staleOrAlreadyAnsweredClickCannotChangePolicyOrGrantDeviceLease() = runTest {
        val f = Fixture()
        val a = f.binding("a")
        val wait = async { a.interactions.awaitApproval(approval("current", device = true)) }
        runCurrent()
        val request = f.origin(a)
        val stale = request.copy(requestId = "current") // same model call, not a waiter ID
        assertNull(f.approvals.review(LocalApprovalMode.AUTO, stale))
        assertFalse(f.approvals.grantDeviceTurn(stale))
        val review = requireNotNull(f.approvals.review(LocalApprovalMode.AUTO, request))
        assertFalse(f.preferences.isSafeAutoApprovalEnabled())
        assertFalse(a.state.value.work.deviceApprovalLease)
        assertFalse(wait.isCompleted)

        assertTrue(a.interactions.answerApprovalFromUi(request.requestId, false))
        // The UI projection may still show the request until the waiting coroutine resumes.
        assertEquals(UiApprovalChange.Expired, f.approvals.confirm(review, UiApprovalScope.INCLUDE_LISTED))
        assertFalse(f.approvals.grantDeviceTurn(request))
        assertFalse(f.preferences.isSafeAutoApprovalEnabled())
        assertFalse(a.state.value.work.deviceApprovalLease)
        assertFalse(wait.await())
    }

    @Test fun deviceLeaseIsLimitedToItsRunAndRevocationPreservesOtherSession() = runTest {
        val f = Fixture()
        val a = f.binding("a")
        val b = f.binding("b")
        val wait = async { a.interactions.awaitApproval(approval("device", device = true)) }
        runCurrent()
        assertTrue(f.approvals.grantDeviceTurn(f.origin(a)))
        assertTrue(wait.await())
        assertTrue(a.state.value.work.deviceApprovalLease)
        assertFalse(b.state.value.work.deviceApprovalLease)
        assertFalse(f.preferences.isSafeAutoApprovalEnabled())

        f.runtime.activateSession("b")
        f.runtimeOwnerState.update { it.copy(sessionId = "b") }
        f.approvals.disableDeviceApprovalLease(f.runtime.state.value.sessionId)
        assertTrue(a.state.value.work.deviceApprovalLease)
        f.runtime.activateSession("a")
        f.runtimeOwnerState.update { it.copy(sessionId = "a", work = it.work.copy(deviceApprovalLease = true)) }
        f.approvals.disableDeviceApprovalLease(f.runtime.state.value.sessionId)
        assertFalse(a.state.value.work.deviceApprovalLease)
        assertFalse(f.runtime.state.value.work.deviceApprovalLease)
    }

    @Test fun staleVisibleRevokeCannotClearNewForegroundRunLeaseDuringTransition() = runTest {
        val f = Fixture()
        val a = f.binding("a")
        val b = f.binding("b")
        a.state.value = a.state.value.copy(work = a.state.value.work.copy(deviceApprovalLease = true))
        b.state.value = b.state.value.copy(work = b.state.value.work.copy(deviceApprovalLease = true))
        f.runtimeOwnerState.update { it.copy(
            sessionId = "a",
            work = it.work.copy(deviceApprovalLease = true),
        ) }

        // Session identity advances before the visible projection switches away from A.
        f.runtime.activateSession("b")
        f.approvals.disableDeviceApprovalLease("a")

        assertFalse(a.state.value.work.deviceApprovalLease)
        assertFalse(f.runtime.state.value.work.deviceApprovalLease)
        assertTrue(b.state.value.work.deviceApprovalLease)
    }

    @Test fun ineligibleDeviceToolRemainsWaitingWithDurableRejection() = runTest {
        val f = Fixture()
        val a = f.binding("a")
        val wait = async { a.interactions.awaitApproval(approval("explicit")) }
        runCurrent()
        assertFalse(f.approvals.grantDeviceTurn(f.origin(a)))
        assertFalse(a.state.value.work.deviceApprovalLease)
        assertFalse(wait.isCompleted)
        assertNotNull(a.eventLog.latest("approval/device-lease-rejected"))
        a.interactions.cancelAll()
        assertFalse(wait.await())
    }

    @Test fun foregroundWaitUsesSharedInteractionOwnerAndTransitionCannotGrantApproval() = runTest {
        val f = Fixture()
        val wait = async { f.runtime.foregroundInteractions.awaitApproval(approval("foreground", true)) }
        runCurrent()
        val original = f.origin()
        val review = requireNotNull(f.approvals.review(LocalApprovalMode.AUTO, original))
        f.runtime.activateSession("next")
        assertFalse(f.approvals.grantDeviceTurn(original))
        assertFalse(f.runtime.state.value.work.deviceApprovalLease)
        assertFalse(wait.isCompleted)
        f.runtime.activateSession("a")
        assertFalse(f.approvals.grantDeviceTurn(original))
        assertEquals(UiApprovalChange.Expired, f.approvals.confirm(review, UiApprovalScope.FUTURE_ONLY))
        assertFalse(f.preferences.isSafeAutoApprovalEnabled())
        assertTrue(f.approvals.grantDeviceTurn(f.origin()))
        assertTrue(wait.await())
        assertTrue(f.runtime.state.value.work.deviceApprovalLease)
    }
}
