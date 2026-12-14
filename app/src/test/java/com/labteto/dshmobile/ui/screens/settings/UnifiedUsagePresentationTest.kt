package com.labteto.dshmobile.ui.screens.settings

import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.TokenUsageAggregate
import com.labteto.dshmobile.local.TokenUsageAnalyticsSnapshot
import com.labteto.dshmobile.local.TokenUsageDailyBucket
import com.labteto.dshmobile.local.TokenUsageGroupKind
import com.labteto.dshmobile.local.TokenUsageGroupSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class UnifiedUsagePresentationTest {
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
