package com.labteto.dshmobile.ui.screens.settings

import com.shenyan.designsystem.foundation.SyMetric




import com.labteto.dshmobile.ui.shenyan.SyProgressBar

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import com.shenyan.designsystem.components.SyFlatSurface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.shenyan.designsystem.components.SyDateRangePickerDialog
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.TokenPromptBreakdown
import com.labteto.dshmobile.local.TokenUsageAction
import com.labteto.dshmobile.local.TokenUsageAggregate
import com.labteto.dshmobile.local.TokenUsageAnalyticsSnapshot
import com.labteto.dshmobile.local.TokenUsageDailyBucket
import com.labteto.dshmobile.local.TokenUsageGroupDetail
import com.labteto.dshmobile.local.TokenUsageGroupKind
import com.labteto.dshmobile.local.TokenUsageRecord
import com.labteto.dshmobile.local.model.DeepSeekUsageSnapshot
import com.labteto.dshmobile.local.web.LocalSearchUsageSnapshot
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SySegmentedTabs
import com.labteto.dshmobile.ui.shenyan.SyPopupMenu
import com.labteto.dshmobile.ui.shenyan.SyMenuItem
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.wallpaperReadingBand
import com.labteto.dshmobile.ui.theme.withReadingWeight
import java.text.DateFormat
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.math.max

internal sealed interface UsageDetailSelection {
    data class Group(
        val kind: TokenUsageGroupKind,
        val key: String,
        val title: String,
    ) : UsageDetailSelection

    data class Request(val requestId: String) : UsageDetailSelection
}

private enum class UsageRange(val days: Int) {
    WEEK(7),
    MONTH(30),
    QUARTER(90),
}

/**
 * Human-facing token overview.
 *
 * Provider usage is the only source for totals. Prompt composition is diagnostic only and lives in
 * request detail, so injected prompts/cache/reasoning can never be counted twice.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UsageCalculationPage(
    usage: DeepSeekUsageSnapshot,
    onOpenPricing: () -> Unit,
    analytics: TokenUsageAnalyticsSnapshot = TokenUsageAnalyticsSnapshot(),
    searchUsage: LocalSearchUsageSnapshot = LocalSearchUsageSnapshot(),
    onOpenGroup: (TokenUsageGroupKind, String, String) -> Unit = { _, _, _ -> },
    configuredModels: List<String> = emptyList(),
    selectedModel: String? = null,
    onSelectModel: (String?) -> Unit = {},
    searchTab: androidx.compose.runtime.MutableState<Boolean> = rememberSaveable { mutableStateOf(false) },
) {
    val availableModels = (configuredModels + analytics.byModel.keys).distinct().sorted()
    val visibleAnalytics = selectedModel?.let { analytics.byModel[it] ?: TokenUsageAnalyticsSnapshot() } ?: analytics
    val visibleUsage = selectedModel?.let { visibleAnalytics.tracked.asUsageSnapshot() } ?: usage
    var modelMenuExpanded by remember { androidx.compose.runtime.mutableStateOf(false) }
    var searchSelected by searchTab
    var searchRangeIndex by rememberSaveable { mutableIntStateOf(0) }
    var rangeIndex by rememberSaveable { mutableIntStateOf(0) }
    var customStart by rememberSaveable { mutableStateOf<Long?>(null) }
    var customEnd by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectingRange by rememberSaveable { mutableStateOf(false) }
    var showAllGroups by rememberSaveable(selectedModel) { mutableStateOf(false) }
    var selectedEpochDay by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    SySegmentedTabs(
        labels = listOf(stringResource(R.string.usage_tokens_tab), stringResource(R.string.usage_search_tab)),
        selectedIndex = if (searchSelected) 1 else 0,
        onSelect = { searchSelected = it == 1 },
        modifier = Modifier.fillMaxWidth().testTag("usage-category-tabs"),
    )
    if (searchSelected) {
        val index = searchRangeIndex.coerceIn(0, UsageRange.entries.lastIndex)
        UsageSearchSection(searchUsage, UsageRange.entries[index].days, index) { searchRangeIndex = it }
        return
    }

    val range = UsageRange.entries[rangeIndex.coerceIn(0, UsageRange.entries.lastIndex)]
    val today = LocalDate.now().toEpochDay()
    val customRange = customStart?.let { start -> customEnd?.let { end -> start..end } }
    val presetStart = today - range.days + 1
    val startDay = customRange?.first ?: presetStart
    val endDay = customRange?.last ?: today
    val days = remember(visibleAnalytics.days, startDay, endDay) {
        dailyWindow(visibleAnalytics.days, startDay..endDay)
    }
    val todayUsage = visibleAnalytics.days.firstOrNull { it.epochDay == today }
        ?.combinedTokens() ?: UsageReading()
    val selectedDay = days.firstOrNull { it.first == selectedEpochDay } ?: days.lastOrNull()
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val allModelsLabel = stringResource(R.string.usage_model_all)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.usage_model_filter_label),
            style = SyType.std14Strong.withReadingWeight(),
            color = colors.text,
            modifier = Modifier.weight(1f),
        )
        Box {
            SyButton(
                text = (selectedModel ?: stringResource(R.string.usage_model_all)) + " ▾",
                onClick = { modelMenuExpanded = true },
                variant = SyButtonVariant.Ghost,
            )
            SyPopupMenu(
                expanded = modelMenuExpanded,
                onDismiss = { modelMenuExpanded = false },
                items = (listOf<String?>(null) + availableModels).map { model ->
                    SyMenuItem(
                        text = model ?: allModelsLabel,
                        onClick = { onSelectModel(model) },
                    )
                },
            )
        }
    }
    UsageAggregateHero(
        title = stringResource(
            if (selectedModel == null) R.string.usage_device_total else R.string.usage_selected_model_total,
        ),
        reading = visibleUsage.reading(deviceTotal = selectedModel == null),
    )
    if (selectedModel != null && analytics.modelHistoryPartial) {
        Text(
            stringResource(R.string.usage_model_history_partial),
            style = SyType.caption11.withReadingWeight(),
            color = colors.textTertiary,
        )
    }

    UsageMetricPair(
        firstLabel = stringResource(R.string.usage_calculation_requests),
        firstValue = formatNumber(visibleUsage.totalRequestCount),
        secondLabel = stringResource(R.string.usage_today),
        secondValue = todayUsage.totalLabel(),
        testTag = "usagePrimaryMetric",
    )

    if (selectedModel == null && analytics.byModel.isNotEmpty()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
        ) {
            Text(stringResource(R.string.fluid_model_composition), style = SyType.std14Strong,
                color = colors.text)
            val total = analytics.byModel.values.sumOf { it.tracked.totalTokens.toDouble() }.coerceAtLeast(1.0)
            androidx.compose.foundation.lazy.LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapLg),
            ) {
                analytics.byModel.entries.sortedByDescending { it.value.tracked.totalTokens }.forEach { entry ->
                    item(key = entry.key) {
                        val reading = entry.value.tracked.reading()
                        // Design #04: the model-composition rows are functional filter
                        // entrances backed by the same selectedModel source as the menu.
                        SyFlatSurface(
                            onClick = { onSelectModel(entry.key) },
                            modifier = Modifier.fillMaxWidth()
                                .testTag("usage-model-select:" + entry.key),
                            shape = SyShapes.row,
                            color = androidx.compose.ui.graphics.Color.Transparent,
                        ) {
                            Column(
                                modifier = Modifier.padding(SyMetric.gapMd),
                                verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
                            ) {
                                Row {
                                    Text(
                                        entry.key,
                                        style = SyType.small13Strong.withReadingWeight(),
                                        modifier = Modifier.weight(1f),
                                        color = colors.text,
                                    )
                                    Text(
                                        reading.totalLabel(),
                                        style = SyType.caption11.copy(fontFeatureSettings = "tnum"),
                                        color = colors.textSecondary,
                                    )
                                }
                                reading.priceLabel()?.let {
                                    Text(it, style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
                                }
                                if (reading.report == UsageReport.REPORTED || reading.report == UsageReport.PARTIAL) {
                                    SyProgressBar((reading.totalTokens.toDouble() / total).toFloat())
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(SyMetric.gapLg),
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapLg),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
                Text(
                    stringResource(R.string.usage_daily_title),
                    style = SyType.std14Strong.withReadingWeight(),
                    color = colors.text,
                    modifier = Modifier.fillMaxWidth(),
                )
                UsageRangeSelector(
                    selectedIndex = if (customRange == null) rangeIndex else -1,
                    onSelect = {
                        rangeIndex = it
                        customStart = null
                        customEnd = null
                    },
                )
                SyButton(
                    text = if (customRange == null) stringResource(R.string.usage_range_custom)
                    else stringResource(
                        R.string.usage_range_custom_value,
                        LocalDate.ofEpochDay(startDay).toString(),
                        LocalDate.ofEpochDay(endDay).toString(),
                    ),
                    onClick = { selectingRange = true },
                    variant = SyButtonVariant.Outline,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (selectingRange) {
                val firstAvailable = minOf(
                    startDay, today - UsageRange.QUARTER.days + 1,
                    visibleAnalytics.days.minOfOrNull(TokenUsageDailyBucket::epochDay) ?: today,
                )
                val selectableDates = remember(firstAvailable, today) {
                    object : SelectableDates {
                        override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                            Math.floorDiv(utcTimeMillis, 86_400_000L) in firstAvailable..today
                    }
                }
                SyDateRangePickerDialog(
                    visible = true,
                    onDismiss = { selectingRange = false },
                    onConfirm = { firstMillis, lastMillis ->
                        customStart = Math.floorDiv(firstMillis, 86_400_000L)
                        customEnd = Math.floorDiv(lastMillis, 86_400_000L)
                        selectedEpochDay = Math.floorDiv(lastMillis, 86_400_000L)
                        selectingRange = false
                    },
                    initialStartMillis = LocalDate.ofEpochDay(startDay)
                        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                    initialEndMillis = LocalDate.ofEpochDay(endDay)
                        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                    selectableDates = selectableDates,
                    yearRange = LocalDate.ofEpochDay(firstAvailable).year..LocalDate.ofEpochDay(today).year,
                )
            }
            UsageDayChart(
                days = days,
                selectedEpochDay = selectedDay?.first ?: selectedEpochDay,
                onSelect = { selectedEpochDay = it },
            )
            selectedDay?.let { (day, aggregate) ->
                Column(verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm)) {
                    Text(
                        formatEpochDay(day),
                        style = SyType.small13Strong.withReadingWeight(),
                        color = colors.text,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        aggregate.breakdownLabel(),
                        style = SyType.caption11.withReadingWeight(),
                        color = colors.textSecondary,
                    )
                }
            }
        }
    }

    UsageEfficiency(visibleUsage, visibleAnalytics)

    val groups = remember(visibleAnalytics.sessions, visibleAnalytics.tasks) { visibleAnalytics.historyGroups() }
    SectionHeading(stringResource(R.string.usage_recent_activity))
    if (groups.isEmpty()) {
        EmptyUsageDetail()
    } else {
        Column(modifier = Modifier.fillMaxWidth()) {
            val visibleGroups = if (showAllGroups) groups else groups.take(12)
            visibleGroups.forEachIndexed { index, (kind, group) ->
                UsageGroupRow(
                    group = group,
                    onClick = { onOpenGroup(kind, group.key, group.title) },
                )
                if (index != visibleGroups.lastIndex) UsageDivider()
            }
        }
        if (groups.size > 12) {
            SyButton(
                text = if (showAllGroups) {
                    stringResource(R.string.usage_show_recent)
                } else {
                    stringResource(R.string.usage_show_all, groups.size)
                },
                onClick = { showAllGroups = !showAllGroups },
                variant = SyButtonVariant.Ghost,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (selectedModel == null && usage.totalTokens > analytics.tracked.totalTokens) {
        SyFlatSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = SyShapes.row,
            color = colors.selected,
        ) {
            Column(
                modifier = Modifier.padding(SyMetric.gapLg),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
            ) {
                if (analytics.trackedSince > 0L) {
                    Text(
                        stringResource(
                            R.string.usage_detailed_since,
                            DateFormat.getDateInstance(DateFormat.MEDIUM)
                                .format(Date(analytics.trackedSince)),
                        ),
                        style = SyType.small13Strong.withReadingWeight(),
                        color = colors.text,
                    )
                }
                Text(
                    stringResource(R.string.usage_legacy_notice),
                    style = SyType.caption11.withReadingWeight(),
                    color = colors.textSecondary,
                )
            }
        }
    }

    if (visibleUsage.unreportedRequestCount > 0L || (selectedModel == null && usage.unpricedTokens > 0L)) {
        SyFlatSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = SyShapes.row,
            color = colors.warning.copy(alpha = .18f),
        ) {
            Column(
                modifier = Modifier.padding(SyMetric.gapLg),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
            ) {
                Text(
                    stringResource(R.string.usage_calculation_partial),
                    style = SyType.small13Strong.withReadingWeight(),
                    color = colors.warningInk,
                )
                if (visibleUsage.unreportedRequestCount > 0L) {
                    Text(
                        stringResource(R.string.local_usage_unreported, visibleUsage.unreportedRequestCount),
                        style = SyType.caption11.withReadingWeight(),
                        color = colors.textSecondary,
                    )
                }
                if (selectedModel == null && usage.unpricedTokens > 0L) {
                    Text(
                        stringResource(R.string.local_usage_unpriced, formatNumber(usage.unpricedTokens)),
                        style = SyType.caption11.withReadingWeight(),
                        color = colors.textSecondary,
                    )
                }
            }
        }
    }

    Text(
        stringResource(R.string.usage_calculation_disclaimer),
        style = SyType.caption11.withReadingWeight(),
        color = colors.textTertiary,
    )
    SyButton(
        text = stringResource(R.string.usage_calculation_view_prices),
        onClick = onOpenPricing,
        variant = SyButtonVariant.Ghost,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun UsageLogPage(
    selectedModel: String?,
    loadPage: suspend (String?, String?) -> com.labteto.dshmobile.uicontract.UiUsageHistoryPage,
    onOpenRequest: (String) -> Unit,
) {
    var records by remember(selectedModel) { mutableStateOf(emptyList<TokenUsageRecord>()) }
    var cursor by remember(selectedModel) { mutableStateOf<String?>(null) }
    var request by remember(selectedModel) { mutableIntStateOf(0) }
    var loading by remember(selectedModel) { mutableStateOf(true) }
    var error by remember(selectedModel) { mutableStateOf(false) }

    LaunchedEffect(selectedModel, request) {
        val from = if (error) null else cursor
        loading = true
        error = false
        try {
            val page = loadPage(selectedModel, from)
            records = if (from == null) page.records else records + page.records
            cursor = page.nextCursor
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = true
        } finally {
            loading = false
        }
    }
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    Column(modifier = Modifier.fillMaxWidth().wallpaperReadingBand()) {
        UsageModelScope(selectedModel)
        Text(stringResource(R.string.usage_log_retention), style = SyType.small13.withReadingWeight(),
            color = colors.textSecondary)
        records.forEachIndexed { index, record ->
            UsageRequestRow(record = record, onClick = { onOpenRequest(record.requestId) })
            if (index != records.lastIndex) UsageDivider()
        }
        if (loading) Text(stringResource(R.string.common_loading),
            style = SyType.std14.withReadingWeight(), color = colors.textSecondary)
        if (error) Text(stringResource(R.string.usage_log_load_failed),
            style = SyType.std14.withReadingWeight(), color = colors.dangerInk)
        if (!loading && !error && records.isEmpty()) {
            EmptyUsageDetail(message = stringResource(R.string.usage_log_empty))
        }
        if (!loading && (error || cursor != null)) SyButton(
            text = stringResource(if (error) R.string.common_retry else R.string.usage_log_older),
            onClick = { request++ },
            variant = SyButtonVariant.Ghost,
        )
    }
}

@Composable
private fun UsageModelScope(selectedModel: String?) {
    Text(
        stringResource(R.string.usage_model_in_scope, selectedModel ?: stringResource(R.string.usage_model_all)),
        style = SyType.small13Strong.withReadingWeight(),
        color = com.shenyan.designsystem.foundation.LocalSyColors.current.text,
    )
}

@Composable
internal fun UsageGroupDetailPage(
    detail: TokenUsageGroupDetail?,
    onOpenRequest: (String) -> Unit,
    selectedModel: String? = null,
) {
    if (selectedModel != null) UsageModelScope(selectedModel)
    if (detail == null) {
        EmptyUsageDetail()
        return
    }
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    UsageAggregateHero(
        title = detail.title,
        reading = detail.aggregate.reading(),
    )

    if (detail.agents.size > 1 || detail.agents.any { it.runKind.isNotBlank() }) {
        SectionHeading(stringResource(R.string.usage_agents))
        Column(modifier = Modifier.fillMaxWidth()) {
            Column {
                detail.agents.forEachIndexed { index, agent ->
                    UsageValueLine(agent.title, agent.aggregate.reading().totalLabel())
                    if (index != detail.agents.lastIndex) UsageDivider()
                }
            }
        }
    }

    if (detail.actions.isNotEmpty()) {
        SectionHeading(stringResource(R.string.usage_actions))
        Column(modifier = Modifier.fillMaxWidth()) {
            Column {
                detail.actions.forEachIndexed { index, item ->
                    UsageValueLine(actionLabel(item.action), item.aggregate.reading().totalLabel())
                    if (index != detail.actions.lastIndex) UsageDivider()
                }
            }
        }
    }

    SectionHeading(stringResource(R.string.usage_log_title))
    Column(modifier = Modifier.fillMaxWidth()) {
        Column {
            val records = detail.records
            records.forEachIndexed { index, record ->
                UsageRequestRow(record = record, onClick = { onOpenRequest(record.requestId) })
                if (index != records.lastIndex) UsageDivider()
            }
        }
    }
}

@Composable
internal fun UsageRequestDetailPage(record: TokenUsageRecord?) {
    if (record == null) {
        EmptyUsageDetail()
        return
    }
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    UsageAggregateHero(
        title = actionLabel(record.context.action),
        reading = record.reading(),
        badge = if (record.reported) stringResource(R.string.usage_exact_badge) else null,
    )

    if (record.reported) {
        Column(
            modifier = Modifier.padding(SyMetric.gapLg),
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
        ) {
            UsageValueLine(
                stringResource(R.string.usage_calculation_input),
                formatNumber(record.inputTokens),
                padded = false,
            )
            UsageValueLine(
                stringResource(R.string.usage_calculation_hit),
                formatNumber(record.cacheHitTokens),
                padded = false,
            )
            UsageValueLine(
                stringResource(R.string.usage_calculation_miss),
                formatNumber(record.cacheMissTokens),
                padded = false,
            )
            UsageValueLine(
                stringResource(R.string.usage_calculation_cache_write),
                formatNumber(record.cacheWriteTokens),
                padded = false,
            )
            UsageValueLine(
                stringResource(R.string.usage_calculation_output),
                formatNumber(record.outputTokens),
                padded = false,
            )
            Text(
                stringResource(
                    R.string.usage_calculation_reasoning_note,
                    formatNumber(record.reasoningTokens),
                ),
                style = SyType.caption11.withReadingWeight(),
                color = colors.textTertiary,
            )
        }
    }

    PromptBreakdownCard(record.promptBreakdown)

    val modelStep = record.context.step?.let { step ->
        stringResource(R.string.usage_model_step, record.model, step)
    } ?: record.model
    Text(
        "$modelStep · ${formatTime(record.timestamp)}",
        style = SyType.caption11.withReadingWeight(),
        color = colors.textTertiary,
    )
}

/** A UI-only projection; server-reported request accounting remains in TokenUsageAnalyticsStore. */
private fun TokenUsageAggregate.asUsageSnapshot() = DeepSeekUsageSnapshot(
    inputTokens = inputTokens,
    cacheHitTokens = cacheHitTokens,
    cacheMissTokens = cacheMissTokens,
    cacheWriteTokens = cacheWriteTokens,
    outputTokens = outputTokens,
    reasoningTokens = reasoningTokens,
    requestCount = requestCount,
    unreportedRequestCount = unreportedRequestCount,
    estimatedCostCny = estimatedCostCny,
)
