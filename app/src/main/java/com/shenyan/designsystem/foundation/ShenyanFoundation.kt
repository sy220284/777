package com.shenyan.designsystem.foundation

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.CubicBezierEasing
import kotlin.math.roundToInt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** 完全独立的新组件库，不依赖 777 旧版 DsTheme / DsButton / Ds*。 */
enum class ShenyanMode { LIGHT, MATTE }

@Immutable
data class SyColors(
    val canvas: Color,
    val topBar: Color,
    // Global glass tiers in both themes; L4 protects overlay readability, L5 stays solid.
    val materialL1: Color,
    val materialL2: Color,
    val materialL3: Color,
    val materialL4: Color,
    val materialL5: Color,
    val materialSheen: Color,
    val clay: Color = Color(0xFFC98B6B),
    val surface: Color,
    val surfaceRaised: Color,
    val surfaceSolid: Color,
    val border: Color,
    val text: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val primary: Color = Color(0xFFE8A87C),
    val primaryPressed: Color = Color(0xFFD9926B),
    val onPrimary: Color = Color(0xFF3A342D),
    val mint: Color = Color(0xFF7FBFA8),
    val lilac: Color = Color(0xFF8E9A72),
    val warning: Color = Color(0xFFE0A458),
    val danger: Color = Color(0xFFD9705F),
    val selected: Color,
    val overlay: Color,
    // Local reading column after the wallpaper's global veil and its own backing.
    val readingBackdrop: Color? = null,
) {
    // Decoration and small status text have different contrast requirements.
    // Keep decorative accent fills independent from readable text colours.
    val actionFill: Color get() = primary
    val actionInk: Color get() = onPrimary
    // The same marks appear on a plain page, a card and a selected row. Resolve
    // them once per immutable palette against the least forgiving of those surfaces.
    private val readingSurface = listOfNotNull(canvas, materialL5, selected, readingBackdrop)
        .minBy { syInkContrastRatio(text, it) }
    val controlInk: Color = syReadableInk(primary, readingSurface, minimumRatio = 3f)
    val linkInk: Color = syReadableInk(lerp(primary, text, .18f), readingSurface)
    val personaInk: Color = syReadableInk(lilac, readingSurface)
    val successInk: Color = syReadableInk(
        if (text.luminance() < .5f) Color(0xFF2E6755) else mint, readingSurface)
    val warningInk: Color = syReadableInk(
        if (text.luminance() < .5f) Color(0xFF80511F) else warning, readingSurface)
    val dangerInk: Color = syReadableInk(
        if (text.luminance() < .5f) Color(0xFF963B30) else Color(0xFFE89B8F), readingSurface)

    // Reading colours share polarity. Testing the two ends avoids walking every
    // text role on every iteration of the wallpaper contrast search.
    internal val weakestReadingInk = listOf(text, textSecondary, textTertiary, linkInk,
        personaInk, successInk, warningInk, dangerInk).minBy { syInkContrastRatio(it, materialL5) }
}

/** Text foreground contrast over the opaque local reading surface. */
fun syInkContrastRatio(ink: Color, background: Color): Float {
    val solid = background.copy(alpha = 1f)
    val foreground = ink.compositeOver(solid).luminance()
    val backdrop = solid.luminance()
    return (maxOf(foreground, backdrop) + .05f) / (minOf(foreground, backdrop) + .05f)
}

/** Preserve the selected hue and adjust brightness to meet readable text contrast. */
fun syReadableInk(accent: Color, background: Color, minimumRatio: Float = 4.5f): Color {
    val solid = background.copy(alpha = 1f)
    val source = accent.copy(alpha = 1f)
    if (syInkContrastRatio(source, solid) >= minimumRatio) return source
    // Mid-tone backgrounds often favour black text even when their luminance is below .5.
    val target = if (syInkContrastRatio(Color.Black, solid) >= syInkContrastRatio(Color.White, solid))
        Color.Black else Color.White
    var low = 0f
    var high = 1f
    repeat(14) {
        val middle = (low + high) / 2f
        if (syInkContrastRatio(lerp(source, target, middle), solid) < minimumRatio) low = middle
        else high = middle
    }
    return lerp(source, target, high)
}

private val Light = SyColors(
    // 典雅白：亮白画布、白色卡片与黑色文字，通过细描边区分层次。
    canvas = Color(0xFFFCFCFB), topBar = Color(0xFFFFFFFF),
    materialL1 = Color(0x40FFFFFF), materialL2 = Color(0xB0FFFFFF),
    materialL3 = Color(0xC9FFFFFF), materialL4 = Color(0xE0FFFFFF),
    materialL5 = Color(0xFFFFFFFF), materialSheen = Color(0xA6FFFFFF),
    surface = Color(0xC9FFFFFF), surfaceRaised = Color(0xB0FFFFFF), surfaceSolid = Color.White,
    border = Color(0x38777777), text = Color.Black,
    textSecondary = Color(0xFF353535), textTertiary = Color(0xFF595959),
    onPrimary = Color.Black, selected = Color(0xFFF9EDE5), overlay = Color(0x33000000)
)
private val Matte = SyColors(
    canvas = Color(0xFF0F0F10), topBar = Color(0xC218181A),
    materialL1 = Color(0x66181819), materialL2 = Color(0xB31E1E20),
    materialL3 = Color(0xCC232324), materialL4 = Color(0xE029292B),
    materialL5 = Color(0xFF29292B), materialSheen = Color(0x29FFFFFF),
    surface = Color(0xCC232324), surfaceRaised = Color(0xB31E1E20), surfaceSolid = Color(0xFF29292B),
    border = Color(0x1AFFFFFF), text = Color(0xFFF5F0E8),
    textSecondary = Color(0xFFD9D0C5), textTertiary = Color(0xFFB8AB9B),
    selected = Color(0xFF573F30), overlay = Color(0x99000000)
)

/** Build a high-contrast, scene-coordinated accent rather than a fixed theme colour list.
 * The host chooses the hue; every component consumes the same semantic palette.
 */
fun SyColors.withAccent(accent: Color): SyColors {
    val opaque = accent.copy(alpha = 1f)
    val onAccent = if (syInkContrastRatio(Color.Black, opaque) >= 4.5f)
        Color.Black else Color.White
    return copy(
        primary = opaque,
        primaryPressed = lerp(opaque, text, .14f),
        onPrimary = onAccent,
        selected = lerp(opaque, surfaceSolid, .76f),
    )
}

/** Published read-only palettes; one source for Figma, native and migration adapters. */
object ShenyanPalettes {
    val light: SyColors get() = Light
    val matte: SyColors get() = Matte
    fun forMode(mode: ShenyanMode): SyColors = when (mode) {
        ShenyanMode.LIGHT -> Light
        ShenyanMode.MATTE -> Matte
    }
}

val LocalSyColors = staticCompositionLocalOf { Light }

/** Root scene coordinates for aligned, GPU-blurred backing in V6 glass surfaces.
 * This represents the app's wallpaper / static light fields, not private content in other cards.
 */
data class SySceneBackdrop(
    val viewportOrigin: IntOffset,
    val viewportSize: IntSize,
    val canvas: Color,
    val image: ImageBitmap? = null,
    val veil: Color? = null,
    val glowColors: List<Color> = emptyList(),
    val dark: Boolean = false,
    val regionColors: List<Color> = emptyList(),
    val regionExtremes: List<List<Color>> = emptyList(),
    val surfaceTransparency: Float = .5f,
    val ambientGlow: Float = .5f,
    val adaptiveContrast: Boolean = true,
)

val LocalSySceneBackdrop = staticCompositionLocalOf<SySceneBackdrop?> { null }


/** 非业务状态量统一设计，用户自定义字体缩放交由 Compose sp / 系统处理。 */
object SyMetric {
    val touch = 48.dp
    // Navigation geometry is V6 pack-owned, shared by feature stack and peer swaps.
    val navigationPushOffset = 20.dp
    val navigationPeerOffset = 6.dp
    val gapXs = 2.dp
    val gapSm = 6.dp
    val gapMd = 10.dp
    val gapLg = 14.dp
    val gapSection = 22.dp
    val gapPage = 34.dp
    val gapHero = 54.dp
    val radiusSm = 10.dp
    val radiusControl = 14.dp
    val radiusCard = 20.dp
    val radiusSheet = 28.dp
}
/** Opacity response shared by V6 glass and retained legacy surface adapters. */
object SyMaterialPolicy {
    const val transparencyStrength = .46f
    fun adjustment(transparency: Float): Float =
        (.5f - transparency.coerceIn(0f, 1f)) * transparencyStrength
}

object SyMotion {
    // One motion vocabulary for the current V6 UI pack. Timing variants belong here,
    // not in screens or a second DsAnimations token collection.
    val ease = CubicBezierEasing(.22f, 1f, .36f, 1f)
    const val pressedScale = .975f
    const val reducedMotionMs = 0
    fun duration(ms: Int, reducedMotion: Boolean, tempo: Float = 1f): Int =
        if (reducedMotion) reducedMotionMs
        else (ms * tempo.coerceIn(.7f, 1.3f)).roundToInt()
    // Responsive V6 motion: input first, geometry second; all lengths in milliseconds.
    const val pressMs = 85
    const val selectMs = 165
    const val dialogMs = 220
    const val sheetMs = 290
    const val sheetDragSettleMs = 240
    const val swipeRevealMs = 220
    const val onboardingMs = 280
    const val skeletonPulseMs = 950
    const val pushMs = 260
    const val morphMs = 260
    const val toolExpandMs = 170
    const val toolDetailDelayMs = 55
    const val toastMs = 170
    const val sidebarMs = 180
    const val sidebarContentDelayMs = 0
    const val progressMs = 280
    const val composerRevealMs = 155
    const val composerFadeMs = 95
    const val chevronMs = 130
    const val interactionColorMs = 120
    const val fadeMs = 130
    const val pagePopMs = 220
    const val pagePeerMs = 140
    const val pageEnterFadeMs = 130
    const val pageExitFadeMs = 95
    const val cascadeStaggerMs = 55
    const val livePulseMs = 900
    const val holdStartMs = 420L
    const val holdRepeatMs = 90L
    const val hapticIntervalMs = 45L
}

/** 明确传入 reduceMotion；由宿主根据系统动画缩放/无障碍设置确定，不擅自读取旧项目开关。 */
val LocalSyReduceMotion = staticCompositionLocalOf { false }
/** One app-wide tempo for the V6 animation owners; no unsupported platform locals. */
val LocalSyMotionTempo = staticCompositionLocalOf { 1f }
val LocalSyReduceTransparency = staticCompositionLocalOf { false }

@Composable
fun ShenyanTheme(
    mode: ShenyanMode = ShenyanMode.LIGHT,
    reduceMotion: Boolean = false,
    reduceTransparency: Boolean = false,
    accentColor: Color? = null,
    content: @Composable () -> Unit
) {
    val baseColors = when (mode) {
        ShenyanMode.LIGHT -> Light
        ShenyanMode.MATTE -> Matte
    }
    val colors = accentColor?.let(baseColors::withAccent) ?: baseColors
    val scheme = (if (mode == ShenyanMode.LIGHT) lightColorScheme(
        primary = colors.primary, onPrimary = colors.onPrimary,
        background = colors.canvas, onBackground = colors.text,
        surface = colors.surfaceSolid, onSurface = colors.text,
        surfaceVariant = colors.surfaceRaised, onSurfaceVariant = colors.textSecondary,
        secondary = colors.mint, tertiary = colors.lilac, error = colors.danger
    ) else darkColorScheme(
        primary = colors.primary, onPrimary = colors.onPrimary,
        background = colors.canvas, onBackground = colors.text,
        surface = colors.surfaceSolid, onSurface = colors.text,
        surfaceVariant = colors.surfaceRaised, onSurfaceVariant = colors.textSecondary,
        secondary = colors.mint, tertiary = colors.lilac, error = colors.danger
    ))
    CompositionLocalProvider(LocalSyColors provides colors, LocalSyReduceMotion provides reduceMotion,
        LocalSyReduceTransparency provides reduceTransparency) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = Shapes(
                small = RoundedCornerShape(SyMetric.radiusControl),
                medium = RoundedCornerShape(SyMetric.radiusCard),
                large = RoundedCornerShape(SyMetric.radiusSheet)
            ), content = content
        )
    }
}

enum class SyPhase { IDLE, WAITING, RUNNING, DONE, FAILED, CANCELLED, BLOCKED }

data class SyOption(val id: String, val label: String, val enabled: Boolean = true)

/** Nested surfaces become solid after three translucent layers. */
val LocalSyGlassDepth = staticCompositionLocalOf { 0 }
/** A11y: use status words, never use colour alone to distinguish running/failure. */
fun SyPhase.asChineseLabel(): String = when (this) {
    SyPhase.IDLE -> "未开始"
    SyPhase.WAITING -> "等待中"
    SyPhase.RUNNING -> "运行中"
    SyPhase.DONE -> "已完成"
    SyPhase.FAILED -> "失败，可检查"
    SyPhase.CANCELLED -> "已取消"
    SyPhase.BLOCKED -> "等待批准"
}
