package com.labteto.dshmobile.ui.screens.local

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.ui.theme.ThemePreference
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.audit.captureUiAudit
import com.shenyan.designsystem.components.SyLiveGlassScene
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.LocalSyReduceMotion
import com.shenyan.designsystem.foundation.syInkContrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LocalDrawerEntryVisibilityRegressionTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun floatingDrawerKeepsConversationPixelsOutOfTheReadingArea() {
        val theme = mutableStateOf(ThemePreference.LIGHT)
        val conversation = mutableStateOf(Color.Black)
        var ink = Color.Unspecified
        compose.setContent {
            DshTheme(preference = theme.value) {
                ink = LocalSyColors.current.text
                SyLiveGlassScene(
                    modifier = Modifier.size(280.dp, 320.dp).testTag("drawer-reading-scene"),
                    underlay = { Box(Modifier.fillMaxSize().background(conversation.value)) },
                    glass = {
                        Box(Modifier.width(224.dp).fillMaxHeight()) {
                            DrawerReadingSurface(docked = false) { Box(Modifier.fillMaxSize()) }
                        }
                    },
                )
            }
        }
        fun sample(background: Color): List<Color> {
            compose.runOnIdle { conversation.value = background }
            val pixels = compose.onNodeWithTag("drawer-reading-scene").captureToImage().toPixelMap()
            // The uncovered fifth must actually change. A frozen capture is not evidence of isolation.
            val outside = pixels[pixels.width * 9 / 10, pixels.height / 2]
            assertTrue(syInkContrastRatio(outside, background) < 1.1f)
            return listOf(1, 5, 9).flatMap { y ->
                listOf(1, 4, 7).map { x -> pixels[pixels.width * x / 10, pixels.height * y / 10] }
            }
        }
        for (mode in listOf(ThemePreference.LIGHT, ThemePreference.MATTE_BLACK)) {
            compose.runOnIdle { theme.value = mode }
            val black = sample(Color.Black)
            val white = sample(Color.White)
            black.zip(white).forEach { (a, b) ->
                assertTrue("$mode: underlying text bleeds through: $a / $b", syInkContrastRatio(a, b) < 1.03f)
                assertTrue("$mode: drawer text contrast", syInkContrastRatio(ink, a) >= 4.5f)
            }
        }
    }

    @Test
    fun drawerDisplaysEntriesDirectlyWithoutExtraExpandButton() {
        var openToolsCount = 0
        compose.setContent {
            DshTheme {
                DrawerQuickActions(
                    onHome = {},
                    onSettings = {},
                    onTasks = {},
                    onWorkspaceFiles = {},
                    onTools = { openToolsCount++ },
                )
            }
        }

        compose.onNodeWithText(context.getString(R.string.app_extended_capabilities)).assertDoesNotExist()
        compose.onNodeWithText("工作项目").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.local_run_center)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.chatlist_workspace_files)).assertExists()
        compose.onNodeWithText(context.getString(R.string.local_drawer_projects_plain_hint)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.local_drawer_workspace_plain_hint)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.tasks_title)).assertExists()
        compose.onNodeWithText(context.getString(R.string.tools_title)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.drawer_management)).performClick()
        compose.onNodeWithText(context.getString(R.string.tools_title)).performClick()
        compose.runOnIdle { assertEquals(1, openToolsCount) }
    }

    @Test
    fun inlineManagementPushesTheSectionDownAndBackCollapsesOnlyItsOwnRows() {
        val label = context.getString(R.string.drawer_management)
        val settings = context.getString(R.string.settings_title)
        val tools = context.getString(R.string.tools_title)
        lateinit var back: OnBackPressedDispatcher
        var returned = 0
        var opened = 0
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            BackHandler { returned++ }
            DshTheme(preference = ThemePreference.MATTE_BLACK) {
                CompositionLocalProvider(
                    LocalSyReduceMotion provides true,
                    LocalDensity provides Density(LocalDensity.current.density, 2f),
                ) {
                    Column(Modifier.width(248.dp).testTag("management-fixture")) {
                        DrawerQuickActions(
                            onHome = {},
                            onTasks = {},
                            onWorkspaceFiles = {},
                            onTools = { opened++ },
                            onSettings = {},
                        )
                        DrawerSectionTitle("会话分区")
                    }
                }
            }
        }
        val heading = compose.onNodeWithText("会话分区")
        val originalTop = heading.fetchSemanticsNode().boundsInRoot.top
        val toggle = compose.onNodeWithText(label)
        toggle.performClick().assert(SemanticsMatcher.expectValue(
            SemanticsProperties.StateDescription, context.getString(R.string.common_state_expanded),
        ))
        val rows = listOf(label, tools, settings).map {
            compose.onNodeWithText(it).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
                .fetchSemanticsNode().boundsInRoot
        }
        val moved = heading.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Expanding must move the section, not cover it", moved.top > originalTop)
        (rows + moved).zipWithNext().forEach { (a, b) -> assertTrue("$a overlaps $b", a.bottom <= b.top) }
        captureUiAudit(compose, "management-inline-MATTE_BLACK-2.0-248", "management-fixture")
        compose.runOnIdle { back.onBackPressed() }
        compose.onNodeWithText(settings).assertDoesNotExist()
        toggle.assert(SemanticsMatcher.expectValue(
            SemanticsProperties.StateDescription, context.getString(R.string.common_state_collapsed),
        ))
        assertEquals(originalTop, heading.fetchSemanticsNode().boundsInRoot.top, 1f)
        toggle.performClick()
        compose.onNodeWithTag("menu-item:$tools").performClick()
        compose.onNodeWithText(tools).assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, opened)
            assertEquals(0, returned)
            back.onBackPressed()
            assertEquals(1, returned)
        }
    }

    @Test
    fun oneDrawerKeepsAllWorkTargetsAtLargeTextWithoutAModeSwitch() {
        val opened = mutableListOf<String>()
        compose.setContent {
            DshTheme(textScale = 1.3f) {
                Box(Modifier.width(248.dp)) {
                    DrawerQuickActions(
                        onHome = { opened += "home" },
                        onSettings = { opened += "settings" },
                        onTasks = { opened += "tasks" },
                        onWorkspaceFiles = { opened += "workspace" },
                        onTools = { opened += "tools" },
                    )
                }
            }
        }
        listOf(
            R.string.chatlist_workspace_files to "workspace",
            R.string.tasks_title to "tasks",
            R.string.tools_title to "tools",
            R.string.drawer_workbench_home to "home",
            R.string.settings_title to "settings",
        ).forEach { (label, action) ->
            if (action == "tools" || action == "settings") {
                compose.onNodeWithText(context.getString(R.string.drawer_management)).assertIsDisplayed().performClick()
            }
            compose.onNodeWithText(context.getString(label)).assertIsDisplayed().performClick()
            compose.runOnIdle { assertEquals(action, opened.last()) }
        }
        compose.runOnIdle { assertEquals(5, opened.size) }
        listOf("聊天模式", "工作模式", "群聊", "沉浸阅读").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
        compose.onNodeWithText(context.getString(R.string.usage_calculation_title)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.minimax_quota_title)).assertDoesNotExist()
    }

    @Test
    fun sessionCannotBeDeletedBySwipeButLongPressOffersDelete() {
        val title = "滑动删除可见性测试会话标题足够长"
        val session = LocalSessionSummary(
            id = "swipe-regression",
            title = title,
            updatedAt = 10L,
        )
        var deleteRequests = 0
        compose.setContent {
            DshTheme {
                LocalSessionDrawerRow(
                    session = session,
                    displayTitle = title,
                    current = true,
                    pinned = false,
                    running = false,
                    selected = false,
                    selectionOpen = false,
                    onClick = {},
                    onSelectMultiple = {},
                    onRename = {},
                    onTogglePinned = {},
                    onDelete = { deleteRequests++ },
                )
            }
        }

        val deleteLabel = context.getString(R.string.local_delete_session)
        // No swipe-only delete control may be exposed, even after either horizontal swipe.
        compose.onNodeWithContentDescription(deleteLabel).assertDoesNotExist()
        compose.onNodeWithText(title).performTouchInput { swipeLeft() }
        compose.onNodeWithContentDescription(deleteLabel).assertDoesNotExist()
        compose.onNodeWithText(title).performTouchInput { swipeRight() }
        compose.onNodeWithContentDescription(deleteLabel).assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, deleteRequests) }

        // All session management actions, including deletion, remain in the long-press menu.
        compose.onNodeWithText(title).performTouchInput { longClick() }
        compose.onNodeWithText(context.getString(R.string.common_rename)).assertExists()
        compose.onNodeWithText(deleteLabel).performClick()
        compose.runOnIdle { assertEquals(1, deleteRequests) }
    }

    @Test
    fun longPressSessionOpensFingerAnchoredMenuAndKeepsActionsReachable() {
        var renamed = 0
        compose.setContent {
            DshTheme {
                LocalSessionDrawerRow(
                    session = LocalSessionSummary(id = "touch-menu", title = "触点定位会话", updatedAt = 1L),
                    displayTitle = "触点定位会话",
                    current = false,
                    pinned = false,
                    running = false,
                    selected = false,
                    selectionOpen = false,
                    onClick = {},
                    onSelectMultiple = {},
                    onRename = { renamed++ },
                    onTogglePinned = {},
                    onDelete = {},
                )
            }
        }
        compose.onNodeWithText("触点定位会话").performTouchInput { longClick() }
        compose.onNodeWithTag("conversation-action-popup").assertExists()
        captureUiAudit(compose, "conversation-drawer-action-menu")
        compose.onNodeWithTag("menu-item:" + context.getString(R.string.common_rename)).performClick()
        compose.runOnIdle { assertEquals(1, renamed) }
    }


    @Composable
    private fun HeaderFixture(wide: Boolean, content: @Composable () -> Unit) {
        val width = if (wide) 430.dp else 224.dp
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = minOf(LocalDensity.current.density, constraints.maxWidth / width.value)
            CompositionLocalProvider(LocalDensity provides Density(
                density = scale, fontScale = if (wide) 1f else 1.3f,
            )) {
                Box(Modifier.width(width).testTag("conversation-header-fixture")) { content() }
            }
        }
    }

    @Test
    fun narrowHeaderKeepsTitleNewSessionAndSearchReachable() {
        val title = "沿海列车 · 第七次共同旅程"
        var created = 0
        var searched = 0
        compose.setContent {
            DshTheme(preference = ThemePreference.MATTE_BLACK) {
                HeaderFixture(wide = false) {
                    WorkSurfaceHeader(
                        sessionTitle = title, statusText = "就绪", onNewSession = { created++ },
                        sessionPinned = false, onTogglePin = {}, onRenameSession = {},
                        onDeleteSession = {}, onSearchMessages = { searched++ },
                    )
                }
            }
        }
        compose.onNodeWithText(title).assertIsDisplayed()
        compose.onNodeWithTag("work-status-summary").assertHasNoClickAction()
        compose.onNodeWithContentDescription(context.getString(R.string.chatlist_new_session)).performClick()
        captureUiAudit(compose, "conversation-narrow-dark", "conversation-header-fixture")
        compose.onNodeWithContentDescription(context.getString(R.string.local_session_actions)).performClick()
        compose.onNodeWithTag("sy-action:search").performClick()
        compose.runOnIdle { assertEquals(1, searched); assertEquals(1, created) }
    }

    @Test
    fun wideHeaderKeepsExecutionRecordOnTitleAndNeverDuplicatesItInActions() {
        val status = mutableStateOf("等待工具授权")
        var opened = 0
        compose.setContent {
            DshTheme(preference = ThemePreference.LIGHT) {
                HeaderFixture(wide = true) {
                    WorkSurfaceHeader(
                        sessionTitle = "访谈录音 · 归档与校对", statusText = status.value,
                        onNewSession = {}, sessionPinned = false, onTogglePin = {},
                        onRenameSession = {}, onDeleteSession = {}, onOpenWorkEvidence = { opened++ },
                    )
                }
            }
        }
        compose.onNodeWithText(status.value, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("work-status-summary").assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { status.value = "任务步骤失败 · 可查看工作记录" }
        compose.onNodeWithText(status.value, useUnmergedTree = true).assertIsDisplayed()
        captureUiAudit(compose, "conversation-wide-work-light", "conversation-header-fixture")
        compose.onNodeWithContentDescription(context.getString(R.string.local_session_actions)).performClick()
        compose.onNodeWithTag("sy-action:rename").assertIsDisplayed()
        compose.onNodeWithTag("sy-action:evidence").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.work_evidence_title)).assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun archivedRowOpensItsReaderWithoutDisplayingActivity() {
        val label = context.getString(R.string.local_archived_session_badge)
        var opened = 0
        compose.setContent {
            DshTheme {
                LocalSessionDrawerRow(
                    session = LocalSessionSummary("archived", "历史记录", 1L),
                    displayTitle = "历史记录", current = true, pinned = false, archived = true,
                    running = true, selected = false, selectionOpen = false,
                    onClick = { opened++ }, onSelectMultiple = {}, onRename = {},
                    onTogglePinned = {}, onDelete = {},
                )
            }
        }
        compose.onNodeWithText(context.getString(R.string.local_drawer_running)).assertDoesNotExist()
        compose.onNodeWithText(label).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun currentRowDoesNotReportACancelledRunAsSuccessful() {
        val running = mutableStateOf(true)
        val title = "整理访谈录音并核查需要跟进的跨团队事项"
        var opened = 0
        compose.setContent {
            DshTheme(preference = ThemePreference.LIGHT, textScale = 1.3f) {
                Box(Modifier.width(246.dp).testTag("history-focus")) {
                    LocalSessionDrawerRow(
                        session = LocalSessionSummary("work", title, 1L),
                        displayTitle = title, current = true, pinned = true,
                        running = running.value, selected = false, selectionOpen = false,
                        onClick = { opened++ }, onSelectMultiple = {}, onRename = {},
                        onTogglePinned = {}, onDelete = {},
                    )
                }
            }
        }
        val live = context.getString(R.string.local_drawer_running)
        compose.onNodeWithText(title).assertIsSelected().performClick()
        compose.onNodeWithText(live, useUnmergedTree = true).assertIsDisplayed()
        captureUiAudit(compose, "conversation-drawer-running", "history-focus")
        compose.runOnIdle { assertEquals(1, opened); running.value = false }
        compose.onNodeWithText(live).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.sy_v5_session_current)).assertIsDisplayed()
    }
}
