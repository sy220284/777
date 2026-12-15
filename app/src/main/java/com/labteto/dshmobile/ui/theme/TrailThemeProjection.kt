package com.labteto.dshmobile.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.shenyan.designsystem.foundation.SyColors
import com.shenyan.designsystem.foundation.TrailColors
import com.shenyan.designsystem.foundation.syReadableInk
import com.shenyan.designsystem.foundation.trailColors

internal data class TrailThemeProjection(
    val dark: Boolean, val trail: TrailColors, val page: SyHostColors, val controls: SyColors,
)

/** One active palette for native Trail pages and retained functional controls. */
internal fun resolveActiveTrailTheme(
    preference: ThemePreference,
    accentKey: String?,
    systemDark: Boolean,
    highContrast: Boolean,
    emphasis: Float = .5f,
): TrailThemeProjection {
    val dark = when (preference) {
        ThemePreference.LIGHT -> false
        ThemePreference.MATTE_BLACK -> true
        ThemePreference.SYSTEM -> systemDark
    }
    val neutral = trailColors(dark, highContrast)
    val choice = AccentPalettes.of(accentKey)
    val trail = if (choice.key == AccentPalettes.DEFAULT.key) neutral else {
        val saved = if (dark) choice.darkAccent else choice.lightAccent
        val protectedBackground = if (dark) neutral.input else neutral.trace
        val accent = syReadableInk(saved, protectedBackground, if (highContrast) 4.5f else 3f)
        val actionText = syReadableInk(accent, protectedBackground)
        neutral.copy(
            accent = accent, accentStrong = actionText,
            onAccent = readableAccentForeground(if (dark) choice.onDark else choice.onLight, listOf(accent)),
            trace = actionText.copy(alpha = if (dark) .16f else .09f).compositeOver(neutral.surface),
        )
    }
    val safePole = if (trail.onAccent.luminance() < .5f) Color.White else Color.Black
    val pressed = lerp(trail.accent, safePole, .1f)
    val selected = emphasis.coerceIn(0f, 1f).let {
        if (it <= .5f) lerp(trail.surface, trail.trace, it * 2f)
        else lerp(trail.trace, trail.accentStrong, (it - .5f) * .25f)
    }
    val controls = SyColors(
        canvas = trail.paper, topBar = trail.paper, materialL1 = trail.paper,
        materialL2 = trail.surface, materialL3 = trail.surface, materialL4 = trail.paper,
        materialL5 = trail.paper, materialSheen = Color.Transparent, clay = trail.accent,
        surface = trail.surface, surfaceRaised = trail.input, surfaceSolid = trail.paper,
        border = trail.divider, text = trail.text, textSecondary = trail.supporting, textTertiary = trail.supporting,
        primary = trail.accent, primaryPressed = pressed, onPrimary = trail.onAccent,
        mint = trail.accent, lilac = trail.accentStrong, warning = trail.supporting,
        danger = trail.danger, selected = selected, overlay = trail.scrim,
    )
    val inherited = if (dark) SyHostThemeTokens.matteBlack else SyHostThemeTokens.light
    val dangerBand = lerp(trail.surface, trail.danger, if (dark) .12f else .08f)
    val page = inherited.harmonizeV6(controls).copy(
        bgBase = trail.paper, bgLayer1 = trail.surface, bgLayer2 = trail.surface,
        bgLayer3 = trail.paper, bgModulePlatform = trail.input,
        borderL1 = trail.divider, borderL2 = trail.divider, borderL3 = trail.outline,
        brandPrimary = trail.accent, onBrandPrimary = trail.onAccent,
        labelPrimary = trail.text, labelSecondary = trail.supporting, labelTertiary = trail.supporting,
        labelCaption = trail.supporting, labelDimmed = trail.supporting,
        accent = trail.accent, onAccent = trail.onAccent, accentTertiary = trail.trace,
        characterAccent = trail.accentStrong, characterAccentTertiary = trail.trace,
        accentHover = pressed, hover = selected, hoverSolid = selected, hoverAccent = selected,
        active = selected, dangerHover = dangerBand,
        buttonPrimaryHover = pressed, buttonPrimaryDimmed = trail.surface,
        buttonInfoFill = trail.surface, buttonInfoHover = trail.input,
        error = trail.danger, onError = if (dark) trail.paper else Color.White,
        errorSecondary = dangerBand, errorTertiary = dangerBand,
        success = trail.accentStrong, successSecondary = trail.trace, successTertiary = trail.trace,
        warnLabel = trail.supporting, warn = trail.supporting, warnSecondary = trail.surface,
        warnTertiary = trail.input, progressFailedStart = trail.danger, progressFailedEnd = trail.danger,
        toastBg = trail.text, onToast = trail.paper, tooltipBg = trail.surface,
        userBubble = trail.input, userBubbleHighlight = trail.trace, composerCard = trail.input,
        sidebar = trail.paper, sidebarNavActive = selected, sidebarNavAccent = trail.trace,
        sidebarNavHover = trail.surface, tipSurface = trail.surface,
        codeBlockBg = trail.surface, codeBlockBanner = trail.input, inlineCode = trail.input,
        citation = trail.trace, markdownTag = trail.trace, overlayMask = trail.scrim,
    )
    return TrailThemeProjection(dark, trail, page, controls)
}
