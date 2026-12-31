package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.labteto.dshmobile.local.session.isArchivedRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSessionDrawerArchiveTest {
    private val live = LocalSessionSummary("live", "Today", 4)
    private val old = LocalSessionSummary("old", "Book", 2, usageMode = LocalUsageMode.CHAT)
    private val group = LocalSessionSummary("group", "Book club", 3, chatMode = "GROUP")
    private val sessions = listOf(old, live.copy(id = "draft", blank = true), group, live)

    @Test fun activeAndArchivedRowsShareOrderingWithoutReclassifyingOldData() {
        val rows = localDrawerSessionSections(sessions, setOf("old"), "", emptyMap())
        assertEquals(listOf(old), rows.pinned)
        assertEquals(listOf(live, group), rows.recent)
        assertTrue(rows.pinned.single().isArchivedRecord())
        assertFalse(rows.recent.first().isArchivedRecord())
        assertTrue(rows.recent.last().isArchivedRecord())
    }

    @Test fun drawerSearchKeepsArchivedGroupAndOldSingleConversationDiscoverable() {
        val rows = localDrawerSessionSections(sessions, emptySet(), " book ", emptyMap())
        assertEquals(listOf(group, old), rows.recent)
        val renamed = localDrawerSessionSections(sessions, setOf("old"), "memo", mapOf("old" to "Memo"))
        assertEquals(listOf(old), renamed.pinned)
        assertTrue(renamed.recent.isEmpty())
    }

    @Test fun onlyAnExplicitGlobalRequestMaySearchTasksAndWorkspacePaths() {
        assertEquals("", TrailHistoryPresentation.HISTORY.globalNeedle("notes"))
        assertEquals("", TrailHistoryPresentation.SESSION_SEARCH.globalNeedle("notes"))
        assertEquals("", TrailHistoryPresentation.GLOBAL_SEARCH.globalNeedle("   "))
        assertEquals("notes", TrailHistoryPresentation.GLOBAL_SEARCH.globalNeedle("  notes  "))
    }

    @Test fun onlyARealRunInALiveCurrentConversationCanBeShownAsRunning() {
        assertEquals(HistoryRowState.ARCHIVED, historyRowState(current = true, running = true, archived = true))
        assertEquals(HistoryRowState.RECENT, historyRowState(current = false, running = true, archived = false))
        assertEquals(HistoryRowState.RUNNING, historyRowState(current = true, running = true, archived = false))
        assertEquals(HistoryRowState.CURRENT, historyRowState(current = true, running = false, archived = false))
    }

    @Test fun deletionUsesOnlyAnExistingSingleTargetsVisibleTitle() {
        val overrides = mapOf("live" to "海岸勘景", "missing" to "已消失")
        assertEquals("海岸勘景", historyDeleteTitle(setOf("live"), sessions, overrides))
        assertEquals("Book", historyDeleteTitle(setOf("old"), sessions, overrides))
        assertEquals(null, historyDeleteTitle(setOf("missing"), sessions, overrides))
        assertEquals(null, historyDeleteTitle(setOf("live", "old"), sessions, overrides))
    }
}
