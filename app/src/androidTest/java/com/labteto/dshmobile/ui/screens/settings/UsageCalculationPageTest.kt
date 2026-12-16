package com.labteto.dshmobile.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.web.LocalSearchUsageSnapshot
import com.labteto.dshmobile.local.web.LocalSearchUsageDay
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.TokenUsageDailyBucket
import com.labteto.dshmobile.local.TokenUsageGroupKind
import com.labteto.dshmobile.local.TokenUsageGroupSummary
import com.labteto.dshmobile.local.TokenUsageAggregate
import com.labteto.dshmobile.local.TokenUsageAnalyticsSnapshot
import com.labteto.dshmobile.local.TokenUsageRecord
import com.labteto.dshmobile.local.TokenUsageAnalyticsStore
import com.labteto.dshmobile.local.TokenUsageAccumulator
import com.labteto.dshmobile.local.model.asDeepSeekUsageSnapshot
import com.labteto.dshmobile.local.usage.LegacyUsageCounters
import com.labteto.dshmobile.local.usage.TokenUsageDatabase
import com.labteto.dshmobile.local.model.LocalConversationSampleResult
import com.labteto.dshmobile.ui.screens.local.LocalSessionSampleUsage
import com.labteto.dshmobile.ui.screens.local.LocalTurnUsageButton
import com.labteto.dshmobile.ui.audit.captureUiAudit
import com.labteto.dshmobile.uicontract.UiUsageHistoryPage
import com.labteto.dshmobile.local.model.AnthropicMessagesClient
import com.labteto.dshmobile.local.model.DeepSeekPricingRepository
import com.labteto.dshmobile.local.model.DeepSeekUsageTracker
import com.labteto.dshmobile.local.model.LocalCanonicalContent
import com.labteto.dshmobile.local.model.LocalCanonicalMessage
import com.labteto.dshmobile.local.model.LocalCanonicalRole
import com.labteto.dshmobile.local.model.LocalModelAuthKind
import com.labteto.dshmobile.local.model.LocalModelProtocol
import com.labteto.dshmobile.local.model.LocalModelRouteIdentity
import com.labteto.dshmobile.local.model.LocalModelRuntimeCapabilities
import com.labteto.dshmobile.local.model.LocalResolvedModelRoute
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import com.labteto.dshmobile.local.model.DeepSeekUsageSnapshot
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class UsageCalculationPageTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun searchTabShowsOnlyRecordedRequestsAndCostsWithoutInventingTokens() {
        val day = java.time.LocalDate.now().toEpochDay()
        val search = LocalSearchUsageSnapshot(
            bingSearch = 2,
            deepSeekSearch = 3,
            deepSeekFetch = 1,
            days = listOf(LocalSearchUsageDay(day, bingSearch = 2, deepSeekSearch = 3, deepSeekFetch = 1)),
        )
        compose.setContent {
            DshTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    UsageCalculationPage(
                        usage = DeepSeekUsageSnapshot(),
                        onOpenPricing = {},
                        searchUsage = search,
                    )
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.usage_search_tab)).performClick()
        compose.onNodeWithText(context.getString(R.string.usage_device_total)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.usage_model_filter_label)).assertDoesNotExist()
        compose.onNodeWithTag("usage-search-total").assertExists()
        compose.onNodeWithTag("usage-search-today").assertExists()
        compose.onNodeWithTag("usage-search-fee").assertExists()
        compose.onNodeWithText("¥0.0200").assertExists()
        compose.onNodeWithText(context.getString(R.string.usage_search_independent)).assertExists()
        compose.onNodeWithTag("usage-search-chart").assertExists()
    }

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun show(usage: DeepSeekUsageSnapshot, onOpenPricing: () -> Unit = {}) {
        compose.setContent {
            DshTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    UsageCalculationPage(usage, onOpenPricing)
                }
            }
        }
    }

    @Test
    fun historyIsOneListWithDistinctSourceDestinationsAndNoModePicker() {
        val today = java.time.LocalDate.now().toEpochDay()
        val archived = TokenUsageGroupSummary(
            "same-key", "归档资料", LocalUsageMode.CHAT, TokenUsageAggregate(inputTokens = 23), 1L,
        )
        val task = archived.copy(mode = LocalUsageMode.WORK, title = "整理记录", lastUsedAt = 5L)
        val calls = mutableListOf<Pair<TokenUsageGroupKind, String>>()
        val snapshot = TokenUsageAnalyticsSnapshot(
            sessions = listOf(archived), tasks = listOf(task),
            days = listOf(TokenUsageDailyBucket(today, archived.aggregate, task.aggregate,
                TokenUsageAggregate(outputTokens = 2))),
        )
        compose.setContent {
            DshTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    UsageCalculationPage(
                        usage = DeepSeekUsageSnapshot(inputTokens = 46, outputTokens = 2), onOpenPricing = {},
                        analytics = snapshot, onOpenGroup = { kind, key, _ -> calls += kind to key },
                    )
                }
            }
        }
        compose.onNodeWithText("聊天模式").assertDoesNotExist()
        compose.onNodeWithText("工作模式").assertDoesNotExist()
        compose.onAllNodesWithText("48").assertCountEquals(2)
        compose.onNodeWithText(task.title).performScrollTo().performClick()
        compose.onNodeWithText(archived.title).performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf(TokenUsageGroupKind.TASK to task.key, TokenUsageGroupKind.SESSION to archived.key), calls)
        }
    }

    @Test
    fun modelSwitcherUpdatesHeroAndKeepsModelsSeparated() {
        val analytics = TokenUsageAnalyticsSnapshot(
            byModel = mapOf(
                "MiniMax-M3" to TokenUsageAnalyticsSnapshot(
                    tracked = TokenUsageAggregate(inputTokens = 400, outputTokens = 50),
                ),
                "deepseek-chat" to TokenUsageAnalyticsSnapshot(
                    tracked = TokenUsageAggregate(inputTokens = 40, outputTokens = 10),
                ),
            ),
        )
        compose.setContent {
            DshTheme {
                var selected by remember { mutableStateOf<String?>(null) }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    UsageCalculationPage(
                        usage = DeepSeekUsageSnapshot(inputTokens = 440, outputTokens = 60),
                        onOpenPricing = {},
                        analytics = analytics,
                        configuredModels = listOf("MiniMax-M3", "deepseek-chat", "never-used"),
                        selectedModel = selected,
                        onSelectModel = { selected = it },
                    )
                }
            }
        }
        compose.onNodeWithText("全部模型 ▾").performClick()
        compose.onNodeWithTag("menu-item:MiniMax-M3").performClick()
        compose.onNodeWithText("450").assertExists()
        compose.onNodeWithText("MiniMax-M3 ▾").performClick()
        compose.onNodeWithTag("menu-item:deepseek-chat").performClick()
        compose.onNodeWithText("50").assertExists()
        compose.onNodeWithText("deepseek-chat ▾").performClick()
        compose.onNodeWithTag("menu-item:MiniMax-M3").performClick()
        compose.onNodeWithText("450").assertExists()
        compose.onNodeWithText("MiniMax-M3 ▾").performClick()
        compose.onNodeWithText("never-used").performClick()
        compose.onNodeWithText("never-used ▾").assertExists()
        compose.onNodeWithText("450").assertDoesNotExist()
        compose.onAllNodesWithText("0").onFirst().assertExists()
    }

    @Test
    fun requestDetailShowsCacheWriteAndReasoningWithoutInflatingTotals() {
        val record = TokenUsageRecord(
            requestId = "cache-write-detail",
            timestamp = System.currentTimeMillis(),
            model = "MiniMax-M3",
            inputTokens = 10L,
            cacheHitTokens = 2L,
            cacheMissTokens = 8L,
            cacheWriteTokens = 3L,
            outputTokens = 7L,
            reasoningTokens = 4L,
            reported = true,
        )
        compose.setContent {
            DshTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    UsageRequestDetailPage(record)
                }
            }
        }

        compose.onNodeWithText(context.getString(R.string.usage_calculation_cache_write)).assertExists()
        compose.onNodeWithText("3").assertExists()
        compose.onNodeWithText("17").assertExists()
        compose.onNodeWithText(context.getString(R.string.usage_calculation_reasoning_note, "4")).assertExists()
    }

    @Test
    fun providerStreamPersistsSixCountersAndRendersFromRealLedger() = runBlocking {
        val requestId = "usage-e2e-${UUID.randomUUID()}"
        val events = listOf(
            """{"type":"message_start","message":{"id":"$requestId","usage":{"input_tokens":5,"cache_read_input_tokens":2,"cache_creation_input_tokens":3,"output_tokens":0,"output_tokens_details":{"thinking_tokens":1}}}}""",
            """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"完成"}}""",
            """{"type":"content_block_stop","index":0}""",
            """{"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":7,"output_tokens_details":{"thinking_tokens":4}}}""",
            """{"type":"message_stop"}""",
        )
        val payload = events.joinToString(separator = "\n\n", postfix = "\n\n") { "data: $it" }
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "text/event-stream")
                .body(payload.toResponseBody("text/event-stream".toMediaType()))
                .build()
        }.build()
        val json = Json { ignoreUnknownKeys = true }
        val route = LocalResolvedModelRoute(
            profileId = "usage-test-minimax",
            provider = "MiniMax",
            model = "MiniMax-M3",
            baseUrl = "https://api.minimaxi.com/anthropic/v1",
            authKind = LocalModelAuthKind.API_KEY,
            protocol = LocalModelProtocol.ANTHROPIC_MESSAGES,
            bearerToken = "local-test-only",
            capabilities = LocalModelRuntimeCapabilities(),
        )
        val reply = AnthropicMessagesClient(http, json).complete(
            route = route,
            messages = listOf(
                LocalCanonicalMessage(
                    LocalCanonicalRole.USER,
                    listOf(LocalCanonicalContent.Text("核算 Token")),
                ),
            ),
            tools = emptyList(),
            temperature = null,
            streaming = true,
        )
        assertEquals(requestId, reply.requestId)
        val store = TokenUsageAnalyticsStore(context, json)
        val tracker = DeepSeekUsageTracker(
            context,
            DeepSeekPricingRepository(context, http, com.labteto.dshmobile.local.security.LocalManagedExecutionPolicy(context)),
            store,
        )
        tracker.reconcileLegacyUsage()
        val before = store.snapshot().tracked
        tracker.record(
            model = "deepseek-chat", // UI changed while the MiniMax request was in flight.
            usage = reply.usage,
            requestId = reply.requestId,
            route = LocalModelRouteIdentity(
                profileId = route.profileId,
                provider = route.provider,
                model = route.model,
                baseUrl = route.baseUrl,
            ),
        )
        val record = store.recordById(requestId)
        assertNotNull(record)
        val saved = requireNotNull(record)
        assertEquals("MiniMax-M3", saved.model)
        assertEquals(10L, saved.inputTokens)
        assertEquals(2L, saved.cacheHitTokens)
        assertEquals(8L, saved.cacheMissTokens)
        assertEquals(3L, saved.cacheWriteTokens)
        assertEquals(7L, saved.outputTokens)
        assertEquals(4L, saved.reasoningTokens)
        assertEquals(17L, saved.totalTokens)
        val after = store.snapshot()
        assertEquals(before.totalTokens + 17L, after.tracked.totalTokens)
        assertEquals(before.cacheWriteTokens + 3L, after.tracked.cacheWriteTokens)
        assertEquals(before.reasoningTokens + 4L, after.tracked.reasoningTokens)
        assertTrue(after.byModel.getValue("MiniMax-M3").tracked.totalTokens >= 17L)
        compose.setContent {
            DshTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    UsageRequestDetailPage(saved)
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.usage_calculation_cache_write)).assertExists()
        compose.onNodeWithText("3").assertExists()
        compose.onNodeWithText("17").assertExists()
        compose.onNodeWithText(context.getString(R.string.usage_calculation_reasoning_note, "4")).assertExists()
        Unit
    }

    @Test
    fun ledgerRoundTripPreservesMissingZeroAndKnownSubtotalAcrossModelFilters() {
        val now = System.currentTimeMillis()
        val records = listOf(
            TokenUsageRecord("missing", now, "model-A"),
            TokenUsageRecord("zero", now, "model-B", reported = true),
            TokenUsageRecord("unpriced", now, "model-C", reported = true, inputTokens = 7),
            TokenUsageRecord("tiny", now, "model-D", reported = true, outputTokens = 1, estimatedCostCny = 0.0000003),
        )
        val name = "usage-presentation-${UUID.randomUUID()}.db"
        val (usage, analytics) = try {
            TokenUsageDatabase(context, Json, name).use { db ->
                db.adoptLegacyUsageOnce(LegacyUsageCounters())
                for (record in records) {
                    val unpriced = if (record.requestId == "unpriced") record.totalTokens else 0L
                    assertTrue(db.append(record, unpriced).inserted)
                }
            }
            TokenUsageDatabase(context, Json, name).use { db ->
                val accumulator = TokenUsageAccumulator(java.time.ZoneId.systemDefault())
                db.retainedRecords().forEach(accumulator::add)
                db.legacyUsageProjection().asDeepSeekUsageSnapshot() to accumulator.snapshot()
            }
        } finally {
            context.deleteDatabase(name)
        }
        assertEquals(7L, usage.unpricedTokens)
        assertEquals(3L, analytics.tracked.requestCount)
        assertEquals(1L, analytics.tracked.unreportedRequestCount)
        assertEquals(8L, analytics.days.single().combinedTokens().totalTokens)
        compose.setContent {
            DshTheme {
                var selected by remember { mutableStateOf<String?>(null) }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    UsageCalculationPage(
                        usage, onOpenPricing = {}, analytics = analytics,
                        selectedModel = selected, onSelectModel = { selected = it },
                    )
                }
            }
        }
        fun select(from: String, to: String) {
            compose.onNodeWithText("$from ▾").performClick()
            compose.onNodeWithTag("menu-item:$to").performClick()
            compose.onNodeWithText("$to ▾").assertExists()
        }
        val total = compose.onNodeWithTag("usage-hero-total")
        val summary = compose.onNodeWithTag("usage-hero-breakdown")
        val all = context.getString(R.string.usage_model_all)
        total.assertTextEquals("已上报 8")
        summary.assertTextContains("已知小计 < ¥0.0001", substring = true)
        compose.onNodeWithText("¥0.0000", substring = true).assertDoesNotExist()
        captureUiAudit(
            compose, "warm-usage-subtotal", visibleTarget = compose.onNodeWithTag("usage-hero-breakdown"),
        )
        select(all, "model-A")
        total.assertTextEquals("未上报")
        summary.assertTextEquals(context.getString(R.string.usage_report_missing_note))
        select("model-A", "model-B")
        total.assertTextEquals("0")
        summary.assertTextContains("计价未知", substring = true)
        select("model-B", "model-C")
        total.assertTextEquals("7")
        summary.assertTextContains("计价未知", substring = true)
        compose.onNodeWithText(context.getString(R.string.local_usage_unpriced, "7")).assertDoesNotExist()
        captureUiAudit(
            compose, "warm-usage-model-unknown", visibleTarget = compose.onNodeWithTag("usage-hero-breakdown"),
        )
        select("model-C", "model-D")
        total.assertTextEquals("1")
        summary.assertTextContains("估算费用 < ¥0.0001", substring = true)
        select("model-D", all)
        total.assertTextEquals("已上报 8")
        summary.assertTextContains("已知小计 < ¥0.0001", substring = true)
    }

    @Test
    fun logAndRequestDetailsDoNotInventMeasuredTokensOrZeroCost() {
        val missing = TokenUsageRecord("missing", 1, "model-A")
        val zero = missing.copy(requestId = "zero", reported = true)
        val tiny = zero.copy(requestId = "tiny", inputTokens = 3, estimatedCostCny = 0.0000003)
        val records = listOf(missing, zero, tiny)
        val filters = mutableListOf<String?>()
        var selected by mutableStateOf<TokenUsageRecord?>(null)
        compose.setContent {
            DshTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    if (selected == null) {
                        UsageLogPage(
                            selectedModel = "model-A",
                            loadPage = { model, _ ->
                                filters += model
                                UiUsageHistoryPage(records, null, records.size)
                            },
                            onOpenRequest = { id -> selected = records.single { it.requestId == id } },
                        )
                    } else UsageRequestDetailPage(selected)
                }
            }
        }
        compose.onNodeWithText("当前模型：model-A").assertExists()
        compose.onNodeWithText("估算费用 < ¥0.0001").assertExists()
        compose.onAllNodesWithText("↓0  ↑0").assertCountEquals(1)
        compose.runOnIdle { assertEquals(listOf("model-A"), filters) }
        captureUiAudit(
            compose, "warm-usage-requests", visibleTarget = compose.onNodeWithText("当前模型：model-A"),
        )
        compose.onNodeWithText("未上报").performClick()
        compose.onNodeWithTag("usage-hero-total").assertTextEquals("未上报")
        compose.onNodeWithText(context.getString(R.string.usage_exact_badge)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.usage_calculation_input)).assertDoesNotExist()
        compose.onNodeWithText("¥", substring = true).assertDoesNotExist()
        captureUiAudit(
            compose, "warm-usage-report-missing", visibleTarget = compose.onNodeWithTag("usage-hero-breakdown"),
        )
        compose.runOnIdle { assertEquals(missing, selected); selected = zero }
        compose.onNodeWithText(context.getString(R.string.usage_exact_badge)).assertExists()
        compose.onNodeWithTag("usage-hero-total").assertTextEquals("0")
        compose.onNodeWithTag("usage-hero-breakdown").assertTextContains("计价未知", substring = true)
        compose.onNodeWithText("¥", substring = true).assertDoesNotExist()
        compose.runOnIdle { selected = tiny }
        compose.onNodeWithTag("usage-hero-breakdown").assertTextContains("估算费用 < ¥0.0001", substring = true)
    }

    @Test
    fun usageLogRetryKeepsTheOlderCursorAndReturningDoesNotDiscardLoadedRecords() {
        val latest = TokenUsageRecord("latest", 2, "model-A")
        val older = TokenUsageRecord("older", 1, "model-A")
        val requests = mutableListOf<String?>()
        var fail = true
        var showLog by mutableStateOf(true)
        compose.setContent {
            DshTheme {
                val viewport = remember { UsageLogViewport() }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    if (showLog) UsageLogPage(
                        selectedModel = "model-A",
                        viewport = viewport,
                        loadPage = { _, cursor ->
                            requests += cursor
                            if (cursor == null) UiUsageHistoryPage(listOf(latest), "older-page", 2)
                            else if (fail) error("Read failed")
                            else UiUsageHistoryPage(listOf(older), null, 2)
                        },
                        onOpenRequest = {},
                    )
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.usage_log_older)).performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.usage_log_load_failed)).assertExists()
        compose.runOnIdle { fail = false }
        compose.onNodeWithText(context.getString(R.string.common_retry)).performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf(null, "older-page", "older-page"), requests)
            showLog = false
        }
        compose.waitForIdle()
        compose.runOnIdle { showLog = true }
        compose.onAllNodesWithText("未上报").assertCountEquals(2)
        compose.runOnIdle { assertEquals(listOf(null, "older-page", "older-page"), requests) }
    }

    @Test
    fun conversationUsageAndSamplesRetainMissingAndTinyMeasurements() {
        var aggregate by mutableStateOf(TokenUsageAggregate(unreportedRequestCount = 1))
        var sample by mutableStateOf(
            LocalConversationSampleResult("session", "model", "content", "id", 1, 0, true, 0.0000003),
        )
        var opens = 0
        compose.setContent {
            DshTheme {
                Column {
                    LocalTurnUsageButton(aggregate) { opens++ }
                    LocalSessionSampleUsage(sample)
                }
            }
        }
        compose.onNodeWithText("本轮用量 · 未上报").performClick()
        compose.onNodeWithText("估算费用 < ¥0.000001", substring = true).assertExists()
        compose.onNodeWithText("¥0.000000", substring = true).assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, opens)
            aggregate = TokenUsageAggregate(requestCount = 1)
            sample = sample.copy(usageReported = false)
        }
        compose.onNodeWithText(context.getString(R.string.local_chat_turn_usage_known, 0L)).assertExists()
        compose.onNodeWithText(context.getString(R.string.local_session_sample_usage_unreported)).assertExists()
        compose.onNodeWithText("¥", substring = true).assertDoesNotExist()
    }

    @Test
    fun compactMetricsRemainReadableWithoutNestedMaterialTiles() {
        show(DeepSeekUsageSnapshot(inputTokens = 200, outputTokens = 25))
        compose.onAllNodesWithTag("usagePrimaryMetric").assertCountEquals(2)
        compose.onNodeWithText("225").assertExists()
    }

    @Test
    fun recordedUsageShowsMeasuredHitRateAndOpensPricing() {
        var pricingOpens = 0
        show(
            DeepSeekUsageSnapshot(
                inputTokens = 100,
                cacheHitTokens = 75,
                cacheMissTokens = 25,
                outputTokens = 25,
                reasoningTokens = 10,
                requestCount = 2,
                unreportedRequestCount = 1,
                estimatedCostCny = 0.1234,
                unpricedTokens = 3,
                updatedAt = 1_700_000_000_000L,
            ),
            onOpenPricing = { pricingOpens++ },
        )

        compose.onNodeWithText("¥0.1234", substring = true).assertExists()
        compose.onNodeWithText("75.0%").assertExists()
        compose.onNodeWithText(context.getString(R.string.usage_calculation_partial)).assertExists()
        compose.onNodeWithText(context.getString(R.string.usage_calculation_view_prices))
            .performScrollTo()
            .performClick()
        assertEquals(1, pricingOpens)
    }

    @Test
    fun freshInstallationShowsNoMeasuredHitRateOrWarning() {
        show(DeepSeekUsageSnapshot())

        compose.onNodeWithText(context.getString(R.string.usage_calculation_no_data)).assertExists()
        compose.onNodeWithText("0.0%").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.usage_calculation_partial)).assertDoesNotExist()
    }
}
