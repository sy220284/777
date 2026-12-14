package com.labteto.dshmobile.ui.screens.local

import com.shenyan.designsystem.components.SyDivider
import com.shenyan.designsystem.foundation.SyMetric
import com.labteto.dshmobile.ui.components.FeatureBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.shenyan.designsystem.components.SyFlatSurface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.uicontract.UiMessageSnapshot
import com.labteto.dshmobile.uicontract.UiPersonaGalleryHistoryReceipt
import com.shenyan.designsystem.components.SyTextField
import com.labteto.dshmobile.uicontract.UiPersonaSuggestion
import com.labteto.dshmobile.local.chat.PersonaGalleryEntry
import com.labteto.dshmobile.local.chat.PersonaGalleryStory
import com.labteto.dshmobile.uicontract.UiPersonaInspection
import com.labteto.dshmobile.local.chat.PersonaPreset
import com.labteto.dshmobile.local.presentation.PERSONA_WORD_MIME
import com.labteto.dshmobile.local.chat.PersonaTransferDocument
import com.labteto.dshmobile.local.chat.PersonaTransferFormat
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.labteto.dshmobile.ui.shenyan.SyGlassCard
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.shenyan.designsystem.components.SySheetChoiceRow
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.shenyan.SyTopBar
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.rootSurface
import com.labteto.dshmobile.ui.theme.withReadingWeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PERSONA_GALLERY_UI_PREFS = "persona_gallery_ui"
private const val HIDDEN_PERSONA_PRESET_IDS = "hidden_persona_preset_ids"

@Composable
internal fun PersonaGalleryScreen(
    gallery: PersonaGalleryUiState,
    initialEntryId: String? = null,
    entryOpenVersion: Int = 0,
    presets: List<PersonaPreset>,
    workspacePath: String = "",
    onReload: suspend () -> Result<Unit>,
    onHistory: suspend (String, String, String?) -> UiPersonaGalleryHistoryReceipt,
    onEditStoryDetails: suspend (String, String, String, String) -> Result<Unit>,
    onRenameStory: suspend (String, String, String) -> Result<Unit>,
    onInspect: suspend (String, String?) -> Result<UiPersonaInspection>,
    onApplySuggestions: suspend (String, Long, List<UiPersonaSuggestion>) -> Result<Unit>,
    onDelete: suspend (String) -> Result<Unit>,
    onDeleteStory: suspend (String, String) -> Result<Unit>,
    onExport: suspend (String, PersonaTransferFormat) -> Result<PersonaTransferDocument>,
    onImport: suspend (ByteArray, String?, String?) -> Result<String>,
    onInstallPreset: suspend (String) -> Result<Unit>,
    onSetPortrait: suspend (String, android.net.Uri) -> Result<Unit>,
    onRemovePortrait: suspend (String) -> Result<Unit>,
    onOpenArchive: (String) -> Boolean,
    onCreate: () -> Unit,
    onDismiss: () -> Unit,
) {
    val entries = gallery.entries
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val galleryUiPrefs = remember(context) {
        context.getSharedPreferences(PERSONA_GALLERY_UI_PREFS, android.content.Context.MODE_PRIVATE)
    }
    var hiddenPresetIds by remember(galleryUiPrefs) {
        mutableStateOf(
            galleryUiPrefs.getStringSet(HIDDEN_PERSONA_PRESET_IDS, emptySet())
                .orEmpty()
                .toSet(),
        )
    }
    // New sidebar navigation owns its target; internal detail/list Back stays local.
    var selectedId by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(initialEntryId, entryOpenVersion)
    // Returning from a selected persona must restore the first gallery card immediately.
    // A fresh gallery entry may cascade once, but a detail -> list Back is not a new entry.
    var galleryCascadeSeen by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(initialEntryId != null, entryOpenVersion)
    val selected = entries.firstOrNull { it.id == selectedId }
    var selectedStoryId by com.labteto.dshmobile.ui.components.rememberNavigationEntryState<String?>(
        null, entryOpenVersion, selectedId,
    )
    val selectedStory = selected?.stories?.firstOrNull { it.id == selectedStoryId }
    var search by com.labteto.dshmobile.ui.components.rememberNavigationEntryState("", entryOpenVersion)
    var notes by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(selectedStory?.notes.orEmpty(), entryOpenVersion, selectedId, selectedStoryId, selectedStory?.notes)
    var storyStage by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(selectedStory?.chatContext?.storyStage.orEmpty(), entryOpenVersion, selectedId, selectedStoryId, selectedStory?.chatContext?.storyStage)
    var storyTitle by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(selectedStory?.title.orEmpty(), entryOpenVersion, selectedId, selectedStoryId, selectedStory?.title)
    var busy by remember { mutableStateOf(false) }
    var deletingCharacter by remember { mutableStateOf(false) }
    var deletingStory by remember(selectedStoryId) { mutableStateOf(false) }
    var pendingEntryDeleteId by remember { mutableStateOf<String?>(null) }
    var pendingPresetDeleteId by remember { mutableStateOf<String?>(null) }
    var showHistory by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(false, entryOpenVersion, selectedId, selectedStoryId)
    var error by remember { mutableStateOf<String?>(null) }
    var historyMessages by remember(selectedId, selectedStoryId, selectedStory?.updatedAt) { mutableStateOf(emptyList<UiMessageSnapshot>()) }
    var historyCursor by remember(selectedId, selectedStoryId, selectedStory?.updatedAt) { mutableStateOf<String?>(null) }
    var historyLoaded by remember(selectedId, selectedStoryId, selectedStory?.updatedAt) { mutableStateOf(false) }
    var historyLoading by remember(selectedId, selectedStoryId, selectedStory?.updatedAt) { mutableStateOf(false) }
    var historyError by remember(selectedId, selectedStoryId, selectedStory?.updatedAt) { mutableStateOf(false) }
    suspend fun loadHistory(cursor: String?) {
        val id = selectedId ?: return
        val storyId = selectedStoryId ?: return
        if (historyLoading || selectedStory?.id != storyId) return
        historyLoading = true
        historyError = false
        fun clearPage() {
            historyMessages = emptyList()
            historyCursor = null
            historyLoaded = false
        }
        try {
            val first = onHistory(id, storyId, cursor)
            val stale = first == UiPersonaGalleryHistoryReceipt.Stale
            // Never combine pages from different archive revisions, even if the retry fails.
            if (stale) clearPage()
            when (val result = if (stale) onHistory(id, storyId, null) else first) {
                is UiPersonaGalleryHistoryReceipt.Available -> {
                    historyMessages = if (cursor == null || stale) result.page.messages
                        else result.page.messages + historyMessages
                    historyCursor = result.page.olderCursor
                    historyLoaded = true
                }
                UiPersonaGalleryHistoryReceipt.Stale, UiPersonaGalleryHistoryReceipt.Missing -> {
                    clearPage()
                    historyError = true
                }
                is UiPersonaGalleryHistoryReceipt.Failed -> historyError = true
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            historyError = true
        } finally {
            historyLoading = false
        }
    }
    LaunchedEffect(showHistory, selectedId, selectedStoryId, selectedStory?.updatedAt) {
        if (showHistory && !historyLoaded && !historyLoading) loadHistory(null)
    }

    var notice by remember(selectedId, selectedStoryId) { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        // The reader owns the initial load; don't queue a duplicate or auto-retry a failure.
        if (gallery.status == GalleryReadStatus.READY) onReload()
    }
    var inspection by remember(selectedId, selectedStoryId, selected?.updatedAt) { mutableStateOf<UiPersonaInspection?>(null) }
    var inspecting by remember(selectedId, selectedStoryId, selected?.updatedAt) { mutableStateOf(false) }
    var showMoreActions by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(false, entryOpenVersion, selectedId, selectedStoryId)
    var showPortraitActions by remember(selectedId) { mutableStateOf(false) }
    var personaDesignSection by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(0, entryOpenVersion, selectedId)
    var showPersonaDetails by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(false, entryOpenVersion, selectedId)
    var editingStoryTitle by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(false, entryOpenVersion, selectedId, selectedStoryId)
    var awaitingImport by rememberSaveable { mutableStateOf(false) }
    var pendingExportDocument by remember { mutableStateOf<PersonaTransferDocument?>(null) }
    var showExportFormatDialog by remember { mutableStateOf(false) }
    var confirmDiscardStoryDraft by remember(selectedId, selectedStoryId) { mutableStateOf(false) }
    var portraitTargetId by remember { mutableStateOf<String?>(null) }
    val hasLocalStoryEdits = selectedStory?.let { story ->
        notes != story.notes || storyStage.trim() != story.chatContext.storyStage ||
            (editingStoryTitle && storyTitle.trim() != story.title)
    } == true
    val selectedSuggestionKeys = remember(selectedId, selectedStoryId, selected?.updatedAt) { mutableStateListOf<String>() }

    val saveFailedText = stringResource(R.string.persona_gallery_save_failed)
    val inspectFailedText = stringResource(R.string.persona_gallery_inspect_failed)
    val inspectionChangedText by rememberUpdatedState(stringResource(R.string.persona_gallery_inspection_changed))
    val archiveReadFailedText = stringResource(R.string.local_archived_session_failure)
    val appendFailedText = stringResource(R.string.persona_gallery_append_failed)
    val updateFailedText = stringResource(R.string.persona_gallery_update_failed)
    val deleteFailedText = stringResource(R.string.persona_gallery_delete_failed)
    val appendDoneText = stringResource(R.string.persona_gallery_append_done)
    val storySavedText = stringResource(R.string.persona_gallery_story_saved)
    val storyRenamedText = stringResource(R.string.persona_gallery_story_renamed)
    val saveEditsBeforeSwitchText = stringResource(R.string.persona_gallery_save_edits_before_switch)
    val exportFailedText = stringResource(R.string.persona_gallery_export_failed)
    val importFailedText = stringResource(R.string.persona_gallery_import_failed)
    val presetInstallFailedText = stringResource(R.string.persona_gallery_preset_install_failed)
    val portraitSaveFailedText = stringResource(R.string.persona_gallery_portrait_save_failed)

    fun writePendingExport(uri: android.net.Uri?) {
        val document = pendingExportDocument
        pendingExportDocument = null
        if (document == null) {
            if (uri != null) error = exportFailedText
            return
        }
        if (uri == null) {
            busy = false
            return
        }
        scope.launch {
            try {
                runSuspendResult {
                    withContext(Dispatchers.IO) {
                        document.writeExportTarget { context.contentResolver.openOutputStream(uri, "w") }
                    }
                }.onFailure { error = exportFailedText }
            } finally {
                busy = false
            }
        }
    }

    val exportJsonDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(PersonaTransferFormat.JSON.mimeType),
        onResult = ::writePendingExport,
    )
    val exportMarkdownDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(PersonaTransferFormat.MARKDOWN.mimeType),
        onResult = ::writePendingExport,
    )
    val exportWordDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(PersonaTransferFormat.WORD.mimeType),
        onResult = ::writePendingExport,
    )

    fun requestExport(entry: PersonaGalleryEntry, format: PersonaTransferFormat) {
        if (busy || pendingExportDocument != null) return
        showExportFormatDialog = false
        busy = true
        error = null
        scope.launch {
            var launched = false
            try {
                runSuspendResult {
                    val document = onExport(entry.id, format).getOrThrow()
                    currentCoroutineContext().ensureActive()
                    check(document.format == format)
                    pendingExportDocument = document
                    val fileName = personaExportFileName(entry.persona.name, format)
                    when (format) {
                        PersonaTransferFormat.JSON -> exportJsonDocument.launch(fileName)
                        PersonaTransferFormat.MARKDOWN -> exportMarkdownDocument.launch(fileName)
                        PersonaTransferFormat.WORD -> exportWordDocument.launch(fileName)
                    }
                    launched = true
                }.onFailure { error = it.message ?: exportFailedText }
            } finally {
                if (!launched) {
                    pendingExportDocument = null
                    busy = false
                }
            }
        }
    }

    val importDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (!awaitingImport) return@rememberLauncherForActivityResult
        awaitingImport = false
        if (uri == null) {
            busy = false
            return@rememberLauncherForActivityResult
        }
        busy = true
        error = null
        scope.launch {
            try {
                runSuspendResult {
                    val document = withContext(Dispatchers.IO) { readPersonaShareDocument(context, uri) }
                    val importedId = onImport(document.bytes, document.fileName, document.mimeType).getOrThrow()
                    currentCoroutineContext().ensureActive()
                    selectedId = importedId
                    selectedStoryId = null
                }.onFailure { error = it.message ?: importFailedText }
            } finally {
                busy = false
            }
        }
    }

    fun requestImport() {
        if (busy || awaitingImport) return
        busy = true
        awaitingImport = true
        error = null
        try {
            importDocument.launch(arrayOf("application/json", "text/plain", "text/markdown", PERSONA_WORD_MIME))
        } catch (_: Exception) {
            awaitingImport = false
            busy = false
            error = importFailedText
        }
    }

    val portraitPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val targetId = portraitTargetId
        portraitTargetId = null
        if (uri != null && targetId != null) {
            busy = true
            error = null
            scope.launch {
                onSetPortrait(targetId, uri)
                    .onFailure { error = it.message ?: portraitSaveFailedText }
                busy = false
            }
        }
    }

    LaunchedEffect(selectedId, selected?.stories) {
        val entry = selected ?: return@LaunchedEffect
        if (entry.stories.none { it.id == selectedStoryId }) {
            selectedStoryId = entry.stories.maxByOrNull(PersonaGalleryStory::updatedAt)?.id
        }
    }

    fun navigateBack() {
        if (busy || inspecting) return
        if (selected == null) {
            onDismiss()
        } else if (hasLocalStoryEdits) {
            confirmDiscardStoryDraft = true
        } else {
            galleryCascadeSeen = true
            selectedId = null
            selectedStoryId = null
            deletingCharacter = false
            error = null
            notice = null
        }
    }

    // The host animates root Back. Only a detail or pending operation intercepts it.
    FeatureBackHandler(enabled = selected != null || busy || inspecting, onBack = ::navigateBack)

    if (confirmDiscardStoryDraft && selected != null) {
        SyDialog(
            title = stringResource(R.string.persona_gallery_discard_draft_title),
            onDismiss = { confirmDiscardStoryDraft = false },
        ) {
            Text(stringResource(R.string.persona_gallery_discard_draft_body))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SyButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = { confirmDiscardStoryDraft = false },
                    variant = SyButtonVariant.Ghost,
                    modifier = Modifier.weight(1f),
                )
                SyButton(
                    text = stringResource(R.string.persona_gallery_discard_draft_confirm),
                    onClick = {
                        confirmDiscardStoryDraft = false
                        selectedId = null
                        selectedStoryId = null
                        deletingCharacter = false
                        error = null
                        notice = null
                    },
                    variant = SyButtonVariant.Danger,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    presets.firstOrNull { it.id == pendingPresetDeleteId }?.let { pending ->
        DeletePresetConfirmDialog(
            preset = pending,
            onCancel = { pendingPresetDeleteId = null },
            onConfirm = {
                val updated = hiddenPresetIds + pending.id
                hiddenPresetIds = updated
                galleryUiPrefs.edit()
                    .putStringSet(HIDDEN_PERSONA_PRESET_IDS, updated)
                    .apply()
                pendingPresetDeleteId = null
            },
        )
    }

    if (showExportFormatDialog && selected != null) {
        SyResponsiveSheet(
            title = stringResource(R.string.persona_gallery_export_format_title),
            onDismiss = { showExportFormatDialog = false },
            seamlessBackground = true,
        ) {
            Text(
                stringResource(R.string.persona_gallery_export_format_hint),
                style = SyType.small13.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
            )
            SyButton(
                text = stringResource(R.string.persona_gallery_export_json),
                onClick = { requestExport(selected, PersonaTransferFormat.JSON) },
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
            )
            SyButton(
                text = stringResource(R.string.persona_gallery_export_markdown),
                onClick = { requestExport(selected, PersonaTransferFormat.MARKDOWN) },
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
                variant = SyButtonVariant.Outline,
            )
            SyButton(
                text = stringResource(R.string.persona_gallery_export_word),
                onClick = { requestExport(selected, PersonaTransferFormat.WORD) },
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
                variant = SyButtonVariant.Outline,
            )
        }
    }

    fun dismissMoreActions() {
        showMoreActions = false
        editingStoryTitle = false
        storyTitle = selectedStory?.title.orEmpty()
        deletingStory = false
        deletingCharacter = false
    }

    if (showMoreActions && selected != null) {
        SyResponsiveSheet(
            title = stringResource(R.string.persona_gallery_more_actions),
            subtitle = selected.persona.name,
            onDismiss = ::dismissMoreActions,
            seamlessBackground = true,
            dismissEnabled = !busy && !inspecting,
            scrollable = true,
            footer = {
                SyButton(
                    text = stringResource(R.string.persona_gallery_cancel),
                    onClick = ::dismissMoreActions,
                    variant = SyButtonVariant.Ghost,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy && !inspecting,
                )
            },
        ) {
            selectedStory?.let { story ->
                Text(
                    stringResource(R.string.persona_gallery_current_story_actions, story.title),
                    style = SyType.small13.withReadingWeight(),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                )
                if (editingStoryTitle) {
                    SyTextField(
                        value = storyTitle,
                        onValueChange = { storyTitle = it },
                        label = { Text(stringResource(R.string.persona_gallery_story_title_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("personaGalleryStoryTitleInput"),
                        enabled = !busy,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SyButton(
                            text = stringResource(R.string.persona_gallery_cancel),
                            onClick = {
                                storyTitle = story.title
                                editingStoryTitle = false
                            },
                            variant = SyButtonVariant.Ghost,
                            modifier = Modifier.weight(1f),
                            enabled = !busy,
                        )
                        SyButton(
                            text = stringResource(R.string.persona_gallery_save_story_title),
                            onClick = {
                                busy = true
                                scope.launch {
                                    onRenameStory(selected.id, story.id, storyTitle)
                                        .onSuccess {
                                            notice = storyRenamedText
                                            editingStoryTitle = false
                                        }
                                        .onFailure { error = it.message ?: updateFailedText }
                                    busy = false
                                }
                            },
                            modifier = Modifier.weight(1f),
                            enabled = !busy &&
                                storyTitle.trim().isNotBlank() &&
                                storyTitle.trim() != story.title,
                        )
                    }
                } else {
                    SySheetChoiceRow(
                        title = stringResource(R.string.persona_gallery_rename_story),
                        icon = FeatherIcons.Edit3,
                        onClick = { editingStoryTitle = true },
                        enabled = !busy && !inspecting,
                    )
                }
            }

            Text(
                stringResource(R.string.persona_gallery_persona_actions),
                style = SyType.small13.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
            )
            SySheetChoiceRow(
                title = stringResource(R.string.persona_gallery_view_profile),
                icon = FeatherIcons.User,
                onClick = { dismissMoreActions(); showPersonaDetails = true },
                enabled = !busy && !inspecting,
            )
            selectedStory?.let { story ->
                SySheetChoiceRow(
                    title = if (inspecting) {
                        stringResource(R.string.persona_gallery_inspecting)
                    } else {
                        stringResource(R.string.persona_gallery_inspect)
                    },
                    onClick = {
                        dismissMoreActions()
                        personaDesignSection = 3
                        showHistory = false
                        inspecting = true
                        inspection = null
                        error = null
                        notice = null
                        selectedSuggestionKeys.clear()
                        scope.launch {
                            onInspect(selected.id, story.id)
                                .onSuccess { result ->
                                    if (result.matchesArchive(selected)) inspection = result
                                    else error = inspectionChangedText
                                }
                                .onFailure { error = it.message ?: inspectFailedText }
                            inspecting = false
                        }
                    },
                    icon = FeatherIcons.CheckSquare,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy && !inspecting,
                )
            }
            SySheetChoiceRow(
                title = stringResource(R.string.persona_gallery_portrait_actions_title),
                icon = FeatherIcons.Image,
                onClick = { dismissMoreActions(); showPortraitActions = true },
                enabled = !busy && !inspecting,
            )
            SySheetChoiceRow(
                title = stringResource(R.string.persona_gallery_export_file),
                icon = FeatherIcons.Download,
                onClick = { dismissMoreActions(); showExportFormatDialog = true; error = null },
                enabled = !busy && !inspecting,
            )
            SyDivider(color = com.shenyan.designsystem.foundation.LocalSyColors.current.border)
            selectedStory?.let { story ->
                if (deletingStory) {
                    SyGlassCard {
                        Text(
                            stringResource(R.string.persona_gallery_delete_story_confirm, story.title),
                            style = SyType.small13.withReadingWeight(),
                            color = com.shenyan.designsystem.foundation.LocalSyColors.current.dangerInk,
                        )
                        Text(
                            stringResource(R.string.persona_gallery_delete_story_hint),
                            style = SyType.caption11.withReadingWeight(),
                            color = com.shenyan.designsystem.foundation.LocalSyColors.current.textTertiary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SyButton(
                                text = stringResource(R.string.persona_gallery_cancel),
                                onClick = { deletingStory = false },
                                variant = SyButtonVariant.Ghost,
                                modifier = Modifier.weight(1f),
                            )
                            SyButton(
                                text = stringResource(R.string.persona_gallery_confirm_delete),
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        onDeleteStory(selected.id, story.id)
                                            .onSuccess {
                                                selectedStoryId = null
                                                deletingStory = false
                                                showMoreActions = false
                                            }
                                            .onFailure { error = it.message ?: deleteFailedText }
                                        busy = false
                                    }
                                },
                                variant = SyButtonVariant.Danger,
                                modifier = Modifier.weight(1f),
                                enabled = !busy,
                            )
                        }
                    }
                } else {
                    SySheetChoiceRow(
                        title = stringResource(R.string.persona_gallery_delete_story),
                        icon = FeatherIcons.Trash2,
                        danger = true,
                        onClick = { deletingCharacter = false; deletingStory = true },
                        enabled = !busy && !inspecting && !hasLocalStoryEdits,
                    )
                }
            }
            if (deletingCharacter) {
                DeleteCharacterConfirm(
                    entry = selected,
                    busy = busy,
                    onCancel = { deletingCharacter = false },
                    onConfirm = {
                        busy = true
                        error = null
                        scope.launch {
                            onDelete(selected.id)
                                .onSuccess { selectedId = null; selectedStoryId = null; dismissMoreActions() }
                                .onFailure { error = it.message ?: deleteFailedText }
                            busy = false
                        }
                    },
                )
            } else {
                SySheetChoiceRow(
                    title = stringResource(R.string.persona_gallery_delete),
                    icon = FeatherIcons.Trash2,
                    danger = true,
                    enabled = !busy && !inspecting && !hasLocalStoryEdits,
                    onClick = { deletingStory = false; deletingCharacter = true },
                )
            }
            error?.let { Text(it, style = SyType.small13.withReadingWeight(), color = com.shenyan.designsystem.foundation.LocalSyColors.current.dangerInk) }
        }
    }
    if (showPersonaDetails && selected != null) {
        SyResponsiveSheet(
            title = stringResource(R.string.persona_gallery_view_profile),
            onDismiss = { showPersonaDetails = false },
            scrollable = true,
            seamlessBackground = true,
        ) {
            PersonaDetails(selected.persona)
        }
    }
    if (showPortraitActions && selected != null) {
        SyResponsiveSheet(
            title = stringResource(R.string.persona_gallery_portrait_actions_title),
            onDismiss = { showPortraitActions = false },
            seamlessBackground = true,
            dismissEnabled = !busy,
        ) {
            SySheetChoiceRow(
                title = stringResource(R.string.persona_gallery_portrait_replace),
                icon = FeatherIcons.Image,
                onClick = {
                    showPortraitActions = false
                    portraitTargetId = selected.id
                    portraitPicker.launch(arrayOf("image/*"))
                },
                enabled = !busy,
            )
            if (selected.portraitPath.isNotBlank()) {
                SySheetChoiceRow(
                    title = stringResource(R.string.persona_gallery_portrait_remove),
                    icon = FeatherIcons.Trash2,
                    danger = true,
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            onRemovePortrait(selected.id)
                                .onSuccess { showPortraitActions = false }
                                .onFailure { error = it.message ?: portraitSaveFailedText }
                            busy = false
                        }
                    },
                    enabled = !busy,
                )
            }
            error?.let { Text(it, style = SyType.small13.withReadingWeight(), color = com.shenyan.designsystem.foundation.LocalSyColors.current.dangerInk) }
        }
    }

    SyFlatSurface(
        modifier = Modifier.fillMaxSize(),
        color = com.shenyan.designsystem.foundation.LocalSyColors.current.rootSurface(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
        ) {
            SyTopBar(
                title = if (selected == null) stringResource(R.string.persona_gallery_title) else stringResource(R.string.persona_gallery_detail_title),
                onBack = ::navigateBack,
                backContentDescription = stringResource(R.string.common_back),
                actionIcon = if (selected != null) FeatherIcons.MoreVertical else null,
                actionContentDescription = stringResource(R.string.persona_gallery_more_actions),
                actionEnabled = !busy && !inspecting,
                onAction = if (selected != null) ({ showMoreActions = true }) else null,
                largeTitle = selected == null,
            )
            GalleryReadFeedback(gallery, onReload)
            if (!gallery.hasContentOrConfirmedEmpty) return@Column
            if (selected == null) {
                PersonaGalleryOverviewV3(
                    entries = entries,
                    presets = presets,
                    hiddenPresetIds = hiddenPresetIds,
                    busy = busy,
                    errorMessage = error,
                    animateCards = !galleryCascadeSeen,
                    onSelectEntry = { id ->
                        galleryCascadeSeen = true
                        selectedId = id
                        selectedStoryId = null
                        error = null
                        notice = null
                    },
                    onCreate = onCreate,
                    onImport = ::requestImport,
                    onInstallPreset = { presetId ->
                        busy = true
                        error = null
                        notice = null
                        scope.launch {
                            onInstallPreset(presetId)
                                .onFailure { error = it.message ?: presetInstallFailedText }
                            busy = false
                        }
                    },
                    onRequestHidePreset = { presetId ->
                        pendingPresetDeleteId = presetId
                        error = null
                    },
                    onDeleteSelected = { ids ->
                        var firstFailure: Throwable? = null
                        ids.forEach { id ->
                            onDelete(id).exceptionOrNull()?.let { failure ->
                                if (firstFailure == null) firstFailure = failure
                            }
                        }
                        firstFailure?.let { Result.failure(it) } ?: Result.success(Unit)
                    },
                    modifier = Modifier.weight(1f),
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapMd),
                    verticalArrangement = Arrangement.spacedBy(SyMetric.gapLg),
                ) {
                    val totalDialogue = selected.totalDialogueCount()
                    val relationSummary = stringResource(
                        R.string.persona_gallery_character_summary,
                        selected.stories.size,
                        totalDialogue,
                    )
                    FluidPersonaIdentity(
                        entry = selected, subtitle = relationSummary, enabled = !busy && !inspecting,
                        onPortrait = {
                            if (selected.portraitPath.isBlank()) {
                                portraitTargetId = selected.id
                                portraitPicker.launch(arrayOf("image/*"))
                            } else showPortraitActions = true
                        },
                    )
                    FluidSectionNavigation(
                        labels = listOf(R.string.fluid_persona_relationship, R.string.fluid_persona_events,
                            R.string.fluid_persona_memories, R.string.fluid_persona_settings).map { stringResource(it) },
                        selected = personaDesignSection, onSelect = { personaDesignSection = it },
                        tag = "personaDesignSection",
                    )
                    if (selected.stories.size > 1 && personaDesignSection != 3) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
                            selected.stories.sortedByDescending(PersonaGalleryStory::updatedAt).forEach { story ->
                                SyButton(story.title.ifBlank { stringResource(R.string.persona_gallery_untitled_story) }, {
                                    if (!hasLocalStoryEdits || story.id == selectedStoryId) selectedStoryId = story.id
                                    else error = saveEditsBeforeSwitchText
                                }, enabled = !busy && !inspecting,
                                    variant = if (story.id == selectedStoryId) SyButtonVariant.Primary else SyButtonVariant.Ghost)
                            }
                        }
                    }
                    selectedStory?.let { story ->
                        GalleryArchiveSection(
                            entry = selected,
                            story = story,
                            showHistory = showHistory,
                            onToggleHistory = { showHistory = !showHistory },
                            history = historyMessages,
                            workspacePath = workspacePath,
                            hasOlderHistory = historyCursor != null,
                            onMoreHistory = { historyCursor?.let { cursor -> scope.launch { loadHistory(cursor) } } },
                            historyLoading = historyLoading,
                            historyLoaded = historyLoaded,
                            historyError = historyError,
                            busy = busy || inspecting,
                            onOpenArchive = story.archiveSourceId()?.let { source ->
                                {
                                    if (hasLocalStoryEdits) error = saveEditsBeforeSwitchText
                                    else if (!onOpenArchive(source)) {
                                        error = archiveReadFailedText
                                    }
                                }
                            },
                        )
                    }
                    if (personaDesignSection != 3) {
                        FluidSectionSwap(personaDesignSection) { section ->
                            FluidPersonaStorySection(selectedStory, section)
                        }
                    }

                    notice?.let {
                        SyFlatSurface(
                            color = com.shenyan.designsystem.foundation.LocalSyColors.current.lilac.copy(alpha = .18f),
                            shape = SyShapes.block,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                it,
                                style = SyType.small13.withReadingWeight(),
                                color = com.shenyan.designsystem.foundation.LocalSyColors.current.text,
                                modifier = Modifier.padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapMd),
                            )
                        }
                    }

                    if (personaDesignSection == 3) {
                        SyButton(stringResource(R.string.persona_gallery_view_profile),
                            { showPersonaDetails = true }, modifier = Modifier.fillMaxWidth(),
                            variant = SyButtonVariant.Outline)
                    Text(
                        stringResource(R.string.persona_gallery_storylines_title),
                        style = SyType.std14Strong.withReadingWeight(),
                        color = com.shenyan.designsystem.foundation.LocalSyColors.current.text,
                    )
                    if (selected.stories.isEmpty()) {
                        Text(
                            stringResource(R.string.persona_gallery_storylines_empty),
                            style = SyType.small13.withReadingWeight(),
                            color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                            modifier = Modifier.padding(vertical = SyMetric.gapMd),
                        )
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
                        ) {
                            selected.stories.sortedByDescending(PersonaGalleryStory::updatedAt).forEach { story ->
                                GalleryStoryCard(
                                    story = story,
                                    selected = story.id == selectedStoryId,
                                    onClick = {
                                        if (busy || inspecting) return@GalleryStoryCard
                                        if (hasLocalStoryEdits && story.id != selectedStoryId) {
                                            error = saveEditsBeforeSwitchText
                                        } else {
                                            selectedStoryId = story.id
                                            error = null
                                            notice = null
                                        }
                                    },
                                )
                            }
                        }
                    }

                    if (inspecting) {
                        Text(
                            stringResource(R.string.persona_gallery_inspecting),
                            style = SyType.small13.withReadingWeight(),
                            color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                        )
                    }
                    selectedStory?.let { story ->
                        StoryDetailSection(
                            entry = selected,
                            story = story,
                            notes = notes,
                            onNotesChange = { notes = it },
                            busy = busy || inspecting,
                        )

                        SyTextField(
                            value = storyStage,
                            onValueChange = { storyStage = it.take(160) },
                            label = { Text(stringResource(R.string.persona_v4_story_stage_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("personaGalleryStoryStageInput"),
                            enabled = !busy && !inspecting,
                        )
                        Text(
                            stringResource(R.string.persona_v4_story_stage_hint),
                            style = SyType.small13.withReadingWeight(),
                            color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                        )
                        val savedKnowledgePath = story.chatContext.unlockedStoryStages
                            .ifEmpty {
                                story.chatContext.storyStage.takeIf(String::isNotBlank)?.let { listOf(it) }
                                    .orEmpty()
                            }
                        if (savedKnowledgePath.isNotEmpty()) {
                            Text(
                                stringResource(
                                    R.string.persona_vnext_saved_stage_path,
                                    savedKnowledgePath.joinToString(" → "),
                                ),
                                style = SyType.small13.withReadingWeight(),
                                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                            )
                        }
                        // Let people reuse real stage IDs already present in facts and lore.
                        // Typing an unfamiliar technical identifier should not be required.
                        val stageChoices = (selected.persona.facts.map { it.temporalScope } +
                            selected.persona.loreEntries.map { it.temporalScope })
                            .map(String::trim).filter(String::isNotBlank).distinct().take(12)
                        if (stageChoices.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
                            ) {
                                stageChoices.forEach { availableStage ->
                                    SyButton(
                                        text = availableStage,
                                        onClick = { storyStage = availableStage },
                                        variant = if (storyStage.trim() == availableStage) {
                                            SyButtonVariant.Primary
                                        } else SyButtonVariant.Ghost,
                                        enabled = !busy && !inspecting,
                                    )
                                }
                            }
                        }

                        if (notes != story.notes || storyStage.trim() != story.chatContext.storyStage) {
                            SyButton(
                                text = stringResource(R.string.persona_gallery_save_story),
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        onEditStoryDetails(selected.id, story.id, notes, storyStage)
                                            .onSuccess { notice = storySavedText }
                                            .onFailure { error = it.message ?: saveFailedText }
                                        busy = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !busy,
                            )
                        }

                        inspection?.let { result ->
                            PersonaInspectionPanel(
                                result = result,
                                selectedKeys = selectedSuggestionKeys,
                                onToggle = { suggestion ->
                                    val key = suggestionKey(suggestion)
                                    if (key in selectedSuggestionKeys) selectedSuggestionKeys.remove(key)
                                    else selectedSuggestionKeys.add(key)
                                },
                            )
                            if (result.suggestions.isNotEmpty()) {
                                val chosen = result.suggestions.filter { suggestionKey(it) in selectedSuggestionKeys }
                                SyButton(
                                    text = stringResource(R.string.persona_gallery_append_selected, chosen.size),
                                    onClick = {
                                        busy = true
                                        error = null
                                        scope.launch {
                                            onApplySuggestions(result.galleryId, result.revision, chosen)
                                                .onSuccess {
                                                    inspection = null
                                                    selectedSuggestionKeys.clear()
                                                    notice = appendDoneText
                                                }
                                                .onFailure { error = it.message ?: appendFailedText }
                                            busy = false
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = chosen.isNotEmpty() && !busy,
                                )
                            }
                        }

                    }
                    }

                }
                if (gallery.status == GalleryReadStatus.READY) SyButton(
                    text = stringResource(R.string.persona_gallery_retry_read),
                    variant = SyButtonVariant.Ghost,
                    enabled = !busy && !inspecting,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                onReload().onSuccess { error = null }
                            } finally { busy = false }
                        }
                    },
                )
                error?.let {
                    Text(
                        it,
                        style = SyType.small13.withReadingWeight(),
                        color = com.shenyan.designsystem.foundation.LocalSyColors.current.dangerInk,
                        modifier = Modifier.padding(top = SyMetric.gapMd),
                    )
                }
            }
        }
    }
}

/** The chosen destination is the only write target; a failure must not reopen or replay it. */
internal suspend fun PersonaTransferDocument.writeExportTarget(open: () -> java.io.OutputStream?) {
    currentCoroutineContext().ensureActive()
    checkNotNull(open()).use { it.write(bytes) }
}
