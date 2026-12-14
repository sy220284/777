package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.presentation.toWorkSurfaceUiState
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.local.session.LocalMessageBlock
import com.labteto.dshmobile.local.work.LocalWorkRunState
import com.labteto.dshmobile.local.work.toAggregateSnapshot
import com.labteto.dshmobile.local.work.withTerminalRequestFailure
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalFailedRequestRestoreTest {
    private val source = LocalHarnessMessage("source", "user", "请求正文", createdAt = 1L,
        blocks = listOf(LocalMessageBlock.Text("请求正文")))
    private val failure = LocalHarnessMessage("terminal", "system", "执行失败：网络不可用", createdAt = 2L)
    private val identity = UiSessionIdentity("s", "activation", 1L, null, null)
    private val file = LocalMessageBlock.File("inputs/a", "text/plain", "a", 4L)
    private val run = LocalWorkRunState(sessionId = "s", messages = listOf(source, failure))

    private fun LocalWorkRunState.frame() = toAggregateSnapshot().toWorkSurfaceUiState()
        .copy(composerIdentity = identity)

    @Test fun ordinaryErrorsAndMissingOrMismatchedOriginsNeverBorrowSuccessfulText() {
        val successful = run.copy(messages = listOf(source, failure.copy(role = "assistant", content = "完成")))
        assertNull(successful.copy(error = "会话切换失败").frame().failedRequest)
        assertNull(run.withTerminalRequestFailure(null, source.content, failure).frame().failedRequest)
        assertNull(run.withTerminalRequestFailure("other", source.content, failure).frame().failedRequest)
        assertNull(run.withTerminalRequestFailure(source.id, "另一个输入", failure).frame().failedRequest)
        val duplicate = run.copy(messages = listOf(source, source, failure))
        assertNull(duplicate.withTerminalRequestFailure(source.id, source.content, failure).frame().failedRequest)
    }

    @Test fun attachmentOnlyAndMixedRequestsCannotBePartiallyRestored() {
        for (row in listOf(source.copy(content = "", blocks = listOf(file)),
            source.copy(blocks = source.blocks + file))) {
            val failed = run.copy(messages = listOf(row, failure))
                .withTerminalRequestFailure(row.id, row.content, failure)
            assertEquals(failure.content, failed.error)
            assertNull(failed.frame().failedRequest)
        }
    }

    @Test fun separatelyIssuedReceiptsWithIdenticalFieldsCannotConsumeTheOldClick() {
        val first = run.withTerminalRequestFailure(source.id, source.content, failure).frame()
        val reissued = run.withTerminalRequestFailure(source.id, source.content, failure).frame()
        assertEquals(source.content, first.restorableText(first.copy(), "", false))
        assertNull(first.restorableText(reissued, "", false))
        assertEquals(source.content, reissued.restorableText(reissued, "", false))
    }

    @Test fun restoreRequiresOriginalTerminalReceiptAndAnEmptyCurrentEditor() {
        val failed = run.withTerminalRequestFailure(source.id, source.content, failure)
        val offered = failed.frame()
        assertEquals(source.content, offered.restorableText(offered, "", false))
        assertNull(offered.restorableText(offered, "手上新稿", false))
        assertNull(offered.restorableText(offered, "", true))
        assertNull(offered.restorableText(offered.copy(loading = true), "", false))
        assertNull(offered.restorableText(offered.copy(running = true), "", false))
        assertNull(offered.restorableText(offered.copy(composerIdentity = null), "", false))
        assertNull(offered.restorableText(offered.copy(composerIdentity = identity.copy(sessionId = "b")), "", false))
        assertNull(offered.restorableText(failed.copy(error = "会话切换失败").frame(), "", false))
        assertNull(offered.restorableText(failed.copy(messages = listOf(failure)).frame(), "", false))
        assertNull(offered.restorableText(failed.copy(messages = failed.messages + source.copy(id = "other")).frame(), "", false))
        val another = failure.copy(id = "terminal2")
        val retried = run.copy(messages = listOf(source, another))
            .withTerminalRequestFailure(source.id, source.content, another)
        assertNull(offered.restorableText(retried.frame(), "", false))
    }
}
