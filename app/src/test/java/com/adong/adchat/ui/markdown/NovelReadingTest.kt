package com.adong.adchat.ui.markdown

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.adong.adchat.ui.screens.buildBasicInlineMarkdown
import com.adong.adchat.ui.screens.buildReadingInlineMarkdown
import com.adong.adchat.ui.screens.parseMarkdownBlocks
import com.adong.adchat.ui.screens.quoteReplySnippet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelReadingTest {
    @Test
    fun chapterLineBecomesHeadingButLongProseDoesNot() {
        assertTrue(isChapterHeading("第一章 雨夜"))
        assertTrue(isChapterHeading("Chapter 3"))
        assertFalse(isChapterHeading("第一章" + "雨".repeat(40)))
        assertFalse(isChapterHeading("他走进第一章提到的那条巷子。"))
    }

    @Test
    fun starredActionIsNotAListAndLongStarDoesNotEmphasize() {
        assertTrue(isStarredProseLine("* 他低声说*"))
        assertFalse(isStarredProseLine("* 一条普通列表"))
        assertTrue(emphasisSpanAllowed("微微一笑"))
        assertTrue(emphasisSpanAllowed("终于开口，把后面一句斜体。"))
        assertFalse(emphasisSpanAllowed("星".repeat(401)))
    }

    @Test
    fun nameMarksSupportNewAndHistoricalFormats() {
        for (mark in listOf("<n>沈青</n>", "<N>沈青</n>", "＜N＞沈青＜/N＞", "*+-沈青*+-", "/..沈青../")) {
            assertEquals(
                mark,
                listOf(ReadingSpan.Text("门外是"), ReadingSpan.Name("沈青"), ReadingSpan.Text("。")),
                readingSpans("门外是$mark。")
            )
        }
    }

    @Test
    fun malformedMarksAndInlineCodeRemainLiteral() {
        val literals = listOf(
            "<n>未写完", "*+-未写完", "<n> </n>", "<n>沈\n青</n>", "<n>沈\r青</n>",
            "<n>沈<青</n>", "<n>沈＞青</n>", "<n>${"青".repeat(25)}</n>", "`<n>foo</n>`", "`` `<n>foo</n>` ``"
        )
        for (literal in literals) {
            assertEquals(literal, listOf(ReadingSpan.Text(literal)), readingSpans(literal))
        }
        val name = "𠮷".repeat(24)
        assertEquals(listOf(ReadingSpan.Name(name)), readingSpans("<n>$name</n>"))
        val multiline = parseMarkdownBlocks("她遇见<n>沈\n青</n>。")
        assertEquals(listOf(ReadingSpan.Text("她遇见<n>沈\n青</n>。")), readingSpans(multiline.single().text))
    }

    @Test
    fun incompleteStreamingMarksHideDelimitersUntilComplete() {
        val prefix = ReadingSpan.Text("门外是")
        for (opening in listOf("<", "<n", "<n>", "＜", "＜N", "＜N＞")) {
            assertEquals(listOf(prefix), readingSpans("门外是$opening", streaming = true))
        }
        assertEquals(listOf(prefix, ReadingSpan.Name("沈")), readingSpans("门外是<n>沈", streaming = true))
        for (tail in listOf("", "<", "</", "</n", "</N>")) {
            assertEquals(listOf(prefix, ReadingSpan.Name("沈青")), readingSpans("门外是<n>沈青$tail", streaming = true))
        }
        assertEquals(listOf(prefix, ReadingSpan.Name("沈青")), readingSpans("门外是＜N＞沈青＜/n", streaming = true))
        val unclosed = "门外是<n>沈青</n"
        assertEquals(listOf(ReadingSpan.Text(unclosed)), readingSpans(unclosed))
    }

    @Test
    fun stripNameMarksCleansProseButKeepsCodeAndLineEndings() {
        val code = "`<n>foo</n>` 和 `` `*+-foo*+-` ``\r\n" +
            "````html\r\n<n>示例</n>\r\n```\r\n*+-示例*+-\r\n````\r\n" +
            "  ~~~kotlin\r\nval name = \"/..示例../\"\r\n  ~~~\r\n"
        val original = "<\u2060N>沈\u200b青</N>、＜n＞秦川＜/N＞、*+-林晚*+-、/..顾宁../\r\n$code<n>柳白</n>，<n>未关闭"
        assertEquals("沈青、秦川、林晚、顾宁\r\n${code}柳白，<n>未关闭", stripNameMarks(original))
        assertEquals("```\n<n>代码</n>", stripNameMarks("```\n<n>代码</n>"))
        val quotedCode = "说明 `\n> ```\n> `\n> <n>代码</n>\n> ```\n"
        assertEquals("${quotedCode}秦川", stripNameMarks("$quotedCode<n>秦川</n>"))
    }

    @Test
    fun quoteReplyTruncatesOnlyAfterCleaningNameMarksAndWhitespace() {
        val opening = "门外是沈青 和林晚。"
        val tail = "风".repeat(96 - opening.length)
        val source = " \n门外是<n>沈\u200b青</n>\n\t和*+-林晚*+-。$tail"
        assertEquals(opening + tail, quoteReplySnippet(source))
        assertEquals("$opening$tail…", quoteReplySnippet("${source}雨"))
    }

    @Test
    fun tableCopyStripsNamesAndKeepsInlineCodeExamples() {
        val table = parseMarkdownTableAt(
            listOf("| 人物 | 示例 |", "| --- | --- |", "| <n>沈\u2060青</n> | `<n>foo</n>` |"),
            headerIndex = 0
        )!!.table
        assertEquals("人物\t示例\n沈青\t`<n>foo</n>`", markdownTableToTsv(table))
    }

    @Test
    fun inlineMarkdownAnnotatesOnlyNameCharactersAndKeepsLinkAndCodeStyles() {
        val linkColor = Color.Blue
        val codeBg = Color.Gray.copy(alpha = 0.92f)
        val input = "『<n>沈青</n>』 [链接](https://example.com) `<n>**示例**</n>` <N>林</n"
        val rendered = buildReadingInlineMarkdown(
            input, {}, emptyList(), linkColor, Color.Red, Color.LightGray, Color.DarkGray, codeBg, streaming = true
        )
        assertEquals("『沈青』 链接 <n>**示例**</n> 林", rendered.text)
        val annotations = rendered.getStringAnnotations("aster-proper-name", 0, rendered.length)
        assertEquals(listOf("沈青", "林"), annotations.map { it.item })
        assertEquals(listOf(1 to 3, rendered.lastIndex to rendered.length), annotations.map { it.start to it.end })
        annotations.forEach { name ->
            val style = rendered.spanStyles.single { it.start < name.end && it.end > name.start }.item
            assertEquals(FontWeight.Medium, style.fontWeight)
            assertEquals(Color.Unspecified, style.color)
            assertNull(style.textDecoration)
        }
        val link = rendered.getLinkAnnotations(0, rendered.length).single().item as LinkAnnotation.Clickable
        assertEquals(linkColor, link.styles?.style?.color)
        val codeStyle = rendered.spanStyles.single { it.item.fontFamily == FontFamily.Monospace }.item
        assertEquals(codeBg, codeStyle.background)
        assertEquals(Color.Red, codeStyle.color)
    }

    @Test
    fun singleLineBreaksReflowInsideOneParagraph() {
        val paragraph = StringBuilder()
        joinProseLine(paragraph, "雅儿贝德的额角渗出了一滴冷汗，")
        joinProseLine(paragraph, "背后那对漆黑的羽翼紧绷到了极致。")
        joinProseLine(paragraph, "She looked up.")
        assertEquals(
            "雅儿贝德的额角渗出了一滴冷汗，背后那对漆黑的羽翼紧绷到了极致。 She looked up.",
            paragraph.toString()
        )
    }

    @Test
    fun cjkDialogueAndCompletedSentencesSplitIntoSeparateBlocksWhileMidClauseWrapsReflow() {
        val dialogue = """
            她推开门，冷风瞬间灌进走廊。
            “你还没睡？”她轻声问。
            “等你呢。”他合上手里的书。
        """.trimIndent()
        val blocks = parseMarkdownBlocks(dialogue)
        assertEquals(3, blocks.size)
        assertEquals("她推开门，冷风瞬间灌进走廊。", blocks[0].text)
        assertEquals("“你还没睡？”她轻声问。", blocks[1].text)
        assertEquals("“等你呢。”他合上手里的书。", blocks[2].text)

        val wrapped = "雅儿贝德的额角渗出了一滴冷汗，\n背后那对漆黑的羽翼紧绷到了极致。"
        val merged = parseMarkdownBlocks(wrapped)
        assertEquals(1, merged.size)
        assertEquals("雅儿贝德的额角渗出了一滴冷汗，背后那对漆黑的羽翼紧绷到了极致。", merged[0].text)
    }

    @Test
    fun nestedListsAndHorizontalRulesParseCleanly() {
        assertNull(parseListItemLine("* 她轻声叹了口气*"))
        val top = parseListItemLine("- 一级条目")
        val nested = parseListItemLine("  - 二级条目")
        val ordered = parseListItemLine("    2. 三级编号")
        assertNotNull(top)
        assertEquals(0, top!!.indentLevel)
        assertEquals("•", top.marker)
        assertNotNull(nested)
        assertEquals(1, nested!!.indentLevel)
        assertEquals("◦", nested.marker)
        assertNotNull(ordered)
        assertEquals(2, ordered!!.indentLevel)
        assertEquals("2.", ordered.marker)

        val blocks = parseMarkdownBlocks("- 第一项\n  - 子项\n    2. 编号\n___\n正文。\n***\n◇\n※\n- - -")
        assertEquals(listOf(2, 2, 2, 6, 0, 5, 5, 5, 6), blocks.map { it.kind })
        assertEquals(listOf(0, 1, 2), blocks.take(3).map { it.indentLevel })
        assertTrue(blocks[2].ordered)
    }

    @Test
    fun cjkEmphasisAvoidsFauxItalicSkewWhileLatinKeepsTrueItalic() {
        val emphasisColor = Color(0xFF444444)
        val cjk = buildBasicInlineMarkdown(
            text = "*她轻声说道*，然后*quietly*转身。",
            confirmLink = {},
            citations = emptyList(),
            nameInk = Color.Blue,
            accentInk = Color.Red,
            accentSoft = Color.LightGray,
            emphasisInk = emphasisColor,
            codeBg = Color.Gray
        )
        assertEquals("她轻声说道，然后quietly转身。", cjk.text)
        val cjkSpan = cjk.spanStyles.first { it.start == 0 && it.end == 5 }.item
        assertNull(cjkSpan.fontStyle)
        assertEquals(emphasisColor, cjkSpan.color)

        val latinStart = cjk.text.indexOf("quietly")
        val latinSpan = cjk.spanStyles.first { it.start == latinStart && it.end == latinStart + 7 }.item
        assertEquals(FontStyle.Italic, latinSpan.fontStyle)

        val boldItalicCjk = buildBasicInlineMarkdown(
            text = "***重要结论***：",
            confirmLink = {},
            citations = emptyList(),
            nameInk = Color.Blue,
            accentInk = Color.Red,
            accentSoft = Color.LightGray,
            emphasisInk = emphasisColor,
            codeBg = Color.Gray
        )
        assertEquals("重要结论：", boldItalicCjk.text)
        val boldSpan = boldItalicCjk.spanStyles.first { it.start == 0 && it.end == 4 }.item
        assertEquals(FontWeight.Bold, boldSpan.fontWeight)
        assertNull(boldSpan.fontStyle)
    }
}
