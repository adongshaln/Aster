package com.adong.adchat.ui.markdown

internal sealed class InlinePiece {
    data class Prose(val text: String) : InlinePiece()
    data class RemoteImage(val url: String, val alt: String) : InlinePiece()
    data class PixivArtwork(val pageUrl: String, val id: String) : InlinePiece()
}

internal data class TextLink(val end: Int, val label: String, val url: String)

private val IMAGE_SUFFIX = Regex("""(?i)\.(?:jpe?g|png|webp|gif|avif)$""")
private val PIXIV = Regex("""(?i)https?://(?:www\.)?pixiv\.net/(?:[a-z]{2}/)?artworks/(\d+)/?(?:[?#].*)?""")
private val WRAPPED_IMAGE = Regex("""(?i)\*\+-+(https?://[^\s*`]+)\*\+-+""")
// Only join the two well-defined Pixiv paths. Never repair bare URLs by appending arbitrary text.
private val PIXIV_WRAP = Regex(
    """(?i)(https?://(?:www\.)?pixiv\.net/(?:[a-z]{2}/)?artworks)[ \t]*\r?\n[ \t]*(/\d+)(?=$|[\s)。,，])"""
)
private val PIXIV_IMAGE_WRAP = Regex(
    """(?i)(https?://i\.pximg\.net/(?:img-original|img-master)/img/\d{4}(?:/\d{2}){0,5})[ \t]*\r?\n[ \t]*((?:/\d{2}){0,5}/\d+_p\d+(?:_[a-z0-9]+)?\.(?:png|jpe?g|webp|gif))(?=$|[\s)。,，])"""
)

private fun httpAt(text: String, i: Int): Boolean =
    text.startsWith("https://", i, true) || text.startsWith("http://", i, true)

private fun wrappedPixivAt(text: String, i: Int): TextLink? {
    val m = PIXIV_WRAP.matchAt(text, i) ?: PIXIV_IMAGE_WRAP.matchAt(text, i) ?: return null
    val url = m.groupValues[1] + m.groupValues[2]
    return TextLink(m.range.last + 1, url, url)
}

private const val BARE_END = "。，、；！？：」』》】“”‘’（）"
private const val TRAILING = ".,;:!?"

/** Return an exclusive end. URLs cannot acquire text from the following line. */
private fun urlEnd(text: String, start: Int, explicit: Boolean): Int? {
    if (!httpAt(text, start)) return null
    var depth = 0
    var i = start
    while (i < text.length) {
        val c = text[i]
        if (c.isWhitespace() || c.isISOControl() || c in "<>\"`") break
        if (!explicit && (c in BARE_END || c == '\'' || c == ']' || c == '[')) break
        if (c == '(') depth++
        if (c == ')') {
            if (depth == 0) break
            depth--
        }
        i++
    }
    if (explicit && (text.getOrNull(i) != ')' || depth != 0)) return null
    if (!explicit) while (i > start && text[i - 1] in TRAILING) i--
    val addressStart = start + if (text.startsWith("https://", start, true)) 8 else 7
    return i.takeIf { it > addressStart && text[addressStart] !in "/?#" }
}

/** A label and a balanced destination. The returned end always refers to the original input. */
private fun labeledLink(text: String, start: Int, allowEmpty: Boolean, repairPixiv: Boolean): TextLink? {
    var i = start + 1
    while (i < text.length) {
        when (text[i]) {
            '\r', '\n', '[' -> return null
            '\\' -> if (i + 1 < text.length && text[i + 1] in "][\\") i++
            ']' -> break
        }
        i++
    }
    if (i == text.length || (!allowEmpty && i == start + 1) || text.getOrNull(i + 1) != '(') return null
    val urlStart = i + 2
    if (!httpAt(text, urlStart)) return null
    val label = text.substring(start + 1, i)
    if (repairPixiv) wrappedPixivAt(text, urlStart)?.let {
        if (text.getOrNull(it.end) == ')') return TextLink(it.end + 1, label, it.url)
    }
    val end = urlEnd(text, urlStart, explicit = true) ?: return null
    return TextLink(end + 1, label, text.substring(urlStart, end))
}

internal fun imageAt(text: String, index: Int): TextLink? {
    if (text.getOrNull(index) != '!' || text.getOrNull(index + 1) != '[') return null
    return labeledLink(text, index + 1, allowEmpty = true, repairPixiv = true)
}

internal fun linkAt(text: String, index: Int): TextLink? {
    if (index !in text.indices) return null
    if (text[index] == '[') return labeledLink(text, index, allowEmpty = false, repairPixiv = false)
    val end = urlEnd(text, index, explicit = false) ?: return null
    val url = text.substring(index, end)
    return TextLink(end, url, url)
}

/** Scan once in source order. Code and ordinary Markdown links own their entire ranges. */
internal fun splitInlineImages(text: String): List<InlinePiece> {
    if (text.isBlank()) return emptyList()
    if (!text.contains("http", ignoreCase = true)) return listOf(InlinePiece.Prose(text))
    val result = mutableListOf<InlinePiece>()
    var cursor = 0
    var i = 0
    fun emit(end: Int, piece: InlinePiece) {
        if (i > cursor) text.substring(cursor, i).takeIf { it.isNotBlank() }?.let { result += InlinePiece.Prose(it) }
        result += piece
        cursor = end
        i = end
    }
    while (i < text.length) {
        val c = text[i]
        if (c == '`') {
            val runEnd = backtickRunEnd(text, i)
            // Incomplete inline code can become a valid span in the very next streaming chunk.
            val code = inlineCodeSpanAt(text, i, runEnd)
            i = code?.end ?: text.indexOf('\n', runEnd).takeIf { it >= 0 } ?: text.length
            continue
        }
        if (c == '\\' && i + 1 < text.length && text[i + 1] in "`!\\") { i += 2; continue }
        if (c == '*') {
            val wrapped = WRAPPED_IMAGE.matchAt(text, i)
            if (wrapped != null) {
                emit(wrapped.range.last + 1, InlinePiece.RemoteImage(wrapped.groupValues[1], ""))
                continue
            }
        }
        val image = c == '!' && text.getOrNull(i + 1) == '['
        val labeled = c == '[' || image
        val link = when {
            image -> imageAt(text, i)
            labeled -> labeledLink(text, i, allowEmpty = true, repairPixiv = true)
            (c == 'h' || c == 'H') && httpAt(text, i) -> wrappedPixivAt(text, i) ?: linkAt(text, i)
            else -> null
        }
        if (link == null) { i++; continue }
        val artwork = PIXIV.matchEntire(link.url)
        when {
            image -> emit(link.end, InlinePiece.RemoteImage(link.url, link.label))
            artwork != null -> emit(link.end, InlinePiece.PixivArtwork(link.url, artwork.groupValues[1]))
            labeled -> i = link.end
            // A partial/escaped explicit link must not fall through to automatic image loading.
            i >= 2 && text[i - 2] == ']' && text[i - 1] == '(' -> i = link.end
            IMAGE_SUFFIX.containsMatchIn(link.url.substringBefore('?').substringBefore('#')) ->
                emit(link.end, InlinePiece.RemoteImage(link.url, ""))
            else -> i = link.end
        }
    }
    if (cursor < text.length) text.substring(cursor).takeIf { it.isNotBlank() }?.let { result += InlinePiece.Prose(it) }
    return result
}
