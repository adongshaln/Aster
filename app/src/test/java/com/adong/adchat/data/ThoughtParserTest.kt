package com.adong.adchat.data

import com.adong.adchat.data.character.ThoughtParser
import com.adong.adchat.data.character.proseCodeRanges
import org.junit.Assert.*
import org.junit.Test

class ThoughtParserTest {
    @Test fun codeExamplesNeverBecomeThinkingOrPlanning() {
        for (example in listOf(
            "格式是 `<think>`，接下来仍是正文。",
            "``外层 `<THINKING>示例</THINKING>` 代码``",
            "说明 `</konatan_planning~>` 的写法",
            "> ```xml\r\n> <thinking>引用中的代码</thinking>\r\n> ```",
            "> > ~~~xml\n> > <think>未配对\n> > ~~~",
            "<PrE title='a > b'><code><think>示例</think></code></PrE>",
            "<code class=\"xml\"><konatan_planning~>示例</konatan_planning~></code>"
        )) {
            val result = ThoughtParser.split(example + "\n<think>分析</think>继续")
            assertEquals(example + "\n继续", result.body)
            assertEquals("分析", result.thinking.single().text)
            assertTrue(result.planning.isEmpty())
        }
    }

    @Test fun incompleteLiteralsAndRangesPreserveTheirDelimiters() {
        val input = "甲`乙`\n> ~~~\n> 丙\n> ~~~\r\n<pre>丁<think>戊"
        assertEquals(listOf("`乙`", "> ~~~\n> 丙\n> ~~~", "<pre>丁<think>戊"),
            proseCodeRanges(input).map { input.substring(it) })
        assertEquals(input, ThoughtParser.split(input).body)
        for (unfinished in listOf("`<think>示例", "``<konatan_planning~>", "<code><thi", "> ```\n> <think>")) {
            assertEquals(unfinished, ThoughtParser.split(unfinished, streaming = true).body)
        }
        assertEquals("甲<prelude>乙</prelude>",
            ThoughtParser.split("甲<prelude><think>分析</think>乙</prelude>").body)
    }

    @Test fun streamingHidesPrefixesOnlyUntilRecognizedOrDisproved() {
        for (name in listOf("think", "THINKING", "konatan_planning~")) {
            val opening = "<$name>"
            val closing = "</$name>"
            for (size in 1 until opening.length) {
                val part = opening.take(size)
                assertEquals("前文", ThoughtParser.split("前文$part", streaming = true).body)
                assertEquals("前文$part", ThoughtParser.split("前文$part").body)
            }
            for (size in 1 until closing.length) {
                val result = ThoughtParser.split("前文" + opening + "内容" + closing.take(size), streaming = true)
                val fragment = (result.thinking + result.planning).single()
                assertEquals("前文", result.body)
                assertEquals("内容", fragment.text)
                assertTrue(fragment.incomplete)
            }
            val complete = ThoughtParser.split("前文" + opening + "内容" + closing + "后文", streaming = true)
            assertEquals("前文后文", complete.body)
            assertFalse((complete.thinking + complete.planning).single().incomplete)
        }
        assertEquals("甲<thinly", ThoughtParser.split("甲<thinly", streaming = true).body)
        assertEquals("甲", ThoughtParser.split("甲<think >乙</think >").body)
        assertEquals("正文 `<thi`", ThoughtParser.split("正文 `<thi`", streaming = true).body)
    }

    @Test fun owningClosingTagWinsOverAnOrphanFenceEvenWithLaterBodyCode() {
        val body = "\n正文\n```xml\n<think>示例</think>\n```\n后文"
        val result = ThoughtParser.split("<think>分析\n```\n草稿</think><konatan_planning~>规划</konatan_planning~>$body")
        assertEquals(body, result.body)
        assertEquals("分析\n```\n草稿", result.thinking.single().text)
        assertEquals("规划", result.planning.single().text)
    }

    @Test fun codeExamplesOutsideThoughtRemainUntouched() {
        listOf(
            "```xml\n<think>示例</think>\n```",
            "~~~~xml\n<konatan_planning~>示例</konatan_planning~>\n~~~~",
            "````xml\n```\n<thinking>示例</thinking>\n````",
            "```xml\n<think>未结束的代码示例</think>"
        ).forEach { raw ->
            val result = ThoughtParser.split(raw)
            assertEquals(raw, result.body)
            assertTrue(result.planning.isEmpty())
            assertTrue(result.thinking.isEmpty())
        }
    }

    @Test fun completedThinkingAndInterruptedPlanningHaveSeparateStates() {
        val result = ThoughtParser.split("<THINKING>分析</THINKING><think>补充</think><konatan_planning~>规划中")
        assertEquals(listOf("分析", "补充"), result.thinking.map { it.text })
        assertTrue(result.thinking.none { it.incomplete })
        assertEquals("规划中", result.planning.single().text)
        assertTrue(result.planning.single().incomplete)
        assertEquals("", result.body)
    }

    @Test fun assistantPrefillAndFollowingThinkingPreserveBody() {
        val result = ThoughtParser.split("前置规划</konatan_planning~><think>补充</think>正文")
        assertEquals("前置规划", result.planning.single().text)
        assertEquals("补充", result.thinking.single().text)
        assertEquals("正文", result.body)
    }
}
