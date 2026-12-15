package com.labteto.dshmobile.ui.screens.local

import java.io.File

/** A retry may read the original result only. No model, prompt or new generation command. */
internal suspend fun recoverOriginalImage(
    id: String,
    sessionId: String,
    retry: suspend (String, String) -> Boolean,
    localFile: (String, String) -> File?,
): File? {
    if (sessionId.isBlank() || id.isBlank() || !retry(id, sessionId)) return null
    return localFile(id, sessionId)?.takeIf { it.isFile }
}

internal fun imagePanBound(renderedPixels: Int, viewportPixels: Int, zoom: Float): Float =
    ((renderedPixels * zoom - viewportPixels) / 2f).coerceAtLeast(0f)
