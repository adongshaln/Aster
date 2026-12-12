package com.adong.adchat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerMotionTest {
    @Test fun slowReleaseUsesTheMeasuredNegativeOffsetIncludingTouchSlop() {
        val width = 648
        val slop = 15f
        val travel = 574f - 95f
        val fraction = drawerFraction(-width + travel - slop, width, open = false)
        assertTrue(shouldCompleteDrawerOpen(fraction, travel, travel, slop))
        assertTrue(shouldCompleteDrawerOpen(.5f, 339f, 339f, slop))
        assertFalse(shouldCompleteDrawerOpen(.49f, 332f, 332f, slop))
    }

    @Test fun childOwnedSwipesAndReversalsNeverForceOpen() {
        assertFalse(shouldCompleteDrawerOpen(0f, 530f, 530f, 15f))
        assertFalse(shouldCompleteDrawerOpen(.65f, 430f, 564f, 15f))
        assertFalse(shouldCompleteDrawerOpen(.65f, -380f, 0f, 15f))
        assertFalse(shouldCompleteDrawerOpen(.01f, 5f, 220f, 15f))
        assertTrue(shouldCompleteDrawerOpen(.65f, 430f, 434f, 15f))
    }

    @Test fun progressTracksTheSheetInBothDirectionsRegardlessOfSettleTarget() {
        val offsets = listOf(-400f, -320f, -100f, -240f, -400f)
        val expected = listOf(0f, .2f, .75f, .4f, 0f)
        for (open in listOf(false, true)) offsets.forEachIndexed { index, offset ->
            assertEquals(expected[index], drawerFraction(offset, 400, open), .0001f)
        }
        assertEquals(.5f, drawerFraction(-125f, 250, false), 0f)
        assertEquals(1f, drawerFraction(12f, 250, false), 0f)
        assertEquals(0f, drawerFraction(-290f, 250, true), 0f)
        assertEquals(1f, drawerFraction(Float.NaN, 0, true), 0f)
        assertEquals(0f, drawerFraction(Float.NaN, 0, false), 0f)
    }

    @Test fun horizontalIntentRespectsChildGesturesSystemEdgesAndLayoutDirection() {
        for (rtl in listOf(false, true)) {
            val sign = if (rtl) -1f else 1f
            fun start(x: Int, y: Int, band: Boolean = false, blocked: Boolean = false) =
                drawerSwipe(sign * x, y.toFloat(), 8f, rtl, band, blocked)
            assertEquals(DrawerSwipe.Wait, start(4, 2))
            assertEquals(DrawerSwipe.Wait, start(1, 100))
            assertEquals(DrawerSwipe.Allow, start(9, 1))
            assertEquals(DrawerSwipe.Reject, start(-9, 0))
            assertEquals(DrawerSwipe.Reject, start(16, 10))
            assertEquals(DrawerSwipe.Allow, start(16, 10, band = true))
            assertEquals(DrawerSwipe.Reject, start(9, 32, band = true))
            assertEquals(DrawerSwipe.Reject, start(100, 1, blocked = true))
            assertEquals(DrawerSwipe.Reject, start(100, 1, band = true, blocked = true))
        }
    }
}
