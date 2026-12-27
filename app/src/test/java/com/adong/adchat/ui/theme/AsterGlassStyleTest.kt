package com.adong.adchat.ui.theme

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.*
import org.junit.Test

class AsterGlassStyleTest {
    @Test fun paperDoesNotAcquireLiquidLayers() {
        for (dark in listOf(false, true)) {
            assertNull(asterGlassStyleFor(ThemeFamily.Paper, dark))
            val glass = requireNotNull(asterGlassStyleFor(ThemeFamily.Liquid, dark))
            assertEquals(dark, glass.dark)
            assertEquals(GlassFrost.Balanced, glass.frost)
            assertTrue(glass.stroke.alpha > 0f)
            assertTrue(glass.fallbackTint.alpha > .9f)
        }
    }

    @Test fun frostedGlassIsDenserAndLessRefractive() {
        GlassFrost.entries.zipWithNext().forEach { (clear, frost) ->
            assertTrue(clear.blur > 0f && clear.blur < frost.blur)
            assertTrue(clear.opacity < frost.opacity && frost.opacity < 1f)
            assertTrue(clear.power > frost.power && frost.power > 0f)
        }
    }

    @Test fun lensBevelCannotCollapseTheFlatCentre() {
        for (size in listOf(Size.Zero, Size(2f, 50f), Size(90f, 90f), Size(2400f, 1080f))) {
            for (density in listOf(.75f, 1f, 3.5f)) {
                val depth = lensDepth(size, density)
                assertTrue(depth in 0f..(size.minDimension / 4f))
                assertTrue(depth <= 10f * density)
            }
        }
    }

    @Test fun physicalCornerOrderPreservesAsymmetricDrawers() {
        val outline = RoundRect(Rect(0f, 0f, 276f, 722f),
            CornerRadius(0f), CornerRadius(27f), CornerRadius(29f), CornerRadius(0f))
        assertArrayEquals(floatArrayOf(0f, 27f, 29f, 0f), lensCorners(outline), .001f)
    }

    @Test fun wallpaperIsBoundedAndKeepsTheViewportAspectRatio() {
        assertEquals(IntSize(780, 1688), wallpaperResolution(Size(780f, 1688f)))
        assertEquals(IntSize(1, 1), wallpaperResolution(Size.Zero))
        for (view in listOf(Size(1536f, 2600f), Size(4096f, 2048f), Size(8192f, 4096f))) {
            val (width, height) = wallpaperResolution(view)
            assertTrue(width * height < 1_445_000)
            assertEquals(view.width / view.height, width.toFloat() / height, .003f)
        }
    }
}
