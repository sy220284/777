package com.labteto.dshmobile.ui.screens.local

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.theme.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LocalSessionDrawerDialogTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun atDoubleText(content: @Composable () -> Unit) {
        compose.setContent {
            DshTheme(preference = ThemePreference.MATTE_BLACK) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    content()
                }
            }
        }
    }

    @Test fun renameRejectsBlankAndCommitsOnlyTrimmedText() {
        val saves = mutableListOf<String>()
        var dismissals = 0
        atDoubleText {
            RenameDialog(
                initial = "旧标题",
                title = "重命名会话",
                onDismiss = { dismissals++ },
                onConfirm = { saves += it },
            )
        }
        val editor = compose.onNodeWithTag("trail-rename-field")
        editor.performTextReplacement("    ")
        val save = compose.onNodeWithTag("trail-dialog-confirm")
        save.assertIsNotEnabled()
        compose.runOnIdle { assertEquals(emptyList<String>(), saves) }
        editor.performTextReplacement("   三亚海岸勘景  ")
        save.performScrollTo().assertHeightIsAtLeast(48.dp).assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(listOf("三亚海岸勘景"), saves)
            assertEquals(0, dismissals)
        }
    }

    @Test fun confirmationShowsItsTargetAndRequiresAnExplicitTap() {
        val open = mutableStateOf(true)
        val calls = mutableListOf<String>()
        val message = "“海岸勘景”\n删除后该会话与历史记录将被移除，确定继续吗？"
        atDoubleText {
            if (open.value) {
                ConfirmDialog(
                    title = "删除会话",
                    body = message,
                    confirmLabel = "删除会话",
                    onDismiss = { open.value = false; calls += "cancel" },
                    onConfirm = { open.value = false; calls += "delete" },
                )
            }
        }
        compose.onNodeWithText(message, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("trail-dialog-cancel").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText(message, useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("cancel"), calls); open.value = true }
        compose.onNodeWithTag("trail-dialog-confirm").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(listOf("cancel", "delete"), calls) }
    }
}
