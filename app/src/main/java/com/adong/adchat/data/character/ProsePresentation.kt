package com.adong.adchat.data.character

import androidx.compose.runtime.Immutable
import com.adong.adchat.data.TavernPreset
import com.adong.adchat.data.TavernPresetRuntime
import com.adong.adchat.data.TavernRegexOutput
import com.adong.adchat.ui.markdown.imageAt
import com.adong.adchat.ui.markdown.isMarkdownEscape
import com.adong.adchat.ui.markdown.markdownFences
import com.adong.adchat.ui.markdown.readingInline
import com.adong.adchat.ui.markdown.structuredMessageParts
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

@Immutable
data class ProseBlock(val text: String, val title: String? = null, val html: String? = null)

@Immutable
data class ProsePresentation(
    val planning: String = "",
    val planningIncomplete: Boolean = false,
    val blocks: List<ProseBlock> = emptyList(),
    val skippedScripts: List<String> = emptyList(),
    val showPlanningStatus: Boolean = false,
    val thinking: String = "",
    val thinkingIncomplete: Boolean = false
)

/** Presentation only: never writes cleaned text back to message history or request context. */
object ProsePresenter {
    private val htmlMarker = Regex(
        """(?i)</?(?:html|head|body|style|script|noscript|title|meta|link|object|iframe|template|svg|canvas|embed|details|summary|div|span|p|section|article|options|current_event|progress|tucao|konatan_chat|h[1-6]|br|b|i|strong|em|u|s|del|strike|q|blockquote|img|li|ol|ul|pre|code|table|tr|th|td|a|small|mark|font|ruby)(?=[\s/>])"""
    )
    private val substantialHtml = Regex("<style|<!doctype|class=[\"']", RegexOption.IGNORE_CASE)
    private val frontend = Regex("""(?i)<(?:div|details|style|script|section|article|table|body|html)\b|<!doctype|\bclass\s*=""")
    private val codeWrapper = Regex("""(?is)^<(pre|code)\b(?:[^>"']++|"[^"]*"|'[^']*')*>""")
    private val nestedCode = Regex("""(?is)^\s*<code\b[^>]*>(.*)</code\s*>\s*$""")
    private val codeClose = Regex("""(?i)</(?:pre|code)\s*>$""")
    private val nameDelimiter = Regex("""(?i)</?n\s*>""")
    private val inert = "script,style,link,meta,head,title,iframe,object,embed,svg,canvas,template,video,audio,noscript"
    private val labels = mapOf("options" to "后续选项", "current_event" to "当前事件",
        "progress" to "剧情进展", "tucao" to "旁白", "konatan_chat" to "闲聊")
    private val bridgeToken = com.adong.adchat.ui.components.HtmlPreviewDocument.PANEL_TOKEN
    private val bridgeScript = Regex("<script[^>]*>[^<]*${Regex.escape(bridgeToken)}[^<]*</script>", RegexOption.IGNORE_CASE)
    private val echoedInputPrefix = Regex("^【(?:LAST_USER_INPUT|HISTORICAL_USER_INPUT)】\\s*")
    private val panelTitle = Regex("(?is)<title[^>]*>(.*?)</title>")

    private fun generatedPanelDocument(document: String, rp: Boolean = false): Boolean {
        // RP card frontends often title their status bar "状态面板"; only Aster's own marker counts there.
        if (rp) return document.contains(com.adong.adchat.ui.components.HtmlPreviewDocument.PANEL_CAPTURE_MARKER) &&
            document.contains(bridgeToken)
        val lower = document.lowercase()
        if (!lower.contains("<html") && !lower.contains("<!doctype")) return false
        val title = panelTitle.find(document)?.groupValues?.get(1)?.trim().orEmpty()
        return title.contains("面板")
    }

    fun present(raw: String, preset: TavernPreset?, role: String, depth: Int,
                regexEnabled: Boolean, streaming: Boolean): ProsePresentation {
        val body = if (role == "assistant") echoedInputPrefix.replace(raw.trimStart(), "") else raw
        val split = if (role == "assistant") ThoughtParser.split(body, streaming) else ThoughtSplit(raw, emptyList(), emptyList())
        val output = if (preset != null && !streaming) {
            TavernPresetRuntime.display(preset, split.body, role, depth, regexEnabled)
        } else TavernRegexOutput(split.body, 0, emptyList())
        return ProsePresentation(
            planning = split.planning.joinToString("\n\n") { it.text },
            planningIncomplete = split.planning.any { it.incomplete },
            blocks = nativeBlocks(output.text, streaming = streaming), skippedScripts = output.skippedScripts,
            showPlanningStatus = preset != null || split.planning.isNotEmpty(),
            thinking = split.thinking.joinToString("\n\n") { it.text },
            thinkingIncomplete = split.thinking.any { it.incomplete }
        )
    }

    /** Keep code untouched. A card's unlabelled fence convention means prose, unlike a code example. */
    fun nativeBlocks(source: String, preserveHtmlFragments: Boolean = false, streaming: Boolean = false): List<ProseBlock> {
        val result = mutableListOf<ProseBlock>()
        var cursor = 0
        for (fence in markdownFences(source)) {
            appendSegment(source.substring(cursor, fence.start), result, preserveHtmlFragments)
            val content = fence.code
            if (fence.language.lowercase() in setOf("html", "htm") || (fence.language.isEmpty() && htmlMarker.containsMatchIn(content))) {
                val document = stripBridgeArtifacts(content)
                when {
                    generatedPanelDocument(document, preserveHtmlFragments) -> Unit
                    preserveHtmlFragments && com.adong.adchat.ui.components.HtmlPreviewDocument.isFrontend(document) ->
                        result += ProseBlock("", html = document)
                    document.length >= 80 && substantialHtml.containsMatchIn(document) -> result += ProseBlock("", html = document)
                    else -> appendSegment(content, result, preserveHtmlFragments)
                }
            } else if (fence.language.isEmpty()) {
                appendSegment(content, result, preserveHtmlFragments)
            } else result += ProseBlock(source.substring(fence.start, fence.endExclusive))
            cursor = fence.endExclusive
        }
        appendSegment(source.substring(cursor), result, preserveHtmlFragments, streaming)
        return result
    }

    /**
     * Track the real source offsets, not counts of opening brackets per line. A JavaScript string
     * containing "<div>" must not capture subsequent paragraphs. Never serialize the parsed DOM
     * back into an executable frontend: scripts, attributes and template literals stay byte-for-byte.
     */
    private fun appendSegment(
        source: String, result: MutableList<ProseBlock>, rp: Boolean, streaming: Boolean = false
    ) {
        if (!rp || !frontend.containsMatchIn(source)) {
            appendFragment(source, result, rp, streaming)
            return
        }
        val masked = StringBuilder(source)
        for (range in proseCodeRanges(source, streaming)) {
            for (i in range) if (masked[i] == '<') masked[i] = ' '
        }
        val doc = Parser.htmlParser().setTrackPosition(true).parseInput(masked.toString(), "")
        val elements = doc.select("html,body,div,section,article,table,details,style,script,[class]").asSequence()
            .filter { it.sourceRange().isTracked && !it.sourceRange().isImplicit }
            .sortedBy { it.sourceRange().start().pos() }
        var cursor = 0
        var start = -1
        var end = -1
        var scriptOnly = true
        var lastLineStart = 0
        var searchedTo = 0
        fun flush() {
            if (start < 0) return
            appendFragment(source.substring(cursor, start), result, true)
            val block = source.substring(start, end)
            if (!scriptOnly && !generatedPanelDocument(block, true)) result += ProseBlock("", html = block)
            cursor = end
            start = -1
            scriptOnly = true
        }
        for (element in elements) {
            val from = element.sourceRange().start().pos()
            if (from < end) continue
            val close = element.endSourceRange()
            val to = if (close.isTracked) close.end().pos() else element.sourceRange().end().pos()
            if (to <= from || to > source.length) continue
            val attached = start >= 0 && source.substring(end, from).isBlank()
            if (!attached) {
                flush()
                while (searchedTo < from) {
                    if (source[searchedTo] == '\r' || source[searchedTo] == '\n') lastLineStart = searchedTo + 1
                    searchedTo++
                }
                var prefix = lastLineStart
                while (prefix < from && source[prefix].isWhitespace()) prefix++
                if (prefix < from && !source.startsWith("<!doctype", prefix, true)) continue
                start = prefix
            }
            end = to
            if (element.normalName() != "script") scriptOnly = false
        }
        flush()
        appendFragment(source.substring(cursor), result, true, streaming)
    }

    /** Remove our own panel-bridge scripts so a re-presented bridged document stays stable. */
    private fun stripBridgeArtifacts(source: String): String {
        if (!source.contains(bridgeToken)) return source.trim()
        return bridgeScript.replace(source, "").trim()
    }

    /**
     * Keep literal Markdown examples and Aster delimiters as text when a paragraph also contains
     * HTML. This escaping is strictly for the inert parser, never the card sandbox.
     */
    private fun protectedHtml(source: String, streaming: Boolean): String = buildString(source.length) {
        var cursor = 0
        fun plain(end: Int) {
            append(nameDelimiter.replace(source.substring(cursor, end)) { "&lt;" + it.value.drop(1) })
        }
        for (range in proseCodeRanges(source, streaming)) {
            plain(range.first)
            val literal = source.substring(range)
            if (literal.startsWith("<")) {
                // Treat markup inside code as an example. Decode entities only once via Jsoup.
                val header = codeWrapper.find(literal)?.value
                if (header == null) {
                    append(literal.replace("<", "&lt;"))
                } else {
                    val closing = codeClose.find(literal)?.value.orEmpty()
                    val body = literal.substring(header.length, literal.length - closing.length)
                    val sample = if (header.startsWith("<pre", true)) {
                        nestedCode.matchEntire(body)?.groupValues?.get(1) ?: body
                    } else body
                    append(header).append(sample.replace("<", "&lt;")).append(closing)
                }
            } else {
                append(literal.replace("&", "&amp;").replace("<", "&lt;"))
            }
            cursor = range.last + 1
        }
        plain(source.length)
    }

    private fun appendFragment(
        source: String, result: MutableList<ProseBlock>, rp: Boolean, streaming: Boolean = false,
        preview: Boolean = false
    ) {
        if (source.isBlank()) return
        if (!preview && generatedPanelDocument(source, rp)) return
        if (!htmlMarker.containsMatchIn(source)) {
            result += ProseBlock(source.trim())
            return
        }
        val body = Jsoup.parseBodyFragment(protectedHtml(source, streaming)).body()
        body.select(inert).remove()
        if (preview) {
            body.select("[hidden], [aria-hidden=true]").remove()
            body.select("details:not([open])").forEach { details ->
                details.childNodes().toList().filterNot { it is Element && it.normalName() == "summary" }
                    .forEach(Node::remove)
            }
        }
        val text = StringBuilder()
        fun flush() {
            text.toString().trim().takeIf(String::isNotEmpty)?.let { result += ProseBlock(it) }
            text.clear()
        }
        fun line() {
            if (text.isNotEmpty() && text.last() != '\n') text.append('\n')
        }
        fun visit(node: Node, depth: Int) {
            when (node) {
                is TextNode -> text.append(node.wholeText)
                is Element -> {
                    val name = node.normalName()
                    when (name) {
                        "br" -> { text.append('\n'); return }
                        "img" -> { text.append(node.attr("alt").ifBlank { "〔图片〕" }); return }
                        "code", "pre" -> {
                            val literal = node.wholeText()
                            val width = (Regex("`+").findAll(literal).maxOfOrNull { it.value.length } ?: 0) + 1
                            val ticks = "`".repeat(width)
                            if (name == "pre") line()
                            text.append(ticks).append(literal).append(ticks)
                            if (name == "pre") line()
                            return
                        }
                    }
                    if (!preview && (name == "details" || name in labels)) {
                        flush()
                        val summary = node.children().firstOrNull { it.normalName() == "summary" }
                        val title = when {
                            summary?.hasClass("k-sum-s") == true -> "剧情摘要"
                            summary?.hasClass("tucao") == true -> "补充对话"
                            node.hasClass("kz-w") -> "事件记录"
                            else -> summary?.text()?.takeIf(String::isNotBlank) ?: labels[name] ?: "补充内容"
                        }
                        node.childNodes().filter { it !== summary }.forEach { visit(it, depth + 1) }
                        text.toString().trim().takeIf(String::isNotEmpty)?.let { result += ProseBlock(it, title) }
                        text.clear()
                        return
                    }
                    if (node.isBlock || name == "summary") line()
                    if (name == "li") text.append("• ")
                    val marker = when (name) {
                        "strong", "b", "summary", "th" -> "**"
                        "em", "i" -> "*"
                        "del", "s", "strike" -> "~~"
                        else -> ""
                    }
                    if (name.length == 2 && name[0] == 'h' && name[1] in '1'..'6') {
                        text.append("#".repeat(name[1].digitToInt())).append(' ')
                    }
                    val start = text.length
                    text.append(marker)
                    if (depth >= 128) text.append(node.wholeText())
                    else node.childNodes().forEach { visit(it, depth + 1) }
                    if (text.length == start + marker.length) text.setLength(start) else text.append(marker)
                    if (node.isBlock || name == "summary") line()
                }
            }
        }
        body.childNodes().forEach { visit(it, 0) }
        flush()
    }

    /** Static text only. No dynamic DOM, embedded scripts, model calls or resource requests. */
    internal fun inertMarkdown(fragment: String): String {
        val blocks = mutableListOf<ProseBlock>()
        appendFragment(fragment, blocks, rp = true, preview = true)
        return blocks.joinToString("\n\n") { it.text }
    }
}

/** Transform text without consuming examples. Card authors also use bare and HTML fences as prose. */
internal fun mapProseLiterals(text: String, transform: (String) -> String): String {
    if ('`' !in text && '<' !in text && '~' !in text) return transform(text)
    val ranges = proseCodeRanges(text)
    if (ranges.isEmpty()) return transform(text)
    val proseFences = markdownFences(text).filter { it.language.lowercase() in setOf("", "html", "htm") }
        .mapTo(mutableSetOf()) { it.start }
    return buildString(text.length) {
        var cursor = 0
        for (range in ranges) {
            if (range.first in proseFences) continue
            if (range.first > cursor) append(transform(text.substring(cursor, range.first)))
            append(text, range.first, range.last + 1)
            cursor = range.last + 1
        }
        if (cursor < text.length) append(transform(text.substring(cursor)))
    }
}

private val localImage = Regex("""(?i)!\[([^\[\]\r\n]*)]\((?!https?:)[^)\r\n]+\)""")

/** Reading-only image fallback. HTTP destinations share the balanced Markdown scanner. */
internal fun imageLabels(text: String): String {
    if ("![" !in text) return text
    return buildString(text.length) {
        var i = 0
        while (i < text.length) {
            if (isMarkdownEscape(text, i)) {
                append(text, i, i + 2)
                i += 2
                continue
            }
            if (text[i] == '!') {
                val remote = imageAt(text, i)
                val local = if (remote == null) localImage.matchAt(text, i) else null
                val label = remote?.label ?: local?.groupValues?.get(1)
                if (label != null) {
                    append(label.ifBlank { "〔图片〕" })
                    i = remote?.end ?: (requireNotNull(local).range.last + 1)
                    continue
                }
            }
            append(text[i++])
        }
    }
}

/** Use the already-rendered blocks. A second macro pass could reroll dice or modify variables. */
internal fun ProsePresentation.visibleBody(): String = blocks.mapNotNull { block ->
    if (block.title != null) return@mapNotNull null
    val source = block.html?.let(ProsePresenter::inertMarkdown) ?: block.text
    structuredMessageParts(source).joinToString("") { part ->
        if (part.fence != null) part.content else readingInline(mapProseLiterals(part.content, ::imageLabels)).text
    }.takeIf(String::isNotBlank)
}.joinToString("\n\n")
