package com.adong.adchat.ui.markdown

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.adong.adchat.ui.screens.buildBasicInlineMarkdown
import com.adong.adchat.ui.screens.parseMarkdownBlocks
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
    fun nameMarksHideDelimitersAndLeaveUnclosedTextAlone() {
        val spans = readingSpans("门外是*+-沈青*+-，还有*+-未写完")
        assertEquals(
            listOf(
                ReadingSpan.Text("门外是"),
                ReadingSpan.Name("沈青"),
                ReadingSpan.Text("，还有"),
                ReadingSpan.Text("*+-未写完")
            ),
            spans
        )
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

        val blocks = parseMarkdownBlocks("- 第一项\n  - 子项\n___\n正文。")
        assertEquals(listOf(2, 2, 5, 0), blocks.map { it.kind })
        assertEquals(listOf(0, 1, 0, 0), blocks.map { it.indentLevel })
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
