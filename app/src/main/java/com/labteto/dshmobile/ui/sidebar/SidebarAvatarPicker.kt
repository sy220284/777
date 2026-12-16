package com.labteto.dshmobile.ui.sidebar

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatImageView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.chat.PersonaPreset
import com.labteto.dshmobile.local.presentation.PersonaPresetCatalog
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.rememberSidebarAvatarStore
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.shenyan.designsystem.components.SyFlatSurface
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shared app-identity avatar used by every navigation drawer. */
@Composable
internal fun SidebarAvatarPicker(modifier: Modifier = Modifier, drawerOpen: Boolean = true) {
    val colors = LocalTrailColors.current
    val store = rememberSidebarAvatarStore()
    val rawSource by store.source.collectAsStateWithLifecycle(initialValue = null)
    val source = remember(rawSource) { parseSidebarAvatarSource(rawSource) }
    val scope = rememberCoroutineScope()
    var sheetOpen by remember { mutableStateOf(false) }
    // The sheet belongs to the navigation drawer, not to destination pages.
    LaunchedEffect(drawerOpen) { if (!drawerOpen) sheetOpen = false }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingCustom by remember { mutableStateOf<PreparedSidebarAvatar?>(null) }
    val saveFailedText = stringResource(R.string.sidebar_avatar_save_failed)
    val setFailedText = stringResource(R.string.sidebar_avatar_set_failed)
    val resetFailedText = stringResource(R.string.sidebar_avatar_reset_failed)

    val customPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            sheetOpen = true
            return@rememberLauncherForActivityResult
        }
        busy = true
        scope.launch {
            runCatching { store.prepareCustom(uri) }
                .onSuccess { prepared ->
                    pendingCustom = prepared
                    error = null
                }
                .onFailure {
                    error = it.message ?: saveFailedText
                    sheetOpen = true
                }
            busy = false
        }
    }

    Box(
        modifier = modifier
            .size(TrailSpace.hit)
            .testTag("trail-history-avatar")
            .clip(CircleShape)
            .clickable(enabled = !busy) {
                error = null
                sheetOpen = true
            },
        contentAlignment = Alignment.Center,
    ) {
        SyFlatSurface(
            modifier = Modifier.size(40.dp),
            shape = CircleShape,
            color = colors.trace,
            border = BorderStroke(1.dp, colors.outline),
        ) {
            SidebarAvatarImage(source = source, contentDescription = stringResource(R.string.sidebar_avatar_open))
        }
        SyFlatSurface(
            modifier = Modifier.align(Alignment.BottomEnd).size(17.dp),
            shape = CircleShape,
            color = colors.accent,
            border = BorderStroke(1.5.dp, colors.paper),
        ) {
            Icon(
                FeatherIcons.Image,
                contentDescription = null,
                tint = colors.onAccent,
                modifier = Modifier.padding(3.5.dp),
            )
        }
    }

    if (sheetOpen && drawerOpen) {
        SidebarAvatarSheet(
            selected = rawSource,
            busy = busy,
            error = error,
            onDismiss = { if (!busy) sheetOpen = false },
            onPreset = { preset ->
                val path = preset.artwork?.assetPath ?: return@SidebarAvatarSheet
                busy = true
                scope.launch {
                    runCatching { store.selectBundled(path) }
                        .onSuccess {
                            error = null
                            sheetOpen = false
                        }
                        .onFailure { error = it.message ?: setFailedText }
                    busy = false
                }
            },
            onCustom = {
                sheetOpen = false
                customPicker.launch(arrayOf("image/*"))
            },
            onReset = {
                busy = true
                scope.launch {
                    runCatching { store.reset() }
                        .onSuccess {
                            error = null
                            sheetOpen = false
                        }
                        .onFailure { error = it.message ?: resetFailedText }
                    busy = false
                }
            },
        )
    }

    pendingCustom?.let { prepared ->
        SidebarAvatarCropper(
            prepared = prepared,
            busy = busy,
            error = error,
            onCancel = {
                pendingCustom = null
                error = null
                sheetOpen = true
                scope.launch { store.discardCustom(prepared) }
            },
            onConfirm = { crop ->
                busy = true
                scope.launch {
                    runCatching { store.saveCustom(prepared, crop) }
                        .onSuccess {
                            pendingCustom = null
                            error = null
                        }
                        .onFailure { error = it.message ?: saveFailedText }
                    busy = false
                }
            },
        )
    }
}

@Composable
private fun SidebarAvatarSheet(
    selected: String?,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onPreset: (PersonaPreset) -> Unit,
    onCustom: () -> Unit,
    onReset: () -> Unit,
) {
    val colors = LocalTrailColors.current
    val presets = remember { PersonaPresetCatalog.presets.filter { it.artwork != null } }
    val state = rememberLazyGridState()
    val minCell = with(LocalDensity.current) { TrailType.metadata.fontSize.toDp() * 4 + TrailSpace.gap16 }
    val gridHeight = LocalConfiguration.current.screenHeightDp.dp * .68f
    LaunchedEffect(error) {
        if (!error.isNullOrBlank()) state.scrollToItem(0)
    }
    SyResponsiveSheet(
        title = stringResource(R.string.sidebar_avatar_title),
        onDismiss = onDismiss,
        seamlessBackground = false,
    ) {
        // Explanations, actions and presets share one scroll owner. At large font scales
        // the action row must not consume all the height and strand the last preset.
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minCell.coerceAtLeast(84.dp)),
            state = state,
            modifier = Modifier.fillMaxWidth().heightIn(max = gridHeight).testTag("trail-avatar-choices"),
            horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
            verticalArrangement = Arrangement.spacedBy(TrailSpace.gap12),
        ) {
            item(key = "avatar-actions", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(TrailSpace.gap12)) {
                    Text(
                        stringResource(R.string.sidebar_avatar_subtitle),
                        style = TrailType.support.withTrailReadingWeight(),
                        color = colors.supporting,
                    )
                    SidebarAvatarActions(
                        primary = stringResource(R.string.sidebar_avatar_custom),
                        secondary = stringResource(R.string.sidebar_avatar_reset),
                        onPrimary = onCustom,
                        onSecondary = onReset,
                        enabled = !busy,
                        secondaryEnabled = !busy && !selected.isNullOrBlank(),
                    )
                    error?.let {
                        Text(
                            text = it,
                            style = TrailType.support.withTrailReadingWeight(),
                            color = colors.danger,
                            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    Text(
                        text = stringResource(R.string.sidebar_avatar_presets),
                        style = TrailType.rowTitle.withTrailReadingWeight(),
                        color = colors.text,
                        modifier = Modifier.padding(top = TrailSpace.gap8).semantics { heading() },
                    )
                }
            }
            items(presets, key = PersonaPreset::id) { preset ->
                val assetPath = checkNotNull(preset.artwork).assetPath
                val isSelected = selected == bundledSidebarAvatarSource(assetPath)
                SyFlatSurface(
                    onClick = { onPreset(preset) },
                    enabled = !busy,
                    modifier = Modifier.semantics { this.selected = isSelected },
                    shape = RoundedCornerShape(TrailSpace.radiusMedia),
                    color = if (isSelected) colors.trace else colors.surface,
                    border = when {
                        isSelected -> BorderStroke(2.dp, colors.accent)
                        colors.highContrast -> BorderStroke(1.dp, colors.outline)
                        else -> null
                    },
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(TrailSpace.gap8),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
                    ) {
                        Box {
                            SyFlatSurface(
                                modifier = Modifier.size(60.dp),
                                shape = CircleShape,
                                color = colors.input,
                            ) {
                                SidebarAvatarImage(
                                    source = SidebarAvatarSource.Bundled(assetPath),
                                    contentDescription = preset.persona.name,
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    FeatherIcons.Check, contentDescription = null,
                                    tint = colors.onAccent,
                                    modifier = Modifier.align(Alignment.BottomEnd)
                                        .size(TrailSpace.icon).background(colors.accent, CircleShape)
                                        .padding(TrailSpace.gap4),
                                )
                            }
                        }
                        Text(
                            text = preset.persona.name,
                            style = TrailType.metadata.withTrailReadingWeight(),
                            color = if (isSelected) colors.accentStrong else colors.text,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().clearAndSetSemantics { },
                        )
                    }
                }
            }
        }
    }
}

// Keep both actions whole, including the longer confirmation in the crop sheet.
@Composable
internal fun SidebarAvatarActions(
    primary: String,
    secondary: String,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit,
    enabled: Boolean,
    secondaryEnabled: Boolean = enabled,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val glyph = with(LocalDensity.current) { TrailType.rowTitle.fontSize.toDp() }
        val buttonWidth = glyph * maxOf(primary.length, secondary.length) + TrailSpace.gap32
        if (maxWidth < buttonWidth * 2 + TrailSpace.gap12) {
            Column(verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
                TrailButton(primary, onPrimary, Modifier.fillMaxWidth(), enabled)
                TrailButton(secondary, onSecondary, Modifier.fillMaxWidth(), secondaryEnabled, TrailButtonKind.QUIET)
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap12)) {
                TrailButton(secondary, onSecondary, Modifier.weight(1f), secondaryEnabled, TrailButtonKind.QUIET)
                TrailButton(primary, onPrimary, Modifier.weight(1f), enabled)
            }
        }
    }
}

@Composable
internal fun SidebarAvatarImage(
    source: SidebarAvatarSource,
    contentDescription: String,
    decodeEdge: Float = AVATAR_DECODE_EDGE,
) {
    val context = LocalContext.current
    val mediaKey = when (source) {
        SidebarAvatarSource.Default -> "default"
        is SidebarAvatarSource.Bundled -> "asset:${source.assetPath}"
        is SidebarAvatarSource.Custom -> "file:${source.file.absolutePath}"
    }
    val drawable by produceState<Drawable?>(initialValue = null, mediaKey, decodeEdge) {
        value = withContext(Dispatchers.IO) {
            if (source is SidebarAvatarSource.Default) return@withContext null
            runCatching {
                val imageSource = when (source) {
                    SidebarAvatarSource.Default -> error("default avatar has no image source")
                    is SidebarAvatarSource.Bundled -> ImageDecoder.createSource(context.assets, source.assetPath)
                    is SidebarAvatarSource.Custom -> {
                        val root = File(context.filesDir, "ui/sidebar-avatars").canonicalFile
                        val file = source.file.canonicalFile
                        if (!file.isFile || !file.path.startsWith(root.path + File.separator)) {
                            return@runCatching null
                        }
                        ImageDecoder.createSource(file)
                    }
                }
                ImageDecoder.decodeDrawable(imageSource) { decoder, info, _ ->
                    val width = info.size.width
                    val height = info.size.height
                    val scale = maxOf(width, height).toFloat() / decodeEdge.coerceAtLeast(AVATAR_DECODE_EDGE)
                    if (scale > 1f) {
                        decoder.setTargetSize(
                            (width / scale).toInt().coerceAtLeast(1),
                            (height / scale).toInt().coerceAtLeast(1),
                        )
                    }
                }
            }.getOrNull()
        }
    }

    DisposableEffect(drawable) {
        val animated = drawable as? AnimatedImageDrawable
        animated?.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
        animated?.start()
        onDispose { animated?.stop() }
    }

    if (drawable == null) {
        val colors = LocalTrailColors.current
        val imageLabel = contentDescription
        Box(
            modifier = Modifier.fillMaxSize().background(colors.trace)
                .clearAndSetSemantics { this.contentDescription = imageLabel },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.sidebar_avatar_default_mark),
                style = TrailType.support.withTrailReadingWeight(),
                color = colors.accentStrong,
            )
        }
    } else {
        AndroidView(
            factory = { viewContext -> SidebarAvatarImageView(viewContext) },
            update = { imageView ->
                imageView.contentDescription = contentDescription
                imageView.customCrop = (source as? SidebarAvatarSource.Custom)?.crop
                imageView.focusY = when (source) {
                    is SidebarAvatarSource.Bundled -> BUNDLED_AVATAR_FOCUS_Y
                    else -> CENTERED_AVATAR_FOCUS_Y
                }
                imageView.setImageDrawable(drawable)
                (drawable as? AnimatedImageDrawable)?.start()
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private class SidebarAvatarImageView(context: Context) : AppCompatImageView(context) {
    var customCrop: SidebarAvatarCrop? = null
        set(value) {
            if (field == value) return
            field = value
            updateCropMatrix()
        }

    var focusY: Float = CENTERED_AVATAR_FOCUS_Y
        set(value) {
            val normalized = value.coerceIn(0f, 1f)
            if (field == normalized) return
            field = normalized
            updateCropMatrix()
        }

    init {
        scaleType = ImageView.ScaleType.MATRIX
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        updateCropMatrix()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateCropMatrix()
    }

    private fun updateCropMatrix() {
        val currentDrawable = drawable ?: return
        val transform = customCrop?.let { crop ->
            calculateSidebarAvatarCustomCrop(
                sourceWidth = currentDrawable.intrinsicWidth,
                sourceHeight = currentDrawable.intrinsicHeight,
                targetWidth = width,
                targetHeight = height,
                crop = crop,
            )
        } ?: calculateSidebarAvatarCrop(
            sourceWidth = currentDrawable.intrinsicWidth,
            sourceHeight = currentDrawable.intrinsicHeight,
            targetWidth = width,
            targetHeight = height,
            focusY = focusY,
        )
        if (transform == null) {
            scaleType = ImageView.ScaleType.CENTER_CROP
            return
        }

        if (scaleType != ImageView.ScaleType.MATRIX) {
            scaleType = ImageView.ScaleType.MATRIX
        }
        imageMatrix = Matrix().apply {
            setScale(transform.scale, transform.scale)
            postTranslate(transform.translateX, transform.translateY)
        }
    }
}

internal data class SidebarAvatarCropTransform(
    val scale: Float,
    val translateX: Float,
    val translateY: Float,
)

internal fun calculateSidebarAvatarCrop(
    sourceWidth: Int,
    sourceHeight: Int,
    targetWidth: Int,
    targetHeight: Int,
    focusY: Float,
): SidebarAvatarCropTransform? {
    if (sourceWidth <= 0 || sourceHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) {
        return null
    }

    val scale = maxOf(
        targetWidth.toFloat() / sourceWidth.toFloat(),
        targetHeight.toFloat() / sourceHeight.toFloat(),
    )
    val scaledWidth = sourceWidth * scale
    val scaledHeight = sourceHeight * scale
    val translateX = (targetWidth - scaledWidth) / 2f
    val minTranslateY = minOf(targetHeight - scaledHeight, 0f)
    val desiredTranslateY = targetHeight / 2f - scaledHeight * focusY.coerceIn(0f, 1f)
    val translateY = desiredTranslateY.coerceIn(minTranslateY, 0f)

    return SidebarAvatarCropTransform(
        scale = scale,
        translateX = translateX,
        translateY = translateY,
    )
}

// 内置人物图统一使用竖构图，头像裁切向上偏置，优先保留头部与面部。
private const val BUNDLED_AVATAR_FOCUS_Y = 0.38f
private const val CENTERED_AVATAR_FOCUS_Y = 0.5f
private const val AVATAR_DECODE_EDGE = 256f
