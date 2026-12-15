package com.adong.adchat.ui.rp

import androidx.compose.ui.text.font.FontWeight
import com.adong.adchat.data.character.CharacterCard
import com.adong.adchat.data.rp.RpConfig
import com.adong.adchat.ui.screens.PROPER_NAME_TAG
import org.junit.Assert.*
import org.junit.Test

class RpCardReadingTest {
    private val config = RpConfig(card = CharacterCard("沈青", "**{{char}}** 正在等 {{user}}", "", "",
        characterVersion = "2.0"))
    private fun read(raw: String) = cardReading(raw, config, "阿峰").text

    @Test fun mergedHtmlMarkdownAndNamesKeepTheirRenderedRanges() {
        val preview = read("# 入口\n**前<span>中</span>后**<br><n>{{char}}</n>和＜n＞{{user}}＜/n＞")
        assertEquals("入口\n前中后\n沈青和阿峰", preview.text)
        assertEquals(listOf("沈青", "阿峰"), preview.getStringAnnotations(PROPER_NAME_TAG, 0, preview.length)
            .map { preview.text.substring(it.start, it.end) })
        assertTrue(preview.spanStyles.any { it.item.fontWeight == FontWeight.Bold &&
            preview.text.substring(it.start, it.end) == "前中后" })
    }

    @Test fun previewAndCandidateTextExcludePlanningButKeepExamplesAndStaticFieldNames() {
        val preview = read("<think>推敲</think><konatan_planning~>提纲</konatan_planning~>" +
            "{{description}}，版本 {{char_version}}。<img alt='{{user}}'>")
        assertEquals("沈青 正在等 阿峰，版本 2.0。阿峰", preview.text)
        val code = "<think>示例</think><br/>{{user}}"
        assertEquals("如 $code 继续", read("如 `$code` 继续").text)
        assertEquals(code, read("<pre><code>$code</code></pre>").text)
        assertEquals(code, read("```xml\n$code\n```").text)
    }

    @Test fun offlineImageLabelsKeepNestedDestinationsOutOfProseAndLeaveExamplesAlone() {
        val example = "![](https://e.test/x(2).png)"
        val input = "前" + example + "、![船](https://e.test/岛(3)/图(4).png)及![本地](asset.png)后"
        assertEquals("前〔图片〕、船及本地后", read(input).text)
        assertEquals(example, read("`$example`").text)
    }

    @Test fun longPlanningDoesNotEatTheCandidateExcerpt() {
        val raw = "<thinking>" + "推敲".repeat(3100) + "</thinking>推开窗，雨停了。"
        assertEquals("推开窗，雨停了。", cardReading(raw, config, "阿峰", bodyLimit = 6000).text.text)
    }

    @Test fun previewIsInertAndNeverRunsVariableOrRandomMacros() {
        val preview = read("<section><strong>{{char}}</strong>向{{user}}招手。" +
            "<script>badScript()</script><img src='https://example.invalid/picture'>" +
            "<iframe src='https://example.invalid/frame'>hidden</iframe></section>{{incvar::a}}")
        assertTrue(preview.text.contains("沈青向阿峰招手。"))
        assertTrue(preview.text.contains("{{incvar::a}}"))
        for (raw in listOf("badScript", "example.invalid", "hidden")) assertFalse(preview.text.contains(raw))
        assertEquals("**{{char}}** 正在等 {{user}}", config.card.description)
    }
}
