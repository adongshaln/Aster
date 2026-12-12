package com.adong.adchat.island

import com.adong.adchat.ui.theme.ThemeFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class IslandPaletteFamilyTest {
    private fun channel(value: Int): Double {
        val c = value / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Int): Double =
        0.2126 * channel((color shr 16) and 0xFF) +
            0.7152 * channel((color shr 8) and 0xFF) +
            0.0722 * channel(color and 0xFF)

    private fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    @Test
    fun paperFamilyKeepsNightModeSemantics() {
        assertEquals(IslandPalette.Dark, IslandPalette.forTheme(ThemeFamily.Paper, night = true))
        assertEquals(IslandPalette.Light, IslandPalette.forTheme(ThemeFamily.Paper, night = false))
    }

    @Test
    fun liquidFamilySelectsItsOwnVariants() {
        assertEquals(IslandPalette.LiquidDark, IslandPalette.forTheme(ThemeFamily.Liquid, night = true))
        assertEquals(IslandPalette.LiquidLight, IslandPalette.forTheme(ThemeFamily.Liquid, night = false))
        assertNotEquals(IslandPalette.Light.paper, IslandPalette.LiquidLight.paper)
    }

    @Test
    fun onlyLiquidVariantsCarryGlassTokens() {
        assertFalse(IslandPalette.Light.glass)
        assertFalse(IslandPalette.Dark.glass)
        for (p in listOf(IslandPalette.LiquidLight, IslandPalette.LiquidDark)) {
            assertTrue(p.glass)
            assertTrue(p.glassTint != 0)
            assertTrue(p.glassStroke != 0)
            assertTrue(p.highlight != 0)
        }
    }

    @Test
    fun liquidTextMeetsAaContrast() {
        for (p in listOf(IslandPalette.LiquidLight, IslandPalette.LiquidDark)) {
            assertTrue(contrast(p.ink, p.paper) >= 4.5)
            assertTrue(contrast(p.onInk, p.ink) >= 4.5)
            assertTrue(contrast(p.muted, p.paper) >= 4.5)
            assertTrue(contrast(p.ink, p.well) >= 4.5)
            assertTrue(contrast(p.onClay, p.clay) >= 4.5)
            assertTrue(contrast(p.accentInk, p.paper) >= 4.5)
            assertTrue(contrast(p.accentInk, p.accentSoft) >= 4.5)
        }
    }
}
