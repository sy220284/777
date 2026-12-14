package com.labteto.dshmobile.local.model

import com.labteto.dshmobile.local.session.LocalSessionEventLog
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** The model chosen for the next turn belongs to a Session, never to the process-wide default. */
internal const val LOCAL_SESSION_MODEL_SELECTION_EVENT = "session/model-selection"

/** A filtered replay proves emptiness only if selections cover every sequence of the same head. */
internal fun LocalSessionEventLog.hasOnlyModelSelections(): Boolean {
    val head = replayHead()
    var next = 0L
    val known = withReplayPages(head, -1L, setOf(LOCAL_SESSION_MODEL_SELECTION_EVENT)) { pages ->
        pages.all { page ->
            page.all { event ->
                val profile = event.data["profile_id"] as? JsonPrimitive
                event.sequence == next++ && event.type == LOCAL_SESSION_MODEL_SELECTION_EVENT &&
                    event.data.size == 1 && profile?.isString == true && profile.content.isNotBlank()
            }
        }
    }
    if (!known || next != head.through + 1L) return false
    val health = diagnostics()
    if (health.malformedRows > 0L || health.segmentReadFailures > 0L || health.archiveFailures > 0L) return false
    requireCurrentReplay(head)
    return true
}

internal fun LocalSessionEventLog.selectedLocalModelProfileId(): String? =
    latest(LOCAL_SESSION_MODEL_SELECTION_EVENT)
        ?.data?.get("profile_id")?.jsonPrimitive?.contentOrNull
        ?.takeIf(String::isNotBlank)

internal fun LocalSessionEventLog.recordLocalModelSelection(profileId: String) {
    require(profileId.isNotBlank()) { "模型配置编号不能为空" }
    append(LOCAL_SESSION_MODEL_SELECTION_EVENT, buildJsonObject {
        put("profile_id", profileId)
    })
}

/** A later turn can change routes without rewriting earlier turns or other Sessions. */
internal fun LocalModelState.forSessionModel(profile: LocalModelProfile): LocalModelState = copy(
    configured = true,
    model = profile.model,
    baseUrl = profile.baseUrl,
    modelSelection = modelSelection.copy(activeProfileId = profile.id),
)

internal fun LocalModelState.forPersistedSessionModel(profileId: String?): LocalModelState {
    val profile = modelSelection.profiles.firstOrNull { it.id == profileId } ?: return this
    return forSessionModel(profile)
}
