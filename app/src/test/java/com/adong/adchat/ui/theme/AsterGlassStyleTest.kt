package com.adong.adchat.ui.theme

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AsterGlassStyleTest {
    @Test
    fun paperFamilyHasNoGlass() {
        assertNull(asterGlassStyleFor(ThemeFamily.Paper, dark = false))
        assertNull(asterGlassStyleFor(ThemeFamily.Paper, dark = true))
    }

    @Test
    fun liquidFamilyHasLightAndDarkGlass() {
        val light = asterGlassStyleFor(ThemeFamily.Liquid, dark = false)
        val dark = asterGlassStyleFor(ThemeFamily.Liquid, dark = true)
        assertNotNull(light)
        assertNotNull(dark)
        assertTrue(light != dark)
    }

    @Test
    fun glassFollowsTheReferenceRecipe() {
        for (style in listOfNotNull(asterGlassStyleFor(ThemeFamily.Liquid, false), asterGlassStyleFor(ThemeFamily.Liquid, true))) {
            assertEquals(4.dp, style.blurRadius)
            assertEquals(1.8f, style.saturate, 0.0001f)
            assertTrue(style.highlightTop.alpha > 0f)
            assertTrue(style.highlightBottom.alpha > 0f)
            assertTrue(style.innerGlow.alpha > 0f)
            assertEquals(20.dp, style.innerGlowRadius)
            assertTrue(style.stroke.alpha > 0f)
            assertTrue(style.bandAlpha > 0f && style.bandAlpha < 1f)
            assertTrue(style.gridStep.value > 0f)
        }
    }

    @Test
    fun darkGlassKeepsTheSixPercentWhiteTint() {
        val dark = asterGlassStyleFor(ThemeFamily.Liquid, dark = true)!!
        assertEquals(0x0FFFFFFF, dark.tint.toArgb())
    }

    @Test
    fun stylesAreValueTypes() {
        val a = asterGlassStyleFor(ThemeFamily.Liquid, dark = false)
        val b = asterGlassStyleFor(ThemeFamily.Liquid, dark = false)
        assertEquals(a, b)
    }
}
