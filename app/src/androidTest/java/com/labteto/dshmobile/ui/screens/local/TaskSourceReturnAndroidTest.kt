package com.labteto.dshmobile.ui.screens.local

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.MainActivity
import com.labteto.dshmobile.R
import com.labteto.dshmobile.automation.AutomationScheduleType
import com.labteto.dshmobile.automation.AutomationStatus
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.automation.HarnessAutomationWorker
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.presentation.LocalMediaVideoTrackingWorker
import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.local.session.LocalHarnessSession
import com.labteto.dshmobile.ui.shenyan.SY_COMPOSER_FIELD_TAG
import dagger.hilt.android.EntryPointAccessors
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** A real task, durable second conversation and native Back. Nothing is enqueued or approved. */
class TaskSourceReturnAndroidTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun text(id: Int) = compose.activity.getString(id)
    private fun heading(id: Int) = compose.onNode(hasText(text(id)) and isHeading(), useUnmergedTree = true)
    private fun composer() = compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG, useUnmergedTree = true)
    private fun scheduled() = compose.onNode(hasText(text(R.string.tasks_board_scheduled)) and hasClickAction())
    private fun tap(node: SemanticsNodeInteraction) {
        if (hasAnyAncestor(hasScrollAction()).matches(node.fetchSemanticsNode())) node.performScrollTo()
        node.assertIsDisplayed().performClick()
    }

    @Test fun taskDetailOpensTheStoredConversationAndSystemBackReturnsOnce() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "com.sy220284.dshmobile.debug")
        val skip = compose.onNodeWithText(text(R.string.shenyan_onboarding_skip))
        compose.waitUntil(30_000) { skip.isDisplayed() || composer().isDisplayed() }
        if (skip.isDisplayed()) skip.performClick()
        val vm = compose.runOnIdle { ViewModelProvider(compose.activity)[LocalHarnessViewModel::class.java] }
        compose.waitUntil(30_000) {
            !vm.state.value.loading && vm.state.value.sessionId.isNotBlank() && composer().isDisplayed()
        }
        val previous = vm.state.value.sessionId
        val owner = EntryPointAccessors.fromApplication(
            context.applicationContext, HarnessAutomationWorker.WorkerEntryPoint::class.java,
        )
        val store = owner.automationStore()
        val token = UUID.randomUUID().toString()
        val id = "ui-task-return-" + token
        val prompt = "查阅任务 " + token.take(8)
        // Reuse the process's storage entry point. No worker, second database, model or scheduler.
        val sessions = EntryPointAccessors.fromApplication(
            context.applicationContext, LocalMediaVideoTrackingWorker.WorkerEntryPoint::class.java,
        ).sessionStorageRuntime().coordinator
        val source = UUID.randomUUID().toString()
        check(source != previous && !sessions.containsForNavigation(source) && store.get(id) == null)
        try {
            val now = System.currentTimeMillis()
            val title = "任务来源 " + token.take(8)
            runBlocking {
                sessions.writeNow(LocalHarnessSession(
                    id = source, title = title, updatedAt = now, usageMode = LocalUsageMode.WORK,
                    conversationMode = LocalConversationMode.INDEPENDENT, lineageId = source, projectId = null,
                ))
            }
            check(sessions.hasDurableSnapshot(source))
            assertEquals(title, sessions.read(source)?.title)
            val task = store.upsert(AutomationTask(
                id, prompt, now, now + 86_400_000L, scheduleType = AutomationScheduleType.ONCE,
                notify = false, status = AutomationStatus.PAUSED, workSessionId = source,
            )).admitted
            try {
                compose.onNodeWithContentDescription(text(R.string.app_open_navigation)).performClick()
                val tasks = compose.onNodeWithText(text(R.string.tasks_title))
                compose.waitUntil(10_000) { tasks.isDisplayed() }
                tap(tasks)
                compose.waitUntil(10_000) { heading(R.string.tasks_title).isDisplayed() && scheduled().isDisplayed() }
                tap(scheduled())
                val row = compose.onNode(hasText(prompt) and hasClickAction())
                compose.waitUntil(10_000) { row.isDisplayed() }
                tap(row)
                val open = compose.onNodeWithText(text(R.string.tasks_open_result))
                compose.waitUntil(10_000) { heading(R.string.tasks_details).isDisplayed() }
                assertEquals(previous, vm.state.value.sessionId)
                tap(open)
                compose.waitUntil(30_000) {
                    vm.state.value.sessionId == source && !vm.state.value.loading &&
                        composer().isDisplayed() && !heading(R.string.tasks_details).isDisplayed()
                }
                compose.waitForIdle()
                Espresso.pressBack()
                compose.waitUntil(10_000) {
                    heading(R.string.tasks_details).isDisplayed() && compose.onNodeWithText(prompt).isDisplayed()
                }
                open.assertIsDisplayed()
                Espresso.pressBack()
                compose.waitUntil(10_000) { heading(R.string.tasks_title).isDisplayed() && row.isDisplayed() }
                scheduled().assertIsSelected()
                assertEquals(source, vm.state.value.sessionId)
                assertEquals(task, store.get(id))
            } finally {
                check(store.removeIfGeneration(id, task.scheduleGeneration))
            }
        } finally {
            runBlocking {
                withTimeout(30_000) {
                    // The original blank editor may have been retired. Do not recreate it by ID.
                    if (vm.state.value.sessionId == source && vm.state.value.sessions.any { it.id == previous }) {
                        val settled = CompletableDeferred<Unit>()
                        if (vm.switchSession(previous, settled)) settled.await()
                    }
                    if (sessions.containsForNavigation(source)) check(source in vm.deleteSessions(setOf(source)))
                    check(!sessions.containsForNavigation(source))
                }
            }
        }
    }
}
