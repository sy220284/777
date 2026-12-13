package com.labteto.dshmobile.local.chat

/** Legacy session snapshot values only. No live reply, speaker, or settings state. */
data class LocalChatState(
    val personaId: String = PersonaProfile.DEFAULT_PERSONA_ID,
    val galleryId: String? = null,
    val galleryStoryId: String? = null,
    val gallerySaveSuppressedThrough: Long = 0L,
    val chatPersona: PersonaProfile = PersonaProfile(),
    val chatState: ChatCharacterState = ChatCharacterState(),
    val chatContext: ChatContextState = ChatContextState(),
    val replySuggestions: List<ChatReplySuggestion> = emptyList(),
    val chatBranches: LocalChatBranchState = LocalChatBranchState(),
    val groupChat: LocalGroupChatState = LocalGroupChatState(),
)
