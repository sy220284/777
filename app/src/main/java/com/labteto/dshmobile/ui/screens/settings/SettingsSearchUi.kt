package com.labteto.dshmobile.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.shenyan.SySearchField
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

internal data class SettingsSearchFocus(val title: String, val request: String)
internal val LocalSettingsSearchFocus = compositionLocalOf<SettingsSearchFocus?> { null }

/** Attached by the actual setting row/heading, so search cannot drift to a stale offset. */
internal fun Modifier.settingsSearchAnchor(title: String): Modifier = composed {
    val target = LocalSettingsSearchFocus.current
    if (target?.title != title) return@composed this
    val requester = remember { BringIntoViewRequester() }
    var placed by remember(target.request) { mutableStateOf(false) }
    val description = stringResource(R.string.settings_search_focus)
    LaunchedEffect(target.request, placed) {
        if (placed) {
            withFrameNanos { }
            requester.bringIntoView()
        }
    }
    this.bringIntoViewRequester(requester)
        .onGloballyPositioned { placed = true }
        .background(LocalTrailColors.current.trace)
        .testTag("settings-search-target")
        .semantics { stateDescription = description }
}

@Composable
internal fun SettingsSearchResults(
    query: String,
    onQueryChange: (String) -> Unit,
    onSelect: (SettingsSearchEntry) -> Unit,
    entries: List<SettingsSearchEntry> = settingsSearchEntries,
) {
    val resources = LocalResources.current
    val focus = LocalFocusManager.current
    val colors = LocalTrailColors.current
    val configuration = LocalConfiguration.current
    val results = remember(query, configuration, entries) {
        searchSettingsEntries(query, entries) { resources.getString(it) }
    }
    val currentResults by rememberUpdatedState(results)
    // This list state is saved by the settings hierarchy. New words start at the top;
    // backing out of a concrete setting returns to the existing query and position.
    val resultsScroll = rememberLazyListState()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
        SySearchField(query, { next ->
            if (next != query) resultsScroll.requestScrollToItem(0)
            onQueryChange(next)
        },
            modifier = Modifier.fillMaxWidth().testTag("settings-search-input"),
            placeholder = stringResource(R.string.settings_search_hint))
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("settings-search-results"), state = resultsScroll) {
            item(key = "search-result-status") {
                Column(Modifier.padding(bottom = TrailSpace.gap12)) {
                    if (results.isEmpty()) {
                        TrailManagementHeading(stringResource(R.string.settings_search_empty))
                        Text(stringResource(R.string.trail_settings_search_recovery),
                            style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
                        if (query.isNotBlank()) TrailButton(
                            stringResource(R.string.trail_capability_search_clear),
                            {
                                focus.clearFocus()
                                resultsScroll.requestScrollToItem(0)
                                onQueryChange("")
                            },
                            kind = TrailButtonKind.QUIET,
                        )
                    } else if (query.isBlank()) {
                        TrailManagementHeading(stringResource(R.string.trail_settings_search_browse))
                    } else {
                        Text(stringResource(R.string.settings_search_count, results.size),
                            style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
                    }
                }
            }
            items(results, key = { it.id }) { entry ->
                TrailRule()
                val page = settingsPageEntry(entry.destination)
                AppSettingsRow(
                    icon = entry.destination.settingsIcon,
                    title = stringResource(entry.titleRes),
                    subtitle = page?.takeUnless { it.id == entry.id }?.let {
                        stringResource(R.string.settings_search_path, stringResource(it.titleRes))
                    },
                    onClick = {
                        if (entry in currentResults) {
                            focus.clearFocus()
                            onSelect(entry)
                        }
                    },
                    compact = true,
                )
            }
        }
    }
}
