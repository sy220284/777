package com.labteto.dshmobile.local.chat

internal enum class ChatContinuityGuardMode(
    val actionPrefix: String,
    val failureMessage: String,
) {
    DIRECT("", "角色回复连续两次违反当前场景连续性，请重试本轮。"),
    GROUP("group-", "群聊角色回复连续两次违反当前场景连续性"),
    PROACTIVE("proactive-", "角色主动消息连续两次违反当前场景连续性"),
}

internal object ChatReplyContinuityGuard {
    suspend fun <T> enforce(
        previous: ChatSceneState,
        userMessage: String,
        initial: T,
        mode: ChatContinuityGuardMode,
        contentOf: (T) -> String,
        retry: suspend (repairHint: String) -> T,
        isComplete: (T) -> Boolean = { true },
        onEvent: (action: String, check: ChatContinuityCheck) -> Unit = { _, _ -> },
    ): T {
        if (!isComplete(initial)) return initial
        val firstCheck = ChatSceneRuntime.inspectReply(
            previous = previous,
            userMessage = userMessage,
            assistantMessage = contentOf(initial),
        )
        if (firstCheck.accepted) return initial

        onEvent("${mode.actionPrefix}retry", firstCheck)
        val retried = try {
            retry(repairHint(previous, mode))
        } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep the initial model response when an optional continuity repair fails.
            onEvent("${mode.actionPrefix}repair-failed-returned-original", firstCheck)
            return initial
        }
        if (!isComplete(retried)) return retried
        val retryCheck = ChatSceneRuntime.inspectReply(
            previous = previous,
            userMessage = userMessage,
            assistantMessage = contentOf(retried),
        )
        if (!retryCheck.accepted) {
            onEvent("${mode.actionPrefix}accepted-with-warning", retryCheck)
            // Two uncertain location heuristics must not replace an otherwise usable
            // original reply with a second, equally questionable generation.
            return initial
        }

        onEvent("${mode.actionPrefix}repaired", retryCheck)
        return retried
    }

    private fun repairHint(
        scene: ChatSceneState,
        mode: ChatContinuityGuardMode,
    ): String = buildString {
        when (mode) {
            ChatContinuityGuardMode.DIRECT -> appendLine("【场景连续性修复】")
            ChatContinuityGuardMode.GROUP -> appendLine("【群聊场景连续性修复】")
            ChatContinuityGuardMode.PROACTIVE -> appendLine("【主动互动场景连续性修复】")
        }
        appendLine("上一版无过渡改变了场景。")
        if (scene.location.isNotBlank()) appendLine("当前地点：${scene.location}")
        if (scene.sceneTime.isNotBlank()) appendLine("当前时间：${scene.sceneTime}")
        appendLine("按当前场景重写；需要变化时补足自然过渡。")
        append("只输出最终回复。")
    }
}
