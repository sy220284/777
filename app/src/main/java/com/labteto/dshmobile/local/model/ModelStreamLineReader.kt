package com.labteto.dshmobile.local.model

import java.io.BufferedReader
import java.io.IOException
import okio.utf8Size

/** Stream framing limits only; each provider retains its own event and billing protocol. */
internal enum class ModelStreamLimitKind { LINE, STREAM }

internal class ModelStreamLimitException(
    val kind: ModelStreamLimitKind,
) : IOException("模型流式响应超过限额")

/** SSE permits CRLF, CR and LF. Count one normalized delimiter per line as before. */
internal class ModelStreamLineReader(
    private val reader: BufferedReader,
    private val maxLineChars: Int,
    private val maxStreamBytes: Int,
) {
    init { require(maxLineChars > 0 && maxStreamBytes > 0) }

    private var bytesRead = 0L
    private var atStart = true
    private var afterCr = false

    fun readLine(): String? {
        val line = StringBuilder()
        while (true) {
            val value = reader.read()
            if (value == -1) {
                if (line.isEmpty()) return null
                break
            }
            val char = value.toChar()
            if (atStart) {
                atStart = false
                if (char == '\uFEFF') continue
            }
            // A bare CR is already a delimiter. Never wait for another byte to dispatch it.
            if (afterCr) {
                afterCr = false
                if (char == '\n') continue
            }
            if (char == '\r' || char == '\n') {
                afterCr = char == '\r'
                break
            }
            if (line.length >= maxLineChars) throw ModelStreamLimitException(ModelStreamLimitKind.LINE)
            line.append(char)
        }
        val text = line.toString()
        bytesRead += text.utf8Size() + 1L
        if (bytesRead > maxStreamBytes) throw ModelStreamLimitException(ModelStreamLimitKind.STREAM)
        return text
    }
}

/**
 * Model endpoints may omit the blank SSE separator. Dispatch an entire JSON object or [DONE]
 * as soon as its line ends, before a subsequent connection reset can hide it. This is framing
 * only: the provider decoder still validates JSON, tool arguments and terminal status.
 */
internal class ModelSseDataReader(
    private val lines: ModelStreamLineReader,
    private val onNonEventLine: (String) -> Unit = {},
) {
    private var exhausted = false

    fun readData(): String? {
        if (exhausted) return null
        val data = StringBuilder()
        var depth = 0
        var started = false
        var quoted = false
        var escaped = false
        while (true) {
            val line = lines.readLine()
            if (line == null) {
                exhausted = true
                return data.toString().takeIf(String::isNotEmpty)
            }
            if (line.isEmpty()) {
                if (data.isNotEmpty()) return data.toString()
                continue
            }
            if (!line.startsWith("data:")) {
                // Preserve legacy non-SSE JSON payloads in Chat Completions.
                if (line.isNotBlank() && !line.startsWith(":") &&
                    !line.startsWith("event:") && !line.startsWith("id:") &&
                    !line.startsWith("retry:")) onNonEventLine(line)
                continue
            }
            if (data.isNotEmpty()) data.append('\n')
            val start = if (line.getOrNull(5) == ' ') 6 else 5
            data.append(line, start, line.length)
            // Inspect only this fragment, never copy and parse every growing JSON prefix.
            for (i in start until line.length) {
                val c = line[i]
                when {
                    escaped -> escaped = false
                    quoted && c == '\\' -> escaped = true
                    c == '"' -> quoted = !quoted
                    quoted -> continue
                    c == '{' || c == '[' -> {
                        started = true
                        depth++
                    }
                    c == '}' || c == ']' -> depth--
                }
            }
            if (started && depth == 0 && !quoted) return data.toString()
        }
    }
}
