package com.labteto.dshmobile.local.presentation

import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.local.attachment.isLocalPdf
import com.labteto.dshmobile.local.attachment.parseLocalPdfPageSelection

internal fun LocalImportedAttachment.canSelectPdfPages(): Boolean = isLocalPdf(name, mediaType)

internal fun parseComposerPdfPages(input: String, pageCount: Int): List<Int> =
    parseLocalPdfPageSelection(input, pageCount)
