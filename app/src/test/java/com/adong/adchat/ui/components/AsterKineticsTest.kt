package com.adong.adchat.ui.components

import com.adong.adchat.ui.theme.MIRROR_PIXEL_LIMIT
import com.adong.adchat.ui.theme.mirrorRadius
import com.adong.adchat.ui.theme.mirrorScale
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test

class AsterKineticsTest {
    @Test fun theLiquidWellFitsNarrowLayoutsAndMirrorsRtlDuringOvershoot() {
        for (count in 1..8) for (width in listOf(0f, 3f, 220f, 1091f)) {
            for (offset in listOf(-.2f, 0f, .33f, .83f, 1f, 2.1f, 7.6f)) {
                val ltr = liquidFootprint(width, 8f, count, offset, offset + .26f, false)
                val rtl = liquidFootprint(width, 8f, count, offset, offset + .26f, true)
                assertTrue(ltr.left >= 0 && ltr.left <= ltr.right && ltr.right <= width)
                assertEquals(width - ltr.right, rtl.left, .001f)
                assertEquals(width - ltr.left, rtl.right, .001f)
                assertTrue(ltr.tension in 0f..1f)
            }
        }
    }

    @Test fun liquidSelectionSettlesExactlyAndHasNoDirectionalBias() {
        val rest = liquidFootprint(320f, 10f, 3, 1f, 1f, false)
        assertEquals(LiquidFootprint(110f,210f,0f),rest)
        val flight = liquidFootprint(320f,10f,3,.78f,1.22f,false)
        assertEquals(flight, liquidFootprint(320f,10f,3,1.22f,.78f,false))
        assertTrue(flight.tension > .9f && flight.left < rest.left && flight.right > rest.right)
    }

    @Test fun mirrorDoesNotUpscaleAndReachesBothEdgesFromEverySwatch() {
        for ((width,height) in listOf(320 to 720, 1920 to 1080, 3200 to 1440, 4096 to 2732)) {
            val scale = mirrorScale(width,height)
            assertTrue(scale > 0f && scale <= 1f)
            assertTrue((scale * width).roundToInt() * (scale * height).roundToInt() <= MIRROR_PIXEL_LIMIT + 2048)
            for (origin in listOf(0f, 8f, width * .5f, width - 2f, width.toFloat())) {
                val radius = mirrorRadius(origin,width.toFloat(),1f)
                assertEquals(0f,mirrorRadius(origin,width.toFloat(),0f),0f)
                assertTrue(origin-radius <= 0 && origin+radius >= width)
                assertEquals(radius * .5f,mirrorRadius(origin,width.toFloat(),.5f),.001f)
            }
        }
    }
}
