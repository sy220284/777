package com.labteto.dshmobile.ui.screens.settings

import android.Manifest
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.MainActivity
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.audit.captureUiAudit
import com.labteto.dshmobile.ui.shenyan.SY_COMPOSER_FIELD_TAG
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain

/** Drive the production Hilt owner, real navigation stack, saved query and controls. */
class SettingsSearchJourneyTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private val permission = object : ExternalResource() {
        override fun before() {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.uiAutomation.grantRuntimePermission(
                instrumentation.targetContext.packageName, Manifest.permission.POST_NOTIFICATIONS,
            )
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(permission).around(compose)

    private var closes = 0
    private var updateChecks = 0

    private fun openSearch() {
        val skip = compose.activity.getString(R.string.shenyan_onboarding_skip)
        fun atComposer() = compose.onAllNodesWithTag(SY_COMPOSER_FIELD_TAG, useUnmergedTree = true)
            .fetchSemanticsNodes().isNotEmpty()
        compose.waitUntil(30_000) {
            compose.onAllNodesWithText(skip).fetchSemanticsNodes().isNotEmpty() || atComposer()
        }
        if (compose.onAllNodesWithText(skip).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithText(skip).performClick()
        }
        compose.waitUntil(30_000) { atComposer() }
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                DshTheme {
                    SettingsScreen(
                        onClose = { closes++ },
                        onCheckUpdate = { updateChecks++ },
                        handleRootSystemBack = false,
                    )
                }
            }
        }
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.settings_search_title))
            .assertIsDisplayed().performClick()
        compose.onNodeWithTag("settings-search-input").assertIsDisplayed()
    }

    private fun openResult(query: String, title: Int) {
        val input = compose.onNodeWithTag("settings-search-input")
        input.performClick()
        input.performTextReplacement(query)
        input.performImeAction()
        // The entered query can be identical to a result. Only click a row in the results list.
        compose.onNode(hasAnyAncestor(hasTestTag("settings-search-results")) and hasText(compose.activity.getString(title)))
            .assertIsDisplayed().performClick()
        compose.waitForIdle()
    }

    private fun assertControl(title: Int) {
        val control = compose.onNodeWithTag("settings-search-target")
        compose.waitUntil(10_000) { control.isDisplayed() }
        control.assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(title)).assertIsDisplayed()
    }

    private fun backToQuery(query: String) {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("settings-search-input").assertIsDisplayed().assertTextContains(query)
        compose.runOnIdle {
            assertEquals(0, closes)
            assertEquals(0, updateChecks)
        }
    }

    @Test fun motionResultExpandsItsRealControlAndSystemBackKeepsTheQuery() {
        openSearch()
        openResult("动效", R.string.settings_advanced_motion)
        assertControl(R.string.settings_advanced_motion)
        compose.onNodeWithText(compose.activity.getString(R.string.settings_advanced_motion_tempo)).assertExists()
        captureUiAudit(
            compose, "warm-settings-motion", visibleTarget = compose.onNodeWithTag("settings-search-target"),
        )
        backToQuery("动效")
        captureUiAudit(
            compose, "warm-settings-return", visibleTarget = compose.onNodeWithTag("settings-search-input"),
        )
        for ((query, title) in listOf(
            "字重" to R.string.settings_text_weight,
            "长期规则" to R.string.advanced_user_rules,
            "手动审批" to R.string.settings_approval_mode_title,
            "通知读取" to R.string.advanced_notification_access,
        )) {
            openResult(query, title)
            assertControl(title)
            backToQuery(query)
        }
    }

    @Test fun updateAndSearchUsageOpenTheirActualTargetsWithoutInvokingActions() {
        openSearch()
        for ((query, title) in listOf(
            "检查更新" to R.string.settings_update_check,
            "网络诊断" to R.string.settings_network_diagnostic,
            "诊断报告" to R.string.settings_export_diagnostics,
        )) {
            openResult(query, title)
            assertControl(title)
            backToQuery(query)
        }
        for (query in listOf("备份", "导出")) {
            openResult(query, R.string.settings_local_session_storage)
            compose.onNodeWithText(compose.activity.getString(R.string.settings_local_session_storage_export))
                .performScrollTo().assertIsDisplayed()
            backToQuery(query)
        }
        openResult("搜索消耗", R.string.usage_search_tab)
        compose.onNodeWithTag("usage-search-total").assertIsDisplayed()
        captureUiAudit(
            compose, "warm-settings-search-usage", visibleTarget = compose.onNodeWithTag("usage-search-total"),
        )
        compose.onNodeWithText(compose.activity.getString(R.string.usage_tokens_tab)).performClick()
        compose.onNodeWithTag("usage-search-total").assertDoesNotExist()
        backToQuery("搜索消耗")
        // A previous page instance may have saved the other segment.
        openResult("搜索消耗", R.string.usage_search_tab)
        compose.onNodeWithTag("usage-search-total").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.usage_search_daily)).performScrollTo().assertIsDisplayed()
        backToQuery("搜索消耗")
        openResult("搜索消耗", R.string.usage_search_tab)
        compose.onNodeWithTag("usage-search-total").assertIsDisplayed()
        backToQuery("搜索消耗")
    }
}
