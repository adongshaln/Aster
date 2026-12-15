package com.adong.adchat.ui.markdown

import org.junit.Assert.*
import org.junit.Test

class MarkupIsolationTest {
    @Test fun imageUrlsNeverAbsorbFollowingProse() {
        val address = "https://img.test/x.png?size=1"
        for (breaks in listOf("\n", "\r\n", "\n\n", " \n\t")) {
            for (tail in listOf("下一段内容", "private-note", "/secret.txt", "/image.jpg", "姓名：沈青")) {
                assertEquals(listOf(InlinePiece.RemoteImage(address, ""), InlinePiece.Prose(breaks + tail)),
                    splitInlineImages(address + breaks + tail))
            }
        }
        assertEquals(InlinePiece.RemoteImage(address, ""), splitInlineImages(address + "。还有一段").first())
    }

    @Test fun literalCodeAndOrdinaryLinksCannotSpawnAnImage() {
        listOf("`![头像](https://img.test/a.png)`", "``https://example.test/a.jpg``",
            "`https://www.pixiv.net/artworks/97224444`", "`https://example.test/a.png",
            "`https://e.test/a.png` 和 `https://e.test/b.jpg`",
            "[原图](https://example.test/a.png)", "[原图](https://example.test/a.png",
            "https://example.test/a.png.txt", "https://e.test/index?path=x.jpg").forEach {
            assertEquals(it, listOf(InlinePiece.Prose(it)), splitInlineImages(it))
        }
        val mixed = splitInlineImages("`https://e.test/a.png` ![](https://e.test/b.png)")
        assertEquals(listOf(InlinePiece.RemoteImage("https://e.test/b.png", "")), mixed.filterIsInstance<InlinePiece.RemoteImage>())
    }

    @Test fun linksKeepBalancedParenthesesAndStopBeforeProse() {
        val target = "https://e.test/A_(film)"
        val source = "[百科]($target)"
        assertEquals(TextLink(source.length, "百科", target), linkAt(source, 0))
        assertEquals(target, linkAt("($target)。", 1)?.url)
        assertEquals("https://e.test/abc", linkAt("https://e.test/abc。请点击", 0)?.url)
        assertEquals("https://e.test/x?x=1", linkAt("https://e.test/x?x=1，另一个", 0)?.url)
        val url = "https://e.test/x(2).png"
        assertEquals(listOf(InlinePiece.RemoteImage(url,"封面")),splitInlineImages("![封面]($url)"))
    }

    @Test fun tablesKeepLiteralBreaksAndUnmatchedRunsDoNotSwallowColumns() {
        assertEquals(listOf("`<br>`", "前\n后"), splitMarkdownTableRow("| `<br>` | 前<br/>后 |"))
        assertEquals(listOf("`foo", "bar"), splitMarkdownTableRow("| `foo | bar |"))
        assertEquals(listOf("``a`|b``", "c"), splitMarkdownTableRow("| ``a`|b`` | c |"))
        assertEquals(3, parseMarkdownTableAt(listOf("甲|乙", "---|---", "a|b", "# 标题 | 说明"), 0)?.nextLineIndex)
    }
}
