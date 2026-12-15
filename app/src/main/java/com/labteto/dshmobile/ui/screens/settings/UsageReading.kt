package com.labteto.dshmobile.ui.screens.settings

import com.labteto.dshmobile.local.TokenUsageAggregate
import com.labteto.dshmobile.local.TokenUsageDailyBucket
import com.labteto.dshmobile.local.TokenUsageRecord
import com.labteto.dshmobile.local.model.DeepSeekUsageSnapshot
import com.labteto.dshmobile.local.usage.saturatingUsageAdd
import java.util.Locale

internal enum class UsageReport { EMPTY, UNREPORTED, REPORTED, PARTIAL }

internal sealed interface UsagePrice {
    data object NoUsage : UsagePrice
    data object Unknown : UsagePrice
    data object Unpriced : UsagePrice
    data class Amount(val text: String, val subtotal: Boolean) : UsagePrice
}

/** The ledger has a lifetime unpriced balance, not a price flag on each request. */
internal data class UsageReading(
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
    private val reports: Long = 0,
    private val missing: Long = 0,
    private val cost: Double = 0.0,
    private val deviceUnpriced: Long? = null,
) {
    val totalTokens: Long get() = saturatingUsageAdd(inputTokens, outputTokens)
    val report: UsageReport
        get() = when {
            reports == 0L && totalTokens == 0L ->
                if (missing == 0L) UsageReport.EMPTY else UsageReport.UNREPORTED
            missing > 0L -> UsageReport.PARTIAL
            else -> UsageReport.REPORTED
        }

    val price: UsagePrice
        get() {
            if (report == UsageReport.EMPTY || report == UsageReport.UNREPORTED) return UsagePrice.NoUsage
            if (cost == 0.0 && (deviceUnpriced ?: 0L) > 0L) return UsagePrice.Unpriced
            return UsagePrice.Amount(
                text = positiveEstimateText(cost) ?: return UsagePrice.Unknown,
                // A positive amount proves the estimate for a single request, not its neighbours.
                subtotal = missing > 0L || (deviceUnpriced?.let { it > 0L } ?: (reports != 1L)),
            )
        }
}

/** A missing or sentinel zero cost is not proof of free service. */
internal fun positiveEstimateText(cost: Double?, sample: Boolean = false): String? {
    if (cost == null || !cost.isFinite() || cost <= 0.0) return null
    val unit = if (sample) 0.000001 else 0.0001
    val format = if (sample) "¥%.6f" else "¥%.4f"
    return if (cost < unit) "< " + String.format(Locale.US, format, unit) else String.format(Locale.US, format, cost)
}

internal fun TokenUsageRecord.reading(): UsageReading = if (reported) {
    UsageReading(inputTokens, outputTokens, reports = 1, cost = estimatedCostCny)
} else {
    UsageReading(missing = 1)
}

internal fun DeepSeekUsageSnapshot.reading(deviceTotal: Boolean) = UsageReading(
    inputTokens, outputTokens, requestCount, unreportedRequestCount, estimatedCostCny,
    deviceUnpriced = unpricedTokens.takeIf { deviceTotal },
)

internal fun TokenUsageAggregate.reading() = UsageReading(
    inputTokens, outputTokens, requestCount, unreportedRequestCount, estimatedCostCny,
)

internal fun TokenUsageDailyBucket.combinedTokens(): UsageReading = combined().reading()

internal fun dailyWindow(
    source: List<TokenUsageDailyBucket>,
    days: LongRange,
): List<Pair<Long, UsageReading>> {
    val byDay = source.associateBy(TokenUsageDailyBucket::epochDay)
    return days.map { epochDay -> epochDay to (byDay[epochDay]?.combinedTokens() ?: UsageReading()) }
}
