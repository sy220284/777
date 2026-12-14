package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.model.LocalModelAuthKind
import com.labteto.dshmobile.local.model.LocalModelProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModelPickerCatalogTest {
    private val first = LocalModelProfile("private-ID", "model-a", "https://secret.example.test",
        provider = "Maker", displayName = "  速写  ", credentialRef = "hiddenRef", credentialBinding = "hiddenToken")
    private val second = first.copy(id = "second", baseUrl = "https://alternative.example.test")
    private val plan = first.copy(id = "plan", authKind = LocalModelAuthKind.CHATGPT_PLAN)

    @Test fun promotingTheSelectedRouteDoesNotRenumberSavedDuplicates() {
        val profiles = listOf(first, plan, second)
        val selected = localModelPickerCatalog(profiles, second.id)
        assertEquals(listOf("second", "private-ID", "plan"), selected.map { it.id })
        assertEquals("second", selected.single { it.selected }.id)
        assertTrue(selected.first().detail.endsWith("配置 2"))
        assertTrue(selected[1].detail.endsWith("配置 1"))
        assertEquals(selected.associate { it.id to it.detail },
            localModelPickerCatalog(profiles, first.id).associate { it.id to it.detail })
    }

    @Test fun tokenSearchDisambiguatesAliasModelAndSourceWithoutFallingBackToFirst() {
        val catalog = localModelPickerCatalog(listOf(first, plan), "missing")
        assertTrue(catalog.none { it.selected })
        assertEquals("速写", first.pickerTitle)
        assertEquals("model-a", first.copy(displayName = " ").pickerTitle)
        assertEquals("private-ID", catalog.matchingModels("  MAKER  model-A 速写 ").single().id)
        assertEquals("plan", catalog.matchingModels("chatgpt 速写").single().id)
        assertEquals(catalog, catalog.matchingModels(" "))
    }

    @Test fun endpointsPrivateIdsAndCredentialMetadataAreNotDisplayedOrIndexed() {
        val catalog = localModelPickerCatalog(listOf(first.copy(provider = first.baseUrl)), first.id)
        for (text in listOf("secret.example", "private-ID", "hiddenRef", "hiddenToken")) {
            assertTrue(catalog.matchingModels(text).isEmpty())
        }
    }
}
