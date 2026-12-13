package com.labteto.dshmobile.local.presentation

import com.labteto.dshmobile.local.LocalHarnessState
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.chat.ChatCharacterState
import com.labteto.dshmobile.local.chat.ChatContextState
import com.labteto.dshmobile.local.chat.ChatPersonaCorrectionNotice
import com.labteto.dshmobile.local.chat.ChatReplySuggestion
import com.labteto.dshmobile.local.chat.LocalChatBranchState
import com.labteto.dshmobile.local.chat.LocalGroupChatState
import com.labteto.dshmobile.local.chat.PersonaProfile
import com.labteto.dshmobile.local.interaction.LocalApproval
import com.labteto.dshmobile.local.interaction.LocalQuestion
import com.labteto.dshmobile.local.model.LocalImageInputMode
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.labteto.dshmobile.local.work.LocalAgentTeamUiState

/**
 * Shared conversation substrate rendered by Chat and Work.
 *
 * Each mode gets its own projection from the same runtime state. Fields owned by the other mode stay
 * at stable defaults, so Chat-only churn cannot wake Work and Work-only churn cannot wake Chat.
 */
data class LocalConversationSurfaceState(
    val loading: Boolean = true,
    val configured: Boolean = false,
    val sessionId: String = "",
    val usageMode: LocalUsageMode = LocalUsageMode.WORK,
    val running: Boolean = false,
    val messages: List<LocalHarnessMessage> = emptyList(),
    val workspacePath: String = "",
    val imageInputMode: LocalImageInputMode = LocalImageInputMode.AUTO,
    val error: String? = null,

    val galleryId: String? = null,
    val galleryStoryId: String? = null,
    val chatPersona: PersonaProfile = PersonaProfile(),
    val chatState: ChatCharacterState = ChatCharacterState(),
    val chatContext: ChatContextState = ChatContextState(),
    val replySuggestions: List<ChatReplySuggestion> = emptyList(),
    val chatBranches: LocalChatBranchState = LocalChatBranchState(),
    val groupChat: LocalGroupChatState = LocalGroupChatState(),
    val groupActiveSpeakerName: String? = null,
    val conversationMode: LocalConversationMode = LocalConversationMode.INDEPENDENT,
    val personaCorrectionNotice: ChatPersonaCorrectionNotice? = null,

    val sessions: List<LocalSessionSummary> = emptyList(),
    val model: String = "deepseek-flash",
    val baseUrl: String = "https://api.deepseek.com",
    val modelProfiles: List<LocalModelProfile> = emptyList(),
    val planMode: Boolean = false,
    val safeAutoApprovalEnabled: Boolean = false,
    val deviceApprovalLease: Boolean = false,
    val queuedInputCount: Int = 0,
    val contextChars: Int = 0,
    val contextBudgetChars: Int = 0,
    val pendingApproval: LocalApproval? = null,
    val pendingQuestion: LocalQuestion? = null,
    val team: LocalAgentTeamUiState = LocalAgentTeamUiState(),
    val composerIdentity: com.labteto.dshmobile.uicontract.UiSessionIdentity? = null,
)

internal fun LocalHarnessState.toChatSurfaceUiState(): LocalConversationSurfaceState =
    LocalConversationSurfaceState(
        loading = loading,
        configured = modelState.configured,
        sessionId = sessionId,
        usageMode = LocalUsageMode.CHAT,
        running = kernel.running,
        messages = messages,
        workspacePath = workspacePath,
        error = error,
        galleryId = chat.galleryId,
        galleryStoryId = chat.galleryStoryId,
        chatPersona = chat.chatPersona,
        chatState = chat.chatState,
        chatContext = chat.chatContext,
        replySuggestions = chat.replySuggestions,
        chatBranches = chat.chatBranches,
        groupChat = chat.groupChat,
        groupActiveSpeakerName = chat.groupActiveSpeakerName,
        conversationMode = conversationMode,
        personaCorrectionNotice = chat.personaCorrectionNotice,
        // Foreground queue is shared by Chat (including groups) and Work.
        queuedInputCount = kernel.queuedInputCount,
        // Shared model catalog must reach Chat's media panel, as it already does in Work.
        model = modelState.model,
        baseUrl = modelState.baseUrl,
        modelProfiles = modelProfiles,
    )

internal fun LocalHarnessState.toWorkSurfaceUiState(): LocalConversationSurfaceState =
    LocalConversationSurfaceState(
        loading = loading,
        configured = modelState.configured,
        sessionId = sessionId,
        usageMode = LocalUsageMode.WORK,
        running = kernel.running,
        messages = messages,
        workspacePath = workspacePath,
        imageInputMode = modelState.imageInputMode,
        error = error,
        sessions = sessions,
        model = modelState.model,
        baseUrl = modelState.baseUrl,
        modelProfiles = modelProfiles,
        planMode = work.planMode,
        safeAutoApprovalEnabled = safeAutoApprovalEnabled,
        deviceApprovalLease = work.deviceApprovalLease,
        queuedInputCount = kernel.queuedInputCount,
        contextChars = kernel.contextChars,
        contextBudgetChars = kernel.contextBudgetChars,
        pendingApproval = work.pendingApproval,
        pendingQuestion = work.pendingQuestion,
        team = work.team.withJobs(work.jobs),
    )
