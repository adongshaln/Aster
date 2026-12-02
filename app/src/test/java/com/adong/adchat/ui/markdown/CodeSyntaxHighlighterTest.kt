package com.adong.adchat.ui.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeSyntaxHighlighterTest {
    @Test
    fun highlightsKotlinKeywordsStringsCommentsAndNumbers() {
        val code = """
            // sample
            val count = 42
            fun greet() = "hello"
        """.trimIndent()
        val highlighted = CodeSyntaxHighlighter.highlight(code, "kotlin", dark = false)
        assertEquals(code, highlighted.text)
        assertTrue("Expected syntax spans for Kotlin code", highlighted.spanStyles.size >= 5)
    }

    @Test
    fun highlightsJsonKeysDifferentlyFromValues() {
        val code = """{"name": "Aster", "version": 4}"""
        val highlighted = CodeSyntaxHighlighter.highlight(code, "json", dark = true)
        assertEquals(code, highlighted.text)
        val keySpan = highlighted.spanStyles.first { code.substring(it.start, it.end) == "\"name\"" }
        val valueSpan = highlighted.spanStyles.first { code.substring(it.start, it.end) == "\"Aster\"" }
        assertTrue("JSON key and string value should use distinct tints", keySpan.item.color != valueSpan.item.color)
    }

    @Test
    fun skipsPlainTextAndOversizedCodeBlocksSafely() {
        val plain = CodeSyntaxHighlighter.highlight("val x = 1", "plaintext", dark = false)
        assertTrue(plain.spanStyles.isEmpty())

        val huge = "val x = 1\n".repeat(3000)
        val skipped = CodeSyntaxHighlighter.highlight(huge, "kotlin", dark = false)
        assertEquals(huge, skipped.text)
        assertTrue(skipped.spanStyles.isEmpty())
    }
}
