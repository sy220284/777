package com.labteto.dshmobile.local.presentation

import com.labteto.dshmobile.local.LocalHarnessState
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.interaction.LocalApproval
import com.labteto.dshmobile.local.interaction.LocalQuestion
import com.labteto.dshmobile.local.model.LocalImageInputMode
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.labteto.dshmobile.local.work.LocalAgentTeamUiState
import com.labteto.dshmobile.local.work.LocalFailedWorkRequest

/** Live composer projection. Archive reads do not bind this state. */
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

    val conversationMode: LocalConversationMode = LocalConversationMode.INDEPENDENT,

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
    val failedRequest: LocalFailedWorkRequest? = null,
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
        failedRequest = work.failedRequest?.takeIf { failed ->
            failed.sessionId == sessionId && failed.terminal.content == error &&
                messages.lastOrNull() == failed.terminal && failed.source in messages
        },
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
