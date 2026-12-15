package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.model.LocalMediaKind
import com.labteto.dshmobile.local.model.LocalMediaOffer
import com.labteto.dshmobile.local.model.LocalMediaProvider
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.presentation.RecordingConsent
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import org.junit.Assert.*
import org.junit.Test

class RecordingConsentTest {
    private val owner = UiSessionIdentity("a", "first", 7, "profile", "project")
    private val offer = LocalMediaOffer(LocalModelProfile("one", "model", "https://fixture.invalid"),
        LocalMediaProvider.OPENAI, LocalMediaKind.TRANSCRIBE, "asr", "ASR")
    private val uri = "content://fixture/recording"
    private var active = owner
    private fun ticket() = RecordingConsent(owner, offer, "reply", "prior", "original") { active }

    @Test fun changedActivationBeforeAdmissionBlocksEvenAnAlreadyConfirmedTap() {
        val request = ticket()
        assertTrue(request.select(uri))
        assertTrue(request.confirm(active, offer, "reply", "prior", uri))
        active = owner.copy(activationId = "back-to-a")
        assertFalse(request.claim(offer, uri, "original"))
        active = owner
        assertFalse(request.claim(offer, uri, "original"))
    }

    @Test fun selectionOrCancellationNeverAdmitsARequest() {
        val reviewing = ticket()
        assertTrue(reviewing.select(uri))
        assertFalse(reviewing.claim(offer, uri, "original"))
        reviewing.retire()
        assertFalse(reviewing.confirm(owner, offer, "reply", "prior", uri))
        val cancelled = ticket()
        cancelled.retire()
        assertFalse(cancelled.select(uri))
    }

    @Test fun anExplicitDoubleTapCanAdmitOnlyOneRecording() {
        val request = ticket()
        assertTrue(request.select(uri))
        assertFalse(request.select("content://fixture/other"))
        assertTrue(request.confirm(owner, offer, "reply", "prior", uri))
        assertFalse(request.confirm(owner, offer, "reply", "prior", uri))
        assertTrue(request.claim(offer, uri, "original"))
        assertFalse(request.claim(offer, uri, "original"))
    }

    @Test fun activationProfileSourceAndExactRecordingMustMatch() {
        val changed = offer.copy(profile = offer.profile.copy(baseUrl = "https://another.invalid"))
        assertEquals(offer.id, changed.id)
        for (stale in listOf<(RecordingConsent) -> Boolean>(
            { it.confirm(owner.copy(activationId = "back-to-a"), offer, "reply", "prior", uri) },
            { it.confirm(owner, changed, "reply", "prior", uri) },
            { it.confirm(owner, offer, "replaced", "prior", uri) },
            { it.confirm(owner, offer, "reply", null, uri) },
            { it.confirm(owner, offer, "reply", "prior", "content://fixture/other") },
        )) {
            val request = ticket()
            assertTrue(request.select(uri))
            assertFalse(stale(request))
            assertFalse(request.claim(offer, uri, "original"))
        }
    }

    @Test fun rebindingAfterConfirmationCannotConsumeTheOldApproval() {
        for (change in 0..2) {
            val request = ticket()
            assertTrue(request.select(uri))
            assertTrue(request.confirm(owner, offer, "reply", "prior", uri))
            when (change) {
                0 -> assertFalse(request.claim(offer, uri, "replaced"))
                1 -> assertFalse(request.claim(offer.copy(profile = offer.profile.copy(credentialBinding = "replaced")), uri, "original"))
                else -> request.retire()
            }
            assertFalse(request.claim(offer, uri, "original"))
        }
    }
}
