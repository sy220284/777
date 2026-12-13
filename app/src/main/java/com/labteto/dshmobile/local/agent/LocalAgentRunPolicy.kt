package com.labteto.dshmobile.local.agent

/** Action-specific tool eligibility, independent of the session's historical storage tag. */
internal data class LocalAgentRunPolicy(
    val toolsEnabled: Boolean,
    val allowToolExecution: Boolean,
    val foregroundAction: LocalForegroundAction? = null,
)

/** The child runner separately enforces its inherited allowlist, approvals and mutation budget. */
internal val subagentRunPolicy = LocalAgentRunPolicy(
    toolsEnabled = true,
    allowToolExecution = true,
)
