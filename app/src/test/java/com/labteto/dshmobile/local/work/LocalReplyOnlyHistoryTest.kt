package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.local.agent.LocalForegroundAction
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalReplyOnlyHistoryTest {
    @Test fun plainRequestHasNoToolOrTaskContextAndLeavesTheDurableTurnUntouched() {
        fun message(role: String, text: String) = buildJsonObject { put("role", role); put("content", text) }
        val earlier = LocalForegroundAction.TEAM.mark(message("user", "previous"))
        val answer = message("assistant", "completed")
        val attachment = buildJsonObject {
            put("role", "user")
            put("content", JsonArray(listOf(JsonPrimitive("attachment"))))
        }
        val history = listOf(
            message("system", "task instructions"), earlier,
            buildJsonObject { put("role", "assistant"); put("tool_calls", JsonArray(emptyList())) },
            message("tool", "receipt"), answer, message("system", "resume task"), attachment,
        )
        val projected = replyOnlyHistory(history)
        assertEquals(JsonPrimitive("system"), projected.first()["role"])
        assertEquals(listOf(message("user", "previous"), answer, attachment), projected.drop(1))
        assertTrue(earlier.containsKey(com.labteto.dshmobile.local.agent.LOCAL_FOREGROUND_ACTION_KEY))
        assertFalse(projected.any { it.containsKey(com.labteto.dshmobile.local.agent.LOCAL_FOREGROUND_ACTION_KEY) })
    }
}
