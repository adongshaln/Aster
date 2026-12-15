package com.adong.adchat

internal data class SearchExcerpt(val text: String, val markStart: Int, val markEnd: Int)

/** Leave space for the actual hit on a narrow phone, even if it is near the end of
 * a paragraph. Compose uses UTF-16 offsets. Never split a surrogate or style the dots. */
internal fun String.searchExcerpt(needle: String, limit: Int): SearchExcerpt? {
    if (needle.isEmpty()) return null
    val hit = indexOf(needle, ignoreCase = true)
    if (hit < 0) return null
    val budget = limit.coerceAtLeast(4)
    if (length <= minOf(16, budget)) return SearchExcerpt(this, hit, hit + needle.length)
    val before = minOf(8, (budget - needle.length - 2).coerceAtLeast(0) / 3)
    var start = (hit - before).coerceAtLeast(0)
    if (start > 0 && this[start].isLowSurrogate()) start--
    val prefix = if (start == 0) "" else "…"
    val available = budget - prefix.length
    val clipped = length - start > available
    var end = if (clipped) start + available - 1 else length
    if (end < length && end > start && this[end - 1].isHighSurrogate()) end--
    val text = prefix + substring(start, end) + if (clipped) "…" else ""
    val mark = prefix.length + hit - start
    return SearchExcerpt(text, mark, prefix.length + minOf(end, hit + needle.length) - start)
}
