package com.example.albumassistant.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal data class MarkdownListItem(
    val indentLevel: Int,
    val text: String
)

internal sealed class MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock()
    data class Paragraph(val text: String) : MarkdownBlock()
    data class BulletList(val items: List<MarkdownListItem>) : MarkdownBlock()
    data class OrderedList(val items: List<Pair<String, String>>) : MarkdownBlock()
    data class Quote(val text: String) : MarkdownBlock()
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock()
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock()
    data object Divider : MarkdownBlock()
}

internal sealed class InlineSpan {
    data class Plain(val text: String) : InlineSpan()
    data class Bold(val text: String) : InlineSpan()
    data class Italic(val text: String) : InlineSpan()
    data class BoldItalic(val text: String) : InlineSpan()
    data class Strike(val text: String) : InlineSpan()
    data class Code(val text: String) : InlineSpan()
    data class Link(val label: String, val url: String) : InlineSpan()
}

private val HEADING_REGEX = Regex("""^\s{0,3}(#{1,6})\s+(.+?)\s*#*\s*$""")
private val BULLET_REGEX = Regex("""^(\s*)([-*+•])\s+(.+)$""")
private val ORDERED_REGEX = Regex("""^\s*(\d+[.)])\s+(.+)$""")
private val DIVIDER_REGEX = Regex("""^\s*([-*_])\s*\1\s*\1[\s\-*_]*$""")
private val TABLE_SEP_REGEX = Regex("""^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)+\|?\s*$""")

/**
 * 纯 Kotlin Markdown 块级解析器（容错 LLM 不完整围栏、表格、嵌套列表、标题、引用与分割线）。
 */
internal fun parseMarkdownBlocks(raw: String): List<MarkdownBlock> {
    if (raw.isBlank()) return emptyList()
    val lines = raw.replace("\r\n", "\n").replace("\r", "\n").split("\n")
    val blocks = mutableListOf<MarkdownBlock>()
    var i = 0

    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        if (trimmed.isEmpty()) {
            i++
            continue
        }

        // 1. Fenced code block ```lang
        if (trimmed.startsWith("```")) {
            val lang = trimmed.removePrefix("```").trim().take(24)
            i++
            val codeLines = mutableListOf<String>()
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                codeLines.add(lines[i])
                i++
            }
            if (i < lines.size && lines[i].trim().startsWith("```")) i++
            blocks.add(MarkdownBlock.CodeBlock(language = lang, code = codeLines.joinToString("\n")))
            continue
        }

        // 2. Horizontal rule (must check before bullet list so `---` / `***` isn't treated as list)
        if (DIVIDER_REGEX.matches(line)) {
            blocks.add(MarkdownBlock.Divider)
            i++
            continue
        }

        // 3. Heading
        val headingMatch = HEADING_REGEX.matchEntire(line)
        if (headingMatch != null) {
            val level = headingMatch.groupValues[1].length.coerceIn(1, 4)
            val content = headingMatch.groupValues[2].trim()
            blocks.add(MarkdownBlock.Heading(level = level, text = content))
            i++
            continue
        }

        // 4. Markdown Table (header row + separator row)
        if (i + 1 < lines.size && line.contains('|') && TABLE_SEP_REGEX.matches(lines[i + 1])) {
            val headers = splitTableRow(line)
            if (headers.size >= 2) {
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size) {
                    val rowLine = lines[i]
                    if (rowLine.isBlank() || !rowLine.contains('|')) break
                    val cells = splitTableRow(rowLine)
                    if (cells.isEmpty()) break
                    val normalized = List(headers.size) { idx -> cells.getOrElse(idx) { "" } }
                    rows.add(normalized)
                    i++
                }
                blocks.add(MarkdownBlock.Table(headers = headers, rows = rows))
                continue
            }
        }

        // 5. Blockquote
        if (trimmed.startsWith(">")) {
            val quoteLines = mutableListOf<String>()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                quoteLines.add(lines[i].trim().removePrefix(">").trimStart())
                i++
            }
            blocks.add(MarkdownBlock.Quote(quoteLines.joinToString("\n")))
            continue
        }

        // 6. Unordered bullet list
        val firstBullet = BULLET_REGEX.matchEntire(line)
        if (firstBullet != null) {
            val items = mutableListOf<MarkdownListItem>()
            while (i < lines.size) {
                val m = BULLET_REGEX.matchEntire(lines[i]) ?: break
                val indent = (m.groupValues[1].replace("\t", "  ").length / 2).coerceIn(0, 2)
                items.add(MarkdownListItem(indentLevel = indent, text = m.groupValues[3].trim()))
                i++
            }
            blocks.add(MarkdownBlock.BulletList(items))
            continue
        }

        // 7. Ordered list
        val firstOrdered = ORDERED_REGEX.matchEntire(line)
        if (firstOrdered != null) {
            val items = mutableListOf<Pair<String, String>>()
            while (i < lines.size) {
                val m = ORDERED_REGEX.matchEntire(lines[i]) ?: break
                items.add(m.groupValues[1] to m.groupValues[2].trim())
                i++
            }
            blocks.add(MarkdownBlock.OrderedList(items))
            continue
        }

        // 8. Paragraph (collect contiguous plain lines until next block syntax)
        val paraLines = mutableListOf<String>()
        while (i < lines.size) {
            val cur = lines[i]
            val curTrim = cur.trim()
            if (curTrim.isEmpty()) break
            if (curTrim.startsWith("```") ||
                curTrim.startsWith(">") ||
                DIVIDER_REGEX.matches(cur) ||
                HEADING_REGEX.matches(cur) ||
                BULLET_REGEX.matches(cur) ||
                ORDERED_REGEX.matches(cur) ||
                (i + 1 < lines.size && cur.contains('|') && TABLE_SEP_REGEX.matches(lines[i + 1]))
            ) {
                break
            }
            paraLines.add(cur)
            i++
        }
        if (paraLines.isNotEmpty()) {
            blocks.add(MarkdownBlock.Paragraph(paraLines.joinToString("\n")))
        } else {
            blocks.add(MarkdownBlock.Paragraph(line))
            i++
        }
    }

    return blocks
}

private fun splitTableRow(line: String): List<String> {
    var s = line.trim()
    if (s.startsWith("|")) s = s.substring(1)
    if (s.endsWith("|")) s = s.dropLast(1)
    return s.split("|").map { it.trim() }
}

/**
 * 纯 Kotlin 行内 Markdown 词法解析器：
 * 支持 `code`、[label](url)、***bold italic***、**bold**、__bold__、~~strike~~、*italic*；
 * 刻意不对单词内部的下划线（如 `blue_eyes`、`/DCIM/img_001.jxl`）误判斜体。
 */
internal fun parseInlineMarkdown(text: String): List<InlineSpan> {
    if (text.isEmpty()) return emptyList()
    val spans = mutableListOf<InlineSpan>()
    val plainBuf = StringBuilder()
    var i = 0
    val n = text.length

    fun flushPlain() {
        if (plainBuf.isNotEmpty()) {
            spans.add(InlineSpan.Plain(plainBuf.toString()))
            plainBuf.clear()
        }
    }

    while (i < n) {
        val ch = text[i]

        // Escaped markdown punctuation \* \` \[ etc.
        if (ch == '\\' && i + 1 < n && text[i + 1] in "\\`*_{}[]()#+-.!|~") {
            plainBuf.append(text[i + 1])
            i += 2
            continue
        }

        // Inline code `...`
        if (ch == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i + 1) {
                flushPlain()
                spans.add(InlineSpan.Code(text.substring(i + 1, end)))
                i = end + 1
                continue
            }
        }

        // Link [label](url)
        if (ch == '[') {
            val closeBracket = text.indexOf(']', i + 1)
            if (closeBracket > i + 1 && closeBracket + 1 < n && text[closeBracket + 1] == '(') {
                val closeParen = text.indexOf(')', closeBracket + 2)
                if (closeParen > closeBracket + 2) {
                    flushPlain()
                    val label = text.substring(i + 1, closeBracket)
                    val url = text.substring(closeBracket + 2, closeParen)
                    spans.add(InlineSpan.Link(label, url))
                    i = closeParen + 1
                    continue
                }
            }
        }

        // Bold + Italic ***...***
        if (text.startsWith("***", i)) {
            val end = text.indexOf("***", i + 3)
            if (end > i + 3) {
                flushPlain()
                spans.add(InlineSpan.BoldItalic(text.substring(i + 3, end)))
                i = end + 3
                continue
            }
        }

        // Bold **...**
        if (text.startsWith("**", i)) {
            val end = text.indexOf("**", i + 2)
            if (end > i + 2) {
                flushPlain()
                spans.add(InlineSpan.Bold(text.substring(i + 2, end)))
                i = end + 2
                continue
            }
        }

        // Bold __...__ (only when not inside snake_case identifier)
        if (text.startsWith("__", i) && (i == 0 || !text[i - 1].isLetterOrDigit())) {
            val end = text.indexOf("__", i + 2)
            if (end > i + 2 && (end + 2 >= n || !text[end + 2].isLetterOrDigit())) {
                flushPlain()
                spans.add(InlineSpan.Bold(text.substring(i + 2, end)))
                i = end + 2
                continue
            }
        }

        // Strikethrough ~~...~~
        if (text.startsWith("~~", i)) {
            val end = text.indexOf("~~", i + 2)
            if (end > i + 2) {
                flushPlain()
                spans.add(InlineSpan.Strike(text.substring(i + 2, end)))
                i = end + 2
                continue
            }
        }

        // Italic *...* (must not be followed by whitespace and not another '*')
        if (ch == '*' && i + 1 < n && text[i + 1] != ' ' && text[i + 1] != '*') {
            val end = text.indexOf('*', i + 1)
            if (end > i + 1 && text[end - 1] != ' ') {
                flushPlain()
                spans.add(InlineSpan.Italic(text.substring(i + 1, end)))
                i = end + 1
                continue
            }
        }

        plainBuf.append(ch)
        i++
    }

    flushPlain()
    return spans
}

@Composable
private fun rememberInlineAnnotatedString(
    text: String,
    baseColor: Color,
    codeBg: Color,
    codeFg: Color,
    linkColor: Color
): AnnotatedString {
    return remember(text, baseColor, codeBg, codeFg, linkColor) {
        val spans = parseInlineMarkdown(text)
        buildAnnotatedString {
            spans.forEach { span ->
                when (span) {
                    is InlineSpan.Plain -> append(span.text)
                    is InlineSpan.Bold -> {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                        append(span.text)
                        pop()
                    }
                    is InlineSpan.Italic -> {
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                        append(span.text)
                        pop()
                    }
                    is InlineSpan.BoldItalic -> {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic))
                        append(span.text)
                        pop()
                    }
                    is InlineSpan.Strike -> {
                        pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = baseColor.copy(alpha = 0.65f)))
                        append(span.text)
                        pop()
                    }
                    is InlineSpan.Code -> {
                        pushStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                background = codeBg,
                                color = codeFg,
                                fontSize = 13.sp
                            )
                        )
                        append(" ${span.text} ")
                        pop()
                    }
                    is InlineSpan.Link -> {
                        pushStyle(
                            SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline,
                                fontWeight = FontWeight.Medium
                            )
                        )
                        append(span.label)
                        pop()
                    }
                }
            }
        }
    }
}

/**
 * 原生 Jetpack Compose Markdown 富文本消息渲染器（供 AI 相册助手使用）：
 * - 兼容标题、加粗/斜体/删除线、行内代码、围栏代码块（带复制按钮）、表格（可横滑不挤压）、无序/有序列表、引用块与分割线；
 * - 全文包裹 SelectionContainer 支持长按选中复制；
 * - 全程零颜色插值延迟，深浅色主题切换 0ms 同帧同步。
 */
@Composable
fun MarkdownMessageText(
    markdown: String,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val codeFg = MaterialTheme.colorScheme.primary
    val linkColor = MaterialTheme.colorScheme.primary
    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(
        lineHeight = 22.sp,
        color = textColor
    )

    if (blocks.isEmpty()) {
        Text(text = markdown, style = bodyStyle, modifier = modifier)
        return
    }

    SelectionContainer(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.Heading -> {
                        val headingStyle: TextStyle = when (block.level) {
                            1 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = textColor)
                            2 -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, color = textColor)
                            3 -> MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold, color = textColor)
                            else -> MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, color = textColor)
                        }
                        val annotated = rememberInlineAnnotatedString(block.text, textColor, codeBg, codeFg, linkColor)
                        Text(
                            text = annotated,
                            style = headingStyle,
                            modifier = Modifier.padding(top = if (block.level <= 2) 4.dp else 2.dp)
                        )
                    }

                    is MarkdownBlock.Paragraph -> {
                        val annotated = rememberInlineAnnotatedString(block.text, textColor, codeBg, codeFg, linkColor)
                        Text(text = annotated, style = bodyStyle)
                    }

                    is MarkdownBlock.BulletList -> {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            block.items.forEach { item ->
                                val annotated = rememberInlineAnnotatedString(item.text, textColor, codeBg, codeFg, linkColor)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = (item.indentLevel * 14).dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = if (item.indentLevel == 0) "•" else "◦",
                                        style = bodyStyle.copy(
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        modifier = Modifier.width(16.dp)
                                    )
                                    Text(
                                        text = annotated,
                                        style = bodyStyle,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    is MarkdownBlock.OrderedList -> {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            block.items.forEach { (marker, itemText) ->
                                val annotated = rememberInlineAnnotatedString(itemText, textColor, codeBg, codeFg, linkColor)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = marker,
                                        style = bodyStyle.copy(
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        modifier = Modifier.widthIn(min = 22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = annotated,
                                        style = bodyStyle,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    is MarkdownBlock.Quote -> {
                        val annotated = rememberInlineAnnotatedString(block.text, textColor.copy(alpha = 0.88f), codeBg, codeFg, linkColor)
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .fillMaxHeight()
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                                Text(
                                    text = annotated,
                                    style = bodyStyle.copy(color = textColor.copy(alpha = 0.88f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    is MarkdownBlock.CodeBlock -> {
                        MarkdownCodeBlockCard(language = block.language, code = block.code)
                    }

                    is MarkdownBlock.Table -> {
                        MarkdownTableCard(
                            headers = block.headers,
                            rows = block.rows,
                            textColor = textColor,
                            codeBg = codeBg,
                            codeFg = codeFg,
                            linkColor = linkColor
                        )
                    }

                    MarkdownBlock.Divider -> {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 2.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownCodeBlockCard(language: String, code: String) {
    val clipboardManager = LocalClipboardManager.current
    var copied by remember(code) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = language.ifBlank { "code" },
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(code))
                        copied = true
                    },
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Transparent
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                            contentDescription = "复制代码",
                            modifier = Modifier.size(13.dp),
                            tint = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (copied) "已复制" else "复制",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    text = code,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 19.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun MarkdownTableCard(
    headers: List<String>,
    rows: List<List<String>>,
    textColor: Color,
    codeBg: Color,
    codeFg: Color,
    linkColor: Color
) {
    val colWidths = remember(headers, rows) {
        headers.indices.map { col ->
            val maxWeight = maxOf(
                displayTextWeight(headers[col]),
                rows.maxOfOrNull { r -> displayTextWeight(r.getOrElse(col) { "" }) } ?: 4
            )
            (maxWeight * 8 + 26).coerceIn(76, 180).dp
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                // Header row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f))
                ) {
                    headers.forEachIndexed { idx, cell ->
                        val annotated = rememberInlineAnnotatedString(cell, textColor, codeBg, codeFg, linkColor)
                        Text(
                            text = annotated,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = textColor
                            ),
                            modifier = Modifier
                                .width(colWidths[idx])
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }
                rows.forEach { row ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        row.forEachIndexed { idx, cell ->
                            val annotated = rememberInlineAnnotatedString(cell, textColor, codeBg, codeFg, linkColor)
                            Text(
                                text = annotated,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    lineHeight = 18.sp,
                                    color = textColor
                                ),
                                modifier = Modifier
                                    .width(colWidths[idx])
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun displayTextWeight(s: String): Int {
    val clean = s.replace("**", "").replace("`", "").trim()
    var weight = 0
    for (ch in clean) {
        weight += if (ch.code > 127) 2 else 1
    }
    return weight.coerceAtLeast(4)
}
