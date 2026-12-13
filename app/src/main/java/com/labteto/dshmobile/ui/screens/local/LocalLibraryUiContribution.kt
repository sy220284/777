package com.labteto.dshmobile.ui.screens.local

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.labteto.dshmobile.local.chat.PersonaGalleryEntry
import com.labteto.dshmobile.local.feature.LocalFeatureModuleId
import com.labteto.dshmobile.local.presentation.LocalConversationSurfaceState
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun localLibraryFeatureUiContribution(
    gallery: List<PersonaGalleryEntry>,
    initialGalleryEntryId: String?,
    galleryEntryOpenVersion: Int,
    state: StateFlow<LocalConversationSurfaceState>,
    actions: LocalLibraryFeatureUiActions,
    onNewPersona: () -> Unit,
    onPopFeature: () -> Unit,
    onSwitchSession: (String, String) -> Boolean,
    onOpenArchive: (String) -> Boolean,
    onOpenFromDrawer: (LocalFeaturePage) -> Unit,
    onCloseDrawer: () -> Unit,
): LocalFeatureUiContribution {
    val surface by state.collectAsStateWithLifecycle()
    return LocalFeatureUiContribution(
        moduleId = LocalFeatureModuleId.LIBRARY,
        drawerActions = mapOf(
            LocalFeatureDrawerEntry.PERSONA_GALLERY to {
                onCloseDrawer()
                onOpenFromDrawer(LocalFeaturePage.PERSONA_GALLERY)
            },
            LocalFeatureDrawerEntry.DIARY to {
                onOpenFromDrawer(LocalFeaturePage.DIARY)
                onCloseDrawer()
            },
        ),
        backAction = { _, edge -> localFeatureProductBackAction(edge) },
        restorePage = ::localFeatureRestoreOwnedPage,
    ) { page ->
        when (page) {
            LocalFeaturePage.DIARY -> CharacterDiaryScreen(
                gallery = gallery,
                loadEntries = actions.diaryEntries,
                onCorrectEntry = actions.correctDiaryEntry,
                onDeactivateEntry = actions.deactivateDiaryEntry,
                onOpenSourceSession = { sessionId, messageId ->
                    onSwitchSession(sessionId, messageId)
                },
                onDismiss = onPopFeature,
            )
            LocalFeaturePage.PERSONA_GALLERY -> PersonaGalleryScreen(
                entries = gallery,
                initialEntryId = initialGalleryEntryId,
                entryOpenVersion = galleryEntryOpenVersion,
                presets = actions.personaPresets,
                workspacePath = surface.workspacePath,
                onReload = actions.reloadGallery,
                onHistory = actions.galleryHistory,
                onEditStoryDetails = actions.editGalleryStoryDetails,
                onRenameStory = actions.renameGalleryStory,
                onInspect = actions.inspectGalleryPersona,
                onApplySuggestions = actions.applyGallerySuggestions,
                onDelete = actions.deleteGalleryEntry,
                onDeleteStory = actions.deleteGalleryStory,
                onExport = actions.exportGalleryPersona,
                onImport = actions.importGalleryPersona,
                onInstallPreset = actions.installPersonaPreset,
                onSetPortrait = actions.setGalleryPortrait,
                onRemovePortrait = actions.removeGalleryPortrait,
                onOpenArchive = onOpenArchive,
                onCreate = onNewPersona,
                onDismiss = onPopFeature,
            )
            else -> error("Library received route owned by another feature: $page")
        }
    }
}
