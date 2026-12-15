package com.adong.adchat.data.character

import com.adong.adchat.ui.markdown.protectedCodeEnd

internal data class ThoughtFragment(val text: String, val incomplete: Boolean)
internal data class ThoughtSplit(
    val body: String,
    val planning: List<ThoughtFragment>,
    val thinking: List<ThoughtFragment>
)

private val htmlCodeOpen = Regex("""<(pre|code)(?=[\s/>])""", RegexOption.IGNORE_CASE)
private val htmlPreClose = Regex("""</pre\s*>""", RegexOption.IGNORE_CASE)
private val htmlCodeClose = Regex("""</code\s*>""", RegexOption.IGNORE_CASE)

/** Return the exclusive end of a literal at this position. Delimiters are part of the range. */
private fun codeEndAt(raw: String, index: Int, streaming: Boolean): Int? {
    protectedCodeEnd(raw, index, streaming)?.let { return it }
    if (raw[index] != '<') return null
    val tag = htmlCodeOpen.matchAt(raw, index) ?: return null
    var quote: Char? = null
    for (i in tag.range.last + 1 until raw.length) {
        val c = raw[i]
        if (quote != null) {
            if (quote == c) quote = null
        } else if (c == '\'' || c == '"') {
            quote = c
        } else if (c == '>') {
            if (raw[i - 1] == '/') return i + 1
            val close = if (tag.groupValues[1].equals("pre", true)) htmlPreClose else htmlCodeClose
            return close.find(raw, i + 1)?.range?.last?.plus(1) ?: raw.length
        }
    }
    return raw.length
}

/** Ordered, non-overlapping literal ranges shared by native RP rendering and character previews. */
internal fun proseCodeRanges(raw: String, streaming: Boolean = false): List<IntRange> = buildList {
    var index = 0
    while (index < raw.length) {
        val end = codeEndAt(raw, index, streaming)
        if (end != null) {
            add(index until end)
            index = end
        } else index++
    }
}

/** Reads visible reply markup only; it does not infer or generate model reasoning. */
internal object ThoughtParser {
    private const val PLANNING = "konatan_planning~"
    private val tagPattern = Regex("<(/?)(konatan_planning~|think|thinking)\\s*>", RegexOption.IGNORE_CASE)
    private val closers = listOf(PLANNING, "think", "thinking").associateWith {
        Regex("</$it\\s*>", RegexOption.IGNORE_CASE)
    }
    private val prefixes = closers.keys.flatMap { listOf("<$it", "</$it") }

    private fun partialTag(raw: String, start: Int): Boolean {
        val length = raw.length - start
        return prefixes.any { prefix ->
            val n = minOf(length, prefix.length)
            raw.regionMatches(start, prefix, 0, n, ignoreCase = true) &&
                (length <= n || (start + n until raw.length).all { raw[it].isWhitespace() })
        }
    }

    fun split(raw: String, streaming: Boolean = false): ThoughtSplit {
        if ('<' !in raw) return ThoughtSplit(raw, emptyList(), emptyList())
        val body = StringBuilder()
        val planning = mutableListOf<ThoughtFragment>()
        val thinking = mutableListOf<ThoughtFragment>()
        var cursor = 0
        var pos = 0
        while (pos < raw.length) {
            val codeEnd = codeEndAt(raw, pos, streaming)
            if (codeEnd != null) {
                pos = codeEnd
                continue
            }
            if (raw[pos] != '<') {
                pos++
                continue
            }
            val tag = tagPattern.matchAt(raw, pos)
            if (tag == null) {
                if (streaming && partialTag(raw, pos)) {
                    body.append(raw, cursor, pos)
                    cursor = raw.length
                    break
                }
                pos++
                continue
            }
            // Use the same case-insensitive comparison as the matcher. Lowercasing a Unicode
            // character (for example U+0130) can change its length and break map lookup.
            val name = closers.keys.first { it.equals(tag.groupValues[2], ignoreCase = true) }
            val contentStart = tag.range.last + 1
            if (tag.groupValues[1].isEmpty()) {
                body.append(raw, cursor, pos)
                // Once a real thought starts, its owning close wins even over an orphan code
                // fence inside the thought. Resume scanning literals after that closing tag.
                val end = closers.getValue(name).find(raw, contentStart)
                val partial = if (streaming && end == null) raw.lastIndexOf('<') else -1
                val contentEnd = if (partial >= contentStart && partialTag(raw, partial)) partial
                    else end?.range?.first ?: raw.length
                val fragment = ThoughtFragment(raw.substring(contentStart, contentEnd).trim(), end == null)
                if (name == PLANNING) planning += fragment else thinking += fragment
                cursor = end?.range?.last?.plus(1) ?: raw.length
                pos = cursor
            } else {
                if (cursor == 0 && name == PLANNING) {
                    // Some assistant prefills contain the opening tag outside the returned text.
                    planning += ThoughtFragment(raw.substring(0, pos).trim(), false)
                    cursor = contentStart
                }
                pos = contentStart
            }
        }
        body.append(raw, cursor, raw.length)
        return ThoughtSplit(body.toString(), planning, thinking)
    }
}
