package com.adong.adchat.ui.markdown

/** Offsets refer to the unmodified source. The closing line's newline belongs to the next prose. */
internal data class MarkdownFence(
    val start: Int,
    val endExclusive: Int,
    val language: String,
    val code: String,
    val closed: Boolean
)

private val fenceLanguage = Regex("[A-Za-z0-9_+.#-]{1,20}")

/** Match only line fences. An embedded shorter fence or a run inside a code line is literal. */
internal fun markdownFences(source: String): List<MarkdownFence> {
    if (!source.contains("~~~") && !source.contains("```")) return emptyList()
    val result = mutableListOf<MarkdownFence>()
    var lineStart = 0
    var opening = -1
    var bodyStart = 0
    var delimiter = ' '
    var width = 0
    var language = ""
    while (lineStart < source.length) {
        var end = lineStart
        while (end < source.length && source[end] != '\r' && source[end] != '\n') end++
        var next = end
        if (next < source.length && source[next] == '\r') next++
        if (next < source.length && source[next] == '\n') next++
        var start = lineStart
        while (start < end && start - lineStart < 3 && source[start] == ' ') start++
        if (start + 3 <= end && (source[start] == '`' || source[start] == '~')) {
            val marker = source[start]
            var after = start + 1
            while (after < end && source[after] == marker) after++
            if (after - start >= 3) {
                val info = source.substring(after, end).trim()
                if (opening < 0 && (marker == '~' || '`' !in info)) {
                    opening = lineStart
                    bodyStart = next
                    delimiter = marker
                    width = after - start
                    // Only the opening line can supply a language. Never consume the first code line.
                    language = info.takeIf(fenceLanguage::matches).orEmpty()
                } else if (opening >= 0 && marker == delimiter && after - start >= width && info.isEmpty()) {
                    var bodyEnd = lineStart
                    if (bodyEnd > bodyStart && source[bodyEnd - 1] == '\n') bodyEnd--
                    if (bodyEnd > bodyStart && source[bodyEnd - 1] == '\r') bodyEnd--
                    result += MarkdownFence(opening, end, language, source.substring(bodyStart, bodyEnd), true)
                    opening = -1
                }
            }
        }
        lineStart = next
    }
    if (opening >= 0) result += MarkdownFence(opening, source.length, language, source.substring(bodyStart), false)
    return result
}

internal data class MessagePart(val content: String, val fence: MarkdownFence? = null)

internal fun structuredMessageParts(source: String): List<MessagePart> {
    val fences = markdownFences(source)
    if (fences.isEmpty()) return listOf(MessagePart(source))
    return buildList {
        var cursor = 0
        fences.forEach { fence ->
            if (cursor < fence.start) add(MessagePart(source.substring(cursor, fence.start)))
            add(MessagePart(fence.code, fence))
            cursor = fence.endExclusive
        }
        if (cursor < source.length || fences.last().closed) add(MessagePart(source.substring(cursor)))
    }
}
