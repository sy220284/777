package com.labteto.dshmobile.local.chat

import com.labteto.dshmobile.local.session.LocalHarnessMessage
import kotlinx.serialization.Serializable

@Serializable
enum class LocalChatMode {
    SINGLE,
    GROUP,
}

@Serializable
data class LocalGroupChatMember(
    val galleryId: String,
    val personaId: String,
    val displayName: String,
    val portraitPath: String = "",
    val chatState: ChatCharacterState = ChatCharacterState(),
)

/** Legacy failed-delivery payload. Read for archive round-trips, never submitted as a new turn. */
@Serializable
data class GroupReplyRetrySource(
    val sourceMessageId: String,
    val originalInput: String,
    val partialContent: String = "",
)

@Serializable
data class LocalGroupChatState(
    val mode: LocalChatMode = LocalChatMode.SINGLE,
    val members: List<LocalGroupChatMember> = emptyList(),
    val turnCursor: Int = 0,
    /** Last publicly speaking member, independent of roster position. */
    val activeSpeakerId: String? = null,
    /** Shared physical scene/continuity for the whole group conversation. */
    val context: ChatContextState = ChatContextState(),
    /** Public scene premise shared with every group member in this conversation. */
    val announcement: String = "",
    /** Historical delivery status stored with the original session. */
    val failedReplyMemberIds: List<String> = emptyList(),
    /** Original source metadata from prior versions. */
    val failedReplySources: Map<String, GroupReplyRetrySource> = emptyMap(),
) {
    val enabled: Boolean get() = mode == LocalChatMode.GROUP
}

internal fun LocalGroupChatState.migrateLegacyConversationContext(): LocalGroupChatState {
    val legacyState = members.asSequence()
        .map(LocalGroupChatMember::chatState)
        .firstOrNull { state ->
            ChatContextState().withLegacyFallback(state).hasUsefulFacts()
        }
    val migratedContext = legacyState?.let(context::withLegacyFallback) ?: context
    return copy(
        context = migratedContext,
        members = members.map { member ->
            member.copy(
                chatState = member.chatState
                    .canonicalizeLegacyCharacterState()
                    .withoutLegacyConversationContext(),
            )
        },
    )
}

/** Display-only normalization for archived dialogue; old speaker attribution remains readable. */
internal fun stripGroupSpeakerPrefix(
    content: String,
    vararg speakerNames: String?,
): String {
    val trimmed = content.trim()
    if (trimmed.isBlank()) return trimmed

    val names = speakerNames.asSequence()
        .mapNotNull { it?.trim()?.takeIf(String::isNotBlank) }
        .distinct()
        .sortedByDescending { it.length }

    names.forEach { name ->
        val prefixes = sequenceOf(
            "**$name：**", "**$name:**", "__${name}：__", "__${name}:__",
            "【$name】：", "【$name】:", "[$name]：", "[$name]:",
            "@$name：", "@$name:", "＠$name：", "＠$name:",
            "$name：", "$name:",
            "**$name**\r\n", "**$name**\n", "__${name}__\r\n", "__${name}__\n",
            "【$name】\r\n", "【$name】\n", "[$name]\r\n", "[$name]\n",
            "$name\r\n", "$name\n",
            "$name - ", "$name — ", "$name— ",
        )
        prefixes.firstOrNull(trimmed::startsWith)?.let { prefix ->
            return trimmed.removePrefix(prefix).trimStart()
        }
    }
    return trimmed
}

internal fun groupMessageVisibleContent(message: LocalHarnessMessage): String =
    if (message.role == "assistant") {
        stripGroupSpeakerPrefix(message.content, message.speakerName)
    } else {
        message.content
    }

internal fun groupTranscriptLine(message: LocalHarnessMessage): String = when (message.role) {
    "user" -> "用户：${message.content}"
    "assistant" -> {
        val speaker = message.speakerName?.takeIf(String::isNotBlank) ?: "角色"
        "$speaker：${groupMessageVisibleContent(message)}"
    }
    else -> message.content
}
