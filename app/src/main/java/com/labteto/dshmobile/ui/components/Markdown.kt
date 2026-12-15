package com.labteto.dshmobile.ui.components

import com.shenyan.designsystem.components.SyFlatSurface
import com.shenyan.designsystem.components.SyIconButton

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import com.labteto.dshmobile.R
import com.shenyan.designsystem.foundation.SyColors
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import com.labteto.dshmobile.ui.theme.DshTheme

val LocalFileOpener = staticCompositionLocalOf<((String) -> Unit)?> { null }

/**
 * Block-level Markdown renderer: fenced code blocks, #-#### headings, bullet and
 * ordered lists, blockquotes, and paragraphs with inline **bold**, *italic*,
 * `code` chips and [links](https://example.com). Pipe tables render as scrollable grids.
 */
@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    allowCodeCopy: Boolean = true,
    bodyStyle: TextStyle = SyType.mdBody,
    preserveSoftLineBreaks: Boolean = false,
    streaming: Boolean = false,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val streamingCache = remember { StreamingMarkdownBlockCache() }
    val blocks = remember(text, streaming) {
        if (streaming) streamingCache.parse(text) else parseMarkdown(text)
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MdBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> SyType.mdH1
                        2 -> SyType.mdH2
                        3 -> SyType.mdH3
                        else -> SyType.mdH4
                    }
                    InlineMarkdown(
                        block.text, style.copy(color = colors.text),
                        Modifier.padding(top = 10.dp).semantics { heading() },
                    )
                }
                is MdBlock.Paragraph -> InlineMarkdown(
                    markdownParagraphDisplayText(block.lines, preserveSoftLineBreaks),
                    bodyStyle.copy(color = colors.text),
                    Modifier.fillMaxWidth(),
                )
                is MdBlock.MdList -> MdListBlock(block, bodyStyle)
                is MdBlock.Blockquote -> MdBlockquote(block, bodyStyle)
                is MdBlock.Code -> CodeBlock(block.lang, block.code, allowCopy = allowCodeCopy)
                is MdBlock.Table -> MarkdownTable(block)
            }
        }
    }
}

/** The chat surface respects authored dialogue line breaks; technical Markdown keeps CommonMark folding. */
internal fun markdownParagraphDisplayText(lines: List<String>, preserveSoftLineBreaks: Boolean): String =
    lines.joinToString(if (preserveSoftLineBreaks) "\n" else " ")

// ---- Parser (deterministic, line-based) ------------------------------------

private val HEADING_REGEX = Regex("^(#{1,4})\\s+(.*)$")
private val ORDERED_REGEX = Regex("^\\d+\\.\\s+")
private val TABLE_SEPARATOR_CELL_REGEX = Regex("^:?-{3,}:?$")

internal enum class TableAlignment { START, CENTER, END }

internal sealed interface MdBlock {
    data class Paragraph(val lines: List<String>) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class MdList(
        val items: List<String>,
        val ordered: Boolean,
        val levels: List<Int> = emptyList(),
        val numbered: List<Boolean> = emptyList(),
    ) : MdBlock
    data class Blockquote(val lines: List<String>) : MdBlock
    data class Code(val lang: String?, val code: String) : MdBlock
    data class Table(
        val header: List<String>,
        val rows: List<List<String>>,
        val alignments: List<TableAlignment>,
    ) : MdBlock
}

/**
 * A stream changes on every published chunk. Commit only complete block groups ending at
 * blank lines outside fenced code. All undecided content keeps using the authoritative parser,
 * so an open fence, growing table or partial list has exactly the old prefix rendering.
 * When the stream is replaced/truncated, discard the cache rather than project stale content.
 */
internal class StreamingMarkdownBlockCache {
    private var previousText = ""
    private var stableLength = 0
    private val stableBlocks = ArrayList<MdBlock>()

    fun parse(source: String): List<MdBlock> {
        val text = source.replace("\r\n", "\n")
        if (!text.startsWith(previousText)) {
            stableLength = 0
            stableBlocks.clear()
        }
        val tail = text.substring(stableLength)
        val cut = stableMarkdownCut(tail)
        if (cut > 0) {
            stableBlocks.addAll(parseMarkdown(tail.substring(0, cut)))
            stableLength += cut
        }
        previousText = text
        val changing = parseMarkdown(text.substring(stableLength))
        return if (stableBlocks.isEmpty()) changing else stableBlocks + changing
    }

    private fun stableMarkdownCut(text: String): Int {
        var lineStart = 0
        var inFence = false
        var lastSafe = 0
        while (lineStart < text.length) {
            val lineEnd = text.indexOf('\n', lineStart)
            if (lineEnd < 0) break
            val line = text.substring(lineStart, lineEnd).trimStart()
            if (line.startsWith("```")) inFence = !inFence
            if (!inFence && line.isBlank()) lastSafe = lineEnd + 1
            lineStart = lineEnd + 1
        }
        return lastSafe
    }
}

internal fun parseMarkdown(markdown: String): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    val lines = markdown.replace("\r\n", "\n").split("\n")
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trimStart()
        when {
            trimmed.startsWith("```") -> {
                val lang = trimmed.removePrefix("```").trim().ifEmpty { null }
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                    code.append(lines[i]).append('\n')
                    i++
                }
                i++ // skip closing fence
                blocks += MdBlock.Code(lang, code.toString().trimEnd('\n'))
            }
            HEADING_REGEX.matches(trimmed) -> {
                val match = checkNotNull(HEADING_REGEX.matchEntire(trimmed))
                val level = match.groupValues[1].length
                val text = match.groupValues[2].trim().trimEnd('#').trim()
                blocks += MdBlock.Heading(level, text)
                i++
            }
            isMarkdownListItem(trimmed) -> {
                val items = mutableListOf<String>()
                val levels = mutableListOf<Int>()
                val numbered = mutableListOf<Boolean>()
                while (i < lines.size) {
                    val source = lines[i]
                    val item = source.trimStart()
                    if (!isMarkdownListItem(item)) break
                    val isNumbered = ORDERED_REGEX.containsMatchIn(item)
                    numbered += isNumbered
                    levels += ((source.length - item.length) / 2).coerceIn(0, 6)
                    items += if (isNumbered) ORDERED_REGEX.replace(item, "").trim()
                        else item.drop(2).trim()
                    i++
                }
                blocks += MdBlock.MdList(items, numbered.firstOrNull() == true, levels, numbered)
            }
            trimmed.startsWith(">") -> {
                val quote = mutableListOf<String>()
                while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                    quote += lines[i].trim().removePrefix(">").trim()
                    i++
                }
                blocks += MdBlock.Blockquote(quote)
            }
            isMarkdownTableStart(lines, i) -> {
                val header = splitTableRow(lines[i])
                val alignments = parseTableAlignments(lines[i + 1], header.size)
                val rows = mutableListOf<List<String>>()
                i += 2
                while (i < lines.size && isMarkdownTableRow(lines[i])) {
                    val cells = splitTableRow(lines[i])
                    rows += List(header.size) { column -> cells.getOrElse(column) { "" } }
                    i++
                }
                blocks += MdBlock.Table(header, rows, alignments)
            }
            line.isBlank() -> i++
            else -> {
                val para = mutableListOf(line)
                i++
                while (i < lines.size && lines[i].isNotBlank() && !isSpecialLine(lines[i]) &&
                    !isMarkdownTableStart(lines, i)) {
                    para += lines[i]
                    i++
                }
                blocks += MdBlock.Paragraph(para)
            }
        }
    }
    return blocks
}

private fun isMarkdownListItem(text: String): Boolean =
    text.startsWith("- ") || text.startsWith("* ") || text.startsWith("+ ") ||
        ORDERED_REGEX.containsMatchIn(text)

private fun isSpecialLine(line: String): Boolean {
    val trimmed = line.trimStart()
    return trimmed.startsWith("```") ||
        HEADING_REGEX.matches(trimmed) ||
        isMarkdownListItem(trimmed) ||
        trimmed.startsWith(">") ||
        trimmed.startsWith("|")
}

private fun isMarkdownTableStart(lines: List<String>, index: Int): Boolean =
    index + 1 < lines.size &&
        isMarkdownTableRow(lines[index]) &&
        isTableSeparator(lines[index + 1]) &&
        splitTableRow(lines[index]).size == splitTableRow(lines[index + 1]).size

/** A table row can omit its outside pipes; escaped and backtick pipes are not delimiters. */
private fun isMarkdownTableRow(line: String): Boolean =
    line.trimStart().startsWith("|") || splitTableRow(line).size > 1

/** A separator cell is at least three dashes with optional leading/trailing alignment colons. */
internal fun isTableSeparator(line: String): Boolean {
    if (!isMarkdownTableRow(line)) return false
    val cells = splitTableRow(line)
    return cells.isNotEmpty() && cells.all { TABLE_SEPARATOR_CELL_REGEX.matches(it.trim()) }
}

internal fun parseTableAlignments(line: String, columns: Int): List<TableAlignment> {
    val cells = splitTableRow(line)
    return List(columns) { index ->
        val cell = cells.getOrElse(index) { "" }.trim()
        when {
            cell.startsWith(":") && cell.endsWith(":") -> TableAlignment.CENTER
            cell.endsWith(":") -> TableAlignment.END
            else -> TableAlignment.START
        }
    }
}

/**
 * Split one pipe row while respecting escaped pipes and pipes inside inline code.
 * Outer pipes are syntax and are not returned as empty cells.
 */
internal fun splitTableRow(line: String): List<String> {
    val source = line.trim().removePrefix("|").removeSuffix("|")
    val cells = mutableListOf<String>()
    val current = StringBuilder()
    var escaped = false
    var inCode = false
    source.forEachIndexed { index, char ->
        when {
            escaped -> {
                current.append(char)
                escaped = false
            }
            // CommonMark only escapes ASCII punctuation. Ordinary technical paths such as
            // C:\Users\name must retain their literal backslash characters.
            char == '\\' -> {
                val next = source.getOrNull(index + 1)
                if (next == '|' || next == '`') {
                    escaped = true
                } else {
                    current.append(char)
                }
            }
            char == '`' -> {
                inCode = !inCode
                current.append(char)
            }
            char == '|' && !inCode -> {
                cells += current.toString().trim()
                current.clear()
            }
            else -> current.append(char)
        }
    }
    if (escaped) current.append('\\')
    cells += current.toString().trim()
    return cells
}

// ---- Inline rendering ------------------------------------------------------

private sealed interface InlineSegment {
    data class Plain(val text: String) : InlineSegment
    data class Bold(val text: String) : InlineSegment
    data class Italic(val text: String) : InlineSegment
    data class Strikethrough(val text: String) : InlineSegment
    data class Code(val text: String) : InlineSegment
    data class Link(val text: String, val url: String) : InlineSegment
}

private fun parseInlineSegments(text: String): List<InlineSegment> {
    val segments = mutableListOf<InlineSegment>()
    val sb = StringBuilder()
    var i = 0
    fun flush() {
        if (sb.isNotEmpty()) {
            segments += InlineSegment.Plain(sb.toString())
            sb.clear()
        }
    }
    while (i < text.length) {
        when {
            text.startsWith("`", i) -> {
                val end = text.indexOf('`', i + 1)
                if (end != -1) {
                    flush()
                    segments += InlineSegment.Code(text.substring(i + 1, end))
                    i = end + 1
                } else {
                    sb.append(text[i]); i++
                }
            }
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end != -1) {
                    flush()
                    segments += InlineSegment.Bold(text.substring(i + 2, end))
                    i = end + 2
                } else {
                    sb.append(text[i]); i++
                }
            }
            text.startsWith("~~", i) -> {
                val end = text.indexOf("~~", i + 2)
                if (end != -1) {
                    flush()
                    segments += InlineSegment.Strikethrough(text.substring(i + 2, end))
                    i = end + 2
                } else {
                    sb.append(text[i]); i++
                }
            }
            text.startsWith("*", i) -> {
                val end = text.indexOf("*", i + 1)
                if (end != -1) {
                    flush()
                    segments += InlineSegment.Italic(text.substring(i + 1, end))
                    i = end + 1
                } else {
                    sb.append(text[i]); i++
                }
            }
            text.startsWith("[", i) -> {
                val close = text.indexOf("](", i + 1)
                if (close != -1) {
                    val end = text.indexOf(')', close + 2)
                    if (end != -1) {
                        flush()
                        segments += InlineSegment.Link(text.substring(i + 1, close), text.substring(close + 2, end))
                        i = end + 1
                    } else {
                        sb.append(text[i]); i++
                    }
                } else {
                    sb.append(text[i]); i++
                }
            }
            else -> {
                sb.append(text[i]); i++
            }
        }
    }
    flush()
    return segments
}

/** Renders one line of markdown with bold/italic/code/link spans. */
@Composable
private fun InlineMarkdown(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val effectiveStyle = style.withReadingWeight()
    val codeStyle = effectiveStyle.copy(
        fontFamily = SyType.codeFont,
        color = colors.text,
    )
    val openFile = LocalFileOpener.current
    val uriHandler by rememberUpdatedState(LocalUriHandler.current)
    val result = remember(text, codeStyle, colors, openFile) {
        buildInlineContent(text, codeStyle, colors, openFile != null) { target ->
            if (target.web) runCatching { uriHandler.openUri(target.value) }
            else openFile?.invoke(target.value)
        }
    }
    // Plain paragraphs are readable text, not a single misleading click target.
    BasicText(result, modifier = modifier, style = effectiveStyle)
}

private fun buildInlineContent(
    text: String,
    codeStyle: TextStyle,
    colors: SyColors,
    localLinksAvailable: Boolean,
    onLink: (MarkdownLinkTarget) -> Unit,
): AnnotatedString {
    val builder = AnnotatedString.Builder()
    parseInlineSegments(text).forEach { segment ->
        when (segment) {
            is InlineSegment.Plain -> builder.append(segment.text)
            is InlineSegment.Bold -> builder.withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(segment.text) }
            is InlineSegment.Italic -> builder.withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(segment.text) }
            is InlineSegment.Strikethrough -> builder.withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(segment.text) }
            is InlineSegment.Code -> builder.withStyle(
                SpanStyle(fontFamily = codeStyle.fontFamily, color = codeStyle.color, background = colors.materialL1),
            ) { append(segment.text) }
            is InlineSegment.Link -> {
                val target = markdownLinkTarget(segment.url)
                if (target == null || (!target.web && !localLinksAvailable) || segment.text.isBlank()) {
                    builder.append(segment.text)
                } else {
                    builder.pushLink(LinkAnnotation.Clickable(
                        tag = segment.url, linkInteractionListener = { onLink(target) },
                    ))
                    builder.withStyle(SpanStyle(color = colors.linkInk, textDecoration = TextDecoration.Underline)) {
                        append(segment.text)
                    }
                    builder.pop()
                }
            }
        }
    }
    return builder.toAnnotatedString()
}

// ---- Block renderers --------------------------------------------------------

@Composable
private fun MdListBlock(block: MdBlock.MdList, bodyStyle: TextStyle) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val counters = IntArray(7)
    Column(Modifier.fillMaxWidth().padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        block.items.forEachIndexed { index, item ->
            val level = block.levels.getOrElse(index) { 0 }.coerceIn(0, 6)
            val ordered = block.numbered.getOrElse(index) { block.ordered }
            val marker = if (ordered) {
                counters[level]++
                for (next in level + 1 until counters.size) counters[next] = 0
                "${counters[level]}."
            } else "•"
            Row(
                Modifier.fillMaxWidth().padding(start = (level * 15).dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    marker,
                    style = bodyStyle.withReadingWeight().copy(color = colors.textSecondary),
                    textAlign = if (ordered) TextAlign.End else TextAlign.Start,
                    softWrap = false,
                    modifier = Modifier.widthIn(min = if (ordered) 28.dp else 18.dp),
                )
                Spacer(Modifier.width(6.dp))
                InlineMarkdown(item, bodyStyle.copy(color = colors.text), Modifier.weight(1f))
            }
        }
    }
}

private val CODE_SYNTAX_TOKENS = Regex(
    """//[^\n]*|#[^\n]*|"[^"\n]*"|'[^'\n]*'|\b(?:fun|val|var|class|object|interface|data|sealed|return|if|else|when|for|while|try|catch|import|package|private|public|internal|override|suspend|const|let|def|from|async|await|function|true|false|null|None|True|False)\b""",
)

internal fun highlightedCode(code: String, language: String?, colors: SyColors): AnnotatedString {
    val supported = setOf("kotlin", "kt", "java", "python", "py", "javascript", "js", "typescript", "ts")
    val normalizedLanguage = language?.trim()?.lowercase().orEmpty()
    if (normalizedLanguage !in supported || code.length > 20_000) return AnnotatedString(code)
    val builder = AnnotatedString.Builder(code)
    CODE_SYNTAX_TOKENS.findAll(code).forEach { match ->
        val token = match.value
        val tint = when {
            token.startsWith("//") || token.startsWith("#") -> colors.textSecondary
            token.firstOrNull() == '"' || token.startsWith("'") -> colors.warningInk
            else -> colors.primary
        }
        builder.addStyle(SpanStyle(color = tint), match.range.first, match.range.last + 1)
    }
    return builder.toAnnotatedString()
}

internal enum class MarkdownCalloutKind { QUOTE, NOTE, IMPORTANT, WARNING, TIP }

internal fun markdownCalloutKind(lines: List<String>): MarkdownCalloutKind = when (
    lines.firstOrNull()?.trim()?.uppercase()
) {
    "[!NOTE]" -> MarkdownCalloutKind.NOTE
    "[!IMPORTANT]" -> MarkdownCalloutKind.IMPORTANT
    "[!WARNING]", "[!CAUTION]" -> MarkdownCalloutKind.WARNING
    "[!TIP]" -> MarkdownCalloutKind.TIP
    else -> MarkdownCalloutKind.QUOTE
}

@Composable
private fun MdBlockquote(block: MdBlock.Blockquote, bodyStyle: TextStyle) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val kind = remember(block.lines) { markdownCalloutKind(block.lines) }
    val title = when (kind) {
        MarkdownCalloutKind.NOTE -> stringResource(R.string.markdown_callout_note)
        MarkdownCalloutKind.IMPORTANT -> stringResource(R.string.markdown_callout_important)
        MarkdownCalloutKind.WARNING -> stringResource(R.string.markdown_callout_warning)
        MarkdownCalloutKind.TIP -> stringResource(R.string.markdown_callout_tip)
        MarkdownCalloutKind.QUOTE -> null
    }
    val stripeColor = when (kind) {
        MarkdownCalloutKind.WARNING -> colors.warning
        MarkdownCalloutKind.IMPORTANT -> colors.primary
        else -> colors.textSecondary
    }
    val content = if (title != null) block.lines.drop(1) else block.lines
    Row(
        Modifier
            .fillMaxWidth()
            .clip(SyShapes.block)
            .background(colors.materialL3)
            .height(IntrinsicSize.Min)
            .padding(vertical = 10.dp, horizontal = 12.dp),
    ) {
        Box(
            Modifier
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(stripeColor),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (title != null) Text(
                title,
                style = SyType.mdSmall.withReadingWeight().copy(fontWeight = FontWeight.SemiBold),
                color = if (kind == MarkdownCalloutKind.WARNING) colors.warningInk
                    else if (kind == MarkdownCalloutKind.IMPORTANT) colors.primary
                    else colors.text,
            )
            content.forEach { line ->
                InlineMarkdown(
                    line,
                    bodyStyle.copy(color = colors.text),
                    Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun MarkdownTable(block: MdBlock.Table) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val allRows = listOf(block.header) + block.rows
    val scale = LocalDensity.current.fontScale.coerceIn(1f, 2f)
    val widths = remember(block, scale) {
        block.header.indices.map { column ->
            val maxUnits = allRows.maxOfOrNull { row ->
                row.getOrElse(column) { "" }.sumOf { char -> if (char.code > 0x7f) 2 else 1 }
            } ?: 0
            (maxUnits * 7 * scale + 28).coerceIn(96f * scale, 240f * scale).dp
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .clip(SyShapes.block)
            .border(1.dp, colors.border, SyShapes.block),
    ) {
        fun textAlign(column: Int): TextAlign = when (block.alignments.getOrElse(column) { TableAlignment.START }) {
            TableAlignment.START -> TextAlign.Start
            TableAlignment.CENTER -> TextAlign.Center
            TableAlignment.END -> TextAlign.End
        }

        Row(Modifier.background(colors.materialL3)) {
            block.header.forEachIndexed { column, cell ->
                InlineMarkdown(
                    cell,
                    SyType.mdSmall.copy(
                        color = colors.text,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = textAlign(column),
                    ),
                    Modifier
                        .width(widths[column])
                        .border(0.5.dp, colors.border)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
        }
        block.rows.forEach { row ->
            Row {
                block.header.indices.forEach { column ->
                    InlineMarkdown(
                        row.getOrElse(column) { "" },
                        SyType.mdSmall.copy(
                            color = colors.text,
                            textAlign = textAlign(column),
                        ),
                        Modifier
                            .width(widths[column])
                            .border(0.5.dp, colors.border)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

/** Fenced code block with a sticky banner (lang · copy) and a mono pre. */
@Composable
private fun CodeBlock(
    lang: String?,
    code: String,
    modifier: Modifier = Modifier,
    allowCopy: Boolean = true,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val clipboard = LocalClipboardManager.current
    val styledCode = remember(code, lang, colors) { highlightedCode(code, lang, colors) }
    var copied by remember(code) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }
    SyFlatSurface(
        modifier = modifier.fillMaxWidth(),
        shape = SyShapes.block,
        color = colors.materialL2,
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.border),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.materialL1)
                    .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    lang ?: stringResource(R.string.markdown_code_language),
                    style = SyType.caption11Strong.withReadingWeight().copy(fontFamily = SyType.codeFont),
                    color = colors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                if (allowCopy) {
                    SyIconButton(
                        icon = if (copied) FeatherIcons.Check else FeatherIcons.Copy,
                        contentDescription = stringResource(
                            if (copied) R.string.chat_copy_success else R.string.markdown_copy_code,
                        ),
                        onClick = {
                            clipboard.setText(AnnotatedString(code))
                            copied = true
                        },
                        tint = colors.textSecondary,
                        iconSize = 18.dp,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    styledCode,
                    style = SyType.mdCode.withReadingWeight(),
                    color = colors.text,
                    softWrap = false,
                )
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun MarkdownTextPreview() {
    DshTheme {
        MarkdownText(
            text = """
                # Heading

                A paragraph with **bold**, *italic* and `inline code` plus a [link](https://example.com).

                - first item
                - second item

                1. ordered one
                2. ordered two

                > A quoted thought.

                ```kotlin
                val answer = 42
                ```

                | col a | col b |
                | ----- | ----- |
                | 1     | 2     |
            """.trimIndent(),
            modifier = Modifier.padding(16.dp),
        )
    }
}

internal data class MarkdownLinkTarget(val value: String, val web: Boolean)

/** Only expose links we can route through the same web or local preview handlers. */
internal fun markdownLinkTarget(value: String): MarkdownLinkTarget? {
    if (value.startsWith("https://") || value.startsWith("http://")) {
        return MarkdownLinkTarget(value, web = true)
    }
    return localPreviewPath(value)?.takeIf { it.isNotBlank() }?.let { MarkdownLinkTarget(it, web = false) }
}

private fun localPreviewPath(value: String): String? {
    val raw = value.trim().removeSurrounding("<", ">")
    if (raw.isEmpty() || raw.startsWith('#')) return null
    if (raw.startsWith("file://")) return runCatching { java.net.URI(raw).takeIf { it.rawAuthority.isNullOrEmpty() }?.path }.getOrNull()
    if (Regex("^[A-Za-z]:[/\\\\]").containsMatchIn(raw)) return raw
    if (Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(raw)) return null
    return raw.substringBefore('#')
}
