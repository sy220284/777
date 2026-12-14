package com.labteto.dshmobile.ui.screens.local

import com.shenyan.designsystem.foundation.SyMetric




import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.theme.SyAnimations
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import com.shenyan.designsystem.components.SyFlatSurface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.shenyan.designsystem.components.SyTextField
import com.labteto.dshmobile.local.chat.PersonaGalleryEntry
import com.labteto.dshmobile.local.chat.PersonaProfile
import com.labteto.dshmobile.local.chat.CharacterFact
import com.labteto.dshmobile.local.chat.CharacterFactProvenance
import com.labteto.dshmobile.local.presentation.personaEditableFactCategories
import com.labteto.dshmobile.local.presentation.PersonaPresetCatalog
import com.labteto.dshmobile.local.chat.PersonaLoreEntry
import com.labteto.dshmobile.local.interaction.LocalApproval
import com.labteto.dshmobile.local.interaction.LocalApprovalImpact
import com.labteto.dshmobile.local.interaction.redactedTarget
import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.ui.agentApprovalPurposeRes
import com.labteto.dshmobile.ui.agentOperationLabelRes
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.shenyan.designsystem.components.SySheetChoiceRow
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.WallpaperSurfaceLevel
import com.labteto.dshmobile.ui.theme.wallpaperSurface
import com.labteto.dshmobile.ui.theme.withReadingWeight
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
internal fun NewSessionModeDialog(
    onDismiss: () -> Unit,
    onSelect: (LocalConversationMode) -> Unit,
) {
    SyResponsiveSheet(
        title = stringResource(R.string.local_new_session_dialog_title),
        onDismiss = onDismiss,
        seamlessBackground = true,
    ) {
        SySheetChoiceRow(
            modifier = Modifier.heightIn(min = 72.dp),
            title = stringResource(R.string.local_new_session_continue),
            onClick = { onSelect(LocalConversationMode.CONTINUATION) },
        )
        SySheetChoiceRow(
            modifier = Modifier.heightIn(min = 72.dp),
            title = stringResource(R.string.local_new_session_independent),
            onClick = { onSelect(LocalConversationMode.INDEPENDENT) },
        )
    }
}

@Composable
internal fun ApprovalDialog(
    approval: LocalApproval,
    safeAutoApprovalEnabled: Boolean,
    buttons: LocalApprovalButtons,
) {
    val target = remember(approval) { approval.redactedTarget() }
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val impactLabel = stringResource(
        when (approval.impact) {
            LocalApprovalImpact.LOW -> R.string.local_approval_impact_low
            LocalApprovalImpact.MEDIUM -> R.string.local_approval_impact_medium
            LocalApprovalImpact.HIGH -> R.string.local_approval_impact_high
            LocalApprovalImpact.CRITICAL -> R.string.local_approval_impact_critical
        },
    )
    SyResponsiveSheet(title = stringResource(R.string.local_approval_title), onDismiss = buttons.onDeny,
        dismissEnabled = false, showDragHandle = false, scrollable = true, seamlessBackground = false) {
        Text(
            stringResource(agentOperationLabelRes(approval.toolName)) + " · " + target,
            style = SyType.base16Strong.withReadingWeight(),
            color = colors.text,
        )
        Text(
            stringResource(R.string.local_approval_impact, impactLabel),
            style = SyType.caption11Strong.withReadingWeight(),
            color = when (approval.impact) {
                LocalApprovalImpact.LOW -> colors.textTertiary
                LocalApprovalImpact.MEDIUM -> colors.warningInk
                LocalApprovalImpact.HIGH,
                LocalApprovalImpact.CRITICAL -> colors.dangerInk
            },
        )

        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(SyMetric.gapLg),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
            ) {
                Text(
                    stringResource(R.string.local_approval_purpose_title),
                    style = SyType.small13Strong.withReadingWeight(),
                    color = colors.text,
                )
                Text(
                    stringResource(agentApprovalPurposeRes(approval.toolName)),
                    style = SyType.small13.withReadingWeight(),
                    color = colors.textSecondary,
                )
            }
        }

        Text(
            stringResource(
                when {
                    approval.canAutoApproveSafely -> R.string.local_approval_safe_scope
                    approval.canApproveDeviceTurn -> R.string.local_approval_device_scope
                    else -> R.string.local_approval_high_risk_scope
                },
            ),
            style = SyType.caption11.withReadingWeight(),
            color = colors.textTertiary,
        )

        SyButton(
            stringResource(R.string.local_approval_once),
            buttons.onApprove,
            modifier = Modifier.fillMaxWidth(),
        )
        SyButton(
            stringResource(R.string.local_approval_reject),
            buttons.onDeny,
            modifier = Modifier.fillMaxWidth(),
            variant = SyButtonVariant.Outline,
        )
        if (!safeAutoApprovalEnabled) {
            SyButton(
                stringResource(R.string.local_approval_enable_safe),
                buttons.onAutoApprove,
                modifier = Modifier.fillMaxWidth(),
                variant = SyButtonVariant.Ghost,
            )
        } else {
            Text(
                stringResource(R.string.local_approval_safe_enabled),
                style = SyType.caption11.withReadingWeight(),
                color = colors.textTertiary,
            )
        }
        if (approval.canApproveDeviceTurn) {
            SyButton(
                stringResource(R.string.local_approval_device_turn),
                buttons.onApproveDeviceTurn,
                modifier = Modifier.fillMaxWidth(),
                variant = SyButtonVariant.Ghost,
            )
        }
    }
}

@Composable
internal fun QuestionDialog(
    question: String,
    options: List<String>,
    onAnswer: suspend (String) -> Boolean,
    onDismiss: () -> Unit,
    requireConfirmation: Boolean = false,
    questionId: String = question,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    var answer by rememberSaveable(questionId) { mutableStateOf("") }
    var selected by rememberSaveable(questionId) { mutableStateOf("") }
    var failed by rememberSaveable(questionId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun submit(value: String) {
        scope.launch { failed = !onAnswer(value) }
    }
    SyResponsiveSheet(
        title = stringResource(R.string.local_question_title),
        onDismiss = onDismiss,
        dismissEnabled = false,
        showDragHandle = false,
        scrollable = true,
        seamlessBackground = !requireConfirmation,
    ) {
        Text(question, style = SyType.base16Strong.withReadingWeight(), color = colors.text)
        options.forEach { option ->
            SySheetChoiceRow(
                title = option,
                selected = requireConfirmation && selected == option,
                onClick = {
                    if (requireConfirmation) {
                        selected = option
                        answer = ""
                        failed = false
                    } else {
                        submit(option)
                    }
                },
            )
        }
        SyTextField(
            value = answer,
            onValueChange = {
                answer = it
                selected = ""
                failed = false
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.local_question_custom_answer)) },
            maxLines = 4,
        )
        if (failed) {
            Text(stringResource(R.string.local_question_submit_failed), color = colors.dangerInk)
        }
        SyButton(
            text = stringResource(R.string.local_question_submit),
            onClick = { submit(answer.ifBlank { if (requireConfirmation) selected else "" }) },
            modifier = Modifier.fillMaxWidth(),
            enabled = answer.isNotBlank() || (requireConfirmation && selected.isNotBlank()),
        )
        SyButton(
            text = stringResource(R.string.common_cancel),
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth(),
            variant = SyButtonVariant.Ghost,
        )
    }
}

@Composable
internal fun ChatPersonaDialog(
    profile: PersonaProfile,
    onSave: suspend (PersonaProfile) -> Result<Unit>,
    onAutoFill: suspend (PersonaProfile, String) -> Result<PersonaProfile>,
    onDismiss: () -> Unit,
    creatingNew: Boolean = false,
) {
    var runtimeProfile by remember(profile.id, profile.updatedAt) { mutableStateOf(profile) }
    var name by rememberSaveable(profile.id, profile.updatedAt) { mutableStateOf(profile.name) }
    var coreIdentity by rememberSaveable(profile.id, profile.updatedAt) { mutableStateOf(profile.coreIdentity) }
    var factDrafts by remember(profile.id, profile.updatedAt) {
        mutableStateOf(withEditablePersonaFields(profile.facts.filter { it.category !in setOf(
            "definingChoices", "emotionalImprints", "lifeGravity",
            "unfinishedBusiness", "limitsAndCosts", "sensorySignature",
        ) }))
    }
    var franchise by rememberSaveable(profile.id, profile.updatedAt) { mutableStateOf(profile.franchise) }
    var loreEntries by remember(profile.id, profile.updatedAt) { mutableStateOf(profile.loreEntries) }
    val bundledPreset = remember(profile.presetId) { PersonaPresetCatalog.find(profile.presetId) }
    var aiDescription by rememberSaveable(profile.id) { mutableStateOf("") }
    var addFieldsOpen by rememberSaveable(profile.id) { mutableStateOf(false) }
    var aiOpen by rememberSaveable(profile.id) { mutableStateOf(false) }
    var loreOpen by rememberSaveable(profile.id) { mutableStateOf(false) }
    var aiGenerating by remember(profile.id) { mutableStateOf(false) }
    var saving by remember(profile.id) { mutableStateOf(false) }
    var saveError by remember(profile.id) { mutableStateOf<String?>(null) }
    var aiSucceeded by remember(profile.id) { mutableStateOf(false) }
    var aiError by remember(profile.id) { mutableStateOf<String?>(null) }
    var confirmDiscard by remember(profile.id) { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    fun currentDraft(): PersonaProfile = runtimeProfile.copy(
        name = name,
        coreIdentity = coreIdentity,
        facts = factDrafts.filter { it.content.isNotBlank() },
        franchise = franchise,
        loreEntries = loreEntries.filter { it.content.isNotBlank() },
    )
    fun requestDismiss() {
        if (currentDraft() != profile) confirmDiscard = true else onDismiss()
    }
    val saveFailedText = stringResource(R.string.persona_gallery_save_failed)

    fun applyGenerated(generated: PersonaProfile) {
        runtimeProfile = generated
        name = generated.name
        coreIdentity = generated.coreIdentity
        factDrafts = withEditablePersonaFields(generated.facts.filter { fact ->
            fact.category !in setOf(
                "definingChoices", "emotionalImprints", "lifeGravity",
                "unfinishedBusiness", "limitsAndCosts", "sensorySignature",
            )
        })
        franchise = generated.franchise
        loreEntries = generated.loreEntries
    }

    SyResponsiveSheet(
        title = stringResource(R.string.local_persona_title),
        onDismiss = ::requestDismiss,
        scrollable = true,
        seamlessBackground = true,
        dismissEnabled = !aiGenerating && !saving,
        footer = {
            saveError?.let {
                Text(it, style = SyType.caption11.withReadingWeight(), color = com.shenyan.designsystem.foundation.LocalSyColors.current.dangerInk)
            }
        SyButton(
            text = stringResource(R.string.local_persona_save),
            onClick = {
                saving = true
                saveError = null
                coroutineScope.launch {
                    val result = runCatching {
                        onSave(currentDraft())
                    }.getOrElse { Result.failure(it) }
                    result.onSuccess { onDismiss() }
                        .onFailure { saveError = it.message ?: saveFailedText }
                    saving = false
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = name.isNotBlank() && !aiGenerating && !saving &&
                (!creatingNew || coreIdentity.isNotBlank() || franchise.isNotBlank() ||
                    factDrafts.any { it.content.isNotBlank() } || loreEntries.any { it.content.isNotBlank() }),
        )
        },
    ) {
        // 从人物内核、主观认知、日常表达，延伸到经历、关系和所属世界。
        val availableFields = listOf(
            "personality" to R.string.persona_v4_personality,
            "valuesAndTradeoffs" to R.string.persona_v4_values_tradeoffs,
            "selfNarrative" to R.string.persona_v4_self_narrative,
            "subjectiveBeliefs" to R.string.persona_v4_subjective_beliefs,
            "identityGap" to R.string.persona_v4_identity_gap,
            "preferencesAndHabits" to R.string.persona_v4_preferences_habits,
            "voiceStyle" to R.string.persona_v4_voice_style,
            "biography" to R.string.persona_v4_biography,
            "relationships" to R.string.persona_v4_relationships,
            "customFacts" to R.string.persona_v4_custom_facts,
        )
        SyButton(
            text = stringResource(if (aiOpen) R.string.persona_v4_hide_ai
                else R.string.persona_v4_expand_ai),
            onClick = { aiOpen = !aiOpen },
            modifier = Modifier.fillMaxWidth(),
            variant = SyButtonVariant.Ghost,
        )
        if (aiOpen) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
            ) {
                SyTextField(
                    value = aiDescription,
                    onValueChange = { aiDescription = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.local_persona_ai_description)) },
                    placeholder = { Text(stringResource(R.string.local_persona_ai_example_v3)) },
                    minLines = 2,
                    maxLines = 5,
                    enabled = !aiGenerating,
                )
                SyButton(
                    text = stringResource(if (aiGenerating) R.string.local_persona_ai_generating
                        else if (creatingNew) R.string.local_persona_ai_generate_new
                        else R.string.local_persona_ai_generate),
                    onClick = {
                        if (!aiGenerating) {
                            val submittedDraft = currentDraft()
                            aiGenerating = true
                            aiSucceeded = false
                            aiError = null
                            coroutineScope.launch {
                                try {
                                    runCatching { onAutoFill(submittedDraft, aiDescription) }
                                        .getOrElse { Result.failure(it) }
                                        .onSuccess {
                                            applyGenerated(it)
                                            aiSucceeded = true
                                        }
                                        .onFailure { aiError = it.message ?: "persona_autofill_failed" }
                                } finally {
                                    aiGenerating = false
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !aiGenerating,
                )
                if (aiSucceeded) {
                    Text(
                        stringResource(if (creatingNew) R.string.local_persona_ai_new_draft
                            else R.string.local_persona_ai_synced),
                        style = SyType.caption11.withReadingWeight(),
                        color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                    )
                    val covered = factDrafts.asSequence().filter { it.content.isNotBlank() }
                        .map(CharacterFact::category).toSet()
                        .count { it != "customFacts" &&
                            it in personaEditableFactCategories }
                    Text(
                        stringResource(R.string.persona_v4_ai_coverage, covered),
                        style = SyType.caption11.withReadingWeight(),
                        color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                    )
                }
                aiError?.let { error ->
                    val message = when (error) {
                        "persona_autofill_busy" -> stringResource(R.string.local_persona_ai_busy)
                        "persona_autofill_unconfigured" -> stringResource(R.string.local_persona_ai_unconfigured)
                        "persona_autofill_stale" -> stringResource(R.string.local_persona_ai_stale)
                        "persona_autofill_failed" -> stringResource(R.string.local_persona_ai_failed)
                        else -> error
                    }
                    Text(
                        message,
                        style = SyType.caption11.withReadingWeight(),
                        color = com.shenyan.designsystem.foundation.LocalSyColors.current.dangerInk,
                    )
                }
            }
        }
        PersonaFormSection(stringResource(R.string.persona_v4_section_core_simple)) {
            PersonaTextField(stringResource(R.string.local_persona_name), name, { name = it }, singleLine = true)
            PersonaTextField(stringResource(R.string.persona_v4_core_identity), coreIdentity,
                { coreIdentity = it }, hint = stringResource(R.string.persona_v4_hint_identity))
        }
        availableFields.filterNot { it.first == "customFacts" }.forEach { (category, label) ->
            PersonaFactCategoryEditor(
                category = category,
                title = stringResource(label),
                hint = when (category) {
                    "personality" -> stringResource(R.string.persona_v4_hint_personality)
                    "valuesAndTradeoffs" -> stringResource(R.string.persona_v4_hint_values)
                    "selfNarrative" -> stringResource(R.string.persona_v4_hint_self)
                    "subjectiveBeliefs" -> stringResource(R.string.persona_v4_hint_beliefs)
                    "identityGap" -> stringResource(R.string.persona_v4_hint_gap)
                    "preferencesAndHabits" -> stringResource(R.string.persona_v4_hint_habits)
                    "voiceStyle" -> stringResource(R.string.persona_v4_hint_voice)
                    "biography" -> stringResource(R.string.persona_v4_hint_biography)
                    else -> stringResource(R.string.persona_v4_hint_relationships)
                },
                facts = factDrafts,
                onChange = { factDrafts = it },
            )
        }
        // 社会关系之后才补充所属世界，自定义设定始终放在最后。
        PersonaTextField(
            stringResource(R.string.persona_v4_franchise_simple),
            franchise,
            { franchise = it },
            singleLine = true,
            hint = stringResource(R.string.persona_v4_hint_franchise),
        )
        PersonaFactCategoryEditor(
            category = "customFacts",
            title = stringResource(R.string.persona_v4_custom_facts),
            hint = stringResource(R.string.persona_v4_hint_custom),
            facts = factDrafts,
            onChange = { factDrafts = it },
        )
        factDrafts.map(CharacterFact::category).distinct()
            .filterNot { category -> availableFields.any { it.first == category } }
            .filterNot { it == "franchise" }
            .forEach { category ->
                PersonaFactCategoryEditor(
                    category = category,
                    title = if (category == "identity") stringResource(R.string.persona_v4_extra_identity) else category,
                    facts = factDrafts,
                    onChange = { factDrafts = it },
                )
            }
        if (loreOpen) {
            PersonaFormSection(stringResource(R.string.persona_v4_section_lore)) {
                PersonaWorldBookEditor(entries = loreEntries, onChange = { loreEntries = it })
            }
        }
        SyButton(
            text = stringResource(if (addFieldsOpen) R.string.persona_v4_hide_field_picker
                else R.string.persona_v4_add_field_picker),
            onClick = { addFieldsOpen = !addFieldsOpen },
            modifier = Modifier.fillMaxWidth().testTag("personaAddFieldPicker"),
            variant = SyButtonVariant.Ghost,
        )
        if (addFieldsOpen) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
            ) {
                SySheetChoiceRow(
                    title = stringResource(R.string.persona_v4_section_lore),
                    onClick = { loreOpen = true; addFieldsOpen = false },
                )
                bundledPreset?.let { preset ->
                    SyButton(
                        text = stringResource(R.string.persona_v4_load_preset),
                        onClick = {
                            coreIdentity = preset.persona.coreIdentity
                            factDrafts = withEditablePersonaFields(preset.persona.facts)
                            addFieldsOpen = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        variant = SyButtonVariant.Ghost,
                    )
                    SyButton(
                        text = stringResource(R.string.persona_v4_fill_lore),
                        onClick = {
                            val ids = loreEntries.map(PersonaLoreEntry::id).toSet()
                            loreEntries += preset.persona.loreEntries.filterNot { it.id in ids }
                            loreOpen = true
                            addFieldsOpen = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        variant = SyButtonVariant.Ghost,
                    )
                }
            }
        }
        if (loreEntries.isNotEmpty() && !loreOpen) {
            SyButton(
                text = stringResource(R.string.persona_v4_edit_lore, loreEntries.size),
                onClick = { loreOpen = true },
                modifier = Modifier.fillMaxWidth(),
                variant = SyButtonVariant.Ghost,
            )
        }

    }
    if (confirmDiscard) {
        com.labteto.dshmobile.ui.shenyan.SyDialog(
            title = stringResource(R.string.persona_v4_discard_title),
            onDismiss = { confirmDiscard = false },
        ) {
            Text(stringResource(R.string.persona_v4_discard_body))
            Row(modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm)) {
                SyButton(
                    text = stringResource(R.string.persona_v4_discard_cancel),
                    onClick = { confirmDiscard = false },
                    modifier = Modifier.weight(1f),
                    variant = SyButtonVariant.Ghost,
                )
                SyButton(
                    text = stringResource(R.string.persona_v4_discard_confirm),
                    onClick = { confirmDiscard = false; onDismiss() },
                    modifier = Modifier.weight(1f),
                    variant = SyButtonVariant.Danger,
                )
            }
        }
    }
}

/**
 * The nine predefined sections get a single editable field only when they have no facts.
 * Only customFacts always keeps ONE extra free-form entry for the entire page.
 * All other populated sections have no extra blank inputs.
 */
private fun withEditablePersonaFields(input: List<CharacterFact>): List<CharacterFact> {
    val missing = personaEditableFactCategories.filter { category ->
        val entries = input.filter { it.category == category }
        if (category == "customFacts") entries.none { it.content.isBlank() }
        else entries.isEmpty()
    }
    return input + missing.map { category ->
        CharacterFact(
            id = UUID.randomUUID().toString(),
            category = category,
            content = "",
            provenance = CharacterFactProvenance.USER_CREATED,
        )
    }
}

@Composable
private fun PersonaFactCategoryEditor(
    category: String,
    title: String,
    facts: List<CharacterFact>,
    onChange: (List<CharacterFact>) -> Unit,
    hint: String = "",
) {
    val entries = facts.filter { it.category == category }
    entries.forEachIndexed { index, entry ->
        val isFreeSupplement = category == "customFacts" && entry.content.isBlank()
        val label = when {
            category == "customFacts" && !isFreeSupplement ->
                stringResource(R.string.persona_v4_fact_number, title, index + 1)
            index == 0 || isFreeSupplement -> title
            else -> stringResource(R.string.persona_v4_fact_number, title, index + 1)
        }
        PersonaTextField(
            label = label,
            value = entry.content,
            onValueChange = { content ->
                val updated = facts.map { fact ->
                    if (fact.id == entry.id) fact.copy(
                        content = content,
                        provenance = if (content == entry.content) entry.provenance
                            else CharacterFactProvenance.USER_CREATED,
                        sourceReference = entry.sourceReference,
                    ) else fact
                }
                if (category == "customFacts") {
                    if (entry.content.isBlank() && content.isNotBlank()) {
                        // Keep only one new free-form input after this one is filled.
                        onChange(withEditablePersonaFields(updated))
                    } else if (entry.content.isNotBlank() && content.isBlank()) {
                        // Reuse the focused editor as the empty box; remove the other spare.
                        val spare = updated.lastOrNull {
                            it.category == "customFacts" && it.id != entry.id && it.content.isBlank()
                        }
                        onChange(if (spare == null) updated else updated.filterNot { it.id == spare.id })
                    } else onChange(updated)
                } else onChange(updated)
            },
            hint = hint,
            testTag = if (isFreeSupplement) "personaFreeSupplement" else null,
        )
        if (entry.content.isNotBlank()) {
            var detailsOpen by remember(entry.id) { mutableStateOf(false) }
            SyButton(
                text = stringResource(if (detailsOpen) R.string.persona_v4_fact_hide_details
                    else R.string.persona_v4_fact_details),
                onClick = { detailsOpen = !detailsOpen },
                variant = SyButtonVariant.Ghost,
            )
            if (detailsOpen) {
                PersonaTextField(
                    stringResource(R.string.persona_v4_fact_stage),
                    entry.temporalScope,
                    { value -> onChange(facts.map { fact ->
                        if (fact.id == entry.id) fact.copy(temporalScope = value.take(160))
                        else fact
                    }) },
                    singleLine = true,
                )
                PersonaTextField(
                    stringResource(R.string.persona_v4_fact_perspective),
                    entry.perspective,
                    { value -> onChange(facts.map { fact ->
                        if (fact.id == entry.id) fact.copy(perspective = value.take(120))
                        else fact
                    }) },
                    singleLine = true,
                )
                PersonaTextField(
                    stringResource(R.string.persona_v4_fact_source),
                    entry.sourceReference,
                    { value -> onChange(facts.map { fact ->
                        if (fact.id == entry.id) fact.copy(sourceReference = value.take(240))
                        else fact
                    }) },
                )
            }
        }
    }
}

@Composable
private fun PersonaFormSection(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = SyMetric.gapMd),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapLg),
    ) {
        Text(title, style = SyType.base16Strong.withReadingWeight(), color = com.shenyan.designsystem.foundation.LocalSyColors.current.text)
        content()
    }
}

@Composable
private fun PersonaTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    singleLine: Boolean = false,
    hint: String = "",
    testTag: String? = null,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    SyTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = if (testTag == null) Modifier.fillMaxWidth()
            else Modifier.fillMaxWidth().testTag(testTag),
        label = { Text(label, color = colors.textSecondary) },
        placeholder = if (hint.isBlank()) null else ({ Text(hint, color = colors.textSecondary) }),
        singleLine = singleLine,
        minLines = if (singleLine || value.isBlank()) 1 else 2,
        maxLines = if (singleLine) 1 else 6,
    )
}
