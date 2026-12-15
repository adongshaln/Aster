package com.adong.adchat.island

import android.text.style.StyleSpan
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IslandInlineTest {
    @Test fun markupAndLinksShareOffsetsWithChat() {
        val result = IslandMarkdown.formatInline(
            "前**[<\u2060n>林\u200B晚</n>](https://example.test/a_b)**后 `<n></n>`",
            IslandPalette.Light
        )
        assertEquals("前林晚后 <n></n>", result.toString())
        val link = result.getSpans(0, result.length, IslandLinkSpan::class.java).single()
        assertEquals(1 to 3, result.getSpanStart(link) to result.getSpanEnd(link))
        assertEquals("https://example.test/a_b", link.url)
        assertTrue(result.getSpans(1, 3, StyleSpan::class.java).isNotEmpty())
    }

    @Test fun sameTextIsFinalizedAfterStreamingAndEarlierBlocksAreNotLeftHalfParsed() {
        val view = IslandMarkdownView(RuntimeEnvironment.getApplication())
        val raw = "第一段\n\n门外是<n>沈青</n"
        fun tail() = (view.getChildAt(view.childCount - 1) as TextView).text.toString()
        view.setMarkdown(raw, streaming = true)
        assertEquals("门外是沈青", tail())
        assertEquals("第一段\n\n门外是沈青", view.contentDescription.toString())
        view.applyPalette(IslandPalette.Dark)
        assertEquals("门外是沈青", tail())
        view.setMarkdown(raw, streaming = false)
        assertEquals("门外是<n>沈青</n", tail())
        assertEquals(raw, view.contentDescription.toString())
        view.setMarkdown(raw, streaming = true)
        view.setMarkdown("$raw\n\n下一段", streaming = true)
        assertEquals("门外是<n>沈青</n", (view.getChildAt(1) as TextView).text.toString())
    }

    @Test fun plusBulletChecklistAndFinalStarAgreeWithSharedListDetection() {
        val blocks = IslandMarkdown.parseBlocks("+ 第一项\n  + 子项\n* **强调**\n- [x] 完成\n* 她叹气*")
        assertEquals(listOf("•", "◦", "•", "✓"), blocks.filterIsInstance<IslandMarkdownBlock.ListItem>().map { it.marker })
        assertTrue(blocks.last() is IslandMarkdownBlock.Paragraph)
    }

    @Test fun quoteHeavyCodeKeepsMarkersInvisibleCharactersAndWhitespace() {
        val code = "> A\n> B\n> C\n> <n>林\u200B晚</n>  "
        val expected = IslandMarkdownBlock.CodeBlock("txt", code)
        assertEquals(listOf(expected), IslandMarkdown.parseBlocks("~~~txt\n$code\n~~~"))
    }
}
