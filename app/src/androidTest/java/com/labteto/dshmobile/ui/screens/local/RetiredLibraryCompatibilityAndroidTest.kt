package com.labteto.dshmobile.ui.screens.local

import android.graphics.BitmapFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.feature.LocalFeatureCatalog
import com.labteto.dshmobile.local.presentation.PersonaPresetCatalog
import com.labteto.dshmobile.ui.sidebar.SidebarAvatarSource
import com.labteto.dshmobile.ui.sidebar.bundledSidebarAvatarSource
import com.labteto.dshmobile.ui.sidebar.parseSidebarAvatarSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetiredLibraryCompatibilityAndroidTest {
    @Test fun installedAppHasNoRetiredDrawerActionsScenesOrScreenResources() {
        val actions = LocalFeatureDrawerEntry.entries.map { it.name }
        val scenes = LocalFeatureCatalog.documentScenes
        assertTrue("WORKSPACE" in actions && "route.workspace" in scenes)
        for (retired in listOf("PERSONA_GALLERY", "DIARY")) {
            assertFalse(retired in actions)
            assertFalse("route." + retired.lowercase() in scenes)
        }
        val strings = R.string::class.java.fields.map { it.name }.toSet()
        assertTrue("local_drawer_search_hint" in strings)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertFalse(context.getString(R.string.sy_v6_search_all).contains("人物"))
        assertFalse("persona_gallery_title" in strings)
        assertFalse("chat_diary_title" in strings)
        assertFalse("local_drawer_search_open_gallery" in strings)
    }

    @Test fun existingSidebarAvatarPathsStillResolveToDecodableBundledImages() {
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        val paths = PersonaPresetCatalog.presets.mapNotNull { it.artwork?.assetPath }
        assertEquals(21, paths.distinct().size)
        for (path in paths) {
            val oldValue = "asset:" + path
            assertEquals(oldValue, bundledSidebarAvatarSource(path))
            assertEquals(SidebarAvatarSource.Bundled(path), parseSidebarAvatarSource(oldValue))
            val options = BitmapFactory.Options().apply { inSampleSize = 8 }
            val image = assets.open(path).use { BitmapFactory.decodeStream(it, null, options) }
            checkNotNull(image) { "Bundled avatar failed to decode: $path" }
            assertTrue(image.width > 0 && image.height > 0)
            image.recycle()
        }
    }
}
