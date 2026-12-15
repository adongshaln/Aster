package com.adong.adchat.ui.markdown

internal const val NAME_MARK_OPEN = "<n>"
internal const val NAME_MARK_CLOSE = "</n>"

internal const val NARRATIVE_NAME_MARK_INSTRUCTION =
    "写小说、故事或叙事正文时，人物姓名用 <n>姓名</n> 包住，只包名字本身（例如 <n>林晚</n>）。普通问答、代码、HTML 和标题不要使用这组标签。"

internal const val COVER_IMAGE_INSTRUCTION =
    "当用户在找书籍、番号、视频或漫画时，只有你确实找到了作品，并且检索到了封面的图片直链，才在说明后单独一行放 ![](https://真实地址)。不要编造图片地址；找不到封面就不要放图。"

private val CHAPTER_HEADING = Regex(
    """^(第\s*[0-9０-９一二三四五六七八九十百千零两〇]+\s*[章节回卷部篇幕]|序章|楔子|尾声|终章|番外|后记|前言|Chapter\s+\d+).*$""",
    RegexOption.IGNORE_CASE
)

internal fun isChapterHeading(line: String): Boolean {
    val text = line.trim()
    if (text.isEmpty() || text.length > 40) return false
    return CHAPTER_HEADING.matches(text)
}

internal fun isSceneBreak(line: String): Boolean {
    val value = line.filterNot(Char::isWhitespace)
    if (value in setOf("***", "——", "……", "...", "◇", "◆", "※")) return true
    return value.length >= 3 && value.all { it == '*' || it == '＊' || it == '※' || it == '·' || it == '•' }
}

internal fun isMarkdownHorizontalRule(line: String): Boolean {
    val value = line.filterNot(Char::isWhitespace)
    return value.length >= 3 && (value.all { it == '-' } || value.all { it == '_' })
}

/** `* 他低声说*` is emphasis, not a Markdown bullet. */
internal fun isStarredProseLine(line: String): Boolean {
    val trimmed = line.trim()
    if (trimmed.length < 3 || !trimmed.startsWith('*') || !trimmed.endsWith('*')) return false
    // A trailing star belonging to an inner span ("* 要点：**完成**") isn't the bullet's partner.
    var index = 1
    while (index < trimmed.length) {
        if (trimmed[index] == '*') return index == trimmed.lastIndex
        index += if (isMarkdownEscape(trimmed, index)) 2 else 1
    }
    return false
}

/** Closed emphasis is real formatting. Only an empty, huge, or line-breaking span stays literal, so one stray star cannot italicize the rest of the chapter. */
internal fun emphasisSpanAllowed(inner: String): Boolean {
    if (inner.isBlank() || inner.length > 400) return false
    if (inner.contains('\n')) return false
    if (inner.all { it.isWhitespace() || it == '*' || it == '_' }) return false
    return true
}

/** A single source newline stays in the same paragraph and reflows. Blank lines still split paragraphs. */
internal fun joinProseLine(paragraph: StringBuilder, line: String) {
    val next = line.trim()
    if (next.isEmpty()) return
    if (paragraph.isNotEmpty()) {
        val previous = paragraph.last()
        val start = next.first()
        val separator = if (paragraphBreakNeedsSpace(previous, start)) " " else ""
        if (reflowWouldJoinNameMark(paragraph, separator, next)) {
            paragraph.append('\n')
        } else if (!previous.isWhitespace() && !start.isWhitespace()) {
            paragraph.append(separator)
        }
    }
    paragraph.append(next)
}

private fun paragraphBreakNeedsSpace(previous: Char, next: Char): Boolean {
    fun latin(char: Char) = char in 'A'..'Z' || char in 'a'..'z' || char in '0'..'9'
    if (latin(next) || latin(previous)) return true
    return false
}

private val CJK_TERMINAL_ENDS = setOf('。', '！', '？', '”', '』', '」', '…', '：')
private val DIALOGUE_OPENERS = setOf('“', '「', '『')

/**
 * Decides whether a single source newline in chat prose represents an intentional paragraph
 * or dialogue break rather than a mid-clause hard line wrap.
 * Keeps mid-sentence wraps (e.g. ending in `，` or plain words) reflowed smoothly, while stopping
 * separate Chinese sentences, dialogue turns, and bold lead-ins from slamming into a wall of text.
 */
internal fun shouldSplitProseLine(previousLine: String, nextLine: String): Boolean {
    if (previousLine.isBlank() || nextLine.isBlank()) return false
    if (previousLine.endsWith("  ") || previousLine.trimEnd().endsWith("\\")) return true
    val prev = previousLine.trimEnd()
    val next = nextLine.trimStart()
    if (prev.isEmpty() || next.isEmpty()) return false
    if (prev.last() in CJK_TERMINAL_ENDS) return true
    if (next.first() in DIALOGUE_OPENERS) return true
    if (next.startsWith("**") || next.startsWith("【")) return true
    return false
}

/**
 * True when [text] contains any CJK ideograph, Kana, Hangul, or fullwidth CJK symbol/punctuation.
 * Used to avoid Android's faux-oblique shear (`textSkewX = -0.25f`), which has no true CJK italic
 * glyphs and physically overlaps following punctuation marks.
 */
internal fun containsCjkOrFullwidth(text: String): Boolean {
    for (ch in text) {
        val code = ch.code
        if (code in 0x2E80..0x9FFF ||
            code in 0xAC00..0xD7AF ||
            code in 0xF900..0xFAFF ||
            code in 0xFE30..0xFE4F ||
            code in 0xFF00..0xFFEF
        ) {
            return true
        }
    }
    return false
}

/**
 * Strips stray zero-width characters (`\u200B`, `\u200C`, `\u2060`, `\uFEFF`, and non-emoji `\u200D`)
 * that can be echoed from obfuscated prompts and disrupt HarfBuzz/Minikin CJK punctuation shaping.
 */
internal fun sanitizeDisplayText(text: String): String {
    if (text.none { it == '\u200B' || it == '\u200C' || it == '\u200D' || it == '\u2060' || it == '\uFEFF' }) return text
    fun clean(value: String) = com.adong.adchat.data.PromptInjectionRuntime.stripObfuscationZeroWidth(value)
    if ('`' !in text && "~~~" !in text) return clean(text)
    return buildString(text.length) {
        var start = 0
        var i = 0
        while (i < text.length) {
            val protectedEnd = protectedCodeEnd(text, i, streaming = false)
            if (protectedEnd == null) {
                i += if (isMarkdownEscape(text, i)) 2 else 1
                continue
            }
            append(clean(text.substring(start, i)))
            append(text, i, protectedEnd)
            i = protectedEnd
            start = i
        }
        append(clean(text.substring(start)))
    }
}

internal data class ParsedListItem(
    val indentLevel: Int,
    val marker: String,
    val text: String,
    val ordered: Boolean
)

private val ORDERED_LIST_ITEM_REGEX = Regex("""^(\d+[.)])\s+(.*)$""")

/** Parses top-level and indented unordered (`-`, `*`, `+`, `•`) or ordered (`1.`, `1)`) list lines. */
internal fun parseListItemLine(rawLine: String): ParsedListItem? {
    var leadingSpaces = 0
    var cursor = 0
    while (cursor < rawLine.length) {
        when (rawLine[cursor]) {
            ' ' -> { leadingSpaces += 1; cursor += 1 }
            '\t' -> { leadingSpaces += 2; cursor += 1 }
            else -> break
        }
    }
    val trimmed = rawLine.substring(cursor).trimEnd()
    if (trimmed.isEmpty()) return null
    val indentLevel = (leadingSpaces / 2).coerceIn(0, 3)

    val unordered = trimmed.startsWith("- ") ||
        trimmed.startsWith("+ ") ||
        trimmed.startsWith("• ") ||
        (trimmed.startsWith("* ") && !isStarredProseLine(trimmed))
    if (unordered) {
        val marker = when (indentLevel) {
            0 -> "•"
            1 -> "◦"
            else -> "▪"
        }
        return ParsedListItem(
            indentLevel = indentLevel,
            marker = marker,
            text = trimmed.drop(2).trim(),
            ordered = false
        )
    }

    val orderedMatch = ORDERED_LIST_ITEM_REGEX.matchEntire(trimmed) ?: return null
    return ParsedListItem(
        indentLevel = indentLevel,
        marker = orderedMatch.groupValues[1],
        text = orderedMatch.groupValues[2].trim(),
        ordered = true
    )
}

internal sealed class ReadingSpan {
    data class Text(val value: String) : ReadingSpan()
    data class Name(val value: String) : ReadingSpan()
}

private const val MAX_NAME_LENGTH = 24
private const val MAX_NAME_MARK_WIDTH = MAX_NAME_LENGTH * 2 + 7 // UTF-16 plus both delimiters.
private const val MAX_FORMATTED_NAME_LENGTH = 2048 // allow a link target without an unbounded lookahead
internal val LEGACY_STAR_NAME_MARKS = listOf("*+-", "＊+-", "﹡+-")
private val NAME_MARKS = listOf(
    NameMark(NAME_MARK_OPEN, NAME_MARK_CLOSE, allowStreaming = true),
    NameMark("＜n＞", "＜/n＞", allowStreaming = true),
    NameMark("/..", "../")
) + LEGACY_STAR_NAME_MARKS.map { NameMark(it, it) }
private const val FENCE_INDENT = "(?:[ \\t]*>)*[ \\t]*"
private val CODE_FENCE = Regex("""($FENCE_INDENT)(`{3,}|~{3,})([^\r\n]*)""")
private val INLINE_CODE_BLOCK_BOUNDARY = Regex("""(?:\r\n|\r|\n)(?:[ \t]*(?:\r\n|\r|\n)|$FENCE_INDENT(?:`{3,}|~{3,}))""")

private data class NameMark(val open: String, val close: String, val allowStreaming: Boolean = false)
internal data class ParsedName(val value: String, val end: Int)

internal data class InlineCodeSpan(val contentStart: Int, val contentEnd: Int, val end: Int)

/** Matches a complete backtick run, allowing shorter or longer runs inside the code. */
internal fun inlineCodeSpanAt(text: String, start: Int, contentStart: Int): InlineCodeSpan? {
    val tickCount = contentStart - start
    var cursor = contentStart
    while (cursor < text.length) {
        val closingStart = text.indexOf('`', cursor)
        if (closingStart == -1) return null
        val closingEnd = backtickRunEnd(text, closingStart)
        if (INLINE_CODE_BLOCK_BOUNDARY.containsMatchIn(text.subSequence(cursor, closingEnd))) return null
        if (closingEnd - closingStart == tickCount) return InlineCodeSpan(contentStart, closingStart, closingEnd)
        cursor = closingEnd
    }
    return null
}

internal fun backtickRunEnd(text: String, start: Int): Int {
    var end = start
    while (end < text.length && text[end] == '`') end++
    return end
}

/** Caller supplies the start of a line. Includes an unclosed fence through end of input. */
internal fun fencedCodeEndAt(text: String, index: Int): Int? {
    val opening = CODE_FENCE.matchAt(text, index) ?: return null
    val (indent, fence, info) = opening.destructured
    if (fence.first() != '~' && '`' in info) return null
    return fencedCodeEnd(text, index, fence, indent.count { it == '>' })
}

internal fun protectedCodeEnd(text: String, index: Int, streaming: Boolean): Int? {
    if (index == 0 || text[index - 1] == '\n' || text[index - 1] == '\r') {
        fencedCodeEndAt(text, index)?.let { return it }
    }
    if (text[index] != '`') return null
    val runEnd = backtickRunEnd(text, index)
    return inlineCodeSpanAt(text, index, runEnd)?.end ?: if (streaming) text.length else runEnd
}

/** Reads name marks in prose, preserving the original text of code and malformed marks. */
internal fun readingSpans(text: String, streaming: Boolean = false): List<ReadingSpan> {
    val result = mutableListOf<ReadingSpan>()
    var plainStart = 0
    var index = 0
    while (index < text.length) {
        val protectedEnd = protectedCodeEnd(text, index, streaming)
        if (protectedEnd != null) {
            index = protectedEnd
            continue
        }
        if (isMarkdownEscape(text, index)) {
            index += 2
            continue
        }
        val mark = nameSpanAt(text, index, streaming)
        if (mark == null) {
            index++
            continue
        }
        if (plainStart < index) result += ReadingSpan.Text(text.substring(plainStart, index))
        if (mark.value.isNotBlank()) result += ReadingSpan.Name(mark.value)
        index = mark.end
        plainStart = index
    }
    if (plainStart < text.length || text.isEmpty()) result += ReadingSpan.Text(text.substring(plainStart))
    return result
}

internal fun stripNameMarks(text: String, streaming: Boolean = false): String = buildString(text.length) {
    readingSpans(sanitizeDisplayText(text), streaming).forEach { span ->
        append(when (span) {
            is ReadingSpan.Text -> span.value
            is ReadingSpan.Name -> span.value
        })
    }
}

internal fun nameSpanAt(text: String, start: Int, streaming: Boolean): ParsedName? {
    if (text[start] !in "<＜*＊﹡/") return null
    val mark = NAME_MARKS.firstOrNull { text.startsWith(it.open, start, ignoreCase = true) }
    if (mark == null) {
        val partialOpen = streaming && NAME_MARKS.any {
            it.allowStreaming && text.hasTrailingPrefix(start, it.open)
        }
        return if (partialOpen) ParsedName("", text.length) else null
    }

    val nameStart = start + mark.open.length
    var end = nameStart
    var length = 0
    var hasMarkup = false
    fun parsed(value: String, next: Int): ParsedName? {
        if (length > MAX_NAME_LENGTH) {
            // Links and emphasis do not consume a character's visible length allowance.
            val visible = readingInline(value, allowNames = false).text
            if (visible.codePointCount(0, visible.length) > MAX_NAME_LENGTH) return null
        }
        return ParsedName(value, next)
    }
    while (length <= MAX_NAME_LENGTH || (hasMarkup && length <= MAX_FORMATTED_NAME_LENGTH)) {
        if (text.startsWith(mark.close, end, ignoreCase = true)) {
            val name = text.substring(nameStart, end)
            if (name.isEmpty() && mark.allowStreaming) return ParsedName("", end + mark.close.length)
            return if (name.isBlank()) null else parsed(name, end + mark.close.length)
        }
        if (end == text.length ||
            (streaming && mark.allowStreaming && text.hasTrailingPrefix(end, mark.close))
        ) {
            return if (streaming && mark.allowStreaming) parsed(text.substring(nameStart, end), text.length) else null
        }
        if (text[end] in "<>＜＞\r\n") return null
        if (mark.allowStreaming && text[end] in "[*_~") hasMarkup = true
        if (text[end] == '`' && inlineCodeSpanAt(text, end, backtickRunEnd(text, end)) != null) return null
        end += Character.charCount(text.codePointAt(end))
        length++
    }
    return null
}

private fun String.hasTrailingPrefix(start: Int, delimiter: String): Boolean {
    val remaining = length - start
    return remaining in 1 until delimiter.length && regionMatches(start, delimiter, 0, remaining, ignoreCase = true)
}

private fun fencedCodeEnd(text: String, start: Int, fence: String, quoteDepth: Int): Int {
    val quote = Regex("""(?:[ \t]*>){$quoteDepth}""")
    val closing = Regex("""[ \t]*${fence.first()}{${fence.length},}[ \t]*""")
    var cursor = lineEnd(text, start)
    while (cursor < text.length) {
        cursor += if (text.startsWith("\r\n", cursor)) 2 else 1
        val prefix = quote.matchAt(text, cursor) ?: return cursor
        val end = lineEnd(text, cursor)
        if (closing.matches(text.subSequence(cursor + prefix.value.length, end))) return end
        cursor = end
    }
    return text.length
}

private fun lineEnd(text: String, start: Int): Int {
    var end = start
    while (end < text.length && text[end] != '\n' && text[end] != '\r') end++
    return end
}

/** Keep a source newline when removing it would turn a malformed name mark into a valid one. */
private fun reflowWouldJoinNameMark(paragraph: CharSequence, separator: String, next: String): Boolean {
    val left = paragraph.takeLast(MAX_NAME_MARK_WIDTH)
    val joined = left.toString() + separator + next.take(MAX_NAME_MARK_WIDTH)
    return left.indices.any { start ->
        (nameSpanAt(joined, start, streaming = false)?.end ?: 0) > left.length + separator.length
    }
}
