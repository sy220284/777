package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LocalSessionDrawerRapidInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun repeatedGalleryWorkspaceAndTaskTapsRemainLiveTogether() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var gallery = 0
        var workspace = 0
        var tasks = 0
        compose.setContent {
            DshTheme {
                Column {
                    DrawerQuickActions(
                        onOpenPersonaGallery = { gallery++ },
                        onOpenDiary = {},
                        onTasks = { tasks++ },
                        onWorkspaceFiles = { workspace++ },
                        onTools = {},
                    )
                }
            }
        }
        repeat(40) {
            compose.onNodeWithText(context.getString(R.string.persona_gallery_title)).performClick()
            compose.onNodeWithText(context.getString(R.string.chatlist_workspace_files)).performClick()
            compose.onNodeWithText(context.getString(R.string.tasks_title)).performClick()
        }
        compose.runOnIdle {
            assertEquals(40, gallery)
            assertEquals(40, workspace)
            assertEquals(40, tasks)
        }
    }
}
