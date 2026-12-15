package com.labteto.dshmobile.ui.screens.tools

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.ui.audit.captureUiAudit
import com.labteto.dshmobile.ui.screens.local.captureAttachedClick
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.theme.ThemePreference
import com.labteto.dshmobile.uicontract.UiToolCapabilitySnapshot
import com.labteto.dshmobile.uicontract.UiSkillSnapshot
import com.labteto.dshmobile.uicontract.UiSkillSourceIdentity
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

    @Test
    fun staleSkillDetailRejectsOldWritesAndSameSkillRetryAllowsOneFreshWrite() {
        val original = UiSkillSnapshot(
            "reviewed-skill", "原说明仍可阅读", true, "待核技能",
            rollbackAvailable = true,
            sourceIdentity = UiSkillSourceIdentity("example", "skills", "abc123", "skills/reviewed-skill"),
        )
        val error = mutableStateOf<String?>(null)
        val published = mutableStateOf(listOf(original))
        val writes = mutableListOf<String>()
        var retries = 0
        var verifiedBeforeUiRefresh = true
        compose.setContent {
            DshTheme {
                PluginInventoryBrowser(
                    localIds = emptyList(), skills = published.value, hasInventorySnapshot = true,
                    error = error.value, onRetry = { retries++; error.value = null },
                    onBack = {}, onManageConnections = {}, onReturnToChat = {},
                    onRemoveSkill = { writes += "remove:$it" },
                    onRollbackSkill = { writes += "rollback:$it" },
                    onSetSkillModelInvocable = { id, checked -> writes += "invoke:$id:$checked" },
                    verifyInstalledSkill = { verifiedBeforeUiRefresh },
                )
            }
        }
        val list = compose.onNodeWithTag("capability-inventory-list")
        val row = "plugin-inventory-card-skill:reviewed-skill"
        fun open() {
            list.performScrollToNode(hasTestTag(row))
            compose.onNodeWithTag(row).performClick()
        }
        open()
        val rollback = compose.onNodeWithTag("skill-rollback").performScrollTo()
        val previous = compose.captureAttachedClick(rollback)
        compose.runOnIdle { error.value = "读取失败" }
        rollback.performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("skill-remove").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("skill-model-invocable").performScrollTo().assertIsNotEnabled()
        compose.onNode(hasText("原说明仍可阅读") and hasAnyAncestor(isDialog()))
            .performScrollTo().assertIsDisplayed()
        compose.runOnIdle { previous(); assertEquals(emptyList<String>(), writes) }

        compose.onNode(hasText("重试") and hasAnyAncestor(hasTestTag("capability-inventory-state-detail-stale")))
            .performScrollTo().performClick()
        compose.runOnIdle { previous(); assertEquals(emptyList<String>(), writes); assertEquals(1, retries) }
        val now = compose.captureAttachedClick(rollback.performScrollTo())
        // Owner state flips before the frame is rendered; the still-enabled callback may not start a review.
        compose.runOnIdle { verifiedBeforeUiRefresh = false; now() }
        compose.onNodeWithTag("skill-rollback-confirm").assertDoesNotExist()
        compose.runOnIdle { verifiedBeforeUiRefresh = true }
        rollback.performClick()
        val confirm = compose.onNodeWithTag("skill-rollback-confirm")
        val confirmPrevious = compose.captureAttachedClick(confirm)
        compose.runOnIdle {
            published.value = listOf(original.copy(
                displayName = "同名安装位的新版本",
                sourceIdentity = original.sourceIdentity!!.copy(commit = "def456"),
            ))
        }
        confirm.assertIsNotEnabled()
        compose.runOnIdle { now(); confirmPrevious(); assertEquals(emptyList<String>(), writes) }
        compose.onNodeWithContentDescription("关闭面板").performClick()

        compose.runOnIdle { published.value = listOf(original) }
        open()
        compose.onNodeWithTag("skill-rollback").performScrollTo().performClick()
        confirm.performClick()
        compose.runOnIdle { assertEquals(listOf("rollback:reviewed-skill"), writes) }
    }
}
