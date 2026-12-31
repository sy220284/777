package com.labteto.dshmobile.ui.screens.local

import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.MainActivity
import com.labteto.dshmobile.R
import com.labteto.dshmobile.automation.AutomationScheduleType
import com.labteto.dshmobile.automation.AutomationStatus
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.automation.HarnessAutomationWorker
import com.labteto.dshmobile.ui.audit.captureUiAudit
import com.labteto.dshmobile.ui.shenyan.SY_COMPOSER_FIELD_TAG
import dagger.hilt.android.EntryPointAccessors
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TrailTaskOriginAndroidTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun openingAndClosingAPlanRestoresTheExactRowWithoutChangingEitherPlan() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "com.sy220284.dshmobile.debug")
        val skip = compose.onNodeWithText(context.getString(R.string.shenyan_onboarding_skip))
        val composer = compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG, useUnmergedTree = true)
        compose.waitUntil(30_000) { skip.isDisplayed() || composer.isDisplayed() }
        if (skip.isDisplayed()) skip.performClick()
        val store = EntryPointAccessors.fromApplication(
            context.applicationContext, HarnessAutomationWorker.WorkerEntryPoint::class.java,
        ).automationStore()
        val token = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val label = "同名任务 " + token.take(8)
        val first = store.upsert(AutomationTask(
            "trail-plan-" + token, label, now, now + 86_400_000L,
            scheduleType = AutomationScheduleType.ONCE, notify = false, status = AutomationStatus.PAUSED,
        )).admitted
        try {
            val similar = store.upsert(AutomationTask(
                "trail-other-" + token, label, now + 1, now + 86_400_100L,
                scheduleType = AutomationScheduleType.ONCE, notify = false, status = AutomationStatus.PAUSED,
            )).admitted
            try {
                val tasks = compose.onNodeWithTag("trail-anchor-tasks")
                compose.waitUntil(10_000) { tasks.isDisplayed() }
                tasks.performClick()
                val scheduled = compose.onNode(
                    hasText(context.getString(R.string.tasks_board_scheduled)) and hasClickAction(),
                )
                compose.waitUntil(10_000) { scheduled.isDisplayed() }
                scheduled.performClick()
                val firstRow = compose.onNodeWithTag("trail-task-origin:" + first.id)
                val similarRow = compose.onNodeWithTag("trail-task-origin:" + similar.id)
                compose.waitUntil(10_000) { firstRow.isDisplayed() && similarRow.isDisplayed() }
                val before = firstRow.getUnclippedBoundsInRoot().top.value
                firstRow.performClick()
                val details = compose.onNode(
                    hasText(context.getString(R.string.tasks_details)) and isHeading(),
                    useUnmergedTree = true,
                )
                compose.waitUntil(10_000) { details.isDisplayed() }
                captureUiAudit(compose, "trail-task-detail-arrival", visibleTarget = details)
                Espresso.pressBack()
                compose.waitUntil(10_000) { firstRow.isDisplayed() && !details.isDisplayed() }
                firstRow.assertIsFocused()
                similarRow.assertIsNotFocused()
                captureUiAudit(compose, "trail-task-row-return", visibleTarget = firstRow)
                assertEquals(before, firstRow.getUnclippedBoundsInRoot().top.value, 2f)
                assertEquals(first, store.get(first.id))
                assertEquals(similar, store.get(similar.id))
            } finally {
                check(store.removeIfGeneration(similar.id, similar.scheduleGeneration))
            }
        } finally {
            check(store.removeIfGeneration(first.id, first.scheduleGeneration))
        }
    }
}
