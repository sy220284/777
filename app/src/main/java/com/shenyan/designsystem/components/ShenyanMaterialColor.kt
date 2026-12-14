package com.shenyan.designsystem.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.shenyan.designsystem.foundation.syInkContrastRatio
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.LocalSySceneBackdrop
import com.shenyan.designsystem.foundation.SyColors
import com.shenyan.designsystem.foundation.SySceneBackdrop

/** The same fill policy is used by drawn glass and platform controls' container colours. */
@Composable
fun syMaterialColor(tier: SyMaterialTier, regionY: Float = .5f): Color {
    val palette = LocalSyColors.current
    val scene = LocalSySceneBackdrop.current
    return remember(palette, tier, scene, syMaterialRegion(regionY)) {
        syResolveMaterialFill(palette, tier, scene, regionY)
    }
}

internal fun syMaterialRegion(regionY: Float): Int = when {
    regionY < .30f -> 0
    regionY < .74f -> 1
    else -> 2
}

private fun SySceneBackdrop.regionSample(index: Int): Color =
    if (regionColors.isNotEmpty()) {
        val color = regionColors.getOrElse(index) { regionColors.last() }
        veil?.compositeOver(color) ?: color
    } else if (glowColors.size >= 3) {
        lerp(canvas, glowColors[index].copy(alpha = 1f),
            (if (dark) .055f else if (index == 2) .020f else .035f) *
                (ambientGlow.coerceIn(0f, 1f) * 2f))
    } else canvas

internal fun SySceneBackdrop.glowAlpha(index: Int): Float {
    val opacity = (if (dark) .10f else .38f) * (ambientGlow.coerceIn(0f, 1f) * 2f)
    return glowColors[index].alpha * opacity * if (index == 2) .45f else 1f
}

/** The IME moves the composer across regions. With no picture, include the plain
 * canvas and the extremes of the three overlapping radial fields instead. */
private fun SySceneBackdrop.textEntryBackings(): List<Color> {
    if (regionColors.isNotEmpty()) return regionColors + regionExtremes.flatten()
    if (image != null) return listOf(Color.Black, Color.White)
    if (glowColors.size < 3 || ambientGlow <= 0f) return listOf(canvas)
    var layers = listOf(canvas)
    repeat(3) { index ->
        val glow = glowColors[index].copy(alpha = glowAlpha(index))
        layers = layers + layers.map { glow.compositeOver(it) }
    }
    return layers
}

/** Solve on the actual composited colour, not the opaque tint before the user slider.
 * Search toward the solid reading surface only if one of this region's samples fails.
 */
internal fun SySceneBackdrop.protectReadingFill(
    colors: SyColors, fill: Color, region: Int, sample: Color = regionSample(region),
    protectTextEntry: Boolean = false,
): Color {
    // Preserve manual glass everywhere else. Only the live input surface gets a
    // legibility floor after lens and tint; its region moves when the IME opens.
    if (!adaptiveContrast && !protectTextEntry) return fill
    val extremes = if (protectTextEntry) textEntryBackings()
        else regionExtremes.getOrNull(region).orEmpty()
    fun readable(candidate: Color, behind: Color): Boolean {
        val actual = candidate.compositeOver(behind)
        if (syInkContrastRatio(colors.text, actual) < 4.5f ||
            syInkContrastRatio(colors.weakestReadingInk, actual) < 4.5f
        ) return false
        if (!protectTextEntry) return true
        val button = colors.primary.copy(alpha = .26f).compositeOver(actual)
        return syInkContrastRatio(colors.controlInk, actual) >= 3f &&
            syInkContrastRatio(colors.linkInk, button) >= 3f
    }
    fun safe(candidate: Color) = readable(candidate, sample) && extremes.all { color ->
        readable(candidate, veil?.compositeOver(color) ?: color)
    }
    if (safe(fill)) return fill
    var low = 0f
    var high = 1f
    var best = colors.materialL5
    repeat(10) {
        val mid = (low + high) / 2f
        val candidate = lerp(fill, colors.materialL5, mid)
        if (safe(candidate)) {
            best = candidate
            high = mid
        } else low = mid
    }
    return best
}

/**
 * All five tiers draw from one root scene: the theme canvas, its static glow or the actual
 * wallpaper's sampled region. Tiers follow the chosen palette, including white reading surfaces.
 * Colour sampling is cached by AppBackgroundHost; this resolver never reads bitmap pixels.
 */
internal fun syResolveMaterialFill(
    colors: SyColors, tier: SyMaterialTier, scene: SySceneBackdrop?, regionY: Float = .5f,
): Color {
    val token = when (tier) {
        SyMaterialTier.L1_SECTION -> colors.materialL1
        SyMaterialTier.L2_BAR -> colors.materialL2
        SyMaterialTier.L3_CARD -> colors.materialL3
        SyMaterialTier.L4_OVERLAY -> colors.materialL4
        SyMaterialTier.L5_SOLID -> colors.materialL5
    }
    // Detached previews retain their palette; both light and matte live scenes use adaptive glass.
    if (scene == null) return token

    val index = syMaterialRegion(regionY)
    val sample = scene.regionSample(index)
    val tint = lerp(colors.materialL5, sample.copy(alpha = 1f),
        if (scene.regionColors.isNotEmpty()) .30f else .18f)
    if (tier == SyMaterialTier.L5_SOLID) return scene.protectReadingFill(colors, tint, index, sample)

    val transparency = scene.surfaceTransparency.coerceIn(0f, 1f)
    val desiredAlpha = (token.alpha +
        com.shenyan.designsystem.foundation.SyMaterialPolicy.adjustment(transparency)).coerceIn(.08f, .96f)
    val desired = lerp(tint, sample.copy(alpha = 1f), .12f * transparency).copy(alpha = desiredAlpha)
    return scene.protectReadingFill(colors, desired, index, sample)
}
