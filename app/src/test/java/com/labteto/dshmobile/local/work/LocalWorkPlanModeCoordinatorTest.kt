package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.local.LocalHarnessState
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.interaction.LocalApproval
import com.labteto.dshmobile.local.interaction.LocalQuestion
import com.labteto.dshmobile.local.model.LocalModelHistoryBuffer
import com.labteto.dshmobile.local.model.LocalModelState
import com.labteto.dshmobile.local.model.LocalCanonicalModelCodec
import com.labteto.dshmobile.local.model.applyRuntimeSystemPromptUpdate
import com.labteto.dshmobile.local.model.validateCanonicalModelHistory
import com.labteto.dshmobile.local.model.LocalToolCall
import com.labteto.dshmobile.local.model.workSystemPrompt
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeKind
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeRegistry
import com.labteto.dshmobile.local.session.LocalSessionEventLogRegistry
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalWorkPlanModeCoordinatorTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun regeneratingAPlanContinuesTheSameWorkQuestionWithoutApprovingOrStartingNewTask() = runTest {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(
            sessionId = "plan-rewrite", loading = false, usageMode = LocalUsageMode.WORK,
        ))
        val logs = LocalSessionEventLogRegistry(
            File(temporary.root, "plan-regenerate").apply { mkdirs() }, json,
        )
        var work = LocalWorkState(planMode = true)
        val port = object : LocalWorkStatePort {
            override fun snapshot(): LocalWorkState = work
            override fun update(transform: (LocalWorkState) -> LocalWorkState) {
                work = transform(work)
            }
        }
        val call = LocalToolCall("replan-call", "exit_plan_mode", buildJsonObject { }, "{}")
        val awaiting = async {
            exitWorkPlanMode(
                call = call,
                plan = "第一版方案",
                state = port,
                interactions = runtime.foregroundInteractions,
                eventLog = logs.get("plan-rewrite"),
                persist = { error("重新规划不得提交已批准计划") },
            )
        }
        runCurrent()
        val question = requireNotNull(runtime.state.value.work.pendingQuestion)
        assertEquals("replan-call", question.callId)
        assertTrue(question.options.contains("重新生成方案"))
        assertTrue(runtime.foregroundInteractions.answerQuestionFromUi(requireNotNull(question.requestId), "重新生成方案"))
        assertTrue(awaiting.await().contains("再次调用 exit_plan_mode"))
        assertTrue(work.planMode)
        assertEquals(null, logs.get("plan-rewrite").latest("plan/approved"))
        logs.clearAndEvict(setOf("plan-rewrite"))
    }

    @Test
    fun longPlanApprovalShowsEveryCharacterAndPersistsAllSteps() = runTest {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(sessionId = "complete-plan", loading = false,
            usageMode = LocalUsageMode.WORK))
        val logs = LocalSessionEventLogRegistry(
            File(temporary.root, "complete-plan-logs").apply { mkdirs() }, json,
        )
        var work = LocalWorkState(planMode = true)
        val port = object : LocalWorkStatePort {
            override fun snapshot() = work
            override fun update(transform: (LocalWorkState) -> LocalWorkState) {
                work = transform(work)
            }
        }
        val plan = (1..40).joinToString("\n") { index ->
            "第${index}步：" + "需要保留完整验收要求".repeat(35)
        }
        assertTrue(plan.length > 8_000)
        val call = LocalToolCall("long-plan-approval", "exit_plan_mode", buildJsonObject {}, "{}")
        val pending = async {
            exitWorkPlanMode(call, plan, port, runtime.foregroundInteractions,
                logs.get("complete-plan"), persist = {})
        }
        runCurrent()
        val question = requireNotNull(runtime.state.value.work.pendingQuestion)
        assertTrue("审批必须展示完整方案", question.question.endsWith(plan))
        assertTrue(runtime.foregroundInteractions.answerQuestionFromUi(requireNotNull(question.requestId), "批准并进入执行模式"))
        assertEquals(APPROVED_PLAN_TOOL_RESULT, pending.await())
        assertFalse(work.planMode)
        assertEquals(40, work.plan.size)
        assertEquals(plan.lines().map(String::trim), work.plan)
        val approved = requireNotNull(logs.get("complete-plan").latest("plan/approved"))
        val saved = requireNotNull(approved.data["items"] as? JsonArray)
        assertEquals(40, saved.size)
        assertEquals(work.plan.last(), saved.last().jsonPrimitive.content)
        logs.clearAndEvict(setOf("complete-plan"))
    }

    @Test
    fun emptyPlanCannotClaimUserApprovalAndCannotExitPlanningMode() = runTest {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(sessionId = "empty-plan", loading = false,
            usageMode = LocalUsageMode.WORK))
        val log = LocalSessionEventLogRegistry(
            File(temporary.root, "empty-plan-logs").apply { mkdirs() }, json,
        )
        var work = LocalWorkState(planMode = true)
        val port = object : LocalWorkStatePort {
            override fun snapshot() = work
            override fun update(transform: (LocalWorkState) -> LocalWorkState) {
                work = transform(work)
            }
        }
        val failed = runCatching {
            exitWorkPlanMode(LocalToolCall("empty", "exit_plan_mode", buildJsonObject {}, "{}"),
                "  ", port, runtime.foregroundInteractions, log.get("empty-plan"), persist = {})
        }
        assertTrue(failed.isFailure)
        assertTrue(work.planMode)
        assertEquals(null, runtime.state.value.work.pendingQuestion)
        assertEquals(null, log.get("empty-plan").latest("plan/approved"))
        log.clearAndEvict(setOf("empty-plan"))
    }

    @Test
    fun planModeCommitsInWorkBoundaryAndUpdatesForegroundPrompt() {
        val fixture = fixture()
        fixture.runtime.foregroundRunHandle.modelHistory.prepend(buildJsonObject {
            put("role", "system")
            put("content", workSystemPrompt("/workspace", false))
        })

        assertTrue(fixture.coordinator.setEnabled(true))
        assertTrue(fixture.runtime.state.value.work.planMode)
        assertTrue(
            fixture.logs.get("work").latest("plan/mode")
                ?.data?.get("active")?.jsonPrimitive?.booleanOrNull == true,
        )
        val promptText = fixture.runtime.foregroundRunHandle.modelHistory.snapshot()
            .mapNotNull { it["content"]?.jsonPrimitive?.contentOrNull }
            .joinToString("\n")
        assertTrue(promptText.contains("规划模式"))
        assertTrue(fixture.runtime.state.value.kernel.contextChars > 0)

        fixture.logs.clearAndEvict(setOf("work"))
    }

    @Test
    fun currentSessionOwnerBlocksPlanModeButUnrelatedSessionDoesNot() {
        val fixture = fixture()
        val currentLease = requireNotNull(
            LocalSessionRuntimeRegistry.tryAcquire("work", LocalSessionRuntimeKind.FOREGROUND),
        )
        try {
            assertFalse(fixture.coordinator.setEnabled(true))
        } finally {
            currentLease.close()
        }

        val unrelatedLease = requireNotNull(
            LocalSessionRuntimeRegistry.tryAcquire("other", LocalSessionRuntimeKind.FOREGROUND),
        )
        try {
            assertTrue(fixture.coordinator.setEnabled(true))
        } finally {
            unrelatedLease.close()
        }
        fixture.logs.clearAndEvict(setOf("work"))
    }

    @Test
    fun chatOrLoadingStateCannotEnterWorkPlanMode() {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(
            LocalHarnessState(
                loading = false,
                sessionId = "chat",
                usageMode = LocalUsageMode.CHAT,
                workspacePath = "/workspace",
            ),
        )
        val registry = LocalWorkRunRegistry(runtime)
        val logs = LocalSessionEventLogRegistry(
            sessionsRoot = File(temporary.root, "blocked").apply { mkdirs() },
            json = json,
        )
        val coordinator = LocalWorkPlanModeCoordinator(runtime, registry, logs)

        assertFalse(coordinator.setEnabled(true))
        runtime.projection.update { it.copy(
            usageMode = LocalUsageMode.WORK,
            loading = true,
        ) }
        assertFalse(coordinator.setEnabled(true))
        assertFalse(runtime.state.value.work.planMode)
    }

    @Test
    fun failedEventWriteDoesNotPublishModeOrMutateModelHistoryAndReleasesOwner() {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(
            loading = false, sessionId = "broken", usageMode = LocalUsageMode.WORK,
        ))
        runtime.foregroundRunHandle.modelHistory.prepend(buildJsonObject {
            put("role", "system")
            put("content", workSystemPrompt("/workspace", false))
        })
        val originalHistory = runtime.foregroundRunHandle.modelHistory.snapshot()
        val root = File(temporary.root, "blocked-log-root").apply { writeText("file, not directory") }
        val logs = LocalSessionEventLogRegistry(root, json)
        val coordinator = LocalWorkPlanModeCoordinator(runtime, LocalWorkRunRegistry(runtime), logs)

        val failure = runCatching { coordinator.setEnabled(true) }.exceptionOrNull()
        assertTrue(failure != null)
        assertFalse(runtime.state.value.work.planMode)
        org.junit.Assert.assertEquals(originalHistory, runtime.foregroundRunHandle.modelHistory.snapshot())
        assertFalse(LocalSessionRuntimeRegistry.hasLiveOwner("broken"))
    }

    @Test
    fun restoredPendingPlanReviewOrApprovalCannotReleaseReadOnlyMode() {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(
            loading = false, sessionId = "pending-plan", usageMode = LocalUsageMode.WORK,
        ))
        val ownerState = runtime.projection
        val logs = LocalSessionEventLogRegistry(
            sessionsRoot = File(temporary.root, "pending-plan-logs").apply { mkdirs() },
            json = json,
        )
        val coordinator = LocalWorkPlanModeCoordinator(runtime, LocalWorkRunRegistry(runtime), logs)
        ownerState.update { it.copy(work = LocalWorkState(
            planMode = true,
            pendingQuestion = LocalQuestion(
                callId = "plan-review", question = "Harness 已完成计划，是否批准并进入执行模式？",
            ),
        )) }

        assertFalse(coordinator.setEnabled(false))
        assertTrue(runtime.state.value.work.planMode)
        assertTrue(logs.get("pending-plan").latest("plan/mode") == null)

        ownerState.update { it.copy(work = LocalWorkState(
            planMode = true,
            pendingApproval = LocalApproval(
                callId = "tool-approval", toolName = "bash", summary = "执行",
                arguments = "{}", access = "process",
            ),
        )) }
        assertFalse(coordinator.setEnabled(false))
        assertTrue(runtime.state.value.work.planMode)
        assertTrue(logs.get("pending-plan").latest("plan/mode") == null)
        logs.clearAndEvict(setOf("pending-plan"))
    }


    @Test
    fun approvalDoesNotInsertSystemInstructionBeforeOutstandingToolReceipt() = runTest {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(
            sessionId = "plan-approved", loading = false, usageMode = LocalUsageMode.WORK,
        ))
        val logs = LocalSessionEventLogRegistry(
            File(temporary.root, "plan-approved-logs").apply { mkdirs() }, json,
        )
        var work = LocalWorkState(planMode = true)
        val port = object : LocalWorkStatePort {
            override fun snapshot(): LocalWorkState = work
            override fun update(transform: (LocalWorkState) -> LocalWorkState) {
                work = transform(work)
            }
        }
        val history = LocalModelHistoryBuffer().apply {
            append(buildJsonObject { put("role", "system"); put("content", "旧规则") })
            append(buildJsonObject {
                put("role", "assistant")
                put("tool_calls", JsonArray(listOf(buildJsonObject {
                    put("id", "approve-call")
                    put("type", "function")
                    put("function", buildJsonObject {
                        put("name", "exit_plan_mode")
                        put("arguments", "{}")
                    })
                })))
            })
        }
        val beforeApproval = history.snapshot()
        val call = LocalToolCall("approve-call", "exit_plan_mode", buildJsonObject {}, "{}")
        var persisted = false
        val awaiting = async {
            exitWorkPlanMode(
                call = call,
                plan = "先调查，再执行",
                state = port,
                interactions = runtime.foregroundInteractions,
                eventLog = logs.get("plan-approved"),
                persist = { persisted = true },
            )
        }
        runCurrent()
        val question = requireNotNull(runtime.state.value.work.pendingQuestion)
        assertTrue(runtime.foregroundInteractions.answerQuestionFromUi(requireNotNull(question.requestId), "批准并进入执行模式"))
        assertEquals(APPROVED_PLAN_TOOL_RESULT, awaiting.await())
        assertTrue(persisted)
        assertFalse(work.planMode)
        assertEquals(beforeApproval, history.snapshot())

        // The Work event sink first persists the matching result, THEN refreshes the prompt.
        history.append(buildJsonObject {
            put("role", "tool"); put("tool_call_id", "approve-call"); put("content", APPROVED_PLAN_TOOL_RESULT)
        })
        applyRuntimeSystemPromptUpdate(history, "执行规则", LocalModelState())
        assertEquals(listOf("system", "assistant", "tool", "system"),
            history.snapshot().map { it["role"]?.jsonPrimitive?.contentOrNull })
        validateCanonicalModelHistory(history.snapshot().map(LocalCanonicalModelCodec::message))
        logs.clearAndEvict(setOf("plan-approved"))
    }
    private fun fixture(): Fixture {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(
            LocalHarnessState(
                loading = false,
                sessionId = "work",
                usageMode = LocalUsageMode.WORK,
                workspacePath = "/workspace",
            ),
        )
        val registry = LocalWorkRunRegistry(runtime)
        val logs = LocalSessionEventLogRegistry(
            sessionsRoot = File(temporary.root, "sessions").apply { mkdirs() },
            json = json,
        )
        return Fixture(runtime, logs, LocalWorkPlanModeCoordinator(runtime, registry, logs))
    }

    private data class Fixture(
        val runtime: LocalRuntimeStateStore,
        val logs: LocalSessionEventLogRegistry,
        val coordinator: LocalWorkPlanModeCoordinator,
    )
}
