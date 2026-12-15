package com.labteto.dshmobile.ui.screens.local

/** A displayed review can be consumed once, or invalidated on cancel / dismissal / rebinding. */
internal class ExternalViewerConsent(private var action: (() -> Unit)?) {
    fun cancel() { action = null }
    fun confirm() {
        val approved = action ?: return
        action = null
        approved()
    }
}
