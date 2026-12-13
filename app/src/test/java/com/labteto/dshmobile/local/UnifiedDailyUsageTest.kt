package com.labteto.dshmobile.local

import org.junit.Assert.assertEquals
import org.junit.Test

class UnifiedDailyUsageTest {
    @Test fun diagnosticTotalsIncludeEachHistoricalLedgerExactlyOnce() {
        val summary = TokenUsageDailyBucket(
            epochDay = 2,
            chat = TokenUsageAggregate(inputTokens = 3, outputTokens = 8, requestCount = 1),
            work = TokenUsageAggregate(inputTokens = 4, outputTokens = 1, requestCount = 2),
            other = TokenUsageAggregate(inputTokens = 5, unreportedRequestCount = 4),
        ).combined()
        assertEquals(21L, summary.totalTokens)
        assertEquals(3L, summary.requestCount)
        assertEquals(4L, summary.unreportedRequestCount)
    }
}
