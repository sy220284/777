package com.labteto.dshmobile.local.files

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Both work history and the conversation index read the same durable receipt, never file contents.
 * Null marks failure; an empty map means a successful result with no workspace file.
 */
internal fun workspaceToolResultFiles(data: JsonObject): Map<String, String?>? {
    fun field(key: String) = (data[key] as? JsonPrimitive)?.contentOrNull
    if (data.failed("is_error", "error_code")) return null
    // Some older receipts only persisted the error in the typed tool row.
    for (entry in (data["transcript"] as? JsonArray).orEmpty()) {
        val row = entry as? JsonObject ?: continue
        if ((row["role"] as? JsonPrimitive)?.contentOrNull == "tool" &&
            row.failed("tool_is_error", "tool_error_code")
        ) return null
    }
    val name = field("name")
    val content = field("content")
    val verified = if (name != null && content != null) workToolResultFilePath(name, content) else null
    val artifact = field("artifact_path")
    val digest = field("artifact_sha256")?.takeIf(CREATION_DIGEST::matches)
    return buildMap {
        for (raw in listOfNotNull(field("path"), artifact, verified)) {
            val path = raw.trim()
            if (path.length in 1..480 && isSafeLocalArtifactPath(path)) {
                put(path, digest.takeIf { path == artifact })
            }
        }
    }
}

private fun JsonObject.failed(flag: String, code: String): Boolean {
    this[flag]?.let { status ->
        if (status !is JsonPrimitive) return true
        val value = status.contentOrNull
        if (value != null && !value.equals("false", ignoreCase = true)) return true
    }
    val reason = this[code] ?: return false
    return reason !is JsonPrimitive || !reason.contentOrNull.isNullOrBlank()
}

/** Only known workspace tools and their exact post-success outputs declare a file in plain text. */
internal fun workToolResultFilePath(name: String, content: String): String? {
    val format = when (name) {
        "write", "write_file" -> WRITTEN
        "edit", "edit_file" -> EDITED
        "present" -> PRESENTED
        else -> return null
    }
    return format.matchEntire(content)?.groupValues?.get(1)?.trim()?.takeIf(String::isNotBlank)
}

/** Reject untrusted paths before normalization so a/b/../c cannot impersonate a/c. */
internal fun isSafeLocalArtifactPath(path: String): Boolean =
    path.isNotBlank() &&
        !path.startsWith("/") &&
        !path.contains('\\') &&
        !path.contains(':') &&
        path.none { it.code < 0x20 || it.code == 0x7f } &&
        path.split('/').all { it.isNotEmpty() && it != "." && it != ".." }

private val CREATION_DIGEST = Regex("[a-fA-F0-9]{64}")
private val WRITTEN = Regex("""^已写入 (.+)（[0-9]+ 字节）$""")
private val EDITED = Regex("""^已编辑 ([^\r\n]+)$""")
private val PRESENTED = Regex("""^成果已确认：(.+)（[0-9]+ 字节）$""")
