package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.agent.LocalForegroundAction
import com.labteto.dshmobile.local.agent.foregroundActionOf
import com.labteto.dshmobile.harness.agent.AgentEvent
import com.labteto.dshmobile.harness.agent.AgentToolCall
import com.labteto.dshmobile.harness.agent.AgentToolSideEffect
import com.labteto.dshmobile.harness.session.ModelHistoryCheckpointCodec
import com.labteto.dshmobile.harness.session.RecoveredToolResult
import com.labteto.dshmobile.harness.session.SessionRecovery
import com.labteto.dshmobile.harness.session.SessionRepairResult
import com.labteto.dshmobile.local.agent.LocalAgentRunPolicy
import com.labteto.dshmobile.local.context.buildTrustedWorkCheckpointModelMessage
import com.labteto.dshmobile.local.work.LocalWorkCheckpoint
import com.labteto.dshmobile.local.runtime.LOCAL_AGENT_RUN_INPUT_EVENT
import com.labteto.dshmobile.local.runtime.LOCAL_AGENT_RUN_CHECKPOINT_EVENT
import com.labteto.dshmobile.local.runtime.LOCAL_AUTOMATION_RUN_CHECKPOINT_EVENT
import com.labteto.dshmobile.local.runtime.LOCAL_SUBAGENT_RUN_CHECKPOINT_EVENT
import com.labteto.dshmobile.local.runtime.LocalAgentRunCheckpointStatus
import com.labteto.dshmobile.local.runtime.LocalAgentRunCoordinator
import com.labteto.dshmobile.local.runtime.LocalAgentRunKind
import com.labteto.dshmobile.local.runtime.LocalAgentRunRecoveryContextPolicy
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import com.labteto.dshmobile.local.work.LocalWorkRecoveryContextPolicy
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAgentRunCoordinatorTest {
    // Older checkpoints and non-foreground sessions have no per-turn action metadata.
    private val legacyTaskPolicy = LocalAgentRunPolicy(toolsEnabled = true, allowToolExecution = true)
    private val legacyTextPolicy = LocalAgentRunPolicy(toolsEnabled = false, allowToolExecution = false)

    @Test
    fun explicitTaskRecoveryKeepsItsOwnActionButPlainRepliesAreNotReplayed() {
        for (action in listOf(LocalForegroundAction.TASK, LocalForegroundAction.TEAM, LocalForegroundAction.REPLY)) {
            withCoordinator { coordinator, _ ->
                val context = coordinator.start(
                    sessionId = "s1", usageMode = LocalUsageMode.WORK,
                    model = "deepseek-flash", baseUrl = "https://api.deepseek.com", planMode = false,
                    policy = action.policy, safeAutoApprovalEnabled = false, maxSteps = 8,
                    allowMutation = action.policy.allowToolExecution, input = "hello", memoryInput = "hello",
                )
                val first = coordinator.recoveryDecision("s1", SessionRepairResult())
                if (action == LocalForegroundAction.REPLY) {
                    assertNull(first)
                } else {
                    assertEquals(action, foregroundActionOf(first?.queuedInput?.modelMessage))
                    coordinator.markRecoveryQueued("s1", context.runId)
                    val next = coordinator.recoveryDecision("s1", SessionRepairResult())
                    assertEquals(action, foregroundActionOf(next?.queuedInput?.modelMessage))
                }
            }
        }
    }

    @Test
    fun safeInterruptedRunQueuesStableContinuation() {
        withCoordinator { coordinator, log ->
            val context = coordinator.start(
                sessionId = "s1",
                usageMode = LocalUsageMode.WORK,
                model = "deepseek-flash",
                baseUrl = "https://api.deepseek.com",
                planMode = false,
                policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false,
                maxSteps = 16,
                input = "修复项目",
                memoryInput = "修复项目",
            )
            coordinator.recordEvent(context, AgentEvent.StepStarted(context.runId, 1))

            val decision = coordinator.recoveryDecision("s1", SessionRepairResult())

            assertNotNull(decision)
            assertEquals("run-recovery:" + context.runId, decision!!.queuedInput?.id)
            assertTrue(decision.queuedInput?.content.orEmpty().contains("继续执行"))
            assertNull(decision.blockedReason)
            assertTrue(log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT) != null)
        }
    }

    @Test
    fun safeRecoveryIncludesLatestTypedWorkCheckpoint() {
        withCoordinator { coordinator, log ->
            val context = coordinator.start(
                sessionId = "s1",
                usageMode = LocalUsageMode.WORK,
                model = "deepseek-flash",
                baseUrl = "https://api.deepseek.com",
                planMode = false,
                policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false,
                maxSteps = 16,
                input = "继续项目",
                memoryInput = "继续项目",
            )
            coordinator.recordEvent(context, AgentEvent.StepStarted(context.runId, 1))
            val checkpoint = LocalWorkCheckpoint(
                goals = listOf("完成恢复链"),
                constraints = listOf("禁止盲目重放副作用"),
                decisions = listOf("Session Event 是事实源"),
                failures = listOf("旧方案重复写入"),
                unfinished = listOf("补 Android 17 回归"),
                progress = listOf("基础恢复已完成"),
                artifacts = listOf("docs/PROTOCOL.md"),
                tools = listOf("write_file"),
            )
            log.append(
                ModelHistoryCheckpointCodec.EVENT_TYPE,
                ModelHistoryCheckpointCodec().encode(
                    messages = listOf(
                        buildJsonObject {
                            put("role", "system")
                            put("content", "系统")
                        },
                        buildTrustedWorkCheckpointModelMessage(checkpoint.toModelBlock()),
                    ),
                    reason = "test",
                ),
            )

            val decision = requireNotNull(
                coordinator.recoveryDecision(
                    sessionId = "s1",
                    repair = SessionRepairResult(),
                    contextPolicy = LocalWorkRecoveryContextPolicy,
                ),
            )

            val content = decision.queuedInput?.content.orEmpty()
            assertTrue(content.contains("<work-checkpoint>"))
            assertTrue(content.contains("补 Android 17 回归"))
            assertTrue(content.contains("不要重做已完成步骤"))
        }
    }

    @Test
    fun unknownToolOutcomeBlocksAutomaticResume() {
        withCoordinator { coordinator, _ ->
            val context = coordinator.start(
                sessionId = "s1",
                usageMode = LocalUsageMode.WORK,
                model = "deepseek-flash",
                baseUrl = "https://api.deepseek.com",
                planMode = false,
                policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false,
                maxSteps = 16,
                input = "发布文件",
                memoryInput = "发布文件",
            )
            coordinator.recordEvent(
                context,
                AgentEvent.ToolStarted(
                    turnId = context.runId,
                    step = 1,
                    call = AgentToolCall(
                        id = "call-1",
                        name = "write_file",
                        arguments = buildJsonObject { },
                    ),
                ),
            )

            val repair = SessionRepairResult(
                toolResults = listOf(
                    RecoveredToolResult(
                        callId = "call-1",
                        name = "write_file",
                        step = 1,
                        code = SessionRecovery.TOOL_OUTCOME_UNKNOWN,
                        content = "unknown",
                        modelContent = "unknown",
                    ),
                ),
            )
            val decision = coordinator.recoveryDecision("s1", repair)

            assertNotNull(decision)
            assertNull(decision!!.queuedInput)
            assertTrue(decision.blockedReason.orEmpty().contains("副作用"))
            assertEquals("RECOVERY_TOOL_EFFECT_UNKNOWN", decision.blockedCode)
        }
    }

    @Test
    fun childRunCheckpointCannotTriggerForegroundRecovery() {
        withCoordinator { coordinator, log ->
            val context = coordinator.start(
                sessionId = "s1",
                usageMode = LocalUsageMode.WORK,
                model = "deepseek-flash",
                baseUrl = "https://api.deepseek.com",
                planMode = false,
                policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false,
                maxSteps = 8,
                input = "检查子任务",
                memoryInput = "检查子任务",
                kind = LocalAgentRunKind.SUBAGENT,
                allowMutation = false,
            )
            coordinator.recordEvent(context, AgentEvent.StepStarted(context.runId, 1))

            assertNotNull(log.latest(LOCAL_SUBAGENT_RUN_CHECKPOINT_EVENT))
            assertNull(log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT))
            assertNull(coordinator.recoveryDecision("s1", SessionRepairResult()))
        }
    }

    @Test
    fun automationRunUsesIndependentCheckpointStream() {
        withCoordinator { coordinator, log ->
            val context = coordinator.start(
                sessionId = "s1",
                usageMode = LocalUsageMode.WORK,
                model = "deepseek-flash",
                baseUrl = "https://api.deepseek.com",
                planMode = false,
                policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = true,
                maxSteps = 8,
                input = "后台任务",
                memoryInput = "后台任务",
                kind = LocalAgentRunKind.AUTOMATION,
            )
            coordinator.recordEvent(
                context,
                AgentEvent.TurnCompleted(context.runId, 1, "完成"),
            )

            assertNotNull(log.latest(LOCAL_AUTOMATION_RUN_CHECKPOINT_EVENT))
            assertNull(log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT))
        }
    }

    @Test
    fun completedAutomationRunReturnsDurableOutputInsteadOfReplaying() {
        withCoordinator { coordinator, _ ->
            val context = coordinator.start(
                sessionId = "s1",
                usageMode = LocalUsageMode.WORK,
                model = "deepseek-flash",
                baseUrl = "https://api.deepseek.com",
                planMode = false,
                policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = true,
                maxSteps = 8,
                input = "后台任务",
                memoryInput = "后台任务",
                kind = LocalAgentRunKind.AUTOMATION,
            )
            coordinator.recordEvent(
                context,
                AgentEvent.TurnCompleted(context.runId, 2, "已经完成的后台结果"),
            )

            val decision = coordinator.recoveryDecision(
                sessionId = "s1",
                repair = SessionRepairResult(),
                kind = LocalAgentRunKind.AUTOMATION,
            )

            assertNotNull(decision)
            assertEquals("已经完成的后台结果", decision!!.completedOutput)
            assertNull(decision.queuedInput)
            assertNull(decision.blockedReason)
        }
    }

    @Test
    fun completeAutomationOutputSurvivesRecoveryWithoutTwentyThousandCharacterCutoff() {
        withCoordinator { coordinator, log ->
            val context = coordinator.start(
                "s1", LocalUsageMode.WORK, "deepseek-flash", "https://api.deepseek.com",
                planMode = false, policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false, maxSteps = 8,
                input = "生成完整成果", memoryInput = "生成完整成果",
                kind = LocalAgentRunKind.AUTOMATION,
            )
            val longAnswer = "完整报告内容".repeat(5_000)
            coordinator.recordEvent(context, AgentEvent.TurnCompleted(context.runId, 2, longAnswer))
            val checkpoint = requireNotNull(log.latest(LOCAL_AUTOMATION_RUN_CHECKPOINT_EVENT))
            assertEquals(longAnswer, checkpoint.data["answer"]?.toString()?.trim('"'))
            val cold = LocalAgentRunCoordinator(eventLogFor = { log })
            val decision = requireNotNull(cold.recoveryDecision(
                "s1", SessionRepairResult(), LocalAgentRunKind.AUTOMATION))
            assertEquals(longAnswer, decision.completedOutput)
        }
    }

    @Test
    fun automationWithPossibleToolSideEffectBlocksReplay() {
        withCoordinator { coordinator, _ ->
            val context = coordinator.start(
                sessionId = "s1",
                usageMode = LocalUsageMode.WORK,
                model = "deepseek-flash",
                baseUrl = "https://api.deepseek.com",
                planMode = false,
                policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = true,
                maxSteps = 8,
                input = "修改文件",
                memoryInput = "修改文件",
                kind = LocalAgentRunKind.AUTOMATION,
                allowMutation = true,
            )
            val call = AgentToolCall(
                id = "call-write",
                name = "write",
                arguments = buildJsonObject { put("path", "a.txt") },
            )
            coordinator.recordEvent(context, AgentEvent.ToolStarted(context.runId, 1, call))
            coordinator.recordEvent(
                context,
                AgentEvent.ToolFinished(
                    turnId = context.runId,
                    step = 1,
                    call = call,
                    output = "ok",
                    sideEffect = AgentToolSideEffect.POSSIBLE,
                ),
            )

            val decision = coordinator.recoveryDecision(
                sessionId = "s1",
                repair = SessionRepairResult(),
                kind = LocalAgentRunKind.AUTOMATION,
            )

            assertNotNull(decision)
            assertNull(decision!!.queuedInput)
            assertTrue(decision.blockedReason.orEmpty().contains("重复操作"))
        }
    }

    @Test
    fun readonlySubagentCanReplayAfterInterruptedTool() {
        withCoordinator { coordinator, _ ->
            val context = coordinator.start(
                sessionId = "s1",
                usageMode = LocalUsageMode.WORK,
                model = "deepseek-flash",
                baseUrl = "https://api.deepseek.com",
                planMode = false,
                policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false,
                maxSteps = 8,
                input = "读取资料",
                memoryInput = "读取资料",
                kind = LocalAgentRunKind.SUBAGENT,
                allowMutation = false,
            )
            coordinator.recordEvent(
                context,
                AgentEvent.ToolStarted(
                    turnId = context.runId,
                    step = 1,
                    call = AgentToolCall(
                        id = "call-read",
                        name = "read",
                        arguments = buildJsonObject { put("path", "README.md") },
                    ),
                ),
            )

            val decision = coordinator.recoveryDecision(
                sessionId = "s1",
                repair = SessionRepairResult(),
                kind = LocalAgentRunKind.SUBAGENT,
            )

            assertNotNull(decision)
            assertNotNull(decision!!.queuedInput)
            assertNull(decision.blockedReason)
        }
    }

    @Test
    fun recoveryQueuedForegroundRunRejectsLateEvents() {
        withCoordinator { coordinator, log ->
            val context = coordinator.start(
                sessionId = "s1",
                usageMode = LocalUsageMode.WORK,
                model = "deepseek-flash",
                baseUrl = "https://api.deepseek.com",
                planMode = false,
                policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false,
                maxSteps = 8,
                input = "后台继续执行",
                memoryInput = "后台继续执行",
            )
            assertTrue(coordinator.isCurrentOwner(context))

            coordinator.markRecoveryQueued("s1", context.runId)
            assertFalse(coordinator.isCurrentOwner(context))
            val recoveryCheckpoint = requireNotNull(log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT))
            assertEquals(
                LocalAgentRunCheckpointStatus.RECOVERY_QUEUED.name.lowercase(),
                recoveryCheckpoint.data["status"]?.toString()?.trim('"'),
            )

            coordinator.recordEvent(context, AgentEvent.StepStarted(context.runId, 2))

            val afterLateEvent = requireNotNull(log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT))
            assertEquals(recoveryCheckpoint.sequence, afterLateEvent.sequence)
            assertEquals(
                LocalAgentRunCheckpointStatus.RECOVERY_QUEUED.name.lowercase(),
                afterLateEvent.data["status"]?.toString()?.trim('"'),
            )
        }
    }

    @Test
    fun queuedRecoveryCheckpointSurvivesRestart() {
        withCoordinator { coordinator, _ ->
            val context = coordinator.start(
                sessionId = "s1",
                usageMode = LocalUsageMode.WORK,
                model = "deepseek-flash",
                baseUrl = "https://api.deepseek.com",
                planMode = false,
                policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false,
                maxSteps = 8,
                input = "继续任务",
                memoryInput = "原始任务",
            )
            coordinator.markRecoveryQueued("s1", context.runId)

            val decision = coordinator.recoveryDecision("s1", SessionRepairResult())

            assertNotNull(decision)
            assertEquals("run-recovery:" + context.runId, decision!!.queuedInput?.id)
            assertNull(decision.blockedReason)
        }
    }

    @Test
    fun blockedRecoveryCheckpointPreservesReason() {
        withCoordinator { coordinator, _ ->
            val context = coordinator.start(
                sessionId = "s1",
                usageMode = LocalUsageMode.WORK,
                model = "deepseek-flash",
                baseUrl = "https://api.deepseek.com",
                planMode = false,
                policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false,
                maxSteps = 8,
                input = "修改外部状态",
                memoryInput = "修改外部状态",
            )
            coordinator.markRecoveryBlocked(
                "s1", context.runId, "需要人工确认",
                reasonCode = "RECOVERY_MANUAL_CHECK",
            )

            val decision = coordinator.recoveryDecision("s1", SessionRepairResult())

            assertNotNull(decision)
            assertEquals("需要人工确认", decision!!.blockedReason)
            assertEquals("RECOVERY_MANUAL_CHECK", decision.blockedCode)
            assertNull(decision.queuedInput)
        }
    }

    @Test
    fun legacyCheckpointWithoutRouteIdentityNeverAutoResumes() {
        withCoordinator { coordinator, log ->
            log.append(
                LOCAL_AGENT_RUN_CHECKPOINT_EVENT,
                buildJsonObject {
                    put("version", 1)
                    put("status", "running")
                    put("run_id", "legacy-run")
                    put("model", "deepseek-flash")
                    put("base_url", "https://api.deepseek.com")
                    put("input", "继续旧任务")
                    put("memory_input", "继续旧任务")
                },
            )

            val decision = requireNotNull(
                coordinator.recoveryDecision("s1", SessionRepairResult()),
            )

            assertNull(decision.queuedInput)
            assertTrue(decision.blockedReason.orEmpty().contains("旧版检查点"))
            assertEquals("RECOVERY_ROUTE_IDENTITY_MISSING", decision.blockedCode)
            assertTrue(decision.blockedReason.orEmpty().contains("模型路由身份"))
        }
    }

    @Test
    fun incompatibleCheckpointVersionIsIgnored() {
        withCoordinator { coordinator, log ->
            log.append(
                LOCAL_AGENT_RUN_CHECKPOINT_EVENT,
                buildJsonObject {
                    put("version", 999)
                    put("status", "running")
                    put("run_id", "future-run")
                },
            )

            assertNull(coordinator.recoveryDecision("s1", SessionRepairResult()))
        }
    }

    @Test
    fun failedCancelledAndStepLimitRunsNeverReplay() {
        val terminalEvents: List<(String) -> AgentEvent> = listOf(
            { runId -> AgentEvent.TurnFailed(runId, "boom") },
            { runId -> AgentEvent.TurnCancelled(runId) },
            { runId -> AgentEvent.TurnStepLimit(runId, 8) },
        )
        terminalEvents.forEach { terminal ->
            withCoordinator { coordinator, _ ->
                val context = coordinator.start(
                    sessionId = "s1",
                    usageMode = LocalUsageMode.WORK,
                    model = "deepseek-flash",
                    baseUrl = "https://api.deepseek.com",
                    planMode = false,
                    policy = legacyTaskPolicy,
                    safeAutoApprovalEnabled = false,
                    maxSteps = 8,
                    input = "任务",
                    memoryInput = "任务",
                )
                coordinator.recordEvent(context, terminal(context.runId))

                assertNull(coordinator.recoveryDecision("s1", SessionRepairResult()))
            }
        }
    }

    @Test
    fun durableFinalAssistantEventWinsEvenBeforeAssistantCheckpoint() {
        withCoordinator { coordinator, log ->
            val context = coordinator.start(
                sessionId = "s1",
                usageMode = LocalUsageMode.WORK,
                model = "deepseek-flash",
                baseUrl = "https://api.deepseek.com",
                planMode = false,
                policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false,
                maxSteps = 16,
                input = "给我最终结论",
                memoryInput = "给我最终结论",
            )
            log.append("turn/start", buildJsonObject { put("turn_id", context.runId) })
            log.append("step/start", buildJsonObject { put("step", 1) })
            coordinator.recordEvent(context, AgentEvent.StepStarted(context.runId, 1))
            log.append(
                "assistant/message",
                buildJsonObject {
                    put("role", "assistant")
                    put("content", "最终结论")
                },
            )

            val repair = log.repairInterruptedTail()

            assertTrue(repair.repaired)
            assertNull(coordinator.recoveryDecision("s1", repair))
        }
    }

    @Test
    fun durableFinalAssistantReplyIsNotGeneratedTwiceAfterRestart() {
        withCoordinator { coordinator, log ->
            val context = coordinator.start(
                sessionId = "s1",
                usageMode = LocalUsageMode.CHAT,
                model = "deepseek-flash",
                baseUrl = "https://api.deepseek.com",
                planMode = false,
                policy = legacyTextPolicy,
                safeAutoApprovalEnabled = false,
                maxSteps = 1,
                input = "你好",
                memoryInput = "你好",
            )
            log.append("turn/start", buildJsonObject { put("turn_id", context.runId) })
            log.append("step/start", buildJsonObject { put("step", 1) })
            log.append(
                "assistant/message",
                buildJsonObject {
                    put("step", 1)
                    put("content", "已经生成的最终回复")
                },
            )
            coordinator.recordEvent(
                context,
                AgentEvent.AssistantObserved(
                    turnId = context.runId,
                    step = 1,
                    content = "已经生成的最终回复",
                    toolCalls = emptyList(),
                ),
            )

            val repair = log.repairInterruptedTail()

            assertTrue(repair.repaired)
            assertNull(coordinator.recoveryDecision("s1", repair))
        }
    }

    @Test
    fun durableTurnEndWinsOverStaleRunningCheckpoint() {
        withCoordinator { coordinator, log ->
            val context = coordinator.start(
                sessionId = "s1",
                usageMode = LocalUsageMode.WORK,
                model = "deepseek-flash",
                baseUrl = "https://api.deepseek.com",
                planMode = false,
                policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false,
                maxSteps = 16,
                input = "完成任务",
                memoryInput = "完成任务",
            )
            log.append(
                "turn/end",
                buildJsonObject {
                    put("reason", "completed")
                },
            )

            assertNull(coordinator.recoveryDecision("s1", SessionRepairResult()))
        }
    }

    @Test
    fun terminalRunNeverProducesRecoveryDecision() {
        withCoordinator { coordinator, _ ->
            val context = coordinator.start(
                sessionId = "s1",
                usageMode = LocalUsageMode.CHAT,
                model = "deepseek-flash",
                baseUrl = "https://api.deepseek.com",
                planMode = false,
                policy = legacyTextPolicy,
                safeAutoApprovalEnabled = false,
                maxSteps = 1,
                input = "你好",
                memoryInput = "你好",
            )
            coordinator.recordEvent(
                context,
                AgentEvent.TurnCompleted(
                    turnId = context.runId,
                    steps = 1,
                    answer = "你好",
                ),
            )

            assertNull(coordinator.recoveryDecision("s1", SessionRepairResult()))
        }
    }

    @Test
    fun recoveryQueueKeepsOriginalRouteAndInputAfterAnotherProcessRestart() {
        withCoordinator { coordinator, log ->
            val context = coordinator.start(
                "s1", LocalUsageMode.WORK, "deepseek-flash", "https://api.deepseek.com",
                planMode = false, policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false, maxSteps = 8, input = "task", memoryInput = "original",
            )
            val checkpoint = requireNotNull(log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT))
            log.append(LOCAL_AGENT_RUN_CHECKPOINT_EVENT, buildJsonObject {
                checkpoint.data.forEach { (key, value) -> put(key, value) }
                put("profile_id", "account-a"); put("credential_ref", "credential-a")
                put("protocol", "CHAT_COMPLETIONS"); put("auth_kind", "API_KEY")
                put("route_fingerprint", "original-route")
            })
            coordinator.markRecoveryQueued("s1", context.runId)
            val cold = LocalAgentRunCoordinator(eventLogFor = { log })
            val decision = requireNotNull(cold.recoveryDecision("s1", SessionRepairResult()))
            assertEquals("account-a", decision.route?.profileId)
            assertEquals("credential-a", decision.route?.credentialRef)
            assertEquals("original-route", decision.route?.fingerprint)
            assertNull("执行检查点仅保存进度游标，不重复大段输入",
                log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT)?.data?.get("memory_input"))
            assertEquals("original", log.latest(LOCAL_AGENT_RUN_INPUT_EVENT)?.data?.get("memory_input")
                ?.toString()?.trim('"'))
        }
    }

    @Test
    fun longUserInstructionSurvivesColdRecoveryWithoutRepeatedCheckpointCopies() {
        withCoordinator { coordinator, log ->
            val instruction = "审计并修复全部功能与执行链路；".repeat(1_500) + "最后验收完整结果"
            val memory = "记住全部要求：" + instruction
            val context = coordinator.start(
                "s1", LocalUsageMode.WORK, "deepseek-flash", "https://api.deepseek.com",
                planMode = false, policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false, maxSteps = 8,
                input = instruction, memoryInput = memory,
            )
            coordinator.recordEvent(context, AgentEvent.StepStarted(context.runId, 1))
            coordinator.recordEvent(context, AgentEvent.StepStarted(context.runId, 2))
            val inputs = log.eventsOfTypesAfter(-1L, setOf(LOCAL_AGENT_RUN_INPUT_EVENT))
            val checkpoints = log.eventsOfTypesAfter(-1L, setOf(LOCAL_AGENT_RUN_CHECKPOINT_EVENT))
            assertEquals(1, inputs.size)
            assertEquals(instruction, inputs.single().data["input"]?.toString()?.trim('"'))
            assertEquals(memory, inputs.single().data["memory_input"]?.toString()?.trim('"'))
            assertTrue(checkpoints.size >= 3)
            assertTrue(checkpoints.all { "input" !in it.data && "memory_input" !in it.data })
            val cold = LocalAgentRunCoordinator(eventLogFor = { log })
            val recovered = requireNotNull(cold.recoveryDecision("s1", SessionRepairResult()))
            assertEquals(memory, recovered.queuedInput?.memoryInput)
        }
    }

    @Test
    fun invalidWorkRecoveryContextBlocksResumeInsteadOfFallingBackToGenericInstruction() {
        withCoordinator { coordinator, log ->
            val context = coordinator.start(
                "s1", LocalUsageMode.WORK, "deepseek-flash", "https://api.deepseek.com",
                planMode = false, policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false, maxSteps = 8,
                input = "复杂工作原始指令", memoryInput = "复杂工作原始指令",
            )
            coordinator.recordEvent(context, AgentEvent.StepStarted(context.runId, 1))
            val cold = LocalAgentRunCoordinator(eventLogFor = { log })
            val broken = LocalAgentRunRecoveryContextPolicy {
                error("模型历史损坏：无法恢复可信上下文")
            }
            val result = requireNotNull(cold.recoveryDecision(
                "s1", SessionRepairResult(), contextPolicy = broken))
            assertEquals("RECOVERY_CONTEXT_FAILED", result.blockedCode)
            assertNull(result.queuedInput)
        }
    }

    @Test
    fun queuedLegacyRunRetainsCheckpointVersionAndOriginalInputContract() {
        withCoordinator { coordinator, log ->
            log.append(LOCAL_AGENT_RUN_CHECKPOINT_EVENT, buildJsonObject {
                put("version", 2)
                put("run_id", "legacy-run")
                put("session_id", "s1")
                put("status", "running")
                put("phase", "step_started")
                put("mode", "work")
                put("model", "deepseek-flash")
                put("base_url", "https://api.deepseek.com")
                put("profile_id", "historical-profile")
                put("input", "历史完整指令")
                put("memory_input", "历史完整上下文")
            })
            coordinator.markRecoveryQueued("s1", "legacy-run")
            val checkpoint = requireNotNull(log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT))
            assertEquals("2", checkpoint.data["version"]?.toString())
            val recovered = requireNotNull(coordinator.recoveryDecision("s1", SessionRepairResult()))
            assertNull(recovered.blockedReason)
            assertEquals("run-recovery:legacy-run", recovered.queuedInput?.id)
        }
    }

    @Test
    fun missingOriginalInputBlocksResumeInsteadOfInventingAReplacement() {
        withCoordinator { coordinator, log ->
            val context = coordinator.start(
                "s1", LocalUsageMode.WORK, "deepseek-flash", "https://api.deepseek.com",
                planMode = false, policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false, maxSteps = 8,
                input = "原任务", memoryInput = "原任务",
            )
            val checkpoint = requireNotNull(log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT))
            log.clear()
            log.append(LOCAL_AGENT_RUN_CHECKPOINT_EVENT, checkpoint.data)
            val cold = LocalAgentRunCoordinator(eventLogFor = { log })
            val decision = requireNotNull(cold.recoveryDecision("s1", SessionRepairResult()))
            assertEquals("RECOVERY_INPUT_MISSING", decision.blockedCode)
            assertNull(decision.queuedInput)
        }
    }

    @Test
    fun unknownWriteRemainsBlockedWhenPreviousRepairAlreadyClosedTheTurn() {
        withCoordinator { coordinator, log ->
            coordinator.start(
                "s1", LocalUsageMode.WORK, "deepseek-flash", "https://api.deepseek.com",
                planMode = false, policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false, maxSteps = 8, input = "write task", memoryInput = "task",
            )
            log.append("turn/start", buildJsonObject { })
            log.append("step/start", buildJsonObject { put("step", 1) })
            log.append("tool/call", buildJsonObject { put("id", "write"); put("execution_started", false) })
            log.append("tool/execution-started", buildJsonObject {
                put("id", "write"); put("execution_id", "write-instance")
            })
            val firstRepair = log.repairInterruptedTail(force = true)
            assertEquals("RECOVERY_TOOL_EFFECT_UNKNOWN",
                coordinator.recoveryDecision("s1", firstRepair)?.blockedCode)
            val cold = LocalAgentRunCoordinator(eventLogFor = { log })
            val secondRepair = log.repairInterruptedTail(force = true)
            assertFalse(secondRepair.repaired)
            val decision = requireNotNull(cold.recoveryDecision("s1", secondRepair))
            assertEquals("RECOVERY_TOOL_EFFECT_UNKNOWN", decision.blockedCode)
            assertNull(decision.queuedInput)
        }
    }

    @Test
    fun queuedBackgroundRecoveryStillChecksAlreadyRecordedMutationReceipts() {
        withCoordinator { coordinator, _ ->
            val context = coordinator.start(
                "s1", LocalUsageMode.WORK, "deepseek-flash", "https://api.deepseek.com",
                planMode = false, policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false, maxSteps = 8, input = "write task", memoryInput = "task",
                kind = LocalAgentRunKind.AUTOMATION,
            )
            coordinator.recordEvent(context, AgentEvent.ToolFinished(context.runId, 1,
                AgentToolCall("write", "write", buildJsonObject { }), "ok",
                sideEffect = AgentToolSideEffect.POSSIBLE))
            coordinator.markRecoveryQueued("s1", context.runId, LocalAgentRunKind.AUTOMATION)
            val decision = requireNotNull(coordinator.recoveryDecision("s1", SessionRepairResult(),
                LocalAgentRunKind.AUTOMATION))
            assertEquals("RECOVERY_MUTATION_REPLAY_UNSAFE", decision.blockedCode)
            assertNull(decision.queuedInput)
        }
    }

    private fun withCoordinator(
        block: (LocalAgentRunCoordinator, LocalSessionEventLog) -> Unit,
    ) {
        val root = kotlin.io.path.createTempDirectory("agent-run-coordinator-").toFile()
        try {
            val log = LocalSessionEventLog(
                file = File(root, "s1.events.jsonl"),
                json = Json { ignoreUnknownKeys = true },
            )
            var now = 100L
            val coordinator = LocalAgentRunCoordinator(
                eventLogFor = { log },
                now = { now++ },
                idFactory = { "run-1" },
            )
            block(coordinator, log)
        } finally {
            root.deleteRecursively()
        }
    }
    @Test
    fun partialNoToolObservationDoesNotBecomeCompletedDuringCrashRecovery() {
        withCoordinator { coordinator, _ ->
            val context = coordinator.start(
                sessionId = "s1", usageMode = LocalUsageMode.WORK,
                model = "deepseek-flash", baseUrl = "https://api.deepseek.com",
                planMode = false, policy = legacyTaskPolicy,
                safeAutoApprovalEnabled = false, maxSteps = 16,
                input = "写长文", memoryInput = "写长文",
            )
            coordinator.recordEvent(context, AgentEvent.AssistantObserved(context.runId, 1,
                "第一段", emptyList(), com.labteto.dshmobile.harness.agent.AgentCompletionReason.OUTPUT_LIMIT, "length"))
            val decision = coordinator.recoveryDecision("s1", SessionRepairResult())
            assertNotNull(decision?.queuedInput)
        }
    }

}
