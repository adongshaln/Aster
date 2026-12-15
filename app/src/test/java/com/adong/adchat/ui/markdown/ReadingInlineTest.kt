package com.adong.adchat.ui.markdown

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontWeight
import com.adong.adchat.data.ChatCitation
import com.adong.adchat.ui.screens.buildReadingInlineMarkdown
import org.junit.Assert.*
import org.junit.Test

class ReadingInlineTest {
    private fun render(text: String, streaming: Boolean = false) = buildReadingInlineMarkdown(
        text, {}, listOf(ChatCitation("资料", "https://sources.test/1")),
        Color.Blue, Color.Red, Color.LightGray, Color.Gray, Color.DarkGray, streaming
    )

    @Test fun emptyNameWrappersDisappearButBrokenMarksAndExamplesAreLiteral() {
        val s = "甲<n></n>乙＜N＞＜/n＞丙"
        assertEquals("甲乙丙", render(s).text)
        assertEquals("甲乙丙", stripNameMarks(s))
        assertEquals("", render("<n></n>").text)
        assertEquals("<n></n>", render("`<n></n>`").text)
        assertEquals("<n> </n><n>未闭合", render("<n> </n><n>未闭合").text)
        assertEquals("甲", render("甲<n></n", true).text)
        assertEquals("甲<n></n", render("甲<n></n").text)
    }

    @Test fun markdownCanWrapOrBeWrappedByNamesAndLinksPreserveBothTheLabelAndTheTarget() {
        val url = "https://characters.test/profiles/the_quiet_librarian"
        for (source in listOf(
            "**[<n>沈青</n>]($url)**", "[<n>**沈青**</n>]($url)", "<n>[**沈青**]($url)</n>",
            "[**<n>沈青</n>**]($url)", "[**/..沈青../**]($url)"
        )) {
            val result = render("前$source。")
            assertEquals(source, "前沈青。", result.text)
            val name = result.getStringAnnotations("aster-proper-name", 0, result.length).single()
            assertEquals("沈青", name.item)
            assertEquals(1 to 3, name.start to name.end)
            val link = result.getLinkAnnotations(0, result.length).single()
            assertEquals(1 to 3, link.start to link.end)
            assertEquals(url, (link.item as LinkAnnotation.Clickable).tag)
            assertTrue(result.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        }
    }

    @Test fun citationsInTheMiddleOfProseOrAfterBoldAreClickableWithoutAffectingLinksOrCode() {
        val result = render("引用[1]和**资料**[1]，[1](https://manual.test)；`[1]`[2]")
        val targets = result.getLinkAnnotations(0, result.length).map { (it.item as LinkAnnotation.Clickable).tag }
        assertEquals(listOf("https://sources.test/1", "https://sources.test/1", "https://manual.test"), targets)
        assertTrue(result.text.endsWith("；[1][2]"))
    }

    @Test fun emphasisAndEscapesCannotEatIdentifiersOrCrossCodeBoundaries() {
        val result = readingInline("a_b_c file__id__v2 \\*普通\\* **含 `a ** b` 的文字** \\<n>保留</n> **末尾**")
        assertEquals("a_b_c file__id__v2 *普通* 含 a ** b 的文字 <n>保留</n> 末尾", result.text)
        val bold = result.ranges.filter { it.kind == ReadingKind.Bold }
        assertEquals(listOf("含 a ** b 的文字", "末尾"), bold.map { result.text.substring(it.start, it.end) })
        assertEquals("a ** b", result.ranges.single { it.kind == ReadingKind.Code }.let {
            result.text.substring(it.start, it.end)
        })
        val nested = render("**外层 *内层*** 和 **https://site.test/a_b**")
        assertEquals("外层 内层 和 https://site.test/a_b", nested.text)
        assertEquals("https://site.test/a_b", (nested.getLinkAnnotations(0, nested.length).single().item as LinkAnnotation.Clickable).tag)
    }

    @Test fun zeroWidthIsOnlyRemovedFromProse() {
        val code = "``<n>林\u200B晚</n>``\n~~~text\n<n>林\u200B晚</n>\n~~~\n"
        val prose = "<\u2060n>外\u200b部</n>"
        assertEquals("外部$code" + "外部", stripNameMarks(prose + code + prose))
        assertEquals("外部 `a\u200Bb`", sanitizeDisplayText("外\u200B部 `a\u200Bb`"))
        assertEquals("外部 a\u200Bb", render("$prose `a\u200Bb`").text)
        assertEquals("\\<n>林晚</n>", stripNameMarks("\\<n>林晚</n>"))
    }

    @Test fun bulletBeforeBoldDoesNotBecomeActionProse() {
        assertNull(parseListItemLine("* 她轻轻叹气*"))
        for (body in listOf("**重点**", "*斜体*", "要点：**已完成**")) {
            val item = requireNotNull(parseListItemLine("* $body"))
            assertEquals(body, item.text)
            assertEquals("•", item.marker)
            assertFalse(render(item.text).text.contains('*'))
        }
    }
}
