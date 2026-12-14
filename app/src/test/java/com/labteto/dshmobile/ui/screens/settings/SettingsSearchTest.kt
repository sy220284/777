package com.labteto.dshmobile.ui.screens.settings

import org.junit.Assert.*
import org.junit.Test

class SettingsSearchTest {
    private val entries = listOf(
        SettingsSearchEntry("model", SettingsDestination.MODELS, 1, listOf("API Key", "模型")),
        SettingsSearchEntry("appearance", SettingsDestination.APPEARANCE, 2, listOf("深色", "dark", "壁纸")),
    )
    private val titles = mapOf(1 to "模型", 2 to "外观")
    private fun search(query: String) = searchSettingsEntries(query, entries) { titles.getValue(it) }
    @Test fun fullWidthAndWhitespaceMatchApiKeyAlias() {
        assertEquals("model", search("ＡＰＩ　Key").single().id)
    }
    @Test fun commonWordsFindActualDestination() {
        assertEquals(SettingsDestination.APPEARANCE, search("深色").single().destination)
        assertEquals("appearance", search("DARK").single().id)
    }
    @Test fun titleMatchesRankAheadOfAliases() {
        val list = entries + SettingsSearchEntry("exact", SettingsDestination.ADVANCED, 3, emptyList())
        val hits = searchSettingsEntries("模型", list) { if (it == 3) "模型" else titles.getValue(it) }
        assertEquals(listOf("model", "exact"), hits.map { it.id })
    }
    @Test fun resultsAreNotSilentlyTruncated() {
        val list = (1..40).map { SettingsSearchEntry("item-$it", SettingsDestination.MODELS, 1, emptyList()) }
        assertEquals(40, searchSettingsEntries("模型", list) { "模型" }.size)
    }
    @Test fun blankQueryShowsBrowsableSettings() {
        assertEquals(entries, search(" "))
    }
    @Test fun everySettingsPageHasExactlyOneSearchableTitle() {
        val pages = SettingsDestination.entries.filterNot {
            it in setOf(SettingsDestination.ROOT, SettingsDestination.SEARCH, SettingsDestination.USAGE_DETAIL)
        }
        assertEquals(pages.toSet(), settingsPageEntries.map { it.destination }.toSet())
        assertEquals(settingsPageEntries.size, settingsPageEntries.map { it.destination }.distinct().size)
        assertEquals(settingsSearchEntries.size, settingsSearchEntries.map { it.id }.distinct().size)
    }
    @Test fun removedPreferencesAreNotSearchableAndRealDestinationsStillResolve() {
        fun matching(query: String) = searchSettingsEntries(query, settingsSearchEntries) { "" }
            .map { it.destination }.toSet()
        assertTrue(matching("亲密互动").isEmpty())
        assertTrue(matching("文风").isEmpty())
        assertTrue(matching("intimacy").isEmpty())
        assertEquals(setOf(SettingsDestination.SESSION_STORAGE), matching("备份"))
        assertEquals(setOf(SettingsDestination.MODELS), matching("API Key"))
        assertEquals(setOf(SettingsDestination.PERMISSIONS), matching("设备授权"))
        assertEquals(setOf(SettingsDestination.MODEL_PERFORMANCE), matching("温度"))
    }

    @Test fun previousModelAndUsageLabelsStillFindTheirExistingPages() {
        assertEquals(SettingsDestination.MODELS, searchSettingsEntries("模型与账户") { "" }.single().destination)
        assertEquals(SettingsDestination.MODEL_USAGE, searchSettingsEntries("模型价格与消耗") { "" }.single().destination)
    }

    @Test fun formerApprovalShortcutAndAllThreeModesFindTheSameEditor() {
        listOf("自动审批", "全自动", "默认审批", "手动批准", "执行确认").forEach { alias ->
            val hit = searchSettingsEntries(alias) { "" }.single()
            assertEquals(alias, "approval", hit.id)
            assertEquals(SettingsDestination.PERMISSIONS, hit.destination)
            assertEquals(com.labteto.dshmobile.R.string.settings_approval_mode_title, hit.anchorTitleRes)
        }
    }

    @Test fun previousStorageTitlesAndBackupQueriesFindTheSingleStoragePage() {
        listOf("会话与存储", "本地会话存储", "会话备份", "备份", "恢复", "导出").forEach { alias ->
            val hit = searchSettingsEntries(alias) { "" }.single()
            assertEquals(alias, "storage", hit.id)
            assertEquals(SettingsDestination.SESSION_STORAGE, hit.destination)
            assertNull(hit.anchorTitleRes)
        }
    }
}
