package com.labteto.dshmobile.ui.screens.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceGitReadTest {
    @Test fun optInStaysOnlyOnTheExplicitlyChosenRepositoryUntilDismissal() {
        val first = workspaceGitRead("任务/A", null)
        assertFalse(first.includeUntracked)
        val opted = first.copy(includeUntracked = true)
        assertTrue(workspaceGitRead("任务/A", opted).includeUntracked)
        val other = workspaceGitRead("任务/B", opted)
        assertEquals("任务/B", other.repository)
        assertFalse(other.includeUntracked)
        assertFalse(workspaceGitRead("任务/A", other).includeUntracked)
        assertFalse(workspaceGitRead("任务/A", null).includeUntracked)
    }

    @Test fun rootAndChildComparisonsDoNotShareTheChoice() {
        val root = workspaceGitRead("", null)
        assertEquals(".", root.repository)
        val granted = root.copy(includeUntracked = true)
        assertTrue(workspaceGitRead(".", granted).includeUntracked)
        assertFalse(workspaceGitRead("任务", granted).includeUntracked)
        assertFalse(workspaceGitRead("", WorkspaceGitRead("任务", true)).includeUntracked)
    }
}
