package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasSetTextAction
import com.labteto.dshmobile.uicontract.UiMessagePage
import com.labteto.dshmobile.uicontract.UiMessageRole
import com.labteto.dshmobile.uicontract.UiMessageSearchPage
import com.labteto.dshmobile.uicontract.UiMessageSearchCursor
import com.labteto.dshmobile.uicontract.UiMessageSearchReceipt
import com.labteto.dshmobile.uicontract.UiMessageSnapshot
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.model.LocalModelAuthKind
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.LocalConversationSampleResult
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.assertIsSelected
import com.labteto.dshmobile.local.session.ArchivedPage
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.audit.captureUiAudit
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Real user entry points: opening and clicking must reach the intended action. */
class LocalSessionEntryRegressionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun quickStartAppendsToRestoredDraftAndUndoLeavesTheAttachmentInPlace() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "suggestion-" + java.util.UUID.randomUUID()
        val store = ctx.getSharedPreferences(name, android.content.Context.MODE_PRIVATE)
        val original = "原稿\n  保留排版"
        val pdf = com.labteto.dshmobile.local.attachment.LocalImportedAttachment(
            "report.pdf", "inputs/report.pdf", "application/pdf", 50, pdfPages = listOf(2),
        )
        try {
            LocalSessionDraftCache().apply { attach(store); putLocalDraft("a", original) }
            LocalSessionAttachmentDraftCache().apply {
                attach(store)
                for (id in listOf("a", "b")) {
                    forSession(id).add(pdf)
                    persistSession(id)
                }
            }
            val drafts = LocalSessionDraftCache()
            val session = mutableStateOf("a")
            compose.setContent {
                DshTheme {
                    EmptyLocalHarness(drafts, store, session.value, rememberConversationActionOwner(session.value))
                }
            }
            fun choose() {
                compose.onNodeWithText(ctx.getString(R.string.local_suggestions_title)).performClick()
                compose.onNodeWithText(ctx.getString(R.string.local_suggestion_research)).performClick()
            }
            fun checkDisk(id: String, expected: String) = compose.runOnIdle {
                assertEquals(expected, LocalSessionDraftCache().apply { attach(store) }[id])
                assertEquals(listOf(pdf), LocalSessionAttachmentDraftCache().apply { attach(store) }.forSession(id).toList())
            }
            val prompt = ctx.getString(R.string.local_prompt_research)
            choose()
            checkDisk("a", original + "\n\n" + prompt)
            compose.onNodeWithText("撤销带入").assertIsDisplayed()
            captureUiAudit(
                compose, "journey-quick-start-undo", visibleTarget = compose.onNodeWithText("撤销带入"),
            )
            compose.onNodeWithText("撤销带入").performClick()
            checkDisk("a", original)
            compose.runOnIdle { session.value = "b" }
            choose()
            checkDisk("b", prompt)
            compose.runOnIdle { session.value = "a" }
            compose.onNodeWithText("撤销带入").assertDoesNotExist()
            checkDisk("a", original)
        } finally {
            ctx.deleteSharedPreferences(name)
        }
    }

    @Test fun archivedGroupDisplaysOldSpeakersButCannotSendOrResume() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        var created = 0
        compose.setContent {
            DshTheme {
                ArchivedSessionSheet(
                    sessionId = "old-group", title = "存档",
                    read = { id, _, _ ->
                        check(id == "old-group")
                        ArchivedPage(listOf(LocalHarnessMessage(
                            id = "m", role = "assistant", content = "过去的记录", createdAt = 1L,
                            speakerName = "小雪",
                        )), null)
                    },
                    onDismiss = {}, onNewSession = { created++ },
                )
            }
        }
        compose.onNodeWithText("小雪").assertExists()
        compose.onNodeWithText("过去的记录").assertExists()
        compose.onNodeWithText("继续整理").assertDoesNotExist()
        compose.onNodeWithTag("composer-execute-once").assertDoesNotExist()
        compose.onNodeWithContentDescription(ctx.getString(R.string.chat_composer_send)).assertDoesNotExist()
        compose.onNodeWithText(ctx.getString(R.string.local_archived_session_new)).performClick()
        compose.runOnIdle { assertEquals(1, created) }
    }
    @Test fun renamePinAndDeleteConfirmationRemainUsable() {
        var renamed = 0
        var pinned = 0
        var deleted = 0
        compose.setContent {
            DshTheme {
                ConversationActionsMenu(
                    pinned = false,
                    onTogglePin = { pinned++ },
                    onRename = { renamed++ },
                    onDelete = { deleted++ },
                )
            }
        }
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        fun choose(label: Int) {
            compose.onNodeWithContentDescription(ctx.getString(R.string.local_session_actions)).performClick()
            compose.onNodeWithTag("sy-action:" + when (label) {
                R.string.common_rename -> "rename"
                R.string.advanced_pin -> "pin"
                R.string.local_delete_session -> "delete"
                else -> error("Unexpected conversation action")
            }).performClick()
        }
        choose(R.string.common_rename)
        compose.runOnIdle { assertEquals(1, renamed) }

        choose(R.string.advanced_pin)
        compose.runOnIdle { assertEquals(1, pinned) }

        choose(R.string.local_delete_session)
        compose.onNodeWithText(ctx.getString(R.string.local_delete_session_confirm_message)).assertExists()
        compose.onNodeWithText(ctx.getString(R.string.common_cancel)).performClick()
        compose.runOnIdle { assertEquals(0, deleted) }

        choose(R.string.local_delete_session)
        compose.onAllNodesWithText(ctx.getString(R.string.local_delete_session)).onLast().performClick()
        compose.runOnIdle { assertEquals(1, deleted) }
    }

    @Test fun sessionSampleMenuOpensTheRealFeatureAction() {
        val open = mutableStateOf(false)
        val requests = mutableListOf<Pair<String, String>>()
        compose.setContent {
            DshTheme {
                ConversationActionsMenu(
                    pinned = false, onTogglePin = {}, onRename = {}, onDelete = {},
                    onOpenSample = { open.value = true },
                )
                if (open.value) LocalSessionSampleSheet(
                    sessionId = "sample-session",
                    onSample = { session, prompt ->
                        requests += session to prompt
                        LocalConversationSampleResult(session, "测试模型", "这是独立预览结果", "sample-id",
                            inputTokens = 0, outputTokens = 0, usageReported = false, estimatedCostCny = null)
                    },
                    onDismiss = { open.value = false },
                )
            }
        }
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithContentDescription(ctx.getString(R.string.local_session_actions)).performClick()
        compose.onNodeWithTag("sy-action:sample").performClick()
        compose.onNodeWithTag("trail-sample-action").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(emptyList<Pair<String, String>>(), requests) }
        val input = compose.onNodeWithTag("trail-sample-prompt")
        input.performScrollTo().performClick().performTextReplacement("只看这次独立预览")
        input.assertIsFocused()
        compose.onNodeWithTag("trail-sample-action").assertIsDisplayed().performClick()
        input.assertIsNotFocused()
        val result = compose.onNodeWithText("这是独立预览结果")
        result.performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(ctx.getString(R.string.local_session_sample_usage_unreported)).assertExists()
        captureUiAudit(compose, "trail-session-sample", visibleTarget = result)
        compose.runOnIdle { assertEquals(listOf("sample-session" to "只看这次独立预览"), requests) }
    }

    @Test fun unifiedActionSheetKeepsAllConversationActionsReachable() {
        var searched = 0
        var records = 0
        var files = 0
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        compose.setContent {
            DshTheme {
                WorkSurfaceHeader(
                    sessionTitle = "测试会话", sessionId = "current",
                    statusText = "就绪", onNewSession = {}, sessionPinned = false,
                    onTogglePin = {}, onRenameSession = {}, onDeleteSession = {},
                    onOpenWorkspaceFiles = { files++ },
                    onOpenWorkEvidence = { records++ },
                    onOpenDocuments = {},
                    onOpenSample = {},
                    onSearchMessages = { searched++ },
                )
            }
        }
        compose.onNodeWithText("记录", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription(ctx.getString(R.string.local_session_actions)).performClick()
        compose.onNodeWithText("查阅").assertIsDisplayed()
        compose.onNodeWithText("会话管理").assertExists()
        compose.onNodeWithTag("sy-action:search").assertIsDisplayed()
        compose.onNodeWithTag("sy-action:evidence").assertDoesNotExist()
        captureUiAudit(compose, "conversation-header-action-sheet", "sy-modal-sheet-surface")
        val search = compose.onNodeWithTag("sy-action:search").getUnclippedBoundsInRoot()
        val fileEntry = compose.onNodeWithTag("sy-action:files").getUnclippedBoundsInRoot()
        val documents = compose.onNodeWithTag("sy-action:documents").getUnclippedBoundsInRoot()
        org.junit.Assert.assertTrue("The shared action sheet has accessible stacked rows",
            fileEntry.top > search.top && documents.top > fileEntry.top)
        org.junit.Assert.assertTrue("Action surfaces have a substantial touch width",
            search.right - search.left >= 160.dp)
        compose.onNodeWithTag("sy-action:search").performClick()
        compose.onNodeWithTag("work-status-summary").performClick()
        compose.onNodeWithContentDescription(ctx.getString(R.string.local_session_actions)).performClick()
        compose.onNodeWithTag("sy-action:files").performClick()
        compose.runOnIdle {
            assertEquals(1, searched)
            assertEquals(1, records)
            assertEquals(1, files)
        }
    }


    @Test fun modelConfigurationEntryClosesPickerThenOpensSettings() {
        var closed = 0
        var configured = 0
        compose.setContent {
            DshTheme {
                LocalModelPickerSheet(
                    profiles = emptyList(), activeProfileId = null,
                    onSelect = {}, onConfigure = { configured++ }, onDismiss = { closed++ },
                )
            }
        }
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithText(ctx.getString(R.string.local_model_picker_configure)).performClick()
        compose.runOnIdle {
            assertEquals(1, configured)
            assertEquals(1, closed)
        }
    }

    @Test fun loadedConversationSearchEntryReachesFullSearch() {
        val searches = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                V6LoadedConversationSearchSheet(
                    transcript = emptyList(),
                    onSelect = {}, onDismiss = {},
                    onSearchAll = { keyword: String -> searches += keyword },
                )
            }
        }
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNode(hasSetTextAction()).performTextInput("合同归档")
        compose.onNodeWithText(ctx.getString(R.string.sy_v6_search_all)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("合同归档"), searches) }
    }

    @Test fun conversationSearchFindsArchivedMessageOutsideLoadedRows() {
        var openedId: String? = null
        val next = object : UiMessageSearchCursor {}
        val cursors = mutableListOf<UiMessageSearchCursor?>()
        compose.setContent {
            DshTheme {
                V6LoadedConversationSearchSheet(
                    transcript = emptyList(),
                    onSelect = { openedId = it.messageId },
                    onDismiss = {},
                    onSearchAll = { _: String -> error("A retry must stay inside the current conversation") },
                    search = search@{ query, cursor ->
                        cursors += cursor
                        if (cursors.size == 2) return@search UiMessageSearchReceipt.Failed("本页读取失败")
                        val message = if (cursor == null) {
                            UiMessageSnapshot("recent-id", UiMessageRole.USER, "近期提及早期线索", 2L)
                        } else UiMessageSnapshot("archive-id", UiMessageRole.USER, "存档中的早期线索", 1L)
                        UiMessageSearchReceipt.Available(UiMessageSearchPage(
                            UiMessagePage(listOf(message), nextCursor = null),
                            hitIds = if (message.text.contains(query)) setOf(message.id) else emptySet(),
                            scannedMessages = 1L,
                            nextCursor = if (cursor == null) next else null,
                        ))
                    },
                )
            }
        }
        compose.onNode(hasSetTextAction()).performTextInput("早期线索")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        compose.waitUntil(timeoutMillis = 8_000) {
            compose.onAllNodesWithText("近期提及早期线索").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(ctx.getString(R.string.sy_v6_search_older)).performScrollTo().performClick()
        compose.onNodeWithText("本页读取失败").assertExists()
        compose.onNodeWithText("近期提及早期线索").assertExists()
        compose.onNodeWithText(ctx.getString(R.string.common_retry)).performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 8_000) {
            compose.onAllNodesWithText("存档中的早期线索").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("近期提及早期线索").assertExists()
        compose.onNodeWithText("存档中的早期线索").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf(null, next, next), cursors)
            assertEquals("archive-id", openedId)
        }
    }

    @Test fun leavingAConversationRetiresItsMenuAndDeleteConfirmationEvenAfterReturning() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val session = mutableStateOf("A")
        val epoch = mutableStateOf(0)
        val deleted = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                CompositionLocalProvider(LocalSessionOverlayEpoch provides epoch.value) {
                    val id = session.value
                    WorkSurfaceHeader(
                        sessionId = id, sessionTitle = id, statusText = "", sessionPinned = false,
                        onNewSession = {}, onTogglePin = {}, onRenameSession = {},
                        onDeleteSession = { deleted.add(id) },
                    )
                }
            }
        }
        fun open() = compose.onNodeWithContentDescription(ctx.getString(R.string.local_session_actions)).performClick()
        open()
        compose.onNodeWithTag("sy-action:delete").assertExists()
        compose.runOnIdle { epoch.value++ }
        compose.onNodeWithTag("sy-action:delete").assertDoesNotExist()
        open()
        compose.onNodeWithTag("sy-action:delete").performScrollTo().performClick()
        val prompt = ctx.getString(R.string.local_delete_session_confirm_message)
        compose.onNodeWithText(prompt).assertExists()
        val stale = compose.captureAttachedClick(
            compose.onAllNodesWithText(ctx.getString(R.string.local_delete_session)).onLast(),
        )
        compose.runOnIdle { session.value = "B" }
        compose.onNodeWithText(prompt).assertDoesNotExist()
        compose.runOnIdle { session.value = "A" }
        compose.onNodeWithText(prompt).assertDoesNotExist()
        compose.runOnIdle { stale(); assertEquals(emptyList<String>(), deleted) }
        open()
        compose.onNodeWithTag("sy-action:delete").performScrollTo().performClick()
        compose.onAllNodesWithText(ctx.getString(R.string.local_delete_session)).onLast().performClick()
        compose.runOnIdle { assertEquals(listOf("A"), deleted) }
    }

    @Test fun sameNamedProfilesAreSelectedBySourceAndStableIdentity() {
        val api = LocalModelProfile("api-ID", "model", "https://example.test",
            provider = "Maker", displayName = "速写")
        val plan = api.copy(id = "plan-ID", authKind = LocalModelAuthKind.CHATGPT_PLAN)
        val events = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                LocalModelPickerSheet(
                    profiles = listOf(api, plan), activeProfileId = plan.id,
                    onSelect = { events += it }, onConfigure = { events += "configure" },
                    onDismiss = { events += "close" },
                )
            }
        }
        compose.onNodeWithText("ChatGPT 套餐", substring = true).assertIsSelected()
        compose.onNode(hasSetTextAction()).performTextInput("maker 速写")
        compose.onNodeWithText("ChatGPT 套餐", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Maker", substring = true).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("api-ID", "close"), events) }
    }
}
