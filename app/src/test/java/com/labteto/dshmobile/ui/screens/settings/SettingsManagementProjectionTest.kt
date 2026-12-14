package com.labteto.dshmobile.ui.screens.settings

import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.interaction.LocalApprovalMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsManagementProjectionTest {
    @Test fun summaryAndEditorShareThreeDistinctLabelsWithoutBooleanFallback() {
        assertEquals(R.string.settings_approval_mode_default, LocalApprovalMode.DEFAULT.approvalTitleRes)
        assertEquals(R.string.settings_approval_mode_manual, LocalApprovalMode.MANUAL.approvalTitleRes)
        assertEquals(R.string.settings_approval_mode_auto, LocalApprovalMode.AUTO.approvalTitleRes)
        assertEquals(3, LocalApprovalMode.entries.map { it.approvalHintRes }.distinct().size)
    }

    @Test fun aDirectApprovalLinkPopsToItsCallerRatherThanInsertingSettingsHome() {
        val direct = listOf(SettingsDestination.PERMISSIONS)
        assertEquals(direct, settingsNavigationPush(direct, SettingsDestination.PERMISSIONS))
        assertNull(settingsNavigationPop(direct))
        val fromSearch = listOf(SettingsDestination.ROOT, SettingsDestination.SEARCH)
        assertEquals(fromSearch, settingsNavigationPop(settingsNavigationPush(fromSearch, SettingsDestination.PERMISSIONS)))
    }
}
