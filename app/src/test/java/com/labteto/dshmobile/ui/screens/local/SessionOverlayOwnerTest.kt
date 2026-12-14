package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.uicontract.UiCommandReceipt
import com.labteto.dshmobile.uicontract.UiCommandRejection
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionOverlayOwnerTest {
    private val original = UiSessionIdentity("a", "activation-1", 7L, "model", "project-a")

    @Test fun notificationEvenToTheSameConversationInvalidatesPreviousDialogs() {
        val owner = SessionOverlayOwner()
        val first = owner.capture(original)
        val second = owner.capture(original)
        assertTrue(owner.owns(first) { it == original })
        owner.invalidate()
        assertFalse(owner.owns(first) { it == original })
        assertFalse(owner.owns(second) { it == original })
        val current = owner.capture(original)
        assertTrue(owner.owns(current) { it == original })
        owner.invalidate()
        owner.invalidate()
        assertFalse(owner.owns(current) { it == original })
    }

    @Test fun activationContextProjectAndMissingFrameAreNotInterchangeable() {
        val owner = SessionOverlayOwner()
        val source = owner.capture(original)
        for (other in listOf(
            original.copy(sessionId = "b"),
            original.copy(activationId = "activation-2"),
            original.copy(contextGeneration = 8L),
            original.copy(profileId = null),
            original.copy(projectId = "project-b"),
        )) assertFalse(owner.owns(source) { it == other })
        assertFalse(owner.owns(owner.capture(null)) { true })
    }

    @Test fun aReusedPathDoesNotTurnAnOlderSelectionIntoAnotherConversationsFile() {
        val source = SessionOverlayOwner().capture(original)
        val selection = WorkspaceFileOrigin("a", "report.txt", 17L, "call", "v1")
        assertTrue(source.acceptsFile("a", selection))
        assertTrue(source.acceptsFile("a", null))
        assertFalse(source.acceptsFile("a", selection.copy(sessionId = "b")))
        assertFalse(source.acceptsFile("b", selection.copy(sessionId = "b")))
        assertFalse(source.acceptsFile("a", selection.copy(path = " ")))
        assertFalse(null.acceptsFile("a", selection))
    }

    @Test fun stopDoesNotConvertFailuresOrAnUnconfirmedOutcomeToSuccess() {
        val rejected = UiCommandReceipt.Rejected(UiCommandRejection.SESSION_TRANSITION)
        assertEquals(rejected, submitSessionStop(null) { error("Missing identity must never submit") })
        for (receipt in listOf(
            UiCommandReceipt.Accepted,
            UiCommandReceipt.Failed("offline"),
            UiCommandReceipt.OutcomeUnknown,
            UiCommandReceipt.Rejected(UiCommandRejection.STALE_IDENTITY),
        )) {
            var calls = 0
            assertEquals(receipt, submitSessionStop(original) {
                assertEquals(original, it.identity)
                calls++
                receipt
            })
            assertEquals(1, calls)
        }
    }
}
