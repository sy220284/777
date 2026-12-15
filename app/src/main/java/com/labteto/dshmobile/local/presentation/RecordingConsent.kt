package com.labteto.dshmobile.local.presentation

import com.labteto.dshmobile.local.model.LocalMediaOffer
import com.labteto.dshmobile.uicontract.UiSessionIdentity

/**
 * One selection, one review and at most one admission. Never persist the content URI,
 * account signature or consent. Even an identically named account can be re-keyed.
 */
internal class RecordingConsent(
    val owner: UiSessionIdentity,
    val offer: LocalMediaOffer,
    val sourceMessageId: String?,
    val revisionOf: String?,
    private val signature: String,
    private val activeOwner: () -> UiSessionIdentity?,
) {
    private enum class Stage { PICKING, REVIEW, CONFIRMED, CLOSED }
    private var stage = Stage.PICKING
    private var selected: String? = null

    @Synchronized fun select(uri: String): Boolean {
        if (stage != Stage.PICKING || !uri.startsWith("content://")) return false
        stage = Stage.REVIEW
        selected = uri
        return true
    }

    @Synchronized fun confirm(
        current: UiSessionIdentity?,
        route: LocalMediaOffer,
        message: String?,
        revision: String?,
        uri: String,
    ): Boolean {
        if (stage != Stage.REVIEW) return false
        if (owner != current || offer != route || sourceMessageId != message ||
            revisionOf != revision || selected != uri) {
            retire()
            return false
        }
        stage = Stage.CONFIRMED
        return true
    }

    /** Called against the same frozen credential that will be used by the actual upload. */
    @Synchronized fun claim(currentOffer: LocalMediaOffer, uri: String, actualSignature: String): Boolean {
        if (stage != Stage.CONFIRMED) return false
        val matches = offer == currentOffer && selected == uri && signature == actualSignature && activeOwner() == owner
        retire()
        return matches
    }

    @Synchronized fun retire() {
        selected = null
        stage = Stage.CLOSED
    }
}
