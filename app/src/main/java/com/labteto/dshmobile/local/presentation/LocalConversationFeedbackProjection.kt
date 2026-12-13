package com.labteto.dshmobile.local.presentation

import com.labteto.dshmobile.local.LocalHarnessState
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

internal fun StateFlow<LocalHarnessState>.projectChatSurfaceState(
    scope: CoroutineScope,
    binding: (LocalHarnessState) -> UiSessionIdentity?,
): StateFlow<LocalConversationSurfaceState> {
    fun project(frame: LocalHarnessState) = frame.toChatSurfaceUiState().copy(
        composerIdentity = if (frame.usageMode == LocalUsageMode.CHAT) binding(frame) else null,
    )
    return map { project(it) }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), project(value))
}

internal fun StateFlow<LocalHarnessState>.projectWorkSurfaceState(
    scope: CoroutineScope,
    binding: (LocalHarnessState) -> UiSessionIdentity?,
): StateFlow<LocalConversationSurfaceState> {
    fun project(frame: LocalHarnessState) = frame.toWorkSurfaceUiState().copy(
        composerIdentity = if (frame.usageMode == LocalUsageMode.WORK) binding(frame) else null,
    )
    return map { project(it) }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), project(value))
}
