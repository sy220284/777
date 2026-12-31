package com.labteto.dshmobile.ui.screens.local

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.Text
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
import androidx.test.espresso.Espresso
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.shenyan.designsystem.components.TrailTopBar
import com.shenyan.designsystem.components.TrailIconAction
import com.labteto.dshmobile.ui.audit.captureUiAudit
import com.shenyan.designsystem.components.SyLiveGlassScene
import com.shenyan.designsystem.foundation.LocalTrailColors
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
                ink = LocalTrailColors.current.text
                SyLiveGlassScene(
                    modifier = Modifier.size(280.dp, 320.dp).testTag("drawer-reading-scene"),
                    underlay = { Box(Modifier.fillMaxSize().background(conversation.value)) },
                    glass = {
                        Box(Modifier.width(224.dp).fillMaxHeight()) {
                            DrawerReadingSurface { Box(Modifier.fillMaxSize()) }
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

    @Composable
    private fun DockFixture(
        select: (TrailAnchor) -> Unit = {},
        showTools: () -> Unit = {},
        showSettings: () -> Unit = {},
    ) {
        val open = androidx.compose.runtime.remember { mutableStateOf(false) }
        val selected = androidx.compose.runtime.remember { mutableStateOf(TrailAnchor.CONVERSATION) }
        Column(Modifier.width(248.dp)) {
            TrailTopBar("会话", actions = {
                TrailIconAction(FeatherIcons.SettingsOutline, context.getString(R.string.trail_manage),
                    onClick = { open.value = true })
            })
            Text("会话分区")
            TrailAnchors(selected.value, hasPendingReview = false,
                onSelect = { selected.value = it; select(it) }, rail = false)
        }
        if (open.value) TrailManagement(close = { open.value = false },
            showCapabilities = { open.value = false; showTools() },
            showSettings = { open.value = false; showSettings() })
    }

    @Test
    fun drawerDisplaysEntriesDirectlyWithoutExtraExpandButton() {
        var openToolsCount = 0
        compose.setContent { DshTheme { DockFixture(showTools = { openToolsCount++ }) } }
        listOf("conversation", "projects", "tasks").forEach {
            compose.onNodeWithTag("trail-anchor-$it").assertIsDisplayed()
        }
        listOf(R.string.app_extended_capabilities, R.string.local_run_center,
            R.string.local_drawer_projects_plain_hint, R.string.local_drawer_workspace_plain_hint,
            R.string.tools_title).forEach { compose.onNodeWithText(context.getString(it)).assertDoesNotExist() }
        compose.onNodeWithText("工作项目").assertDoesNotExist()
        compose.onNodeWithContentDescription(context.getString(R.string.trail_manage)).performClick()
        compose.onNodeWithTag("trail-management-tools").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, openToolsCount) }
    }

    @Test
    fun inlineManagementPushesTheSectionDownAndBackCollapsesOnlyItsOwnRows() {
        var returned = 0
        var opened = 0
        compose.setContent {
            BackHandler { returned++ }
            DshTheme(preference = ThemePreference.MATTE_BLACK) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val density = LocalDensity.current
                    val px = with(density) { maxWidth.toPx() }
                    CompositionLocalProvider(LocalSyReduceMotion provides true, LocalDensity provides Density(px / 248f, 2f)) {
                        DockFixture(showTools = { opened++ })
                    }
                }
            }
        }
        val heading = compose.onNodeWithText("会话分区")
        val original = heading.fetchSemanticsNode().boundsInRoot
        val toggle = compose.onNodeWithContentDescription(context.getString(R.string.trail_manage))
        toggle.performClick()
        val tools = compose.onNodeWithTag("trail-management-tools")
        val settings = compose.onNodeWithTag("trail-management-settings")
        val bounds = listOf(tools, settings).map {
            it.assertIsDisplayed().assertHeightIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot
        }
        assertTrue("Native management entries overlap", bounds[0].bottom <= bounds[1].top)
        captureUiAudit(compose, "trail-management-MATTE_BLACK-2.0-248",
            visibleTarget = tools)
        Espresso.pressBack()
        settings.assertDoesNotExist()
        assertEquals(original, heading.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle {
            assertEquals(0, opened)
            assertEquals(0, returned)
        }
        toggle.performClick()
        tools.performClick()
        tools.assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, opened) }
        Espresso.pressBack()
        compose.runOnIdle { assertEquals(1, returned) }
    }

    @Test
    fun oneDrawerKeepsAllWorkTargetsAtLargeTextWithoutAModeSwitch() {
        val opened = mutableListOf<String>()
        compose.setContent {
            DshTheme(textScale = 2f) {
                DockFixture(select = { opened += it.name }, showTools = { opened += "tools" },
                    showSettings = { opened += "settings" })
            }
        }
        listOf("projects", "tasks", "conversation").forEach {
            compose.onNodeWithTag("trail-anchor-$it").assertIsDisplayed().performClick().assertIsSelected()
        }
        listOf("tools", "settings").forEach {
            compose.onNodeWithContentDescription(context.getString(R.string.trail_manage)).assertIsDisplayed().performClick()
            compose.onNodeWithTag("trail-management-$it").assertIsDisplayed().performClick()
        }
        compose.runOnIdle { assertEquals(listOf("PROJECTS", "TASKS", "CONVERSATION", "tools", "settings"), opened) }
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
        compose.onNodeWithText(title).assertIsSelected().assertHeightIsAtLeast(64.dp).performClick()
        compose.onNodeWithTag("trail-history-more:work").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("menu-item:" + context.getString(R.string.common_rename)).performClick()
        compose.onNodeWithText(live, useUnmergedTree = true).assertIsDisplayed()
        captureUiAudit(compose, "conversation-drawer-running", "history-focus")
        compose.runOnIdle { assertEquals(1, opened); running.value = false }
        compose.onNodeWithText(live).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.sy_v5_session_current)).assertIsDisplayed()
    }

    @Test
    fun historyHeaderAtDoubleTextSeparatesFilteringFromNavigation() {
        val calls = mutableListOf<String>()
        compose.setContent {
            DshTheme(preference = ThemePreference.MATTE_BLACK) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    Box(Modifier.width(248.dp).testTag("history-header-double-text")) {
                        TrailHistoryHeader(
                            drawerOpen = true,
                            onNew = { calls += "new" },
                            onClose = { calls += "close" },
                            onFilter = { calls += "filter" },
                        )
                    }
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.trail_history_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.tasks_title)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.chatlist_workspace_files)).assertDoesNotExist()
        captureUiAudit(compose, "conversation-history-320-200-dark", "history-header-double-text")
        for (name in listOf("search", "new", "close")) {
            compose.onNodeWithTag("trail-history-" + name).assertHeightIsAtLeast(48.dp).assertIsDisplayed().performClick()
        }
        compose.runOnIdle { assertEquals(listOf("filter", "new", "close"), calls) }
    }
}
