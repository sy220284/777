package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.presentation.LocalWorkTemperatureControls
import com.labteto.dshmobile.local.model.LocalWorkTemperatureStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalConversationTemperatureUiTest {
    @Test fun modelCapabilityAndExplicitThinkingChoiceControlTheSameSessionSlider() {
        val profile = LocalModelProfile("ds", "deepseek-flash", "https://api.deepseek.com")
        for (withTools in listOf(false, true)) {
            val inactive = localConversationTemperatureUi(profile, fast = false, withTools = withTools)
            val active = localConversationTemperatureUi(profile, fast = true, withTools = withTools)
            assertFalse(inactive.tuningAvailable)
            assertTrue(active.tuningAvailable)
            assertEquals(inactive.range, active.range)
            val range = requireNotNull(active.range)
            assertEquals(100, range.defaultPosition)
            val session = "sampling-$withTools"
            try {
                LocalWorkTemperatureControls.setLevel(session, 2)
                assertEquals(2, LocalWorkTemperatureControls.level(session, range))
                assertEquals(range.at(50), LocalWorkTemperatureStore.requestTemperature(
                    session, profile.model, profile.baseUrl,
                )!!, 0.00001)
            } finally {
                LocalWorkTemperatureControls.setLevel(session, 4)
            }
        }
    }

    @Test fun unknownRoutesNeverOfferSamplingAndProviderDefaultsStayImplicit() {
        val unsupported = LocalModelProfile("custom", "private", "https://example.com")
        for (route in listOf(null, unsupported)) {
            val ui = localConversationTemperatureUi(route, fast = true)
            assertNull(ui.range)
            assertFalse(ui.tuningAvailable)
        }
        val gemini = LocalModelProfile("gemini", "gemini-3.8-flash",
            "https://generativelanguage.googleapis.com/v1beta/openai")
        val ordinary = localConversationTemperatureUi(gemini, fast = false)
        assertTrue(ordinary.tuningAvailable)
        assertEquals(50, requireNotNull(ordinary.range).defaultPosition)
        assertNull(LocalWorkTemperatureStore.requestTemperature(
            "untouched-gemini", gemini.model, gemini.baseUrl,
        ))
    }
}
