package com.labteto.dshmobile.ui.screens.local


import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.local.model.LocalModelAuthKind
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.presentation.LocalConversationSurfaceState
import com.labteto.dshmobile.local.send.LocalSendResult
import com.labteto.dshmobile.ui.shenyan.SY_COMPOSER_FIELD_TAG
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LocalConversationComposerRegressionTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun bindingSyncBlocksSendAndBothStopControlsWithoutLosingDraft() {
        val draft = mutableStateOf("留给原会话的内容")
        val ready = mutableStateOf(false)
        val frame = mutableStateOf(LocalConversationSurfaceState(
            loading = false, configured = true, sessionId = "binding", usageMode = LocalUsageMode.WORK,
        ))
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = frame.value, composerBound = ready.value,
                    activeModelProfile = null, input = draft.value, attachments = emptyList(),
                    onInputChange = { draft.value = it }, onRemoveAttachment = {},
                    onClearAttachments = {}, onOpenAttachmentPicker = {},
                    onSend = { _, _ -> error("未就绪时不能发送") },
                    onStop = { error("未就绪时不能停止") }, onPlanModeChange = {},
                )
            }
        }
        val send = context.getString(R.string.chat_composer_send)
        val stop = context.getString(R.string.chat_composer_stop)
        compose.onNodeWithTag("composer-binding-sync").assertIsDisplayed()
        compose.onNodeWithContentDescription(send).assertIsNotEnabled()
        compose.runOnIdle { frame.value = frame.value.copy(running = true) }
        compose.onNodeWithText(context.getString(R.string.local_work_submit_queue)).assertExists()
        compose.onNodeWithContentDescription(stop).assertIsNotEnabled()
        compose.runOnIdle { frame.value = frame.value.copy(usageMode = LocalUsageMode.WORK) }
        compose.onNodeWithContentDescription(stop).assertIsNotEnabled()
        compose.runOnIdle {
            frame.value = frame.value.copy(usageMode = LocalUsageMode.WORK, running = false)
            ready.value = true
        }
        compose.onNodeWithTag("composer-binding-sync").assertDoesNotExist()
        compose.onNodeWithContentDescription(send).assertIsEnabled()
        compose.runOnIdle { assertEquals("留给原会话的内容", draft.value) }
    }

    @Test
    fun sendExceptionKeepsDraftAndReportsUnknownDelivery() {
        val draft = mutableStateOf("暂存的原稿")
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(
                        loading = false, configured = true, sessionId = "failed-send",
                        usageMode = LocalUsageMode.WORK,
                    ),
                    activeModelProfile = null, input = draft.value, attachments = emptyList(),
                    onInputChange = { draft.value = it }, onRemoveAttachment = {},
                    onClearAttachments = {}, onOpenAttachmentPicker = {},
                    onSend = { _, _ -> throw IllegalStateException("storage unavailable") },
                    onStop = {}, onPlanModeChange = {},
                )
            }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.chat_composer_send)).performClick()
        compose.onNodeWithTag("composer-send-unconfirmed").assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.runOnIdle { assertEquals("暂存的原稿", draft.value) }
    }

    @Test
    fun sendReceiptDoesNotClearDraftEditedWhileWaiting() {
        val draft = mutableStateOf("第一段")
        val receipt = kotlinx.coroutines.CompletableDeferred<LocalSendResult>()
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(
                        loading = false, configured = true, sessionId = "pending-send",
                        usageMode = LocalUsageMode.WORK,
                    ),
                    activeModelProfile = null, input = draft.value, attachments = emptyList(),
                    onInputChange = { draft.value = it }, onRemoveAttachment = {},
                    onClearAttachments = {}, onOpenAttachmentPicker = {},
                    onSend = { _, _ -> receipt.await() },
                    onStop = {}, onPlanModeChange = {},
                )
            }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.chat_composer_send)).performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.chat_composer_send)).assertIsNotEnabled()
        compose.runOnIdle { draft.value = "提交期间编辑的新稿" }
        compose.waitForIdle()
        compose.runOnIdle { receipt.complete(LocalSendResult.Started) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals("提交期间编辑的新稿", draft.value) }
    }

    @Test fun narrowPhoneWithLargeTextKeepsModelTaskAndSendTargets() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.6f)) {
                DshTheme {
                    Box(Modifier.width(320.dp)) {
                        LocalConversationComposer(
                            state = LocalConversationSurfaceState(loading = false, configured = true, sessionId = "narrow"),
                            activeModelProfile = null, input = "保留这份草稿", attachments = emptyList(),
                            onInputChange = {}, onRemoveAttachment = {}, onClearAttachments = {},
                            onOpenAttachmentPicker = {}, onSend = { _, _ -> error("not sending") },
                            onSendTask = { _, _ -> error("not executing") }, onStop = {}, onPlanModeChange = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag("composer-model-selection").assertIsDisplayed().assertWidthIsAtLeast(48.dp)
        compose.onNodeWithTag("composer-execute-once").assertIsDisplayed().assertWidthIsAtLeast(48.dp)
        compose.onNodeWithContentDescription(context.getString(R.string.chat_composer_send))
            .assertIsDisplayed().assertWidthIsAtLeast(48.dp)
    }

    @Test fun recoveryRefillsOnlyThroughExplicitRestoreAndHidesAfterANewRejection() {
        val rejection = mutableStateOf<String?>(null)
        val restored = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                LocalConversationErrorCard(
                    sendRejectMessage = rejection.value, stateError = "上次发送尚未完成",
                    restoreRequest = "保留发送前的完整文字",
                    onRestoreRequest = { restored.add(it) },
                    onSwitchModelSource = { error("恢复不是连接模型") },
                )
            }
        }
        val restore = context.getString(R.string.local_restore_request)
        compose.runOnIdle { assertTrue(restored.isEmpty()) }
        compose.onNodeWithText(restore).assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(listOf("保留发送前的完整文字"), restored)
            rejection.value = "当前输入没有发送"
        }
        compose.onNodeWithText(restore).assertDoesNotExist()
        compose.onNodeWithText("当前输入没有发送").assertIsDisplayed()
    }

    @Test fun unconfiguredConversationKeepsDraftButCannotSubmitOrExecuteIt() {
        val input = mutableStateOf("还没选模型的草稿")
        val deliveries = mutableListOf<String>()
        var modelOpened = 0
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(loading = false, configured = false,
                        sessionId = "unconfigured"),
                    activeModelProfile = null, input = input.value, attachments = emptyList(),
                    onInputChange = { input.value = it }, onRemoveAttachment = {},
                    onOpenAttachmentPicker = {}, onClearAttachments = {},
                    onOpenModelPicker = { modelOpened++ },
                    onSend = { _, _ -> deliveries += "message"; LocalSendResult.Started },
                    onSendTask = { _, _ -> deliveries += "task"; LocalSendResult.Started },
                    onSendTeam = { _, _ -> deliveries += "team"; LocalSendResult.Started },
                    onStop = {}, onPlanModeChange = {},
                )
            }
        }
        compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG).performTextReplacement("继续写，但不执行")
        compose.onNodeWithTag("composer-send").assertIsNotEnabled()
        compose.onNodeWithTag("composer-execute-once").assertIsNotEnabled()
        compose.onNodeWithTag("composer-model-selection").performScrollTo().performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.local_execution_options)).performClick()
        compose.onNodeWithTag("composer-execute-task").assertIsNotEnabled()
        compose.onNodeWithTag("composer-execute-team").assertIsNotEnabled()
        compose.runOnIdle {
            assertTrue(deliveries.isEmpty())
            assertEquals("继续写，但不执行", input.value)
            assertEquals(1, modelOpened)
        }
    }

    @Test fun pendingSubmissionDoesNotLockAnotherSessionOrClearReopenedDraft() {
        val session = mutableStateOf("A")
        val pending = kotlinx.coroutines.CompletableDeferred<LocalSendResult>()
        val cleared = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(loading = false, configured = true, sessionId = session.value),
                    activeModelProfile = null, input = "同一段文字", attachments = emptyList(),
                    onInputChange = { cleared += it }, onRemoveAttachment = {},
                    onClearAttachments = {}, onOpenAttachmentPicker = {},
                    onSend = { _, _ -> pending.await() }, onStop = {}, onPlanModeChange = {},
                )
            }
        }
        val send = compose.onNodeWithContentDescription(context.getString(R.string.chat_composer_send))
        send.performClick().assertIsNotEnabled()
        compose.runOnIdle { session.value = "B" }
        send.assertIsEnabled()
        compose.runOnIdle { session.value = "A" }
        send.assertIsEnabled()
        compose.runOnIdle { pending.complete(LocalSendResult.Started) }
        compose.runOnIdle { assertTrue(cleared.isEmpty()) }
    }

    @Test
    fun duplicateNamesHaveOrderedActionsAndUnavailablePreviewIsAnnouncedPolitely() {
        val images = listOf(
            LocalImportedAttachment("同名.png", "inputs/one.png", "image/png", 4),
            LocalImportedAttachment("同名.png", "inputs/two.png", "image/png", 4),
            LocalImportedAttachment("同名.pdf", "inputs/three.pdf", "application/pdf", 8),
        )
        val removals = mutableListOf<Int>()
        var skipped = 0
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(loading = false, configured = true,
                        sessionId = "names", usageMode = LocalUsageMode.WORK),
                    activeModelProfile = null, input = "留在草稿里", attachments = images,
                    onRemoveAttachment = { removals += it }, onSelectPdfPages = { _, _ -> },
                    attachmentImportProgress = 2 to 3, onCancelAttachmentImport = { skipped++ },
                    onInputChange = {}, onClearAttachments = { error("must not clear") },
                    onOpenAttachmentPicker = {}, onSend = { _, _ -> error("must not submit") },
                    onStop = {}, onPlanModeChange = {},
                )
            }
        }
        val remove = context.getString(R.string.common_remove)
        val fallback = "无法预览第 1 个附件：同名.png"
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasContentDescription(fallback)).fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithContentDescription(fallback).assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithContentDescription(remove + "第 1 个附件：同名.png").assertIsDisplayed()
        compose.onNodeWithTag("composer-attachments").performScrollToIndex(1)
        compose.onNodeWithContentDescription(remove + "第 2 个附件：同名.png").performClick()
        compose.onNodeWithTag("composer-attachments").performScrollToIndex(2)
        compose.onNodeWithContentDescription(
            context.getString(R.string.local_pdf_choose_pages) + "，第 3 个附件：同名.pdf",
        ).assertIsDisplayed()
        compose.onNodeWithContentDescription(remove + "第 3 个附件：同名.pdf").assertIsDisplayed()
        compose.onNodeWithTag("composer-cancel-import").performClick()
        compose.onNodeWithText("留在草稿里").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(1), removals)
            assertEquals(1, skipped)
        }
    }

    @Test
    fun multipleFilesUseCompactChipsAndImportDisablesSend() {
        val files = listOf(
            LocalImportedAttachment(
                name = "claude-code-very-long-release-file-name-linux-x64.tar.gz",
                relativePath = ".dsh/attachments/one.gz",
                mediaType = "application/gzip",
                bytes = 104_857_600L,
            ),
            LocalImportedAttachment(
                name = "notes.md",
                relativePath = ".dsh/attachments/two.md",
                mediaType = "text/markdown",
                bytes = 512,
            ),
        )
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(
                        loading = false, configured = true,
                        sessionId = "multi-documents", usageMode = LocalUsageMode.WORK,
                    ),
                    activeModelProfile = null,
                    input = "分析这些文件",
                    attachments = files,
                    attachmentImportProgress = 1 to 2,
                    onInputChange = {},
                    onRemoveAttachment = {},
                    onClearAttachments = {},
                    onOpenAttachmentPicker = {},
                    onSend = { _, _ -> LocalSendResult.Empty },
                    onStop = {},
                    onPlanModeChange = {},
                )
            }
        }
        compose.onNodeWithText("正在添加附件 1/2").assertIsDisplayed()
        compose.onNodeWithText("100.0 MB").assertDoesNotExist()
        compose.onNodeWithText("GZ · 100.0 MB").assertIsDisplayed()
        compose.onNodeWithTag("composer-attachments").performScrollToIndex(1)
        compose.onNodeWithText("notes.md").assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.chat_composer_send))
            .assertIsNotEnabled()
    }

    @Test
    fun plusButtonOpensAttachmentPickerDirectly() {
        var attachmentPickerOpenCount = 0
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(
                        loading = false,
                        configured = true,
                        sessionId = "attachment-direct",
                        usageMode = LocalUsageMode.WORK,
                    ),
                    activeModelProfile = null,
                    input = "",
                    attachments = emptyList(),
                    onInputChange = {},
                    onRemoveAttachment = {},
                    onClearAttachments = {},
                    onOpenAttachmentPicker = { attachmentPickerOpenCount++ },
                    onSend = { _, _ -> LocalSendResult.Empty },
                    onStop = {},
                    onPlanModeChange = {},
                )
            }
        }

        compose.onNodeWithContentDescription(
            context.getString(R.string.local_composer_more_actions),
        ).performClick()

        compose.runOnIdle {
            assertEquals(1, attachmentPickerOpenCount)
        }
    }


    @Test
    fun focusedPlusOpensFullPickerAndPreservesDraft() {
        var openCount = 0
        val draft = "未发送的草稿"
        val focusChanges = mutableListOf<Boolean>()
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(
                        loading = false,
                        configured = true,
                        sessionId = "attachment-focused",
                        usageMode = LocalUsageMode.WORK,
                    ),
                    activeModelProfile = null,
                    input = draft,
                    attachments = emptyList(),
                    onInputChange = {},
                    onRemoveAttachment = {},
                    onClearAttachments = {},
                    onOpenAttachmentPicker = { openCount++ },
                    onSend = { _, _ -> LocalSendResult.Empty },
                    onStop = {},
                    onPlanModeChange = {},
                    onFocusChanged = { focusChanges += it },
                )
            }
        }

        compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG).performClick().assertIsFocused()
        compose.waitForIdle()
        compose.onNodeWithContentDescription(
            context.getString(R.string.local_composer_more_actions),
        ).performClick()
        compose.waitForIdle()

        compose.runOnIdle {
            assertEquals(1, openCount)
            assertTrue(focusChanges.contains(true))
            assertEquals(false, focusChanges.last())
        }
        compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG).assertTextContains(draft)
        compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG).assertIsNotFocused()
    }

    @Test
    fun workModeFocusedPlusOpensSamePicker() {
        var openCount = 0
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(
                        loading = false,
                        configured = true,
                        sessionId = "work-attachment-focused",
                        usageMode = LocalUsageMode.WORK,
                    ),
                    activeModelProfile = null,
                    input = "",
                    attachments = emptyList(),
                    onInputChange = {},
                    onRemoveAttachment = {},
                    onClearAttachments = {},
                    onOpenAttachmentPicker = { openCount++ },
                    onSend = { _, _ -> LocalSendResult.Empty },
                    onStop = {},
                    onPlanModeChange = {},
                )
            }
        }

        compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG).performClick().assertIsFocused()
        compose.waitForIdle()
        compose.onNodeWithContentDescription(
            context.getString(R.string.local_composer_more_actions),
        ).performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(1, openCount) }
    }

    @Test
    fun focusChangeIsForwardedToConversationSurface() {
        var focused = false
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(
                        loading = false,
                        configured = true,
                        sessionId = "focus-forward",
                        usageMode = LocalUsageMode.WORK,
                    ),
                    activeModelProfile = null,
                    input = "",
                    attachments = emptyList(),
                    onInputChange = {},
                    onRemoveAttachment = {},
                    onClearAttachments = {},
                    onOpenAttachmentPicker = {},
                    onSend = { _, _ -> LocalSendResult.Empty },
                    onStop = {},
                    onPlanModeChange = {},
                    onFocusChanged = { focused = it },
                )
            }
        }

        compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG).performClick().assertIsFocused()
        compose.waitForIdle()

        compose.runOnIdle {
            assertTrue(focused)
        }
    }
    @Test
    fun explicitTaskIsConsumedOnceAndTheNextTextRemainsOrdinary() {
        val draft = mutableStateOf("这一次执行")
        val deliveries = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(loading = false, configured = true, sessionId = "ordinary"),
                    activeModelProfile = null, input = draft.value, attachments = emptyList(),
                    onInputChange = { draft.value = it }, onRemoveAttachment = {},
                    onClearAttachments = {}, onOpenAttachmentPicker = {},
                    onSend = { text, _ -> deliveries += "ordinary:$text"; LocalSendResult.Started },
                    onSendTask = { text, _ -> deliveries += "task:$text"; LocalSendResult.Started },
                    onStop = {}, onPlanModeChange = {},
                )
            }
        }
        compose.onNodeWithTag("composer-execute-once").performClick()
        compose.runOnIdle { assertEquals("", draft.value); draft.value = "/steer 仅文本" }
        compose.onNodeWithContentDescription(context.getString(R.string.chat_composer_send)).performClick()
        compose.runOnIdle { assertEquals(listOf("task:这一次执行", "ordinary:/steer 仅文本"), deliveries) }
    }

    @Test
    fun reviewingTaskAdjustmentNeverChangesTheOrdinaryQueueAction() {
        val draft = mutableStateOf("原稿")
        val deliveries = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(
                        loading = false, configured = true, sessionId = "work",
                        usageMode = LocalUsageMode.WORK, running = true,
                    ),
                    activeModelProfile = null, input = draft.value, attachments = emptyList(),
                    onInputChange = { draft.value = it }, onRemoveAttachment = {},
                    onClearAttachments = {}, onOpenAttachmentPicker = {},
                    onSend = { text, _ -> deliveries += "ordinary:$text"; LocalSendResult.Queued },
                    onSendTask = { text, _ -> deliveries += "task:$text"; LocalSendResult.Queued },
                    onStop = {}, onPlanModeChange = {},
                )
            }
        }
        val review = context.getString(R.string.local_work_steer_now)
        val confirm = context.getString(R.string.local_work_submit_steer)
        val queue = context.getString(R.string.local_work_submit_queue)
        compose.onNodeWithText(review).performClick()
        compose.onNodeWithText(context.getString(R.string.local_work_steer_boundary)).assertIsDisplayed()
        compose.onNodeWithText(confirm).assertExists()
        compose.onNodeWithText(queue).performClick()
        compose.runOnIdle {
            assertEquals(listOf("ordinary:原稿"), deliveries)
            draft.value = "更新任务"
        }
        compose.onNodeWithText(confirm).assertDoesNotExist()
        compose.onNodeWithText(review).performClick()
        compose.runOnIdle { draft.value = "另一份稿" }
        compose.onNodeWithText(confirm).assertDoesNotExist()
        compose.onNodeWithText(review).performClick()
        compose.onNodeWithText(confirm).performClick()
        compose.runOnIdle {
            assertEquals(listOf("ordinary:原稿", "task:/steer 另一份稿"), deliveries)
            assertEquals("", draft.value)
        }
    }

    @Test
    fun unconfiguredWorkSendKeepsDraftAndDoesNotNavigate() {
        verifyUnconfiguredSend(LocalUsageMode.WORK)
    }

    private fun verifyUnconfiguredSend(mode: LocalUsageMode) {
        val sent = mutableListOf<String>()
        val changedDrafts = mutableListOf<String>()
        var attachmentsCleared = 0
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(
                        loading = false,
                        configured = false,
                        sessionId = "unconfigured-${mode.name}",
                        usageMode = mode,
                    ),
                    activeModelProfile = null,
                    input = "来了",
                    attachments = emptyList(),
                    onInputChange = { changedDrafts += it },
                    onRemoveAttachment = {},
                    onClearAttachments = { attachmentsCleared++ },
                    onOpenAttachmentPicker = {},
                    onSend = { text, _ ->
                        sent += text
                        LocalSendResult.Started
                    },
                    onStop = {},
                    onPlanModeChange = {},
                )
            }
        }

        compose.onNodeWithContentDescription(
            context.getString(R.string.chat_composer_send),
        ).assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle {
            assertTrue(sent.isEmpty())
            assertTrue(changedDrafts.isEmpty())
            assertEquals(0, attachmentsCleared)
        }
        compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG).assertTextContains("来了")
    }

    @Test
    fun unconfiguredSendErrorOffersExplicitModelConnectionAction() {
        var connectCount = 0
        compose.setContent {
            DshTheme {
                LocalConversationErrorCard(
                    sendRejectMessage = context.getString(R.string.local_send_rejected_unconfigured),
                    stateError = null,
                    restoreRequest = null,
                    onRestoreRequest = {},
                    onSwitchModelSource = { connectCount++ },
                    showConnectAction = true,
                )
            }
        }

        compose.onNodeWithText(context.getString(R.string.local_welcome_connect_action)).performClick()
        compose.runOnIdle { assertEquals(1, connectCount) }
    }


    @Test
    fun chatGptPlanComposerDoesNotShowManageUsageButton() {
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(
                        loading = false,
                        configured = true,
                        sessionId = "chatgpt-plan-composer",
                        usageMode = LocalUsageMode.WORK,
                    ),
                    activeModelProfile = LocalModelProfile(
                        id = "plan",
                        model = "gpt-test",
                        baseUrl = "https://api.openai.com/v1",
                        authKind = LocalModelAuthKind.CHATGPT_PLAN,
                    ),
                    input = "",
                    attachments = emptyList(),
                    onInputChange = {},
                    onRemoveAttachment = {},
                    onClearAttachments = {},
                    onOpenAttachmentPicker = {},
                    onSend = { _, _ -> LocalSendResult.Empty },
                    onStop = {},
                    onPlanModeChange = {},
                )
            }
        }
        compose.onNodeWithText("管理使用额度").assertDoesNotExist()
    }

    @Test
    fun chatGptPlanUsageErrorOffersModelSwitchWithoutManageUsage() {
        var switchCount = 0
        compose.setContent {
            DshTheme {
                LocalConversationErrorCard(
                    sendRejectMessage = null,
                    stateError = "CHATGPT_PLAN_LIMIT_REACHED",
                    restoreRequest = null,
                    onRestoreRequest = {},
                    onSwitchModelSource = { switchCount++ },
                )
            }
        }
        compose.onNodeWithText("管理使用额度").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.chatgpt_switch_model_source)).performClick()
        compose.runOnIdle { assertEquals(1, switchCount) }
    }

    @Test
    fun focusRevealsReasoningActionAndPopupDoesNotReplaceDraft() {
        val draft = "待发送内容"
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(
                        loading = false, configured = true,
                        sessionId = "reasoning-focus",
                        usageMode = LocalUsageMode.WORK,
                    ),
                    activeModelProfile = null,
                    input = draft,
                    attachments = emptyList(),
                    onInputChange = {},
                    onRemoveAttachment = {},
                    onClearAttachments = {},
                    onOpenAttachmentPicker = {},
                    onSend = { _, _ -> LocalSendResult.Empty },
                    onStop = {},
                    onPlanModeChange = {},
                )
            }
        }
        compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG).performClick().assertIsFocused()
        compose.onNodeWithContentDescription(
            context.getString(
                R.string.local_composer_reasoning_action,
                context.getString(R.string.local_composer_reasoning_default),
            ),
        ).performClick()
        compose.onNodeWithText(
            context.getString(R.string.local_composer_reasoning_unsupported),
        ).assertIsDisplayed()
        compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG).assertTextContains(draft)
    }


    @Test
    fun workComposerSwitchesOnePrimaryButtonAndPreservesQueuedDraft() {
        val running = mutableStateOf(false)
        var stopped = 0
        val submissions = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(
                        loading = false,
                        configured = true,
                        sessionId = "single-work-action",
                        usageMode = LocalUsageMode.WORK,
                        running = running.value,
                    ),
                    activeModelProfile = null,
                    input = "下一条工作指令",
                    attachments = emptyList(),
                    onInputChange = {},
                    onRemoveAttachment = {},
                    onClearAttachments = {},
                    onOpenAttachmentPicker = {},
                    onSend = { text, _ ->
                        submissions += text
                        LocalSendResult.Empty
                    },
                    onStop = { stopped++ },
                    onPlanModeChange = {},
                )
            }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.chat_composer_send)).assertExists()
        compose.onNodeWithContentDescription(context.getString(R.string.chat_composer_stop)).assertDoesNotExist()

        compose.runOnIdle { running.value = true }
        compose.onNodeWithContentDescription(context.getString(R.string.chat_composer_send)).assertDoesNotExist()
        compose.onNodeWithContentDescription(context.getString(R.string.chat_composer_stop)).assertExists()
        compose.onNodeWithTag("local-composer-plan-toggle").assertIsNotEnabled()
        compose.onNodeWithContentDescription(
            context.getString(
                R.string.local_composer_reasoning_action,
                context.getString(R.string.local_composer_reasoning_default),
            ),
        ).assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.local_work_submit_queue)).performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.chat_composer_stop)).performClick()
        compose.runOnIdle {
            assertEquals(listOf("下一条工作指令"), submissions)
            assertEquals(1, stopped)
        }
    }

    @Test
    fun runningConversationCanQueueAnotherTurnWhileStopRemainsAvailable() {
        val sent = mutableListOf<String>()
        var stopped = 0
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(
                        loading = false, configured = true,
                        sessionId = "chat-queued-draft",
                        usageMode = LocalUsageMode.WORK, running = true,
                    ),
                    activeModelProfile = null,
                    input = "下一轮再说这个",
                    attachments = emptyList(),
                    onInputChange = {},
                    onRemoveAttachment = {},
                    onClearAttachments = {},
                    onOpenAttachmentPicker = {},
                    onSend = { text, _ ->
                        sent += text
                        LocalSendResult.Queued
                    },
                    onStop = { stopped++ },
                    onPlanModeChange = {},
                )
            }
        }
        compose.onNodeWithText(context.getString(R.string.local_work_submit_queue)).performClick()
        compose.runOnIdle {
            assertEquals(listOf("下一轮再说这个"), sent)
            assertEquals(0, stopped)
        }
        compose.onNodeWithContentDescription(
            context.getString(R.string.chat_composer_stop),
        ).performClick()
        compose.runOnIdle { assertEquals(1, stopped) }
    }

    @Test
    fun runningConversationCompactComposerOnlyShowsStop() {
        var stopped = 0
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(
                        loading = false,
                        configured = true,
                        sessionId = "single-chat-action",
                        usageMode = LocalUsageMode.WORK,
                        running = true,
                    ),
                    activeModelProfile = null,
                    input = "",
                    attachments = emptyList(),
                    onInputChange = {},
                    onRemoveAttachment = {},
                    onClearAttachments = {},
                    onOpenAttachmentPicker = {},
                    onSend = { _, _ -> LocalSendResult.Empty },
                    onStop = { stopped++ },
                    onPlanModeChange = {},
                )
            }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.chat_composer_send)).assertDoesNotExist()
        compose.onNodeWithContentDescription(context.getString(R.string.chat_composer_stop)).performClick()
        compose.runOnIdle { assertEquals(1, stopped) }
    }


    @Test
    fun composerRestoresSendAfterStopWithoutExtraAction() {
        val running = mutableStateOf(false)
        var sends = 0
        var stops = 0
        val send = context.getString(R.string.chat_composer_send)
        val stop = context.getString(R.string.chat_composer_stop)
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(
                        loading = false,
                        configured = true,
                        sessionId = "chat-action-full-cycle",
                        usageMode = LocalUsageMode.WORK,
                        running = running.value,
                    ),
                    activeModelProfile = null,
                    input = "保留草稿",
                    attachments = emptyList(),
                    onInputChange = {},
                    onRemoveAttachment = {},
                    onClearAttachments = {},
                    onOpenAttachmentPicker = {},
                    onSend = { _, _ -> sends++; LocalSendResult.Empty },
                    onStop = { stops++ },
                    onPlanModeChange = {},
                )
            }
        }

        compose.onAllNodesWithContentDescription(send).assertCountEquals(1)
        compose.onAllNodesWithContentDescription(stop).assertCountEquals(0)
        compose.runOnIdle { running.value = true }
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription(send).assertCountEquals(0)
        compose.onAllNodesWithContentDescription(stop).assertCountEquals(1)
        compose.onNodeWithContentDescription(stop).performClick()
        compose.runOnIdle {
            assertEquals(1, stops)
            assertEquals(0, sends)
            running.value = false
        }
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription(send).assertCountEquals(1)
        compose.onAllNodesWithContentDescription(stop).assertCountEquals(0)
        compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG).assertTextContains("保留草稿")
    }

    @Test
    fun modelAndReasoningAreVisibleBeforeSending() {
        var selected = 0
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(loading = false, configured = true,
                        sessionId = "model-label", usageMode = LocalUsageMode.WORK),
                    activeModelProfile = LocalModelProfile("model", "deepseek-v4-pro", "https://example.com",
                        displayName = "我的工作模型"),
                    input = "保留这份草稿", attachments = emptyList(), onInputChange = {},
                    onRemoveAttachment = {}, onClearAttachments = {}, onOpenAttachmentPicker = {},
                    onOpenModelPicker = { selected++ }, onSend = { _, _ -> error("unexpected send") },
                    onStop = {}, onPlanModeChange = {},
                )
            }
        }
        compose.onNodeWithText("我的工作模型").assertIsDisplayed()
        com.labteto.dshmobile.ui.audit.captureUiAudit(compose, "dsh-flow-composer")
        compose.onNodeWithTag("composer-model-selection").performClick()
        compose.onNodeWithText("保留这份草稿").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, selected) }
    }

    @Test fun shortConversationPageKeepsRevokeAndStopReachableWithQueueAndDoubleText() {
        val draft = mutableStateOf("这一条还在编辑")
        val frame = mutableStateOf(LocalConversationSurfaceState(
            loading = false, configured = true, sessionId = "A", usageMode = LocalUsageMode.WORK,
            running = true, queuedInputCount = 3, deviceApprovalLease = true,
        ))
        val stops = mutableListOf<String>()
        var revoked = 0
        var opened = 0
        compose.setContent {
            DshTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    val state = frame.value
                    ConversationPage(
                        modifier = Modifier.size(320.dp, 220.dp),
                        state = state,
                        onRevoke = {
                            revoked++
                            frame.value = frame.value.copy(deviceApprovalLease = false)
                        },
                        onOpenQueue = { opened++ },
                        header = {
                            WorkSurfaceHeader(
                                sessionTitle = "很长的会话名称需要换行显示",
                                statusText = "助手正在执行多步骤任务", sessionPinned = false,
                                onNewSession = {}, onTogglePin = {}, onRenameSession = {}, onDeleteSession = {},
                            )
                        },
                        transcript = { LazyColumn { items(60) { Text("第 $it 条消息") } } },
                        notices = { Text("上方的状态提示也可以滚动查看") },
                    ) {
                        LocalConversationComposer(
                            state = state, activeModelProfile = null, input = draft.value, attachments = emptyList(),
                            onInputChange = { draft.value = it }, onRemoveAttachment = {},
                            onClearAttachments = {}, onOpenAttachmentPicker = {},
                            onSend = { _, _ -> error("停止不能提交草稿") },
                            onStop = { stops += state.sessionId }, onPlanModeChange = {},
                        )
                    }
                }
            }
        }
        fun checkTarget(tag: String) {
            val bounds = compose.onNodeWithTag(tag).assertIsDisplayed().getBoundsInRoot()
            assertTrue("clipped tap target $tag: $bounds",
                bounds.bottom - bounds.top >= 47.5.dp && bounds.right - bounds.left >= 47.5.dp)
        }
        checkTarget("composer-stop")
        checkTarget("composer-model-selection")
        checkTarget("conversation-revoke")
        val compactModel = compose.onNodeWithTag("composer-model-selection").getBoundsInRoot()
        val compactStop = compose.onNodeWithTag("composer-stop").getBoundsInRoot()
        val draftBounds = compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG).getBoundsInRoot()
        assertTrue(compactModel.right <= draftBounds.left && draftBounds.right <= compactStop.left)
        compose.onNodeWithTag("conversation-queue").performScrollTo().performClick()
        compose.onNodeWithTag("conversation-approval-toggle").performClick()
        checkTarget("conversation-revoke")
        checkTarget("composer-stop")
        checkTarget("composer-model-selection")
        val revoke = compose.onNodeWithTag("conversation-revoke").getBoundsInRoot()
        val details = compose.onNodeWithTag("conversation-approval-scope").assertIsDisplayed().getBoundsInRoot()
        assertTrue("scope must follow the actions", details.top >= revoke.bottom)
        compose.onNodeWithTag("composer-stop").performClick()
        compose.onNodeWithText("同时取消 3 个待发项", substring = true).assertExists()
        val stale = compose.captureAttachedClick(compose.onNodeWithTag("composer-stop-confirm"))
        compose.runOnIdle { frame.value = frame.value.copy(sessionId = "B") }
        compose.onNodeWithTag("composer-stop-confirm").assertDoesNotExist()
        compose.runOnIdle { frame.value = frame.value.copy(sessionId = "A") }
        compose.onNodeWithTag("composer-stop-confirm").assertDoesNotExist()
        compose.runOnIdle { stale(); assertTrue(stops.isEmpty()) }
        compose.onNodeWithTag("composer-stop").performClick()
        compose.onNodeWithText(context.getString(R.string.common_cancel)).performScrollTo().performClick()
        compose.runOnIdle { assertTrue(stops.isEmpty()) }
        compose.onNodeWithTag("composer-stop").performClick()
        compose.onNodeWithTag("composer-stop-confirm").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf("A"), stops)
            assertEquals(1, opened)
            assertEquals("这一条还在编辑", draft.value)
        }
        compose.onNodeWithTag("conversation-revoke").performClick()
        compose.onNodeWithTag("conversation-revoke").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, revoked); frame.value = frame.value.copy(queuedInputCount = 0) }
        checkTarget("composer-stop")
        compose.onNodeWithTag("composer-stop").performClick()
        compose.runOnIdle { assertEquals(listOf("A", "A"), stops) }
    }

    @Test fun executionOptionsAreScopedToOneDraftAndNeverUpgradeOrdinarySend() {
        val draft = mutableStateOf("")
        val sent = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    Box(Modifier.width(320.dp)) {
                        LocalConversationComposer(
                            state = LocalConversationSurfaceState(loading = false, configured = true, sessionId = "team"),
                            activeModelProfile = null, input = draft.value, attachments = emptyList(),
                            onInputChange = { draft.value = it }, onRemoveAttachment = {},
                            onOpenAttachmentPicker = {}, onClearAttachments = {},
                            onSend = { text, _ -> sent += "send:$text"; LocalSendResult.Started },
                            onSendTask = { text, _ -> sent += "task:$text"; LocalSendResult.Started },
                            onSendTeam = { text, _ -> sent += "team:$text"; LocalSendResult.Started },
                            onStop = {}, onPlanModeChange = {},
                        )
                    }
                }
            }
        }
        val options = context.getString(R.string.local_execution_options)
        fun open() = compose.onNodeWithContentDescription(options).assertWidthIsAtLeast(48.dp).performClick()
        open()
        compose.onNodeWithTag("composer-execute-team").assertIsNotEnabled()
        compose.onNodeWithTag("composer-execute-task").assertIsNotEnabled()
        compose.runOnIdle { draft.value = "第一份" }
        compose.onNodeWithTag("composer-execute-team").assertDoesNotExist()
        open()
        compose.onNodeWithText(context.getString(R.string.local_execute_team_hint)).assertExists()
        val stale = compose.captureAttachedClick(compose.onNodeWithTag("composer-execute-team"))
        compose.runOnIdle { draft.value = "改写" }
        compose.onNodeWithTag("composer-execute-team").assertDoesNotExist()
        compose.runOnIdle { stale() }
        compose.runOnIdle { assertTrue(sent.isEmpty()); assertEquals("改写", draft.value) }
        open()
        compose.onNodeWithTag("composer-execute-team").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("", draft.value); draft.value = "下一份" }
        compose.onNodeWithTag("composer-send").performClick()
        compose.runOnIdle { assertEquals(listOf("team:改写", "send:下一份"), sent) }
    }

    @Test fun modelPickerReleasesTheEditorWithoutDiscardingItsText() {
        var opened = 0
        compose.setContent {
            DshTheme {
                LocalConversationComposer(
                    state = LocalConversationSurfaceState(loading = false, configured = true, sessionId = "model"),
                    activeModelProfile = null, input = "新模型也需要这段文字", attachments = emptyList(),
                    onInputChange = {}, onRemoveAttachment = {}, onOpenAttachmentPicker = {},
                    onOpenModelPicker = { opened++ }, onClearAttachments = {},
                    onSend = { _, _ -> error("不应发送") }, onStop = {}, onPlanModeChange = {},
                )
            }
        }
        compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG).performClick().assertIsFocused()
        compose.onNodeWithTag("composer-model-selection").performScrollTo().performClick()
        compose.onNodeWithTag(SY_COMPOSER_FIELD_TAG).assertIsNotFocused().assertTextContains("新模型也需要这段文字")
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test fun planSwitchAnnouncesCurrentStateRatherThanTheNextAction() {
        val enabled = mutableStateOf(false)
        compose.setContent {
            DshTheme {
                LocalComposerPlanAction(
                    selected = enabled.value, enabled = true, waitingForApproval = false,
                    onToggle = { enabled.value = !enabled.value },
                )
            }
        }
        val control = compose.onNodeWithTag("local-composer-plan-toggle")
        control.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已关闭")).performClick()
        control.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已启用"))
    }
}
