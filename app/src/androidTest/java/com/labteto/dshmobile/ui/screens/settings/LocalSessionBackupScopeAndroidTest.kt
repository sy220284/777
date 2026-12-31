package com.labteto.dshmobile.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.session.LocalSessionStorageStatus
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Verify that the excluded Media Studio backup domain is disclosed in the actual settings UI. */
class LocalSessionBackupScopeAndroidTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val status = LocalSessionStorageStatus(
        totalBytes = 1024L,
        freeBytes = 1024L * 1024L * 1024L,
        budgetBytes = LocalSessionStorageStatus.DEFAULT_BUDGET_BYTES,
        sessionCount = 2,
        rawSegmentCount = 0,
        compressedSegmentCount = 0,
    )

    private val actions = mutableListOf<String>()

    private fun render(status: LocalSessionStorageStatus?, reading: Boolean = false) {
        compose.setContent {
            DshTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    LocalSessionStorageCard(
                        status = status,
                        busy = false,
                        reading = reading,
                        onRefresh = {},
                        onCompact = {},
                        onExport = {},
                        onExportFull = {},
                        onRestore = { actions += "sqlite" },
                        onLegacyRestore = { actions += "legacy" },
                        onCancelRestore = { actions += "cancel" },
                        onCleanup = {},
                    )
                }
            }
        }
    }

    @Test fun initialStorageReadDoesNotPresentUnknownUsageOrAllowImport() {
        render(null, reading = true)
        compose.onNodeWithText(context.getString(R.string.trail_storage_reading)).assertExists()
        compose.onNodeWithText(context.getString(R.string.trail_storage_read_failed)).assertDoesNotExist()
        compose.onNodeWithText("导入会话备份（重启后生效）").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { assertEquals(emptyList<String>(), actions) }
    }

    @Test fun backupScopeWarningAppearsBeforeStorageStatsFinishLoading() {
        render(null)
        compose.onNodeWithText(context.getString(R.string.settings_local_session_storage_backup_scope))
            .performScrollTo()
            .assertExists()
    }

    @Test fun backupScopeWarningStaysVisibleWithActualStorageControls() {
        render(status)
        compose.onNodeWithText("SQLite 备份可与本机会话合并", substring = true).assertExists()
        compose.onNodeWithText("旧版会话 ZIP（JSON）只能导入空会话库", substring = true).assertExists()
        compose.onNodeWithText(context.getString(R.string.settings_local_session_storage_export)).assertExists()
        compose.onNodeWithText("导入会话备份（重启后生效）").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("sqlite"), actions) }
    }

    @Test fun emptyLibraryCanOpenTheSeparateLegacyConversion() {
        render(status.copy(sessionCount = 0))
        compose.onNodeWithText("转换旧版会话 ZIP（不包含原媒体文件）")
            .performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("legacy"), actions) }
    }

    @Test fun pausedRestoreOffersCancellationInsteadOfAnotherImport() {
        render(status.copy(pendingRestore = true, restorePauseReason = "本机记录已变更，恢复已暂停"))
        compose.onNodeWithText("导入会话备份（重启后生效）").assertIsNotEnabled()
        compose.onNodeWithText("转换旧版会话 ZIP（不包含原媒体文件）").assertIsNotEnabled()
        compose.onNodeWithText("本机记录已变更，恢复已暂停").assertExists()
        compose.onNodeWithText("取消未开始的备份恢复").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("cancel"), actions) }
    }
}
