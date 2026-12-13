package com.labteto.dshmobile.ui.screens.local

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.uicontract.UiSessionDeletionReceipt
import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.local.chat.ChatDiaryDelta
import com.labteto.dshmobile.local.chat.ChatDiaryEntry
import com.labteto.dshmobile.local.chat.ChatRecallEvidence
import com.labteto.dshmobile.local.chat.LocalChatUserEditResult
import com.labteto.dshmobile.uicontract.UiPersonaSuggestion
import com.labteto.dshmobile.local.chat.PersonaGalleryEntry
import com.labteto.dshmobile.uicontract.UiPersonaInspection
import com.labteto.dshmobile.local.chat.PersonaPreset
import com.labteto.dshmobile.local.presentation.PersonaPresetCatalog
import com.labteto.dshmobile.local.chat.PersonaProfile
import com.labteto.dshmobile.local.chat.PersonaTransferDocument
import com.labteto.dshmobile.local.chat.PersonaTransferFormat
import com.labteto.dshmobile.local.presentation.LocalChatUiFacade
import com.labteto.dshmobile.local.presentation.LocalSessionUiFacade
import com.labteto.dshmobile.local.presentation.LocalUiRuntime
import com.labteto.dshmobile.local.presentation.LocalToolsUiFacade
import com.labteto.dshmobile.local.presentation.projectChatSurfaceState
import com.labteto.dshmobile.local.presentation.projectShellState
import com.labteto.dshmobile.local.presentation.projectWorkState
import com.labteto.dshmobile.local.presentation.projectWorkSurfaceState
import com.labteto.dshmobile.local.send.LocalSendResult
import com.labteto.dshmobile.local.send.LocalSendRejectReason
import com.labteto.dshmobile.local.toComposerSendResult
import com.labteto.dshmobile.uicontract.UiConversationMode
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import com.labteto.dshmobile.uicontract.ChatUiCommand
import com.labteto.dshmobile.uicontract.WorkConversationUiCommand
import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.local.presentation.LocalSessionSectionUiFacade
import com.labteto.dshmobile.ui.screens.settings.readDeviceCapabilityState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A user/tool row must not become the source of a generated assistant document. */
internal fun nativeV6SourceAssistantMessageId(
    messages: List<com.labteto.dshmobile.local.session.LocalHarnessMessage>,
): String? = messages.lastOrNull { it.role == "assistant" }?.id

@HiltViewModel
class LocalHarnessViewModel @Inject constructor(
    private val runtime: LocalUiRuntime,
    private val chatUi: LocalChatUiFacade,
    personaAuthoring: com.labteto.dshmobile.uicontract.PersonaAuthoringUiPort,
    personaPortraits: com.labteto.dshmobile.uicontract.PersonaPortraitUiPort,
    private val sessionUi: LocalSessionUiFacade,
    private val toolsUi: LocalToolsUiFacade,

    private val appServer: com.labteto.dshmobile.uicontract.AppServerUiPort,
    private val documentFactory: com.labteto.dshmobile.local.presentation.LocalUiDocumentUiPortFactory,

    private val savedStateHandle: androidx.lifecycle.SavedStateHandle,
    private val conversationPorts: com.labteto.dshmobile.local.LocalConversationUiPortComposition,
    private val sectionStore: LocalSessionSectionUiFacade,
    private val conversationUiState: com.labteto.dshmobile.local.presentation.LocalConversationUiStateStore,
    private val reviewFacade: com.labteto.dshmobile.local.presentation.LocalIndependentCodeReviewUiFacade,
    private val securityReviewFacade: com.labteto.dshmobile.local.presentation.LocalIndependentSecurityReviewUiFacade,
    private val workProjectUi: com.labteto.dshmobile.local.presentation.LocalWorkProjectsUiFacade,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {
    private val teamUi get() = appServer.agents
    private val workReadUi get() = appServer.workRead
    private val filesUi get() = appServer.files
    private val settingsUi get() = appServer.settings
    private val usageUi get() = appServer.usage
    private val documentMedia get() = appServer.media

    internal suspend fun installedSkillDisplayNames(): Map<String, String> =
        toolsUi.installedSkills().associate { it.name to it.displayName }

    /** Config presence is a hint only; the actual tool invocation still checks credentials and policy. */
    internal suspend fun githubConfiguredForHandoff(): Boolean? = try {
        toolsUi.githubConfigured()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    internal fun deviceReadinessForHandoff(): Pair<Boolean, Boolean> =
        readDeviceCapabilityState().let { it.accessibility to it.notifications }

    internal suspend fun externalReadinessForHandoff(): Pair<Boolean?, Boolean?> = try {
        toolsUi.handoffExternalReadiness()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null to null
    }

    internal fun workHandoffCapabilityReadiness(
        task: String,
        githubConfigured: Boolean?,
        networkSearchEnabled: Boolean,
        modelConfigured: Boolean?,
        mcpToolsAvailable: Boolean?,
        pluginsInstalled: Boolean?,
        accessibilityActive: Boolean?,
        notificationAccessActive: Boolean?,
    ) = toolsUi.workHandoffCapabilityReadiness(
        task, githubConfigured, networkSearchEnabled,
        showModelStatus = true, modelConfigured = modelConfigured,
        mcpToolsAvailable = mcpToolsAvailable, pluginsInstalled = pluginsInstalled,
        accessibilityActive = accessibilityActive, notificationAccessActive = notificationAccessActive,
    )

    private val nativeDocumentDrafts = NativeV6DocumentDraftPort()
    internal val documentForms = NativeV6DocumentFormState(
        savedStateHandle.get<ArrayList<String>>("v6_document_forms").orEmpty(),
    ) { savedStateHandle["v6_document_forms"] = it }
    private val _documentRoute = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    internal val documentRoute: kotlinx.coroutines.flow.StateFlow<String?> = _documentRoute
    private val documentSceneNames = setOf("route.home", "route.persona_gallery", "route.diary",
        "route.workspace", "route.tasks", "route.tools", "route.settings")
    internal val interactiveDocuments = documentFactory.create(
        viewModelScope, nativeDocumentDrafts,
        documentSceneNames.map { com.labteto.dshmobile.uicontract.UiSceneId(it) }.toSet(),
    ) { scene -> _documentRoute.value = scene.value }
    internal val nativeDocuments = NativeV6Documents(interactiveDocuments, conversationPorts, nativeDocumentDrafts, documentForms, documentMedia)
    internal fun documentIdentity() = conversationPorts.identitySnapshot()
    internal fun activeDocumentMessageId(): String? = nativeV6SourceAssistantMessageId(state.value.messages)
    internal fun consumeDocumentRoute(route: String) {
        if (_documentRoute.value == route) _documentRoute.value = null
    }
    internal fun consumePreparedDocumentDraft(sessionId: String): String? =
        nativeDocuments.consumePreparedDraft(sessionId)

    val approvalMode = settingsUi.approvalMode
    val networkSearchEnabled = toolsUi.networkSearchEnabled
    fun setNetworkSearchEnabled(enabled: Boolean) = toolsUi.setNetworkSearchEnabled(enabled)
    val state = runtime.state
    val streamingState = runtime.streamingState; internal val sendFeedbackState = runtime.sendFeedbackState
    internal val queuedUserPort get() = appServer.queuedUsers
    val shellState = state.projectShellState(viewModelScope)
    val chatSurfaceState = state.projectChatSurfaceState(viewModelScope, conversationPorts::identityForFrame)
    val workSurfaceState = state.projectWorkSurfaceState(viewModelScope, conversationPorts::identityForFrame)
    val activeModelProfile = runtime.model.activeProfile
    val workState = state.projectWorkState(viewModelScope)
    internal val usageRevision = usageUi.revision
    internal fun sessionUsage(sessionId: String) = usageUi.sessionSnapshot(sessionId)
    internal fun taskUsage(runId: String) = usageUi.taskDetail(runId)
    internal fun turnUsageSummaries(sessionId: String) = usageUi.turnSummaries(sessionId)
    internal fun turnUsage(sessionId: String, turnId: String) = usageUi.turnDetail(sessionId, turnId)
    internal fun requestUsage(requestId: String) = usageUi.requestDetail(requestId)
    private val personaGalleryController = LocalPersonaGalleryUiController(
        runtime = runtime,
        authoring = personaAuthoring,
        portraits = personaPortraits,
        chatUi = chatUi,
        appContext = appContext,
        scope = viewModelScope,
    )
    private val chatModelAssistController = LocalChatModelAssistController(
        runtime = runtime,
        chatUi = chatUi,
    )
    val gallery = personaGalleryController.gallery
    val personaPresets: List<PersonaPreset> = personaGalleryController.personaPresets
    private val transcriptHistoryController = LocalTranscriptHistoryController(
        session = sessionUi,
        currentSessionId = { state.value.sessionId },
        // The full runtime/model window is not the foreground history page.
        liveMessages = {
            state.value.messages.takeLast(LOCAL_TRANSCRIPT_INITIAL_VISIBLE_DIALOGUE_MESSAGES)
        },
        scope = viewModelScope,
    )
    internal val transcriptHistory = transcriptHistoryController.history
    internal suspend fun previewSession(sessionId: String): List<com.labteto.dshmobile.local.session.LocalHarnessMessage> =
        sessionUi.previewMessages(sessionId)
    val pinnedSessionIds = conversationUiState.pinnedSessionIds
    val sessionTitleOverrides = conversationUiState.sessionTitleOverrides
    val sessionSections = sectionStore.snapshots
    internal val projectActions = LocalWorkProjectsUiActions(
        snapshots = workProjectUi.snapshots,
        create = { name, root -> workProjectUi.create(name, root); Unit },
        importExisting = { name, root, sessionId -> workProjectUi.importExisting(name, root, sessionId); Unit },
        rename = workProjectUi::rename,
        update = workProjectUi::update,
        changeRoot = workProjectUi::changeRoot,
        moveDirectory = workProjectUi::moveDirectory,
        move = workProjectUi::move,
        delete = workProjectUi::delete,
        assignCurrentSession = { sessionId, projectId ->
            if (state.value.usageMode != LocalUsageMode.WORK || state.value.sessionId != sessionId) false
            else workProjectUi.assign(setOf(sessionId), projectId)
        },
    )
    suspend fun reloadGallery(): Result<Unit> = personaGalleryController.reloadGallery()
    suspend fun saveCurrentToGallery(
        notes: String,
        existingId: String? = null,
        existingStoryId: String? = null,
        forceNewStory: Boolean = false,
    ): Result<com.labteto.dshmobile.uicontract.UiPersonaGallerySaveReceipt.Saved> =
        personaGalleryController.saveCurrentToGallery(notes, existingId, existingStoryId, forceNewStory)
    fun hasUnsavedCurrentPersona(): Boolean = personaGalleryController.hasUnsavedCurrentPersona()
    fun currentGalleryNeedsUpdate(): Boolean = personaGalleryController.currentGalleryNeedsUpdate()
    fun currentGalleryHasUnsavedChanges(): Boolean = personaGalleryController.currentGalleryHasUnsavedChanges()
    fun selectGalleryPersonaForCurrentChat(id: String): Boolean =
        personaGalleryController.selectGalleryPersonaForCurrentChat(id)
    suspend fun createGalleryPersona(profile: PersonaProfile): Result<PersonaGalleryEntry> =
        personaGalleryController.createGalleryPersona(profile)
    suspend fun autoFillNewPersona(current: PersonaProfile, description: String): Result<PersonaProfile> =
        personaGalleryController.autoFillNewPersona(current, description)
    suspend fun inspectGalleryPersona(id: String, storyId: String?): Result<UiPersonaInspection> =
        personaGalleryController.inspectGalleryPersona(id, storyId)
    suspend fun applyGallerySuggestions(
        id: String,
        revision: Long,
        suggestions: List<UiPersonaSuggestion>,
    ): Result<Unit> = personaGalleryController.applyGallerySuggestions(id, revision, suggestions)
    suspend fun setGalleryPortrait(id: String, uri: Uri): Result<Unit> =
        personaGalleryController.setGalleryPortrait(id, uri)
    suspend fun removeGalleryPortrait(id: String): Result<Unit> =
        personaGalleryController.removeGalleryPortrait(id)
    internal suspend fun galleryHistory(id: String, storyId: String, cursor: String?) = personaGalleryController.galleryHistory(id, storyId, cursor)
    suspend fun editGalleryStoryDetails(id: String, storyId: String, notes: String, storyStage: String): Result<Unit> =
        personaGalleryController.editGalleryStoryDetails(id, storyId, notes, storyStage)
    suspend fun renameGalleryStory(id: String, storyId: String, title: String): Result<Unit> =
        personaGalleryController.renameGalleryStory(id, storyId, title)
    internal suspend fun exportGalleryPersona(
        id: String,
        format: PersonaTransferFormat,
    ): Result<PersonaTransferDocument> = personaGalleryController.exportGalleryPersona(id, format)
    internal suspend fun importGalleryPersona(
        bytes: ByteArray,
        fileName: String?,
        mimeType: String?,
    ): Result<PersonaGalleryEntry> =
        personaGalleryController.importGalleryPersona(bytes, fileName, mimeType)
    suspend fun installPersonaPreset(id: String): Result<Unit> =
        personaGalleryController.installPersonaPreset(id)
    suspend fun deleteGalleryEntry(id: String): Result<Unit> =
        personaGalleryController.deleteGalleryEntry(id)
    suspend fun deleteGalleryStory(id: String, storyId: String): Result<Unit> =
        personaGalleryController.deleteGalleryStory(id, storyId)
    suspend fun deleteGalleryHistoryMessage(
        id: String,
        storyId: String,
        messageKey: String,
    ): Result<Unit> = personaGalleryController.deleteGalleryHistoryMessage(id, storyId, messageKey)
    fun startFromGallery(id: String, storyId: String?, freshStory: Boolean): Boolean =
        personaGalleryController.startFromGallery(id, storyId, freshStory)

    internal suspend fun prepareTranscriptHistory(
        sessionId: String,
        force: Boolean = false,
    ) = transcriptHistoryController.prepare(sessionId, force)

    internal suspend fun searchTranscript(
        sessionId: String, query: String, cursor: com.labteto.dshmobile.uicontract.UiMessageSearchCursor?,
    ) = sessionUi.searchMessages(sessionId, query, cursor)

    internal suspend fun loadOlderTranscript(sessionId: String): Result<Int> =
        transcriptHistoryController.loadOlder(sessionId)

    fun configure(apiKey: String, model: String, baseUrl: String) = runtime.model.configure(apiKey, model, baseUrl)
    fun selectModel(model: String) = runtime.model.selectModel(model)
    internal fun send(
        identity: UiSessionIdentity?,
        text: String,
        attachments: List<LocalImportedAttachment>,
    ): LocalSendResult {
        identity ?: return LocalSendResult.rejected(LocalSendRejectReason.SESSION_TRANSITION)
        return when (identity.mode) {
            UiConversationMode.CHAT -> appServer.chat.submit(ChatUiCommand.SendMessage(identity, text, attachments))
            UiConversationMode.WORK -> appServer.work.submit(WorkConversationUiCommand.SendMessage(identity, text, attachments))
        }.toComposerSendResult()
    }

    internal fun sendWithTeam(
        identity: UiSessionIdentity?,
        text: String,
        attachments: List<LocalImportedAttachment>,
    ): LocalSendResult {
        if (identity == null || identity.mode != UiConversationMode.WORK)
            return LocalSendResult.rejected(LocalSendRejectReason.SESSION_TRANSITION)
        return appServer.work.submit(WorkConversationUiCommand.SendWithTeam(identity, text, attachments))
            .toComposerSendResult()
    }

    suspend fun generateReplySuggestions(): Boolean = runtime.chat.generateReplySuggestions()

    internal suspend fun sampleSession(sessionId: String, prompt: String) =
        sessionUi.sampleSession(sessionId, prompt)
    internal suspend fun diaryEntries(subjectKey: String): List<ChatDiaryEntry> =
        withContext(Dispatchers.IO) { runtime.chat.diaryEntries(subjectKey) }
    internal suspend fun correctDiaryEntry(
        subjectKey: String, id: String, revision: Long, correction: ChatDiaryDelta,
    ): Boolean = withContext(Dispatchers.IO) {
        runtime.chat.correctDiaryEntry(subjectKey, id, revision, correction)
    }
    internal suspend fun deactivateDiaryEntry(subjectKey: String, id: String, revision: Long): Boolean =
        withContext(Dispatchers.IO) { runtime.chat.deactivateDiaryEntry(subjectKey, id, revision) }
    fun createGroupChatSession(ids: List<String>): Boolean {
        val distinctIds = ids.distinct()
        val entriesById = gallery.value.associateBy(PersonaGalleryEntry::id)
        val entries = distinctIds.mapNotNull(entriesById::get)
        if (entries.size != distinctIds.size) return false
        return runtime.chat.createGroupChatSession(entries)
    }
    fun createSingleChatSession() = runtime.chat.createSingleChatSession()
    fun openGroupChatMode() = runtime.chat.switchChatMode(com.labteto.dshmobile.local.chat.LocalChatMode.GROUP)
    fun leaveGroupChatMode() = runtime.chat.switchChatMode(com.labteto.dshmobile.local.chat.LocalChatMode.SINGLE)
    fun configureGroupChatMembers(ids: List<String>): Boolean {
        val entriesById = gallery.value.associateBy(PersonaGalleryEntry::id)
        val entries = ids.distinct().mapNotNull(entriesById::get)
        if (entries.size != ids.distinct().size) return false
        return runtime.chat.configureGroupChatMembers(entries)
    }
    suspend fun setGroupChatAnnouncement(text: String): Result<Unit> = runtime.chat.setGroupChatAnnouncement(text)

    suspend fun editAndResendUserMessage(messageId: String, text: String): LocalChatUserEditResult {
        val result = withContext(Dispatchers.IO) {
            when (state.value.usageMode) {
                LocalUsageMode.WORK -> runtime.work.editAndResendUserMessage(messageId, text)
                LocalUsageMode.CHAT -> runtime.chat.editAndResendUserMessage(messageId, text)
            }
        }
        if (result == LocalChatUserEditResult.SENT ||
            result == LocalChatUserEditResult.COMMITTED_NOT_STARTED
        ) {
            // Both outcomes already changed the durable active timeline.
            refreshTranscriptHistoryAfterTimelineRewrite()
        }
        return result
    }

    suspend fun selectChatMessageVariant(messageId: String, targetIndex: Int): Boolean {
        val selected = withContext(Dispatchers.IO) {
            runtime.chat.selectChatMessageVariant(messageId, targetIndex)
        }
        if (selected) refreshTranscriptHistoryAfterTimelineRewrite()
        return selected
    }

    private fun refreshTranscriptHistoryAfterTimelineRewrite() =
        transcriptHistoryController.refreshAfterTimelineRewrite()
    fun retryFailedGroupReply(memberId: String): Boolean = runtime.chat.retryFailedGroupReply(memberId)
    fun resumeGroupPending(): Boolean = runtime.chat.resumeGroupPending()
    internal fun chatRecallEvidence(messageId: String): List<ChatRecallEvidence> =
        runtime.chat.recallEvidenceForMessage(messageId)

    fun regenerateReply(messageId: String): Boolean = when (state.value.usageMode) {
        LocalUsageMode.WORK -> runtime.work.regenerateReply(messageId)
        LocalUsageMode.CHAT -> runtime.chat.regenerateReply(messageId)
    }
    fun toggleSessionPinned(sessionId: String) = conversationUiState.toggleSessionPinned(sessionId)
    fun renameSession(sessionId: String, title: String): Boolean = conversationUiState.renameSession(sessionId, title)
    fun createSessionSection(title: String): Boolean {
        sectionStore.create(title)
        return true
    }
    fun renameSessionSection(id: String, title: String) = sectionStore.rename(id, title)
    fun deleteSessionSection(id: String) = sectionStore.delete(id)
    fun moveSessionSection(id: String, targetIndex: Int) = sectionStore.move(id, targetIndex)
    fun assignSessionSection(ids: Set<String>, sectionId: String?): Boolean {
        if (ids.isEmpty() || !state.value.sessions.mapTo(hashSetOf()) { it.id }.containsAll(ids)) return false
        return sectionStore.assign(ids, sectionId)
    }
    suspend fun deleteSessions(ids: Set<String>): Set<String> = withContext(Dispatchers.IO) {
        when (val receipt = appServer.session.delete(ids)) {
            is UiSessionDeletionReceipt.Deleted -> receipt.sessionIds
            is UiSessionDeletionReceipt.Failed -> error(receipt.message ?: "会话删除未完成")
        }
    }
    /** Session identity is validated again by the Attachment Owner after Android file import. */
    suspend fun importAttachment(uri: Uri): LocalImportedAttachment {
        val identity = appServer.session.snapshot().identity
            ?: error("当前会话正在切换，请重新选择附件")
        return when (val receipt = appServer.attachments.import(
            com.labteto.dshmobile.uicontract.ImportUiAttachmentCommand(identity, uri.toString())
        )) {
            is com.labteto.dshmobile.uicontract.UiAttachmentReceipt.Imported -> receipt.attachment
            is com.labteto.dshmobile.uicontract.UiAttachmentReceipt.Rejected ->
                error("附件导入被拒绝：" + receipt.reason)
            is com.labteto.dshmobile.uicontract.UiAttachmentReceipt.Failed ->
                error(receipt.message ?: "附件导入失败")
            com.labteto.dshmobile.uicontract.UiAttachmentReceipt.GrantRevoked ->
                error("文件访问权限已失效，请重新选择附件")
        }
    }
    internal suspend fun remoteGitBranchesForUi(repository: String) =
        toolsUi.remoteGitBranchesForUi(repository)
    internal suspend fun compareLocalGitForUi(repository: String, includeUntracked: Boolean) =
        toolsUi.compareLocalGitForUi(repository, includeUntracked)
    internal suspend fun compareRemoteGitForUi(repository: String, remote: String, branch: String) =
        toolsUi.compareRemoteGitForUi(repository, remote, branch)
    internal suspend fun compareCommitGitForUi(repository: String, commit: String) =
        toolsUi.compareCommitGitForUi(repository, commit)
    /** Recover an existing report for exactly this code snapshot without model billing. */
    internal suspend fun findIndependentCodeReviewForUi(
        sessionId: String, repository: String,
        diff: com.labteto.dshmobile.local.presentation.LocalRemoteGitDiffUi,
    ): com.labteto.dshmobile.local.work.LocalIndependentCodeReview? {
        if (runtime.state.value.sessionId != sessionId ||
            runtime.state.value.usageMode != LocalUsageMode.WORK) return null
        return reviewFacade.find(sessionId, repository, diff)
    }

    internal suspend fun runIndependentCodeReviewForUi(
        sessionId: String, repository: String,
        diff: com.labteto.dshmobile.local.presentation.LocalRemoteGitDiffUi,
    ): com.labteto.dshmobile.local.work.LocalIndependentCodeReview {
        require(runtime.state.value.sessionId == sessionId &&
            runtime.state.value.usageMode == LocalUsageMode.WORK) { "已离开当前工作会话，审查中止" }
        return reviewFacade.review(sessionId, repository, diff)
    }

    internal suspend fun acceptIndependentCodeReviewForUi(
        sessionId: String, repository: String,
        review: com.labteto.dshmobile.local.work.LocalIndependentCodeReview,
        diff: com.labteto.dshmobile.local.presentation.LocalRemoteGitDiffUi,
    ): Boolean {
        if (runtime.state.value.sessionId != sessionId ||
            runtime.state.value.usageMode != LocalUsageMode.WORK) return false
        return reviewFacade.accept(sessionId, repository, review, diff)
    }


    internal suspend fun findIndependentSecurityReviewForUi(
        sessionId: String, repository: String,
        diff: com.labteto.dshmobile.local.presentation.LocalRemoteGitDiffUi,
    ): com.labteto.dshmobile.local.work.LocalSecurityReview? {
        if (runtime.state.value.sessionId != sessionId ||
            runtime.state.value.usageMode != LocalUsageMode.WORK) return null
        return securityReviewFacade.find(sessionId, repository, diff)
    }

    internal suspend fun runIndependentSecurityReviewForUi(
        sessionId: String, repository: String,
        diff: com.labteto.dshmobile.local.presentation.LocalRemoteGitDiffUi,
    ): com.labteto.dshmobile.local.work.LocalSecurityReview {
        require(runtime.state.value.sessionId == sessionId &&
            runtime.state.value.usageMode == LocalUsageMode.WORK) { "已离开当前工作会话，安全审核中止" }
        return securityReviewFacade.review(sessionId, repository, diff)
    }

    internal suspend fun approveIndependentSecurityReviewForUi(
        sessionId: String, repository: String,
        review: com.labteto.dshmobile.local.work.LocalSecurityReview,
        diff: com.labteto.dshmobile.local.presentation.LocalRemoteGitDiffUi,
    ): Boolean {
        if (runtime.state.value.sessionId != sessionId ||
            runtime.state.value.usageMode != LocalUsageMode.WORK) return false
        return securityReviewFacade.approve(sessionId, repository, review, diff)
    }

    internal suspend fun exportWorkspaceArchive(directory: String, destination: Uri) =
        filesUi.exportWorkspaceArchive(directory, destination)

    suspend fun importWorkspaceFile(uri: Uri): String = filesUi.importWorkspaceFile(uri)
    internal suspend fun publishedWorkspaceFile(path: String) = filesUi.publishedWorkspaceSnapshot(path)
    internal suspend fun saveWorkspaceFileToDownloads(path: String) = filesUi.saveWorkspaceFileToDownloads(path)
    internal suspend fun publishedWorkspaceFileForSession(sessionId: String, path: String) =
        filesUi.publishedWorkspaceSnapshot(workProjectUi.relocatedReadPath(sessionId, path) ?: path)
    internal suspend fun saveWorkspaceFileToDownloadsForSession(sessionId: String, path: String) =
        filesUi.saveWorkspaceFileToDownloads(workProjectUi.relocatedReadPath(sessionId, path) ?: path)
    suspend fun workspaceFiles() = filesUi.workspaceFiles()
    suspend fun workspaceDirectory(path: String) = filesUi.workspaceDirectory(path)
    suspend fun workspaceDirectoryPage(path: String, offset: Int) = filesUi.workspaceDirectoryPage(path, offset)
    suspend fun searchWorkspaceFiles(query: String) = filesUi.searchWorkspaceFiles(query)
    suspend fun searchWorkspacePage(query: String, offset: Int) = filesUi.searchWorkspacePage(query, offset)
    internal suspend fun searchSidebarWorkspacePage(query: String, offset: Int) =
        filesUi.searchSidebarWorkspacePage(query, offset)
    suspend fun stopWorkspaceSearch(query: String) = filesUi.stopWorkspaceSearch(query)
    internal fun observeWorkspaceFiles(paths: List<String>) =
        filesUi.observeWorkspaceFiles(paths)
    suspend fun conversationFiles(sessionId: String) = filesUi.conversationFiles(sessionId)
    suspend fun previewWorkspaceFileForSession(sessionId: String, path: String) =
        filesUi.previewWorkspaceFile(workProjectUi.relocatedReadPath(sessionId, path) ?: path)
    suspend fun previewWorkspaceFilePageForSession(sessionId: String, path: String, offset: Long) =
        filesUi.previewWorkspaceFilePage(workProjectUi.relocatedReadPath(sessionId, path) ?: path, offset)
    suspend fun previewWorkspaceFile(path: String) = filesUi.previewWorkspaceFile(path)
    suspend fun previewWorkspaceFilePage(path: String, offset: Long) =
        filesUi.previewWorkspaceFilePage(path, offset)
    internal fun workEventChangesForUi(sessionId: String) = runtime.work.workEventChangesForUi(sessionId)
    internal fun workArtifactFileChangesForUi(sessionId: String, paths: List<String>) =
        runtime.work.workArtifactFileChangesForUi(sessionId, paths)
    internal fun artifactRevisionForUi(sessionId: String) = workReadUi.artifactRevisionForUi(sessionId)
    internal fun refreshArtifactFilesForUi(sessionId: String, items: List<com.labteto.dshmobile.local.presentation.LocalArtifactUiItem>) = workReadUi.refreshArtifactFilesForUi(sessionId, items)
    internal fun inspectArtifactForUi(sessionId: String, item: com.labteto.dshmobile.local.presentation.LocalArtifactUiItem) = workReadUi.inspectArtifactForUi(sessionId, item)
    fun artifactsForUi(sessionId: String) = workReadUi.artifactsForUi(sessionId)
    fun historyPageForUi(sessionId: String, cursor: com.labteto.dshmobile.local.presentation.LocalWorkHistoryCursor?) =
        workReadUi.historyPageForUi(sessionId, cursor)

    fun artifactHistoryForUi(sessionId: String, eventLimit: Int) =
        workReadUi.artifactsForUi(sessionId, eventLimit)
    fun toolActivitiesForUi(sessionId: String) = workReadUi.toolActivitiesForUi(sessionId)
    fun toolEvidenceForUi(sessionId: String, callId: String, sequence: Long) =
        workReadUi.toolEvidenceForUi(sessionId, callId, sequence)
    internal fun requirementEvidenceForUi(sessionId: String) = workReadUi.requirementEvidenceForUi(sessionId)
    fun linkRequirementEvidenceForUi(
        sessionId: String, target: com.labteto.dshmobile.local.presentation.LocalRequirementUiTarget,
        artifact: com.labteto.dshmobile.local.presentation.LocalArtifactUiItem,
    ): Boolean {
        if (runtime.state.value.work.goal?.id != target.goalId) return false
        val prepared = runtime.work.prepareRequirementEvidenceForUi(sessionId, target.index, target.content, artifact) ?: return false
        return runtime.work.commitRequirementEvidenceForUi(prepared)
    }
    fun eventSequenceForUi(sessionId: String) = workReadUi.eventSequenceForUi(sessionId)
    /** Resolve the current binding before every team action; never reuse a stale job identity. */
    internal fun teamMemberOutput(jobId: String): String {
        val snapshot = teamUi.snapshot()
        val identity = snapshot.identity ?: return ""
        val member = snapshot.members.firstOrNull { it.jobId == jobId } ?: return ""
        return teamUi.readOutput(identity, member.id, member.jobId).message
    }

    private fun teamActionResult(result: com.labteto.dshmobile.uicontract.UiWorkTeamResult): LocalWorkUiActionResult {
        val accepted = result.receipt is com.labteto.dshmobile.uicontract.UiCommandReceipt.Accepted ||
            result.receipt is com.labteto.dshmobile.uicontract.UiCommandReceipt.Queued
        return LocalWorkUiActionResult(accepted, result.message)
    }

    internal suspend fun sendTeamMemberMessage(memberId: String, message: String): LocalWorkUiActionResult {
        val snapshot = teamUi.snapshot()
        val identity = snapshot.identity ?: return LocalWorkUiActionResult(false, "会话已变化")
        val member = snapshot.members.firstOrNull { it.id == memberId }
            ?: return LocalWorkUiActionResult(false, "团队成员已变化")
        return teamActionResult(teamUi.submit(
            com.labteto.dshmobile.uicontract.WorkTeamUiCommand.SendMessage(identity, memberId, member.jobId, message)
        ))
    }

    internal suspend fun stopTeamMember(memberId: String): LocalWorkUiActionResult {
        val snapshot = teamUi.snapshot()
        val identity = snapshot.identity ?: return LocalWorkUiActionResult(false, "会话已变化")
        val member = snapshot.members.firstOrNull { it.id == memberId }
            ?: return LocalWorkUiActionResult(false, "团队成员已变化")
        return teamActionResult(teamUi.submit(
            com.labteto.dshmobile.uicontract.WorkTeamUiCommand.StopMember(identity, memberId, member.jobId)
        ))
    }

    /** Standalone Agent actions use the same Work Agent UI contract as Team actions. */
    internal suspend fun controlAgent(
        agentId: String,
        operation: com.labteto.dshmobile.uicontract.UiWorkAgentOperation,
        text: String?,
    ): LocalWorkUiActionResult {
        val snapshot = teamUi.snapshot()
        val identity = snapshot.identity ?: return LocalWorkUiActionResult(false, "会话已变化")
        val agent = snapshot.agents.singleOrNull { it.id == agentId && !it.teamManaged }
            ?: return LocalWorkUiActionResult(false, "子智能体已变化，请刷新状态")
        val command = when (operation) {
            com.labteto.dshmobile.uicontract.UiWorkAgentOperation.INSPECT ->
                com.labteto.dshmobile.uicontract.WorkTeamUiCommand.InspectAgent(identity, agent.id)
            com.labteto.dshmobile.uicontract.UiWorkAgentOperation.SEND_MESSAGE ->
                com.labteto.dshmobile.uicontract.WorkTeamUiCommand.SendAgentMessage(identity, agent.id,
                    requireNotNull(text).takeIf(String::isNotBlank) ?: error("消息内容不能为空"))
            com.labteto.dshmobile.uicontract.UiWorkAgentOperation.INTERRUPT ->
                com.labteto.dshmobile.uicontract.WorkTeamUiCommand.InterruptAgent(identity, agent.id)
            com.labteto.dshmobile.uicontract.UiWorkAgentOperation.RESUME ->
                com.labteto.dshmobile.uicontract.WorkTeamUiCommand.ResumeAgent(identity, agent.id)
            com.labteto.dshmobile.uicontract.UiWorkAgentOperation.CLOSE ->
                com.labteto.dshmobile.uicontract.WorkTeamUiCommand.CloseAgent(identity, agent.id)
        }
        return teamActionResult(teamUi.submit(command))
    }

    internal suspend fun stopTeam(): LocalWorkUiActionResult {
        val snapshot = teamUi.snapshot()
        val identity = snapshot.identity ?: return LocalWorkUiActionResult(false, "会话已变化")
        return teamActionResult(teamUi.submit(
            com.labteto.dshmobile.uicontract.WorkTeamUiCommand.StopTeam(identity, snapshot.members.map { it.jobId }.toSet())
        ))
    }
    fun approve(callId: String) = runtime.work.answerApproval(callId, true)
    fun deny(callId: String) = runtime.work.answerApproval(callId, false)
    fun useDefaultApproval() = runtime.work.useDefaultApproval()
    fun enableAutoApproval() = runtime.work.enableAutoApproval()
    fun enableAutoApprovalForPending(callId: String) = runtime.work.enableAutoApprovalForPending(callId)
    fun enableDeviceApprovalLease(callId: String) = runtime.work.enableDeviceApprovalLease(callId)
    fun disableDeviceApprovalLease() = runtime.work.disableDeviceApprovalLease()
    fun disableAutoApproval() = runtime.work.disableAutoApproval()
    fun answerQuestion(callId: String, answer: String) = runtime.work.answerQuestion(callId, answer)
    fun cancelQuestion(callId: String) = runtime.work.cancelQuestion(callId)
    internal fun stop(identity: UiSessionIdentity?) {
        identity ?: return
        when (identity.mode) {
            UiConversationMode.CHAT -> appServer.chat.submit(ChatUiCommand.Stop(identity))
            UiConversationMode.WORK -> appServer.work.submit(WorkConversationUiCommand.Stop(identity))
        }
    }
    internal suspend fun searchWorkHandoff(
        sessionId: String, query: String, cursor: com.labteto.dshmobile.uicontract.UiMessageSearchCursor?,
    ) = sessionUi.searchHandoffMessages(sessionId, query, cursor)

    internal suspend fun loadWorkHandoffReferences(sessionId: String, ids: Set<String>) =
        sessionUi.handoffMessagesById(sessionId, ids)

    internal suspend fun saveWorkHandoffDocument(sourceSessionId: String, document: String) =
        filesUi.saveWorkHandoffDocument(sourceSessionId, document)

    internal fun workHandoffSummary(): String = runtime.session.currentHandoffSummary()
    internal fun createWorkContinuation(sourceSessionId: String, summary: String): Boolean {
        if (state.value.sessionId != sourceSessionId || state.value.usageMode != LocalUsageMode.CHAT) return false
        return runtime.session.createSession(
            mode = LocalConversationMode.CONTINUATION,
            usageMode = LocalUsageMode.WORK,
            handoffSummaryOverride = summary,
        )
    }
    fun newSession() = runtime.session.createSession(LocalConversationMode.INDEPENDENT, state.value.usageMode)
    fun createSession(mode: LocalConversationMode) = runtime.session.createSession(mode, state.value.usageMode)
    fun setPlanMode(enabled: Boolean) = runtime.work.setPlanMode(enabled)
    fun switchUsageMode(mode: LocalUsageMode) = runtime.session.switchUsageMode(mode)
    suspend fun configureChatPersona(profile: PersonaProfile): Result<Unit> = personaGalleryController.configureChatPersona(profile)
    fun undoChatPersonaCorrection(noticeId: Long, personaId: String, correction: String) {
        viewModelScope.launch {
            runtime.chat.undoChatPersonaCorrection(noticeId, personaId, correction)
        }
    }

    suspend fun autoFillChatPersona(current: PersonaProfile, description: String): Result<PersonaProfile> =
        chatModelAssistController.autoFillCurrentPersona(current, description)
    fun switchSession(sessionId: String, settled: CompletableDeferred<Unit>? = null) =
        runtime.session.switchSession(sessionId, settled)
    fun clearCredential() = runtime.model.clearCredential()
}
