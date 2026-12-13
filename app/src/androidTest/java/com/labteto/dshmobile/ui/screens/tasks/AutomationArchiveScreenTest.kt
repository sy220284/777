package com.labteto.dshmobile.ui.screens.tasks

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.automation.AutomationMode
import com.labteto.dshmobile.automation.AutomationRunReceipt
import com.labteto.dshmobile.automation.AutomationStatus
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AutomationArchiveScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun historicalDetailOffersOnlyExportEvenForAFormerlyRunningDefinition() {
        var exported = 0
        val task = AutomationTask(
            id = "old", prompt = "历史互动定义", createdAt = 100, nextRunAt = 300,
            mode = AutomationMode.CHAT, targetSessionId = "old-room",
            status = AutomationStatus.RUNNING,
            runReceipts = listOf(AutomationRunReceipt(100, 150, AutomationStatus.COMPLETED, "old-room")),
        )
        compose.setContent {
            DshTheme { Column { ArchivedTaskDetails(task, enabled = true) { exported++ } } }
        }
        compose.onNodeWithText(task.prompt).assertExists()
        compose.onNodeWithText(context.getString(R.string.tasks_archive_read_only)).assertExists()
        compose.onNodeWithContentDescription(context.getString(R.string.tasks_actions)).assertDoesNotExist()
        for (label in listOf(R.string.tasks_edit, R.string.tasks_resume, R.string.tasks_try_now,
            R.string.tasks_delete_confirm, R.string.tasks_open_result, R.string.tasks_approve_resume)) {
            compose.onNodeWithText(context.getString(label)).assertDoesNotExist()
        }
        compose.onNodeWithText(context.getString(R.string.tasks_archive_export)).performClick()
        compose.runOnIdle { assertEquals(1, exported) }
    }
}
