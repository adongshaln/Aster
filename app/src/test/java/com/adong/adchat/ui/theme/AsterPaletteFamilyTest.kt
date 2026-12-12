package com.adong.adchat.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.adong.adchat.data.THEME_FAMILY_LIQUID
import com.adong.adchat.data.THEME_FAMILY_PAPER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class AsterPaletteFamilyTest {
    @Test
    fun readingTextAndSubtleLabelsRemainLegibleOnEveryPageAndInset() {
        for (family in ThemeFamily.entries) for (dark in listOf(false, true)) {
            val palette = asterPaletteFor(family, dark)
            for (background in listOf(palette.canvas, palette.surface, palette.surfaceInset)) {
                assertTrue(contrast(palette.ink, background) >= 10.0)
                assertTrue(contrast(palette.mutedInk, background) >= 5.5)
                assertTrue(contrast(palette.accentInk, background) >= 4.5)
            }
        }
    }

    private fun channel(value: Int): Double {
        val c = value / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Color): Double {
        val argb = color.toArgb()
        return 0.2126 * channel((argb shr 16) and 0xFF) +
            0.7152 * channel((argb shr 8) and 0xFF) +
            0.0722 * channel(argb and 0xFF)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    @Test
    fun rawValuesMapToFamilies() {
        assertEquals(ThemeFamily.Paper, themeFamilyOf(THEME_FAMILY_PAPER))
        assertEquals(ThemeFamily.Liquid, themeFamilyOf(THEME_FAMILY_LIQUID))
        assertEquals(ThemeFamily.Paper, themeFamilyOf("glass"))
        assertEquals(ThemeFamily.Paper, themeFamilyOf(""))
    }

    @Test
    fun paperFamilyKeepsExistingPalettes() {
        assertEquals(AsterPaletteLight, asterPaletteFor(ThemeFamily.Paper, dark = false))
        assertEquals(AsterPaletteDark, asterPaletteFor(ThemeFamily.Paper, dark = true))
    }

    @Test
    fun liquidFamilyHasDistinctLightAndDarkPalettes() {
        val light = asterPaletteFor(ThemeFamily.Liquid, dark = false)
        val dark = asterPaletteFor(ThemeFamily.Liquid, dark = true)
        assertNotEquals(light.canvas, dark.canvas)
        assertNotEquals(light.surface, dark.surface)
        assertNotEquals(light.accent, AsterPaletteLight.accent)
    }

    @Test
    fun liquidTextMeetsAaContrastInBothAppearances() {
        for (palette in listOf(AsterPaletteLiquidLight, AsterPaletteLiquidDark)) {
            assertTrue(contrast(palette.ink, palette.surface) >= 4.5)
            assertTrue(contrast(palette.ink, palette.canvas) >= 4.5)
            assertTrue(contrast(palette.mutedInk, palette.surface) >= 4.5)
            assertTrue(contrast(palette.accentInk, palette.surface) >= 4.5)
            assertTrue(contrast(palette.accentInk, palette.accentSoft) >= 4.5)
            assertTrue(contrast(palette.sage, palette.sageSoft) >= 4.5)
        }
    }

    @Test
    fun liquidErrorContainerTextMeetsAaContrast() {
        for ((palette, dark) in listOf(AsterPaletteLiquidLight to false, AsterPaletteLiquidDark to true)) {
            val scheme = palette.toColorScheme(dark, ThemeFamily.Liquid)
            assertTrue(contrast(scheme.onErrorContainer, scheme.errorContainer) >= 4.5)
            assertTrue(contrast(scheme.onError, scheme.error) >= 4.5)
        }
    }

    @Test
    fun contentOnLiquidAccentStaysReadable() {
        for (palette in listOf(AsterPaletteLiquidLight, AsterPaletteLiquidDark)) {
            assertTrue(contrast(contrastingContent(palette.accent), palette.accent) >= 4.5)
        }
    }

    @Test
    fun liquidColorSchemeFollowsFamily() {
        val paper = AsterPaletteDark.toColorScheme(dark = true)
        val liquid = AsterPaletteLiquidDark.toColorScheme(dark = true, family = ThemeFamily.Liquid)
        assertEquals(AsterPaletteDark.surface, paper.surface)
        assertEquals(AsterPaletteLiquidDark.surface, liquid.surface)
        assertNotEquals(paper.onSecondaryContainer, liquid.onSecondaryContainer)
    }
}
