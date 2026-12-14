package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.automation.AutomationStatus
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.automation.approvalAfterBlock
import com.labteto.dshmobile.automation.failedRunSnapshot
import com.labteto.dshmobile.harness.tools.HarnessTool
import com.labteto.dshmobile.harness.tools.HarnessToolExecutor
import com.labteto.dshmobile.harness.tools.ToolAccess
import com.labteto.dshmobile.harness.tools.ToolApprovalPolicy
import com.labteto.dshmobile.harness.tools.ToolExposure
import com.labteto.dshmobile.harness.tools.ToolMetadata
import com.labteto.dshmobile.harness.tools.ToolRegistry
import com.labteto.dshmobile.harness.tools.ToolResult
import com.labteto.dshmobile.harness.tools.functionToolSchema
import com.labteto.dshmobile.local.LocalToolExecutionCoordinator
import com.labteto.dshmobile.local.agent.LocalSubagentCapabilities
import com.labteto.dshmobile.local.model.LocalCanonicalContent
import com.labteto.dshmobile.local.model.LocalCanonicalMessage
import com.labteto.dshmobile.local.model.LocalCanonicalModelCodec
import com.labteto.dshmobile.local.model.LocalCanonicalRole
import com.labteto.dshmobile.local.model.LocalToolCall
import com.labteto.dshmobile.local.model.durableModelHistorySnapshot
import com.labteto.dshmobile.local.runtime.LocalHarnessBlockedException
import com.labteto.dshmobile.local.runtime.LocalAutomationTrigger
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeKind
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeRegistry
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import com.labteto.dshmobile.local.tools.LocalSubagentExecutionScope
import com.labteto.dshmobile.local.tools.LocalToolCatalog
import com.labteto.dshmobile.local.tools.LocalToolSchemaProjection
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test

/** Production gateway and policy, an isolated event log and only an in-memory counter. */
class AutomationGatewayApprovalTest {
    @Test fun registeredGatewayApprovalResumesOneConcreteCallAndReturnsTheRootReceipt() {
        val file = File.createTempFile("automation-gateway-", ".events")
        val session = file.name
        val log = LocalSessionEventLog(file, Json)
        val ledger = WorkAutomationApprovalResumeLedger({ log }, Unit)
        var executions = 0
        val registry = ToolRegistry()
        for (name in listOf("tool_search", "tool_call")) {
            val schema = LocalToolCatalog.specs.first {
                it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content == name
            }.jsonObject
            registry.register(HarnessTool(
                name, schema, ToolAccess.READ_ONLY, ToolApprovalPolicy.NEVER, ToolExposure.CORE,
                ToolMetadata("test"), executor = HarnessToolExecutor { _, _, _ -> error("gateway only") },
            ))
        }
        val target = HarnessTool(
            "review_counter", functionToolSchema("review_counter", "Counter"),
            ToolAccess.READ_ONLY, ToolApprovalPolicy.ALWAYS, ToolExposure.OPTIONAL, ToolMetadata("test", discoveryKeywords = setOf("review_counter")),
            executor = HarnessToolExecutor { _, _, _ -> executions++; ToolResult("done") },
        )
        registry.register(target)
        val coordinator = LocalToolExecutionCoordinator(registry, { session }, { false }, { _, _, _ -> false })
        val bindings = registry.captureBindings(LocalToolSchemaProjection(registry, coordinator).subagentSchemas())
        val args = buildJsonObject { put("name", target.name); put("arguments", buildJsonObject {}) }
        val root = LocalToolCall("root-one", "tool_call", args, args.toString())
        val trigger = LocalAutomationTrigger("schedule-a", 2, "execution-a")
        suspend fun stopForReview(owner: LocalAutomationTrigger) {
            val assistant = LocalCanonicalModelCodec.toHistoryMessage(
                LocalCanonicalMessage(
                    LocalCanonicalRole.ASSISTANT,
                    listOf(LocalCanonicalContent.ToolCall(root.id, root.name, root.arguments, root.rawArguments)),
                ),
            )
            val history = JsonArray(durableModelHistorySnapshot(listOf(assistant)))
            log.append("automation/approval-step", buildJsonObject {
                put("automation_trigger", owner.provenance)
                put("agent_id", "auto")
                put("step", 1)
                put("call_id", root.id)
                put("history", history)
            })
            val scope = LocalSubagentExecutionScope(LocalSubagentCapabilities(allowMutation = true), null)
            val result = withContext(owner + bindings + scope) {
                coordinator.executeScoped(root, session, true, false, approval = { concrete, tool, summary ->
                    assertNotEquals(root.id, concrete.id)
                    log.append("approval/blocked", automationApprovalBlock(
                        root, concrete, tool, summary, currentCoroutineContext()[LocalAutomationTrigger],
                    ))
                    false
                })
            }
            assertTrue(result.isError)
        }
        try {
            runBlocking {
                LocalSessionRuntimeRegistry.withOwner(session, LocalSessionRuntimeKind.AUTOMATION_WORK) {
                    stopForReview(trigger)
                    val task = AutomationTask(
                        id = trigger.taskId, prompt = "counter", createdAt = 1L, nextRunAt = 2L,
                        scheduleGeneration = trigger.generation, workSessionId = session,
                        status = AutomationStatus.RUNNING, activeExecutionId = trigger.executionId,
                    )
                    val stopped = task.copy(
                        pendingApproval = task.approvalAfterBlock(
                            false, session, ledger.blockedSequence(session, trigger), "review",
                        ),
                        status = AutomationStatus.BLOCKED,
                        activeExecutionId = null,
                    )
                    val review = requireNotNull(stopped.reviewableApproval)
                    assertFalse(review.manual)
                    val first = LocalAutomationTrigger(
                        stopped.id, stopped.scheduleGeneration, review.executionId, review.blockedSequence,
                    )
                    assertTrue(ledger.authorize(session, first))
                    val grant = requireNotNull(ledger.authorized(session, first))
                    assertEquals(target.name, grant.call.name)
                    assertEquals(0, executions)
                    withContext(first) {
                        repeat(2) {
                            val resumed = ledger.execute(grant) { call ->
                                executeApprovedAutomationCall(registry, coordinator, session, call, grant)
                            }
                            assertEquals(root.id, resumed.callId)
                            assertEquals(root.id, resumed.history.last()["tool_call_id"]?.jsonPrimitive?.content)
                        }
                    }
                    assertEquals(1, executions)
                    ledger.finalize(session, grant, "failed", "next step failed")
                    assertFalse(ledger.authorize(session, first))
                    assertNull(ledger.authorized(session, first))
                    val failure = requireNotNull(ledger.finalizedFailure(session, first))
                    assertEquals(LocalWorkAutomationStatus.FAILED, failure.status)
                    val settled = stopped.copy(
                        activeExecutionId = first.executionId, activeManualRunId = "resumed", activeManualStartedAt = 3L,
                    ).failedRunSnapshot(true, failure.sessionId, failure.approvalBlockSequence, AutomationStatus.FAILED, 4L)
                    assertEquals(AutomationStatus.FAILED, settled.status)
                    assertNull(settled.pendingApproval)
                    assertNull(settled.reviewableApproval)
                    val next = trigger.copy(executionId = "execution-b")
                    stopForReview(next)
                    assertNull(ledger.authorized(session, first))
                    assertFalse(ledger.authorize(session, first))
                    assertNull(ledger.finalizedFailure(session, first))
                    val second = next.copy(approvalBlockSequence = ledger.blockedSequence(session, next))
                    assertNull(ledger.authorized(session, second))
                    assertTrue(ledger.authorize(session, second))
                    assertNotEquals(first.approvalBlockSequence, second.approvalBlockSequence)
                    val secondGrant = requireNotNull(ledger.authorized(session, second))
                    // A changed registered contract cannot inherit an old decision. No receipt means
                    // the old request must remain stopped, even after the old schema is restored.
                    registry.register(target.copy(
                        schema = functionToolSchema(target.name, "Updated contract"),
                    ), replace = true)
                    withContext(second) {
                        suspend fun resume() = ledger.execute(secondGrant) { call ->
                            executeApprovedAutomationCall(registry, coordinator, session, call, secondGrant)
                        }
                        assertTrue(runCatching { resume() }.exceptionOrNull() is LocalHarnessBlockedException)
                        registry.register(target, replace = true)
                        assertTrue(runCatching { resume() }.exceptionOrNull() is LocalHarnessBlockedException)
                    }
                    assertFalse(ledger.authorize(session, second))
                    assertNull(ledger.finalizedFailure(session, second))
                    assertEquals(1, executions)
                }
            }
        } finally {
            log.close()
            file.delete()
        }
    }
}
