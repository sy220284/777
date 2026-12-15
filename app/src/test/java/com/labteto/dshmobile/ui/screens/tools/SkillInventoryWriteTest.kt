package com.labteto.dshmobile.ui.screens.tools

import com.labteto.dshmobile.uicontract.UiSkillSnapshot
import com.labteto.dshmobile.uicontract.UiSkillSourceIdentity
import org.junit.Assert.assertEquals
import org.junit.Test

class SkillInventoryWriteTest {
    @Test fun failureOrReplacementNeverWritesAndSameVerifiedSkillCanWriteAfterRetry() {
        val reviewed = UiSkillSnapshot("local-skill", "已核对的说明", true,
            sourceIdentity = UiSkillSourceIdentity("owner", "repo", "old-commit", "skill"))
        val replacement = reviewed.copy(sourceIdentity = reviewed.sourceIdentity!!.copy(commit = "new-commit"))
        val applied = mutableListOf<String>()
        fun simulateClick(trusted: Boolean, skills: List<UiSkillSnapshot>) {
            if (canWriteInstalledSkill(reviewed, trusted, skills)) applied += reviewed.name
        }

        simulateClick(false, listOf(reviewed))
        simulateClick(true, listOf(replacement))
        simulateClick(true, emptyList())
        assertEquals(emptyList<String>(), applied)

        simulateClick(true, listOf(reviewed.copy()))
        assertEquals(listOf("local-skill"), applied)
    }
}
