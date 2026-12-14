package com.labteto.dshmobile.ui.screens.tasks

/** One editor visit, including a new visit to the same schedule and generation.
 * UI-thread only. A submission owns both the input lock and its single terminal callback. */
internal class TaskEditorVisit {
    private var active = true
    private var submission: Any? = null
    val saving: Boolean get() = submission != null
    var attempted = false
        private set

    fun retire() {
        active = false
        submission = null
    }

    fun edit(change: () -> Unit) {
        if (active && !saving) change()
    }

    fun submit(onReset: () -> Unit, send: ((Boolean) -> Unit) -> Unit) {
        if (!active || saving) return
        val ticket = Any()
        submission = ticket
        attempted = true
        send { ok ->
            if (!active || submission !== ticket) return@send
            submission = null
            if (ok) {
                retire()
                onReset()
            }
        }
    }
}
