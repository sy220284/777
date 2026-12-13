package com.labteto.dshmobile.local.chat

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Device-side regression for chat expression freedom. */
@RunWith(AndroidJUnit4::class)
class ChatExpressionFreedomDeviceTest {
    @Test
    fun imaginedSceneDoesNotOverwriteARealLocation() {
        val scene = ChatSceneState(location = "院子")
        val imaginary = "她想象自己走进书房，又想起朋友说过“我坐在卧室床边”。"
        assertTrue(ChatSceneRuntime.inspectReply(scene, "继续", imaginary).accepted)
        val events = ChatSceneRuntime.extractTurnEvents(scene, "继续", imaginary, 1L)
        assertFalse(events.any { it.kind == ChatSceneEventKind.LOCATION })

        val actual = ChatSceneRuntime.inspectReply(
            scene, "继续", "她现在坐在卧室床边。")
        assertFalse(actual.accepted)
    }
}
