package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.local.session.LocalMessageBlock
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalVisibleReplyTest {
    private val image = LocalMessageBlock.Image("generated/example.png", "image/png", "图片", 1L)
    private fun message(vararg blocks: LocalMessageBlock) = LocalHarnessMessage(
        "answer", "assistant", "旧的非显示投影", createdAt = 1L, blocks = blocks.toList(),
    )

    @Test fun adjacentTextChunksAndMediaRetainTheirDisplayOrder() {
        val raw = message(LocalMessageBlock.Text("<thi"), LocalMessageBlock.Text("nk>隐藏</think>结"),
            LocalMessageBlock.Text("果"), image, LocalMessageBlock.Text("下文"))
        assertEquals(listOf(LocalMessageBlock.Text("结果"), image, LocalMessageBlock.Text("下文")),
            localVisibleAssistantBlocks(raw))
        assertEquals("旧的非显示投影", raw.content)
    }

    @Test fun mediaCannotEndAnUnfinishedLegacyThinkingPrefix() {
        val raw = message(LocalMessageBlock.Text("<think>第一段"), image,
            LocalMessageBlock.Text("下一段</think>正文"))
        assertEquals(listOf(image, LocalMessageBlock.Text("正文")), localVisibleAssistantBlocks(raw))
        val unfinished = message(LocalMessageBlock.Text("<thi"), image, LocalMessageBlock.Text("nk>仍未结束"))
        assertEquals(listOf(image), localVisibleAssistantBlocks(unfinished))
    }

    @Test fun literalTagsInTheMiddleOfAnAnswerAreKept() {
        val text = "代码示例：\u0060<think>\u0060"
        assertEquals(listOf(LocalMessageBlock.Text(text)), localVisibleAssistantBlocks(message().copy(content = text)))
    }

    @Test fun actionTextMatchesTheDisplayedBlocksAndNeverFallsBackToPrivateLegacyText() {
        val raw = message(LocalMessageBlock.Text("<think>未展示</think>第一段"), image, LocalMessageBlock.Text("第二段"))
        val display = visibleReplyForActions(raw)
        assertEquals("第一段\n\n第二段", display.content)
        assertEquals(localVisibleAssistantBlocks(raw), display.blocks)
        assertEquals("", visibleReplyForActions(message(image)).content)
        assertEquals("", visibleReplyForActions(message(LocalMessageBlock.Text("<think>未结束"))).content)
        assertEquals("旧的非显示投影", raw.content)
    }
}
