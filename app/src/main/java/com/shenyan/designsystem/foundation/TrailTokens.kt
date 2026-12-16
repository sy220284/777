package com.shenyan.designsystem.foundation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Opaque reading planes and independent interactive roles for the Trail workbench. */
@Immutable
data class TrailColors(
    val paper: Color,
    val surface: Color,
    val input: Color,
    val text: Color,
    val supporting: Color,
    val accent: Color,
    val accentStrong: Color,
    val onAccent: Color,
    val trace: Color,
    val attention: Color,
    val attentionInk: Color,
    val divider: Color,
    val traceRule: Color,
    val outline: Color,
    val danger: Color,
    val scrim: Color,
    val highContrast: Boolean = false,
) {
    val focus: Color get() = accent
}

private val trailDay = TrailColors(
    paper = Color.White, surface = Color(0xFFF4F7F7), input = Color(0xFFEAF2F1),
    text = Color(0xFF102628), supporting = Color(0xFF556969), accent = Color(0xFF006E62),
    accentStrong = Color(0xFF00574C), onAccent = Color.White,
    trace = Color(0xFFD9F5ED), attention = Color(0xFFFEE376), attentionInk = Color(0xFF372B00),
    divider = Color(0xFFDCE6E5), traceRule = Color(0xFFA8C2BF), outline = Color(0xFF6C8682),
    danger = Color(0xFFAC3E2B), scrim = Color(0x66102628),
)

private val trailNight = TrailColors(
    paper = Color(0xFF0E191B), surface = Color(0xFF162628), input = Color(0xFF203033),
    text = Color(0xFFF0F6F5), supporting = Color(0xFFADC0C1), accent = Color(0xFF78E1C7),
    accentStrong = Color(0xFFA4F3DE), onAccent = Color(0xFF0E191B),
    trace = Color(0xFF133D36), attention = Color(0xFFF4D852), attentionInk = Color(0xFF242112),
    divider = Color(0xFF2C4144), traceRule = Color(0xFF41645F), outline = Color(0xFF708E89),
    danger = Color(0xFFFFAB99), scrim = Color(0xA0000000),
)

private val trailHighDay = trailDay.copy(
    supporting = Color(0xFF244548), accent = Color(0xFF00473E), accentStrong = Color(0xFF00473E),
    danger = Color(0xFF8C2316), divider = Color(0xFF859F9B), highContrast = true,
)

private val trailHighNight = trailNight.copy(
    supporting = Color(0xFFDFEDEB), accent = Color(0xFF97F7D8), accentStrong = Color(0xFF97F7D8),
    danger = Color(0xFFFFBDAF), divider = Color(0xFF708E89), highContrast = true,
)

fun trailColors(dark: Boolean, highContrast: Boolean = false): TrailColors = when {
    dark && highContrast -> trailHighNight
    highContrast -> trailHighDay
    dark -> trailNight
    else -> trailDay
}

val LocalTrailColors = staticCompositionLocalOf { trailDay }
val LocalTrailTextWeight = staticCompositionLocalOf { 0 }

@Composable
fun TextStyle.withTrailReadingWeight(): TextStyle {
    val adjustment = LocalTrailTextWeight.current.coerceIn(0, 2)
    if (adjustment == 0) return this
    return copy(fontWeight = FontWeight(((fontWeight ?: FontWeight.Normal).weight + 100 * adjustment).coerceAtMost(800)))
}

object TrailType {
    private fun role(size: Int, line: Int, weight: Int) = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = size.sp,
        lineHeight = line.sp,
        fontWeight = FontWeight(weight),
    )

    val display = role(28, 36, 700)
    val title = role(19, 27, 700)
    val topBar = role(17, 24, 650)
    val body = role(16, 26, 400)
    val rowTitle = role(16, 23, 600)
    val support = role(14, 21, 400)
    val metadata = role(13, 19, 400)
}

object TrailSpace {
    val hit = 48.dp
    val icon = 21.dp
    val rowMin = 64.dp
    val primaryHeight = 50.dp
    val inputHeight = 54.dp
    val radiusControl = 14.dp
    val radiusMedia = 16.dp
    val gap4 = 4.dp
    val gap8 = 8.dp
    val gap12 = 12.dp
    val gap16 = 16.dp
    val gap24 = 24.dp
    val gap32 = 32.dp
    fun pageInset(width: Dp): Dp = if (width <= 355.dp) gap16 else 20.dp
    fun pageInset(width: Int): Dp = pageInset(width.dp)
}
