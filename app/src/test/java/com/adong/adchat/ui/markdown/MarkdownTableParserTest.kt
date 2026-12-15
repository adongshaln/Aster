package com.adong.adchat.ui.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTableParserTest {
    @Test
    fun parsesAlignmentAndRows() {
        val lines = listOf(
            "| 项目 | 状态 | 耗时 |",
            "| :--- | :---: | ---: |",
            "| SSE 解析 | 完成 | 120 ms |",
            "| 安全续传 | 完成 | 1.4 s |",
            "",
            "后续文本"
        )

        val match = parseMarkdownTableAt(lines, 0)

        assertNotNull(match)
        assertEquals(listOf("项目", "状态", "耗时"), match!!.table.header)
        assertEquals(
            listOf(MarkdownTableAlignment.Start, MarkdownTableAlignment.Center, MarkdownTableAlignment.End),
            match.table.alignments
        )
        assertEquals(2, match.table.rows.size)
        assertEquals(4, match.nextLineIndex)
    }

    @Test
    fun keepsEscapedAndInlineCodePipesInsideCells() {
        val cells = splitMarkdownTableRow("| `a | b` | A \\| B | **完成** |")

        assertEquals(listOf("`a | b`", "A | B", "**完成**"), cells)
    }

    @Test
    fun toleratesRowsWithMissingOrExtraCells() {
        val match = parseMarkdownTableAt(
            listOf(
                "名称 | 说明",
                "--- | ---",
                "A | 第一项 | 多余内容",
                "B |"
            ),
            0
        )

        assertNotNull(match)
        assertEquals(listOf("A", "第一项 | 多余内容"), match!!.table.rows[0])
        assertEquals(listOf("B", ""), match.table.rows[1])
    }

    @Test
    fun convertsHtmlBreaksAndExportsTsv() {
        val match = parseMarkdownTableAt(
            listOf("| 名称 | 说明 |", "| --- | --- |", "| A | 第一行<br>第二行 |"),
            0
        )!!

        assertEquals("第一行\n第二行", match.table.rows.single()[1])
        assertEquals("名称\t说明\nA\t第一行 第二行", markdownTableToTsv(match.table))
    }

    @Test
    fun preservesBlankTemplateRowsAndAllFollowingRecordsAndExportsTheirPosition() {
        val source = listOf("| 事项 | 负责人 | 截止日期 |", "| --- | --- | --- |",
            "|  |  |  |", "| 复核 | 小苏 | 周五 |", "||||", "", "其他内容")
        val match = parseMarkdownTableAt(source, 0)!!
        assertEquals(5, match.nextLineIndex)
        assertEquals(listOf(listOf("", "", ""), listOf("复核", "小苏", "周五"),
            listOf("", "", "")), match.table.rows)
        assertEquals("事项\t负责人\t截止日期\n\t\t\n复核\t小苏\t周五\n\t\t", markdownTableToTsv(match.table))
    }

    @Test
    fun explicitEmptyCellsAllowOneColumnButAStandalonePipeStillTerminates() {
        val rows = listOf("| 名称 |", "| --- |", "||", "|", "正文")
        val match = parseMarkdownTableAt(rows, 0)!!
        assertEquals(3, match.nextLineIndex)
        assertEquals(listOf(listOf("")), match.table.rows)
        val uneven = parseMarkdownTableAt(listOf("A|B", "---|---", "|||||", "C|D", "# Next"), 0)!!
        assertEquals(listOf(listOf("", ""), listOf("C", "D")), uneven.table.rows)
    }

    @Test
    fun rejectsOrdinaryTextAndDetectsRealTable() {
        assertFalse(parseMarkdownTableAt(listOf("这是 A | B 的普通说明。", "下一行仍是正文。"), 0) != null)
        assertTrue(parseMarkdownTableAt(listOf("A | B", "--- | ---", "1 | 2"), 0) != null)
    }
}
