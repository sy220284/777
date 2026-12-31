package com.labteto.dshmobile.ui.screens.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.components.StateDot
import com.labteto.dshmobile.ui.components.StateDotState
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import com.labteto.dshmobile.uicontract.UiMcpServerSnapshot
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.SyMetric
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import kotlinx.coroutines.isActive

/** The manager shows the exact registration a user chose. Opening it never pings the service. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun McpServiceInventory(
    servers: List<UiMcpServerSnapshot>,
    original: UiMcpServerSnapshot?,
    busy: Boolean,
    onDisconnect: (String) -> Unit,
) {
    val colors = LocalSyColors.current
    val visible = if (original == null) servers else listOfNotNull(original.resolveIn(servers))
    if (visible.isEmpty()) {
        Text(
            stringResource(if (original == null) R.string.tools_no_services else R.string.mcp_inventory_changed),
            style = SyType.small13.withReadingWeight(),
            color = colors.textSecondary,
        )
        return
    }
    var expanded by remember(original) { mutableStateOf<UiMcpServerSnapshot?>(null) }
    val epoch = remember(servers, original, busy) { Any() }
    val current by rememberUpdatedState(epoch)
    val scope = rememberCoroutineScope()
    visible.forEachIndexed { index, server ->
        if (index > 0) TrailRule()
        val info = connectorMarketState(server.registration, server.connection)
        val status = when (info.status) {
            ExtensionMarketStatus.FAILED -> StateDotState.Error
            ExtensionMarketStatus.CONNECTING -> StateDotState.Running
            else -> StateDotState.Warning
        }
        Column(Modifier.fillMaxWidth().padding(vertical = SyMetric.gapSm)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
            ) {
                StateDot(status)
                Column(Modifier.weight(1f)) {
                    Text(
                        if (original != null) stringResource(R.string.mcp_focused_server, server.id) else server.id,
                        style = TrailType.rowTitle.withTrailReadingWeight(),
                        color = colors.text,
                        modifier = Modifier.testTag("mcp-service-name"),
                    )
                    Text(
                        info.label + " · " + stringResource(R.string.tools_server_summary, server.transport.uppercase(), server.tools.size),
                        style = SyType.small13.withReadingWeight(),
                        color = if (status == StateDotState.Error) colors.dangerInk else colors.textSecondary,
                    )
                }
            }
            val open = expanded?.resolveIn(servers) == server
            val canDisconnect = !busy && server.resolveIn(servers) != null
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm)) {
                TrailButton(
                    label = stringResource(R.string.cap_center_view_tools),
                    onClick = { expanded = if (open) null else server },
                    enabled = server.tools.isNotEmpty() || server.unavailableTools.isNotEmpty(),
                    kind = TrailButtonKind.QUIET,
                )
                TrailButton(
                    label = stringResource(R.string.tools_disconnect),
                    onClick = { if (canDisconnect && current === epoch && scope.isActive) onDisconnect(server.id) },
                    enabled = canDisconnect,
                    kind = TrailButtonKind.SECONDARY,
                )
            }
            if (open) {
                Text(
                    (server.tools + server.unavailableTools.map { (name, reason) -> "未注册工具 $name：$reason" })
                        .joinToString("\n"),
                    style = SyType.caption11.withReadingWeight(),
                    color = colors.textSecondary,
                    modifier = Modifier.padding(bottom = SyMetric.gapMd),
                )
            }
        }
    }
}
