package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.chat.ChatCharacterState
import com.labteto.dshmobile.local.chat.ChatContinuityState
import com.labteto.dshmobile.local.chat.ChatSceneState
import com.labteto.dshmobile.local.chat.LocalChatMode
import com.labteto.dshmobile.local.chat.LocalGroupChatMember
import com.labteto.dshmobile.local.chat.LocalGroupChatState
import com.labteto.dshmobile.local.chat.groupMessageVisibleContent
import com.labteto.dshmobile.local.chat.groupTranscriptLine
import com.labteto.dshmobile.local.chat.migrateLegacyConversationContext
import com.labteto.dshmobile.local.chat.stripGroupSpeakerPrefix
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalGroupChatTest {
    private val ayaka = LocalGroupChatMember(
        galleryId = "ayaka",
        personaId = "ayaka",
        displayName = "神里绫华",
        chatState = ChatCharacterState(),
    )
    private val kafka = LocalGroupChatMember(
        galleryId = "kafka",
        personaId = "kafka",
        displayName = "卡芙卡",
        chatState = ChatCharacterState(),
    )
    private val zhao = LocalGroupChatMember(
        galleryId = "zhao",
        personaId = "zhao",
        displayName = "赵二",
        chatState = ChatCharacterState(),
    )

    @Test
    fun legacyTranscriptKeepsSpeakerAttribution() {
        val message = LocalHarnessMessage(
            id = "a1",
            role = "assistant",
            content = "这件事我另有看法。",
            createdAt = 1L,
            speakerId = kafka.galleryId,
            speakerName = kafka.displayName,
        )

        assertEquals("卡芙卡：这件事我另有看法。", groupTranscriptLine(message))
    }

    @Test
    fun duplicateSpeakerPrefixIsRemovedBeforeDisplayAndHistory() {
        val message = LocalHarnessMessage(
            id = "a2",
            role = "assistant",
            content = "赵二：这事交给我。",
            createdAt = 2L,
            speakerId = zhao.galleryId,
            speakerName = zhao.displayName,
        )

        assertEquals("这事交给我。", groupMessageVisibleContent(message))
        assertEquals("赵二：这事交给我。", groupTranscriptLine(message))
    }

    @Test
    fun speakerPrefixNormalizerSupportsCommonModelFormats() {
        assertEquals("过来。", stripGroupSpeakerPrefix("赵二: 过来。", "赵二"))
        assertEquals("过来。", stripGroupSpeakerPrefix("**赵二：** 过来。", "赵二"))
        assertEquals("过来。", stripGroupSpeakerPrefix("【赵二】\n过来。", "赵二"))
        assertEquals("过来。", stripGroupSpeakerPrefix("【赵二】：过来。", "赵二"))
        assertEquals("过来。", stripGroupSpeakerPrefix("@赵二：过来。", "赵二"))
        assertEquals("赵二今天心情不错。", stripGroupSpeakerPrefix("赵二今天心情不错。", "赵二"))
    }

    @Test
    fun groupStateDefaultsToSingleAndNeedsExplicitGroupMode() {
        assertTrue(!LocalGroupChatState().enabled)
        assertTrue(LocalGroupChatState(mode = LocalChatMode.GROUP).enabled)
    }

    @Test
    fun announcementSurvivesSessionSerializationAndOldGroupStatesStillLoad() {
        val old = Json.decodeFromString<LocalGroupChatState>("""{"mode":"GROUP"}""")
        assertEquals("", old.announcement)

        val saved = old.copy(announcement = "众人被同一封邀请函叫到现场。")
        val restored = Json.decodeFromString<LocalGroupChatState>(
            Json.encodeToString(LocalGroupChatState.serializer(), saved),
        )
        assertEquals(saved.announcement, restored.announcement)
        assertTrue(restored.enabled)
    }
    @Test
    fun legacyGroupMemberContextMigratesOnceIntoSharedContext() {
        val legacyMember = ayaka.copy(
            chatState = ChatCharacterState(
                mood = "开心",
                scene = ChatSceneState(sceneTime = "夜晚", location = "庭院"),
                continuity = ChatContinuityState(
                    recentEvents = listOf("刚刚一起吃完晚饭"),
                    decisions = listOf("今晚留在庭院"),
                ),
            ),
        )
        val migrated = LocalGroupChatState(
            mode = LocalChatMode.GROUP,
            members = listOf(legacyMember, kafka),
        ).migrateLegacyConversationContext()

        assertEquals("庭院", migrated.context.scene.location)
        assertEquals("夜晚", migrated.context.scene.sceneTime)
        assertEquals(listOf("刚刚一起吃完晚饭"), migrated.context.continuity.recentEvents)
        assertEquals(listOf("今晚留在庭院"), migrated.context.continuity.decisions)
        assertTrue(migrated.members.all { it.chatState.scene.location.isBlank() })
        assertTrue(migrated.members.all { it.chatState.continuity.recentEvents.isEmpty() })
        assertEquals("开心", migrated.members.first().chatState.mood)
    }

    @Test
    fun archivedFailureSourceAndPartialReplyRoundTripWithoutGeneratingANewReply() {
        val archived = Json.decodeFromString<LocalGroupChatState>(
            """{"mode":"GROUP","turnCursor":3,"failedReplyMemberIds":["b"],"failedReplySources":{"b":{"sourceMessageId":"u7","originalInput":"旧消息","partialContent":"未完成的回答"}}}"""
        )
        val restored = Json.decodeFromString<LocalGroupChatState>(
            Json.encodeToString(LocalGroupChatState.serializer(), archived)
        )
        assertEquals(3, restored.turnCursor)
        assertEquals("u7", restored.failedReplySources.getValue("b").sourceMessageId)
        assertEquals("旧消息", restored.failedReplySources.getValue("b").originalInput)
        assertEquals("未完成的回答", restored.failedReplySources.getValue("b").partialContent)
        assertEquals(archived, restored)
    }

    @Test
    fun failedReplyMembersSurviveSessionSerializationAndOldStatesDefaultEmpty() {
        val saved = LocalGroupChatState(failedReplyMemberIds = listOf("member-a"))
        assertEquals(saved, Json.decodeFromString<LocalGroupChatState>(
            Json.encodeToString(LocalGroupChatState.serializer(), saved)))
        assertTrue(Json.decodeFromString<LocalGroupChatState>("""{"mode":"GROUP"}""").failedReplyMemberIds.isEmpty())
    }
}
