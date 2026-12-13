package com.labteto.dshmobile.local.presentation

import com.labteto.dshmobile.local.LocalHarnessState
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.chat.LocalChatState
import com.labteto.dshmobile.local.model.LocalHarnessStreamingState
import com.labteto.dshmobile.local.work.LocalWorkState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalHarnessUiStateTest {
    @Test
    fun streamingPreviewIsIndependentFromAggregateState() {
        val aggregate = LocalHarnessState()
        val preview = LocalHarnessStreamingState(assistant = "partial reply")

        assertEquals("", LocalHarnessStreamingState().assistant)
        assertEquals("partial reply", preview.assistant)
        assertEquals(aggregate, aggregate.copy())
    }

    @Test
    fun settingsProjectionIgnoresUnrelatedHotRuntimeChanges() {
        val base = LocalHarnessState()
        val hotPathUpdate = base.copy(
            kernel = base.kernel.copy(
                running = true,
                resources = base.kernel.resources.copy(
                    activeModelRequests = 1,
                    activeAgents = 1,
                ),
                contextChars = 42_000,
            ),
        )

        assertEquals(base.toSettingsUiState(), hotPathUpdate.toSettingsUiState())
    }

    @Test
    fun taskProjectionIgnoresUnrelatedHotRuntimeChanges() {
        val base = LocalHarnessState()
        val hotPathUpdate = base.copy(
            kernel = base.kernel.copy(
                running = true,
                resources = base.kernel.resources.copy(
                    activeModelRequests = 1,
                    activeTerminals = 1,
                    resourcePressure = "medium",
                ),
            ),
        )

    }

    @Test
    fun shellPreservesParentChatIdentityForWorkSourceNavigation() {
        val root = LocalHarnessState(
            sessionId = "work-child", usageMode = LocalUsageMode.WORK,
            parentSessionId = "chat-origin",
        )
        val shell = root.toShellUiState()
        assertEquals("chat-origin", shell.parentSessionId)
        assertEquals("work-child", shell.sessionId)
        assertEquals(null, root.copy(parentSessionId = null).toShellUiState().parentSessionId)
        assertNotEquals(shell, root.copy(parentSessionId = "different-origin").toShellUiState())
    }

    @Test
    fun shellProjectionIgnoresStreamingAndResourceChurn() {
        val base = LocalHarnessState()
        val hotPathUpdate = base.copy(
            kernel = base.kernel.copy(
                resources = base.kernel.resources.copy(
                    activeModelRequests = 1,
                    activeAgents = 1,
                    activeTerminals = 1,
                    resourcePressure = "high",
                ),
                contextChars = 42_000,
                queuedInputCount = 3,
            ),
        )

        assertEquals(base.toShellUiState(), hotPathUpdate.toShellUiState())
    }

    @Test
    fun workProjectionIgnoresChatChurn() {
        val base = LocalHarnessState()
        val unrelatedUpdate = base.copy(
            chat = base.chat.copy(
                chatPersona = base.chat.chatPersona.copy(name = "另一人物"),
                galleryId = "gallery-2",
            ),
            modelState = base.modelState.copy(model = "another-model"),
        )

        assertEquals(base.toWorkUiState(), unrelatedUpdate.toWorkUiState())
    }

    @Test
    fun workProjectionChangesForOwnedRunState() {
        val base = LocalHarnessState()

        assertNotEquals(
            base.toWorkUiState(),
            base.copy(kernel = base.kernel.copy(running = true, contextChars = 12_000, queuedInputCount = 2)).toWorkUiState(),
        )
    }

    @Test
    fun workProjectionReadsWorkDomainState() {
        val aggregate = LocalHarnessState(
            work = LocalWorkState(
                plan = listOf("第一步"),
                todos = listOf(com.labteto.dshmobile.local.work.LocalTodoItem("继续", "in_progress")),
                goal = com.labteto.dshmobile.local.work.LocalGoal("完成迁移"),
                planMode = true,
            ),
        )

        val work = aggregate.toWorkUiState()
        val surface = aggregate.toWorkSurfaceUiState()

        assertEquals(listOf("第一步"), work.plan)
        assertEquals("完成迁移", work.goal?.description)
        assertEquals(1, work.todos.size)
        assertTrue(surface.planMode)
    }

    @Test
    fun conversationQueueCountIsNotCarriedOverToAFreshSession() {
        val base = LocalHarnessState(usageMode = LocalUsageMode.WORK)
        val queued = base.copy(kernel = base.kernel.copy(running = true, queuedInputCount = 2))
        assertEquals(0, base.toWorkSurfaceUiState().queuedInputCount)
        assertEquals(2, queued.toWorkSurfaceUiState().queuedInputCount)
    }

    @Test
    fun configuredCreativeAccountsReachMessageMediaEntry() {
        val miniMax = com.labteto.dshmobile.local.model.LocalModelProfile(
            id = "minimax-account",
            model = "MiniMax-M2.7",
            baseUrl = "https://api.minimaxi.com/v1",
        )
        val openAi = com.labteto.dshmobile.local.model.LocalModelProfile(
            id = "openai-account",
            model = "gpt-6",
            baseUrl = "https://api.openai.com/v1",
        )
        val state = LocalHarnessState(
            usageMode = LocalUsageMode.CHAT,
            modelState = com.labteto.dshmobile.local.model.LocalModelState(
                configured = true,
                model = miniMax.model,
                baseUrl = miniMax.baseUrl,
                modelSelection = com.labteto.dshmobile.local.model.LocalModelSelectionState(
                    listOf(miniMax, openAi), miniMax.id,
                ),
            ),
        )
        val work = state.toWorkSurfaceUiState()

        assertEquals(state.modelProfiles, work.modelProfiles)
        assertEquals(state.modelState.model, work.model)
        assertEquals(state.modelState.baseUrl, work.baseUrl)
        val offers = com.labteto.dshmobile.local.model.LocalMediaCatalog.offers(work.modelProfiles)
        assertTrue(offers.any {
            it.profile.id == miniMax.id &&
                it.kind == com.labteto.dshmobile.local.model.LocalMediaKind.IMAGE
        })
        assertTrue(offers.any {
            it.profile.id == miniMax.id &&
                it.kind == com.labteto.dshmobile.local.model.LocalMediaKind.VIDEO
        })
        assertTrue(offers.any {
            it.profile.id == openAi.id &&
                it.kind == com.labteto.dshmobile.local.model.LocalMediaKind.SPEECH
        })
    }

    @Test
    fun messageMediaEntryTracksModelConfigurationChanges() {
        val profile = com.labteto.dshmobile.local.model.LocalModelProfile(
            id = "minimax-account",
            model = "MiniMax-M2.7",
            baseUrl = "https://api.minimaxi.com/v1",
        )
        val before = LocalHarnessState(usageMode = LocalUsageMode.CHAT)
        val after = before.copy(modelState = before.modelState.copy(
            model = profile.model,
            baseUrl = profile.baseUrl,
            modelSelection = com.labteto.dshmobile.local.model.LocalModelSelectionState(
                listOf(profile), profile.id,
            ),
        ))
        assertTrue(before.toWorkSurfaceUiState().modelProfiles.isEmpty())
        assertNotEquals(before.toWorkSurfaceUiState(), after.toWorkSurfaceUiState())
        assertEquals(listOf(profile), after.toWorkSurfaceUiState().modelProfiles)
    }

    @Test
    fun workSurfaceProjectionIgnoresChatOnlyChurn() {
        val base = LocalHarnessState(usageMode = LocalUsageMode.WORK)
        val chatOnlyUpdate = base.copy(
            chat = base.chat.copy(
                chatPersona = base.chat.chatPersona.copy(name = "另一人物"),
                galleryId = "gallery-2",
            ),
        )
        assertEquals(base.toWorkSurfaceUiState(), chatOnlyUpdate.toWorkSurfaceUiState())
    }

    @Test
    fun conversationSurfaceProjectionsStillTrackSharedHotFields() {
        val base = LocalHarnessState()
        assertNotEquals(base.toWorkSurfaceUiState(), base.copy(kernel = base.kernel.copy(running = true)).toWorkSurfaceUiState())
    }

    @Test
    fun projectionsStillChangeForOwnedFields() {
        val base = LocalHarnessState()

        assertNotEquals(
            base.toSettingsUiState(),
            base.copy(modelState = base.modelState.copy(model = "another-model")).toSettingsUiState(),
        )
        assertNotEquals(
            base.toShellUiState(),
            base.copy(sessionId = "next-session").toShellUiState(),
        )
    }
    @Test
    fun sameRouteAccountSwitchUpdatesSettingsWithoutWakingUnrelatedShellState() {
        val first = com.labteto.dshmobile.local.model.LocalModelProfile("account-a", "same-model", "https://example.com")
        val second = first.copy(id = "account-b")
        val before = LocalHarnessState(modelState = com.labteto.dshmobile.local.model.LocalModelState(model = first.model, baseUrl = first.baseUrl,
            modelSelection = com.labteto.dshmobile.local.model.LocalModelSelectionState(listOf(first, second), first.id)))
        val after = before.copy(modelState = before.modelState.copy(modelSelection = before.modelState.modelSelection.copy(activeProfileId = second.id)))
        assertNotEquals(before.toSettingsUiState(), after.toSettingsUiState())
        assertEquals(before.toShellUiState(), after.toShellUiState())
        assertEquals(second.id, after.toSettingsUiState().modelSelection.activeProfileId)
        assertEquals(before.modelProfiles, after.modelProfiles)
    }

}
