package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.model.LocalMediaCreationJob
import com.labteto.dshmobile.local.model.LocalMediaPage
import com.labteto.dshmobile.local.model.LocalMediaResult
import com.labteto.dshmobile.local.model.LocalMediaVideoTask

/** Local records only. Reading the index must not fetch a remote asset, submit a job, or grant a file. */
internal sealed class MediaHistoryItem(
    val id: String,
    val sessionId: String?,
    private val sourceId: String?,
    val time: Long,
    val model: String,
    val provider: String,
    val kind: String,
    val description: String?,
) {
    class Result(val item: LocalMediaResult) : MediaHistoryItem(
        item.id, item.sessionId, item.sourceMessageId, item.createdAtMillis, item.model, item.provider,
        item.kind, item.description ?: item.textOutput)
    class Video(val item: LocalMediaVideoTask) : MediaHistoryItem(
        item.id, item.sessionId, item.sourceMessageId, item.startedAtMillis, item.model, item.provider,
        "VIDEO", item.description)
    class Job(val item: LocalMediaCreationJob) : MediaHistoryItem(
        item.id, item.sessionId, item.sourceMessageId, item.createdAtMillis, item.model, item.provider,
        item.kind, item.prompt)

    fun belongsTo(active: String) = active.isNotBlank() && active == sessionId
    fun source(active: String): String? = sourceId?.takeIf { belongsTo(active) && it.isNotBlank() }
}

internal fun LocalMediaPage.history(active: String, showAll: Boolean): List<MediaHistoryItem> {
    if (unavailable) return emptyList()
    val delivered = results.mapTo(mutableSetOf()) { it.id }
    return buildList {
        results.forEach { add(MediaHistoryItem.Result(it)) }
        videos.forEach { add(MediaHistoryItem.Video(it)) }
        jobs.filterNot { it.id in delivered }.forEach { add(MediaHistoryItem.Job(it)) }
    }.filter { showAll || it.belongsTo(active) }.sortedByDescending { it.time }
}

internal fun mediaPromptMinLines(height: Int, fontScale: Float): Int = when {
    height < 480 || fontScale >= 1.7f -> 2
    height < 720 || fontScale >= 1.3f -> 3
    else -> 5
}
