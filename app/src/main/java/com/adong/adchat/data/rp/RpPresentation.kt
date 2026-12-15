package com.adong.adchat.data.rp

import com.adong.adchat.data.TavernRegexScript
import com.adong.adchat.data.rp.prompt.RpMacroContext
import com.adong.adchat.data.rp.prompt.RpMacros
import com.adong.adchat.data.rp.prompt.RpRegex
import com.adong.adchat.data.character.ProsePresentation
import com.adong.adchat.data.character.ProsePresenter
import com.adong.adchat.data.character.ThoughtParser
import com.adong.adchat.data.character.mapProseLiterals
import org.jsoup.parser.Parser

/**
 * Presentation only for RP messages: display-surface regex (preset + allowed card scripts), macros,
 * and card frontends kept as HTML for the sandbox. SillyTavern renders all messages in one page, so a
 * regex-injected <style> styles every later message; per-message sandboxes instead receive the <style>
 * blocks of the scripts that actually matched this message, never every script's CSS.
 */
object RpPresentation {
    private val styleBlock = Regex("(?is)<style[^>]*>(.*?)</style>")
    /** Optional reading-surface flattening for cards designed on a dark page. Off by default. */
    const val FLATTEN_GLASS = "*{box-shadow:none!important;backdrop-filter:none!important;-webkit-backdrop-filter:none!important}"

    fun build(
        content: String,
        role: String,
        depth: Int,
        scripts: List<TavernRegexScript>,
        macros: RpMacroContext,
        flattenGlass: Boolean = false,
        streaming: Boolean = false
    ): ProsePresentation {
        val split = if (role == "assistant") ThoughtParser.split(content, streaming) else null
        val body = split?.body ?: content
        val output = RpRegex.display(body, role, depth, scripts, macros)
        // Preserve the card frontend's own JS template syntax and Tavern substitution semantics.
        val text = if (output.text.contains("<script", true) || output.text.contains("<style", true)) {
            RpMacros.expand(output.text, macros)
        } else mapProseLiterals(output.text) { RpMacros.expand(it, macros) }
        val matched = output.matchedScriptIds.toSet()
        val css = scripts.filter { it.id in matched }
            .flatMap { script -> styleBlock.findAll(script.replaceString).map { it.groupValues[1] } }
            .joinToString("\n")
        val extra = listOfNotNull(FLATTEN_GLASS.takeIf { flattenGlass }, css.takeIf { it.isNotBlank() }).joinToString("\n")
        val blocks = ProsePresenter.nativeBlocks(text, preserveHtmlFragments = true, streaming = streaming).map { block ->
            val html = block.html ?: return@map block
            val closed = closeDetails(html)
            block.copy(html = if (extra.isNotBlank() && !closed.contains(extra)) injectStyle(closed, extra) else closed)
        }
        return ProsePresentation(
            blocks = blocks,
            thinking = split?.thinking?.joinToString("\n\n") { it.text }.orEmpty(),
            thinkingIncomplete = split?.thinking?.any { it.incomplete } == true,
            planning = split?.planning?.joinToString("\n\n") { it.text }.orEmpty(),
            planningIncomplete = split?.planning?.any { it.incomplete } == true
        )
    }

    private val openAttribute = Regex("""(?i)open(?:\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+))?""")

    /** Strip exactly the real attribute, not words in other attributes or quoted script text. */
    internal fun closeDetails(html: String): String {
        if (!html.contains("<details", true) || !html.contains("open", true)) return html
        val doc = Parser.htmlParser().setTrackPosition(true).parseInput(html, "")
        val removals = doc.select("details[open]").mapNotNull { tag ->
            val attr = tag.attributes().firstOrNull { it.key.equals("open", true) } ?: return@mapNotNull null
            val offset = attr.sourceRange().nameRange().start().pos()
            if (offset < 0) return@mapNotNull null
            val match = openAttribute.matchAt(html, offset) ?: return@mapNotNull null
            var start = offset
            while (start > 0 && html[start - 1].isWhitespace()) start--
            start..match.range.last
        }.sortedBy { it.first }
        if (removals.isEmpty()) return html
        return buildString(html.length) {
            var cursor = 0
            removals.forEach { range ->
                append(html, cursor, range.first)
                cursor = range.last + 1
            }
            append(html, cursor, html.length)
        }
    }

    private fun injectStyle(html: String, css: String): String {
        val tag = "<style>$css</style>"
        val head = Parser.htmlParser().setTrackPosition(true).parseInput(html, "").head().sourceRange()
        if (head.isTracked && !head.isImplicit) {
            val end = head.end().pos()
            return html.replaceRange(end, end, tag)
        }
        return "$tag\n$html"
    }
}
