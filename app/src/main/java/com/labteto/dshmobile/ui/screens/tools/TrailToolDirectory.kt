package com.labteto.dshmobile.ui.screens.tools

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.components.StateDotState
import com.labteto.dshmobile.ui.components.SyEntryIcons
import com.labteto.dshmobile.ui.shenyan.SySearchField
import com.labteto.dshmobile.uicontract.UiToolCapabilitySnapshot
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** This is a read-only directory. Selecting a result still only hands a draft to the conversation. */
@Composable
internal fun TrailToolDirectory(
    query: String,
    onQueryChange: (String) -> Unit,
    inventoryRevision: Long,
    inventory: List<Any>,
    discover: (String) -> List<UiToolCapabilitySnapshot>,
    onUseCapability: ((String) -> Unit)?,
) {
    val colors = LocalTrailColors.current
    var attempt by remember { mutableIntStateOf(0) }
    SySearchField(value = query, onValueChange = onQueryChange,
        placeholder = stringResource(R.string.trail_tools_directory_query),
        modifier = Modifier.fillMaxWidth().testTag("tool-directory-search"))

    // A new query or inventory immediately invalidates the success for the previous target.
    val epoch = remember(query, inventoryRevision, inventory, attempt) { Any() }
    val activeEpoch by rememberUpdatedState(epoch)
    val result by key(epoch) {
        produceState<Result<List<UiToolCapabilitySnapshot>>?>(null) {
            delay(120)
            value = try {
                val matches = withContext(Dispatchers.Default) { discover(query) }
                currentCoroutineContext().ensureActive()
                Result.success(matches)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                Result.failure(failure)
            }
        }
    }
    val shown = result
    when {
        shown == null -> TrailCapabilityReadStatus(
            "directory-loading", stringResource(R.string.trail_tools_directory_loading),
        )
        shown.isFailure -> TrailCapabilityReadStatus(
            "directory-error", stringResource(R.string.trail_tools_directory_failed),
            recovery = stringResource(R.string.common_retry) to { attempt++ }, error = true,
        )
        shown.getOrThrow().isEmpty() -> TrailCapabilityReadStatus(
            "directory-no-match",
            stringResource(if (query.isBlank()) R.string.trail_tools_directory_empty else R.string.tools_catalog_no_match),
            recovery = if (query.isNotBlank()) stringResource(R.string.trail_capability_search_clear) to {
                onQueryChange("")
            } else null,
        )
        else -> {
            val matches = shown.getOrThrow()
            Text(stringResource(R.string.trail_tools_directory_count, matches.size),
                style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp).testTag("tool-directory-results")) {
                items(matches, key = { it.name }) { capability ->
                    TrailRule()
                    ToolCapabilityRow(
                        title = capability.name,
                        status = capability.family + " · " + capability.access,
                        state = StateDotState.Idle,
                        icon = SyEntryIcons.Tools,
                        onClick = onUseCapability?.let { handoff -> {
                            if (activeEpoch === epoch) {
                                handoff("请使用 " + capability.name + " 工具完成当前工作，核验调用与执行回执。")
                            }
                        } },
                    )
                }
            }
        }
    }
}
