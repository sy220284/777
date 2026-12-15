package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.model.LocalModelAuthKind
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.sourceLabel

internal val LocalModelProfile.pickerTitle: String
    get() = displayName?.trim()?.takeIf { it.isNotEmpty() } ?: model

private val querySeparator = Regex("\\s+")

/** Only display metadata is searchable. A private endpoint or credential must never match. */
internal data class LocalPickerModel(
    val id: String,
    val title: String,
    val detail: String,
    val selected: Boolean,
)

internal fun List<LocalPickerModel>.matchingModels(query: String): List<LocalPickerModel> {
    if (query.isBlank()) return this
    val parts = query.trim().split(querySeparator)
    return filter { entry ->
        parts.all { part ->
            entry.title.contains(part, ignoreCase = true) || entry.detail.contains(part, ignoreCase = true)
        }
    }
}

internal fun localModelPickerCatalog(
    profiles: List<LocalModelProfile>,
    activeProfileId: String?,
): List<LocalPickerModel> {
    val rows = profiles.map { profile ->
        val title = profile.pickerTitle
        val source = profile.sourceLabel()
        val provider = profile.provider.trim().takeIf { label ->
            profile.authKind == LocalModelAuthKind.API_KEY && label.isNotBlank() &&
                label.none { it in ":/@?=#" } && !source.contains(label, ignoreCase = true)
        }
        val detail = listOfNotNull(provider, source, profile.model.takeUnless { it == title })
            .joinToString(" · ")
        LocalPickerModel(profile.id, title, detail, profile.id == activeProfileId)
    }
    // Number indistinguishable routes in saved order, before promoting the current selection.
    val totals = rows.groupingBy { it.title to it.detail }.eachCount()
    val positions = mutableMapOf<Pair<String, String>, Int>()
    val numbered = rows.map { row ->
        val label = row.title to row.detail
        if (totals.getValue(label) == 1) row else {
            val index = positions.getOrDefault(label, 0) + 1
            positions[label] = index
            row.copy(detail = "${row.detail} · 配置 $index")
        }
    }
    val (current, others) = numbered.partition { it.selected }
    return current + others
}
