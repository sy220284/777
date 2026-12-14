package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.agent.LocalForegroundAction
import com.labteto.dshmobile.local.model.workSystemPrompt
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.labteto.dshmobile.local.work.replyOnlyHistory
import com.labteto.dshmobile.local.work.withLocalWorkExecutionMode
import com.labteto.dshmobile.local.work.withWorkTurnContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalUnifiedModelRequestTest {
    private val archived = LocalSessionSummary("old", "旧记录", 1L, chatMode = "GROUP")
    private val active = LocalHarnessState(sessionId = "current", sessions = listOf(archived))

    @Test fun archivedSessionsCannotEnterTheProviderEvenIfTheSelectedModeIsStale() {
        requireActiveModelRequest(active)
        assertThrows(IllegalStateException::class.java) {
            requireActiveModelRequest(active.copy(sessionId = "old"))
        }
        assertThrows(IllegalStateException::class.java) {
            requireActiveModelRequest(active.copy(usageMode = LocalUsageMode.CHAT))
        }
    }

    private val user = buildJsonObject {
        put("role", "user")
        put("content", JsonArray(listOf(
            buildJsonObject { put("type", "text"); put("text", "用中文概括附件") },
            buildJsonObject { put("type", "image_ref"); put("attachmentId", "original") },
        )))
    }

    private fun project(action: LocalForegroundAction): List<JsonObject> {
        val history = listOf(
            buildJsonObject { put("role", "system"); put("content", workSystemPrompt("/workspace", false)) },
            action.mark(user),
        )
        return withWorkTurnContext(
            if (action == LocalForegroundAction.REPLY) replyOnlyHistory(history)
            else withLocalWorkExecutionMode(history),
            stableContext = "语言偏好：简体中文",
            dynamicContext = "当前上下文",
        )
    }

    @Test fun plainAnswerAndExplicitTaskKeepTheirOwnInstructionsAndTheSameAttachment() {
        val plain = project(LocalForegroundAction.REPLY)
        val task = project(LocalForegroundAction.TASK)
        assertTrue(plain.first()["content"]!!.jsonPrimitive.content.contains("本轮只用文字回复"))
        assertEquals(JsonPrimitive(workSystemPrompt("/workspace", false)), task.first()["content"])
        for (messages in listOf(plain, task)) {
            assertEquals(user, messages.last())
            assertEquals(listOf("语言偏好：简体中文", "当前上下文"), messages.drop(1).dropLast(1)
                .map { it.getValue("content").jsonPrimitive.content })
            assertFalse(messages.any { it.toString().contains("人物身份") || it.toString().contains("群聊背景") })
        }
    }
}
