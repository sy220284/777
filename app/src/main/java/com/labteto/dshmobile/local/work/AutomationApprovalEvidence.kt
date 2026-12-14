package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.harness.agent.AgentToolResult
import com.labteto.dshmobile.harness.session.SessionExecutionContext
import com.labteto.dshmobile.harness.tools.HarnessTool
import com.labteto.dshmobile.harness.tools.ToolRegistry
import com.labteto.dshmobile.local.LocalToolExecutionCoordinator
import com.labteto.dshmobile.local.agent.LocalSubagentCapabilities
import com.labteto.dshmobile.local.model.LocalToolCall
import com.labteto.dshmobile.local.runtime.LocalAutomationTrigger
import com.labteto.dshmobile.local.runtime.LocalHarnessBlockedException
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeKind
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeRegistry
import com.labteto.dshmobile.local.tools.DIRECT_TOOL_CALL
import com.labteto.dshmobile.local.tools.LocalSubagentExecutionScope
import com.labteto.dshmobile.local.tools.LocalToolPolicy
import com.labteto.dshmobile.local.tools.directToolTarget
import com.labteto.dshmobile.local.tools.withSchemaTypedNumbers
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private fun fingerprint(value: JsonObject): String =
    MessageDigest.getInstance("SHA-256").digest(value.toString().toByteArray())
        .joinToString("") { "%02x".format(it.toInt() and 255) }

internal fun approvalCallFingerprint(call: LocalToolCall) = fingerprint(buildJsonObject {
    put("id", call.id)
    put("name", call.name)
    put("arguments", call.arguments)
})

private fun HarnessTool.approvalContract() = fingerprint(buildJsonObject {
    put("name", name)
    put("schema", schema)
    put("access", access.name)
    put("policy", approvalPolicy.name)
    put("exposure", exposure.name)
    put("family", metadata.family)
    put("workspace", metadata.workspaceAccess.name)
    put("environment", metadata.environmentBound)
})

/** Evidence is emitted by the real dispatch callback, never reconstructed by stripping an ID suffix. */
internal fun automationApprovalBlock(
    root: LocalToolCall,
    call: LocalToolCall,
    tool: HarnessTool,
    summary: String,
    trigger: LocalAutomationTrigger?,
): JsonObject = buildJsonObject {
    put("tool", call.name)
    put("access", tool.access.name.lowercase())
    put("mode", "automation-noninteractive")
    put("call_id", call.id)
    put("root_call_id", root.id)
    put("arguments", call.arguments)
    put("summary", summary.take(2_000))
    // Only a direct invocation of this declared target can become a resumable single-call grant.
    // Nested requests remain diagnostics, not authorizations for the parent or an unrelated child.
    val declared = root.directToolTarget()?.withSchemaTypedNumbers(tool.schema)
    if (trigger != null && root.name == DIRECT_TOOL_CALL && declared != null &&
        tool.name == call.name && LocalToolPolicy.canonical(declared.name) == call.name &&
        declared.arguments == call.arguments && root.id != call.id
    ) {
        put("automation_trigger", trigger.provenance)
        put("root_sha256", approvalCallFingerprint(root))
        put("concrete_sha256", approvalCallFingerprint(call))
        put("contract_sha256", tool.approvalContract())
    }
}

internal suspend fun requireApprovalLease(sessionId: String, trigger: LocalAutomationTrigger) {
    val context = currentCoroutineContext()
    val lease = context[SessionExecutionContext]?.lease
    if (lease == null || context[LocalAutomationTrigger] != trigger) {
        throw LocalHarnessBlockedException("审批续办已失去原任务执行权", sessionId)
    }
    LocalSessionRuntimeRegistry.requireOwner(lease, sessionId, LocalSessionRuntimeKind.AUTOMATION_WORK)
}

/** Bind a fresh, exact registry view and the original automation scope for this invocation only. */
internal suspend fun executeApprovedAutomationCall(
    registry: ToolRegistry,
    coordinator: LocalToolExecutionCoordinator,
    sessionId: String,
    call: LocalToolCall,
    grant: WorkAutomationApprovalResumeLedger.Pending,
): AgentToolResult {
    requireApprovalLease(sessionId, requireNotNull(grant.trigger))
    val target = registry.get(call.name)
    val scope = LocalSubagentExecutionScope(LocalSubagentCapabilities(allowMutation = true), null)
    if (sessionId != grant.sessionId || target == null || !scope.permits(target, call.arguments) ||
        call != grant.executionCall() || target.approvalContract() != grant.contractFingerprint
    ) throw LocalHarnessBlockedException("审批目标或授权范围已变化，已停止续办", sessionId)
    val bindings = registry.captureBindings(JsonArray(listOf(target.schema)))
    if (bindings.registration(call.name) !== target) {
        throw LocalHarnessBlockedException("工具注册信息已变化，已停止续办", sessionId)
    }
    return withContext(bindings + scope) {
        coordinator.executeScoped(
            original = call, sessionId = sessionId, allowMutation = true, planModeEnabled = false,
            executionAttributes = mapOf("approval_resume" to "explicit-single-call", "root_call_id" to grant.rootId),
            approval = { concrete, tool, _ ->
                tool === target && concrete.id == call.id && concrete.name == call.name &&
                    concrete.arguments == call.arguments
            },
        )
    }
}
