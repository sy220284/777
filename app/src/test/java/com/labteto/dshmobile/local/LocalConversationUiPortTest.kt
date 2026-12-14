package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.local.interaction.LocalApproval
import com.labteto.dshmobile.ui.screens.local.nativeApprovalButtons
import com.labteto.dshmobile.ui.screens.local.submitNativeApproval
import com.labteto.dshmobile.ui.screens.local.submitNativeQuestion
import com.labteto.dshmobile.local.interaction.LocalInteractionCoordinator
import com.labteto.dshmobile.local.interaction.LocalInteractionStatePort
import com.labteto.dshmobile.local.interaction.LocalQuestion
import com.labteto.dshmobile.local.model.LocalModelState
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.LocalModelSelectionState
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.send.LocalSendResult
import com.labteto.dshmobile.local.session.LocalUserMessageEditResult
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.local.work.LocalWorkApprovalUiPort
import com.labteto.dshmobile.local.work.LocalWorkExecutionPort
import com.labteto.dshmobile.local.work.LocalWorkExecutionRequest
import com.labteto.dshmobile.local.work.LocalWorkExecutionResult
import com.labteto.dshmobile.uicontract.UiCommandReceipt
import com.labteto.dshmobile.uicontract.UiCommandRejection
import com.labteto.dshmobile.uicontract.UiSceneStatus
import com.labteto.dshmobile.uicontract.WorkConversationUiCommand
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

/** Boundary/admission tests. External model/tool execution and device interaction remain S2 evidence. */
class LocalConversationUiPortTest {
    @Test fun editResultMappingRetainsEveryOwnerOutcomeWithoutCollapsingFailures() {
        val mapped = LocalUserMessageEditResult.entries.map { it.toUiEditOutcome() }
        org.junit.Assert.assertEquals(LocalUserMessageEditResult.entries.size, mapped.distinct().size)
        org.junit.Assert.assertEquals(
            com.labteto.dshmobile.uicontract.UiMessageEditOutcome.entries.toSet(), mapped.toSet())
        org.junit.Assert.assertEquals(
            com.labteto.dshmobile.uicontract.UiMessageEditOutcome.COMMITTED_NOT_STARTED,
            LocalUserMessageEditResult.COMMITTED_NOT_STARTED.toUiEditOutcome())
        org.junit.Assert.assertEquals(
            com.labteto.dshmobile.uicontract.UiMessageEditOutcome.FAILED,
            LocalUserMessageEditResult.FAILED.toUiEditOutcome())
    }


    private class WorkOwner : LocalWorkExecutionPort {
        val sent = mutableListOf<String>()
        override fun send(text: String, attachments: List<LocalImportedAttachment>): LocalSendResult {
            sent += text
            return LocalSendResult.Queued
        }
        val tasks = mutableListOf<String>()
        override fun sendTask(text: String, attachments: List<LocalImportedAttachment>): LocalSendResult {
            tasks += text
            return LocalSendResult.Started
        }
        override fun editAndResendUserMessage(messageId: String, replacement: String): LocalUserMessageEditResult =
            error("A queue edit must never enter the history owner")
        override fun editQueuedUserInput(messageId: String, expectedRevision: String, replacement: String): LocalUserMessageEditResult {
            val pos = queued.indexOfFirst { it.id == messageId && it.editRevision == expectedRevision }
            if (pos < 0) return LocalUserMessageEditResult.MESSAGE_MISSING
            queued[pos] = queued[pos].copy(text = replacement, editRevision = "next")
            return LocalUserMessageEditResult.SENT
        }
        val queued = mutableListOf<com.labteto.dshmobile.local.agent.LocalQueuedUserPreview>()
        val removedIds = mutableListOf<String>()
        var latestOrder: List<String>? = null
        override fun queuedUserInputs() = queued.toList()
        override fun removeQueuedUserInput(messageId: String): Boolean {
            removedIds += messageId
            return queued.removeAll { it.id == messageId }
        }
        override fun reorderQueuedUserInputs(orderedIds: List<String>): Boolean {
            latestOrder = orderedIds
            if (orderedIds.toSet() != queued.map { it.id }.toSet() ||
                orderedIds.size != queued.size) return false
            val previous = queued.associateBy { it.id }
            queued.clear()
            queued += orderedIds.map(previous::getValue)
            return true
        }
        override fun regenerateReply(messageId: String) = false
        override suspend fun prepareSession(text: String, preferredSessionId: String?, recoverInterrupted: Boolean): String = error("unused")
        override suspend fun execute(request: LocalWorkExecutionRequest): LocalWorkExecutionResult = error("unused")
        override fun cancel(sessionId: String) = false
        override suspend fun cancelAndJoin(sessionId: String) = false
    }
    private class MutableProjectionFixture(private val store: LocalRuntimeStateStore) {
        var value: LocalHarnessState
            get() = store.state.value
            set(next) { store.projection.update { next } }
    }

    private class Fixture(mode: LocalUsageMode) {
        val store = LocalRuntimeStateStore()
        val work = WorkOwner()
        // Tests mutate the Runtime projection through its owner instead of exposing a
        // writable aggregate StateFlow from bootstrap to production Feature code.
        val state = MutableProjectionFixture(store)
        init {
            store.initialize(LocalHarnessState(sessionId = "a", usageMode = mode,
                loading = false, modelState = LocalModelState(configured = true)))
        }
        val port = LocalConversationUiPortComposition(store, work, object : LocalWorkApprovalUiPort {
            override fun pendingQuestion(): LocalQuestion? = null
            override fun answerQuestion(pendingId: String, answer: String?) = false
            override fun pendingApproval(): LocalApproval? = null
            override fun answerApproval(pendingId: String, approved: Boolean) = false
        })
    }

    @Test fun progressiveTextIsVisibleOnlyToCurrentRunningSessionAndMode() {
        val f = Fixture(LocalUsageMode.WORK)
        f.state.value = f.state.value.copy(kernel = f.state.value.kernel.copy(running = true))
        val owner = f.store.streamingPreviewStore.newOwner("a", "reply-1", LocalUsageMode.CHAT)
        f.store.streamingPreviewStore.begin(owner)
        f.store.streamingPreviewStore.publishAssistant(owner, "正在整理第一部分")
        assertNull(f.port.work.snapshot().livePreview)
        val work = f.store.streamingPreviewStore.newOwner("a", "work-2", LocalUsageMode.WORK)
        f.store.streamingPreviewStore.begin(work)
        f.store.streamingPreviewStore.publishAssistant(work, "工具返回阶段结论")
        assertEquals("工具返回阶段结论", f.port.work.snapshot().livePreview?.text)
        f.state.value = f.state.value.copy(kernel = f.state.value.kernel.copy(running = false))
        assertNull(f.port.work.snapshot().livePreview)
    }

    @Test fun bootstrapSnapshotDoesNotQueryAnUninitializedWorkOwner() {
        val port = LocalConversationUiPortComposition(LocalRuntimeStateStore(), WorkOwner(),
            object : LocalWorkApprovalUiPort {
                override fun pendingQuestion(): LocalQuestion? = null
                override fun answerQuestion(pendingId: String, answer: String?) = false
                override fun pendingApproval(): LocalApproval? = error("Work owner cannot resolve a session before bootstrap")
                override fun answerApproval(pendingId: String, approved: Boolean): Boolean = error("No command during bootstrap")
            })
        val snapshot = port.work.snapshot()
        assertEquals(UiSceneStatus.LOADING, snapshot.status)
        assertNull(snapshot.identity)
        assertNull(snapshot.approval)
        assertFalse(snapshot.send.available)
    }

    @Test fun evenCommandLookingTextDoesNotAuthorizeToolsOrChangeTheNextMessage() {
        val f = Fixture(LocalUsageMode.WORK)
        val identity = requireNotNull(f.port.work.snapshot().identity)
        fun send(text: String, task: Boolean = false) = f.port.work.submit(
            WorkConversationUiCommand.SendMessage(identity, text, emptyList(), explicitTask = task))
        assertEquals(UiCommandReceipt.Queued, send("/steer read this"))
        assertEquals(UiCommandReceipt.Accepted, send("inspect file", task = true))
        assertEquals(UiCommandReceipt.Queued, send("thanks"))
        assertEquals(listOf("/steer read this", "thanks"), f.work.sent)
        assertEquals(listOf("inspect file"), f.work.tasks)
    }

    @Test fun archivedRecordsExposeNoLiveAuthorityOrQueue() {
        val f = Fixture(LocalUsageMode.WORK)
        val captured = requireNotNull(f.port.identitySnapshot())
        f.state.value = f.state.value.copy(usageMode = LocalUsageMode.CHAT, error = "legacy")
        assertNull(f.port.work.snapshot().identity)
        assertNull(f.port.work.snapshot().error)
        assertNull(f.port.queuedUsers.snapshot().identity)
        assertFalse(f.port.work.snapshot().send.available)
        listOf(
            WorkConversationUiCommand.SendMessage(captured, "draft", emptyList(), true),
            WorkConversationUiCommand.SendText(captured, "draft"),
            WorkConversationUiCommand.SendWithTeam(captured, "draft", emptyList()),
            WorkConversationUiCommand.Stop(captured),
        ).forEach { command ->
            assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.STALE_IDENTITY), f.port.work.submit(command))
        }
        assertTrue(f.work.sent.isEmpty())
        assertTrue(f.work.tasks.isEmpty())
    }
    @Test fun queueActionsRequireExactSessionIdentityAndDispatchToCurrentFeature() {
        val fixture = Fixture(LocalUsageMode.WORK)
        fixture.work.queued += com.labteto.dshmobile.local.agent.LocalQueuedUserPreview("message-1", "准备执行的消息", "v1")
        fixture.work.queued += com.labteto.dshmobile.local.agent.LocalQueuedUserPreview("message-2", "下一个消息", "v2")
        val snapshot = fixture.port.queuedUsers.snapshot()
        val identity = requireNotNull(snapshot.identity)
        val edit = com.labteto.dshmobile.uicontract.UiQueuedUserCommand.Edit(
            identity, "message-1", snapshot.inputs.first().editRevision, "更新排队指令",
        )
        assertEquals(listOf("message-1", "message-2"), fixture.port.queuedUsers.snapshot().inputs.map { it.id })
        assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.STALE_IDENTITY),
            fixture.port.queuedUsers.remove(identity.copy(activationId = "expired"), "message-1"))
        assertTrue(fixture.work.removedIds.isEmpty())

        assertEquals(UiCommandReceipt.Accepted,
            fixture.port.queuedUsers.reorder(identity, listOf("message-2", "message-1")))
        assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.STALE_IDENTITY),
            fixture.port.queuedUsers.edit(edit.copy(identity = identity.copy(activationId = "expired"))))
        assertEquals(UiCommandReceipt.Accepted,
            fixture.port.queuedUsers.edit(edit))
        assertEquals(UiCommandReceipt.NotAdmitted, fixture.port.queuedUsers.edit(edit.copy(text = "过期改写")))
        assertEquals("更新排队指令",
            fixture.port.queuedUsers.snapshot().inputs.first { it.id == "message-1" }.preview)
        assertEquals(listOf("message-2", "message-1"), fixture.work.latestOrder)
        assertEquals(UiCommandReceipt.Accepted,
            fixture.port.queuedUsers.remove(identity, "message-1"))
        assertEquals(listOf("message-2"), fixture.port.queuedUsers.snapshot().inputs.map { it.id })

        assertEquals(UiCommandReceipt.NotAdmitted,
            fixture.port.queuedUsers.edit(edit.copy(expectedRevision = "next", text = "already consumed")))
        assertEquals(listOf("message-1"), fixture.work.removedIds)
        assertTrue(fixture.work.sent.isEmpty())
        assertTrue(fixture.work.tasks.isEmpty())
    }

    @Test fun queueRequestsCannotMutateDuringSessionTransition() {
        val fixture = Fixture(LocalUsageMode.WORK)
        fixture.work.queued += com.labteto.dshmobile.local.agent.LocalQueuedUserPreview("pending", "queued", "pending-1")
        val identity = requireNotNull(fixture.port.queuedUsers.snapshot().identity)
        assertTrue(fixture.store.beginSessionTransition())
        try {
            assertNull(fixture.port.queuedUsers.snapshot().identity)
            assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.SESSION_TRANSITION),
                fixture.port.queuedUsers.remove(identity, "pending"))
            assertTrue(fixture.work.removedIds.isEmpty())
        } finally {
            fixture.store.endSessionTransition()
        }
        assertEquals(listOf("pending"), fixture.port.queuedUsers.snapshot().inputs.map { it.id })
    }

    @Test fun staleTimelineAndStopCommandsCannotReachAnOwner() {
        val work = Fixture(LocalUsageMode.WORK)
        val staleWork = requireNotNull(work.port.work.snapshot().identity).copy(activationId = "obsolete")
        listOf<WorkConversationUiCommand>(WorkConversationUiCommand.EditUserMessage(staleWork, "m", "changed"),
            WorkConversationUiCommand.RegenerateReply(staleWork, "m"), WorkConversationUiCommand.Stop(staleWork))
            .forEach { command -> assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.STALE_IDENTITY), work.port.work.submit(command)) }
    }

    @Test fun renderedFrameCannotBeRetargetedAfterNavigationOrAProfileChange() {
        val f = Fixture(LocalUsageMode.WORK)
        val frame = f.state.value
        val binding = requireNotNull(f.port.identityForFrame(frame))
        f.state.value = frame.copy(projectId = "new-project")
        assertNull(f.port.identityForFrame(frame))
        assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.STALE_IDENTITY),
            f.port.work.submit(WorkConversationUiCommand.Stop(binding)))
        val sent = f.port.work.submit(WorkConversationUiCommand.SendMessage(binding, "held draft", emptyList()))
        assertFalse(sent.toComposerSendResult().accepted)
        assertTrue(f.work.sent.isEmpty())
        val full = UiCommandReceipt.Rejected(UiCommandRejection.QUEUE_FULL, 3).toComposerSendResult()
        assertEquals(3, full.rejectLimit)
        assertFalse(full.accepted)
        assertEquals(LocalSendResult.Queued, UiCommandReceipt.Queued.toComposerSendResult())
        assertEquals(LocalSendResult.Started, UiCommandReceipt.Accepted.toComposerSendResult())
    }

    @Test fun staleActivationAndArchiveCannotInvokeOwner() {
        val f = Fixture(LocalUsageMode.WORK)
        val old = requireNotNull(f.port.identitySnapshot())
        f.store.foregroundRunHandle.rebindSession("b")
        f.store.foregroundRunHandle.rebindSession("a")
        assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.STALE_IDENTITY),
            f.port.work.submit(WorkConversationUiCommand.SendText(old, "stale")))
        val current = requireNotNull(f.port.work.snapshot().identity)
        assertTrue(f.store.beginSessionTransition())
        assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.SESSION_TRANSITION),
            f.port.work.submit(WorkConversationUiCommand.SendText(current, "transition")))
        assertEquals("a", f.store.sendFeedbackState.value.sessionId)
        assertEquals(com.labteto.dshmobile.local.send.LocalSendRejectReason.SESSION_TRANSITION,
            f.store.sendFeedbackState.value.rejectReason)
        f.store.endSessionTransition()
        f.state.value = f.state.value.copy(usageMode = LocalUsageMode.CHAT)
        assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.STALE_IDENTITY),
            f.port.work.submit(WorkConversationUiCommand.SendText(current, "wrong mode")))
        assertTrue(f.work.sent.isEmpty())
    }

    @Test fun profileAndProjectChangesInvalidateCapturedIntent() {
        val f = Fixture(LocalUsageMode.WORK)
        val old = requireNotNull(f.port.work.snapshot().identity)
        f.state.value = f.state.value.copy(projectId = "other-project")
        assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.STALE_IDENTITY),
            f.port.work.submit(WorkConversationUiCommand.SendText(old, "project")))
        f.state.value = f.state.value.copy(projectId = null,
            modelState = f.state.value.modelState.copy(modelSelection = LocalModelSelectionState(
                listOf(LocalModelProfile(id = "other-account", model = "model", baseUrl = "https://example.org/v1")), "other-account")))
        assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.STALE_IDENTITY),
            f.port.work.submit(WorkConversationUiCommand.SendText(old, "account")))
        assertTrue(f.work.sent.isEmpty())
    }

    @Test fun nativeQuestionUsesTheRenderedWaiterForSubmitAndCancellation() = runTest {
        val f = Fixture(LocalUsageMode.WORK)
        val interaction = f.store.foregroundInteractions
        val port = LocalConversationUiPortComposition(f.store, f.work, object : LocalWorkApprovalUiPort {
            override fun pendingQuestion() = interaction.pendingQuestionForUi()
            override fun answerQuestion(pendingId: String, answer: String?) =
                interaction.answerQuestionFromUi(pendingId, answer)
            override fun pendingApproval() = null
            override fun answerApproval(pendingId: String, approved: Boolean) = error("not an approval")
        })
        fun render(): (String?) -> UiCommandReceipt {
            val frame = f.store.state.value
            val identity = port.identityForFrame(frame)
            return { answer -> submitNativeQuestion(identity, frame.work.pendingQuestion, answer, port.work::submit) }
        }
        val question = LocalQuestion("shared-call", "继续吗？")
        val expired = UiCommandReceipt.Rejected(UiCommandRejection.QUESTION_EXPIRED)
        try {
            val first = async { interaction.awaitQuestion(question) }
            runCurrent()
            val origin = render()
            assertEquals(expired, submitNativeQuestion(port.work.snapshot().identity, question, "旧答复") {
                error("a model call id is not a request id")
            })
            assertEquals(UiCommandReceipt.Accepted, origin("第一问"))
            assertEquals("第一问", first.await())
            val second = async { interaction.awaitQuestion(question.copy(question = "下一问")) }
            runCurrent()
            val late = render()
            assertEquals(expired, origin(null))
            assertEquals(expired, origin("第一问"))
            assertFalse(second.isCompleted)
            f.store.activateSession("b")
            f.store.activateSession("a")
            assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.STALE_IDENTITY), late(null))
            assertFalse(second.isCompleted)
            assertEquals(UiCommandReceipt.Accepted, render()(null))
            assertEquals(com.labteto.dshmobile.local.interaction.LOCAL_QUESTION_CANCELLED_RESPONSE, second.await())
        } finally {
            interaction.cancelAll()
        }
    }

    @Test fun nativeApprovalCallbacksUseRenderedIdentityAndOnlyTheIssuedRequest() = runTest {
        val f = Fixture(LocalUsageMode.WORK)
        val interaction = f.store.foregroundInteractions
        val port = LocalConversationUiPortComposition(f.store, f.work, object : LocalWorkApprovalUiPort {
            override fun pendingQuestion() = null
            override fun answerQuestion(pendingId: String, answer: String?) = false
            override fun pendingApproval() = interaction.pendingApprovalForUi()
            override fun answerApproval(pendingId: String, approved: Boolean) =
                interaction.answerApprovalFromUi(pendingId, approved)
        })
        val pending = LocalApproval("shared-call", "write_file", "write", "{}", "write")
        var receipt: UiCommandReceipt? = null
        var policyRequest: String? = null
        var leaseRequest: String? = null
        fun render() = f.store.state.value.let { frame ->
            val binding = port.identityForFrame(frame)
            nativeApprovalButtons(requireNotNull(frame.work.pendingApproval),
                onApprove = { receipt = submitNativeApproval(binding, it, true, port.work::submit) },
                onDeny = { receipt = submitNativeApproval(binding, it, false, port.work::submit) },
                onAutoApprovePending = { policyRequest = it },
                onApproveDeviceTurn = { leaseRequest = it },
            )
        }
        try {
            val first = async { interaction.awaitApproval(pending) }
            runCurrent()
            val original = render()
            original.onAutoApprove()
            original.onApproveDeviceTurn()
            val ownerId = requireNotNull(interaction.pendingApprovalForUi()?.requestId)
            original.onApprove()
            assertEquals(UiCommandReceipt.Accepted, receipt)
            assertEquals(ownerId, policyRequest)
            assertEquals(ownerId, leaseRequest)
            assertTrue(first.await())
            val second = async { interaction.awaitApproval(pending) }
            runCurrent()
            original.onDeny()
            assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.APPROVAL_EXPIRED), receipt)
            val late = render()
            f.store.activateSession("b")
            f.store.activateSession("a")
            late.onApprove()
            assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.STALE_IDENTITY), receipt)
            assertNotNull(interaction.pendingApprovalForUi())
            render().onDeny()
            assertEquals(UiCommandReceipt.Accepted, receipt)
            assertFalse(second.await())
            assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.APPROVAL_EXPIRED),
                submitNativeApproval(port.work.snapshot().identity, "", true) { error("must not dispatch") })
            assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.APPROVAL_EXPIRED),
                submitNativeApproval(null, "id", false) { error("must not dispatch") })
        } finally {
            interaction.cancelAll()
        }
    }

    @Test fun onlyRealPendingApprovalWaiterCanBeResolvedAndDuplicateIsRejected() = runTest {
        val f = Fixture(LocalUsageMode.WORK)
        val interaction = LocalInteractionCoordinator(object : LocalInteractionStatePort {
            override fun pendingQuestion() = f.state.value.work.pendingQuestion
            override fun pendingApproval() = f.state.value.work.pendingApproval
            override fun setPendingApproval(approval: LocalApproval?) {
                f.state.value = f.state.value.copy(work = f.state.value.work.copy(pendingApproval = approval))
            }
            override fun clearPendingApproval(requestId: String) {
                if (pendingApproval()?.requestId == requestId) setPendingApproval(null)
            }
            override fun setPendingQuestion(question: LocalQuestion?) = Unit
            override fun clearPendingQuestion(requestId: String) = Unit
            override fun clearPendingInteractions() { setPendingApproval(null) }
            override fun deviceApprovalLeaseEnabled() = false
            override fun setDeviceApprovalLease(enabled: Boolean) = Unit
        })
        val port = LocalConversationUiPortComposition(f.store, f.work,
            object : LocalWorkApprovalUiPort {
                override fun pendingQuestion() = interaction.pendingQuestionForUi()
                override fun answerQuestion(pendingId: String, answer: String?) = interaction.answerQuestionFromUi(pendingId, answer)
                override fun pendingApproval() = interaction.pendingApprovalForUi()
                override fun answerApproval(pendingId: String, approved: Boolean) = interaction.answerApprovalFromUi(pendingId, approved)
            })
        val waiter = async { interaction.awaitApproval(LocalApproval("pending", "write_file", "write", "{}", "write")) }
        runCurrent()
        val identity = requireNotNull(port.work.snapshot().identity)
        val pendingId = requireNotNull(port.work.snapshot().approval).pendingId
        assertEquals(port.work.snapshot().approval, port.documentFactsSnapshot().approval)
        assertEquals(com.labteto.dshmobile.uicontract.UiExecutionPhase.WAITING_FOR_USER,
            port.documentFactsSnapshot().phase)
        assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.APPROVAL_EXPIRED),
            port.work.submit(WorkConversationUiCommand.AnswerApproval(identity, "invented", true)))
        assertFalse(waiter.isCompleted)
        assertEquals(UiCommandReceipt.Accepted,
            port.work.submit(WorkConversationUiCommand.AnswerApproval(identity, pendingId, true)))
        assertTrue(waiter.await())
        assertNull(port.documentFactsSnapshot().approval)
        assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.APPROVAL_EXPIRED),
            port.work.submit(WorkConversationUiCommand.AnswerApproval(identity, pendingId, true)))
        val replacement = async { interaction.awaitApproval(LocalApproval("pending", "write_file", "write", "{}", "write")) }
        runCurrent()
        assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.APPROVAL_EXPIRED),
            port.work.submit(WorkConversationUiCommand.AnswerApproval(identity, pendingId, true)))
        assertFalse(replacement.isCompleted)
        val replacementId = requireNotNull(port.work.snapshot().approval).pendingId
        assertEquals(UiCommandReceipt.Accepted,
            port.work.submit(WorkConversationUiCommand.AnswerApproval(identity, replacementId, false)))
        assertFalse(replacement.await())
        assertTrue(f.work.sent.isEmpty())
    }
    @Test fun documentFactsMatchFullSnapshotWithoutReadingTranscript() {
        val f = Fixture(LocalUsageMode.WORK)
        val msgs = (0 until 1_000).map { idx ->
            LocalHarnessMessage("m$idx", if (idx % 2 == 0) "user" else "assistant",
                "content $idx", createdAt = idx.toLong())
        }
        f.state.value = f.state.value.copy(messages = msgs,
            kernel = f.state.value.kernel.copy(running = true, queuedInputCount = 2))
        val work = f.port.work.snapshot()
        val workFacts = f.port.documentFactsSnapshot()
        assertTrue(workFacts.workMode)
        assertEquals(work.identity, workFacts.identity)
        assertEquals(work.status, workFacts.status)
        assertEquals(work.phase, workFacts.phase)
        assertEquals(work.queuedInputCount, workFacts.queuedInputCount)
        assertEquals(work.approval, workFacts.approval)
        assertEquals(work.error, workFacts.error)
    }

    @Test fun projectedRowsOnlyReuseAnUnmodifiedListInTheSameSession() {
        val projection = LocalConversationMessageProjectionCache()
        val message = LocalHarnessMessage("u", "user", "first", createdAt = 1)
        val state = LocalHarnessState(sessionId = "A", messages = listOf(message))
        val first = projection.project(state)
        assertSame(first, projection.project(state.copy(error = "unrelated")))
        val edited = projection.project(state.copy(messages = listOf(message.copy(content = "edited"))))
        assertNotSame(first, edited)
        assertEquals("edited", edited.single().text)
        assertNotSame(edited, projection.project(state.copy(sessionId = "B")))
        assertNotSame(first, projection.project(state))
    }
}
