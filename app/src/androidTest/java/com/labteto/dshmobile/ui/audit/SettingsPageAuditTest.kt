package com.labteto.dshmobile.ui.audit

import android.Manifest
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.MainActivity
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.screens.settings.SettingsDestination
import com.labteto.dshmobile.ui.screens.settings.SettingsScreen
import com.labteto.dshmobile.ui.shenyan.SY_COMPOSER_FIELD_TAG
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.theme.ThemePreference
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Render the real settings pages with real Hilt owners; no fake account or usage data. */
@RunWith(Parameterized::class)
class SettingsPageAuditTest(
    private val destination: SettingsDestination,
    private val theme: ThemePreference,
    private val fontScale: Float,
    private val width: Int,
) {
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

    @Test fun pageRendersWithItsBackActionAndKeepsNativeVisualEvidence() {
        val onboardingSkip = compose.activity.getString(R.string.shenyan_onboarding_skip)
        compose.waitUntil(30_000) {
            compose.onAllNodesWithText(onboardingSkip).fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithTag(SY_COMPOSER_FIELD_TAG, useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }
        if (compose.onAllNodesWithText(onboardingSkip).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithText(onboardingSkip).performClick()
        }
        compose.waitUntil(30_000) {
            compose.onAllNodesWithTag(SY_COMPOSER_FIELD_TAG, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    DshTheme(preference = theme) {
                        Box(Modifier.width(width.dp).fillMaxHeight().testTag("settings-audit-frame")) {
                            SettingsScreen(onClose = {}, initialDestination = destination)
                        }
                    }
                }
            }
        }
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.common_back))
            .assertExists()
        captureScrollableUiAudit(compose, "settings-${destination.name}-${theme.name}-$fontScale-$width", "settings-audit-frame")
        if (destination in setOf(SettingsDestination.USAGE, SettingsDestination.USAGE_LOG, SettingsDestination.USAGE_DETAIL)) {
            // Exercise the real page inside SyHierarchyPage, including the scrolled 320dp variants.
            val tabs = compose.onNodeWithTag("settings-usage-tabs", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            val body = compose.onNodeWithTag("settings-usage-viewport", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            assertTrue("Both tabs and content need a visible height", tabs.height > 0f && body.height > 0f)
            assertTrue("Usage content overlaps its fixed tabs: $tabs / $body", body.top >= tabs.bottom)
        }
        val modelUsageTitle = compose.activity.getString(R.string.settings_page_model_usage)
        val storageTitle = compose.activity.getString(R.string.settings_local_session_storage)
        if (destination == SettingsDestination.ADVANCED) {
            compose.onNodeWithText(storageTitle).assertDoesNotExist()
            compose.onNodeWithText(compose.activity.getString(R.string.settings_runtime_diagnostics)).assertExists()
        }
        if (destination == SettingsDestination.ROOT) {
            assertEquals(1, compose.onAllNodesWithText(storageTitle).fetchSemanticsNodes().size)
            // The home page has no duplicate full-width search row; top-bar search remains usable.
            val searchTitle = compose.activity.getString(R.string.settings_search_title)
            compose.onNodeWithText(searchTitle).assertDoesNotExist()
            compose.onNodeWithContentDescription(searchTitle).performClick()
            compose.onNodeWithTag("settings-search-input").assertExists()
            compose.onNodeWithContentDescription(compose.activity.getString(R.string.common_back)).performClick()
            compose.waitForIdle()
            // The entry belongs to settings home and must keep the existing usage navigation intact.
            compose.onNodeWithText(modelUsageTitle).assertExists()
            compose.onNodeWithText(modelUsageTitle).performScrollTo().performClick()
            compose.waitForIdle()
            compose.onNodeWithText(compose.activity.getString(R.string.settings_page_pricing)).assertExists()
            compose.onNodeWithText(compose.activity.getString(R.string.usage_calculation_title)).assertExists()
            compose.onNodeWithContentDescription(compose.activity.getString(R.string.common_back)).performClick()
            compose.waitForIdle()
            compose.onNodeWithText(modelUsageTitle).assertExists()
        }
        if (destination == SettingsDestination.MODELS) {
            // Model configuration is focused on model management and image processing.
            compose.onNodeWithText(modelUsageTitle).assertDoesNotExist()
        }
        if (destination == SettingsDestination.USAGE_LOG) {
            val retention = compose.activity.getString(R.string.usage_log_retention)
            compose.onNodeWithText(retention, useUnmergedTree = true).performScrollTo()
                .assertRenderedTextContrast(retention)
        }
        if (destination == SettingsDestination.MEMORY_SETTINGS) {
            val hint = compose.activity.getString(R.string.advanced_user_rules_hint)
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(hint, useUnmergedTree = true).performSemanticsAction(
                SemanticsActions.GetTextLayoutResult,
            ) { it(layouts) }
            val result = layouts.single()
            assertFalse("Both the stored and injected limits must remain visible", result.didOverflowHeight)
            assertEquals(hint.length, result.getLineEnd(result.lineCount - 1, visibleEnd = true))
            compose.onNodeWithText(compose.activity.getString(R.string.advanced_user_rules))
                .performScrollTo().performClick()
            // The same long hint must not take permanent space from the editor when the IME opens.
            compose.onNode(hasText(hint) and hasAnyAncestor(hasTestTag("bottomSheetScrollBody")),
                useUnmergedTree = true).performScrollTo().assertIsDisplayed()
            val editor = compose.onNodeWithTag("personalizationRulesInput")
            editor.performScrollTo().performClick().assertIsFocused()
            val save = compose.onNodeWithTag("personalizationRulesSave").assertIsDisplayed()
                .fetchSemanticsNode().boundsInRoot
            val field = editor.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("Save obscures the focused rules field: $field / $save", field.bottom <= save.top + 1f)
            // Never modify a rule or save a draft in the real-settings tour.
            compose.onNodeWithContentDescription("关闭面板").performClick()
            editor.assertDoesNotExist()
        }
        if (destination == SettingsDestination.PRICING) {
            val prices = compose.onAllNodes(SemanticsMatcher("complete numeric prices") { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any {
                    it.text.matches(Regex("[0-9]+(\\.[0-9]+)?"))
                } == true
            }, useUnmergedTree = true)
            assertTrue("The real price table must contain values", prices.fetchSemanticsNodes().isNotEmpty())
            // Text can fit its own layout while the right-hand column lies outside the viewport.
            val hiddenBehindPan = hasAnyAncestor(SemanticsMatcher("requires horizontal panning") {
                (it.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)?.maxValue() ?: 0f) > 0f
            })
            for (index in prices.fetchSemanticsNodes().indices) {
                assertFalse("A numeric price requires sideways scrolling",
                    hiddenBehindPan.matches(prices[index].fetchSemanticsNode()))
                val layouts = mutableListOf<TextLayoutResult>()
                prices[index].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                assertTrue(layouts.isNotEmpty())
                assertFalse("Prices must not be clipped", layouts.single().hasVisualOverflow)
                assertEquals("A decimal price must stay on one reading line", 1, layouts.single().lineCount)
            }
        }
    }

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}-{1}-{2}-{3}dp")
        fun cases(): List<Array<Any>> = SettingsDestination.entries.map {
            arrayOf<Any>(it, ThemePreference.LIGHT, 1f, 390)
        } + listOf(SettingsDestination.ROOT, SettingsDestination.APPEARANCE,
            SettingsDestination.PERMISSIONS, SettingsDestination.NOTIFICATIONS).flatMap { page ->
            listOf(ThemePreference.SYSTEM, ThemePreference.MATTE_BLACK).flatMap { theme ->
                listOf(1.3f, 2f).map { scale -> arrayOf<Any>(page, theme, scale, 320) }
            }
        } + SettingsDestination.entries.filterNot { it in setOf(
            SettingsDestination.ROOT, SettingsDestination.APPEARANCE,
            SettingsDestination.PERMISSIONS, SettingsDestination.NOTIFICATIONS,
        ) }.flatMap { page -> listOf(
            arrayOf<Any>(page, ThemePreference.SYSTEM, 2f, 320),
            arrayOf<Any>(page, ThemePreference.MATTE_BLACK, 1.3f, 320),
        ) }
    }
}
