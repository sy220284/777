package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.harness.agent.AgentToolResult
import com.labteto.dshmobile.harness.tools.HarnessTool
import com.labteto.dshmobile.harness.tools.HarnessToolExecutor
import com.labteto.dshmobile.harness.tools.ToolAccess
import com.labteto.dshmobile.harness.tools.ToolApprovalPolicy
import com.labteto.dshmobile.harness.tools.ToolExposure
import com.labteto.dshmobile.harness.tools.ToolMetadata
import com.labteto.dshmobile.harness.tools.functionToolSchema
import com.labteto.dshmobile.local.model.LocalToolCall
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeKind
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeRegistry
import kotlinx.coroutines.withContext
import com.labteto.dshmobile.harness.agent.AgentToolSideEffect
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import com.labteto.dshmobile.local.runtime.LocalAutomationTrigger
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test

class WorkAutomationApprovalResumeLedgerTest {
    private fun withLog(block: (LocalSessionEventLog, WorkAutomationApprovalResumeLedger) -> Unit) {
        val file = File(System.getProperty("java.io.tmpdir"),
            "approval-resume-${UUID.randomUUID()}.events.jsonl")
        val log = LocalSessionEventLog(file, Json)
        try {
            block(log, WorkAutomationApprovalResumeLedger({ log }, Unit))
        } finally {
            log.close()
            file.delete()
        }
    }
    private fun blocked(log: LocalSessionEventLog, callId: String = "call-1", trigger: LocalAutomationTrigger? = null) {
        val args = buildJsonObject { put("path", "notes.txt"); put("content", "keep") }
        val invocation = buildJsonObject { put("name", "write"); put("arguments", args) }
        val root = LocalToolCall(callId, "tool_call", invocation, invocation.toString())
        log.append("automation/approval-step",buildJsonObject {
            trigger?.let { put("automation_trigger", it.provenance) }
            put("call_id",callId)
            put("agent_id","sa-aut")
            put("step",1)
            put("history",buildJsonArray {
                add(buildJsonObject {
                    put("role","assistant")
                    put("tool_calls",buildJsonArray {
                        add(buildJsonObject {
                            put("id",callId)
                            if (trigger == null) {
                                put("name","write")
                                put("arguments",args)
                            } else {
                                put("function", buildJsonObject {
                                    put("name", root.name)
                                    put("arguments", root.rawArguments)
                                })
                            }
                        })
                    })
                })
            })
        })
        if (trigger != null) {
            val tool = HarnessTool("write", functionToolSchema("write", "test"), ToolAccess.WORKSPACE_WRITE,
                ToolApprovalPolicy.ALWAYS, ToolExposure.OPTIONAL, ToolMetadata("test"),
                executor = HarnessToolExecutor { _, _, _ -> error("not executed") })
            log.append("approval/blocked", automationApprovalBlock(
                root, LocalToolCall("$callId/target", tool.name, args, args.toString()), tool, "review", trigger,
            ))
            return
        }
        log.append("approval/blocked",buildJsonObject {
            put("mode","automation-noninteractive")
            put("call_id",callId)
            put("tool","write")
            put("arguments",args)
            put("summary","向 notes.txt 写入指定内容")
        })
    }
    @Test fun sessionAloneCannotGrantAProvenanceBoundAction() = withLog { log, ledger ->
        blocked(log, trigger = LocalAutomationTrigger("task", 5L, "original"))
        assertFalse("会话不能替代本次执行身份", ledger.authorize("session"))
    }
    @Test fun theReadOnlyReviewSummaryRequiresTheOriginalStepAndNeverLeaksArgumentsOrGrants() = withLog { log, ledger ->
        val execution = LocalAutomationTrigger("task", 5L, "original")
        blocked(log, trigger = execution)
        val seq = requireNotNull(ledger.blockedSequence("session", execution))
        val review = execution.copy(approvalBlockSequence = seq)
        val summary = requireNotNull(ledger.reviewSummary("session", review))
        assertTrue(summary.targetLabel.matches(Regex("文件 #[a-f0-9]{8}")))
        assertEquals(com.labteto.dshmobile.uicontract.UiTaskEffect.WORKSPACE_WRITE, summary.effect)
        assertFalse(summary.toString().contains("notes.txt"))
        assertFalse(summary.toString().contains("keep"))
        assertNull(ledger.reviewSummary("session", review.copy(approvalBlockSequence = seq + 1L)))
        assertNull(ledger.reviewSummary("session", review.copy(executionId = "another")))
        assertNull(ledger.reviewSummary("session", review.copy(generation = 6L)))
        assertNull(log.latest("approval/resume-authorized"))
        assertNull(ledger.authorized("session", review))
    }

    @Test fun onlyThisTriggerAndThisReviewMayContinueTheOriginalCall() = withLog { log, ledger ->
        val execution = LocalAutomationTrigger("task", 5L, "original")
        blocked(log, trigger = execution)
        val seq = requireNotNull(ledger.blockedSequence("session", execution))
        val review = execution.copy(approvalBlockSequence = seq)
        assertFalse(ledger.authorize("session", review.copy(executionId = "other")))
        assertFalse(ledger.authorize("session", review.copy(generation = 6L)))
        assertFalse(ledger.authorize("session", review.copy(approvalBlockSequence = seq - 1L)))
        assertTrue(ledger.authorize("session", review))
        assertNull(ledger.authorized("session", review.copy(taskId = "other")))
        val grant = requireNotNull(ledger.authorized("session", review))
        var calls = 0
        runBlocking {
            assertTrue(runCatching { ledger.execute(grant) { error("no lease") } }.isFailure)
            LocalSessionRuntimeRegistry.withOwner("session", LocalSessionRuntimeKind.AUTOMATION_WORK) {
                withContext(review) {
                    repeat(2) { ledger.execute(grant) { calls++; AgentToolResult("recorded") } }
                }
            }
        }
        assertEquals(1, calls)
        assertFalse(ledger.completedAfterApproval("session", review, seq))
        assertTrue(ledger.completedAfterApproval("session", review, log.latestSequence() + 1L))
        assertFalse(ledger.completedAfterApproval("session", review.copy(executionId = "other"), log.latestSequence() + 1L))
        blocked(log, trigger = execution)
        assertFalse("旧确认不能授权下一次阻塞", ledger.authorize("session", review))
        assertNull(ledger.authorized("session", review))
    }

    @Test fun exactSingleCallGrantPreservesHistoryAndNeverRunsResultTwice() = withLog { log, ledger ->
        blocked(log)
        assertNull(ledger.authorized("session"))
        assertTrue(ledger.authorize("session"))
        val authorizedSequence = log.latestSequence()
        assertTrue("同一授权允许提交重试", ledger.authorize("session"))
        assertEquals("重试不可重复记账", authorizedSequence, log.latestSequence())
        val pending = requireNotNull(ledger.authorized("session"))
        assertEquals("call-1",pending.call.id)
        assertEquals("write",pending.call.name)
        var invocations = 0
        val first = runBlocking {
            ledger.execute(pending) { call ->
                invocations++
                assertEquals("notes.txt",call.arguments["path"]?.jsonPrimitive?.content)
                AgentToolResult("written-once",sideEffect=AgentToolSideEffect.POSSIBLE)
            }
        }
        assertEquals(1,invocations)
        assertEquals(1,first.step)
        assertEquals("tool",first.history.last()["role"]?.jsonPrimitive?.content)
        assertEquals("call-1",first.history.last()["tool_call_id"]?.jsonPrimitive?.content)
        val recovered = runBlocking {
            ledger.execute(pending) { invocations++; AgentToolResult("unexpected") }
        }
        assertEquals(1,invocations)
        assertEquals(first.history,recovered.history)
        ledger.finalize("session",pending,"delivered","done")
        assertNull(ledger.authorized("session"))
    }
    @Test fun ambiguousStartedExternalEffectBlocksAutomaticReplay() = withLog { log, ledger ->
        blocked(log)
        assertTrue(ledger.authorize("session"))
        val pending = requireNotNull(ledger.authorized("session"))
        log.append("approval/resume-execution-started",buildJsonObject {
            put("blocked_sequence",pending.blockSequence)
            put("call_id",pending.call.id)
        })
        var invocations=0
        val error=runCatching {
            runBlocking { ledger.execute(pending) { invocations++; AgentToolResult("unexpected") } }
        }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error?.message.orEmpty().contains("核对外部结果"))
        assertEquals(0,invocations)
        assertFalse(ledger.authorize("session"))
    }
    @Test fun missingExactModelHistoryCannotAuthorize() = withLog { log, ledger ->
        log.append("approval/blocked", buildJsonObject {
            put("tool","write")
            put("call_id","unknown")
            put("arguments",buildJsonObject { put("path","danger") })
        })
        assertFalse(ledger.authorize("session"))
        assertNull(ledger.authorized("session"))
    }
}
