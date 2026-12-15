package com.labteto.dshmobile.ui.screens.settings

import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.interaction.LocalApprovalMode
import com.labteto.dshmobile.local.model.LocalModelAuthKind
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.LocalModelSelectionState
import com.labteto.dshmobile.uicontract.UiSettingsSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsManagementProjectionTest {
    @Test fun settingsHomeHasOneSearchableEntryForEverySecondLevelPage() {
        val pages = SettingsHomeSection.entries.flatMap { it.destinations }
        val secondLevel = SettingsDestination.entries.filter { it.menuLevel == 2 && it != SettingsDestination.SEARCH }
        assertEquals(secondLevel.toSet(), pages.toSet())
        assertEquals(pages.distinct(), pages)
        pages.forEach { page -> assertEquals(page, settingsPageEntry(page)?.destination) }
        assertEquals(listOf(
            SettingsDestination.MODELS, SettingsDestination.ACCOUNT,
            SettingsDestination.MODEL_PERFORMANCE, SettingsDestination.MODEL_USAGE,
        ), SettingsHomeSection.entries.first().destinations)
        assertEquals(listOf(SettingsDestination.SESSION_STORAGE, SettingsDestination.MEMORY),
            SettingsHomeSection.DATA.destinations)
        assertEquals(listOf(SettingsDestination.PERMISSIONS, SettingsDestination.ADVANCED),
            SettingsHomeSection.SYSTEM.destinations)
    }

    @Test fun homeCountsOnlyProfilesThatActuallyAppearInTheApiEditor() {
        val api = LocalModelProfile("api", "same-name", "https://example.test")
        val plan = api.copy(id = "plan", authKind = LocalModelAuthKind.CHATGPT_PLAN)
        val inventory = UiSettingsSnapshot(
            loading = false,
            modelSelection = LocalModelSelectionState(
                profiles = listOf(api, plan, api.copy(id = "api-2")), activeProfileId = plan.id,
            ),
        )
        assertEquals(2, inventory.apiProfileCount)
        assertEquals(0, inventory.copy(modelSelection = LocalModelSelectionState(listOf(plan))).apiProfileCount)
    }

    @Test fun unreadAndFailedInventoriesAreNotEmptyInventories() {
        assertNull(UiSettingsSnapshot().apiProfileCount)
        assertNull(UiSettingsSnapshot(loading = false, error = "offline").apiProfileCount)
        assertEquals(0, UiSettingsSnapshot(loading = false).apiProfileCount)
    }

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
