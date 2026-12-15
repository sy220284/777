package com.shenyan.designsystem.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.performScrollTo
import com.shenyan.designsystem.foundation.SyOption
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.ui.theme.DshTheme
import com.shenyan.designsystem.foundation.LocalSyReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.labteto.dshmobile.ui.audit.captureUiAudit
import org.junit.Rule
import org.junit.Test

/** Accessibility labels must stay visually readable, including shared two-column actions. */
class MobileActionReadabilityTest {
    @get:Rule val compose = createComposeRule()

    @Test fun secondaryContentCentersWithoutStretchingCompactButtonsOrMovingCards() {
        val style = mutableStateOf(SyButtonStyle.SECONDARY)
        compose.setContent {
            DshTheme {
                CompositionLocalProvider(LocalSyReduceMotion provides true) {
                    Column(Modifier.width(280.dp).testTag("action-fixture")) {
                        SyButton("通过会话创建", { }, Modifier.fillMaxWidth().height(68.dp).testTag("action"),
                            style = style.value)
                        SyButton("取消", { }, Modifier.testTag("compact"), style = style.value, compact = true)
                        SyMaterialSurface(modifier = Modifier.fillMaxWidth().height(68.dp).testTag("surface")) {
                            Text("普通内容")
                        }
                    }
                }
            }
        }
        fun bounds(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        fun textBounds(text: String) =
            compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val expected = bounds("action")
        val compact = bounds("compact")
        assertTrue("A short action must wrap, not fill the row", compact.width < expected.width / 2)
        for (variant in listOf(SyButtonStyle.SECONDARY, SyButtonStyle.PRIMARY,
            SyButtonStyle.INFO, SyButtonStyle.OUTLINE, SyButtonStyle.SECONDARY)) {
            compose.runOnIdle { style.value = variant }
            val label = textBounds("通过会话创建")
            assertEquals(variant.name, expected, bounds("action"))
            assertEquals(variant.name, compact.width, bounds("compact").width, 1f)
            assertEquals(variant.name, expected.center.x, label.center.x, 1f)
            assertEquals(variant.name, expected.center.y, label.center.y, 1f)
            assertEquals(variant.name, compact.center.x, textBounds("取消").center.x, 1f)
            assertEquals(variant.name, compact.center.y, textBounds("取消").center.y, 1f)
        }
        assertEquals(bounds("surface").topLeft, textBounds("普通内容").topLeft)
        captureUiAudit(compose, "secondary-action-geometry", "action-fixture")
    }

    @Test fun descriptiveActionWrapsCompletelyAtLargeFontAndStillSubmitsOnce() {
        val label = "继续完成账号授权与连接检查"
        var clicks = 0
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                DshTheme {
                    Box(Modifier.width(140.dp)) {
                        SyButton(label, onClick = { clicks++ })
                    }
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue("Expected real composed text layout", layouts.isNotEmpty())
        assertFalse("The action's purpose must remain visible at 200% text size", layouts.single().hasVisualOverflow)
        captureUiAudit(compose, "long-action-200pct")
        compose.onNodeWithText(label).performClick()
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test fun boundedSheetsKeepSaveVisibleWhileTheBodyScrolls() {
        var saves = 0
        compose.setContent {
            DshTheme {
                SySheetScaffold(
                    title = "设置", modifier = Modifier.width(280.dp).height(320.dp), scrollable = true,
                    footer = { SyButton("保存", onClick = { saves++ }) },
                ) {
                    repeat(24) { Text("选项 $it") }
                }
            }
        }
        compose.onNodeWithText("保存").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("选项 23").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("保存").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, saves) }
    }

    @Test fun switchLabelIsOneTargetAndDisabledControlsStayInactive() {
        val active = mutableStateOf(false)
        var changes = 0
        compose.setContent {
            DshTheme {
                Column(Modifier.width(260.dp)) {
                    SySwitch("通知", active.value, { active.value = it; changes++ })
                    SySwitch("锁定", false, { changes++ }, enabled = false)
                }
            }
        }
        compose.onNodeWithText("通知")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertHeightIsAtLeast(48.dp).assertIsOff().performClick()
        compose.onNodeWithText("通知").assertIsOn()
        compose.onNodeWithText("锁定").assertIsNotEnabled().assertIsOff()
        compose.runOnIdle { assertEquals(1, changes) }
    }

    @Test fun selectedSheetChoiceExposesItsStateAndKeepsItsValueVisible() {
        val answer = mutableStateOf(false)
        compose.setContent {
            DshTheme(componentEmphasis = 0f) {
                Box(Modifier.width(280.dp)) {
                    SySheetChoiceRow(title = "仅这一次", trailingText = "推荐", selected = answer.value) { answer.value = true }
                }
            }
        }
        compose.onNodeWithText("仅这一次")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("仅这一次").assertIsSelected()
        compose.onNodeWithText("推荐", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle { assertTrue(answer.value) }
    }

    @Test fun overflowingTabsFollowExternalSelectionWithoutClippingTheLastChoice() {
        val current = mutableStateOf("a")
        val options = listOf(SyOption("a", "第一项"), SyOption("b", "第二项"), SyOption("c", "第三项"))
        compose.setContent {
            DshTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                    SyTabs(options, current.value, { current.value = it }, modifier = Modifier.width(180.dp))
                }
            }
        }
        compose.onNodeWithText("第一项").assertIsSelected()
        compose.runOnIdle { current.value = "c" }
        compose.onNodeWithText("第三项")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assertIsSelected().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("第三项", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse(layouts.single().hasVisualOverflow)
    }
}
