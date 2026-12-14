package com.labteto.dshmobile.local.chat

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val LOCAL_CHAT_DOMAIN_STATE_EVENT_TYPE = "chat/domain-state"
private const val LOCAL_CHAT_DOMAIN_STATE_PAYLOAD_KEY = "state"

private val localChatDomainStateJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

@Serializable
internal data class LocalChatDurableState(
    val personaId: String,
    val galleryId: String? = null,
    val galleryStoryId: String? = null,
    val gallerySaveSuppressedThrough: Long = 0L,
    val chatState: ChatCharacterState = ChatCharacterState(),
    val chatContext: ChatContextState = ChatContextState(),
    val replySuggestions: List<ChatReplySuggestion> = emptyList(),
    val chatBranches: LocalChatBranchState = LocalChatBranchState(),
    val groupChat: LocalGroupChatState = LocalGroupChatState(),
    val handoffSummary: String? = null,
)

internal fun encodeChatDomainStateEvent(
    state: LocalChatDurableState,
    reason: String,
): JsonObject = buildJsonObject {
    put("reason", reason)
    put(
        LOCAL_CHAT_DOMAIN_STATE_PAYLOAD_KEY,
        localChatDomainStateJson.encodeToJsonElement(LocalChatDurableState.serializer(), state),
    )
}

internal fun decodeChatDomainStateEvent(data: JsonObject): LocalChatDurableState? {
    val encoded = data[LOCAL_CHAT_DOMAIN_STATE_PAYLOAD_KEY] ?: return null
    return runCatching {
        localChatDomainStateJson.decodeFromJsonElement(LocalChatDurableState.serializer(), encoded)
    }.getOrNull()
}
