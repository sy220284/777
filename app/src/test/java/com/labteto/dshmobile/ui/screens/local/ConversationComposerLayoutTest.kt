package com.labteto.dshmobile.ui.screens.local

import org.junit.Assert.*
import org.junit.Test
import com.labteto.dshmobile.uicontract.UiCommandRejection
import com.labteto.dshmobile.uicontract.UiCommandReceipt

class ConversationComposerLayoutTest {
    @Test fun roomyScreenKeepsSixVisibleEditorLines() {
        assertEquals(6, localComposerMaxLines(800f, 24f))
    }
    @Test fun tallKeyboardAndLargeTextLeaveSpaceForConversation() {
        assertEquals(2, localComposerMaxLines(180f, 36f))
        assertEquals(1, localComposerMaxLines(100f, 52f))
    }
    @Test fun restoringWindowRestoresEditorGrowth() {
        assertTrue(localComposerMaxLines(600f, 28f) > localComposerMaxLines(160f, 28f))
    }

    @Test fun shortPageReservesTheStopLensAndRevokeBeforeAnyScrollableContent() {
        for (height in listOf(130f, 151f, 180f, 220f, 374f, 800f)) {
            for (expanded in listOf(true, false)) {
                val budget = conversationPageBudget(height, hasGrant = true, expanded = expanded)
                assertTrue(budget.composer >= 82f)
                assertTrue(budget.grant >= 48f)
                assertTrue(budget.composer + budget.grant <= height)
                if (height >= 180f) assertTrue(height - budget.composer - budget.grant >= 48f)
                if (height >= 220f && expanded) assertTrue(budget.grant > 48f)
            }
        }
        assertEquals(0f, conversationPageBudget(220f, false, true).grant, 0f)
    }

    @Test fun aRetiredVisitCannotRunEvenAfterReturningToTheSameSession() {
        val old = ConversationActionOwner()
        val fresh = ConversationActionOwner()
        var actions = 0
        old.retire()
        old.ifCurrent { actions++ }
        assertEquals(0, actions)
        fresh.ifCurrent { actions++ }
        assertEquals(1, actions)
    }

    @Test fun stopFeedbackPreservesTheQueueScopeAndDoesNotClaimCompletion() {
        val accepted = stopScopeFeedback(UiCommandReceipt.Accepted, 3)
        assertTrue(accepted.contains("已受理") && accepted.contains("3") && accepted.contains("待发"))
        assertFalse(accepted.contains("已停止"))
        assertFalse(stopScopeFeedback(UiCommandReceipt.Accepted, 0).contains("待发"))
        assertTrue(stopScopeFeedback(UiCommandReceipt.Rejected(UiCommandRejection.SESSION_TRANSITION), 3)
            .startsWith("未受理"))
        assertTrue(stopScopeFeedback(UiCommandReceipt.NotAdmitted, 1).startsWith("未受理"))
        assertTrue(stopScopeFeedback(UiCommandReceipt.Failed("private"), 1).startsWith("未能确认"))
        assertFalse(stopScopeFeedback(UiCommandReceipt.Failed("private"), 1).contains("private"))
        assertTrue(stopScopeFeedback(UiCommandReceipt.OutcomeUnknown, 1).contains("尚未确认"))
    }

    @Test fun keepOneActionRowOnlyWhenTheModelLabelWillFit() {
        assertEquals(ComposerArrangement.INLINE, composerArrangement(80, 52, 80))
        assertEquals(ComposerArrangement.MENU_WITH_EDITOR, composerArrangement(28, 52, 80))
        assertEquals(ComposerArrangement.STACKED, composerArrangement(27, 52, 80))
        assertEquals(ComposerArrangement.STACKED, composerArrangement(-25, 0, 80))
    }
}
