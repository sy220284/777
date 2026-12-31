package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.ui.shenyan.SyMenuRow
import com.labteto.dshmobile.ui.shenyan.SyPopupMenu
import com.shenyan.designsystem.foundation.SyMetric

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.components.rememberHapticPulse
import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.local.presentation.canSelectPdfPages
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.presentation.LocalReasoningControls
import com.labteto.dshmobile.local.presentation.LocalModelPerformanceControls
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.labteto.dshmobile.local.presentation.LocalReasoningUiMode
import com.labteto.dshmobile.local.presentation.LocalConversationSurfaceState
import com.labteto.dshmobile.local.send.LocalSendResult
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.labteto.dshmobile.ui.shenyan.SyComposerAction
import com.labteto.dshmobile.ui.shenyan.SY_COMPOSER_FIELD_TAG
import com.labteto.dshmobile.ui.shenyan.SY_CONVERSATION_COMPOSER_TAG
import com.shenyan.designsystem.components.SyIconButton
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailComposerDock
import com.shenyan.designsystem.components.TrailDraftField
import com.labteto.dshmobile.ui.theme.withReadingWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ComposerDelivery { ORDINARY, TASK, TEAM, ADJUST }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalConversationComposer(
    state: LocalConversationSurfaceState,
    skillDisplayNames: Map<String, String> = emptyMap(),
    activeModelProfile: LocalModelProfile?,
    input: String,
    attachments: List<LocalImportedAttachment>,
    attachmentImportProgress: Pair<Int, Int>? = null,
    onInputChange: (String) -> Unit,
    onRemoveAttachment: (Int) -> Unit,
    onSelectPdfPages: ((Int, List<Int>) -> Unit)? = null,
    onClearAttachments: () -> Unit,
    onOpenAttachmentPicker: () -> Unit,
    onOpenModelPicker: () -> Unit = {},
    onSendTask: (suspend (String, List<LocalImportedAttachment>) -> LocalSendResult)? = null,
    onSend: suspend (String, List<LocalImportedAttachment>) -> LocalSendResult,
    onSendTeam: (suspend (String, List<LocalImportedAttachment>) -> LocalSendResult)? = null,
    onStop: () -> Unit,
    reasoningMode: LocalReasoningUiMode = LocalReasoningUiMode.DEFAULT,
    onReasoningModeChange: (LocalReasoningUiMode) -> Unit = {},
    temperatureLevel: Int = 2,
    temperaturePosition: Int? = null,
    temperatureEnabled: Boolean = true,
    temperatureSaveFailed: Boolean = false,
    temperatureSaving: Boolean = false,
    onTemperatureLevelChange: (Int) -> Unit = {},
    onPlanModeChange: (Boolean) -> Unit,
    onFocusChanged: (Boolean) -> Unit = {},
    composerBound: Boolean = true,
    onCancelAttachmentImport: (() -> Unit)? = null,
) {
    val palette = LocalTrailColors.current
    val skillCallTransformation = remember(palette.accentStrong, skillDisplayNames) {
        LocalSkillCallVisualTransformation(palette.accentStrong, skillDisplayNames)
    }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val currentSessionId by rememberUpdatedState(state.sessionId)
    val currentBinding by rememberUpdatedState(state.composerIdentity)
    val currentInput by rememberUpdatedState(input)
    val renderedAttachments = attachments.toList()
    val currentAttachments by rememberUpdatedState(renderedAttachments)
    // The receipt belongs to this visit, not just the session ID (A -> B -> A).
    val submission = remember(state.sessionId) { mutableStateOf(false) }
    val currentSubmission by rememberUpdatedState(submission)
    var submissionPending by submission
    var submissionUnconfirmed by remember(state.sessionId) { mutableStateOf(false) }
    var capabilityPanel by remember(state.sessionId) { mutableStateOf<String?>(null) }
    val options = remember(
        state.sessionId, state.composerIdentity, LocalSessionOverlayEpoch.current, state.running,
        input, renderedAttachments, composerBound, state.loading, state.configured, attachmentImportProgress != null,
    ) { mutableStateOf(false) }
    val currentOptions by rememberUpdatedState(options)
    var optionsOpen by options
    // Expanding the explanation never changes the normal queue action. A task update is a
    // separate one-off submission, scoped to the draft and binding that displayed its terms.
    var reviewAdjustment by remember(
        state.sessionId, state.composerIdentity, state.running, input, renderedAttachments,
    ) { mutableStateOf(false) }
    var steeringChoiceDismissed by remember(state.sessionId) { mutableStateOf(false) }
    LaunchedEffect(state.running, input.isBlank()) {
        if (state.running) capabilityPanel = null
        if (!state.running || input.isBlank()) {
            // No draft or no active run: never retain the previous steering decision.
            reviewAdjustment = false
            steeringChoiceDismissed = false
        }
    }

    val modelLimits by LocalModelPerformanceControls.state.collectAsStateWithLifecycle()
    val showAdjustment = onSendTask != null && composerBound && shouldShowWorkSteeringChoice(
        mode = state.usageMode,
        running = state.running,
        hasDraft = input.isNotBlank(),
        dismissed = steeringChoiceDismissed,
    )
    // The model chip describes ordinary Send. A team action never latches a different mode.
    val withTools = false
    val modes = LocalReasoningControls.availableModes(activeModelProfile, withTools, modelLimits.reasoningCeiling)
    val reasoningLabel = stringResource(composerReasoningLabel(reasoningMode, modes,
        LocalReasoningControls.requiresBasicReasoning(activeModelProfile, withTools)))
    val chooseModel = stringResource(R.string.local_model_choose)
    val modelLabel = if (state.configured) activeModelProfile?.pickerTitle ?: state.model.ifBlank { chooseModel }
        else chooseModel
    val canSend = composerCanSubmit(
        configured = state.configured,
        ready = composerBound && !submissionPending && !state.loading && attachmentImportProgress == null,
        hasContent = input.isNotBlank() || attachments.isNotEmpty(),
    )
    val moreActionsLabel = stringResource(R.string.local_composer_more_actions)
    // This argument belongs to this click alone, never a remembered mode or a slash-command guess.
    fun submit(delivery: ComposerDelivery = ComposerDelivery.ORDINARY) {
        if (!canSend || submissionPending || currentSubmission !== submission || currentOptions !== options) return
        if (currentInput != input || currentAttachments != renderedAttachments || currentBinding != state.composerIdentity) return
        if (delivery == ComposerDelivery.ADJUST && (!showAdjustment || !reviewAdjustment)) return
        // Capture the draft and send intent before suspending. A late receipt must never
        // clear a different session or a draft the user edited while this send was pending.
        val submittedSessionId = state.sessionId
        val submittedInput = input
        val submittedAttachments = attachments.toList()
        val submitAction = when (delivery) {
            ComposerDelivery.TEAM -> onSendTeam?.takeUnless { state.running } ?: return
            ComposerDelivery.ADJUST, ComposerDelivery.TASK -> onSendTask ?: return
            ComposerDelivery.ORDINARY -> onSend
        }
        val text = if (delivery == ComposerDelivery.ADJUST) "/steer " + submittedInput else submittedInput
        submissionPending = true
        submissionUnconfirmed = false
        scope.launch {
            val result = try {
                submitAction(text, submittedAttachments)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (currentSubmission === submission) submissionUnconfirmed = true
                return@launch
            } finally {
                submissionPending = false
            }
            if (!result.accepted || currentSubmission !== submission || currentSessionId != submittedSessionId) return@launch
            // A confirmed action is consumed even if a new draft arrived during submission.
            // The in-flight action choices remain frozen; only unchanged content is cleared.
            reviewAdjustment = false
            if (currentInput != submittedInput || currentAttachments != submittedAttachments) return@launch
            capabilityPanel = null
            onInputChange("")
            onClearAttachments()
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    @Composable
    fun AttachmentControl() {
        if (state.running) return
        SyComposerAction(
            icon = null,
            iconPainter = painterResource(R.drawable.ic_ui_add),
            contentDescription = moreActionsLabel,
            enabled = composerBound && !state.loading && attachmentImportProgress == null && !submissionPending,
            onClick = {
                capabilityPanel = null
                // Release IME focus before showing it so the sheet never overlays the keyboard.
                keyboardController?.hide()
                focusManager.clearFocus(force = true)
                onOpenAttachmentPicker()
            },
            tint = palette.text,
            containerColor = Color.Transparent,
        )
    }

    @Composable
    fun ModelControl(compact: Boolean) {
        val openPicker: () -> Unit = {
            capabilityPanel = null
            keyboardController?.hide()
            focusManager.clearFocus(force = true)
            onOpenModelPicker()
        }
        var focused by remember { mutableStateOf(false) }
        val shape = RoundedCornerShape(TrailSpace.radiusControl)
        val modelModifier = Modifier.fillMaxWidth().heightIn(min = TrailSpace.hit)
            .onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.border(2.dp, palette.focus, shape) else Modifier)
            .clip(shape).testTag("composer-model-selection")
            .clickable(enabled = !state.loading, role = Role.Button, onClickLabel = chooseModel,
                onClick = openPicker)
        if (compact) {
            Box(modelModifier.semantics { contentDescription = "$chooseModel：$modelLabel" },
                contentAlignment = Alignment.Center) {
                Icon(FeatherIcons.Gauge, null, tint = palette.accentStrong,
                    modifier = Modifier.size(TrailSpace.icon))
            }
        } else {
            Row(
                modelModifier.padding(horizontal = TrailSpace.gap8, vertical = TrailSpace.gap4),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(modelLabel, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = TrailType.rowTitle.withTrailReadingWeight(),
                        color = if (state.configured) palette.text else palette.accentStrong)
                    if (state.configured) Text("思考 · $reasoningLabel",
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = TrailType.metadata.withTrailReadingWeight(), color = palette.supporting)
                }
                Icon(FeatherIcons.ChevronDown, null, tint = palette.supporting, modifier = Modifier.size(16.dp))
            }
        }
    }

    @Composable
    fun TaskControl() {
        if (onSendTask == null || reviewAdjustment) return
        Row(verticalAlignment = Alignment.CenterVertically) {
            TrailButton(
                label = stringResource(R.string.local_execute_once),
                kind = TrailButtonKind.SECONDARY, enabled = canSend,
                onClick = { submit(ComposerDelivery.TASK) },
                modifier = Modifier.weight(1f, fill = false).testTag("composer-execute-once"),
            )
            if (!state.running && onSendTeam != null) {
                val pulse = rememberHapticPulse()
                Box {
                    SyIconButton(
                        icon = FeatherIcons.ChevronDown,
                        contentDescription = stringResource(R.string.local_execution_options),
                        enabled = composerBound && !state.loading && !submissionPending,
                        onClick = {
                            pulse()
                            keyboardController?.hide()
                            optionsOpen = true
                        },
                        tint = palette.text, bare = true,
                    )
                    SyPopupMenu(expanded = optionsOpen, onDismiss = { optionsOpen = false }) {
                        SyMenuRow(
                            text = stringResource(R.string.local_execute_once),
                            subtitle = stringResource(R.string.local_execute_task_hint),
                            modifier = Modifier.testTag("composer-execute-task"),
                            enabled = canSend,
                            onClick = { if (optionsOpen) { optionsOpen = false; submit(ComposerDelivery.TASK) } },
                        )
                        SyMenuRow(
                            text = stringResource(R.string.local_execute_team),
                            subtitle = stringResource(R.string.local_execute_team_hint),
                            modifier = Modifier.testTag("composer-execute-team"),
                            enabled = canSend,
                            onClick = { if (optionsOpen) { optionsOpen = false; submit(ComposerDelivery.TEAM) } },
                        )
                    }
                }
            }
        }
    }

    // Changes to the queue, binding or session invalidate the previous confirmation.
    val stopSource = rememberConversationActionOwner(
        state.sessionId, state.composerIdentity, state.running && composerBound, state.queuedInputCount,
    )
    var confirmingStop by remember(stopSource) { mutableStateOf(false) }
    if (confirmingStop) {
        SyDialog(title = "停止本次任务？", onDismiss = { confirmingStop = false }) {
            Text(
                "同时取消 ${state.queuedInputCount} 个待发项，不会自动重发。未提交的草稿会保留。",
                style = SyType.std14.withReadingWeight(), color = palette.text,
            )
            SyButton(
                "停止并取消待发项", variant = SyButtonVariant.Danger,
                modifier = Modifier.fillMaxWidth().testTag("composer-stop-confirm"),
                onClick = {
                    stopSource.ifCurrent {
                        if (confirmingStop) {
                            confirmingStop = false
                            onStop()
                        }
                    }
                },
            )
            SyButton(
                stringResource(R.string.common_cancel), onClick = { confirmingStop = false },
                modifier = Modifier.fillMaxWidth(), variant = SyButtonVariant.Ghost,
            )
        }
    }

    @Composable
    fun PrimaryActionControl() {
        val stopPrimary = state.running
        SyComposerAction(
            icon = if (stopPrimary) FeatherIcons.Square else FeatherIcons.ArrowUp,
            iconSize = 21.dp,
            tint = palette.onAccent,
            contentDescription = when {
                stopPrimary && state.queuedInputCount > 0 -> "停止任务并取消 ${state.queuedInputCount} 个待发项"
                stopPrimary -> stringResource(R.string.chat_composer_stop)
                else -> stringResource(R.string.chat_composer_send)
            },
            modifier = Modifier.testTag(if (stopPrimary) "composer-stop" else "composer-send"),
            onClick = {
                if (!stopPrimary) submit() else stopSource.ifCurrent {
                    if (state.queuedInputCount == 0) onStop() else {
                        keyboardController?.hide()
                        confirmingStop = true
                    }
                }
            },
            enabled = (stopPrimary && composerBound) || canSend,
            containerColor = palette.accent,
            disabledTint = palette.supporting,
            disabledContainerColor = palette.surface,
            visualSize = 36.dp,
        )
    }

    val draftContent: @Composable () -> Unit = {
        if (!composerBound && !state.loading) {
            Text(
                stringResource(R.string.local_composer_binding_sync),
                modifier = Modifier.testTag("composer-binding-sync"),
                style = TrailType.metadata.withTrailReadingWeight(),
                color = palette.text,
            )
        }
        if (submissionUnconfirmed) {
            Text(
                stringResource(R.string.local_composer_send_unconfirmed),
                modifier = Modifier.testTag("composer-send-unconfirmed").composerPoliteFeedback(),
                style = SyType.caption11.withReadingWeight(),
                color = palette.danger,
            )
        }
        if (state.planMode) {
            Text(stringResource(R.string.composer_plan_active),
                modifier = Modifier.testTag("composer-plan-state"),
                style = TrailType.metadata.withTrailReadingWeight(), color = palette.accentStrong)
        }
        if (!submissionPending && state.running &&
            (input.isNotBlank() || attachments.isNotEmpty())) {
            LocalWorkSteeringChoice(
                selected = reviewAdjustment,
                showSteering = showAdjustment,
                onToggle = { reviewAdjustment = !reviewAdjustment },
                onSubmit = if (canSend) { { submit() } } else null,
                onSubmitTask = if (canSend && showAdjustment && reviewAdjustment) {
                    { submit(ComposerDelivery.ADJUST) }
                } else null,
                onDismiss = {
                    reviewAdjustment = false
                    steeringChoiceDismissed = true
                },
            )
        }
        if (attachments.size > 1 || attachmentImportProgress != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    if (attachmentImportProgress != null) {
                        "正在添加附件 ${attachmentImportProgress.first}/${attachmentImportProgress.second}"
                    } else "已添加 ${attachments.size} 个附件",
                    modifier = Modifier.weight(1f),
                    style = TrailType.metadata.withTrailReadingWeight(),
                    color = palette.supporting,
                )
                if (attachmentImportProgress != null && onCancelAttachmentImport != null) {
                    SyButton(
                        text = if (attachmentImportProgress.second > 1) "跳过此项" else "取消添加",
                        onClick = onCancelAttachmentImport,
                        variant = SyButtonVariant.Ghost,
                        size = SyButtonSize.Small,
                        modifier = Modifier.testTag("composer-cancel-import"),
                    )
                } else if (attachments.isNotEmpty() && attachmentImportProgress == null) {
                    SyButton("清空", onClearAttachments,
                        variant = SyButtonVariant.Ghost, size = SyButtonSize.Small)
                }
            }
        }
        if (attachments.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().testTag("composer-attachments"),
                horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
            ) {
                items(
                    items = attachments.mapIndexed { index, attachment -> index to attachment },
                    key = { (index, attachment) -> "$index:${attachment.relativePath}" },
                ) { (index, attachment) ->
                    val target = localAttachmentActionTarget(index, attachment.name)
                    fun stillSelected() = currentSessionId == state.sessionId &&
                        currentBinding == state.composerIdentity &&
                        currentAttachments.getOrNull(index) == attachment && attachments.getOrNull(index) == attachment
                    val remove = { if (stillSelected()) onRemoveAttachment(index) }
                    if (attachment.mediaType.startsWith("image/")) {
                        ImportedImageAttachmentTile(
                            attachment = attachment,
                            target = target,
                            workspacePath = state.workspacePath,
                            onRemove = remove,
                        )
                    } else {
                        ImportedAttachmentRow(
                            workspacePath = state.workspacePath,
                            identity = state.composerIdentity,
                            attachment = attachment,
                            target = target,
                            onSelectPages = onSelectPdfPages?.let { select ->
                                { pages -> if (stillSelected()) select(index, pages) }
                            },
                            onRemove = remove,
                        )
                    }
                }
            }
        }

    }

    @Composable
    fun ConfigurationControls() {
        LocalComposerCapabilityActions(
            profile = activeModelProfile,
            withTools = withTools,
            reasoningMode = reasoningMode,
            temperatureLevel = temperatureLevel,
            temperaturePosition = temperaturePosition,
            temperatureEnabled = temperatureEnabled,
            temperatureSaveFailed = temperatureSaveFailed,
            temperatureSaving = temperatureSaving,
            onTemperatureLevelChange = { if (!state.running) onTemperatureLevelChange(it) },
            running = state.running,
            showLabels = false,
            openPanel = capabilityPanel,
            onSelectPanel = { capabilityPanel = it },
            onReasoningModeChange = { if (!state.running) onReasoningModeChange(it) },
        )
        LocalComposerPlanAction(
            selected = state.planMode,
            enabled = !state.running,
            waitingForApproval = state.pendingQuestion?.let(::localPlanReviewOf) != null,
            onToggle = { onPlanModeChange(!state.planMode) },
        )
    }

    val density = LocalDensity.current
    TrailComposerDock(Modifier.testTag(SY_CONVERSATION_COMPOSER_TAG)) {
        // A tall keyboard/approval panel never takes model or stop out of the reachable rail.
        val compact = maxHeight < (112f + 44f * density.fontScale).dp
        val bodyStyle = TrailType.body.withTrailReadingWeight()
        val lineHeight = with(density) { bodyStyle.lineHeight.toDp().value }
        val cap = if (compact) 1 else localComposerMaxLines((maxHeight.value - 56f).coerceAtLeast(0f), lineHeight)
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.weight(1f, fill = false)) {
                ComposerDraftViewport(state.sessionId) {
                    draftContent()
                    if (compact) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().testTag("composer-configuration-actions"),
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                        ) {
                            ConfigurationControls()
                            TaskControl()
                        }
                    }
                }
            }
            LocalConversationComposerActions(
                compact = compact,
                editorControl = {
                    TrailDraftField(
                        value = input,
                        onValueChange = onInputChange,
                        placeholder = stringResource(R.string.local_message_hint),
                        modifier = Modifier.testTag(SY_COMPOSER_FIELD_TAG),
                        maxLines = cap,
                        compact = compact,
                        visualTransformation = skillCallTransformation,
                        onFocusChanged = onFocusChanged,
                    )
                },
                menuControl = { AttachmentControl() },
                modelControl = { ModelControl(it) },
                capabilityControls = { ConfigurationControls() },
                taskControl = { TaskControl() },
                primaryAction = { PrimaryActionControl() },
            )
        }
    }
}

internal fun Modifier.composerPoliteFeedback(): Modifier = semantics { liveRegion = LiveRegionMode.Polite }

internal fun localAttachmentActionTarget(index: Int, name: String): String =
    "第 " + (index + 1) + " 个附件：" + name

@Composable
private fun ImportedImageAttachmentTile(
    attachment: LocalImportedAttachment,
    target: String,
    workspacePath: String,
    onRemove: () -> Unit,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    var thumbnail by remember(attachment.relativePath, workspacePath) {
        mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    }
    var unavailable by remember(attachment.relativePath, workspacePath) { mutableStateOf(false) }
    LaunchedEffect(attachment.relativePath, workspacePath) {
        thumbnail = withContext(Dispatchers.IO) {
            decodeLocalAttachmentThumbnail(
                workspacePath = workspacePath,
                relativePath = attachment.relativePath,
                targetPx = 256,
            )
        }
        unavailable = thumbnail == null
    }
    Box(
        modifier = Modifier
            .size(88.dp)
            .clip(SyShapes.block)
            .background(colors.selected)
            .border(1.dp, colors.border, SyShapes.block),
    ) {
        thumbnail?.let { image ->
            Image(
                bitmap = image,
                contentDescription = target,
                modifier = Modifier.fillMaxWidth().size(88.dp).clip(SyShapes.block),
            )
        }
        if (unavailable) {
            Icon(
                imageVector = FeatherIcons.Image,
                contentDescription = "无法预览" + target,
                tint = colors.textSecondary,
                modifier = Modifier.align(Alignment.Center).size(24.dp).composerPoliteFeedback(),
            )
        }
        SyIconButton(
            icon = FeatherIcons.X,
            contentDescription = stringResource(R.string.common_remove) + target,
            onClick = onRemove,
            modifier = Modifier.align(Alignment.TopEnd),
            iconSize = 16.dp,
            tint = colors.text,
            containerColor = colors.canvas.copy(alpha = 0.82f),
        )
    }
}

/** Consistent, readable sizes for compact file chips. */
internal fun localAttachmentDisplaySize(bytes: Long): String = when {
    bytes < 1_024L -> "$bytes B"
    bytes < 1_048_576L -> "${bytes / 1_024L} KB"
    bytes < 1_073_741_824L -> java.lang.String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1_048_576.0)
    else -> java.lang.String.format(java.util.Locale.ROOT, "%.2f GB", bytes / 1_073_741_824.0)
}

@Composable
private fun ImportedAttachmentRow(
    workspacePath: String,
    identity: com.labteto.dshmobile.uicontract.UiSessionIdentity?,
    attachment: LocalImportedAttachment,
    target: String,
    onRemove: () -> Unit,
    onSelectPages: ((List<Int>) -> Unit)? = null,
) {
    val isPdf = attachment.canSelectPdfPages()
    var selectPages by remember(attachment, identity, workspacePath) { mutableStateOf(false) }
    if (selectPages && onSelectPages != null) {
        LocalPdfPageSelectionDialog(attachment, workspacePath, identity, onDismiss = { selectPages = false }) {
            onSelectPages(it)
            selectPages = false
        }
    }
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val kind = attachment.name.substringAfterLast('.', "").uppercase()
        .takeIf { it.length in 1..7 } ?: "文件"
    Row(
        modifier = Modifier
            .widthIn(max = 276.dp)
            .heightIn(min = 60.dp)
            .clip(SyShapes.block)
            .background(colors.selected.copy(alpha = 0.55f))
            .border(1.dp, colors.border, SyShapes.block)
            .padding(start = SyMetric.gapMd, end = SyMetric.gapXs, top = SyMetric.gapSm, bottom = SyMetric.gapSm),
        horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = FeatherIcons.FileText,
            contentDescription = null,
            modifier = Modifier.size(19.dp),
            tint = colors.textSecondary,
        )
        Column(modifier = Modifier.weight(1f, fill = false)) {
            Text(
                attachment.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = SyType.small13Strong.withReadingWeight(),
                color = colors.text,
            )
            Text(
                when {
                    attachment.pdfPages.isNotEmpty() ->
                        stringResource(R.string.local_pdf_selected_pages, attachment.pdfPages.joinToString(", "))
                    isPdf && onSelectPages != null -> "自动读取 · 可选页"
                    isPdf -> stringResource(R.string.local_pdf_auto_pages)
                    else -> "$kind · ${localAttachmentDisplaySize(attachment.bytes)}"
                },
                maxLines = 1,
                style = SyType.caption11.withReadingWeight(),
                color = colors.textSecondary,
            )
        }
        if (isPdf && onSelectPages != null) SyIconButton(
            icon = FeatherIcons.FileText,
            contentDescription = stringResource(R.string.local_pdf_choose_pages) + "，" + target,
            onClick = { selectPages = true },
            iconSize = 18.dp,
        )
        SyIconButton(
            icon = FeatherIcons.X,
            contentDescription = stringResource(R.string.common_remove) + target,
            onClick = onRemove,
            iconSize = 16.dp,
            tint = colors.textSecondary,
        )
    }
}
