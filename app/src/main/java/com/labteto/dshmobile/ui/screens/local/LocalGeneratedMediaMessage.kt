package com.labteto.dshmobile.ui.screens.local

import com.shenyan.designsystem.components.SyProgressBar
import com.shenyan.designsystem.foundation.SyPhase
import com.shenyan.designsystem.components.SyIconButton
import com.shenyan.designsystem.components.SyRadialActionMenu
import com.shenyan.designsystem.components.SyActionEntry
import com.labteto.dshmobile.local.model.belongsTo

import com.shenyan.designsystem.foundation.SyMetric
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import com.shenyan.designsystem.components.TrailIconAction
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailRule
import kotlin.math.roundToInt

import com.shenyan.designsystem.components.SyMaterialTier

import com.shenyan.designsystem.components.SyMaterialSurface
import com.shenyan.designsystem.components.SyMediaTransport
import com.shenyan.designsystem.components.SyMiniPlayer


import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.os.Build
import android.media.MediaMetadataRetriever
import android.widget.Toast
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.model.LocalMediaCreationJob
import com.labteto.dshmobile.local.model.LocalMediaCreationPhase
import com.labteto.dshmobile.local.model.LocalMediaKind
import com.labteto.dshmobile.local.model.LocalMediaOffer
import com.labteto.dshmobile.local.model.LocalMediaResult
import com.labteto.dshmobile.local.model.LocalMediaRevisionDraft
import com.labteto.dshmobile.local.model.LocalMediaVideoPhase
import com.labteto.dshmobile.local.model.LocalMediaVideoTask
import com.labteto.dshmobile.local.presentation.LocalArtifactUiItem
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyPopupMenu
import com.labteto.dshmobile.ui.shenyan.SyFullscreenMediaOverlay
import com.labteto.dshmobile.ui.shenyan.SyMenuItem
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A visible media asset keeps its own deletion identity, including inside image galleries. */
@Composable
internal fun MediaDeleteTarget(
    id: String,
    onDelete: suspend (String) -> Unit,
    enabled: Boolean = true,
    isVideo: Boolean = false,
    content: @Composable ((() -> Unit)?) -> Unit,
) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirming by remember(id) { mutableStateOf(false) }
    var deleting by remember(id) { mutableStateOf(false) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    val requestDelete: (() -> Unit)? = if (enabled) {
        { if (!deleting) { error = null; confirming = true } }
    } else null
    content(requestDelete)
    if (confirming) {
        ConfirmDialog(
            title = resources.getString(R.string.media_studio_delete_record),
            body = resources.getString(if (isVideo) R.string.media_delete_video_warning
                else R.string.media_studio_confirm_delete),
            confirmLabel = resources.getString(R.string.media_studio_delete_confirm),
            onDismiss = { if (!deleting) confirming = false },
            onConfirm = {
                if (!deleting) {
                    deleting = true
                    scope.launch {
                        try {
                            onDelete(id)
                            confirming = false
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) {
                            val message = failure.message ?: resources.getString(R.string.media_chat_delete_failed)
                            error = message
                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        } finally { deleting = false }
                    }
                }
            },
        )
    }
    error?.let {
        Text(it, style = SyType.caption11.withReadingWeight(),
            color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
    }
}

/**
 * Chat-native presentation of persisted media work. The attached result is NOT a text turn,
 * so a fictional persona/model never gets a fabricated speech message in its history.
 */
/**
 * Pending receipts live in the same lazy list slot as the eventual generated result.
 * A process restart replaces SUBMITTING by OUTCOME_UNKNOWN, never by a fake success.
 */
@Composable
internal fun LocalCreationJobMessageRow(
    job: LocalMediaCreationJob,
    viewModel: LocalMediaStudioViewModel,
    inline: Boolean = false,
) {
    val resources = LocalResources.current
    val phase = when (job.phase) {
        LocalMediaCreationPhase.PREPARING -> R.string.media_creation_preparing
        LocalMediaCreationPhase.SAVING -> R.string.media_creation_saving
        LocalMediaCreationPhase.SAVE_FAILED -> R.string.media_creation_save_failed
        LocalMediaCreationPhase.SUBMITTING -> R.string.media_chat_creating_now
        LocalMediaCreationPhase.OUTCOME_UNKNOWN -> R.string.media_chat_creation_uncertain
        LocalMediaCreationPhase.FAILED -> R.string.media_chat_creation_failed
        LocalMediaCreationPhase.SUCCEEDED -> R.string.media_chat_creation_saved
    }
    val removable = job.phase in setOf(LocalMediaCreationPhase.OUTCOME_UNKNOWN,
        LocalMediaCreationPhase.FAILED, LocalMediaCreationPhase.SAVE_FAILED,
        LocalMediaCreationPhase.SUCCEEDED)
    MediaDeleteTarget(job.id, viewModel::dismissCreationJob, enabled = removable) { requestDelete ->
        MediaMessageCard(
        title = resources.getString(phase),
        subtitle = if (inline) "" else resources.getString(
            if (job.sourceMessageId.isNullOrBlank()) R.string.media_user_created else R.string.media_based_on_reply),
        inline = inline,
        onLongPress = requestDelete,
    ) {
        job.prompt?.let { prompt ->
            Text(prompt, style = SyType.small13.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
        }
        when (job.phase) {
            LocalMediaCreationPhase.PREPARING, LocalMediaCreationPhase.SAVING, LocalMediaCreationPhase.SUBMITTING -> {
                SyProgressBar(progress = null, phase = SyPhase.RUNNING)
                Text(resources.getString(R.string.media_chat_creating_hint),
                    style = SyType.caption11.withReadingWeight(), color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
            }
            LocalMediaCreationPhase.OUTCOME_UNKNOWN, LocalMediaCreationPhase.FAILED, LocalMediaCreationPhase.SAVE_FAILED -> {
                Text(job.error ?: resources.getString(R.string.media_chat_creation_uncertain_hint),
                    style = SyType.caption11.withReadingWeight(), color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
                Text(resources.getString(R.string.media_chat_creation_safe_retry),
                    style = SyType.caption11.withReadingWeight(), color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
            }
            LocalMediaCreationPhase.SUCCEEDED -> {
                Text(resources.getString(R.string.media_chat_creation_saved),
                    style = SyType.caption11.withReadingWeight(), color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
            }
        }
    }
    }
}

@Composable
internal fun LocalGeneratedMediaResultRow(
    result: LocalMediaResult,
    viewModel: LocalMediaStudioViewModel,
    onInsertText: (String) -> Unit,
    onRevise: (LocalMediaRevisionDraft) -> Unit = {},
    inline: Boolean = false,
    inArchive: Boolean = false,
    allowReuse: Boolean = true,
) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val file = remember(result.id, result.fileName) { viewModel.resultFile(result) }
    var error by remember(result.id) { mutableStateOf<String?>(null) }
    var showImageDetail by remember(result.id) { mutableStateOf(false) }
    val label = when (result.kind) {
        LocalMediaKind.IMAGE.name -> resources.getString(R.string.media_chat_image_done)
        LocalMediaKind.SPEECH.name -> resources.getString(R.string.media_chat_speech_done)
        LocalMediaKind.TRANSCRIBE.name -> resources.getString(R.string.media_chat_transcript_done)
        else -> resources.getString(R.string.media_chat_generic_result)
    }
    MediaDeleteTarget(result.id, viewModel::removeResult) { requestDelete ->
        MediaMessageCard(
        title = if (inline && result.kind == LocalMediaKind.IMAGE.name) "" else label,
        subtitle = if (inline) "" else resources.getString(
            if (result.sourceMessageId.isNullOrBlank()) R.string.media_user_created else R.string.media_based_on_reply),
        inline = inline,
        onLongPress = requestDelete,
    ) {
        when (result.kind) {
            LocalMediaKind.IMAGE.name -> {
                MediaInlinePicture(
                    file = file, remoteUrl = result.remoteUrl,
                    onOpen = { showImageDetail = true },
                    onLongPress = requestDelete,
                )
                if (showImageDetail) {
                    MediaImageDetailDialog(file, result.remoteUrl,
                        onDismiss = { showImageDetail = false },
                        retryOriginal = viewModel.originalImageRetry(result),
                        onDeleteRequest = requestDelete?.let { request ->
                            { showImageDetail = false; request() }
                        })
                }
            }
            LocalMediaKind.SPEECH.name -> {
                if (file != null) {
                    InlineSpeechPlayer(file)
                    if (inline) {
                        InlineReplyMediaActions(file, "audio/mpeg") { error = it }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
                            MediaSaveButton(file, "audio/mpeg")
                            SyButton(text = resources.getString(R.string.media_action_share), size = SyButtonSize.Small,
                                variant = SyButtonVariant.Ghost,
                                onClick = { shareMediaFile(context, file, "audio/mpeg") { error = it } })
                        }
                    }
                } else Text(resources.getString(R.string.media_chat_audio_missing), color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
            }
            LocalMediaKind.TRANSCRIBE.name -> {
                result.textOutput?.let { text ->
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(text, style = SyType.std14.withReadingWeight(),
                            color = com.shenyan.designsystem.foundation.LocalSyColors.current.text)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
                        if (allowReuse) SyButton(text = resources.getString(R.string.media_chat_insert_text), size = SyButtonSize.Small,
                            onClick = { onInsertText(text) })
                        SyButton(text = resources.getString(R.string.media_chat_copy), size = SyButtonSize.Small,
                            variant = SyButtonVariant.Ghost,
                            onClick = {
                                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                    .setPrimaryClip(ClipData.newPlainText(resources.getString(R.string.media_chat_transcription), text))
                            })
                    }
                }
            }
        }
        if (inArchive && requestDelete != null) SyButton(
            text = resources.getString(R.string.media_studio_delete_record), onClick = requestDelete,
            size = SyButtonSize.Small, variant = SyButtonVariant.Ghost,
        )
        if (allowReuse) LocalMediaRevisionDraft.from(result)?.let { draft ->
            SyButton(text = if (draft.kind == LocalMediaKind.TRANSCRIBE) resources.getString(R.string.media_recreate_transcribe_select_audio) else resources.getString(R.string.media_recreate_edit_and_generate),
                size = SyButtonSize.Small, variant = SyButtonVariant.Ghost,
                onClick = { onRevise(draft) })
        }
        error?.let { Text(it, style = SyType.caption11, color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary) }
    }
    }
}

/**
 * Bounded two-column gallery inside the unified reply. The owner is decided by the
 * transcript projection, never by image timestamps or file names.
 */
@Composable
internal fun ReplyMediaGrid(count: Int, content: @Composable (Int) -> Unit) {
    require(count in 2..4) { "Reply image gallery accepts only 2–4 images" }
    Column(verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
        modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp)) {
        (0 until count step 2).forEach { index ->
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm)) {
                Box(Modifier.weight(1f)) { content(index) }
                if (index + 1 < count) {
                    Box(Modifier.weight(1f)) { content(index + 1) }
                } else {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** Each image keeps its original owner, file handle, preview and share/save actions. */
@Composable
internal fun LocalReplyImageGallery(
    results: List<LocalMediaResult>,
    viewModel: LocalMediaStudioViewModel,
) {
    require(results.size in 2..4)
    var selectedId by remember { mutableStateOf<String?>(null) }
    MediaMessageCard(title = "", subtitle = "", inline = true) {
        ReplyMediaGrid(results.size) { index ->
            val image = results[index]
            androidx.compose.runtime.key(image.id) {
                val file = remember(image.id, image.fileName) { viewModel.resultFile(image) }
                MediaDeleteTarget(image.id, viewModel::removeResult) { requestDelete ->
                    MediaInlinePicture(
                        file, image.remoteUrl,
                        onOpen = { selectedId = image.id },
                        onLongPress = requestDelete,
                        contentDescription = "生成图片 ${index + 1} / ${results.size}",
                    )
                    if (selectedId == image.id) {
                        MediaImageDetailDialog(
                            file, image.remoteUrl,
                            onDismiss = { selectedId = null },
                            retryOriginal = viewModel.originalImageRetry(image),
                            onDeleteRequest = requestDelete?.let { request ->
                                { selectedId = null; request() }
                            },
                        )
                    }
                }
            }
        }
    }
}

/** A downloaded local video remains playable even after its signed remote URL expires. */
internal fun canPlayGeneratedVideo(
    phase: LocalMediaVideoPhase, localFileExists: Boolean, downloadUrl: String?,
): Boolean = phase == LocalMediaVideoPhase.SUCCEEDED &&
    (localFileExists || !downloadUrl.isNullOrBlank())

@Composable
internal fun LocalGeneratedVideoTaskRow(
    task: LocalMediaVideoTask,
    offers: List<LocalMediaOffer>,
    viewModel: LocalMediaStudioViewModel,
    onRevise: (LocalMediaRevisionDraft) -> Unit = {},
    inline: Boolean = false,
    inArchive: Boolean = false,
    allowReuse: Boolean = true,
) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // A retry may make the local file available without changing its persisted filename.
    val savedVideo = remember(task) { viewModel.videoFile(task) }
    val localVideo = savedVideo?.takeIf(File::isFile)
    val offer = remember(task.offerId, task.routeFingerprint, offers) {
        offers.firstOrNull { task.belongsTo(it) }
    }
    var refreshing by remember(task.id) { mutableStateOf(false) }
    var showingPlayer by remember(task.id) { mutableStateOf(false) }
    var error by remember(task.id) { mutableStateOf<String?>(null) }
    val phase = when (task.phase) {
        LocalMediaVideoPhase.SUBMITTING -> resources.getString(R.string.media_chat_submitting)
        LocalMediaVideoPhase.OUTCOME_UNKNOWN -> resources.getString(R.string.media_chat_outcome_unknown)
        LocalMediaVideoPhase.QUEUED -> resources.getString(R.string.media_chat_queued)
        LocalMediaVideoPhase.PROCESSING -> resources.getString(R.string.media_chat_processing)
        LocalMediaVideoPhase.SUCCEEDED -> resources.getString(R.string.media_chat_video_done)
        LocalMediaVideoPhase.FAILED -> resources.getString(R.string.media_chat_generation_failed)
    }
    val removable = task.phase in setOf(LocalMediaVideoPhase.OUTCOME_UNKNOWN,
        LocalMediaVideoPhase.SUCCEEDED, LocalMediaVideoPhase.FAILED)
    MediaDeleteTarget(task.id, viewModel::removeResult, enabled = removable, isVideo = true) { requestDelete ->
        MediaMessageCard(
        title = phase,
        subtitle = if (inline) "" else resources.getString(
            if (task.sourceMessageId.isNullOrBlank()) R.string.media_user_created else R.string.media_based_on_reply),
        inline = inline,
        onLongPress = requestDelete,
    ) {
        task.description?.let {
            Text(it, style = SyType.small13.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary, maxLines = 3,
                overflow = TextOverflow.Ellipsis)
        }
        if (canPlayGeneratedVideo(task.phase, savedVideo?.isFile == true, task.downloadUrl)) {
            if (showingPlayer) {
                InlineVideoPlayer(task.downloadUrl.orEmpty(), localVideo, onError = { error = it },
                    onCollapse = { showingPlayer = false })
            } else {
                MediaVideoPoster(localVideo, onPlay = { showingPlayer = true },
                    onLongPress = requestDelete)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
                if (localVideo != null) {
                    if (inline) {
                        InlineReplyMediaActions(localVideo, "video/mp4") { error = it }
                    } else {
                        MediaSaveButton(localVideo, "video/mp4")
                        SyButton(text = resources.getString(R.string.media_action_share), size = SyButtonSize.Small,
                            variant = SyButtonVariant.Ghost,
                            onClick = { shareMediaFile(context, localVideo, "video/mp4") { error = it } })
                    }
                } else {
                    // A local-only video has no remote open action; keep the nullable URL guarded.
                    task.downloadUrl?.takeIf(String::isNotBlank)?.let { remoteUrl ->
                        SyButton(text = resources.getString(R.string.media_chat_open_video), size = SyButtonSize.Small,
                            variant = SyButtonVariant.Ghost,
                            onClick = { openMediaUrl(context, remoteUrl) { error = it } })
                    }
                }
            }
        } else {
            task.lastError?.let {
                Text(it, style = SyType.caption11.withReadingWeight(),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
            }
            if (task.phase in setOf(LocalMediaVideoPhase.QUEUED, LocalMediaVideoPhase.PROCESSING)) {
                SyButton(text = if (refreshing) resources.getString(R.string.media_chat_polling) else resources.getString(R.string.media_chat_refresh_progress),
                    enabled = !refreshing && offer != null,
                    size = SyButtonSize.Small, onClick = {
                        val bound = offer ?: return@SyButton
                        scope.launch {
                            refreshing = true
                            error = null
                            try { viewModel.refreshVideo(bound, task.id) }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (failure: Exception) { error = failure.message ?: resources.getString(R.string.media_chat_refresh_failed) }
                            finally { refreshing = false }
                        }
                    })
            } else if (task.phase == LocalMediaVideoPhase.OUTCOME_UNKNOWN) {
                Text(resources.getString(R.string.media_chat_check_remote_task),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary, style = SyType.caption11.withReadingWeight())
            }
            if (offer == null && task.phase in setOf(LocalMediaVideoPhase.QUEUED, LocalMediaVideoPhase.PROCESSING)) {
                Text(resources.getString(R.string.media_chat_account_missing),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary, style = SyType.caption11.withReadingWeight())
            }
        }
        if (task.phase == LocalMediaVideoPhase.SUCCEEDED && localVideo == null) {
            SyButton(text = resources.getString(R.string.media_retry_save), size = SyButtonSize.Small,
                onClick = { scope.launch {
                    try { viewModel.retryVideoSave(task.id); error = null }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message }
                } })
            if (offer != null) SyButton(text = resources.getString(R.string.media_refresh_link), size = SyButtonSize.Small,
                onClick = { scope.launch {
                    try { viewModel.refreshVideo(offer, task.id) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = failure.message }
                } })
        }
        // Create a new task with an explicit confirmation; querying the old task remains read-only.
        if (inArchive && requestDelete != null) SyButton(
            text = resources.getString(R.string.media_studio_delete_record), onClick = requestDelete,
            size = SyButtonSize.Small, variant = SyButtonVariant.Ghost,
        )
        if (allowReuse && task.phase in setOf(LocalMediaVideoPhase.SUCCEEDED, LocalMediaVideoPhase.FAILED)) {
            SyButton(text = resources.getString(R.string.media_recreate_edit_and_generate), size = SyButtonSize.Small,
                variant = SyButtonVariant.Ghost,
                onClick = { onRevise(LocalMediaRevisionDraft.from(task)) })
        }
        task.lastError?.takeIf { task.phase == LocalMediaVideoPhase.SUCCEEDED }?.let {
            Text(it, style = SyType.caption11.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
        }
        error?.let { Text(it, color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
            style = SyType.caption11.withReadingWeight()) }
    }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun MediaMessageCard(
    title: String, subtitle: String, modifier: Modifier = Modifier,
    inline: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val palette = LocalTrailColors.current
    val gesture = if (onLongPress == null) Modifier else Modifier.combinedClickable(
        onClick = {}, onLongClick = onLongPress,
    )
    Column(
        modifier = modifier.then(gesture).fillMaxWidth(if (inline) 1f else 0.90f)
            .widthIn(max = if (inline) 640.dp else 470.dp)
            .padding(vertical = if (inline) SyMetric.gapSm else SyMetric.gapMd),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
    ) {
        if (title.isNotBlank() || subtitle.isNotBlank()) {
            Column(verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4)) {
                if (title.isNotBlank()) Text(title, modifier = Modifier.semantics { heading() },
                    style = TrailType.rowTitle.withTrailReadingWeight(), color = palette.text)
                if (subtitle.isNotBlank()) Text(subtitle, style = TrailType.metadata.withTrailReadingWeight(),
                    color = palette.supporting)
            }
        }
        content()
    }
}

/** One-tap public download, shared by the audio/video/image message actions. */
@Composable
private fun rememberMediaSaveAction(
    file: File?, onResult: (String?, String?) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember(file?.absolutePath) { mutableStateOf(false) }
    return {
        if (file != null && !saving) {
            saving = true
            scope.launch {
                try {
                    val location = withContext(Dispatchers.IO) {
                        com.labteto.dshmobile.local.files.LocalDownloadsPublisher.owned(context)
                            .publishOwnedFile(file)
                    }
                    onResult(location, null)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    onResult(null, failure.message ?: "无法保存到手机下载目录")
                } finally {
                    saving = false
                }
            }
        }
    }
}

@Composable
private fun MediaSaveButton(file: File, mime: String) {
    val resources = LocalResources.current
    var status by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    val save = rememberMediaSaveAction(file) { location, failure ->
        status = if (location != null) "已保存：手机存储/$location"
            else "保存失败：${failure ?: "未知错误"}"
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SyButton(text = resources.getString(R.string.media_action_save), size = SyButtonSize.Small,
            onClick = { status = null; save() })
        status?.let { Text(it, style = SyType.caption11.withReadingWeight()) }
    }
}

/**
 * Contextual save/share actions for media owned by a reply. Standalone media archive rows
 * retain their old visible controls. No new file or task ownership is introduced here.
 */
@Composable
internal fun InlineReplyMediaActions(file: File, mime: String, onError: (String) -> Unit) {
    val resources = LocalResources.current
    val context = LocalContext.current
    var open by remember(file.absolutePath) { mutableStateOf(false) }
    val save = rememberMediaSaveAction(file) { location, failure ->
        Toast.makeText(context, if (location != null) "已保存：手机存储/$location"
            else "保存失败：${failure ?: "未知错误"}", Toast.LENGTH_LONG).show()
    }
    Box {
        SyIconButton(
            icon = FeatherIcons.MoreVertical,
            contentDescription = resources.getString(R.string.fluid_message_actions),
            onClick = { open = true },
            modifier = Modifier.testTag("inlineMediaActions"),
            tint = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
        )
        SyPopupMenu(
            expanded = open,
            onDismiss = { open = false },
            items = listOf(
                SyMenuItem(text = resources.getString(R.string.media_action_save),
                    icon = FeatherIcons.Download,
                    onClick = { open = false; save() }),
                SyMenuItem(text = resources.getString(R.string.media_action_share),
                    icon = FeatherIcons.ArrowUp,
                    onClick = { open = false; shareMediaFile(context, file, mime, onError) }),
            ),
        )
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun MediaInlinePicture(
    file: File?, remoteUrl: String?, onOpen: (() -> Unit)? = null,
    contentDescription: String? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val resources = LocalResources.current
    var bitmap by remember(file?.absolutePath, remoteUrl) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(file?.absolutePath, remoteUrl) { mutableStateOf(true) }
    LaunchedEffect(file?.absolutePath, remoteUrl) {
        loading = true
        bitmap = withContext(Dispatchers.IO) { decodeMediaPreview(file, remoteUrl) }
        loading = false
    }
    val image = bitmap
    val ratio = image?.let { it.width.toFloat() / it.height.coerceAtLeast(1) }
        ?.coerceIn(0.62f, 1.9f) ?: 1.2f
    val surface = Modifier.fillMaxWidth().aspectRatio(ratio)
        .clip(SyShapes.block)
        .background(com.shenyan.designsystem.foundation.LocalSyColors.current.materialL3)
        .border(1.dp, com.shenyan.designsystem.foundation.LocalSyColors.current.border, SyShapes.block)
    val modifier = when {
        onLongPress != null -> surface.combinedClickable(
            onClick = { onOpen?.invoke() }, onLongClick = onLongPress)
        onOpen != null -> surface.clickable(onClick = onOpen)
        else -> surface
    }.testTag("mediaInlinePicture")
    if (image != null) {
        Image(bitmap = image, contentDescription = contentDescription
            ?: resources.getString(R.string.media_chat_generated_image),
            contentScale = ContentScale.Fit, modifier = modifier)
    } else {
        androidx.compose.foundation.layout.Box(modifier,
            contentAlignment = androidx.compose.ui.Alignment.Center) {
            Text(
                resources.getString(if (loading) R.string.warm_image_loading
                    else R.string.warm_image_unavailable),
                style = SyType.caption11.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
            )
        }
    }
}

private fun imageMime(file: File): String = when (file.extension.lowercase()) {
    "png" -> "image/png"
    "webp" -> "image/webp"
    "gif" -> "image/gif"
    "heic", "heif" -> "image/heic"
    else -> "image/jpeg"
}

private fun decodeMediaPreview(file: File?, remoteUrl: String?, maxEdge: Int = 1200): ImageBitmap? = runCatching {
    val bytes = when {
        file?.isFile == true -> {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0)
            var sample = 1
            while (bounds.outWidth / sample > maxEdge || bounds.outHeight / sample > maxEdge) sample *= 2
            return@runCatching BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )?.asImageBitmap()
        }
        remoteUrl != null -> {
            val uri = URI(remoteUrl)
            require(uri.scheme == "https" && uri.host != null && uri.port == -1)
            val connection = uri.toURL().openConnection() as HttpsURLConnection
            try {
                connection.connectTimeout = 8_000
                connection.readTimeout = 12_000
                connection.instanceFollowRedirects = false
                require(connection.responseCode == 200 && connection.contentType?.startsWith("image/") == true)
                require(connection.contentLengthLong in -1..12_000_000L)
                val output = ByteArrayOutputStream()
                connection.inputStream.use { stream ->
                    val chunk = ByteArray(8192)
                    while (true) {
                        val size = stream.read(chunk)
                        if (size < 0) break
                        require(output.size() + size <= 12_000_000)
                        output.write(chunk, 0, size)
                    }
                }
                output.toByteArray()
            } finally { connection.disconnect() }
        }
        else -> return@runCatching null
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    require(bounds.outWidth > 0 && bounds.outHeight > 0)
    var sample = 1
    while (bounds.outWidth / sample > maxEdge || bounds.outHeight / sample > maxEdge) sample *= 2
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
        BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()

/** The image and pan area stay separate from an exit and contextual actions. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun MediaImageDetailDialog(
    file: File?, remoteUrl: String?, onDismiss: () -> Unit,
    onDeleteRequest: (() -> Unit)? = null,
    retryOriginal: (suspend () -> File?)? = null,
    allowExport: Boolean = true,
) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val palette = LocalTrailColors.current
    var detail by remember(file?.absolutePath, remoteUrl) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(file?.absolutePath, remoteUrl) { mutableStateOf(true) }
    var actionsOpen by remember(file?.absolutePath, remoteUrl) { mutableStateOf(false) }
    var zoom by remember(file?.absolutePath, remoteUrl) { mutableFloatStateOf(1f) }
    var offsetX by remember(file?.absolutePath, remoteUrl) { mutableFloatStateOf(0f) }
    var offsetY by remember(file?.absolutePath, remoteUrl) { mutableFloatStateOf(0f) }
    var recovered by remember(file, remoteUrl) { mutableStateOf<File?>(null) }
    val localFile = (recovered ?: file)?.takeIf(File::isFile)
    var attempt by remember(file, remoteUrl) { mutableStateOf(0) }
    var failure by remember(file, remoteUrl) { mutableStateOf<String?>(null) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var rendered by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(file, remoteUrl, attempt) {
        loading = true
        failure = null
        try {
            if (attempt > 0 && localFile == null && retryOriginal != null) {
                recovered = retryOriginal()
                if (recovered == null) {
                    failure = resources.getString(R.string.warm_image_still_missing)
                    return@LaunchedEffect
                }
            }
            detail = withContext(Dispatchers.IO) {
                decodeMediaPreview(recovered ?: localFile, remoteUrl, maxEdge = 4096)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failure = resources.getString(R.string.warm_image_still_missing)
        } finally {
            loading = false
        }
    }
    val gesture = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (zoom * zoomChange).coerceIn(1f, 5f)
        val dx = imagePanBound(rendered.width, viewport.width, next)
        val dy = imagePanBound(rendered.height, viewport.height, next)
        zoom = next
        offsetX = (offsetX + panChange.x).coerceIn(-dx, dx)
        offsetY = (offsetY + panChange.y).coerceIn(-dy, dy)
    }
    val save = rememberMediaSaveAction(localFile) { location, failure ->
        Toast.makeText(context, if (location != null) "已保存：手机存储/$location"
            else "保存失败：${failure ?: "未知错误"}", Toast.LENGTH_LONG).show()
    }
    val actions = buildList {
        if (onDeleteRequest != null) add(SyMenuItem(
            text = resources.getString(R.string.media_studio_delete_record),
            icon = FeatherIcons.Trash2,
            onClick = onDeleteRequest,
            danger = true,
        ))
        if (!allowExport) return@buildList
        if (localFile != null) {
            add(SyMenuItem(
                text = resources.getString(R.string.media_action_save),
                icon = FeatherIcons.Download,
                onClick = save,
            ))
            add(SyMenuItem(
                text = resources.getString(R.string.media_action_share),
                icon = FeatherIcons.ArrowUp,
                onClick = { shareMediaFile(context, localFile, imageMime(localFile)) { error ->
                    Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
                } },
            ))
        } else remoteUrl?.takeIf(String::isNotBlank)?.let { url ->
            add(SyMenuItem(
                text = resources.getString(R.string.media_chat_share_url),
                icon = FeatherIcons.ArrowUp,
                onClick = { shareMediaUrl(context, url) { error ->
                    Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
                } },
            ))
        }
    }
    SyFullscreenMediaOverlay(
        onDismiss = onDismiss,
        dismissOnBackgroundTap = zoom <= 1f,
    ) {
        Column(
            Modifier.fillMaxSize().background(palette.paper).safeDrawingPadding()
                .padding(horizontal = TrailSpace.gap12),
        ) {
            Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
            ) {
                TrailIconAction(FeatherIcons.X, "关闭图片预览", onDismiss,
                    modifier = Modifier.testTag("trail-image-close"))
                Column(Modifier.weight(1f).padding(vertical = TrailSpace.gap8)) {
                    Text("图片预览", modifier = Modifier.semantics { heading() },
                        style = TrailType.topBar.withTrailReadingWeight(), color = palette.text)
                    Text(
                        when {
                            !allowExport -> "只读查看"
                            localFile != null -> "本机文件"
                            else -> "图片预览，不会保存到手机"
                        },
                        style = TrailType.metadata.withTrailReadingWeight(), color = palette.supporting,
                    )
                }
                if (actions.isNotEmpty()) Box {
                    TrailIconAction(
                        FeatherIcons.MoreVertical, resources.getString(R.string.fluid_message_actions),
                        onClick = { actionsOpen = true }, modifier = Modifier.testTag("mediaImageActions"),
                    )
                    SyPopupMenu(expanded = actionsOpen, onDismiss = { actionsOpen = false }, items = actions)
                }
            }
            TrailRule()
            BoxWithConstraints(
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .padding(horizontal = TrailSpace.gap8, vertical = TrailSpace.gap8)
                    .clipToBounds()
                    .onSizeChanged { viewport = it }
                    .transformable(state = gesture),
                contentAlignment = Alignment.Center,
            ) {
                val bitmap = detail
                if (bitmap != null) {
                    // Real image bounds, rather than the entire viewport, own the tap target.
                    // Taps on the image are non-destructive; surrounding space dismisses.
                    val ratio = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
                    val displayWidth = minOf(maxWidth, maxHeight * ratio)
                    val displayHeight = displayWidth / ratio
                    Image(
                        bitmap = bitmap,
                        contentDescription = resources.getString(R.string.media_chat_generated_image),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.width(displayWidth).height(displayHeight)
                            .onSizeChanged { rendered = it }
                            .graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                                translationX = offsetX
                                translationY = offsetY
                            }
                            .testTag("mediaImageContent")
                            .then(if (onDeleteRequest == null) Modifier.clickable(onClick = {})
                                else Modifier.combinedClickable(onClick = {}, onLongClick = onDeleteRequest)),
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(failure ?: resources.getString(if (loading) R.string.warm_image_loading
                            else R.string.warm_image_unavailable), color = palette.supporting,
                            style = TrailType.support.withTrailReadingWeight())
                        if (!loading && (localFile != null || remoteUrl != null || retryOriginal != null)) {
                            val download = localFile == null && retryOriginal != null
                            if (download) Text(resources.getString(R.string.warm_image_no_generation),
                                color = palette.supporting, style = TrailType.support.withTrailReadingWeight())
                            TrailButton(resources.getString(if (download) R.string.warm_image_recover else R.string.warm_image_retry),
                                onClick = { if (!loading) { loading = true; attempt++ } },
                                modifier = Modifier.testTag("originalImageRetry"))
                            if (allowExport && remoteUrl?.startsWith("https://") == true) {
                                TrailButton(resources.getString(R.string.warm_open_link), kind = TrailButtonKind.QUIET,
                                    onClick = { openMediaUrl(context, remoteUrl) { failure = it } })
                            }
                        }
                    }
                }
            }
            if (detail != null) {
                TrailRule()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = TrailSpace.hit),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
                ) {
                    Text("双指缩放", color = palette.supporting,
                        style = TrailType.metadata.withTrailReadingWeight(),
                        modifier = Modifier.weight(1f).padding(start = TrailSpace.gap8))
                    Text(((zoom * 100f).roundToInt()).toString() + "%",
                        color = palette.text, style = TrailType.support.withTrailReadingWeight())
                    TrailIconAction(FeatherIcons.Retry, "重置缩放", enabled = zoom > 1f,
                        onClick = { zoom = 1f; offsetX = 0f; offsetY = 0f })
                }
            }
        }
    }
}

/** The first saved video frame replaces the empty playback slab; preparation is off the UI thread. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun MediaVideoPoster(file: File?, onPlay: () -> Unit,
    onLongPress: (() -> Unit)? = null) {
    val resources = LocalResources.current
    val palette = LocalTrailColors.current
    var poster by remember(file?.absolutePath) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(file?.absolutePath) {
        poster = withContext(Dispatchers.IO) {
            if (file?.isFile != true) null else runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    retriever.getScaledFrameAtTime(0L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 1024, 576)?.asImageBitmap()
                } finally { retriever.release() }
            }.getOrNull()
        }
    }
    val gesture = if (onLongPress == null) Modifier.clickable(onClick = onPlay)
        else Modifier.combinedClickable(onClick = onPlay, onLongClick = onLongPress)
    Box(
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(TrailSpace.radiusMedia)).background(palette.surface)
            .then(gesture),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        poster?.let {
            Image(bitmap = it, contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Row(
            Modifier.heightIn(min = TrailSpace.hit)
                .clip(RoundedCornerShape(TrailSpace.radiusControl)).background(palette.paper)
                .padding(horizontal = TrailSpace.gap12),
            horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.PlayArrow, null, tint = palette.accentStrong)
            Text(resources.getString(R.string.media_chat_play_video), color = palette.text,
                style = TrailType.rowTitle.withTrailReadingWeight())
        }
    }
}

/** Only Android 17 suppresses background audio in this inline, UI-owned player.
 * Android 16 must keep the behavior of the existing non-service player.
 */
internal fun shouldSuspendInlineSpeechOnBackground(api: Int): Boolean = api >= 37

@Composable
internal fun InlineSpeechPlayer(file: File) {
    val resources = LocalResources.current
    var playing by remember(file.absolutePath) { mutableStateOf(false) }
    var preparing by remember(file.absolutePath) { mutableStateOf(false) }
    var error by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var compact by rememberSaveable(file.absolutePath) { mutableStateOf(false) }
    var dismissed by rememberSaveable(file.absolutePath) { mutableStateOf(false) }
    // The resource holder and its DisposableEffect must have the same file identity.
    val playerHolder = remember(file.absolutePath) { mutableStateOf<MediaPlayer?>(null) }
    val playerOwner = remember(file.absolutePath) { InlineSpeechPlayerOwner() }
    var player by playerHolder
    val lifecycleOwner = LocalLifecycleOwner.current
    var durationMs by remember(file.absolutePath) { mutableStateOf(0) }
    var positionMs by remember(file.absolutePath) { mutableStateOf(0) }
    // The effect must release the latest player, not the null initial composition snapshot.
    DisposableEffect(file.absolutePath) {
        onDispose {
            playerOwner.dispose()
            playerHolder.value = null
        }
    }
    DisposableEffect(lifecycleOwner, file.absolutePath) {
        val listener = LifecycleEventObserver { _, event ->
            if (shouldSuspendInlineSpeechOnBackground(Build.VERSION.SDK_INT) &&
                event == Lifecycle.Event.ON_STOP) {
                runCatching { playerHolder.value?.pause() }
                playing = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(listener)
        onDispose { lifecycleOwner.lifecycle.removeObserver(listener) }
    }
    LaunchedEffect(file.absolutePath) {
        durationMs = withContext(Dispatchers.IO) {
            runCatching {
                val metadata = MediaMetadataRetriever()
                try {
                    metadata.setDataSource(file.absolutePath)
                    metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                } finally { metadata.release() }
            }.getOrDefault(0)
        }
    }
    LaunchedEffect(playing, file.absolutePath) {
        while (playing) {
            positionMs = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)
            delay(300)
        }
    }
    fun togglePlayback() {
                if (preparing) return
                error = null
                runCatching {
                    val current = player
                    if (current == null) {
                        val created = MediaPlayer()
                        created.setOnCompletionListener {
                            if (!playerOwner.owns(created)) return@setOnCompletionListener
                            playing = false
                            positionMs = durationMs
                        }
                        created.setOnPreparedListener { ready ->
                            if (!playerOwner.owns(ready)) return@setOnPreparedListener
                            preparing = false
                            durationMs = ready.duration.coerceAtLeast(0)
                            // Async preparation can complete after the app leaves the foreground.
                            // Do not start silent background playback on Android 17.
                            if (shouldSuspendInlineSpeechOnBackground(Build.VERSION.SDK_INT) &&
                                !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                                playing = false
                                return@setOnPreparedListener
                            }
                            runCatching { ready.start() }
                                .onSuccess { playing = true }
                                .onFailure { failure ->
                                    playing = false
                                    error = failure.message ?: resources.getString(R.string.media_chat_audio_failed)
                                    playerOwner.releaseIfOwned(ready)
                                    player = null
                                }
                        }
                        created.setOnErrorListener { _, _, _ ->
                            if (!playerOwner.owns(created)) return@setOnErrorListener true
                            preparing = false
                            playing = false
                            durationMs = 0
                            positionMs = 0
                            error = resources.getString(R.string.media_chat_audio_failed)
                            playerOwner.releaseIfOwned(created)
                            player = null
                            true
                        }
                        // Own the player before I/O so failed setDataSource cannot leak it.
                        playerOwner.attach(created)
                        player = created
                        created.setDataSource(file.absolutePath)
                        preparing = true
                        created.prepareAsync()
                    } else if (playing) {
                        current.pause()
                        playing = false
                    } else {
                        if (positionMs >= durationMs && durationMs > 0) current.seekTo(0)
                        current.start()
                        playing = true
                    }
                }.onFailure { failure ->
                    preparing = false
                    playing = false
                    error = failure.message ?: resources.getString(R.string.media_chat_audio_failed)
                    player?.let { playerOwner.releaseIfOwned(it) }
                    player = null
                }
    }
    if (dismissed) {
        SyButton(
            text = resources.getString(R.string.media_chat_play_audio),
            onClick = { dismissed = false },
            modifier = Modifier.fillMaxWidth().testTag("sy-audio-reopen"),
            variant = SyButtonVariant.Ghost,
        )
    } else if (compact) {
        SyMiniPlayer(
            title = file.nameWithoutExtension.ifBlank {
                resources.getString(R.string.media_chat_play_audio)
            },
            subtitle = "${formatMediaDuration(positionMs)} / ${formatMediaDuration(durationMs)}",
            playing = playing,
            onPlayPause = ::togglePlayback,
            onExpand = { compact = false },
            onClose = {
                player?.let { playerOwner.releaseIfOwned(it) }
                player = null
                playing = false
                preparing = false
                positionMs = 0
                compact = false
                dismissed = true
            },
        )
    } else {
        SyMediaTransport(
            title = file.nameWithoutExtension.ifBlank { resources.getString(R.string.media_chat_play_audio) },
            playing = playing,
            progress = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
            elapsedLabel = formatMediaDuration(positionMs),
            durationLabel = formatMediaDuration(durationMs),
            onPlayPause = ::togglePlayback,
            onSeek = { fraction ->
                val target = (durationMs * fraction).toInt().coerceIn(0, durationMs)
                runCatching { player?.seekTo(target) }.onSuccess { positionMs = target }
            },
            enabled = !preparing,
            seekable = durationMs > 0 && player != null,
            onCollapse = { compact = true },
        )
    }
    if (preparing) Text(resources.getString(R.string.common_loading),
        style = SyType.caption11.withReadingWeight(),
        color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
    error?.let { Text(it, style = SyType.caption11.withReadingWeight(),
        color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary) }
}

private fun formatMediaDuration(ms: Int): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

private fun shareMediaUrl(context: Context, url: String, onError: (String) -> Unit) {
    runCatching {
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_TEXT, url)
        }
        context.startActivity(android.content.Intent.createChooser(intent, context.getString(R.string.media_chat_share_image_link)))
    }.onFailure { onError(it.message.orEmpty()) }
}

/** Inline Work delivery: preview first, workspace/file browser is only an optional detail view. */
@Composable
internal fun LocalWorkArtifactMessageRow(
    artifact: LocalArtifactUiItem,
    workspacePath: String,
    actions: LocalWorkFeatureUiActions?,
    onOpen: () -> Unit,
    sessionId: String? = null,
    inline: Boolean = false,
) = androidx.compose.runtime.key(sessionId, workspacePath, artifact, actions?.workState) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var inspected by remember { mutableStateOf<LocalArtifactUiItem?>(null) }
    var inspecting by remember { mutableStateOf(false) }
    val currentVersion = inspected?.versionNow ?: artifact.versionNow
    val changed = currentVersion != null &&
        (artifact.versionAtCreation?.let { it != currentVersion } == true ||
            artifact.versionNow?.let { it != currentVersion } == true)
    val source = sessionId?.takeIf { it.isNotBlank() }?.let { workspaceArtifactOrigin(it, artifact) }
    val gate = remember(currentVersion) {
        WorkArtifactPreviewGate(artifact.reference, changed, sessionId, source,
            missingSource = artifact.currentlyAvailable == false,
            relocatedReadPath = { owner, path -> actions?.relocatedReadPath?.invoke(owner, path) })
    }
    DisposableEffect(gate) { onDispose { gate.retire() } }
    val shown = gate.state.collectAsState().value
    val preview = shown.preview
    val displayedPath = shown.target?.path ?: artifact.reference
    val moved = displayedPath != artifact.reference
    val file = remember(preview, displayedPath) {
        runCatching {
            require(workspacePath.isNotBlank() && artifact.category == "file")
            resolveLocalWorkspaceShareFiles(File(workspacePath), listOf(displayedPath)).single()
        }.getOrNull()
    }
    val canRead = artifact.category == "file" && (artifact.currentlyAvailable != false || source != null) && actions != null
    val canTransfer = canRead && !inspecting && file != null && shown.transferable
    var expanded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var published by remember { mutableStateOf<com.labteto.dshmobile.uicontract.UiPublishedDownload?>(null) }
    val publicationRevision = if (actions != null && sessionId != null) actions.eventSequenceForUi(sessionId) else -1L
    LaunchedEffect(file, publicationRevision, preview) {
        published = if (actions != null && file != null) {
            withContext(Dispatchers.IO) { actions.publishedWorkspaceFile(displayedPath) }
        } else null
    }
    suspend fun readPreview() {
        if (!canRead || inspecting) return
        error = null
        gate.read { path -> withContext(Dispatchers.IO) { actions.previewWorkspaceFile(path) } }
    }
    LaunchedEffect(gate) { if (!changed) readPreview() }
    fun transferArtifact(share: Boolean) {
        if (!canTransfer || inspecting) return
        scope.launch {
            try {
                gate.transfer(shown, { path, offset ->
                    withContext(Dispatchers.IO) {
                        require(resolveLocalWorkspaceShareFiles(File(workspacePath), listOf(path)).single() == file)
                        actions.previewWorkspaceFilePage(path, offset)
                    }
                }) { verifiedPath ->
                    error = null
                    if (share) {
                        shareMediaFile(context, file, localArtifactMime(file)) { error = it }
                    } else {
                        val saved = actions.saveWorkspaceFileToDownloads(verifiedPath)
                        published = withContext(Dispatchers.IO) { actions.publishedWorkspaceFile(verifiedPath) }
                        error = if (published == null) "已保存：手机存储/$saved" else null
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = (if (share) "分享失败：" else "保存失败：") + (failure.message ?: "未知错误")
            }
        }
    }
    fun openPublished() {
        val target = published ?: return
        val source = file ?: return
        try {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(target.uri, localArtifactMime(source))
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (failure: Exception) {
            error = "无法打开下载成果：${failure.message ?: "请选择支持此文件的应用"}"
        }
    }
    val isImage = artifact.category == "file" &&
        artifact.reference.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "webp")
    val name = artifact.reference.substringAfterLast('/').ifBlank { artifact.reference }
    MediaMessageCard(
        title = if (artifact.category == "file") resources.getString(R.string.media_chat_work_file, name) else resources.getString(R.string.media_chat_work_result),
        subtitle = if (artifact.currentlyAvailable == false && !moved) resources.getString(R.string.media_chat_work_file_missing)
            else if (inline) "" else resources.getString(R.string.media_chat_work_output_here),
        inline = inline,
        modifier = if (artifact.category == "file" && (artifact.currentlyAvailable != false || moved)) {
            Modifier.localArtifactSharedBounds(workspacePath, artifact.reference)
        } else Modifier,
    ) {
        if (moved) {
            Text("当前文件：" + displayedPath + "\n来源路径：" + artifact.reference,
                style = SyType.caption11.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
        }
        if (isImage && file != null && preview != null) {
            androidx.compose.runtime.key(preview, currentVersion) {
                MediaInlinePicture(file, null, onOpen = onOpen)
            }
        } else if (!preview?.text.isNullOrBlank()) {
            val text = preview.text
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(if (expanded) text.take(16_000) else text.take(2500),
                    style = SyType.small13.withReadingWeight().copy(fontFamily = SyType.contentFont),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.text)
            }
            if (text.length > 2500) {
                SyButton(
                    text = if (expanded) resources.getString(R.string.media_chat_collapse_preview) else resources.getString(R.string.media_chat_expand_preview),
                    size = SyButtonSize.Small,
                    variant = SyButtonVariant.Ghost,
                    onClick = { expanded = !expanded },
                )
            }
        } else if (artifact.category == "file") {
            Text(when {
                shown.busy -> "正在核对文件…"
                preview != null && file != null -> resources.getString(R.string.media_chat_work_file_ready)
                else -> resources.getString(R.string.media_chat_work_no_preview)
            },
                style = SyType.caption11.withReadingWeight(), color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
        } else {
            Text(artifact.reference.take(160),
                style = SyType.small13.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.text)
        }
        published?.let { saved ->
            Text(if (saved.currentVersion) "已保存：手机存储/${saved.location}"
                else "已保存旧版本：手机存储/${saved.location}（当前工作区文件已修改）",
                style = SyType.caption11.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
        }
        if (canRead && shown.issue != null) {
            Text(if (shown.issue == WorkArtifactPreviewIssue.CHANGED) "文件已变化，请重新读取后再保存或分享。"
                else "暂时无法读取，请重试后再保存或分享。",
                style = SyType.caption11.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.dangerInk)
            SyButton("重新读取文件", enabled = !inspecting && !shown.busy, size = SyButtonSize.Small,
                variant = SyButtonVariant.Outline, onClick = { scope.launch { readPreview() } })
        } else if (changed && preview != null) {
            Text(resources.getString(R.string.media_chat_work_file_changed) + "，此处显示当前文件。",
                style = SyType.caption11.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
        }
        if (artifact.category == "file" && actions != null && sessionId != null && artifact.currentlyAvailable != false) {
            if (currentVersion == null) Text(resources.getString(R.string.work_evidence_not_checked),
                style = SyType.caption11, color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
            SyButton(resources.getString(R.string.work_evidence_current_version), enabled = !inspecting && !shown.busy,
                variant = SyButtonVariant.Ghost, size = SyButtonSize.Small, onClick = {
                    if (inspecting || gate.state.value.busy) return@SyButton
                    inspecting = true
                    error = null
                    scope.launch {
                        try {
                            val result = withContext(Dispatchers.IO) { actions.inspectArtifact(sessionId, artifact) }
                            if (result?.versionNow != null && result.currentlyAvailable != false) inspected = result
                            else {
                                gate.unavailable()
                                error = resources.getString(R.string.work_evidence_link_failed)
                            }
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) {
                            gate.unavailable()
                            error = resources.getString(R.string.work_evidence_failed)
                        }
                        finally { inspecting = false }
                    }
                })
        }
        if (inline && artifact.category == "file") {
            InlineReplyArtifactActions(file, onOpen, onError = { error = it },
                onSaveToDownloads = if (canTransfer) ({ transferArtifact(false) }) else null,
                onShare = if (canTransfer) ({ transferArtifact(true) }) else null,
                blockedReason = when {
                    inspecting || shown.busy -> "正在核对文件，完成后可保存或分享。"
                    !canRead -> "原文件不可用，无法保存或分享。"
                    else -> "文件尚未核验，请重新读取后再保存或分享。"
                },
                published = published, onOpenPublished = ::openPublished)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
                if (artifact.category == "file") {
                    SyButton(resources.getString(R.string.media_chat_view_entire_file), onClick = onOpen,
                        size = SyButtonSize.Small)
                    if (file != null) {
                        SyButton(text = if (published?.currentVersion == true) "打开已保存"
                            else "保存到下载", onClick = {
                                if (published?.currentVersion == true) openPublished() else transferArtifact(false)
                            }, enabled = canTransfer || published?.currentVersion == true, size = SyButtonSize.Small,
                            variant = SyButtonVariant.Outline)
                        SyButton(resources.getString(R.string.media_action_share),
                            size = SyButtonSize.Small, variant = SyButtonVariant.Ghost,
                            enabled = canTransfer, onClick = { transferArtifact(true) })
                    }
                } else if (artifact.reference.startsWith("https://")) {
                    SyButton(resources.getString(R.string.media_chat_open_result),
                        size = SyButtonSize.Small,
                        onClick = { openMediaUrl(context, artifact.reference) { error = it } })
                }
            }
        }
        error?.let { Text(it, style = SyType.caption11.withReadingWeight(),
            color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary) }
    }
}

/**
 * An attached Work file uses the same compact content-level overflow as audio/video.
 * Full-file opening stays delegated to the Work owner; sharing only uses validated local files.
 */
@Composable
internal fun InlineReplyArtifactActions(
    file: File?,
    onOpen: () -> Unit,
    onError: (String) -> Unit,
    onSaveToDownloads: (() -> Unit)? = null,
    published: com.labteto.dshmobile.uicontract.UiPublishedDownload? = null,
    onOpenPublished: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    blockedReason: String = "请先核对文件版本。",
) {
    val resources = LocalResources.current
    var open by remember { mutableStateOf(false) }
    val menu = buildList {
        add(SyActionEntry("open", resources.getString(R.string.media_chat_view_entire_file), icon = FeatherIcons.FileText))
        if (file?.isFile == true) {
            add(SyActionEntry("save", "保存到下载", icon = FeatherIcons.Download, enabled = onSaveToDownloads != null))
            if (published?.currentVersion == true && onOpenPublished != null) {
                add(SyActionEntry("saved", "打开已保存文件", icon = FeatherIcons.FileText))
            }
            add(SyActionEntry("share", resources.getString(R.string.media_action_share),
                icon = FeatherIcons.ArrowUp, enabled = onShare != null))
        }
    }
    Box {
        SyIconButton(
            icon = FeatherIcons.MoreVertical,
            contentDescription = resources.getString(R.string.fluid_message_actions),
            onClick = { open = true },
            modifier = Modifier.testTag("inlineArtifactActions"),
            tint = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
        )
        if (open) {
            val choose: (String) -> Unit = { id ->
                open = false
                when (id) {
                    "open" -> onOpen()
                    "save" -> onSaveToDownloads?.invoke()
                    "saved" -> onOpenPublished?.invoke()
                    "share" -> if (file?.isFile == true) onShare?.invoke()
                        else onError(resources.getString(R.string.media_chat_work_file_missing))
                }
            }
            val title = resources.getString(R.string.fluid_message_actions)
            if (menu.any { !it.enabled }) {
                com.shenyan.designsystem.components.SyActionSheet(
                    title = title, subtitle = blockedReason, entries = menu,
                    onDismiss = { open = false }, onChoose = choose,
                )
            } else {
                SyRadialActionMenu(title, menu, onDismiss = { open = false }, onChoose = choose)
            }
        }
    }
}

private fun localArtifactMime(file: File): String = when (file.extension.lowercase()) {
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "webp" -> "image/webp"
    "md", "txt", "log", "kt", "py", "js", "ts", "json" -> "text/plain"
    "pdf" -> "application/pdf"
    "mp3" -> "audio/mpeg"
    "mp4" -> "video/mp4"
    "zip" -> "application/zip"
    else -> "application/octet-stream"
}
