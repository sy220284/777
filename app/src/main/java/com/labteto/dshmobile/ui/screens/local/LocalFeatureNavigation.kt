package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.feature.LocalFeatureCatalog
import com.labteto.dshmobile.local.feature.LocalFeatureRoute
import com.labteto.dshmobile.local.session.LocalSessionSummary
import kotlinx.coroutines.CompletableDeferred

internal typealias LocalFeaturePage = LocalFeatureRoute


internal enum class TrailAnchor(val page: LocalFeaturePage) {
    CONVERSATION(LocalFeaturePage.HOME),
    PROJECTS(LocalFeaturePage.WORKSPACE),
    TASKS(LocalFeaturePage.TASKS),
}

/** A detail keeps the anchor that opened it, even when another feature renders it. */
internal fun localTrailAnchor(stack: List<String>): TrailAnchor =
    TrailAnchor.entries.firstOrNull { it.page.name == stack.firstOrNull() } ?: TrailAnchor.CONVERSATION

internal data class TrailAnchorSwitch(val stack: List<String>, val parked: Map<String, List<String>>)

internal fun localTrailSwitchAnchor(
    stack: List<String>,
    parked: Map<String, List<String>>,
    requested: TrailAnchor,
): TrailAnchorSwitch? {
    val current = localTrailAnchor(stack)
    if (current == requested) return null
    val previous = parked[requested.name]
        ?.takeIf { it.firstOrNull() == requested.page.name }
        ?.mapNotNull { LocalFeatureCatalog.resolve(it)?.name }
        ?.fold(emptyList<String>()) { path, page -> if (path.lastOrNull() == page) path else path + page }
        ?.takeIf(List<String>::isNotEmpty)
    return TrailAnchorSwitch(
        stack = previous ?: listOf(requested.page.name),
        parked = parked - requested.name + (current.name to stack.toList()),
    )
}

/** Primary roots go back to Conversation once; nested routes pop their actual stack. */
internal fun localTrailBackAnchor(stack: List<String>): TrailAnchor? =
    TrailAnchor.CONVERSATION.takeIf { stack.size == 1 && localTrailAnchor(stack) != it }

internal fun localFeatureCurrent(stack: List<String>): LocalFeaturePage =
    stack.asReversed().firstNotNullOfOrNull(LocalFeatureCatalog::resolve) ?: LocalFeaturePage.HOME

internal fun localFeaturePush(
    stack: List<String>,
    page: LocalFeaturePage,
): List<String> {
    if (localFeatureCurrent(stack) == page) return stack
    // Do not truncate parent routes: a deep feature must still return to its true entry.
    return stack.ifEmpty { listOf(LocalFeaturePage.HOME.name) } + page.name
}

internal data class LocalFeatureDrawerOpenResult(
    val originStack: List<String>,
    val stack: List<String>,
)

internal enum class LocalFeatureBackAction {
    POP_FEATURE,
}

/**
 * Android reserves inward swipes from both screen edges for system Back.
 *
 * Drawer opening is owned by the content-area gesture of [androidx.compose.material3.ModalNavigationDrawer],
 * so feature pages must never reinterpret a system-edge Back gesture as "open drawer".
 */
@Suppress("UNUSED_PARAMETER")
internal fun localFeatureProductBackAction(swipeEdge: Int?): LocalFeatureBackAction =
    LocalFeatureBackAction.POP_FEATURE

internal fun localFeatureRestoreOwnedPage(page: LocalFeaturePage): LocalFeaturePage = page

internal fun localFeatureOpenFromDrawer(
    stack: List<String>,
    originStack: List<String>?,
    page: LocalFeaturePage,
): LocalFeatureDrawerOpenResult {
    val origin = (originStack ?: stack).ifEmpty { localFeatureHome() }
    return LocalFeatureDrawerOpenResult(
        originStack = origin,
        stack = localFeaturePush(origin, page),
    )
}

internal fun localFeaturePop(stack: List<String>): List<String> =
    if (stack.size <= 1) listOf(LocalFeaturePage.HOME.name) else stack.dropLast(1)

/** Drawer-origin routes return through their inner pages, then reopen the original drawer. */
internal data class LocalFeatureBackResult(
    val stack: List<String>,
    val drawerOriginStack: List<String>?,
    val reopenDrawer: Boolean,
)

internal fun localFeatureBack(
    stack: List<String>,
    drawerOriginStack: List<String>?,
): LocalFeatureBackResult {
    if (drawerOriginStack != null && stack == drawerOriginStack) {
        return LocalFeatureBackResult(stack, null, reopenDrawer = true)
    }
    val next = localFeaturePop(stack)
    val reachedDrawer = drawerOriginStack != null && next == drawerOriginStack
    return LocalFeatureBackResult(
        stack = next,
        drawerOriginStack = drawerOriginStack.takeUnless { reachedDrawer },
        reopenDrawer = reachedDrawer,
    )
}

/**
 * Switching the Chat/Work tab only changes the drawer context, not the feature below it.
 * While rapid tab taps settle through an intermediate mode, preserve the drawer as well.
 * A normal history/session selection has no pending tab request and navigates as before.
 */
internal fun localModeTabPreservesNavigation(
    requestedMode: LocalUsageMode?,
    previousModeName: String,
    activeMode: LocalUsageMode,
): Boolean = requestedMode != null &&
    (requestedMode == activeMode || previousModeName != activeMode.name)

internal fun localFeatureHome(): List<String> = listOf(LocalFeaturePage.HOME.name)

/** Conversation selected from the sidebar has one one-shot return to its source drawer. */
internal fun localConversationShouldReturnToDrawer(
    page: LocalFeaturePage,
    drawerOpen: Boolean,
    wideViewport: Boolean,
    enteredFromDrawer: Boolean,
): Boolean = enteredFromDrawer && page == LocalFeaturePage.HOME && !drawerOpen && !wideViewport

/** Every tap owns a distinct signal, including two consecutive requests for the same session. */
internal class LocalDrawerSessionRequest(
    val sessionId: String,
    val taskVisit: com.labteto.dshmobile.ui.screens.tasks.TaskSessionVisit? = null,
) {
    val settled = CompletableDeferred<Unit>()

    // Source pages stay visible during IO. A superseded or disposed source receives no receipt.
    suspend fun completeSourceWhenSettled(
        current: () -> LocalDrawerSessionRequest?,
        visible: (String) -> Boolean,
        complete: (Boolean) -> Unit,
    ) = dismissWhenSettled(current) { complete(visible(sessionId)) }

    suspend fun dismissWhenSettled(current: () -> LocalDrawerSessionRequest?, dismiss: () -> Unit) {
        settled.await()
        if (current() === this) dismiss()
    }
}

internal fun acceptLocalSessionNavigation(
    currentSessionId: String,
    targetSessionId: String,
    sessions: List<LocalSessionSummary>,
    onShowCurrent: () -> Unit,
    onConsumed: () -> Unit = {},
    resolveUnlistedSource: Boolean = false,
    switchSession: (String) -> Boolean,
): Boolean {
    // Notification delivery is one-shot. A failed restore can leave A visible with B still listed.
    onConsumed()
    if (targetSessionId == currentSessionId) {
        // The active binding can be covered by an independent read-only history sheet.
        onShowCurrent()
        return true
    }
    if (!resolveUnlistedSource && sessions.none { it.id == targetSessionId }) return false
    return switchSession(targetSessionId)
}
