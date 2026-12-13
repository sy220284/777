package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.text.selection.SelectionContainer
import com.labteto.dshmobile.uicontract.UiMessageSnapshot
import com.labteto.dshmobile.uicontract.UiMessageRole
import com.labteto.dshmobile.uicontract.UiMessageContentBlock
import com.labteto.dshmobile.local.session.LocalMessageBlock
import com.labteto.dshmobile.local.session.LocalMessageMediaSource
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.SyMetric
import com.shenyan.designsystem.components.SyMaterialFrame
import com.shenyan.designsystem.components.SyMaterialTier
import com.shenyan.designsystem.components.SyMaterialSurface
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.shenyan.designsystem.components.SyCheckboxControl
import android.provider.OpenableColumns
import java.io.File
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.shenyan.designsystem.components.SyTextField
import com.labteto.dshmobile.uicontract.UiPersonaSuggestion
import com.labteto.dshmobile.local.chat.PersonaGalleryEntry
import com.labteto.dshmobile.local.chat.PersonaGalleryStory
import com.labteto.dshmobile.uicontract.UiPersonaInspection
import com.labteto.dshmobile.local.chat.PersonaPreset
import com.labteto.dshmobile.local.chat.PersonaProfile
import com.labteto.dshmobile.local.presentation.MAX_PERSONA_TRANSFER_BYTES
import com.labteto.dshmobile.local.chat.PersonaTransferFormat
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyGlassCard
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight

internal fun personaExportFileName(
    name: String,
    format: PersonaTransferFormat,
): String {
    val safe = name.trim()
        .replace(Regex("""[\\/:*?"<>|]"""), "_")
        .take(48)
        .ifBlank { "persona" }
    return "$safe.persona.${format.extension}"
}

internal data class PersonaImportDocument(
    val bytes: ByteArray,
    val fileName: String?,
    val mimeType: String?,
)

internal fun readPersonaShareDocument(
    context: android.content.Context,
    uri: android.net.Uri,
): PersonaImportDocument {
    val resolver = context.contentResolver
    val fileName = resolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null,
    )?.use { cursor ->
        val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
    }
    val input = resolver.openInputStream(uri) ?: error(context.getString(R.string.persona_gallery_import_failed))
    val bytes = input.use { stream ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8_192)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            output.write(buffer, 0, count)
            require(output.size() <= MAX_PERSONA_TRANSFER_BYTES) {
                "人物导入文件超过 16 MB"
            }
        }
        output.toByteArray()
    }
    return PersonaImportDocument(
        bytes = bytes,
        fileName = fileName,
        mimeType = resolver.getType(uri),
    )
}

@Composable
internal fun DeletePresetConfirmDialog(
    preset: PersonaPreset,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    SyDialog(
        title = stringResource(R.string.persona_gallery_preset_delete_title),
        onDismiss = onCancel,
    ) {
        Text(
            stringResource(R.string.persona_gallery_preset_delete_confirm, preset.persona.name),
            style = SyType.small13.withReadingWeight(),
            color = com.shenyan.designsystem.foundation.LocalSyColors.current.text,
        )
        Text(
            stringResource(R.string.persona_gallery_preset_delete_hint),
            style = SyType.caption11.withReadingWeight(),
            color = com.shenyan.designsystem.foundation.LocalSyColors.current.textTertiary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SyButton(
                text = stringResource(R.string.persona_gallery_cancel),
                onClick = onCancel,
                variant = SyButtonVariant.Ghost,
                modifier = Modifier.weight(1f),
            )
            SyButton(
                text = stringResource(R.string.persona_gallery_confirm_delete),
                onClick = onConfirm,
                variant = SyButtonVariant.Danger,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun DeleteCharacterConfirm(
    entry: PersonaGalleryEntry,
    busy: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    SyGlassCard {
        Text(
            stringResource(
                R.string.persona_gallery_delete_saved_confirm,
                entry.persona.name,
                entry.totalDialogueCount(),
            ),
            style = SyType.small13.withReadingWeight(),
            color = com.shenyan.designsystem.foundation.LocalSyColors.current.dangerInk,
        )
        Text(
            stringResource(R.string.persona_gallery_delete_saved_hint),
            style = SyType.caption11.withReadingWeight(),
            color = com.shenyan.designsystem.foundation.LocalSyColors.current.textTertiary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SyButton(
                text = stringResource(R.string.persona_gallery_cancel),
                onClick = onCancel,
                variant = SyButtonVariant.Ghost,
                modifier = Modifier.weight(1f),
                enabled = !busy,
            )
            SyButton(
                text = stringResource(R.string.persona_gallery_confirm_delete),
                onClick = onConfirm,
                variant = SyButtonVariant.Danger,
                modifier = Modifier.weight(1f),
                enabled = !busy,
            )
        }
    }
}

/** Imported and merged stories need not identify a unique local source. Never guess one. */
internal fun PersonaGalleryStory.archiveSourceId(): String? =
    sourceSessionIds.filter(String::isNotBlank).distinct().singleOrNull()

internal fun UiPersonaInspection.matchesArchive(entry: PersonaGalleryEntry): Boolean =
    galleryId == entry.id && revision == entry.updatedAt

@Composable
internal fun GalleryArchiveSection(
    entry: PersonaGalleryEntry,
    story: PersonaGalleryStory,
    showHistory: Boolean,
    onToggleHistory: () -> Unit,
    history: List<UiMessageSnapshot>,
    workspacePath: String,
    hasOlderHistory: Boolean,
    onMoreHistory: () -> Unit,
    historyLoading: Boolean,
    historyLoaded: Boolean,
    historyError: Boolean = false,
    busy: Boolean,
    onOpenArchive: (() -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            story.title.ifBlank { stringResource(R.string.persona_gallery_untitled_story) },
            modifier = Modifier.weight(1f),
            style = SyType.std14Strong.withReadingWeight(),
            color = com.shenyan.designsystem.foundation.LocalSyColors.current.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        SyButton(
            text = stringResource(
                if (showHistory) R.string.persona_gallery_history_hide
                else R.string.persona_gallery_history_show,
            ),
            onClick = onToggleHistory,
            variant = SyButtonVariant.Ghost,
            size = SyButtonSize.Small,
            enabled = !busy,
        )
    }

    if (showHistory) {
        SyMaterialFrame(
            modifier = Modifier.fillMaxWidth(),
            tier = SyMaterialTier.L3_CARD,
            horizontalPadding = SyMetric.gapMd,
            verticalPadding = SyMetric.gapMd,
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    FeatherIcons.Clock,
                    contentDescription = null,
                    tint = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.persona_gallery_archived_dialogue),
                    style = SyType.std14.withReadingWeight(),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.text,
                )
            }
            if (onOpenArchive != null) {
                SyButton(
                    text = stringResource(R.string.persona_gallery_open_archive),
                    onClick = onOpenArchive,
                    variant = SyButtonVariant.Ghost,
                    enabled = !busy,
                )
            }
            val dialogue = history.filter { it.role == UiMessageRole.USER || it.role == UiMessageRole.ASSISTANT }
            if (historyError || historyLoading || (historyLoaded && dialogue.isEmpty())) {
                Text(
                    text = stringResource(
                        when {
                            historyError -> R.string.persona_gallery_history_failed
                            historyLoading -> R.string.persona_gallery_history_loading
                            else -> R.string.persona_gallery_history_empty
                        },
                    ),
                    style = SyType.small13.withReadingWeight(),
                    color = if (historyError) LocalSyColors.current.dangerInk else LocalSyColors.current.textSecondary,
                )
            }
            dialogue.forEach { line ->
                ArchivedDialogueRow(line, entry.persona.name, workspacePath)
            }
            if (hasOlderHistory) {
                SyButton(
                    text = stringResource(R.string.persona_gallery_older_dialogue),
                    onClick = onMoreHistory,
                    modifier = Modifier.fillMaxWidth(),
                    variant = SyButtonVariant.Ghost,
                    enabled = !busy && !historyLoading,
                )
            }
        }
    }
}

@Composable
internal fun StoryDetailSection(
    entry: PersonaGalleryEntry,
    story: PersonaGalleryStory,
    notes: String,
    onNotesChange: (String) -> Unit,
    busy: Boolean,
) {
    if (story.chatState.updatedAt > 0L) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = SyMetric.gapSm),
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
        ) {
            Text(
                stringResource(R.string.persona_gallery_story_relation),
                style = SyType.std14Strong.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.text,
            )
            Text(
                stringResource(R.string.persona_gallery_current_relation, story.chatState.relationshipState),
                style = SyType.small13.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
            )
            story.chatState.currentFocus.takeIf(String::isNotBlank)?.let { focus ->
                Text(focus, style = SyType.small13.withReadingWeight(), color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
            }
            story.chatState.dynamics.sharedMoments.takeLast(4).takeIf { it.isNotEmpty() }?.let { moments ->
                Text(
                    stringResource(R.string.persona_gallery_shared_moments, moments.joinToString("；")),
                    style = SyType.small13.withReadingWeight(),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                )
            }
            story.chatState.unresolvedThreads.takeLast(3).takeIf { it.isNotEmpty() }?.let { threads ->
                Text(
                    stringResource(R.string.persona_gallery_unresolved, threads.joinToString("；")),
                    style = SyType.small13.withReadingWeight(),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                )
            }
        }
    }
    var editingNotes by rememberSaveable(entry.id, story.id) { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = SyMetric.gapSm),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.persona_gallery_story_notes),
                modifier = Modifier.weight(1f),
                style = SyType.std14Strong.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.text,
            )
            SyButton(
                text = stringResource(
                    if (editingNotes) R.string.persona_gallery_notes_done
                    else if (notes.isBlank()) R.string.persona_gallery_notes_add
                    else R.string.persona_gallery_notes_edit,
                ),
                onClick = { editingNotes = !editingNotes },
                size = SyButtonSize.Small,
                variant = SyButtonVariant.Ghost,
                enabled = !busy,
            )
        }
        if (editingNotes) {
            SyTextField(
                value = notes,
                onValueChange = onNotesChange,
                placeholder = { Text(stringResource(R.string.persona_gallery_story_placeholder)) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 8,
                enabled = !busy,
            )
        } else {
            Text(
                notes.ifBlank { stringResource(R.string.persona_gallery_notes_empty) },
                style = SyType.small13.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
            )
        }
    }

}

@Composable
internal fun GalleryStoryCard(
    story: PersonaGalleryStory,
    selected: Boolean,
    onClick: () -> Unit,
) {
    SyMaterialSurface(
        modifier = Modifier.fillMaxWidth().padding(vertical = SyMetric.gapXs),
        tier = SyMaterialTier.L3_CARD,
        shape = SyShapes.row,
        onClick = onClick,
        tint = if (selected)
            com.shenyan.designsystem.foundation.LocalSyColors.current.selected
        else androidx.compose.ui.graphics.Color.Unspecified,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapMd),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    story.title.ifBlank { stringResource(R.string.persona_gallery_untitled_story) },
                    style = (if (selected) SyType.std14Strong else SyType.std14).withReadingWeight(),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val summary = listOf(story.chatState.relationshipState, story.chatState.mood)
                    .filter(String::isNotBlank).joinToString(" · ")
                if (summary.isNotBlank() || selected) {
                    Text(
                        if (selected) listOf(stringResource(R.string.persona_gallery_current_story_badge), summary)
                            .filter(String::isNotBlank).joinToString(" · ") else summary,
                        style = SyType.caption11.withReadingWeight(),
                        color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            GalleryPill(
                stringResource(
                    R.string.persona_gallery_dialogue_count,
                    maxOf(story.historyTotalCount, story.history.count { it.role == "user" || it.role == "assistant" }),
                ),
            )
        }
    }
}

/** Plain, selectable archive content. No active transcript controls or tool actions. */
@Composable
private fun ArchivedDialogueRow(message: UiMessageSnapshot, personaName: String, workspacePath: String) {
    val colors = LocalSyColors.current
    val speaker = if (message.role == UiMessageRole.USER) stringResource(R.string.persona_gallery_user)
        else message.speakerName?.takeIf(String::isNotBlank) ?: personaName
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = SyMetric.gapSm),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
    ) {
        Text(speaker, style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
        if (message.blocks.none { it is UiMessageContentBlock.Text && it.text.isNotBlank() }) {
            ArchivedDialogueText(message.text)
        }
        message.blocks.forEach { block ->
            when (block) {
                is UiMessageContentBlock.Text -> ArchivedDialogueText(block.text)
                is UiMessageContentBlock.Image -> LocalTranscriptImage(
                    LocalMessageBlock.Image(
                        block.relativePath, block.mediaType, block.name, block.bytes, block.attachmentId,
                        block.width, block.height, LocalMessageMediaSource.valueOf(block.source.name),
                    ),
                    workspacePath,
                )
                is UiMessageContentBlock.File -> LocalTranscriptFile(
                    LocalMessageBlock.File(
                        block.relativePath, block.mediaType, block.name, block.bytes, block.attachmentId,
                        LocalMessageMediaSource.valueOf(block.source.name),
                    ),
                    workspacePath,
                )
                is UiMessageContentBlock.Unknown -> Text(
                    stringResource(R.string.local_unknown_message_block, block.kind),
                    style = SyType.small13.withReadingWeight(),
                    color = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun ArchivedDialogueText(text: String) {
    if (text.isNotBlank()) {
        SelectionContainer {
            Text(text, style = SyType.std14.withReadingWeight(), color = LocalSyColors.current.text)
        }
    }
}

@Composable
internal fun GalleryPill(text: String) {
    SyMaterialSurface(
        shape = RoundedCornerShape(999.dp),
        tier = SyMaterialTier.L3_CARD,
    ) {
        Text(
            text,
            style = SyType.caption11.withReadingWeight(),
            color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun PersonaDetails(persona: PersonaProfile) {
    val identity = persona.coreIdentity
    val franchise = persona.franchise
    // UI 仅负责阅读顺序，不读取业务层的分类策略；历史事实和存储顺序不变。
    val preferredOrder = listOf(
        "personality", "valuesAndTradeoffs", "selfNarrative", "subjectiveBeliefs",
        "identityGap", "preferencesAndHabits", "voiceStyle", "biography", "relationships",
    )
    val facts = persona.facts.filter { it.content.isNotBlank() }.sortedBy { fact ->
        val index = preferredOrder.indexOf(fact.category)
        when {
            fact.category == "customFacts" -> 1000
            index >= 0 -> index
            else -> 900
        }
    }
    if (identity.isBlank() && franchise.isBlank() && facts.isEmpty() && persona.loreEntries.isEmpty()) return
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current

    // A readable character profile, not a transcript packed inside a second glass card.
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
    ) {
        Text(
            stringResource(R.string.persona_gallery_fixed_persona),
            style = SyType.base16Strong.withReadingWeight(),
            color = colors.text,
        )
        if (identity.isNotBlank()) {
            PersonaDetailRow(stringResource(R.string.persona_v4_core_identity), identity)
        }
        var franchisePlaced = false
        facts.forEach { fact ->
            // 自定义内容最后展示，作品来源放在关系与自定义字段之间。
            if (fact.category == "customFacts" && !franchisePlaced) {
                if (franchise.isNotBlank()) {
                    PersonaDetailRow(stringResource(R.string.persona_field_franchise), franchise)
                }
                franchisePlaced = true
            }
            val labelRes = when (fact.category) {
                "personality" -> R.string.persona_v4_personality
                "selfNarrative" -> R.string.persona_v4_self_narrative
                "identityGap" -> R.string.persona_v4_identity_gap
                "valuesAndTradeoffs" -> R.string.persona_v4_values_tradeoffs
                "subjectiveBeliefs" -> R.string.persona_v4_subjective_beliefs
                "biography" -> R.string.persona_v4_biography

                "relationships" -> R.string.persona_v4_relationships

                "preferencesAndHabits" -> R.string.persona_v4_preferences_habits
                "voiceStyle" -> R.string.persona_v4_voice_style
                "customFacts" -> R.string.persona_v4_custom_facts
                else -> null
            }
            val provenanceInferred = stringResource(R.string.persona_v4_provenance_inferred)
            val provenanceUnverified = stringResource(R.string.persona_v4_provenance_unverified)
            val stageLabel = stringResource(R.string.persona_v4_story_stage_label)
            val sourceLabel = stringResource(R.string.persona_v4_fact_source)
            val extra = buildList {
                when (fact.provenance) {
                    com.labteto.dshmobile.local.chat.CharacterFactProvenance.INFERRED -> add(provenanceInferred)
                    com.labteto.dshmobile.local.chat.CharacterFactProvenance.UNVERIFIED -> add(provenanceUnverified)
                    else -> Unit
                }
                fact.temporalScope.takeIf(String::isNotBlank)?.let { add(stageLabel + "：" + it) }
                fact.sourceReference.takeIf(String::isNotBlank)?.let { add(sourceLabel + "：" + it) }
            }
            PersonaDetailRow(
                title = labelRes?.let { stringResource(it) } ?: fact.category,
                value = fact.content,
                annotation = extra.joinToString(" · "),
            )
        }
        if (!franchisePlaced && franchise.isNotBlank()) {
            PersonaDetailRow(stringResource(R.string.persona_field_franchise), franchise)
        }
        if (persona.loreEntries.isNotEmpty()) {
            PersonaDetailRow(
                stringResource(R.string.persona_field_lore),
                persona.loreEntries.joinToString("；") { it.title.ifBlank { it.content.take(80) } },
            )
        }
    }
}

@Composable
private fun PersonaDetailRow(title: String, value: String, annotation: String = "") {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = SyMetric.gapSm),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
    ) {
        Text(title, style = SyType.std14Strong.withReadingWeight(), color = colors.text)
        Text(
            value,
            style = SyType.base16.copy(fontFamily = SyType.contentFont).withReadingWeight(),
            color = colors.textSecondary,
        )
        if (annotation.isNotBlank()) {
            Text(annotation, style = SyType.caption11.withReadingWeight(), color = colors.textTertiary)
        }
    }
}

@Composable
internal fun PersonaInspectionPanel(
    result: UiPersonaInspection,
    selectedKeys: List<String>,
    onToggle: (UiPersonaSuggestion) -> Unit,
) {
    if (result.conflicts.isEmpty() && result.suggestions.isEmpty()) {
        SyGlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    FeatherIcons.User,
                    contentDescription = null,
                    tint = com.shenyan.designsystem.foundation.LocalSyColors.current.lilac,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.persona_gallery_inspection_clean),
                    style = SyType.small13.withReadingWeight(),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                )
            }
        }
        return
    }

    if (result.conflicts.isNotEmpty()) {
        Text(
            stringResource(R.string.persona_gallery_conflict_count, result.conflicts.size),
            style = SyType.std14Strong.withReadingWeight(),
            color = com.shenyan.designsystem.foundation.LocalSyColors.current.text,
        )
        result.conflicts.forEach { conflict ->
            SyGlassCard {
                Text(
                    personaFieldLabel(conflict.field),
                    style = SyType.caption11.withReadingWeight(),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.dangerInk,
                )
                if (conflict.fixedValue.isNotBlank()) {
                    Text(
                        stringResource(R.string.persona_gallery_fixed_value, conflict.fixedValue),
                        style = SyType.small13.withReadingWeight(),
                        color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                    )
                }
                Text(
                    stringResource(R.string.persona_gallery_observed_value, conflict.observedValue),
                    style = SyType.small13.withReadingWeight(),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.text,
                )
                if (conflict.reason.isNotBlank()) {
                    Text(
                        conflict.reason,
                        style = SyType.caption11.withReadingWeight(),
                        color = com.shenyan.designsystem.foundation.LocalSyColors.current.textTertiary,
                    )
                }
            }
        }
    }

    if (result.suggestions.isNotEmpty()) {
        Text(
            stringResource(R.string.persona_gallery_suggestions_title),
            style = SyType.std14Strong.withReadingWeight(),
            color = com.shenyan.designsystem.foundation.LocalSyColors.current.text,
        )
        result.suggestions.forEach { suggestion ->
            val key = suggestionKey(suggestion)
            Column(modifier = Modifier.fillMaxWidth().clickable { onToggle(suggestion) }) {
                Row(verticalAlignment = Alignment.Top) {
                    SyCheckboxControl(
                        checked = key in selectedKeys,
                        onCheckedChange = { onToggle(suggestion) },
                    )
                    Column(
                        modifier = Modifier.weight(1f).padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            personaFieldLabel(suggestion.field),
                            style = SyType.caption11.withReadingWeight(),
                            color = com.shenyan.designsystem.foundation.LocalSyColors.current.primary,
                        )
                        Text(
                            suggestion.value,
                            style = SyType.small13.withReadingWeight(),
                            color = com.shenyan.designsystem.foundation.LocalSyColors.current.text,
                        )
                        if (suggestion.evidence.isNotBlank()) {
                            Text(
                                stringResource(R.string.persona_gallery_evidence, suggestion.evidence),
                                style = SyType.caption11.withReadingWeight(),
                                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textTertiary,
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun suggestionKey(suggestion: UiPersonaSuggestion): String =
    "${suggestion.field}|${suggestion.value.trim()}"

@Composable
private fun personaFieldLabel(field: String): String = when (field) {
    "coreIdentity" -> stringResource(R.string.persona_v4_core_identity)
    "personality" -> stringResource(R.string.persona_v4_personality)
    "valuesAndTradeoffs" -> stringResource(R.string.persona_v4_values_tradeoffs)
    "selfNarrative" -> stringResource(R.string.persona_v4_self_narrative)
    "subjectiveBeliefs" -> stringResource(R.string.persona_v4_subjective_beliefs)
    "identityGap" -> stringResource(R.string.persona_v4_identity_gap)
    "preferencesAndHabits" -> stringResource(R.string.persona_v4_preferences_habits)
    "voiceStyle" -> stringResource(R.string.persona_v4_voice_style)
    "biography" -> stringResource(R.string.persona_v4_biography)
    "relationships" -> stringResource(R.string.persona_v4_relationships)
    "customFacts" -> stringResource(R.string.persona_v4_custom_facts)
    "franchise" -> stringResource(R.string.persona_field_franchise)
    "timelinePosition" -> stringResource(R.string.persona_field_timeline)
    "knowledgeBoundary" -> stringResource(R.string.persona_field_knowledge_boundary)
    "hardConstraints" -> stringResource(R.string.persona_field_constraints)
    "bannedPhrases" -> stringResource(R.string.persona_field_banned)
    "corrections" -> stringResource(R.string.persona_field_corrections)
    else -> field
}
