package com.adong.adchat.island

import android.content.res.Configuration
import androidx.compose.ui.graphics.toArgb
import com.adong.adchat.ui.theme.AsterPalette
import com.adong.adchat.ui.theme.AsterPaletteDark
import com.adong.adchat.ui.theme.AsterPaletteLight
import com.adong.adchat.ui.theme.AsterPaletteLiquidDark
import com.adong.adchat.ui.theme.AsterPaletteLiquidLight
import com.adong.adchat.ui.theme.ThemeFamily
import com.adong.adchat.ui.theme.contrastingContent

/** Claude light / Claude dark tokens for the ink ring and the paper tag; follows the system theme. */
internal data class IslandPalette(
    val paper: Int,
    val edge: Int,
    val ink: Int,
    val onInk: Int,
    val muted: Int,
    val well: Int,
    val clay: Int,
    val onClay: Int,
    val accentInk: Int,
    val accentSoft: Int,
    val shadow: Int,
    /** Liquid 家族：面板走玻璃材质（半透明底色 + 细描边 + 内高光），标题改无衬线。 */
    val glass: Boolean = false,
    val glassTint: Int = 0,
    val glassStroke: Int = 0,
    val highlight: Int = 0
) {
    /** Platform glyph: ink at 86%. */
    val glyph: Int get() = (ink and 0x00FFFFFF) or (0xDB shl 24)

    companion object {
        private fun fromPalette(palette: AsterPalette, shadow: Int) = IslandPalette(
            paper = palette.surface.toArgb(),
            edge = palette.hairline.toArgb(),
            ink = palette.ink.toArgb(),
            onInk = palette.warmWhite.toArgb(),
            muted = palette.mutedInk.toArgb(),
            well = palette.surfaceInset.toArgb(),
            clay = palette.accent.toArgb(),
            onClay = 0xFF141413.toInt(),
            accentInk = palette.accentInk.toArgb(),
            accentSoft = palette.accentSoft.toArgb(),
            shadow = shadow
        )
        val Light = fromPalette(AsterPaletteLight, 0x29141413)
        val Dark = fromPalette(AsterPaletteDark, 0x80000000.toInt())
        val LiquidLight = fromPalette(AsterPaletteLiquidLight, 0x29141413).copy(
            onClay = contrastingContent(AsterPaletteLiquidLight.accent).toArgb(),
            glass = true,
            glassTint = 0x6EFFFFFF.toInt(),
            glassStroke = 0x40FFFFFF,
            highlight = 0x66FFFFFF
        )
        val LiquidDark = fromPalette(AsterPaletteLiquidDark, 0x80000000.toInt()).copy(
            onClay = contrastingContent(AsterPaletteLiquidDark.accent).toArgb(),
            glass = true,
            glassTint = 0x0FFFFFFF,
            glassStroke = 0x26FFFFFF,
            highlight = 0x40FFFFFF
        )

        fun forNightMode(night: Boolean): IslandPalette = if (night) Dark else Light

        fun forTheme(family: ThemeFamily, night: Boolean): IslandPalette = when (family) {
            ThemeFamily.Paper -> forNightMode(night)
            ThemeFamily.Liquid -> if (night) LiquidDark else LiquidLight
        }

        fun isNight(configuration: Configuration): Boolean =
            (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
}
