package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.local.LocalUsageMode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/** CHAT/GROUP are persisted wire tags, not selectable runtime modes. Never infer from roster size. */
internal fun isArchivedRecord(usageMode: LocalUsageMode, chatMode: String?): Boolean =
    usageMode == LocalUsageMode.CHAT || chatMode == "GROUP"

internal fun LocalSessionSummary.isArchivedRecord(): Boolean = isArchivedRecord(usageMode, chatMode)

internal val LocalHarnessSession.legacyChatMode: String?
    get() = (groupChatPayload["mode"] as? JsonPrimitive)?.content

internal fun LocalHarnessSession.isArchivedRecord(): Boolean = isArchivedRecord(usageMode, legacyChatMode)

internal fun canActivateSession(stored: LocalHarnessSession?, pending: LocalUsageMode?): Boolean =
    stored?.let { !it.isArchivedRecord() } ?: (pending == LocalUsageMode.WORK)

/** Preserve unknown keys and old control state verbatim, including queues that must never run. */
internal fun LocalHarnessSession.archiveSummary(base: LocalSessionSummary) = base.copy(
    chatMode = legacyChatMode,
    groupMemberCount = (groupChatPayload["members"] as? JsonArray)?.size ?: 0,
    personaId = personaId,
    galleryId = galleryId,
)

/** Display and search the same inert representation. Never dereference old media or unknown payloads. */
internal fun LocalHarnessMessage.archivedText(): String = content.ifBlank {
    blocks.joinToString("\n") { block ->
        when (block) {
            is LocalMessageBlock.Text -> block.text
            is LocalMessageBlock.Image -> block.name
            is LocalMessageBlock.File -> block.name
            is LocalMessageBlock.Unknown -> block.kind
        }
    }
}
