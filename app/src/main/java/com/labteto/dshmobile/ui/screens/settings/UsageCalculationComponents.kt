package com.labteto.dshmobile.ui.screens.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import com.shenyan.designsystem.foundation.SyMetric
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight



import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import com.shenyan.designsystem.components.SyFlatSurface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.local.usage.saturatingUsageAdd
import com.labteto.dshmobile.local.TokenPromptBreakdown
import com.labteto.dshmobile.local.TokenUsageAction
import com.labteto.dshmobile.local.TokenUsageAnalyticsSnapshot
import com.labteto.dshmobile.local.TokenUsageGroupDetail
import com.labteto.dshmobile.local.TokenUsageGroupKind
import com.labteto.dshmobile.local.TokenUsageGroupSummary
import com.labteto.dshmobile.local.TokenUsageRecord
import com.labteto.dshmobile.local.model.DeepSeekUsageSnapshot
import com.labteto.dshmobile.ui.shenyan.SySegment
import com.labteto.dshmobile.ui.shenyan.SySegmented
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import java.text.DateFormat
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.math.max

@Composable
internal fun UsageReading.totalLabel(): String = when (report) {
    UsageReport.EMPTY -> stringResource(R.string.usage_no_records)
    UsageReport.UNREPORTED -> stringResource(R.string.usage_report_missing)
    UsageReport.PARTIAL -> stringResource(R.string.usage_reported_only, formatTokens(totalTokens))
    UsageReport.REPORTED -> formatTokens(totalTokens)
}

@Composable
internal fun UsageReading.priceLabel(): String? = when (val amount = price) {
    UsagePrice.NoUsage -> null
    UsagePrice.Unknown -> stringResource(R.string.usage_price_unknown)
    UsagePrice.Unpriced -> stringResource(R.string.usage_price_unpriced)
    is UsagePrice.Amount -> stringResource(
        if (amount.subtotal) R.string.usage_price_subtotal else R.string.usage_price_estimate,
        amount.text,
    )
}

@Composable
internal fun UsageReading.breakdownLabel(): String {
    if (report == UsageReport.EMPTY || report == UsageReport.UNREPORTED) return totalLabel()
    val breakdown = "${stringResource(R.string.usage_calculation_input)} ${formatTokens(inputTokens)} · " +
        "${stringResource(R.string.usage_calculation_output)} ${formatTokens(outputTokens)}"
    val usage = if (report == UsageReport.PARTIAL) {
        stringResource(R.string.usage_reported_only, breakdown)
    } else breakdown
    return listOfNotNull(usage, priceLabel()).joinToString(" · ")
}

@Composable
internal fun UsageEfficiency(usage: DeepSeekUsageSnapshot, analytics: TokenUsageAnalyticsSnapshot) {
    SectionHeading(stringResource(R.string.usage_efficiency))
    UsageMetricPair(
        firstLabel = stringResource(R.string.local_usage_cache_hit_rate),
        firstValue = if (usage.cacheMeasuredTokens > 0L) {
            String.format(Locale.US, "%.1f%%", usage.cacheHitRate * 100.0)
        } else stringResource(R.string.usage_calculation_no_data),
        secondLabel = stringResource(R.string.usage_calculation_hit),
        secondValue = if (usage.cacheMeasuredTokens > 0L) formatTokens(usage.cacheHitTokens)
            else stringResource(R.string.usage_no_measured_cache),
    )

    // Different denominators: retain recorded turn and task averages without mixing them.
    val turns = analytics.chat
    if (turns.turnCount > 0 && turns.aggregate.unreportedRequestCount == 0L) {
        UsageMetricPair(
            firstLabel = stringResource(R.string.usage_avg_sent),
            firstValue = formatTokens(turns.averageInputPerTurn),
            secondLabel = stringResource(R.string.usage_avg_received),
            secondValue = formatTokens(turns.averageOutputPerTurn),
        )
        UsageValueLine(
            stringResource(R.string.usage_avg_background), formatTokens(turns.averageBackgroundPerTurn),
        )
    }
    val tasks = analytics.work
    if (tasks.turnCount > 0 && tasks.aggregate.unreportedRequestCount == 0L) {
        UsageMetricPair(
            firstLabel = stringResource(R.string.usage_avg_task_input),
            firstValue = formatTokens(tasks.averageInputPerTurn),
            secondLabel = stringResource(R.string.usage_avg_task_output),
            secondValue = formatTokens(tasks.averageOutputPerTurn),
        )
    }
    if ((turns.turnCount > 0 && turns.aggregate.unreportedRequestCount > 0L) ||
        (tasks.turnCount > 0 && tasks.aggregate.unreportedRequestCount > 0L)
    ) {
        Text(
            stringResource(R.string.usage_partial_averages),
            style = SyType.caption11.withReadingWeight(),
            color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
        )
    }
    if (tasks.aggregate.unreportedRequestCount == 0L && (tasks.mainTokens > 0L || tasks.subagentTokens > 0L)) {
        UsageMetricPair(
            firstLabel = stringResource(R.string.usage_main_agent),
            firstValue = formatTokens(tasks.mainTokens),
            secondLabel = stringResource(R.string.usage_subagent),
            secondValue = formatTokens(tasks.subagentTokens),
        )
    }
}

@Composable
internal fun UsageRangeSelector(selectedIndex: Int, onSelect: (Int) -> Unit) {
    val labels = listOf(
        stringResource(R.string.usage_range_7),
        stringResource(R.string.usage_range_30),
        stringResource(R.string.usage_range_90),
    )
    SySegmented(
        segments = labels.mapIndexed { index, label -> SySegment(index.toString(), label) },
        selectedKey = selectedIndex.toString(),
        onSelect = { key -> key.toIntOrNull()?.let(onSelect) },
    )
}
@Composable
internal fun UsageDayChart(
    days: List<Pair<Long, UsageReading>>,
    selectedEpochDay: Long,
    onSelect: (Long) -> Unit,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val scrollState = rememberLazyListState()
    val maxTokens = max(1L, days.maxOfOrNull { it.second.totalTokens } ?: 1L)
    LaunchedEffect(days.firstOrNull()?.first, days.lastOrNull()?.first) {
        if (days.isNotEmpty()) {
            scrollState.scrollToItem(days.lastIndex)
        }
    }
    LazyRow(
        state = scrollState,
        modifier = Modifier.fillMaxWidth().height(136.dp),
        horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
        verticalAlignment = Alignment.Bottom,
    ) {
        items(days, key = { it.first }) { (epochDay, aggregate) ->
            val selected = epochDay == selectedEpochDay
            val label = aggregate.totalLabel()
            val spokenUsage = when (aggregate.report) {
                UsageReport.EMPTY, UsageReport.UNREPORTED -> label
                else -> "$label Token"
            }
            val totalFraction = aggregate.totalTokens.toFloat() / maxTokens.toFloat()
            val totalHeight = 92.dp * totalFraction.coerceIn(0.04f, 1f)
            val inputFraction = if (aggregate.totalTokens > 0L) {
                aggregate.inputTokens.toFloat() / aggregate.totalTokens.toFloat()
            } else {
                0f
            }
            Column(
                modifier = Modifier
                    .width(SyMetric.touch)
                    .clip(SyShapes.row)
                    .background(if (selected) colors.selected else Color.Transparent)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(epochDay) })
                    .semantics {
                        contentDescription = "${LocalDate.ofEpochDay(epochDay)}，$spokenUsage"
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
            ) {
                Box(
                    modifier = Modifier
                        .height(96.dp)
                        .width(18.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    if (aggregate.totalTokens == 0L) {
                        Box(
                            Modifier
                                .height(4.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(5.dp))
                                .background(colors.materialL3),
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .height(totalHeight)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(5.dp)),
                        ) {
                            if (aggregate.inputTokens > 0L) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .weight(inputFraction.coerceAtLeast(0.05f))
                                        .background(if (selected) colors.primary else colors.primaryPressed),
                                )
                            }
                            if (aggregate.outputTokens > 0L) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .weight((1f - inputFraction).coerceAtLeast(0.05f))
                                        .background(colors.textTertiary),
                                )
                            }
                        }
                    }
                }
                Text(
                    LocalDate.ofEpochDay(epochDay).dayOfMonth.toString(),
                    style = SyType.caption11.withReadingWeight(),
                    color = if (selected) colors.text else colors.textTertiary,
                )
            }
        }
    }
}

@Composable
internal fun UsageGroupRow(group: TokenUsageGroupSummary, onClick: () -> Unit) {
    val reading = group.aggregate.reading()
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SyMetric.touch)
            .clickable(onClick = onClick)
            .padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapLg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
        ) {
            Text(
                group.title,
                style = SyType.std14Strong.withReadingWeight(),
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                when {
                    group.aggregate.unreportedRequestCount == 0L &&
                        (group.mainTokens > 0L || group.subagentTokens > 0L) -> stringResource(
                        R.string.usage_main_sub_summary, formatTokens(group.mainTokens), formatTokens(group.subagentTokens),
                    )
                    group.turnCount > 0 -> stringResource(R.string.usage_turn_count, group.turnCount)
                    else -> stringResource(
                        R.string.usage_request_count,
                        saturatingUsageAdd(group.aggregate.requestCount, group.aggregate.unreportedRequestCount),
                    )
                },
                style = SyType.caption11.withReadingWeight(),
                color = colors.textTertiary,
                maxLines = 1,
            )
            reading.priceLabel()?.let {
                Text(it, style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
            }
        }
        Text(
            reading.totalLabel(),
            style = SyType.small13Strong.withReadingWeight(),
            color = colors.text,
        )
        Spacer(Modifier.width(SyMetric.gapMd))
        Icon(
            imageVector = FeatherIcons.ChevronRight,
            contentDescription = null,
            tint = colors.textTertiary,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
internal fun UsageRequestRow(record: TokenUsageRecord, onClick: () -> Unit) {
    val reading = record.reading()
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SyMetric.touch)
            .clickable(onClick = onClick)
            .padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapMd),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
        ) {
            Text(
                actionLabel(record.context.action),
                style = SyType.small13Strong.withReadingWeight(),
                color = colors.text,
                maxLines = 1,
            )
            Text(
                "${formatTime(record.timestamp)} · ${record.model}" +
                    record.context.agentId?.let { " · $it" }.orEmpty(),
                style = SyType.caption11.withReadingWeight(),
                color = colors.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            reading.priceLabel()?.let {
                Text(it, style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(reading.totalLabel(), style = SyType.small13Strong.withReadingWeight(), color = colors.text)
            if (record.reported) {
                Text(
                    "↓${formatTokens(record.inputTokens)}  ↑${formatTokens(record.outputTokens)}",
                    style = SyType.caption11.withReadingWeight(),
                    color = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
internal fun PromptBreakdownCard(breakdown: TokenPromptBreakdown) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    SectionHeading(stringResource(R.string.usage_prompt_composition))
    SyFlatSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = SyShapes.block,
        color = colors.lilac.copy(alpha = .18f),
    ) {
        Column(
            modifier = Modifier.padding(SyMetric.gapLg),
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
        ) {
            Text(
                stringResource(R.string.usage_estimated_badge),
                style = SyType.caption11.withReadingWeight(),
                color = colors.personaInk,
            )
            PromptLine(stringResource(R.string.usage_prompt_system), breakdown.systemBaseTokens)
            PromptLine(stringResource(R.string.usage_prompt_persona), breakdown.personaStateTokens)
            PromptLine(stringResource(R.string.usage_prompt_memory), breakdown.memoryRuleTokens)
            PromptLine(stringResource(R.string.usage_prompt_history), breakdown.historyTokens)
            PromptLine(stringResource(R.string.usage_prompt_current), breakdown.currentUserTokens)
            PromptLine(stringResource(R.string.usage_prompt_tools), breakdown.toolDefinitionTokens)
            PromptLine(stringResource(R.string.usage_prompt_other), breakdown.otherSystemTokens)
            UsageDivider()
            UsageValueLine(
                stringResource(R.string.usage_estimated_input, formatNumber(breakdown.estimatedInputTokens)),
                "",
                padded = false,
            )
            Text(
                stringResource(R.string.usage_prompt_note),
                style = SyType.caption11.withReadingWeight(),
                color = colors.textTertiary,
            )
        }
    }
}

@Composable
internal fun PromptLine(label: String, value: Int) {
    if (value <= 0) return
    UsageValueLine(label, "≈${formatNumber(value.toLong())}", padded = false)
}

@Composable
internal fun UsageAggregateHero(
    title: String,
    reading: UsageReading,
    badge: String? = null,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(vertical = TrailSpace.gap12),
            verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = TrailType.rowTitle.withTrailReadingWeight(),
                    color = colors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                badge?.let {
                    Text(it, style = SyType.caption11.withReadingWeight(), color = colors.linkInk)
                }
            }
            Text(
                reading.totalLabel(),
                style = TrailType.display.withTrailReadingWeight().copy(fontFeatureSettings = "tnum"),
                color = colors.text,
                modifier = Modifier.testTag("usage-hero-total"),
            )
            if (reading.report != UsageReport.EMPTY) {
                Text(
                    if (reading.report == UsageReport.UNREPORTED) {
                        stringResource(R.string.usage_report_missing_note)
                    } else reading.breakdownLabel(),
                    style = SyType.small13.withReadingWeight(),
                    color = colors.textSecondary,
                    modifier = Modifier.testTag("usage-hero-breakdown"),
                )
            }
        }
    }
}

/** Keep the full value; a pair becomes a column when two readable values do not fit. */
@Composable
internal fun UsageMetricPair(
    firstLabel: String, firstValue: String,
    secondLabel: String, secondValue: String,
    testTag: String = "usageCompactMetric",
    secondTestTag: String = testTag,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val valueStyle = TrailType.title.withTrailReadingWeight().copy(fontFeatureSettings = "tnum")
    val widest = with(density) {
        maxOf(measurer.measure(firstValue, style = valueStyle, softWrap = false).size.width,
            measurer.measure(secondValue, style = valueStyle, softWrap = false).size.width).toDp()
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if ((widest + SyMetric.gapMd * 2) * 2 + SyMetric.gapMd <= maxWidth) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
                CompactMetric(firstLabel, firstValue, Modifier.weight(1f), testTag)
                CompactMetric(secondLabel, secondValue, Modifier.weight(1f), secondTestTag)
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                CompactMetric(firstLabel, firstValue, Modifier.fillMaxWidth(), testTag)
                CompactMetric(secondLabel, secondValue, Modifier.fillMaxWidth(), secondTestTag)
            }
        }
    }
}

@Composable
internal fun CompactMetric(label: String, value: String, modifier: Modifier = Modifier, testTag: String = "usageCompactMetric") {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    // Metric columns share their parent section instead of nesting another glass tile.
    Column(
        modifier = modifier.testTag(testTag)
            .padding(horizontal = SyMetric.gapMd, vertical = SyMetric.gapSm),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
    ) {
        Text(label, style = TrailType.metadata.withTrailReadingWeight(), color = colors.textSecondary)
        Text(
            value,
            style = TrailType.title.withTrailReadingWeight().copy(fontFeatureSettings = "tnum"),
            color = colors.text,
            // Responsive columns already reserve space for the entire numeric value.
            // Regular layout keeps complete text readable without an inner horizontal scroller.
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun SectionHeading(text: String) {
    TrailManagementHeading(text)
}

@Composable
internal fun EmptyUsageDetail(message: String? = null) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val resolvedMessage = message ?: stringResource(R.string.usage_empty_detail)
    Text(
        resolvedMessage,
        modifier = Modifier.fillMaxWidth().padding(SyMetric.gapLg),
        style = SyType.small13.withReadingWeight(),
        color = colors.textSecondary,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UsageValueLine(label: String, value: String, padded: Boolean = true) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (padded) Modifier.padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapMd) else Modifier),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
    ) {
        Text(label, style = TrailType.support.withTrailReadingWeight(), color = colors.textSecondary,
            modifier = Modifier.padding(end = TrailSpace.gap8))
        if (value.isNotEmpty()) {
            Text(value, style = TrailType.rowTitle.withTrailReadingWeight().copy(fontFeatureSettings = "tnum"),
                color = colors.text)
        }
    }
}

@Composable
internal fun UsageDivider() {
    TrailRule()
}

@Composable
internal fun actionLabel(action: TokenUsageAction): String = stringResource(
    when (action) {
        TokenUsageAction.CHAT_REPLY -> R.string.usage_action_chat_reply
        TokenUsageAction.CHAT_REPAIR -> R.string.usage_action_chat_repair
        TokenUsageAction.CHAT_STATE_REFRESH -> R.string.usage_action_chat_state_refresh
        TokenUsageAction.REPLY_SUGGESTIONS -> R.string.usage_action_reply_suggestions
        TokenUsageAction.SESSION_SAMPLE -> R.string.usage_action_session_sample
        TokenUsageAction.GROUP_REPLY -> R.string.usage_action_group_reply
        TokenUsageAction.GROUP_STATE_REFRESH -> R.string.usage_action_group_state_refresh
        TokenUsageAction.GROUP_ANNOUNCEMENT -> R.string.usage_action_group_announcement
        TokenUsageAction.PERSONA_AUTOFILL -> R.string.usage_action_persona_autofill
        TokenUsageAction.PERSONA_INSPECTION -> R.string.usage_action_persona_inspection
        TokenUsageAction.WORK_SUMMARY -> R.string.usage_action_work_summary
        TokenUsageAction.WORK_MAIN -> R.string.usage_action_work_main
        TokenUsageAction.WORK_IMPROVEMENT -> R.string.usage_action_work_improvement
        TokenUsageAction.WORK_SUBAGENT -> R.string.usage_action_work_subagent
        TokenUsageAction.AUTOMATION -> R.string.usage_action_automation
        TokenUsageAction.AUTOMATION_CHAT -> R.string.usage_action_automation_chat
        TokenUsageAction.WEB_SEARCH -> R.string.usage_action_web_search
        TokenUsageAction.VISION -> R.string.usage_action_vision
        TokenUsageAction.UI_STRUCTURE_GENERATION -> R.string.usage_action_other
        TokenUsageAction.OTHER -> R.string.usage_action_other
    },
)

internal data class UsageHistoryGroup(val kind: TokenUsageGroupKind, val summary: TokenUsageGroupSummary)

/** A session ID and a task-run ID can be identical. The source list owns the lookup key. */
internal fun TokenUsageAnalyticsSnapshot.historyGroups(): List<UsageHistoryGroup> = buildList {
    sessions.forEach { add(UsageHistoryGroup(TokenUsageGroupKind.SESSION, it)) }
    tasks.forEach { add(UsageHistoryGroup(TokenUsageGroupKind.TASK, it)) }
}.sortedByDescending { it.summary.lastUsedAt }

internal fun formatEpochDay(epochDay: Long): String =
    LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofPattern("MM/dd"))

internal fun formatTime(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MM/dd HH:mm"))

internal fun formatNumber(value: Long): String =
    NumberFormat.getIntegerInstance().format(value)

internal fun formatTokens(value: Long): String = when {
    value >= 1_000_000_000L -> String.format(Locale.US, "%.2fB", value / 1_000_000_000.0)
    value >= 1_000_000L -> String.format(Locale.US, "%.2fM", value / 1_000_000.0)
    value >= 10_000L -> String.format(Locale.US, "%.1fK", value / 1_000.0)
    else -> formatNumber(value)
}
