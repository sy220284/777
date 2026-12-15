package com.labteto.dshmobile.ui.screens.settings

import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.interaction.LocalApprovalMode

/** Read-only projections shared by the capability link and the single settings editor. */
internal val LocalApprovalMode.approvalTitleRes: Int
    get() = when (this) {
        LocalApprovalMode.DEFAULT -> R.string.settings_approval_mode_default
        LocalApprovalMode.MANUAL -> R.string.settings_approval_mode_manual
        LocalApprovalMode.AUTO -> R.string.settings_approval_mode_auto
    }

internal val LocalApprovalMode.approvalHintRes: Int
    get() = when (this) {
        LocalApprovalMode.DEFAULT -> R.string.settings_approval_default_hint
        LocalApprovalMode.MANUAL -> R.string.settings_approval_manual_hint
        LocalApprovalMode.AUTO -> R.string.settings_approval_auto_hint
    }

/** Cross-links return through their actual source, including direct feature entries. */
internal fun settingsNavigationPush(
    stack: List<SettingsDestination>, destination: SettingsDestination,
): List<SettingsDestination> = if (stack.lastOrNull() == destination) stack else stack + destination

internal fun settingsNavigationPop(stack: List<SettingsDestination>): List<SettingsDestination>? =
    stack.dropLast(1).takeIf { it.isNotEmpty() }


/** Routes are history entries. Peer switches and in-page usage details share a menu level. */
internal val SettingsDestination.menuLevel: Int
    get() = when (this) {
        SettingsDestination.ROOT -> 1
        SettingsDestination.PRICING,
        SettingsDestination.USAGE,
        SettingsDestination.USAGE_LOG,
        SettingsDestination.USAGE_DETAIL,
        SettingsDestination.MINIMAX_QUOTA,
        SettingsDestination.MEMORY_SETTINGS,
        SettingsDestination.MEMORY_MANAGEMENT,
        SettingsDestination.DIAGNOSTICS -> 3
        else -> 2
    }

/** Only direct pages are listed. Details and immediate actions stay with their owners. */
internal enum class SettingsHomeSection(val titleRes: Int, val destinations: List<SettingsDestination>) {
    MODELS(R.string.settings_group_models_account, listOf(
        SettingsDestination.MODELS,
        SettingsDestination.ACCOUNT,
        SettingsDestination.MODEL_PERFORMANCE,
        SettingsDestination.MODEL_USAGE,
    )),
    DATA(R.string.settings_group_memory_data, listOf(
        SettingsDestination.SESSION_STORAGE,
        SettingsDestination.MEMORY,
    )),
    EXPERIENCE(R.string.settings_group_appearance_experience, listOf(
        SettingsDestination.APPEARANCE,
        SettingsDestination.NOTIFICATIONS,
    )),
    SYSTEM(R.string.settings_group_system_maintenance, listOf(
        SettingsDestination.PERMISSIONS,
        SettingsDestination.ADVANCED,
    )),
}
