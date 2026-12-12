package com.adong.adchat.ui.rp

import com.adong.adchat.data.rp.RpMessage
import com.adong.adchat.ui.chat.QuestionNavigationTargets
import com.adong.adchat.ui.chat.questionNavigationTargets
import com.adong.adchat.ui.components.currentQuestionNumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RpQuestionNavigationTest {
    @Test
    fun nearbyJumpsAnimateOnlyWhenAllowed() {
        assertEquals(true, shouldAnimateRpJump(8, 3, true))
        assertEquals(false, shouldAnimateRpJump(8, 3, false))
        assertEquals(false, shouldAnimateRpJump(2, 100, true))
        assertEquals(false, shouldAnimateRpJump(5, 5, true))
    }

    private val conversation = listOf(
        RpMessage(role = "assistant"),
        RpMessage(role = "user"),
        RpMessage(role = "assistant"),
        RpMessage(role = "user"),
        RpMessage(role = "assistant"),
        RpMessage(role = "user"),
        RpMessage(role = "assistant")
    )

    @Test
    fun emptySessionHasNoAnchorsOrNavigation() {
        val anchors = rpNavigationAnchors(emptyList())

        assertEquals(emptyList<Int>(), anchors)
        assertEquals(QuestionNavigationTargets(null, null), questionNavigationTargets(anchors, 0, emptySet()))
        assertNull(currentQuestionNumber(anchors, 0))
    }

    @Test
    fun openingAloneHasOneAnchor() {
        val anchors = rpNavigationAnchors(conversation.take(1))

        assertEquals(listOf(0), anchors)
        assertEquals(QuestionNavigationTargets(null, null), questionNavigationTargets(anchors, 0, setOf(0)))
        assertEquals(1, currentQuestionNumber(anchors, 0))
    }

    @Test
    fun openingAndEveryUserActionAreAnchors() {
        assertEquals(listOf(0, 1), rpNavigationAnchors(conversation.take(2)))
        assertEquals(listOf(0, 1, 3, 5), rpNavigationAnchors(conversation))
    }

    @Test
    fun hiddenMessagesAreSkippedWithoutChangingListIndices() {
        val messages = listOf(
            conversation[0].copy(hidden = true),
            conversation[1].copy(hidden = true),
            conversation[2],
            conversation[3],
            conversation[4].copy(hidden = true),
            conversation[5]
        )

        assertEquals(emptyList<Int>(), rpNavigationAnchors(messages.take(3)))
        assertEquals(listOf(3, 5), rpNavigationAnchors(messages))
        assertEquals(listOf(0, 3, 5), rpNavigationAnchors(listOf(conversation[0]) + messages.drop(1)))
    }

    @Test
    fun userOpeningIsCountedOnce() {
        assertEquals(listOf(0, 2, 4), rpNavigationAnchors(conversation.drop(1)))
    }

    @Test
    fun navigationMovesBetweenTheOpeningAndOffscreenUserActions() {
        val anchors = rpNavigationAnchors(conversation)

        assertEquals(QuestionNavigationTargets(null, 1), questionNavigationTargets(anchors, 0, setOf(0)))
        assertEquals(1, currentQuestionNumber(anchors, 0))
        assertEquals(QuestionNavigationTargets(0, 5), questionNavigationTargets(anchors, 2, setOf(1, 3)))
        assertEquals(2, currentQuestionNumber(anchors, 2))
        assertEquals(QuestionNavigationTargets(3, 5), questionNavigationTargets(anchors, 4, emptySet()))
        assertEquals(3, currentQuestionNumber(anchors, 4))
        assertEquals(QuestionNavigationTargets(3, null), questionNavigationTargets(anchors, 6, setOf(5)))
        assertEquals(QuestionNavigationTargets(5, null), questionNavigationTargets(anchors, 6, emptySet()))
        assertEquals(4, currentQuestionNumber(anchors, 6))
    }
}
