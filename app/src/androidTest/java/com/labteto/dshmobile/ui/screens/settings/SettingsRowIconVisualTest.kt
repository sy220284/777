package com.labteto.dshmobile.ui.screens.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.ui.components.SyEntryIcons
import com.labteto.dshmobile.ui.audit.captureUiAudit
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.theme.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsRowIconVisualTest {
    @get:Rule val compose = createComposeRule()

    @Test fun narrowStatusStacksEvenAtNormalFontScale() = checkNarrowStatus(1f)

    @Test fun largeTextKeepsTheSameOneTapTarget() = checkNarrowStatus(2f)

    @Test fun sixPricesFitInsideTheReadingColumnAcrossPhoneWidthsAndTypeSizes() {
        val width = mutableStateOf(320)
        val scale = mutableStateOf(1f)
        val theme = mutableStateOf(ThemePreference.LIGHT)
        val offPeak = PricePeriodValues("空闲", formatDeepSeekPrice(0.0025), "4.5", "13.5", false)
        val peak = PricePeriodValues("高峰", "0.3", formatDeepSeekPrice(1234567.89), "27", true)
        assertEquals("0.0025", offPeak.values.first())
        assertEquals("1234567.89", peak.values[1])
        compose.setContent {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val density = minOf(LocalDensity.current.density, constraints.maxWidth.toFloat() / width.value)
                CompositionLocalProvider(LocalDensity provides Density(density, scale.value)) {
                    DshTheme(preference = theme.value) {
                        // Page margins, card and model section each consume part of the screen.
                        Box(Modifier.width(width.value.dp).padding(horizontal = 48.dp)) {
                            Box(Modifier.fillMaxWidth().testTag("reading-column")) {
                                PriceComparisonTable(offPeak, peak)
                            }
                        }
                    }
                }
            }
        }
        for (dp in listOf(320, 360, 390)) for (type in listOf(1f, 1.3f, 2f)) {
            compose.runOnIdle {
                width.value = dp
                scale.value = type
                theme.value = if (type == 1f) ThemePreference.LIGHT else ThemePreference.MATTE_BLACK
            }
            val frame = compose.onNodeWithTag("reading-column").getUnclippedBoundsInRoot()
            for (value in offPeak.values + peak.values) {
                val node = compose.onNodeWithText(value, useUnmergedTree = true)
                val bounds = node.getUnclippedBoundsInRoot()
                val detail = "$value $dp dp, $type×: $bounds vs $frame"
                assertTrue(detail, bounds.left >= frame.left && bounds.right <= frame.right)
                val results = mutableListOf<TextLayoutResult>()
                node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
                val layout = results.single()
                assertFalse(detail, layout.hasVisualOverflow)
                assertEquals(detail, 1, layout.lineCount)
            }
            if (dp == 320 && type == 2f) {
                captureUiAudit(compose, "sample-prices-MATTE_BLACK-2.0-320", "reading-column")
            }
        }
    }

    private fun checkNarrowStatus(scale: Float) {
        val title = "审批与设备权限"
        val status = "已开启 1 项 · 其余可按需开启"
        var opened = 0
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                DshTheme {
                    // A 320dp page with the real section insets already removed.
                    Box(Modifier.width(276.dp)) {
                        AppSettingsRow(SyEntryIcons.Permissions, title, value = status,
                            onClick = { opened++ }, compact = true)
                    }
                }
            }
        }
        val label = compose.onNodeWithText(title, useUnmergedTree = true)
        val value = compose.onNodeWithText(status, useUnmergedTree = true)
        assertTrue(value.fetchSemanticsNode().boundsInRoot.top >= label.fetchSemanticsNode().boundsInRoot.bottom)
        assertTextFits(label, title, scale)
        assertTextFits(value, status, scale)
        compose.onNodeWithText(title)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertHeightIsAtLeast(56.dp).performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    private fun assertTextFits(node: SemanticsNodeInteraction, expected: String, scale: Float) {
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val reported = layouts.single()
        val input = reported.layoutInput
        val visible = node.fetchSemanticsNode().boundsInRoot
        val size = reported.size
        val detail = "$expected at $scale×, node=$size, visible=$visible"
        assertEquals(detail, expected, input.text.text)
        assertEquals(detail, size.width.toFloat(), visible.width, 0f)
        assertEquals(detail, size.height.toFloat(), visible.height, 0f)
        assertFalse(detail, reported.didOverflowHeight)

        // Plain Text semantics can rebuild the paragraph at the whole column's maximum
        // width even when the label wraps its content. Use only the actual node's pixels.
        val measured = compose.runOnIdle {
            TextMeasurer(input.fontFamilyResolver, input.density, input.layoutDirection).measure(
                text = input.text, style = input.style, placeholders = input.placeholders,
                maxLines = input.maxLines, softWrap = input.softWrap, overflow = input.overflow,
                constraints = Constraints(maxWidth = size.width, maxHeight = size.height),
            )
        }
        assertFalse(detail, measured.hasVisualOverflow)
        assertEquals(detail, reported.lineCount, measured.lineCount)
        repeat(reported.lineCount) { line ->
            assertFalse(detail, reported.isLineEllipsized(line))
            assertFalse(detail, measured.isLineEllipsized(line))
            assertTrue(detail, reported.getLineLeft(line) >= 0f && reported.getLineRight(line) <= size.width)
            assertEquals(detail, reported.getLineEnd(line), measured.getLineEnd(line))
        }
        assertEquals(detail, expected.length, measured.getLineEnd(measured.lineCount - 1, visibleEnd = true))
    }

    @Test
    fun settingsIconKeepsAlignmentSlotAndWholeRowRemainsClickable() {
        var opened = 0
        compose.setContent {
            DshTheme {
                AppSettingsRow(
                    icon = SyEntryIcons.Appearance,
                    title = "外观与阅读",
                    compact = true,
                    onClick = { opened += 1 },
                )
            }
        }
        compose.onNodeWithTag("settingsRowIcon", useUnmergedTree = true)
            .assertWidthIsEqualTo(32.dp)
            .assertHeightIsEqualTo(32.dp)
        compose.onNodeWithText("外观与阅读").performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }
}
