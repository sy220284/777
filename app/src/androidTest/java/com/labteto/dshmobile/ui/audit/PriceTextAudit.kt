package com.labteto.dshmobile.ui.audit

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Constraints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

internal fun SemanticsNodeInteraction.assertReadablePrice(
    compose: ComposeContentTestRule,
    expected: String,
    frame: SemanticsNodeInteraction,
    case: String,
    scrollToPrice: Boolean = false,
) {
    val initial = fetchSemanticsNode()
    val parents = generateSequence(initial.parent) { it.parent }.toList()
    assertFalse("$case: $expected requires sideways scrolling", parents.any {
        (it.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)?.maxValue() ?: 0f) > 0f
    })
    if (scrollToPrice && parents.any {
        SemanticsProperties.VerticalScrollAxisRange in it.config && SemanticsActions.ScrollBy in it.config
    }) performScrollTo()
    val node = assertIsDisplayed().fetchSemanticsNode()
    val visible = node.boundsInRoot
    val viewport = frame.fetchSemanticsNode().boundsInRoot
    val size = node.size
    val detail = "$case: $expected; Text=$size, visible=$visible, viewport=$viewport"
    assertTrue(detail, visible.left >= viewport.left && visible.right <= viewport.right &&
        visible.top >= viewport.top && visible.bottom <= viewport.bottom)
    assertEquals(detail, size.width.toFloat(), visible.width, 0f)
    assertEquals(detail, size.height.toFloat(), visible.height, 0f)

    val layouts = mutableListOf<TextLayoutResult>()
    performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
    val reported = layouts.single()
    val input = reported.layoutInput
    assertEquals(detail, expected, input.text.text)
    assertFalse(detail, reported.didOverflowHeight)

    // Plain Text rebuilds a MultiParagraph in GetTextLayoutResult using cached parent
    // constraints; its width can exceed the actual layoutSize even when all glyphs fit.
    // Measure the same font, scale, and overflow policy within the node's real pixel box.
    val measured = compose.runOnIdle {
        TextMeasurer(input.fontFamilyResolver, input.density, input.layoutDirection).measure(
            text = input.text,
            style = input.style,
            placeholders = input.placeholders,
            maxLines = input.maxLines,
            softWrap = input.softWrap,
            overflow = input.overflow,
            constraints = Constraints(maxWidth = size.width, maxHeight = size.height),
        )
    }
    assertFalse(detail, measured.hasVisualOverflow)
    assertEquals(detail, 1, measured.lineCount)
    assertFalse(detail, measured.isLineEllipsized(0))
    assertEquals(detail, expected.length, measured.getLineEnd(0, visibleEnd = true))
    assertTrue(detail, measured.getLineLeft(0) >= 0f && measured.getLineRight(0) <= size.width)
}
