package com.labteto.dshmobile.ui.screens.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrailAnchorNavigationTest {
    @Test
    fun selectingTheCurrentAnchorDoesNotPushOrResetAnOpenChild() {
        val projectsSearching = listOf("WORKSPACE", "HOME")
        assertEquals(TrailAnchor.PROJECTS, localTrailAnchor(projectsSearching))
        assertNull(localTrailSwitchAnchor(projectsSearching, emptyMap(), TrailAnchor.PROJECTS))
    }

    @Test
    fun eachAnchorResumesItsOwnStackAndRapidSwitchingDoesNotBuildHistory() {
        val conversation = listOf("HOME", "WORKSPACE")
        val projectBranch = listOf("WORKSPACE", "SETTINGS")
        val projects = requireNotNull(localTrailSwitchAnchor(conversation,
            mapOf(TrailAnchor.PROJECTS.name to projectBranch), TrailAnchor.PROJECTS))
        assertEquals(projectBranch, projects.stack)
        val tasks = requireNotNull(localTrailSwitchAnchor(projects.stack, projects.parked, TrailAnchor.TASKS))
        assertEquals(listOf("TASKS"), tasks.stack)
        val home = requireNotNull(localTrailSwitchAnchor(tasks.stack, tasks.parked, TrailAnchor.CONVERSATION))
        assertEquals(conversation, home.stack)
        val projectsAgain = requireNotNull(localTrailSwitchAnchor(home.stack, home.parked, TrailAnchor.PROJECTS))
        assertEquals(projectBranch, projectsAgain.stack)
    }

    @Test
    fun retiredOrWrongAnchorStacksCannotBecomeAnotherRoot() {
        for (wrong in listOf(listOf("DIARY", "WORKSPACE"), listOf("HOME", "TASKS"), emptyList())) {
            val restored = requireNotNull(localTrailSwitchAnchor(listOf("HOME"),
                mapOf(TrailAnchor.TASKS.name to wrong), TrailAnchor.TASKS))
            assertEquals(listOf("TASKS"), restored.stack)
        }
    }

    @Test
    fun primaryBackReturnsToConversationOnceAndDoesNotVisitAnotherAnchor() {
        assertEquals(TrailAnchor.CONVERSATION, localTrailBackAnchor(listOf("TASKS")))
        assertEquals(TrailAnchor.CONVERSATION, localTrailBackAnchor(listOf("WORKSPACE")))
        assertNull(localTrailBackAnchor(listOf("HOME")))
        assertNull(localTrailBackAnchor(listOf("WORKSPACE", "TOOLS")))
    }
}
