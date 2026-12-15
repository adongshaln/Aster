package com.adong.adchat.ui.screens

import com.adong.adchat.ui.markdown.markdownFences
import com.adong.adchat.ui.markdown.structuredMessageParts
import org.junit.Assert.*
import org.junit.Test

class StructuredMessageFenceTest {
    @Test fun openingCodeFenceWhileStreamingKeepsCodeAndLanguageSeparate() {
        val part = structuredMessageParts("```kotlin\nval answer = 42").single()
        assertEquals("val answer = 42", part.content)
        assertEquals("kotlin", part.fence?.language)
        assertFalse(part.fence!!.closed)
        assertTrue(markdownFences("```").single().code.isEmpty())
    }

    @Test fun firstLineIsNeverInterpretedAsLanguage() {
        listOf("hello", "foo\nbar", "html\n<div>Code</div>", "mermaid\nA", "\n\nfoo\n").forEach { code ->
            val parsed = markdownFences("```\n$code\n```").single()
            assertEquals("", parsed.language)
            assertEquals(code, parsed.code)
            assertTrue(parsed.closed)
        }
    }

    @Test fun multipleFencesAndProseRetainOrderIncludingIncompleteLastBlock() {
        val parts = structuredMessageParts("```kotlin\n1\n```\nAfter prose\n~~~python\nprint(1)")
        assertEquals(listOf("1", "\nAfter prose\n", "print(1)"), parts.map { it.content })
        assertTrue(parts.first().fence!!.closed)
        assertNull(parts[1].fence)
        assertEquals("python", parts.last().fence?.language)
        assertFalse(parts.last().fence!!.closed)
        assertEquals("Plain prose", structuredMessageParts("Plain prose").single().content)
        assertEquals("", structuredMessageParts("").single().content)
    }

    @Test fun outerLengthAndLinePositionAreRespected() {
        val source = "````md\n```ts\n1\n```\n````\n后文"
        assertEquals("```ts\n1\n```", markdownFences(source).single().code)
        assertTrue(markdownFences("行内 `x` 和 ```abc```").isEmpty())
        assertTrue(markdownFences("``````tail").single().closed.not())
        assertEquals("foo\r\nbar", markdownFences("  ~~~txt\r\nfoo\r\nbar\r\n  ~~~~  ").single().code)
        assertEquals("print(\"```\")", markdownFences("```py\nprint(\"```\")\n```").single().code)
    }
}
