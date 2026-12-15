package com.labteto.dshmobile.ui.screens.local

import com.shenyan.designsystem.foundation.SyMetric
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailListRow




import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import com.shenyan.designsystem.components.SyFlatSurface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.presentation.editableChatUserText
import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.local.session.LocalMessageBlock
import com.labteto.dshmobile.local.session.LocalMessageMediaSource
import com.labteto.dshmobile.local.session.visibleBlocks
import com.labteto.dshmobile.ui.components.rememberHapticPulse
import com.labteto.dshmobile.local.model.LocalMediaKind
import com.labteto.dshmobile.local.model.visibleAssistantText
import com.labteto.dshmobile.ui.shenyan.SyContextActionMenu
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.shenyan.SyMenuItem
import com.labteto.dshmobile.ui.components.StateDot
import com.labteto.dshmobile.ui.components.StateDotState
import com.labteto.dshmobile.ui.components.ThinkingRow
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun localResourcePressureLabel(pressure: String): String = stringResource(
    when (pressure.lowercase()) {
        "high" -> R.string.local_resource_pressure_high
        "medium" -> R.string.local_resource_pressure_medium
        else -> R.string.local_resource_pressure_low
    },
)

@Composable
internal fun localConversationModeLabel(mode: LocalConversationMode): String = stringResource(
    when (mode) {
        LocalConversationMode.INDEPENDENT -> R.string.local_context_source_independent
        LocalConversationMode.PROJECT -> R.string.local_context_source_project
        LocalConversationMode.CONTINUATION -> R.string.local_context_source_continuation
    },
)

@Composable
internal fun localJobStatusLabel(status: String): String = when (status) {
    "running" -> stringResource(R.string.jobs_running)
    "dormant" -> stringResource(R.string.jobs_waiting_message)
    "completed" -> stringResource(R.string.jobs_completed)
    "killed", "cancelled" -> stringResource(R.string.jobs_killed)
    "failed" -> stringResource(R.string.jobs_failed)
    "interrupted" -> stringResource(R.string.local_run_job_interrupted)
    else -> status
}

@Composable
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
internal fun LocalMessageRow(
    message: LocalHarnessMessage,
    workspacePath: String = "",
    canEdit: Boolean,
    canRegenerate: Boolean,
    onEdit: (LocalHarnessMessage) -> Unit,
    onRegenerate: (String) -> Boolean,
    streaming: Boolean = false,
    skillDisplayNames: Map<String, String> = emptyMap(),
    onLocateSourceMemory: ((LocalHarnessMessage) -> Unit)? = null,
    onCreateMedia: ((LocalHarnessMessage, LocalMediaKind) -> Unit)? = null,
    onEditGeneratedImage: ((LocalHarnessMessage) -> Unit)? = null,
    onCreateDocument: ((LocalHarnessMessage) -> Unit)? = null,
    onFeedback: ((String) -> Unit)? = null,
    onMessageLongClick: (() -> Unit)? = null,
    showCreationShortcut: Boolean = true,
    showTurnTime: Boolean = false,
) {
    val palette = LocalTrailColors.current
    val pulse = rememberHapticPulse()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val showFeedback = onFeedback ?: { text: String ->
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }
    val copiedMessage = stringResource(R.string.chat_copy_success)
    val regenerateFailedMessage = stringResource(R.string.local_regenerate_reply_failed)
    var copied by remember(message.id, message.content) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }
    val pressAnchor = remember(message.id) { ContextMenuPressAnchor() }
    var menuAnchor by remember(message.id) { mutableStateOf<IntOffset?>(null) }
    when (message.role) {
        "user" -> {
            var actionsOpen by remember(message.id) { mutableStateOf(false) }
            val copyText = editableChatUserText(message)
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(TrailSpace.gap12),
            ) {
                if (showTurnTime) TrailConversationTurnTime(message.createdAt)
                Box {
                    Box(
                        modifier = pressAnchor.observe(Modifier).combinedClickable(
                            onClick = { actionsOpen = false },
                            onLongClick = onMessageLongClick ?: {
                                pulse()
                                menuAnchor = pressAnchor.point
                                actionsOpen = true
                            },
                        ),
                    ) {
                        LocalUserMessageContent(
                            message = message,
                            workspacePath = workspacePath,
                            showSkillNames = true,
                            skillDisplayNames = skillDisplayNames,
                        )
                    }
                    SyContextActionMenu(
                        expanded = actionsOpen,
                        onDismiss = { actionsOpen = false },
                        touchAnchor = menuAnchor,
                        items = buildList {
                            if (copyText.isNotBlank()) {
                                add(
                                    SyMenuItem(
                                        text = stringResource(R.string.common_copy),
                                        icon = FeatherIcons.Copy,
                                        onClick = {
                                            clipboard.setText(AnnotatedString(copyText))
                                            showFeedback(copiedMessage)
                                        },
                                    ),
                                )
                            }
                            if (canEdit) {
                                add(
                                    SyMenuItem(
                                        text = stringResource(R.string.local_edit_user_message),
                                        icon = FeatherIcons.Edit3,
                                        onClick = { onEdit(message) },
                                    ),
                                )
                            }
                            if (onLocateSourceMemory != null) {
                                add(
                                    SyMenuItem(
                                        text = stringResource(R.string.chat_locate_message_memory),
                                        icon = FeatherIcons.BookOpen,
                                        onClick = { onLocateSourceMemory(message) },
                                    ),
                                )
                            }
                            if (copyText.isNotBlank()) onCreateMedia?.let { create ->
                                addAll(fluidMessageMediaItems(message.copy(content = copyText), create))
                            }
                            if (!streaming && editableGeneratedImage(message.visibleBlocks()) != null) {
                                onEditGeneratedImage?.let { edit ->
                                    add(SyMenuItem(
                                        text = stringResource(R.string.media_chat_edit_generated_image),
                                        icon = FeatherIcons.Edit3,
                                        onClick = { edit(message) },
                                    ))
                                }
                            }
                        },
                    )
                }
            }
        }

        "system" -> Text(
            text = message.content,
            style = TrailType.body.withTrailReadingWeight(),
            color = if (message.content.startsWith("执行失败：")) palette.danger else palette.supporting,
            modifier = Modifier.fillMaxWidth().padding(vertical = SyMetric.gapMd),
        )

        "reasoning" -> ChatThinkingRow(listOf(message), streaming = streaming)
        "tool", "progress" -> WorkTimelineStepRow(message, workspacePath = workspacePath)

        else -> {
            var actionsOpen by remember(message.id) { mutableStateOf(false) }
            val visible = remember(message) { visibleReplyForActions(message) }
            val copyableContent = visible.content
            // Primary actions live on the toolbar; the overflow contains only secondary actions.
            // Long-press and the overflow button open this SAME set of actions.
            val secondaryActions = buildList {
                if (!streaming && visible.blocks.isNotEmpty()) onCreateDocument?.let { create ->
                    add(SyMenuItem(
                        text = "为此回复生成交互文档",
                        icon = FeatherIcons.FileText,
                        onClick = { create(visible) },
                    ))
                }
                if (!streaming && editableGeneratedImage(visible.blocks) != null) {
                    onEditGeneratedImage?.let { edit ->
                        add(SyMenuItem(
                            text = stringResource(R.string.media_chat_edit_generated_image),
                            icon = FeatherIcons.Edit3,
                            onClick = { edit(visible) },
                        ))
                    }
                }
                if (!streaming && copyableContent.isNotBlank()) onCreateMedia?.let { create ->
                    // Keep image creation available on old replies, without a primary button on each.
                    val actions = fluidMessageMediaItems(visible, create)
                    addAll(if (showCreationShortcut) actions.drop(1) else actions)
                }
            }
            val longPress = onMessageLongClick ?: if (secondaryActions.isNotEmpty()) {
                {
                    pulse()
                    menuAnchor = pressAnchor.point
                    actionsOpen = true
                }
            } else null
            val currentLongPress by rememberUpdatedState(longPress)
            val actionLabel = stringResource(R.string.fluid_message_actions)
            // No click action or merged semantics on the whole reply: headings, links and native
            // selection remain independently reachable. Unclaimed long presses open the same menu.
            val readingModifier = Modifier.fillMaxWidth().testTag("messageActionSurface:${message.id}")
                .then(if (longPress == null) Modifier else pressAnchor.observe(Modifier)
                    .semantics {
                        onLongClick(label = actionLabel) {
                            currentLongPress?.invoke()
                            true
                        }
                    }
                    .pointerInput(message.id) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val press = awaitLongPressOrCancellation(down.id)
                            if (press != null && !press.isConsumed) currentLongPress?.invoke()
                        }
                    })
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Column(
                    readingModifier, verticalArrangement = Arrangement.spacedBy(TrailSpace.gap16),
                ) {
                    LocalAssistantMessageContent(visible.blocks, streaming, workspacePath)
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth().testTag("messageActionToolbar:${message.id}"),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (copyableContent.isNotBlank()) {
                        CompactMessageAction(
                            icon = if (copied) FeatherIcons.Check else FeatherIcons.MessageCopy,
                            iconSize = 22.dp,
                            contentDescription = if (copied) copiedMessage else stringResource(R.string.chat_copy_answer),
                            onClick = {
                                clipboard.setText(AnnotatedString(copyableContent))
                                copied = true
                                showFeedback(copiedMessage)
                            },
                        )
                    }
                    if (canRegenerate) CompactMessageAction(
                        icon = FeatherIcons.Retry,
                        iconSize = 22.dp,
                        contentDescription = stringResource(R.string.local_regenerate_reply),
                        onClick = {
                            if (!onRegenerate(message.id)) {
                                showFeedback(regenerateFailedMessage)
                            }
                        },
                    )
                    // 创作是独立的明确入口；正文长按继续保留原生选词能力。
                    onCreateMedia?.takeIf { showCreationShortcut && !streaming && copyableContent.isNotBlank() }?.let { create ->
                        TrailButton(
                            label = stringResource(R.string.fluid_message_create),
                            onClick = { create(visible, LocalMediaKind.IMAGE) },
                            modifier = Modifier.testTag("messageCreate:${message.id}"),
                            kind = TrailButtonKind.QUIET,
                        )
                    }
                    // Shared anchored menu for both long press and the visible overflow.
                    if (secondaryActions.isNotEmpty()) {
                        Box {
                            CompactMessageAction(
                                icon = FeatherIcons.MoreVertical,
                                contentDescription = stringResource(R.string.fluid_message_actions),
                                onClick = { menuAnchor = null; actionsOpen = true },
                            )
                            SyContextActionMenu(
                                expanded = actionsOpen,
                                onDismiss = { actionsOpen = false },
                                items = secondaryActions,
                                touchAnchor = menuAnchor,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Records the active down position without taking the gesture from selection or scrolling. */
internal class ContextMenuPressAnchor {
    private var coordinates: LayoutCoordinates? = null
    var point: IntOffset? = null
        private set

    fun observe(modifier: Modifier): Modifier = modifier
        .onGloballyPositioned { coordinates = it }
        .pointerInput(this@ContextMenuPressAnchor) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                point = coordinates?.takeIf { it.isAttached }?.localToWindow(down.position)
                    ?.takeIf { it.x.isFinite() && it.y.isFinite() }
                    ?.let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) }
                try {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                    } while (event.changes.any { it.pressed })
                } finally {
                    point = null
                }
            }
        }
}

/** Model-produced image only; user-uploaded and tool images are not generated assets. */
internal fun editableGeneratedImage(blocks: List<LocalMessageBlock>): LocalMessageBlock.Image? =
    blocks.filterIsInstance<LocalMessageBlock.Image>()
        .firstOrNull { it.source == LocalMessageMediaSource.MODEL }

@Composable
private fun LocalUserMessageContent(
    message: LocalHarnessMessage,
    workspacePath: String,
    showSkillNames: Boolean,
    skillDisplayNames: Map<String, String>,
) {
    val palette = LocalTrailColors.current
    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
    ) {
        message.visibleBlocks().forEach { block ->
            when (block) {
                is LocalMessageBlock.Text -> if (block.text.isNotBlank()) {
                    val shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp,
                        bottomStart = 18.dp, bottomEnd = 6.dp)
                    Text(
                        if (showSkillNames) localSkillCallDisplayText(block.text, skillDisplayNames) else block.text,
                        color = palette.text, style = TrailType.body.withTrailReadingWeight(),
                        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(.87f).clip(shape)
                            .background(palette.input).padding(horizontal = TrailSpace.gap16, vertical = 10.dp),
                    )
                }
                is LocalMessageBlock.Image -> LocalTranscriptImage(
                    image = block,
                    workspacePath = workspacePath, wide = false,
                )
                is LocalMessageBlock.File -> LocalTranscriptFile(block, workspacePath)
                is LocalMessageBlock.Unknown -> LocalTranscriptUnknown(block)
            }
        }
    }
}

/**
 * Keep Markdown and model-visible text contiguous until a media boundary. Besides avoiding
 * broken Markdown across adjacent text chunks, this filters legacy thinking markers even
 * when the opening tag spans multiple persisted Text blocks. Media order is unchanged.
 */
internal fun localVisibleAssistantBlocks(message: LocalHarnessMessage): List<LocalMessageBlock> = buildList {
    val source = message.visibleBlocks()
    // A saved image between two fragments must not prematurely end a legacy hidden prefix.
    // Resolve its length across text blocks, then consume it in place without reordering media.
    var hidden = if (source.size > 1 && source.any { it !is LocalMessageBlock.Text }) {
        val combined = source.filterIsInstance<LocalMessageBlock.Text>().joinToString("") { it.text }
        combined.length - visibleAssistantText(combined).length
    } else 0
    val text = StringBuilder()
    fun flushText() {
        if (text.isEmpty()) return
        val visible = visibleAssistantText(text.toString())
        if (visible.isNotBlank()) add(LocalMessageBlock.Text(visible))
        text.clear()
    }
    source.forEach { block ->
        when (block) {
            is LocalMessageBlock.Text -> {
                val skip = minOf(hidden, block.text.length)
                hidden -= skip
                text.append(block.text, skip, block.text.length)
            }
            else -> {
                flushText()
                add(block)
            }
        }
    }
    flushText()
}

/** Copy, image prompts and toolbar actions use exactly the displayed answer, never the raw fallback. */
internal fun visibleReplyForActions(message: LocalHarnessMessage): LocalHarnessMessage {
    val blocks = localVisibleAssistantBlocks(message)
    val text = blocks.filterIsInstance<LocalMessageBlock.Text>().joinToString("\n\n") { it.text }
    return message.copy(content = text, blocks = blocks)
}

@Composable
private fun LocalAssistantMessageContent(
    blocks: List<LocalMessageBlock>,
    streaming: Boolean,
    workspacePath: String,
) {
    blocks.forEach { block ->
        when (block) {
            is LocalMessageBlock.Text -> {
                val body = block.text
                if (body.isNotBlank()) {
                    TrailConversationMarkdown(body, streaming = streaming)
                }
            }
            is LocalMessageBlock.Image -> LocalTranscriptImage(
                image = block,
                workspacePath = workspacePath,
            )
            is LocalMessageBlock.File -> LocalTranscriptFile(block, workspacePath)
            is LocalMessageBlock.Unknown -> LocalTranscriptUnknown(block)
        }
    }
}

@Composable
internal fun LocalTranscriptImage(
    image: LocalMessageBlock.Image,
    workspacePath: String,
    wide: Boolean = true,
) {
    val palette = LocalTrailColors.current
    var showingImage by remember(workspacePath, image.relativePath) { mutableStateOf(false) }
    val file = remember(workspacePath, image.relativePath) {
        resolveLocalTranscriptFile(workspacePath, image.relativePath)
    }
    var bitmap by remember(workspacePath, image.relativePath) {
        mutableStateOf<ImageBitmap?>(null)
    }
    var loading by remember(workspacePath, image.relativePath) { mutableStateOf(true) }
    LaunchedEffect(workspacePath, image.relativePath) {
        loading = true
        bitmap = if (file == null) null else withContext(Dispatchers.IO) {
            decodeLocalAttachmentThumbnail(
                workspacePath = workspacePath,
                relativePath = image.relativePath,
                targetPx = 720,
            )
        }
        loading = false
    }
    val ratio = if (
        image.width != null &&
        image.height != null &&
        image.width > 0 &&
        image.height > 0
    ) {
        (image.width.toFloat() / image.height.toFloat()).coerceIn(0.45f, 2.2f)
    } else {
        1f
    }
    val shape = RoundedCornerShape(TrailSpace.radiusMedia)
    val openLabel = stringResource(R.string.media_chat_open_result)
    val modifier = Modifier.widthIn(max = 480.dp)
        .fillMaxWidth(if (wide) 1f else .80f).aspectRatio(ratio)
        .clip(shape).background(palette.surface).border(1.dp, palette.divider, shape)
        .clickable(enabled = file != null, role = Role.Button, onClickLabel = openLabel) { showingImage = true }
    val loaded = bitmap
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = image.name,
            contentScale = ContentScale.Fit,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
            ) {
                Icon(
                    FeatherIcons.Image,
                    contentDescription = image.name,
                    tint = palette.supporting,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    stringResource(if (loading) R.string.warm_image_loading
                        else R.string.warm_image_unavailable),
                    color = palette.supporting,
                    style = TrailType.metadata.withTrailReadingWeight(),
                )
            }
        }
    }
    if (showingImage && file != null) {
        MediaImageDetailDialog(
            file = file,
            remoteUrl = null,
            onDismiss = { showingImage = false },
        )
    }
}

@Composable
private fun LocalTranscriptUnknown(block: LocalMessageBlock.Unknown) {
    val palette = LocalTrailColors.current
    Text(
        text = stringResource(R.string.local_unknown_message_block, block.kind),
        modifier = Modifier.clip(RoundedCornerShape(TrailSpace.radiusControl))
            .background(palette.surface).padding(horizontal = 12.dp, vertical = 8.dp),
        style = TrailType.support.withTrailReadingWeight(), color = palette.supporting,
    )
}

@Composable
internal fun LocalTranscriptFile(file: LocalMessageBlock.File, workspacePath: String) {
    val palette = LocalTrailColors.current
    val owner = LocalAttachmentReaderOwner.current
    val openWorkspace = com.labteto.dshmobile.ui.components.LocalFileOpener.current
    val imported = remember(file) { file.importedAttachment() }
    val canRead = if (imported != null) owner != null && LocalAttachmentInspection.current != null
        else openWorkspace != null
    var open by remember(owner, file, workspacePath, LocalSessionOverlayEpoch.current) { mutableStateOf(false) }
    if (open && owner != null && imported != null) {
        TranscriptAttachmentReader(owner, imported, workspacePath) { open = false }
    }
    val extension = file.name.substringAfterLast('.', "").take(8).uppercase()
    val details = if (canRead) listOfNotNull(extension.takeIf(String::isNotBlank),
        localAttachmentDisplaySize(file.bytes)).joinToString(" · ") else "当前会话暂时无法预览"
    TrailListRow(
        title = file.name, supporting = details,
        modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth()
            .clip(RoundedCornerShape(TrailSpace.radiusMedia)).background(palette.surface)
            .padding(horizontal = TrailSpace.gap12),
        enabled = canRead,
        onClick = if (canRead) {
            { if (imported != null) open = true else openWorkspace?.invoke(file.relativePath) }
        } else null,
        leading = {
            Box(
                modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(palette.trace),
                contentAlignment = Alignment.Center,
            ) {
                Icon(FeatherIcons.FileText, null, tint = palette.accentStrong, modifier = Modifier.size(18.dp))
            }
        },
        trailing = {
            if (canRead) Icon(FeatherIcons.ChevronRight, null,
                tint = palette.supporting, modifier = Modifier.size(16.dp))
        },
    )
}

@Composable
internal fun CompactMessageAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    iconSize: androidx.compose.ui.unit.Dp = 18.dp,
    iconRotation: Float = 0f,
) {
    val palette = LocalTrailColors.current
    SyFlatSurface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(SyMetric.touch),
        shape = RoundedCornerShape(8.dp),
        color = androidx.compose.ui.graphics.Color.Transparent,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) palette.accentStrong else palette.supporting,
                modifier = Modifier.size(iconSize).rotate(iconRotation),
            )
        }
    }
}

@Composable
internal fun ChatThinkingRow(
    messages: List<LocalHarnessMessage>,
    streaming: Boolean = false,
) {
    if (messages.isEmpty()) return
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
    ) {
        StateDot(if (streaming) StateDotState.Running else StateDotState.Done, size = 8.dp)
        Text(
            stringResource(if (streaming) R.string.local_process_thinking else R.string.local_work_thought),
            style = SyType.small13.withReadingWeight(),
            color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
        )
    }
}

internal const val MAX_LOCAL_IMAGE_SELECTION = 20


/** Never open an attachment that escapes the active workspace (including symlinks). */
internal fun resolveLocalTranscriptFile(workspacePath: String, relativePath: String): File? =
    runCatching {
        if (workspacePath.isBlank() || relativePath.isBlank()) return@runCatching null
        if (!com.labteto.dshmobile.local.files.isSafeLocalArtifactPath(relativePath)) return@runCatching null
        resolveLocalWorkspaceShareFiles(File(workspacePath), listOf(relativePath)).single()
    }.getOrNull()

internal fun decodeLocalAttachmentThumbnail(
    workspacePath: String,
    relativePath: String,
    targetPx: Int = 160,
): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
    val file = resolveLocalTranscriptFile(workspacePath, relativePath) ?: return@runCatching null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
    var sample = 1
    val target = targetPx.coerceIn(64, 2_048)
    while (bounds.outWidth / (sample * 2) >= target || bounds.outHeight / (sample * 2) >= target) {
        sample *= 2
    }
    BitmapFactory.decodeFile(
        file.absolutePath,
        BitmapFactory.Options().apply { inSampleSize = sample },
    )?.asImageBitmap()
}.getOrNull()
