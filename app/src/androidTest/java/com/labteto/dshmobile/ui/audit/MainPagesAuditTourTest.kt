package com.labteto.dshmobile.ui.audit

import android.Manifest
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.performScrollTo
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.MainActivity
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.shenyan.SY_COMPOSER_FIELD_TAG
import org.junit.After
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.printToString
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain

/** Traverse the production navigation and keep each actual page, without sending a model request. */
class MainPagesAuditTourTest {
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
    @After fun keepLastNativeScreenAndSemantics() {
        captureUiAudit(compose, "main-tour-last-screen")
        val directory = File(compose.activity.getExternalFilesDir(null), "ui-audit")
        val roots = compose.onAllNodes(isRoot(), useUnmergedTree = true)
        File(directory, "main-tour-last-semantics.txt").writeText(
            roots.fetchSemanticsNodes().indices.joinToString("\n") { roots[it].printToString() },
        )
    }

    private fun text(resource: Int) = compose.activity.getString(resource)
    private fun drawerClosed() = compose.onAllNodesWithTag("sy-global-glass-drawer", useUnmergedTree = true)
        .fetchSemanticsNodes().all { it.boundsInRoot.right <= 0f }

    private fun captureDestination(resource: Int, name: String) {
        val title = if (resource == R.string.chatlist_workspace_files) R.string.app_project_title else resource
        val heading = compose.onNode(hasText(text(title)) and isHeading(), useUnmergedTree = true)
        compose.waitUntil(10_000) { drawerClosed() && heading.isDisplayed() }
        captureUiAudit(compose, name, visibleTarget = heading)
        check(drawerClosed()) { "History still covers $name" }
        heading.assertIsDisplayed()
    }

    private fun historyVisible(): Boolean = compose.onAllNodesWithTag("trail-history-new", useUnmergedTree = true)
        .fetchSemanticsNodes().any { it.boundsInRoot.left >= 0f && it.boundsInRoot.right > 0f }

    private fun back() {
        Espresso.pressBack()
        compose.waitForIdle()
    }

    private fun openHistory() {
        compose.onNodeWithContentDescription(text(R.string.app_open_navigation)).performClick()
        compose.waitUntil(10_000) { historyVisible() }
        captureUiAudit(compose, "main-drawer-open-attempt",
            visibleTarget = compose.onNodeWithTag("trail-history-new", useUnmergedTree = true))
    }

    private fun openManagement() {
        compose.onNodeWithContentDescription(text(R.string.trail_manage)).assertIsDisplayed().performClick()
        compose.waitUntil(10_000) { compose.onNodeWithTag("trail-management").isDisplayed() }
    }

    private fun page(resource: Int, name: String, inspect: (() -> Unit)? = null) {
        val isManagementRoute = resource == R.string.settings_title || resource == R.string.tools_title
        if (isManagementRoute) {
            openManagement()
            val tag = if (resource == R.string.settings_title) "trail-management-settings" else "trail-management-tools"
            compose.onNodeWithTag(tag).assertIsDisplayed().performClick()
        } else {
            val tag = if (resource == R.string.tasks_title) "trail-anchor-tasks" else "trail-anchor-projects"
            compose.onNodeWithTag(tag).assertIsDisplayed().performClick()
            compose.onNodeWithTag(tag).assertIsSelected()
        }
        captureDestination(resource, name)
        inspect?.invoke()
        back()
        if (isManagementRoute) {
            compose.waitUntil(10_000) { compose.onNodeWithTag("trail-management").isDisplayed() }
            back()
        }
        compose.waitUntil(10_000) {
            drawerClosed() && compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG, useUnmergedTree = true).isDisplayed()
        }
        compose.onNodeWithTag("trail-anchor-conversation").assertIsSelected()
    }

    @Test fun allMainRoutesKeepTheirRealNavigationAndNativeAppearance() {
        // The first-launch gate shows either onboarding or the conversation,
        // never a clickable conversation hidden behind a late overlay.
        val onboardingSkip = text(R.string.shenyan_onboarding_skip)
        compose.waitUntil(30_000) {
            compose.onAllNodesWithText(onboardingSkip).fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithTag(SY_COMPOSER_FIELD_TAG, useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }
        if (compose.onAllNodesWithText(onboardingSkip).fetchSemanticsNodes().isNotEmpty()) {
            captureUiAudit(compose, "main-first-launch",
                visibleTarget = compose.onNodeWithText(onboardingSkip))
            compose.onNodeWithText(onboardingSkip).performClick()
        }
        compose.waitUntil(30_000) {
            compose.onAllNodesWithTag(SY_COMPOSER_FIELD_TAG, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        captureUiAudit(compose, "main-work",
            visibleTarget = compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG, useUnmergedTree = true))
        openHistory()
        val history = compose.onNodeWithTag("trail-history-new", useUnmergedTree = true)
        captureUiAudit(compose, "main-sidebar-work", visibleTarget = history)
        compose.onNodeWithTag("trail-history-close", useUnmergedTree = true).performClick()
        compose.waitUntil(10_000) { drawerClosed() }
        openHistory()
        back()
        compose.waitUntil(10_000) { drawerClosed() }
        openManagement()
        captureUiAudit(compose, "trail-main-management",
            visibleTarget = compose.onNodeWithTag("trail-management-tools"))
        back()
        compose.onNodeWithTag("trail-anchor-conversation").assertIsSelected()
        page(R.string.chatlist_workspace_files, "main-workspace")
        page(R.string.tasks_title, "main-tasks-work") {
            listOf(
                R.string.tasks_board_pending, R.string.tasks_board_running,
                R.string.tasks_board_history, R.string.tasks_board_scheduled,
            ).forEach { tab ->
                val control = compose.onNode(hasText(text(tab)) and hasClickAction())
                // Equal-width tabs have no scroll parent. Only the overflow track can scroll.
                if (hasAnyAncestor(hasScrollAction()).matches(control.fetchSemanticsNode())) {
                    control.performScrollTo()
                }
                control.assertIsDisplayed().performClick().assertIsSelected()
            }
            compose.onNodeWithContentDescription(text(R.string.tasks_new)).performClick()
            compose.onNodeWithTag("menu-item:${text(R.string.tasks_create_manual)}").performClick()
            val field = compose.onAllNodes(hasSetTextAction())[0]
            captureUiAudit(compose, "main-task-editor", visibleTarget = field)
            field.performClick().performTextInput("整理本周的阅读笔记和后续研究问题")
            captureUiAudit(compose, "main-task-editor-keyboard", visibleTarget = field, expectedIme = true)
            Espresso.pressBack()
            captureUiAudit(compose, "main-task-editor-keyboard-dismissed", visibleTarget = field, expectedIme = false)
            // Back must dismiss only the keyboard. Now leave via the editor's real Back action.
            val taskRootAction = text(R.string.tasks_new)
            compose.onNodeWithContentDescription(text(R.string.common_back)).performClick()
            compose.waitUntil(10_000) {
                compose.onAllNodes(hasContentDescription(taskRootAction))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            captureUiAudit(compose, "main-task-editor-closed",
                visibleTarget = compose.onNodeWithContentDescription(taskRootAction))
        }
        page(R.string.tools_title, "main-tools") {
            // One capability directory replaces the former plugin/skill/connector tabs.
            // The unified capability directory now supports local search; retired category tabs stay absent.
            compose.onNodeWithTag("plugin-ownership-tabs").assertExists()
            compose.onNodeWithTag("plugin-category-list").assertDoesNotExist()
            compose.onNodeWithTag("plugin-inventory-search").assertIsDisplayed()
            compose.onNodeWithTag("capability-filter-skills").assertIsDisplayed().performClick()
            val filtered = compose.onNodeWithTag("capability-clear-kind-filter")
            compose.onNodeWithText(text(R.string.capability_filter_skills)).assertIsDisplayed()
            captureUiAudit(compose, "main-skills", visibleTarget = filtered)
            filtered.performClick()
            compose.onNodeWithTag("capability-filter-skills").assertIsDisplayed()
            // Secondary configuration returns through the same top-bar and system-back stack.
            compose.onNodeWithTag("capability-settings-entry").performClick()
            compose.onNodeWithText("高级运行配置").assertExists()
            compose.onNodeWithText("代理执行器").assertDoesNotExist()
            compose.onNodeWithContentDescription(text(R.string.common_back)).performClick()
            compose.onNodeWithTag("plugin-ownership-tabs").assertExists()
            compose.onNodeWithTag("capability-settings-entry").performClick()
            back()
            compose.onNodeWithTag("plugin-ownership-tabs").assertExists()

            // The discover tab survives a round trip to capability settings.
            compose.onNodeWithText(text(R.string.extension_discover)).performClick()
            compose.onNodeWithText(text(R.string.extension_discover)).assertIsSelected()
            compose.onNodeWithTag("capability-settings-entry").performClick()
            compose.onNodeWithContentDescription(text(R.string.common_back)).performClick()
            compose.onNodeWithText(text(R.string.extension_discover)).assertIsSelected()
            compose.onNodeWithText(text(R.string.extension_added)).performClick()

            compose.onNodeWithText(text(R.string.extension_discover)).performClick()
            compose.onNodeWithText(text(R.string.extension_discover)).assertIsSelected()
            captureUiAudit(compose, "main-tools-discover",
                visibleTarget = compose.onNodeWithTag("plugin-inventory-more"))
            // Connector actions still live on this page's management sheet.
            compose.onNodeWithTag("plugin-inventory-more").performClick()
            val addMcp = compose.onNodeWithTag("capability-menu-add-mcp")
            compose.waitUntil(10_000) { addMcp.isDisplayed() }
            captureUiAudit(compose, "main-connectors", visibleTarget = addMcp)
            back()
        }
        page(R.string.settings_title, "main-settings") {
            compose.onNode(hasText(text(R.string.settings_page_models)) and hasClickAction()).performScrollTo().performClick()
            compose.onNodeWithText(text(R.string.local_api_model_add)).performClick()
            val form = compose.onNodeWithText(text(R.string.local_model_add))
            compose.waitUntil(10_000) { form.isDisplayed() }
            captureUiAudit(compose, "main-model-connection-form", visibleTarget = form)
            back()
            back()
        }
    }
}
