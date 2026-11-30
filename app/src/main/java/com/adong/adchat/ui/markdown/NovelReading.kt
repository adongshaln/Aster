package com.adong.adchat.ui.markdown

internal const val NAME_MARK_OPEN = "*+-"
internal const val NAME_MARK_CLOSE = "*+-"

internal const val NARRATIVE_NAME_MARK_INSTRUCTION =
    "写小说、故事或叙事正文时，人物姓名用 *+-姓名*+- 包住，只包名字本身。普通问答、代码和标题不要使用这组符号。"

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
    if (value.length >= 3 && value.all { it == '-' || it == '*' || it == '_' || it == '＊' || it == '※' || it == '·' || it == '•' }) return true
    return false
}

/** `* 他低声说*` is emphasis, not a Markdown bullet. */
internal fun isStarredProseLine(line: String): Boolean {
    val trimmed = line.trim()
    return trimmed.length > 2 && trimmed.startsWith("*") && trimmed.endsWith("*") && !trimmed.startsWith("**")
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
        if (previous.isWhitespace() || start.isWhitespace()) {
            // already separated
        } else if (paragraphBreakNeedsSpace(previous, start)) {
            paragraph.append(' ')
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
 * Decides whether a single source newline in chat/story prose represents an intentional paragraph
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
internal fun sanitizeDisplayText(text: String): String =
    com.adong.adchat.data.PromptInjectionRuntime.stripObfuscationZeroWidth(text)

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

private val NAME_MARKS = listOf("*+-" to "*+-", "/.." to "../")

/** Hides name marks and keeps the name as its own span. An unclosed mark stays literal. */
internal fun readingSpans(text: String): List<ReadingSpan> {
    val normalized = text.replace('＊', '*').replace('﹡', '*')
    if (NAME_MARKS.none { normalized.contains(it.first) }) return listOf(ReadingSpan.Text(normalized))
    val result = mutableListOf<ReadingSpan>()
    var index = 0
    while (index < normalized.length) {
        val opening = NAME_MARKS.mapNotNull { mark ->
            val at = normalized.indexOf(mark.first, index)
            if (at < 0) null else Triple(mark.first, mark.second, at)
        }.minByOrNull { it.third }
        if (opening == null) {
            result += ReadingSpan.Text(normalized.substring(index))
            break
        }
        val (open, close, start) = opening
        if (start > index) result += ReadingSpan.Text(normalized.substring(index, start))
        val end = normalized.indexOf(close, start + open.length)
        if (end < 0) {
            result += ReadingSpan.Text(normalized.substring(start))
            break
        }
        val name = normalized.substring(start + open.length, end)
        if (name.isBlank()) result += ReadingSpan.Text(normalized.substring(start, end + close.length))
        else result += ReadingSpan.Name(name)
        index = end + close.length
    }
    return result
}
