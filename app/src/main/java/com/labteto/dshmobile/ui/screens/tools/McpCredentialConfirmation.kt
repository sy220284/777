package com.labteto.dshmobile.ui.screens.tools

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import kotlinx.coroutines.isActive

internal enum class McpCredentialAction { REVOKE, CLEAR }

/** Single-use UI consent. Never persist or stringify a target URL, even across recreation. */
internal class McpCredentialReview(
    private val action: McpCredentialAction,
    private val serverId: String,
    private val endpoint: String,
    private val isCurrent: () -> Boolean,
) {
    private enum class Phase { REVIEW, PERMISSION, CLOSED }
    private var phase = Phase.REVIEW

    val serviceLabel: String? = when {
        !serverId.matches(Regex("[A-Za-z0-9_-]{1,24}")) -> null
        serverId.length >= 6 -> serverId.take(3) + "…" + serverId.takeLast(2)
        serverId.length >= 3 -> serverId.take(1) + "…" + serverId.takeLast(1)
        else -> serverId.take(1) + "…"
    }

    fun cancel() { phase = Phase.CLOSED }

    fun confirm(
        withNetworkPermission: (String, () -> Unit) -> Unit,
        onRevoke: (String, String) -> Unit,
        onClear: (String) -> Unit,
    ) {
        if (phase != Phase.REVIEW) return
        phase = Phase.CLOSED
        if (serviceLabel == null || !isCurrent()) return
        when (action) {
            McpCredentialAction.CLEAR -> onClear(serverId)
            McpCredentialAction.REVOKE -> {
                if (endpoint.isBlank()) return
                phase = Phase.PERMISSION
                withNetworkPermission(endpoint) {
                    if (phase == Phase.PERMISSION) {
                        phase = Phase.CLOSED
                        if (isCurrent()) onRevoke(serverId, endpoint)
                    }
                }
            }
        }
    }
}

@Composable
internal fun McpCredentialButton(
    action: McpCredentialAction,
    serverId: String,
    endpoint: String,
    state: ToolsUiState,
    permissionPending: Boolean,
    withNetworkPermission: (String, () -> Unit) -> Unit,
    onRevoke: (String, String) -> Unit,
    onClear: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val id = serverId.trim()
    val address = endpoint.trim()
    val revoke = action == McpCredentialAction.REVOKE
    val matching = state.servers.filter { it.id == id }
    val service = matching.singleOrNull()
    val unavailable = state.loading || state.loadFailed || matching.size > 1
    // Invalidate stale clicks and delayed permission results, even after switching back to the same ID.
    val identity = remember(action, id, address, service?.transport, service?.target, unavailable) { Any() }
    val currentIdentity by rememberUpdatedState(identity)
    val scope = rememberCoroutineScope()
    val blocked by rememberUpdatedState(unavailable || permissionPending)
    var review by remember(identity) { mutableStateOf<McpCredentialReview?>(null) }
    val ready = id.isNotEmpty() && (!revoke || address.isNotEmpty())

    TrailButton(
        label = if (revoke) "撤销授权" else "清除该 MCP 服务的认证信息",
        onClick = {
            if (ready && !blocked && review == null && identity === currentIdentity) {
                review = McpCredentialReview(action, id, address) {
                    scope.isActive && identity === currentIdentity
                }
            }
        },
        enabled = ready && !blocked && review == null,
        kind = TrailButtonKind.QUIET,
        modifier = modifier,
    )

    val request = review ?: return
    val dismiss: () -> Unit = {
        request.cancel()
        if (review === request) review = null
    }
    SyDialog(
        title = if (revoke) "撤销 MCP 授权？" else "清除本机凭据？",
        onDismiss = dismiss,
    ) {
        val colors = LocalTrailColors.current
        Text(
            request.serviceLabel?.let { "MCP 服务：$it" } ?: "服务名称无效，请返回核对。",
            style = TrailType.rowTitle.withTrailReadingWeight(),
            color = colors.text,
        )
        Text(
            if (revoke) "将断开连接。如使用 OAuth 登录，会尝试撤销远端授权。即使远端未确认，也会清除本机凭据。下次使用需重新认证。"
            else "将按服务名称断开连接并清除本机凭据，不会撤销远端授权。下次使用需重新认证。",
            style = TrailType.body.withTrailReadingWeight(),
            color = colors.supporting,
        )
        TrailButton(
            label = if (revoke) "确认撤销" else "确认清除本机凭据",
            onClick = {
                if (review === request && !blocked) {
                    review = null
                    request.confirm(withNetworkPermission, onRevoke, onClear)
                }
            },
            enabled = !blocked && request.serviceLabel != null,
            kind = TrailButtonKind.DANGER,
            modifier = Modifier.fillMaxWidth(),
        )
        TrailButton(
            label = stringResource(R.string.common_cancel),
            onClick = dismiss,
            kind = TrailButtonKind.QUIET,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
