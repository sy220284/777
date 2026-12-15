package com.labteto.dshmobile.ui.screens.tools

import com.labteto.dshmobile.uicontract.UiMcpDeclaredConnection
import com.labteto.dshmobile.uicontract.UiMcpServerSnapshot
import com.labteto.dshmobile.uicontract.UiSkillRequirement
import com.labteto.dshmobile.uicontract.uiMcpDeclaredConnection

/** Keep the target with its label. Never put an endpoint into a label or a saved navigation key. */
internal sealed class DependencyAction(val label: String) {
    class Connect(val id: String, val endpoint: String) : DependencyAction("连接并授权 · $id")
    class Inspect(val service: UiMcpServerSnapshot) : DependencyAction("检查连接 · ${service.id}")
    class Review(label: String, val reason: String) : DependencyAction(label)

    fun perform(
        connect: (String, String) -> Unit,
        inspect: (UiMcpServerSnapshot) -> Unit,
        review: () -> Unit,
    ) = when (this) {
        is Connect -> connect(id, endpoint)
        is Inspect -> inspect(service)
        is Review -> review()
    }
}

internal class SkillDependency(val requirement: UiSkillRequirement, val action: DependencyAction?) {
    val label: String
        get() = when {
            action is DependencyAction.Review -> action.reason
            action != null -> "待连接或检查"
            requirement.type.equals("mcp", true) -> "已登记 · 待验证"
            else -> "已就绪"
        }
}

/** Resolve only the captured public registration, never a replacement which reuses its ID. */
internal fun UiMcpServerSnapshot.resolveIn(services: List<UiMcpServerSnapshot>): UiMcpServerSnapshot? =
    services.singleOrNull { it.id == id }?.takeIf { it.transport == transport && it.target == target }

private val mcpServiceId = Regex("[A-Za-z0-9_-]{1,24}")

/** Preserve declaration order. Equal IDs with inconsistent targets require manual review. */
internal fun skillDependencyPlan(
    requirements: List<UiSkillRequirement>,
    services: List<UiMcpServerSnapshot>,
    canAuthorize: Boolean,
): List<SkillDependency> {
    val mcp = requirements.filter { it.type.equals("mcp", true) }.groupBy { it.value }
    val seen = mutableSetOf<String>()
    return requirements.mapNotNull { requirement ->
        if (!requirement.type.equals("mcp", true)) {
            val action = if (requirement.registered) null else
                DependencyAction.Review("查看待处理依赖", "待配置")
            return@mapNotNull SkillDependency(requirement, action)
        }
        val id = requirement.value
        if (!seen.add(id)) return@mapNotNull null
        val sameId = mcp.getValue(id)
        val conflicting = sameId.distinctBy { it.url to it.transport?.lowercase() }.size > 1
        val validId = mcpServiceId.matches(id)
        fun review(reason: String) = DependencyAction.Review(if (validId) "核对依赖 · $id" else "核对依赖", reason)
        val service = services.singleOrNull { it.id == id }
        val endpoint = skillMcpHttpsEndpoint(requirement)
        val declared = uiMcpDeclaredConnection(services, id, endpoint)
        val action = when {
            conflicting || services.count { it.id == id } > 1 -> review("同名服务的目标不唯一，请核对来源")
            requirement.registered && requirement.url.isNullOrBlank() -> null
            !validId || endpoint == null -> review("无法确认目标，请核对服务声明")
            declared == UiMcpDeclaredConnection.TARGET_CONFLICT -> review("同名服务的目标不符，请核对来源")
            service != null && java.net.URI(endpoint).rawQuery != null -> review("无法核实服务参数，请手动核对")
            requirement.registered && declared == UiMcpDeclaredConnection.TOOLS_REGISTERED -> null
            service != null -> DependencyAction.Inspect(service)
            requirement.registered -> review("登记状态已变化，请刷新后核对")
            canAuthorize -> DependencyAction.Connect(id, endpoint)
            else -> review("当前无法发起授权")
        }
        SkillDependency(requirement, action)
    }
}
