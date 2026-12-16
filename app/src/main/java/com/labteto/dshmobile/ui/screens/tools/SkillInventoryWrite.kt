package com.labteto.dshmobile.ui.screens.tools

import com.labteto.dshmobile.uicontract.UiSkillSnapshot

/** A skill id is an installation slot, not evidence that it still holds the reviewed skill. */
internal fun canWriteInstalledSkill(
    reviewed: UiSkillSnapshot,
    inventoryIsCurrent: Boolean,
    current: List<UiSkillSnapshot>,
): Boolean = inventoryIsCurrent && current.singleOrNull { it.name == reviewed.name } == reviewed
