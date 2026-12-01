package com.adong.adchat.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionNavCapsuleTest {
    @Test
    fun dragDoesNotLockAtOrBelowTouchSlop() {
        assertNull(resolveCapsuleDragAxis(0f, 0f, 8f))
        assertNull(resolveCapsuleDragAxis(-8f, 0f, 8f))
        assertNull(resolveCapsuleDragAxis(5f, -5f, 8f))
    }

    @Test
    fun dragLocksToDominantAxisWithDiagonalTieFavoringVertical() {
        assertEquals(CapsuleDragAxis.Horizontal, resolveCapsuleDragAxis(12f, 5f, 8f))
        assertEquals(CapsuleDragAxis.Horizontal, resolveCapsuleDragAxis(-7f, 6f, 8f))
        assertEquals(CapsuleDragAxis.Vertical, resolveCapsuleDragAxis(4f, -12f, 8f))
        assertEquals(CapsuleDragAxis.Vertical, resolveCapsuleDragAxis(-7f, 7f, 8f))
    }

    @Test
    fun expandedCapsuleRequiresMoreThanTwentyTwoDpRightWithNoFling() {
        assertFalse(resolveCapsuleTucked(false, 22f, 0f, 0f))
        assertFalse(resolveCapsuleTucked(false, -38f, 0f, 0f))
        assertTrue(resolveCapsuleTucked(false, 22.1f, 0f, 0f))
    }

    @Test
    fun tuckedCapsuleRequiresMoreThanFourteenDpLeftWithNoFling() {
        assertTrue(resolveCapsuleTucked(true, -14f, 0f, 0f))
        assertTrue(resolveCapsuleTucked(true, 38f, 0f, 0f))
        assertFalse(resolveCapsuleTucked(true, -14.1f, 0f, 0f))
    }

    @Test
    fun shortFastRightSwipeCanTuckTheExpandedCapsule() {
        assertFalse(resolveCapsuleTucked(false, 10f, 649f, 0f))
        assertTrue(resolveCapsuleTucked(false, 10f, 650f, 50f))
        assertTrue(resolveCapsuleTucked(true, -9f, -700f, 200f))
        assertFalse(resolveCapsuleTucked(false, 10f, 700f, -800f))
        assertTrue(resolveCapsuleTucked(true, -9f, -700f, 700f))
        assertFalse(resolveCapsuleTucked(false, -5f, 900f, 0f))
        assertTrue(resolveCapsuleTucked(true, -5f, 900f, 0f))
        assertFalse(resolveCapsuleTucked(false, 0f, 900f, 0f))
    }

    @Test
    fun offsetMapsFractionBetweenTopAndBottomClearancesForBothShapes() {
        assertEquals(14f, resolveCapsuleOffsetY(640f, 112f, 14f, 204f, 0f), 0.01f)
        assertEquals(206.2f, resolveCapsuleOffsetY(640f, 112f, 14f, 204f, .62f), 0.01f)
        assertEquals(324f, resolveCapsuleOffsetY(640f, 112f, 14f, 204f, 1f), 0.01f)
        assertEquals(380f, resolveCapsuleOffsetY(640f, 56f, 14f, 204f, 1f), 0.01f)
    }

    @Test
    fun offsetClampsOutOfRangeAndRestoresDefaultForInvalidPreference() {
        assertEquals(14f, resolveCapsuleOffsetY(640f, 112f, 14f, 204f, -.4f), 0.01f)
        assertEquals(324f, resolveCapsuleOffsetY(640f, 112f, 14f, 204f, 1.4f), 0.01f)
        assertEquals(206.2f, resolveCapsuleOffsetY(640f, 112f, 14f, 204f, Float.NaN), 0.01f)
        assertEquals(206.2f, resolveCapsuleOffsetY(640f, 112f, 14f, 204f, Float.POSITIVE_INFINITY), 0.01f)
    }

    @Test
    fun offsetRemapsAcrossRotationAndShrinkingImeViewport() {
        assertEquals(54f, resolveCapsuleOffsetY(370f, 92f, 14f, 204f, 2f / 3), 0.01f)
        assertEquals(14f, resolveCapsuleOffsetY(310f, 92f, 14f, 204f, .62f), 0.01f)
        assertEquals(14f, resolveCapsuleOffsetY(255f, 56f, 14f, 204f, .62f), 0.01f)
    }

    @Test
    fun verticalDragUsesSafeTravelAndClampsAtBothEnds() {
        assertEquals(.7f, resolveCapsuleDragFraction(.5f, 40f, 200f), 0.01f)
        assertEquals(.3f, resolveCapsuleDragFraction(.5f, -40f, 200f), 0.01f)
        assertEquals(1f, resolveCapsuleDragFraction(.5f, 500f, 200f), 0.01f)
        assertEquals(0f, resolveCapsuleDragFraction(.5f, -500f, 200f), 0.01f)
        assertEquals(.5f, resolveCapsuleDragFraction(.5f, 500f, 0f), 0.01f)
    }

    @Test
    fun questionNumberUsesTheSameReadingAnchorAsNavigation() {
        val indices = listOf(2, 7, 11)
        assertNull(currentQuestionNumber(emptyList(), 6))
        assertEquals(1, currentQuestionNumber(listOf(4), 9))
        assertEquals(1, currentQuestionNumber(indices, 0))
        assertEquals(1, currentQuestionNumber(indices, 6))
        assertEquals(2, currentQuestionNumber(indices, 7))
        assertEquals(2, currentQuestionNumber(indices, 9))
        assertEquals(3, currentQuestionNumber(indices, 11))
        assertEquals(3, currentQuestionNumber(indices, 30))
    }
}
