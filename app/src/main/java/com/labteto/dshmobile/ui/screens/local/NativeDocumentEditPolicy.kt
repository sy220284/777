package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.uicontract.UiDocumentReceipt

internal fun documentEmptyHint(hasReply: Boolean): String = if (hasReply)
    "还没有交互文档。可用本地模板整理最近一条助手回复，不会调用模型。"
else "先回到会话，收到一条助手回复后，就能在这里创建文档。"

internal sealed interface NativeDocumentEdit {
    data class TextNode(val id: String) : NativeDocumentEdit
    data class TableCell(val id: String, val row: Int, val column: Int) : NativeDocumentEdit
    data class ChartPoint(val id: String, val index: Int) : NativeDocumentEdit

    fun invalidReason(value: String): String? = when (this) {
        is TextNode -> if (value.length > 16_384) "文字不能超过 16384 个字符" else null
        is TableCell -> if (value.length > 4_096) "表格内容不能超过 4096 个字符" else null
        is ChartPoint -> if (value.toDoubleOrNull()?.let { it.isFinite() && it in 0.0..1.0e12 } == true)
            null else "请输入 0 到 1 万亿之间的数字"
    }
}

internal fun documentEditIssue(documentId: String, receipt: UiDocumentReceipt): String? = when {
    receipt is UiDocumentReceipt.Published && receipt.documentId == documentId -> null
    receipt is UiDocumentReceipt.Failed -> receipt.message?.takeIf(String::isNotBlank) ?: "保存失败，请重试"
    receipt is UiDocumentReceipt.Rejected -> "未能保存，文档或会话可能已变化。请先复制修改内容。"
    else -> "未确认保存成功，请先核对原文档。"
}
