package com.labteto.dshmobile.ui.screens.tools

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.ui.audit.captureUiAudit
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.theme.ThemePreference
import com.labteto.dshmobile.uicontract.UiToolCapabilitySnapshot
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Small dual-API evidence suite. The full marketplace authorization suite stays separate. */
class TrailCapabilitiesPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun paidPreferenceReviewCancelsWithoutEnablingAndConfirmsOnlyOnce() {
        val review = mutableStateOf(true)
        var enabled = 0
        compose.setContent {
            DshTheme {
                if (review.value) TrailCapabilityReviewDialog(
                    title = "启用可能计费的搜索？",
                    detail = "成功且有结果的请求按次计费",
                    confirmLabel = "确认启用",
                    danger = false,
                    onConfirm = { enabled++; review.value = false },
                    onDismiss = { review.value = false },
                )
            }
        }
        compose.onNodeWithText("成功且有结果的请求按次计费").assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle { assertEquals(0, enabled); review.value = true }
        compose.onNodeWithText("确认启用").performClick()
        compose.onNodeWithText("确认启用").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, enabled) }
    }

    @Test
    fun directoryReadFailureNeverOffersAStaleToolOrLooksLikeNoMatch() {
        val query = mutableStateOf("old")
        val handoffs = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                Column {
                    TrailToolDirectory(
                        query = query.value,
                        onQueryChange = { query.value = it },
                        inventoryRevision = 1L,
                        inventory = emptyList(),
                        discover = { term ->
                            when (term) {
                                "old" -> listOf(UiToolCapabilitySnapshot("old-tool", "read", "local", "review", emptyList()))
                                "error" -> error("Test directory read failed")
                                else -> emptyList()
                            }
                        },
                        onUseCapability = { handoffs += it },
                    )
                }
            }
        }
        fun exists(text: String) {
            compose.waitUntil(10_000) {
                compose.onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty()
            }
        }
        exists("old-tool")
        compose.runOnIdle { query.value = "error" }
        exists("读取工具目录失败")
        compose.onNodeWithText("old-tool").assertDoesNotExist()
        compose.onNodeWithTag("capability-inventory-state-directory-no-match").assertDoesNotExist()
        compose.runOnIdle { query.value = "no-result" }
        exists("清除查找条件")
        compose.onNodeWithTag("capability-inventory-state-directory-error").assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<String>(), handoffs) }
    }

    @Test
    fun inventoryDistinguishesFirstFailureLastEmptySnapshotAndUnmatchedQuery() {
        var retried = 0
        val phase = mutableIntStateOf(0)
        compose.setContent {
            DshTheme(preference = ThemePreference.MATTE_BLACK, textScale = 1.3f) {
                Box(Modifier.width(320.dp)) {
                    PluginInventoryBrowser(
                        localIds = emptyList(),
                        loading = phase.intValue == 0,
                        inventoryRefreshing = phase.intValue == 0,
                        hasInventorySnapshot = phase.intValue >= 2,
                        error = "读取失败".takeIf { phase.intValue in 1..2 },
                        onRetry = { retried++ },
                        onBack = {}, onManageConnections = {}, onReturnToChat = {},
                    )
                }
            }
        }
        val list = compose.onNodeWithTag("capability-inventory-list")
        fun shows(state: String) {
            list.performScrollToNode(hasTestTag("capability-inventory-state-$state"))
            compose.onNodeWithTag("capability-inventory-state-$state").assertIsDisplayed()
        }
        shows("loading")
        compose.runOnIdle { phase.intValue = 1 }
        shows("unavailable")
        compose.onNodeWithText("重试").performClick()
        compose.runOnIdle { assertEquals(1, retried); phase.intValue = 2 }
        shows("stale")
        compose.onNodeWithTag("capability-inventory-state-empty").assertDoesNotExist()
        compose.runOnIdle { phase.intValue = 3 }
        shows("empty")
        captureUiAudit(compose, "trail-capabilities-empty-MATTE_BLACK-1.3-320",
            visibleTarget = compose.onNodeWithTag("capability-inventory-state-empty"))
        list.performScrollToNode(hasTestTag("plugin-inventory-search"))
        compose.onNodeWithTag("plugin-inventory-search").performTextInput("nothing-123")
        shows("no-match")
        compose.onNodeWithTag("capability-inventory-state-unavailable").assertDoesNotExist()
    }

    @Test
    fun failedRefreshKeepsRealRowsAndRetryPublishesTheRecoveredInventory() {
        val phase = mutableIntStateOf(0)
        var retried = 0
        compose.setContent {
            DshTheme(preference = ThemePreference.MATTE_BLACK, textScale = 1.3f) {
                Box(Modifier.width(320.dp)) {
                    PluginInventoryBrowser(
                        localIds = listOf(if (phase.intValue < 2) "android-runtime" else "android-device"),
                        hasInventorySnapshot = true,
                        error = "读取失败".takeIf { phase.intValue == 1 },
                        onRetry = { retried++; phase.intValue = 2 },
                        onBack = {}, onManageConnections = {}, onReturnToChat = {},
                    )
                }
            }
        }
        val list = compose.onNodeWithTag("capability-inventory-list")
        val before = "plugin-inventory-card-local:android-runtime"
        val after = "plugin-inventory-card-local:android-device"
        val stale = "capability-inventory-state-stale"
        list.performScrollToNode(hasTestTag(before))
        compose.onNodeWithTag(before).assertIsDisplayed()
        compose.runOnIdle { phase.intValue = 1 }
        list.performScrollToNode(hasTestTag(before))
        compose.onNodeWithTag(before).assertIsDisplayed()
        list.performScrollToNode(hasTestTag(stale))
        compose.onNodeWithTag(stale).assertIsDisplayed()
        captureUiAudit(compose, "trail-capabilities-stale-MATTE_BLACK-1.3-320",
            visibleTarget = compose.onNodeWithTag(stale))
        compose.onNodeWithText("重试").performClick()
        list.performScrollToNode(hasTestTag(after))
        compose.onNodeWithTag(after).assertIsDisplayed()
        compose.onNodeWithTag(before).assertDoesNotExist()
        compose.onNodeWithTag(stale).assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, retried) }
    }
}
