package com.labteto.dshmobile.ui.screens.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationHeaderFitTest {
    // The host reserves two 20dp margins, two 4dp insets and the 48dp drawer button.
    private fun fit(screen: Int, width: Int, scale: Float = 1f) = conversationHeaderFit(
        available = screen - 96, mainActions = 96, identityMark = 30, disclosure = 18,
        minTitle = (102 * scale).toInt(), fullTitle = width,
    )

    @Test fun aNarrowHostDropsTheMarkBeforeWrappingOrClippingTheName() {
        assertEquals(ConversationHeaderFit(false, 1), fit(393, 160))
        assertEquals(ConversationHeaderFit(false, 2), fit(393, 332))
        assertEquals(ConversationHeaderFit(true, 1), fit(393, 68))
        assertEquals(ConversationHeaderFit(false, 2), fit(320, 245, 1.3f))
    }

    @Test fun decorationNeverSpendsSpaceThatWouldMakeATitleFit() {
        assertTrue(fit(600, 204, 1.5f).showIdentityMark)
        for (screen in 320..800) for (scale in listOf(1f, 1.3f, 1.5f, 2f)) {
            val space = screen - 210
            for (width in listOf(space - 29, space, space + 1, space * 2, space * 3)) {
                val fit = fit(screen, width, scale)
                val textSpace = if (fit.showIdentityMark) space - 30 else space
                if (fit.titleLines == 1) assertTrue(textSpace >= width)
                if (width <= space * 2) assertTrue(width <= textSpace * fit.titleLines)
                if (width > space && textSpace < (102 * scale).toInt()) assertFalse(fit.showIdentityMark)
            }
        }
    }
}
