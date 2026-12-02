package com.adong.adchat.ui.clawd

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClawdPixelFontTest {

    private val font: ClawdPixelFont by lazy {
        val ctx = RuntimeEnvironment.getApplication()
        runBlocking { requireNotNull(ClawdPixelFontCache.load(ctx)) { "Asset ${ClawdPixelFontCache.ASSET_PATH} failed to load" } }
    }

    @Test
    fun pixelFontParsesAllGlyphsAndCoversEveryClawdSpeechLine() {
        assertTrue("Expected >7000 packed glyphs, got ${font.glyphCount}", font.glyphCount > 7_000)
        assertNotNull(font.glyphOf('✦'.code))
        assertNotNull(font.glyphOf('♪'.code))

        val speechSamples = buildList {
            for (look in ClawdGreetingLook.ALL) {
                add(ClawdGreetingChoreography.signatureReactionFor(look, null, true).whisper)
                add(ClawdGreetingChoreography.signatureReactionFor(look, null, false).whisper)
            }
            add("扶正睡帽…嗯？我在呢，你说～")
            add("换句开场问问你～")
            add("先连个模型吧")
            add("好吧好吧，为你打个拍子！")
            add("哼，别光戳我，快聊点正事啦")
        }
        for (line in speechSamples) {
            for (ch in line) {
                if (ch.isWhitespace()) continue
                assertNotNull("Missing pixel glyph for '$ch' (U+${ch.code.toString(16)}) in '$line'", font.glyphOf(ch.code))
            }
        }
    }

    @Test
    fun smartWrapSplitsBalancedLinesWithoutOrphanPunctuation() {
        val lines = font.wrapLines("星象帽就绪，施个顺心魔法✦", maxWidthPx = 132)
        assertEquals(2, lines.size)
        assertTrue("Expected clean punctuation break, got $lines", lines[0].text.endsWith("，"))
        assertTrue("Second line should have meaningful words: ${lines[1].text}", lines[1].text.length >= 4)
        for (l in lines) {
            assertTrue("Line exceeded max width: ${l.widthPx}", l.widthPx <= 132)
        }
    }

    @Test
    fun renderPixelSpeechBubbleProducesCrispBitmapInLightAndDarkThemesAndHandlesFallbackChars() {
        val lightPal = PixelBubblePalette(
            fillArgb = 0xFFFFFDF8.toInt(),
            borderArgb = 0xFF5D4A3F.toInt(),
            shadowArgb = 0x9AD9CFC0.toInt(),
            highlightArgb = 0xFFFFFFFF.toInt(),
            inkArgb = 0xFF2D2621.toInt(),
        )
        val darkPal = PixelBubblePalette(
            fillArgb = 0xFF252421.toInt(),
            borderArgb = 0xFF9E9285.toInt(),
            shadowArgb = 0xB8090908.toInt(),
            highlightArgb = 0xFF34322E.toInt(),
            inkArgb = 0xFFF2ECE1.toInt(),
        )

        val light = renderPixelSpeechBubble(font, "戴上睡帽，呼呼待机中…", 140, lightPal)
        assertNotNull(light)
        assertTrue(light!!.gridWidth > 40)
        assertTrue(light.gridHeight >= 20)

        // Include rare emoji/uncommon char to verify fallback never throws
        val dark = renderPixelSpeechBubble(font, "星象帽就绪，施个顺心魔法✦🙂", 140, darkPal)
        assertNotNull(dark)
        assertTrue(dark!!.gridWidth > 40)
    }
}
