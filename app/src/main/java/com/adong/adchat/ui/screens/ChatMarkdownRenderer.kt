package com.adong.adchat.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adong.adchat.data.ChatCitation
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.markdown.InlinePiece
import com.adong.adchat.ui.markdown.LEGACY_STAR_NAME_MARKS
import com.adong.adchat.ui.markdown.MarkdownTable
import com.adong.adchat.ui.markdown.ReadingSpan
import com.adong.adchat.ui.markdown.backtickRunEnd
import com.adong.adchat.ui.markdown.containsCjkOrFullwidth
import com.adong.adchat.ui.markdown.emphasisSpanAllowed
import com.adong.adchat.ui.markdown.inlineCodeSpanAt
import com.adong.adchat.ui.markdown.isChapterHeading
import com.adong.adchat.ui.markdown.isMarkdownHorizontalRule
import com.adong.adchat.ui.markdown.isSceneBreak
import com.adong.adchat.ui.markdown.joinProseLine
import com.adong.adchat.ui.markdown.linkAt
import com.adong.adchat.ui.markdown.nextPlainEnd
import com.adong.adchat.ui.markdown.parseListItemLine
import com.adong.adchat.ui.markdown.parseMarkdownTableAt
import com.adong.adchat.ui.markdown.readingSpans
import com.adong.adchat.ui.markdown.sanitizeDisplayText
import com.adong.adchat.ui.markdown.shouldSplitProseLine
import com.adong.adchat.ui.markdown.splitInlineImages
import com.adong.adchat.ui.theme.*
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.flow.first

private val CODE_LANGUAGE_REGEX = Regex("[A-Za-z0-9_+.#-]{1,20}")
private val MARKDOWN_HEADING_REGEX = Regex("""^#{1,6}\s+.*""")
private val INLINE_MARKDOWN_TOKENS = LEGACY_STAR_NAME_MARKS + listOf("***", "**", "__", "~~", "`", "*", "_")
private val INLINE_EMPHASIS_TOKENS = setOf("*", "_")

private data class BufferedStreamingText(
    val text: String,
    val animating: Boolean
)

@Composable
private fun rememberBufferedStreamingText(
    messageId: Long,
    content: String,
    streaming: Boolean,
    onAdvanced: () -> Unit
): BufferedStreamingText {
    val motionEnabled = LocalAsterMotionEnabled.current
    if (!motionEnabled) {
        LaunchedEffect(messageId, content, streaming) { if (streaming) onAdvanced() }
        return BufferedStreamingText(text = content, animating = streaming)
    }
    val latestContent by rememberUpdatedState(content)
    val latestOnAdvanced by rememberUpdatedState(onAdvanced)
    var displayed by remember(messageId) { mutableStateOf(if (streaming) "" else content) }
    var animating by remember(messageId) { mutableStateOf(streaming) }

    LaunchedEffect(messageId, streaming) {
        if (streaming) {
            animating = true
            var charBudget = 0f
            while (true) {
                var target = latestContent
                if (!target.startsWith(displayed)) {
                    displayed = target
                    charBudget = 0f
                    if (target.isNotEmpty()) latestOnAdvanced()
                }
                if (target.length <= displayed.length) {
                    // Suspend with zero frame wakeups while waiting for the next network token.
                    charBudget = 0f
                    snapshotFlow { latestContent }.first { it != displayed }
                    continue
                }
                var lastNanos = withFrameNanos { it }
                while (true) {
                    val now = withFrameNanos { it }
                    val dtSec = ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    lastNanos = now
                    val updated = latestContent
                    if (updated !== target) {
                        target = updated
                        if (!target.startsWith(displayed)) {
                            displayed = target
                            charBudget = 0f
                            if (target.isNotEmpty()) latestOnAdvanced()
                            break
                        }
                    }
                    val backlog = target.length - displayed.length
                    if (backlog <= 0) break
                    charBudget += revealCharsPerSecond(backlog, displayed.lastOrNull()) * dtSec
                    val step = charBudget.toInt()
                    if (step > 0) {
                        charBudget -= step
                        val end = advanceCodePoints(target, displayed.length, step)
                        if (end != displayed.length) {
                            displayed = target.substring(0, end)
                            latestOnAdvanced()
                        }
                    }
                }
            }
        } else {
            val initialTarget = latestContent
            if (displayed == initialTarget) {
                animating = false
                return@LaunchedEffect
            }
            if (!initialTarget.startsWith(displayed)) {
                displayed = initialTarget
                animating = false
                return@LaunchedEffect
            }
            animating = true
            var target = initialTarget
            var charBudget = 0f
            var lastNanos = withFrameNanos { it }
            while (displayed != latestContent) {
                val now = withFrameNanos { it }
                val dtSec = ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = now
                val updated = latestContent
                if (updated !== target) {
                    target = updated
                    if (!target.startsWith(displayed)) {
                        displayed = target
                        break
                    }
                }
                val backlog = target.length - displayed.length
                if (backlog <= 0) break
                charBudget += maxOf(revealCharsPerSecond(backlog, null), 260f) * dtSec
                val step = charBudget.toInt().coerceAtLeast(1)
                charBudget = (charBudget - step).coerceAtLeast(0f)
                val end = advanceCodePoints(target, displayed.length, step)
                if (end == displayed.length) break
                displayed = target.substring(0, end)
                latestOnAdvanced()
            }
            displayed = latestContent
            animating = false
            latestOnAdvanced()
        }
    }

    return BufferedStreamingText(
        text = if (!streaming && !animating) content else displayed,
        animating = streaming || animating
    )
}

private fun revealCharsPerSecond(backlog: Int, lastChar: Char?): Float {
    val base = when {
        backlog > 300 -> 900f
        backlog > 140 -> 480f
        backlog > 60 -> 240f
        backlog > 24 -> 125f
        else -> 68f
    }
    if (backlog > 60) return base
    return when (lastChar) {
        '\n' -> base * 0.45f
        '。', '！', '？', '!', '?' -> base * 0.55f
        '，', '、', '；', '：' -> base * 0.75f
        else -> base
    }
}

private fun advanceCodePoints(text: String, start: Int, count: Int): Int {
    var cursor = start.coerceIn(0, text.length)
    repeat(count) {
        if (cursor >= text.length) return cursor
        cursor += Character.charCount(Character.codePointAt(text, cursor))
    }
    return cursor.coerceAtMost(text.length)
}

@Composable
internal fun RichMessageText(
    messageId: Long,
    content: String,
    streaming: Boolean,
    error: Boolean,
    onStreamingTextAdvanced: () -> Unit
) {
    val buffered = rememberBufferedStreamingText(messageId, content, streaming, onStreamingTextAdvanced)
    val visibleContent = buffered.text
    val writing = buffered.animating

    // MarkdownTextBlock already parses tables. A second table parse here rescanned the
    // entire answer on every reveal frame, including ordinary prose with no fence.
    if (writing && !visibleContent.contains("```")) {
        MarkdownTextBlock(raw = visibleContent, showCursor = true, error = error)
    } else {
        StructuredMessageText(content = visibleContent, streaming = writing, error = error)
    }
}

internal fun splitFrozenFencePrefix(frozenPrefix: String): List<String> =
    if (frozenPrefix.isEmpty()) listOf("") else frozenPrefix.split("```")

internal fun splitStructuredMessageParts(content: String, streaming: Boolean): List<String> {
    val lastFence = if (streaming) content.lastIndexOf("```") else -1
    if (!streaming || lastFence < 0) return content.split("```")
    val frozenPrefix = content.substring(0, lastFence)
    val liveTail = content.substring(lastFence + 3)
    return splitFrozenFencePrefix(frozenPrefix) + liveTail
}

@Composable
internal fun StructuredMessageText(
    content: String,
    streaming: Boolean,
    error: Boolean,
    htmlScriptsAllowed: Boolean = true
) {
    LinkConfirm {
        val lastFence = remember(content, streaming) {
            if (streaming) content.lastIndexOf("```") else -1
        }
        val parts = if (!streaming || lastFence < 0) {
            remember(content) { content.split("```") }
        } else {
            val frozenPrefix = content.substring(0, lastFence)
            val frozenParts = remember(frozenPrefix) { splitFrozenFencePrefix(frozenPrefix) }
            val liveTail = content.substring(lastFence + 3)
            remember(frozenParts, liveTail) { frozenParts + liveTail }
        }
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            parts.forEachIndexed { index, raw ->
                if (raw.isBlank() && index != parts.lastIndex) return@forEachIndexed
                key(index) {
                    if (index % 2 == 1) {
                        val lines = raw.trim('\n').lines()
                        val language = lines.firstOrNull()?.takeIf { it.matches(CODE_LANGUAGE_REGEX) }
                        val code = if (language != null) lines.drop(1).joinToString("\n") else raw.trim('\n')
                        if (language?.lowercase() in setOf("html", "htm")) {
                            HtmlArtifactCard(
                                code = code,
                                ready = !streaming && index < parts.lastIndex,
                                allowScripts = htmlScriptsAllowed
                            )
                        } else if (language?.lowercase() == "mermaid") {
                            MermaidArtifactCard(
                                code = code,
                                ready = !streaming && index < parts.lastIndex
                            )
                        } else CodeBlock(
                            language = language,
                            code = code,
                            showCursor = streaming && index == parts.lastIndex,
                            selectable = !streaming
                        )
                    } else {
                        MarkdownTextBlock(
                            raw = raw,
                            showCursor = streaming && index == parts.lastIndex,
                            error = error
                        )
                    }
                }
            }
        }
    }
}

internal data class MarkdownBlock(
    val kind: Int,
    val text: String,
    val level: Int = 0,
    val marker: String = "",
    val table: MarkdownTable? = null,
    val indentLevel: Int = 0,
    val ordered: Boolean = false
)

private const val MARKDOWN_SCENE_BREAK = 5
private const val MARKDOWN_HORIZONTAL_RULE = 6
private val MARKDOWN_QUOTE_PREFIX = Regex("""^\s*>\s?""")

private fun normalizeQuoteHeavyMarkdown(text: String): String {
    val lines = text.lines()
    val meaningful = lines.filter { it.isNotBlank() }
    if (meaningful.isEmpty()) return text
    val quoteCount = meaningful.count { MARKDOWN_QUOTE_PREFIX.containsMatchIn(it) }
    val quoteHeavy = quoteCount >= 3 && quoteCount * 10 >= meaningful.size * 6
    if (!quoteHeavy) return text
    return lines.joinToString("\n") { line ->
        if (MARKDOWN_QUOTE_PREFIX.containsMatchIn(line)) line.replaceFirst(MARKDOWN_QUOTE_PREFIX, "") else line
    }
}

internal fun parseMarkdownBlocks(text: String): List<MarkdownBlock> {
    val result = mutableListOf<MarkdownBlock>()
    val paragraph = StringBuilder()
    var lastParagraphSourceLine = ""
    val quote = StringBuilder()
    var lastQuoteSourceLine = ""
    fun flushParagraph() {
        if (paragraph.isNotBlank()) result += MarkdownBlock(0, paragraph.toString().trim())
        paragraph.clear()
        lastParagraphSourceLine = ""
    }
    fun flushQuote() {
        if (quote.isNotBlank()) result += MarkdownBlock(3, quote.toString().trim())
        quote.clear()
        lastQuoteSourceLine = ""
    }
    val lines = normalizeQuoteHeavyMarkdown(sanitizeDisplayText(text)).lines()
    var lineIndex = 0
    while (lineIndex < lines.size) {
        val tableMatch = parseMarkdownTableAt(lines, lineIndex)
        if (tableMatch != null) {
            flushParagraph()
            flushQuote()
            result += MarkdownBlock(kind = 4, text = "", table = tableMatch.table)
            lineIndex = tableMatch.nextLineIndex
            continue
        }

        val sourceLine = lines[lineIndex]
        val line = sourceLine.trimEnd()
        val listItem = parseListItemLine(sourceLine)
        when {
            line.isBlank() -> {
                flushParagraph()
                flushQuote()
            }
            isMarkdownHorizontalRule(line) -> {
                flushParagraph()
                flushQuote()
                result += MarkdownBlock(MARKDOWN_HORIZONTAL_RULE, "")
            }
            isSceneBreak(line) -> {
                flushParagraph()
                flushQuote()
                result += MarkdownBlock(MARKDOWN_SCENE_BREAK, "")
            }
            isChapterHeading(line.trim()) -> {
                flushParagraph()
                flushQuote()
                result += MarkdownBlock(1, line.trim(), level = 2)
            }
            line.trimStart().matches(MARKDOWN_HEADING_REGEX) -> {
                flushParagraph()
                flushQuote()
                val heading = line.trimStart()
                val level = heading.takeWhile { it == '#' }.length
                result += MarkdownBlock(1, heading.drop(level).trimStart(), level = level)
            }
            listItem != null -> {
                flushParagraph()
                flushQuote()
                result += MarkdownBlock(
                    kind = 2,
                    text = listItem.text,
                    marker = listItem.marker,
                    indentLevel = listItem.indentLevel,
                    ordered = listItem.ordered
                )
            }
            MARKDOWN_QUOTE_PREFIX.containsMatchIn(line) -> {
                flushParagraph()
                val stripped = line.replaceFirst(MARKDOWN_QUOTE_PREFIX, "")
                val quoteBody = stripped.trim()
                if (quoteBody.isEmpty()) {
                    flushQuote()
                } else {
                    if (quote.isNotEmpty() && shouldSplitProseLine(lastQuoteSourceLine, stripped)) {
                        quote.append('\n')
                        quote.append(quoteBody)
                    } else {
                        joinProseLine(quote, quoteBody)
                    }
                    lastQuoteSourceLine = stripped
                }
            }
            else -> {
                flushQuote()
                val trimmed = line.trim()
                if (paragraph.isNotEmpty() && shouldSplitProseLine(lastParagraphSourceLine, sourceLine)) {
                    flushParagraph()
                }
                joinProseLine(paragraph, trimmed)
                lastParagraphSourceLine = sourceLine
            }
        }
        lineIndex++
    }
    flushParagraph()
    flushQuote()
    return result
}

@Composable
private fun MarkdownTextBlock(raw: String, showCursor: Boolean, error: Boolean) {
    val pieces = remember(raw) { splitInlineImages(raw.replace("\r\n", "\n")) }
    Column(verticalArrangement = Arrangement.spacedBy(READING_BLOCK_GAP_DP.dp)) {
        pieces.forEachIndexed { pieceIndex, piece ->
            when (piece) {
                is InlinePiece.RemoteImage -> ChatRemoteImage(piece.url, piece.alt)
                is InlinePiece.PixivArtwork -> PixivArtworkPreview(piece.id, piece.pageUrl)
                is InlinePiece.Prose -> MarkdownProseBlock(
                    raw = piece.text,
                    showCursor = showCursor && pieceIndex == pieces.lastIndex,
                    error = error
                )
            }
        }
        if (showCursor && pieces.lastOrNull() !is InlinePiece.Prose) AsterWritingCursorLine(error)
    }
}

@Composable
private fun MarkdownProseBlock(raw: String, showCursor: Boolean, error: Boolean) {
    val cursorOnNewParagraph = showCursor && raw.substringAfterLast("\n\n").isBlank()
    val blocks = if (!showCursor) {
        remember(raw) { parseMarkdownBlocks(raw) }
    } else {
        val splitAt = raw.lastIndexOf("\n\n")
        val head = if (splitAt >= 0) raw.substring(0, splitAt) else ""
        val tail = if (splitAt >= 0) raw.substring(splitAt + 2) else raw
        val headBlocks = remember(head) { if (head.isBlank()) emptyList() else parseMarkdownBlocks(head) }
        val tailBlocks = remember(tail) { if (tail.isBlank()) emptyList() else parseMarkdownBlocks(tail) }
        remember(headBlocks, tailBlocks) { headBlocks + tailBlocks }
    }
    val bodyStyle = MaterialTheme.typography.bodyLarge
    Column {
        blocks.forEachIndexed { index, block ->
            val prev = blocks.getOrNull(index - 1)
            val topGap = when {
                index == 0 -> 0.dp
                block.kind == 1 -> when (block.level) {
                    1 -> 24.dp
                    2 -> 20.dp
                    3 -> 16.dp
                    else -> 12.dp
                }
                prev?.kind == 1 -> when (prev.level) {
                    1 -> 8.dp
                    2 -> 7.dp
                    else -> 5.dp
                }
                prev?.kind == 2 && block.kind == 2 -> READING_LIST_ITEM_GAP_DP.dp
                block.kind == MARKDOWN_SCENE_BREAK || prev?.kind == MARKDOWN_SCENE_BREAK ||
                    block.kind == MARKDOWN_HORIZONTAL_RULE || prev?.kind == MARKDOWN_HORIZONTAL_RULE -> 12.dp
                block.kind == 3 || prev?.kind == 3 -> 13.dp
                block.kind == 2 || prev?.kind == 2 -> READING_LIST_GROUP_GAP_DP.dp
                else -> READING_BLOCK_GAP_DP.dp
            }
            if (topGap > 0.dp) Spacer(Modifier.height(topGap))
            val hasCursor = showCursor && !cursorOnNewParagraph && index == blocks.lastIndex
            val streaming = hasCursor && !raw.endsWith('\n') && !raw.endsWith('\r')
            when (block.kind) {
                1 -> ReadableText(
                    text = inlineMarkdown(block.text, streaming = streaming),
                    style = when (block.level) {
                        1 -> bodyStyle.copy(
                            fontFamily = FontFamily.Serif,
                            fontSize = 21.sp,
                            lineHeight = 30.sp
                        )
                        2 -> bodyStyle.copy(
                            fontFamily = FontFamily.Serif,
                            fontSize = 18.5.sp,
                            lineHeight = 27.sp
                        )
                        3 -> bodyStyle.copy(fontSize = 16.5.sp, lineHeight = 25.sp)
                        else -> bodyStyle.copy(fontSize = 15.5.sp, lineHeight = 24.sp)
                    }.copy(fontWeight = FontWeight.SemiBold, lineBreak = LineBreak.Heading),
                    color = if (error) Danger else Ink.copy(alpha = if (block.level >= 4) 0.90f else 1f),
                    selectable = !hasCursor,
                    showWritingCursor = hasCursor,
                    error = error
                )
                2 -> MarkdownListRow(
                    marker = block.marker,
                    text = inlineMarkdown(block.text, streaming = streaming),
                    indentLevel = block.indentLevel,
                    ordered = block.ordered,
                    error = error,
                    selectable = !hasCursor,
                    showCursor = hasCursor
                )
                3 -> Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp).height(IntrinsicSize.Min)
                ) {
                    Box(
                        Modifier.width(2.5.dp).fillMaxHeight().clip(CircleShape)
                            .background(if (error) Danger.copy(alpha = 0.48f) else Accent.copy(alpha = 0.48f))
                    )
                    Spacer(Modifier.width(12.dp))
                    ReadableText(
                        inlineMarkdown(block.text, streaming = streaming),
                        bodyStyle,
                        if (error) Danger else Ink.copy(alpha = 0.80f),
                        selectable = !hasCursor,
                        showWritingCursor = hasCursor,
                        modifier = Modifier.weight(1f).padding(vertical = 2.dp),
                        error = error
                    )
                }
                4 -> block.table?.let {
                    MarkdownTableBlock(table = it, selectable = !hasCursor, error = error, streaming = streaming)
                    if (hasCursor) AsterWritingCursorLine(error)
                }
                MARKDOWN_SCENE_BREAK -> {
                    SceneBreak()
                    if (hasCursor) AsterWritingCursorLine(error)
                }
                MARKDOWN_HORIZONTAL_RULE -> {
                    HorizontalDivider(thickness = 0.8.dp, color = Hairline)
                    if (hasCursor) AsterWritingCursorLine(error)
                }
                else -> ReadableText(
                    inlineMarkdown(block.text, streaming = streaming),
                    bodyStyle,
                    if (error) Danger else Ink,
                    selectable = !hasCursor,
                    showWritingCursor = hasCursor,
                    error = error
                )
            }
        }
        if (showCursor && (blocks.isEmpty() || cursorOnNewParagraph)) {
            if (blocks.isNotEmpty()) Spacer(Modifier.height(READING_BLOCK_GAP_DP.dp))
            AsterWritingCursorLine(error)
        }
    }
}

@Composable
private fun SceneBreak() {
    Box(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            "•   •   •",
            // 场景分隔符是装饰，不承载语义，可以弱；但别弱到看不见。
            color = MutedInk.copy(alpha = .72f),
            style = MaterialTheme.typography.labelMedium,
            letterSpacing = 2.sp
        )
    }
}

@Composable
private fun MarkdownListRow(
    marker: String,
    text: AnnotatedString,
    indentLevel: Int,
    ordered: Boolean,
    error: Boolean,
    selectable: Boolean,
    showCursor: Boolean
) {
    val bodyStyle = MaterialTheme.typography.bodyLarge
    Row(
        Modifier.fillMaxWidth().padding(start = (indentLevel * 18).dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            marker,
            color = if (error) Danger else if (ordered) MutedInk else MutedInk.copy(alpha = 0.85f),
            style = if (ordered) bodyStyle.copy(fontFeatureSettings = "tnum") else bodyStyle,
            modifier = Modifier.padding(end = 6.dp).widthIn(min = 22.dp)
        )
        ReadableText(
            text,
            bodyStyle,
            if (error) Danger else Ink,
            selectable,
            Modifier.weight(1f),
            showWritingCursor = showCursor,
            error = error
        )
    }
}

private const val ASTER_CURSOR_TAG = "aster-writing-cursor"
private const val PROPER_NAME_TAG = "aster-proper-name"

@Composable
internal fun ReadableText(
    text: AnnotatedString,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    selectable: Boolean,
    modifier: Modifier = Modifier,
    showWritingCursor: Boolean = false,
    error: Boolean = false
) {
    val rendered = remember(text, showWritingCursor) {
        if (!showWritingCursor) text else buildAnnotatedString {
            append(text)
            append(" ")
            appendInlineContent(ASTER_CURSOR_TAG, "✦")
        }
    }
    val inlineContent = remember(showWritingCursor) {
        if (showWritingCursor) {
            mapOf(
                ASTER_CURSOR_TAG to InlineTextContent(
                    Placeholder(
                        width = 14.sp,
                        height = 14.sp,
                        placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
                    )
                ) {
                    AsterMark(Modifier.fillMaxSize().graphicsLayer { alpha = 0.72f })
                }
            )
        } else {
            emptyMap()
        }
    }
    var textLayout by remember(rendered) { mutableStateOf<TextLayoutResult?>(null) }
    val underlineText = if (rendered.hasLinkAnnotations(0, rendered.length)) {
        // Compose adds link styles to the layout input, leaving character offsets intact.
        textLayout?.layoutInput?.text?.takeIf { it.text == rendered.text } ?: rendered
    } else {
        rendered
    }
    val properNameLineColor = if (error) Danger.copy(alpha = 0.55f)
        else Accent.copy(alpha = if (LocalThemeDark.current) 0.64f else 0.52f)
    val contentBlock: @Composable () -> Unit = {
        Text(
            text = rendered,
            style = style,
            color = color,
            modifier = modifier.drawProperNameUnderlines(underlineText, { textLayout }, properNameLineColor),
            inlineContent = inlineContent,
            onTextLayout = { textLayout = it }
        )
    }
    if (selectable) SelectionContainer { contentBlock() } else contentBlock()
}

private fun Modifier.drawProperNameUnderlines(
    text: AnnotatedString,
    layoutResultProvider: () -> TextLayoutResult?,
    lineColor: Color
): Modifier {
    val names = text.getStringAnnotations(PROPER_NAME_TAG, 0, text.length)
    if (names.isEmpty()) return this
    return drawBehind {
        val layout = layoutResultProvider() ?: return@drawBehind
        if (layout.layoutInput.text != text) return@drawBehind
        val inset = 0.5.dp.toPx()
        names.forEach { name ->
            if (name.start >= name.end || name.end > layout.layoutInput.text.length) return@forEach
            val firstLine = layout.getLineForOffset(name.start)
            val lastLine = layout.getLineForOffset(name.end - 1)
            for (line in firstLine..lastLine) {
                val segStart = maxOf(name.start, layout.getLineStart(line))
                val segEnd = minOf(name.end, layout.getLineEnd(line, visibleEnd = true))
                if (segStart >= segEnd) continue
                val first = layout.getBoundingBox(segStart)
                val last = layout.getBoundingBox(segEnd - 1)
                val left = minOf(first.left, last.left) + inset
                val right = maxOf(first.right, last.right) - inset
                if (left >= right) continue
                val y = (layout.getLineBaseline(line) + 3.dp.toPx())
                    .coerceAtMost(layout.getLineBottom(line) - 1.dp.toPx())
                drawLine(lineColor, Offset(left, y), Offset(right, y), 1.2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun AsterWritingCursorLine(error: Boolean) {
    ReadableText(
        text = AnnotatedString(""),
        style = MaterialTheme.typography.bodyLarge,
        color = if (error) Danger else Ink,
        selectable = false,
        showWritingCursor = true
    )
}

@Composable
internal fun ModelWorkingFoot(caption: String) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val density = LocalDensity.current
    val maxLiftPx = with(density) { 4.dp.toPx() }
    val motionModifier = if (motionEnabled) {
        val transition = rememberInfiniteTransition(label = "model-working")
        val beat = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(720, easing = LinearEasing), RepeatMode.Restart),
            label = "model-working-beat"
        )
        Modifier.graphicsLayer { translationY = -maxLiftPx * sin(PI * beat.value).toFloat() }
    } else Modifier
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        AsterMark(Modifier.size(18.dp).then(motionModifier))
        Spacer(Modifier.width(8.dp))
        Text(caption, color = MutedInk, style = MaterialTheme.typography.labelLarge)
    }
}

internal val NoopConfirmLink: (String) -> Unit = {}
internal val LocalConfirmLink = staticCompositionLocalOf<((String) -> Unit)?> { null }
internal val LocalMessageCitations = staticCompositionLocalOf<List<ChatCitation>> { emptyList() }
private val INLINE_CITATION_REGEX = Regex("^\\[(\\d{1,2})]")

@Composable
internal fun LinkConfirm(content: @Composable () -> Unit) {
    if (LocalConfirmLink.current != null) {
        content()
        return
    }
    var pending by remember { mutableStateOf<String?>(null) }
    val handler = LocalUriHandler.current
    val onConfirm = remember { { url: String -> pending = url } }
    CompositionLocalProvider(LocalConfirmLink provides onConfirm) { content() }
    val url = pending ?: return
    AdConfirmDialog(
        title = "打开外部链接",
        message = "即将离开 Aster，在浏览器中打开：\n$url",
        confirmLabel = "打开",
        dismissLabel = "取消",
        icon = Icons.AutoMirrored.Rounded.OpenInNew,
        onConfirm = {
            pending = null
            runCatching { handler.openUri(url) }
        },
        onDismiss = { pending = null }
    )
}

@Composable
internal fun inlineMarkdown(text: String, streaming: Boolean = false): AnnotatedString {
    val confirmLink = LocalConfirmLink.current ?: NoopConfirmLink
    val citations = LocalMessageCitations.current
    val nameInk = NameInk
    val accentInk = AccentInk
    val accentSoft = AccentSoft
    val emphasisInk = lerp(Ink, MutedInk, 0.34f)
    val codeBg = SurfaceInset.copy(alpha = 0.92f)
    return remember(text, streaming, citations, nameInk, accentInk, accentSoft, emphasisInk, codeBg, confirmLink) {
        buildReadingInlineMarkdown(text, confirmLink, citations, nameInk, accentInk, accentSoft, emphasisInk, codeBg, streaming)
    }
}

internal fun buildReadingInlineMarkdown(
    text: String,
    confirmLink: (String) -> Unit,
    citations: List<ChatCitation>,
    nameInk: Color,
    accentInk: Color,
    accentSoft: Color,
    emphasisInk: Color,
    codeBg: Color,
    streaming: Boolean = false
): AnnotatedString {
    val base = buildAnnotatedString {
        readingSpans(sanitizeDisplayText(text), streaming = streaming).forEach { span ->
            when (span) {
                is ReadingSpan.Name -> {
                    pushStringAnnotation(tag = PROPER_NAME_TAG, annotation = span.value)
                    pushStyle(SpanStyle(fontWeight = FontWeight.Medium))
                    append(span.value)
                    pop()
                    pop()
                }
                is ReadingSpan.Text -> append(
                    buildBasicInlineMarkdown(
                        span.value, confirmLink, citations, nameInk, accentInk, accentSoft, emphasisInk, codeBg
                    )
                )
            }
        }
    }
    val source = base.text
    if ('『' !in source) return base
    return buildAnnotatedString {
        append(base)
        var cursor = 0
        val bracketStyle = SpanStyle(color = accentInk)
        while (cursor < source.length) {
            val start = source.indexOf('『', cursor)
            if (start < 0) break
            val close = source.indexOf('』', start + 1)
            if (close < 0) break
            val end = close + 1
            var from = start
            base.getStringAnnotations(PROPER_NAME_TAG, start, end).forEach { name ->
                if (from < name.start) addStyle(bracketStyle, from, name.start)
                from = maxOf(from, name.end)
            }
            if (from < end) addStyle(bracketStyle, from, end)
            cursor = end
        }
    }
}

internal fun buildBasicInlineMarkdown(
    text: String,
    confirmLink: (String) -> Unit,
    citations: List<ChatCitation>,
    nameInk: Color,
    accentInk: Color,
    accentSoft: Color,
    emphasisInk: Color = Color.Unspecified,
    codeBg: Color = Color.Unspecified
): AnnotatedString = buildAnnotatedString {
    var index = 0
    val linkStyle = TextLinkStyles(SpanStyle(color = nameInk, textDecoration = TextDecoration.Underline))
    val citationStyle = TextLinkStyles(
        SpanStyle(
            color = accentInk,
            background = accentSoft.copy(alpha = 0.78f),
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.5.sp
        )
    )
    val tokens = INLINE_MARKDOWN_TOKENS
    while (index < text.length) {
        if (text[index] == '`') {
            val runEnd = backtickRunEnd(text, index)
            val code = inlineCodeSpanAt(text, index, runEnd)
            if (code != null) {
                pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = accentInk, background = codeBg))
                append(text, code.contentStart, code.contentEnd)
                pop()
            } else {
                append(text, index, runEnd)
            }
            index = code?.end ?: runEnd
            continue
        }
        val link = linkAt(text, index)
        if (link != null) {
            pushLink(LinkAnnotation.Clickable(link.url, linkStyle) { _ -> confirmLink(link.url) })
            append(link.label)
            pop()
            index = link.end
            continue
        }
        if (citations.isNotEmpty() && text[index] == '[') {
            val match = INLINE_CITATION_REGEX.find(text, index)?.takeIf { it.range.first == index }
            val num = match?.groupValues?.get(1)?.toIntOrNull()
            if (match != null && num != null && num in 1..citations.size) {
                val targetCitation = citations[num - 1]
                pushLink(LinkAnnotation.Clickable(targetCitation.url, citationStyle) { _ -> confirmLink(targetCitation.url) })
                append(" [$num] ")
                pop()
                index += match.value.length
                continue
            }
        }
        val token = tokens.firstOrNull { text.startsWith(it, index) }
        if (token != null) {
            val end = if (token in LEGACY_STAR_NAME_MARKS) -1 else text.indexOf(token, index + token.length)
            val inner = if (end > index + token.length) text.substring(index + token.length, end) else null
            val allowed = inner != null && (token !in INLINE_EMPHASIS_TOKENS || emphasisSpanAllowed(inner))
            if (inner != null && allowed) {
                val hasCjk = containsCjkOrFullwidth(inner)
                val style = when (token) {
                    "***" -> if (hasCjk) {
                        SpanStyle(fontWeight = FontWeight.Bold)
                    } else {
                        SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
                    }
                    "**", "__" -> SpanStyle(fontWeight = FontWeight.Bold)
                    "~~" -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                    else -> if (hasCjk) {
                        // Avoid Android's faux-oblique CJK shear (`textSkewX = -0.25f`), which
                        // physically collides with trailing punctuation marks (`，。：”』`).
                        SpanStyle(color = emphasisInk)
                    } else {
                        SpanStyle(fontStyle = FontStyle.Italic)
                    }
                }
                pushStyle(style)
                append(
                    buildBasicInlineMarkdown(
                        inner,
                        confirmLink,
                        citations,
                        nameInk,
                        accentInk,
                        accentSoft,
                        emphasisInk,
                        codeBg
                    )
                )
                pop()
                index = end + token.length
            } else {
                append(token); index += token.length
            }
        } else {
            val target = nextPlainEnd(text, index, tokens)
            append(text.substring(index, target))
            index = target
        }
    }
}
