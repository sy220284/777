package com.labteto.dshmobile.local.interaction

import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Never display raw paths, arguments, URLs or model-authored summaries as an approval label. */
internal fun LocalApproval.redactedTarget(): String =
    redactedApprovalTarget(arguments, summary.ifBlank { requestId.orEmpty() })

internal fun redactedApprovalTarget(arguments: String, fallback: String): String {
    val fields = try {
        if (arguments.length <= 16_384) Json.parseToJsonElement(arguments) as? JsonObject else null
    } catch (_: IllegalArgumentException) { null }
    val key = listOf("path", "file_path", "file", "url", "host", "package", "package_name")
        .firstOrNull { (fields?.get(it) as? JsonPrimitive)?.isString == true }
    val kind = when (key) {
        "path", "file_path", "file" -> "文件"
        "url", "host" -> "站点"
        "package", "package_name" -> "应用"
        else -> "目标"
    }
    val target = key?.let { (fields?.get(it) as? JsonPrimitive)?.content }
        ?: fallback
    val tag = MessageDigest.getInstance("SHA-256").digest(target.toByteArray())
        .take(4).joinToString("") { "%02x".format(it) }
    return "$kind #$tag"
}
