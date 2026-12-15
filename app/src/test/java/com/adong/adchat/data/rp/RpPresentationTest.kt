package com.adong.adchat.data.rp

import com.adong.adchat.data.rp.prompt.RpMacroContext
import com.adong.adchat.data.rp.prompt.RpRegex
import com.adong.adchat.data.character.CharacterCard
import com.adong.adchat.data.character.visibleBody
import com.adong.adchat.ui.markdown.readingInline
import com.adong.adchat.ui.markdown.ReadingKind
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RpPresentationTest {
    private fun card(extensionsRaw: String = "{}") = CharacterCard(
        name = "朝凪", description = "图书管理员", personality = "", scenario = "",
        imported = true, extensionsRaw = extensionsRaw
    )

    private fun build(extensionsRaw: String, content: String, regexEnabled: Boolean = true) = RpPresentation.build(
        content, "assistant", 0,
        if (regexEnabled) RpRegex.scripts(null, card(extensionsRaw)) else emptyList(),
        RpMacroContext(user = "我", char = "朝凪")
    )

    private fun markdownScript(find: String, replace: String): String = JSONObject().put(
        "regex_scripts",
        JSONArray(listOf(JSONObject()
            .put("id", "r").put("scriptName", "r").put("findRegex", find).put("replaceString", replace)
            .put("placement", JSONArray(listOf(2))).put("promptOnly", false).put("markdownOnly", true)))
    ).toString()

    @Test
    fun displayRegexTransformsIntoReadableBlocks() {
        val extensions = markdownScript("/<state>[\\s\\S]*?</state>/g", "")
        val presentation = build(extensions, "正文<state>hp=10</state>结尾", true)
        val text = presentation.blocks.joinToString("\n") { it.text }
        assertTrue(text.contains("正文"))
        assertTrue(text.contains("结尾"))
        assertFalse(text.contains("<state>"))
    }

    @Test
    fun rawHtmlGreetingRoutesToSandbox() {
        val raw = "<script>console.log('contained')</script><div class='panel'>你好，世界。</div>"
        val presentation = build("{}", raw, true)
        val html = presentation.blocks.single { it.html != null }.html!!
        assertTrue(html.contains("你好，世界。"))
    }

    @Test
    fun htmlFragmentsKeepBubblesAndGainMatchedStyles() {
        val extensions = markdownScript("/<bubble\\/>/g", "<style>.x-card{color:red}</style>")
        val content = "正文段落<bubble/>\n<div class=\"tw-item\">推文内容</div>\n<details class=\"x-card\" open><summary>Post</summary>气泡内容</details>"
        val presentation = build(extensions, content, true)
        assertTrue(presentation.blocks.any { it.text.startsWith("正文段落") })
        val html = presentation.blocks.single { it.html != null }.html!!
        assertTrue(html.contains(".x-card{color:red}"))
        assertTrue(html.contains("tw-item"))
        assertTrue(html.contains("气泡内容"))
        assertTrue(presentation.blocks.none { it.title != null })
    }

    @Test
    fun substantialFencedHtmlBecomesSandboxBlock() {
        val document = "<!DOCTYPE html><html><head><style>.x{color:red}</style></head><body><div class='panel'>面板内容</div></body></html>"
        val extensions = markdownScript("/<panel>/g", "```\n$document\n```")
        val presentation = build(extensions, "<panel>", true)
        assertTrue(presentation.blocks.any { it.html != null && it.html!!.contains("面板内容") })
    }

    @Test
    fun regexDisabledKeepsRawContent() {
        val extensions = markdownScript("/<state>[\\s\\S]*?</state>/g", "")
        val presentation = build(extensions, "正文<state>x</state>结尾", false)
        assertEquals("正文<state>x</state>结尾", presentation.blocks.joinToString("") { it.text })
    }

    @Test
    fun unmatchedScriptStylesStayOut() {
        val extensions = markdownScript("/never-match/", "<style>.leak{color:red}</style>")
        val presentation = build(extensions, "<div class=\"panel\">内容</div>")
        assertFalse(presentation.blocks.any { it.html?.contains(".leak") == true })
    }

    @Test
    fun panelTitledCardDocumentIsNotSwallowed() {
        val doc = "<!DOCTYPE html><html><head><title>状态面板</title></head><body><div>HP 10</div></body></html>"
        val presentation = build("{}", "```html\n$doc\n```")
        assertTrue(presentation.blocks.any { it.html?.contains("HP 10") == true })
    }

    @Test
    fun inlineTagLineStaysProse() {
        val presentation = build("{}", "<em>她轻声说</em>，然后离开了。")
        assertTrue(presentation.blocks.none { it.html != null })
    }

    @Test fun nameStyleSurvivesMixedInlineHtmlAndImageFallbacks() {
        val result = build("{}", "她遇到**<n>{{char}}</n>**<br><img alt='纸船'>，<i>等你</i>。")
        val text = readingInline(result.blocks.single().text)
        assertEquals("她遇到朝凪\n纸船，等你。", text.text)
        assertEquals(setOf(ReadingKind.Name, ReadingKind.Bold, ReadingKind.Emphasis), text.ranges.map { it.kind }.toSet())
        assertEquals(text.text, result.visibleBody())
    }

    @Test fun preservesAdjacentTextWhenCardContainsPanelTitleAndScriptStrings() {
        val result = build("{}", "甲 <html><title>状态面板</title><body>白昼</body></html> 乙").visibleBody()
        assertTrue(result.contains("甲"))
        assertTrue(result.contains("白昼"))
        assertTrue(result.contains("乙"))
        val html = "<div><script>const t='<div>'</script>正文</div>"
        val blocks = build("{}", html + "\n**后文**").blocks
        assertEquals(html, blocks.first().html)
        assertEquals("**后文**", blocks.last().text)
    }

    @Test fun closesOnlyRealOpenAttributeAndLeavesScriptsAsWritten() {
        val html = "<script>const tip='<details open>';</script>" +
            "<details data-title='门 open now' open=\"\"><summary>展开</summary>正文</details>"
        assertEquals(html.replace(" open=\"\"", ""), RpPresentation.closeDetails(html))
        assertEquals("<details>正文</details>", RpPresentation.closeDetails("<details OPEN='true'>正文</details>"))
    }

    @Test fun bodyCopyOmitsThoughtsStyleScriptAndClosedDetailsWithoutReplayingTheMacros() {
        val html = "<div><style>.x{color:red}</style><script>bad()</script><span hidden>隐文</span>" +
            "<details open><summary>题名</summary>折叠</details><b>终章</b></div>"
        val reply = build("{}", "<think>推敲</think><konatan_planning~>规划</konatan_planning~><n>{{char}}</n>\n$html")
        val body = reply.visibleBody()
        for (value in listOf("朝凪", "题名", "终章")) assertTrue(body, body.contains(value))
        for (value in listOf("推敲", "规划", "bad()", "折叠", "隐文", "color", "<", "**")) {
            assertFalse(body, body.contains(value))
        }
        assertEquals("推敲", reply.thinking)
        assertEquals(body, reply.visibleBody())
        assertTrue(build("{}", "<script>console.log('foo')</script>").blocks.isEmpty())
    }

    @Test fun codeExamplesKeepTagsAndMacrosWhileSurroundingProseIsFormatted() {
        val code = "<br/>{{user}}<think>示例</think>"
        val body = build("{}", "见 `$code`，<b>继续</b>\n~~~xml\n$code\n~~~\n后文")
        assertTrue(body.thinking.isEmpty())
        assertEquals("见 $code，继续\n\n$code\n\n后文", body.visibleBody())
        assertTrue(body.blocks[1].text.startsWith("~~~xml"))
    }

    @Test fun streamingUsesTheSameLiteralAwareThoughtSplit() {
        val body = RpPresentation.build("说明 `<think>` 后文<thin", "assistant", 0, emptyList(),
            RpMacroContext(), streaming = true)
        assertEquals("说明 <think> 后文", body.visibleBody())
        assertTrue(body.thinking.isEmpty())
    }
}
