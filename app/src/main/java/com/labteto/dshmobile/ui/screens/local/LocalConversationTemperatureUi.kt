package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.LocalEffectiveModelContracts
import com.labteto.dshmobile.local.model.LocalModelTemperatureRange

internal data class LocalConversationTemperatureUi(
    val range: LocalModelTemperatureRange? = null,
    val tuningAvailable: Boolean = false,
)

/** Resolve optional account metadata outside Compose's inline expression tracking. */
internal fun localConversationTemperatureUi(
    profile: LocalModelProfile?,
    fast: Boolean,
    withTools: Boolean = false,
): LocalConversationTemperatureUi {
    val selected = profile ?: return LocalConversationTemperatureUi()
    val contract = LocalEffectiveModelContracts.forProfile(selected, withTools)
    val range = contract.temperature?.takeIf { contract.runtime.temperature }
        ?: return LocalConversationTemperatureUi()
    val thinkingDisabled = fast && contract.reasoning?.disabledEffort == "none"
    return LocalConversationTemperatureUi(range, !range.requiresDisabledThinking || thinkingDisabled)
}
