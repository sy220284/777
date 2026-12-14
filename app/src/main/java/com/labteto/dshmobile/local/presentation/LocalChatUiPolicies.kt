package com.labteto.dshmobile.local.presentation

import com.labteto.dshmobile.local.chat.PersonaPresetCatalog as ChatPersonaPresetCatalog
import com.labteto.dshmobile.local.chat.chatMessageHasAttachmentContext as featureChatMessageHasAttachmentContext
import com.labteto.dshmobile.local.chat.editableChatUserText as featureEditableChatUserText
import com.labteto.dshmobile.local.session.LocalHarnessMessage

/** Existing bundled avatar paths are also used by the session sidebar. */
internal val PersonaPresetCatalog get() = ChatPersonaPresetCatalog

internal fun chatMessageHasAttachmentContext(message: LocalHarnessMessage): Boolean =
    featureChatMessageHasAttachmentContext(message)

internal fun editableChatUserText(message: LocalHarnessMessage): String =
    featureEditableChatUserText(message)
