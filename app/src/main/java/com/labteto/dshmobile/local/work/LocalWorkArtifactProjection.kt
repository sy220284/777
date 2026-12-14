package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.local.files.workspaceToolResultFiles
import com.labteto.dshmobile.local.presentation.LocalArtifactUiItem
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Work-facing projection over authoritative Session EventLog results. */
internal fun projectLocalWorkArtifacts(
    events: List<LocalSessionEventLog.Event>,
    limit: Int = 40,
): List<LocalArtifactUiItem> {
    val results = linkedMapOf<String, LocalArtifactUiItem>()
    events.forEach { event ->
        if (event.type !in setOf("tool/result", "subagent/tool-result")) return@forEach
        val data = event.data
        val files = workspaceToolResultFiles(data) ?: return@forEach
        val callId = (data["id"] as? JsonPrimitive)?.contentOrNull
        val declared = listOf("url" to "link", "commit_sha" to "revision")
            .mapNotNull { (key, kind) ->
                (data[key] as? JsonPrimitive)?.contentOrNull?.trim()?.let { it to kind }
            }
        for ((raw, kind) in files.keys.map { it to "file" } + declared) {
            if (raw.length !in 1..480) continue
            if (kind == "link" && !isSafeArtifactUrl(raw)) continue
            if (kind == "revision" && !raw.matches(Regex("[a-fA-F0-9]{7,64}"))) continue
            results[raw] = LocalArtifactUiItem(
                reference = raw,
                category = kind,
                sourceCallId = callId,
                sourceExecutionId = (data["execution_id"] as? JsonPrimitive)?.contentOrNull,
                asOfSequence = event.sequence,
                versionAtCreation = if (kind == "file") files[raw] else null,
            )
        }
    }
    return results.values.sortedByDescending(LocalArtifactUiItem::asOfSequence).take(limit.coerceIn(1, 100))
}

/** An artifact link needs a real HTTP(S) authority and must not expose embedded credentials. */
private fun isSafeArtifactUrl(raw: String): Boolean = runCatching {
    val uri = java.net.URI(raw)
    uri.scheme?.lowercase() in setOf("http", "https") &&
        !uri.host.isNullOrBlank() &&
        uri.userInfo == null &&
        raw.none { it.code < 0x20 || it.code == 0x7f }
}.getOrDefault(false)
