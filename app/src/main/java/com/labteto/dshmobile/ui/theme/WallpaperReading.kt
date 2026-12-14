package com.labteto.dshmobile.ui.theme

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.shenyan.designsystem.foundation.SyColors
import com.shenyan.designsystem.foundation.SySceneBackdrop
import com.shenyan.designsystem.foundation.syInkContrastRatio

internal val LocalWallpaperReadingFill = staticCompositionLocalOf { Color.Transparent }

@Composable
internal fun wallpaperReadingFill(): Color = LocalWallpaperReadingFill.current

/** Apply once to the reading column, never to the root scene or every message. */
@Composable
internal fun Modifier.wallpaperReadingBand(): Modifier {
    val fill = wallpaperReadingFill()
    return if (fill.alpha == 0f) this else background(fill)
}

internal data class WallpaperReadingPlan(val fill: Color, val palette: SyColors)

/**
 * Sample the same cropped scene and global veil as the glass renderer. Use a
 * conservative envelope across channels, so a bright/dark boundary between
 * two sampled regions cannot hide text that is scrolling between them.
 * This is independent of the user's glass transparency and leaves it alone.
 */
internal fun wallpaperReadingPlan(
    palette: SyColors,
    hasImage: Boolean,
    scene: SySceneBackdrop?,
): WallpaperReadingPlan {
    if (!hasImage) return WallpaperReadingPlan(Color.Transparent, palette)

    val darkInk = palette.text.luminance() < .5f
    val neutral = if (darkInk) Color.White else Color.Black
    val samples = if (scene == null || scene.regionExtremes.size < 3 ||
        scene.regionExtremes.any { it.size < 2 }
    ) {
        // The bitmap can arrive one frame before the crop measurements.
        listOf(Color.Black, Color.White)
    } else {
        scene.regionColors + scene.regionExtremes.flatten()
    }
    val backings = samples.map { sample ->
        val pixel = sample.compositeOver(scene?.canvas ?: palette.canvas)
        scene?.veil?.compositeOver(pixel) ?: pixel
    }
    fun edge(channel: (Color) -> Float): Float =
        if (darkInk) backings.minOf(channel) else backings.maxOf(channel)
    val worst = Color(edge { it.red }, edge { it.green }, edge { it.blue })
    val textRoles = listOf(palette.text, palette.textSecondary, palette.textTertiary)
    fun layer(alpha: Int) = neutral.copy(alpha = alpha / 255f)
    fun readable(alpha: Int): Boolean {
        val background = layer(alpha).compositeOver(worst)
        val luminance = background.luminance()
        return textRoles.all { ink ->
            (if (darkInk) ink.luminance() < luminance else ink.luminance() > luminance) &&
                syInkContrastRatio(ink, background) >= 4.6f
        }
    }
    var low = 0
    var high = 255
    while (low < high) {
        val middle = (low + high) / 2
        if (readable(middle)) high = middle else low = middle + 1
    }
    val fill = layer(low)
    // Recalculate semantic links/status/control inks on this final local background,
    // not on the nominal light or matte canvas behind the wallpaper.
    val adjusted = palette.copy(readingBackdrop = fill.compositeOver(worst))
    return WallpaperReadingPlan(if (low == 0) Color.Transparent else fill, adjusted)
}
