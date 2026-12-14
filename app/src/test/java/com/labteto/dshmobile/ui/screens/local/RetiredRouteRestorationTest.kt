package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.feature.LocalFeatureCatalog
import org.junit.Assert.assertEquals
import org.junit.Test

class RetiredRouteRestorationTest {
    private val destinations = LocalFeatureCatalog.modules.map {
        LocalFeatureUiContribution(it.id, restorePage = ::localFeatureRestoreOwnedPage) {}
    }

    private fun restore(vararg names: String) = localFeatureRestoreStack(names.toList(), destinations)

    @Test fun retirementMustNotCreateAnInvisibleBackStep() {
        assertEquals(listOf("HOME", "WORKSPACE"), restore("HOME", "WORKSPACE", "DIARY", "WORKSPACE"))
        assertEquals(listOf("HOME"), restore("HOME", "PERSONA_GALLERY", "HOME"))
        assertEquals(LocalFeaturePage.WORKSPACE, localFeatureCurrent(listOf("HOME", "WORKSPACE", "DIARY")))
    }

    @Test fun missingRootOrEntirelyRetiredHistoryRestoresHomeOnce() {
        assertEquals(listOf("HOME"), restore())
        assertEquals(listOf("HOME"), restore("PERSONA_GALLERY", "DIARY"))
        assertEquals(listOf("HOME", "TASKS"), restore("DIARY", "TASKS", "TASKS"))
    }

    @Test fun realReentriesStillKeepTheirIntermediateDestination() {
        val pages = listOf("HOME", "WORKSPACE", "TASKS", "WORKSPACE")
        assertEquals(pages, restore(*pages.toTypedArray()))
    }
}
