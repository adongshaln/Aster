package com.adong.adchat.ui.markdown

/** Rendered offsets (UTF-16) shared by Compose, native island spans and offline previews. */
internal enum class ReadingKind { Name, Code, Bold, Emphasis, StrongEmphasis, Strike, Link, Citation }

internal data class ReadingRange(
    val start: Int,
    val end: Int,
    val kind: ReadingKind,
    val url: String? = null,
    val citation: Int? = null
)

internal data class ReadingInline(val text: String, val ranges: List<ReadingRange>)

internal fun isMarkdownEscape(text: String, i: Int): Boolean {
    if (text[i] != '\\' || i == text.lastIndex) return false
    val ch = text[i + 1]
    return ch in '!'..'/' || ch in ':'..'@' || ch in '['..'`' || ch in '{'..'~'
}

internal fun readingInline(
    text: String,
    streaming: Boolean = false,
    citationCount: Int = 0,
    allowNames: Boolean = true
): ReadingInline = InlineReader(citationCount).run {
    read(sanitizeDisplayText(text), streaming, allowNames, allowLinks = true)
    finish()
}

private val citationPattern = Regex("""\[(\d{1,2})]""")
private data class Opener(val token: String, val at: Int)

/**
 * Read code, escapes, name bodies and link targets atomically. Emphasis can cross these atoms,
 * but punctuation inside them must never end an outer emphasis span. Only name bodies and link
 * labels recurse, each at most once. Unmatched emphasis delimiters stay in the output.
 */
private class InlineReader(private val citationCount: Int) {
    private val out = StringBuilder()
    private val ranges = mutableListOf<ReadingRange>()
    private val matched = mutableListOf<Opener>()

    fun read(text: String, streaming: Boolean, allowNames: Boolean, allowLinks: Boolean) {
        val pending = mutableListOf<Opener>()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (isMarkdownEscape(text, i)) {
                out.append(text[i + 1])
                i += 2
                continue
            }
            if (ch == '`') {
                val runEnd = backtickRunEnd(text, i)
                val code = inlineCodeSpanAt(text, i, runEnd)
                if (code != null) {
                    val start = out.length
                    out.append(text, code.contentStart, code.contentEnd)
                    ranges += ReadingRange(start, out.length, ReadingKind.Code)
                    i = code.end
                } else {
                    val end = if (streaming) text.length else runEnd
                    out.append(text, i, end)
                    i = end
                }
                continue
            }
            if (allowNames && ch in "<＜*＊﹡/") {
                val name = nameSpanAt(text, i, streaming)
                if (name != null) {
                    if (name.value.isNotBlank()) {
                        val start = out.length
                        read(name.value, streaming = false, allowNames = false, allowLinks = allowLinks)
                        ranges += ReadingRange(start, out.length, ReadingKind.Name)
                    }
                    i = name.end
                    continue
                }
                val legacy = LEGACY_STAR_NAME_MARKS.firstOrNull { text.startsWith(it, i) }
                if (legacy != null) {
                    out.append(legacy)
                    i += legacy.length
                    continue
                }
            }
            if (allowLinks && (ch == '[' || (ch == 'h' || ch == 'H') && text.startsWith("http", i, true))) {
                var link = linkAt(text, i)
                if (link != null && ch != '[' && pending.isNotEmpty()) {
                    // Bare URLs may contain underscores. Only peel punctuation that actually
                    // balances an open surrounding Markdown run, leaving URL data untouched.
                    for (open in pending.asReversed()) {
                        val url = link!!.url
                        if (!url.endsWith(open.token) || url.length <= open.token.length + 8) break
                        val bare = url.dropLast(open.token.length)
                        link = TextLink(i + bare.length, bare, bare)
                    }
                }
                if (link != null) {
                    val start = out.length
                    if (ch == '[') {
                        read(link.label, streaming = false, allowNames = allowNames, allowLinks = false)
                    } else {
                        out.append(link.label)
                    }
                    ranges += ReadingRange(start, out.length, ReadingKind.Link, url = link.url)
                    i = link.end
                    continue
                }
                if (ch == '[' && citationCount > 0) {
                    val match = citationPattern.matchAt(text, i)
                    val number = match?.groupValues?.get(1)?.toIntOrNull()
                    if (number != null && number in 1..citationCount) {
                        val start = out.length
                        out.append(" [").append(number).append("] ")
                        ranges += ReadingRange(start, out.length, ReadingKind.Citation, citation = number)
                        i += match.value.length
                        continue
                    }
                }
            }
            if (ch == '*' || ch == '_' || ch == '~') {
                var end = i + 1
                while (end < text.length && text[end] == ch) end++
                val count = end - i
                val word = ch == '_' && text.getOrNull(i - 1)?.isLetterOrDigit() == true &&
                    text.getOrNull(end)?.isLetterOrDigit() == true
                if (word || count > 3 || (ch == '~' && count != 2)) {
                    out.append(text, i, end)
                } else {
                    val token = text.substring(i, end)
                    val inner = pending.lastOrNull()?.token
                    val outer = pending.getOrNull(pending.lastIndex - 1)?.token
                    // In **bold *and italic*** the last three stars close two nested runs.
                    if (count == 3 && inner != null && outer != null && inner + outer == token) {
                        delimiter(inner, pending)
                        delimiter(outer, pending)
                    } else {
                        delimiter(token, pending)
                    }
                }
                i = end
                continue
            }
            out.append(ch)
            i++
        }
    }

    private fun delimiter(token: String, pending: MutableList<Opener>) {
        val index = pending.indexOfLast { it.token == token }
        if (index >= 0) {
            val opener = pending[index]
            pending.subList(index, pending.size).clear()
            val start = opener.at + token.length
            val end = out.length
            if (end > start && (token.length != 1 ||
                    end - start <= 400 && emphasisSpanAllowed(out.substring(start)))) {
                val kind = when (token) {
                    "**", "__" -> ReadingKind.Bold
                    "***", "___" -> ReadingKind.StrongEmphasis
                    "~~" -> ReadingKind.Strike
                    else -> ReadingKind.Emphasis
                }
                matched += opener
                ranges += ReadingRange(start, end, kind)
                return
            }
        }
        pending += Opener(token, out.length)
        out.append(token)
    }

    /** Compact matched openers once, then translate all nested ranges to the displayed text. */
    fun finish(): ReadingInline {
        if (matched.isEmpty()) return ReadingInline(out.toString(), ranges.filter { it.start < it.end })
        val offsets = IntArray(out.length + 1)
        for ((token, at) in matched) {
            for (j in token.indices) offsets[at + j] = -1
        }
        var write = 0
        for (index in out.indices) {
            val keep = offsets[index] != -1
            offsets[index] = write
            if (keep) out[write++] = out[index]
        }
        offsets[out.length] = write
        out.setLength(write)
        val mapped = ranges.mapNotNull { range ->
            val start = offsets[range.start]
            val end = offsets[range.end]
            if (start == end) null else range.copy(start = start, end = end)
        }
        // Apply explicit Markdown weight above the default name weight, and code ink last.
        return ReadingInline(out.toString(), mapped.sortedBy {
            when (it.kind) {
                ReadingKind.Name -> 0
                ReadingKind.Code -> 2
                else -> 1
            }
        })
    }
}
