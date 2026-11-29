package com.adong.adchat.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class StructuredMessageFenceTest {
    @Test fun openingCodeFenceWhileStreamingPreservesOddCodeBlockParity() {
        val content = "```kotlin\nval answer = 42"
        val streamingParts = splitStructuredMessageParts(content, streaming = true)
        val completedParts = splitStructuredMessageParts(content, streaming = false)

        assertEquals(listOf("", "kotlin\nval answer = 42"), streamingParts)
        assertEquals(completedParts, streamingParts)
        assertEquals("kotlin\nval answer = 42", streamingParts[1])
    }

    @Test fun multipleFencesStartingAtZeroMatchNonStreamingSplit() {
        val samples = listOf(
            "```kotlin\nval x = 1\n```",
            "```kotlin\nval x = 1\n```\nAfter prose",
            "```kotlin\nval x = 1\n```\nAfter prose\n```python\nprint(1)",
            "Intro\n```kotlin\nfun f() {}",
            "Intro\n```kotlin\nfun f() {}\n```\nOutro",
            "```",
            "``````",
            "``````tail",
            "Plain prose without fences"
        )
        samples.forEach { sample ->
            assertEquals(
                "Parity mismatch for sample: $sample",
                sample.split("```"),
                splitStructuredMessageParts(sample, streaming = true)
            )
            assertEquals(
                "Non-streaming mismatch for sample: $sample",
                sample.split("```"),
                splitStructuredMessageParts(sample, streaming = false)
            )
        }
    }

    @Test fun splitFrozenFencePrefixProducesLeadingEmptySegmentWhenPrefixIsEmpty() {
        assertEquals(listOf(""), splitFrozenFencePrefix(""))
        assertEquals(listOf("intro"), splitFrozenFencePrefix("intro"))
        assertEquals(listOf("", "code"), splitFrozenFencePrefix("```code"))
    }
}
