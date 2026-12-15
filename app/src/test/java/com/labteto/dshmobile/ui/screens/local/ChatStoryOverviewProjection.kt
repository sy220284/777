package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.chat.ChatContextState
import com.labteto.dshmobile.local.chat.ChatContinuityFactKind

/** Projects only confirmed and sourceable story state; does not generate plot events. */
internal data class ChatStoryOverviewItem(
    val kind: ChatContinuityFactKind,
    val summary: String,
    val sourceMessageId: String?,
)

internal fun chatStoryOverviewItems(context: ChatContextState): List<ChatStoryOverviewItem> =
    context.continuity.evidence
        .filter { it.text.isNotBlank() }
        .distinctBy { it.eventId.ifBlank { it.kind.name + it.text } }
        .map { evidence ->
            ChatStoryOverviewItem(
                evidence.kind,
                evidence.text,
                (evidence.sourceAssistantMessageId.ifBlank { evidence.sourceUserMessageId })
                    .takeIf(String::isNotBlank),
            )
        }
