package com.labteto.dshmobile.ui.screens.settings

import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.TokenUsageAggregate
import com.labteto.dshmobile.local.TokenUsageAnalyticsSnapshot
import com.labteto.dshmobile.local.TokenUsageDailyBucket
import com.labteto.dshmobile.local.TokenUsageGroupKind
import com.labteto.dshmobile.local.TokenUsageGroupSummary
import com.labteto.dshmobile.local.TokenUsageRecord
import com.labteto.dshmobile.local.model.DeepSeekUsageSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class UnifiedUsagePresentationTest {
    @Test fun dailyWindowKeepsEmptyMissingReportedZeroAndMixedRequestsDistinct() {
        val missing = TokenUsageAggregate(unreportedRequestCount = 1)
        val zero = TokenUsageAggregate(requestCount = 1)
        val chart = dailyWindow(
            listOf(
                TokenUsageDailyBucket(epochDay = 2, other = missing),
                TokenUsageDailyBucket(epochDay = 3, chat = zero),
                TokenUsageDailyBucket(epochDay = 4, chat = zero, work = missing),
            ),
            1L..4L,
        ).map { it.second }

        assertNotEquals("No requests and missing usage must not be the same day", chart[0], chart[1])
        assertNotEquals("A missing report is not a measured zero", chart[1], chart[2])
        assertNotEquals("A partial report must retain the missing request", chart[2], chart[3])
        assertEquals(listOf(0L, 0L, 0L, 0L), chart.map { it.totalTokens })
        assertEquals(
            listOf(UsageReport.EMPTY, UsageReport.UNREPORTED, UsageReport.REPORTED, UsageReport.PARTIAL),
            chart.map { it.report },
        )
    }

    @Test fun missingRecordDoesNotInventCountersOrAZeroBill() {
        val missing = TokenUsageRecord("event", 5, "model", inputTokens = 9L, estimatedCostCny = 0.06)
        assertEquals(UsageReport.UNREPORTED, missing.reading().report)
        assertEquals(0L, missing.reading().totalTokens)
        assertEquals(UsagePrice.NoUsage, missing.reading().price)

        val zero = missing.copy(reported = true, inputTokens = 0, estimatedCostCny = 0.0)
        assertEquals(UsageReport.REPORTED, zero.reading().report)
        assertEquals(0L, zero.reading().totalTokens)
        assertEquals(UsagePrice.Unknown, zero.reading().price)
        assertEquals(UsagePrice.Unknown, zero.copy(inputTokens = 9).reading().price)
    }

    @Test fun unpricedBalanceOnlyAppliesToTheDeviceAndNeverRepricesAModel() {
        val device = DeepSeekUsageSnapshot(inputTokens = 8, requestCount = 2, unpricedTokens = 8)
        assertEquals(UsagePrice.Unpriced, device.reading(deviceTotal = true).price)
        assertEquals(UsagePrice.Unknown, device.reading(deviceTotal = false).price)
        val mixed = device.copy(estimatedCostCny = 0.101, unpricedTokens = 5)
        assertEquals(UsagePrice.Amount("¥0.1010", subtotal = true), mixed.reading(deviceTotal = true).price)
        val complete = mixed.copy(unpricedTokens = 0)
        assertEquals(UsagePrice.Amount("¥0.1010", subtotal = false), complete.reading(deviceTotal = true).price)
        assertEquals(UsagePrice.Amount("¥0.1010", subtotal = true), complete.reading(deviceTotal = false).price)
        val partial = complete.copy(unreportedRequestCount = 1)
        assertEquals(UsageReport.PARTIAL, partial.reading(deviceTotal = true).report)
        assertEquals(UsagePrice.Amount("¥0.1010", subtotal = true), partial.reading(deviceTotal = true).price)
    }

    @Test fun samplingRetainsSixDecimalsWithoutImplyingFreeOrUnreportedCosts() {
        assertEquals("< ¥0.000001", positiveEstimateText(0.0000003, sample = true))
        assertEquals("¥0.000001", positiveEstimateText(0.000001, sample = true))
        assertEquals("¥0.123456", positiveEstimateText(0.123456, sample = true))
        assertEquals(null, positiveEstimateText(0.0, sample = true))
        assertEquals(null, positiveEstimateText(null, sample = true))
    }

    @Test fun tinyPositiveEstimatesCannotRoundToFreeOrBecomeTheWholeBill() {
        val record = TokenUsageRecord("r", 2, "m", reported = true, inputTokens = 1, estimatedCostCny = 0.0000003)
        assertEquals(UsagePrice.Amount("< ¥0.0001", subtotal = false), record.reading().price)
        assertEquals(
            UsagePrice.Amount("¥0.0001", subtotal = false),
            record.copy(estimatedCostCny = 0.0001).reading().price,
        )
        val day = TokenUsageDailyBucket(
            epochDay = 1,
            work = TokenUsageAggregate(inputTokens = 1, requestCount = 1, estimatedCostCny = 0.0000003),
            other = TokenUsageAggregate(inputTokens = 5, requestCount = 1),
        ).combinedTokens()
        assertEquals(6L, day.totalTokens)
        assertEquals(UsagePrice.Amount("< ¥0.0001", subtotal = true), day.price)
        assertEquals(UsagePrice.Unknown, record.copy(estimatedCostCny = Double.NaN).reading().price)
        assertEquals(UsagePrice.Unknown, record.copy(estimatedCostCny = -1.0).reading().price)
    }

    @Test fun dailyProjectionIncludesLegacyAndUnassignedRecordsButNotCacheOrReasoningTwice() {
        val day = TokenUsageDailyBucket(
            epochDay = 15,
            chat = TokenUsageAggregate(inputTokens = 10, cacheHitTokens = 7, outputTokens = 3),
            work = TokenUsageAggregate(inputTokens = 20, outputTokens = 8, reasoningTokens = 4),
            other = TokenUsageAggregate(inputTokens = 5, outputTokens = 2),
        )
        val chart = dailyWindow(listOf(day, day.copy(epochDay = 19)), 14L..16L)
        assertEquals(listOf(14L, 15L, 16L), chart.map { it.first })
        assertEquals(listOf(0L, 48L, 0L), chart.map { it.second.totalTokens })
        assertEquals(35L, chart[1].second.inputTokens)
        assertEquals(13L, chart[1].second.outputTokens)
        assertEquals(day.combinedTokens(), chart[1].second)
    }

    @Test fun chartUsesTheLedgerOverflowPolicyAtBothLevels() {
        val day = TokenUsageDailyBucket(
            epochDay = 1,
            chat = TokenUsageAggregate(inputTokens = Long.MAX_VALUE),
            other = TokenUsageAggregate(inputTokens = 1, outputTokens = 20),
        )
        assertEquals(Long.MAX_VALUE, day.combinedTokens().inputTokens)
        assertEquals(Long.MAX_VALUE, day.combinedTokens().totalTokens)
    }

    @Test fun sameIdInTwoArchivesKeepsBothDestinationsAndSortsBeforeTruncation() {
        val oldest = TokenUsageGroupSummary("same", "旧记录", LocalUsageMode.CHAT, TokenUsageAggregate(), 1)
        val recent = oldest.copy(mode = LocalUsageMode.WORK, title = "近期任务", lastUsedAt = 60L)
        val snapshot = TokenUsageAnalyticsSnapshot(
            sessions = listOf(oldest) + (2L..14L).map { oldest.copy(key = it.toString(), lastUsedAt = it) },
            tasks = listOf(recent),
        )
        val merged = snapshot.historyGroups()
        assertEquals(15, merged.size)
        assertEquals(listOf(TokenUsageGroupKind.TASK, TokenUsageGroupKind.SESSION),
            merged.filter { it.summary.key == "same" }.map { it.kind })
        assertEquals(recent, merged.first().summary)
        assertEquals(oldest, merged.last().summary)
        assertEquals(4L, merged.take(12).last().summary.lastUsedAt)
    }
}
