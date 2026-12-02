package com.adong.adchat.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickModelSwitcherTest {
    @Test fun preScrollLeavesBothAxesAvailableForTheChild() {
        val blocker = sheetBodyNestedScrollBlocker()
        val available = Offset(12f, -25f)

        assertEquals(Offset.Zero, blocker.onPreScroll(available, NestedScrollSource.UserInput))
        assertEquals(Offset.Zero, blocker.onPreScroll(available, NestedScrollSource.SideEffect))
    }

    @Test fun postScrollConsumesOnlyTheRemainingVerticalOffset() {
        val blocker = sheetBodyNestedScrollBlocker()
        val consumed = Offset(7f, 3f)

        assertEquals(Offset(0f, 25f), blocker.onPostScroll(consumed, Offset(12f, 25f), NestedScrollSource.UserInput))
        assertEquals(Offset(0f, -25f), blocker.onPostScroll(consumed, Offset(-12f, -25f), NestedScrollSource.SideEffect))
        assertEquals(Offset.Zero, blocker.onPostScroll(consumed, Offset(12f, 0f), NestedScrollSource.UserInput))
        assertEquals(Offset.Zero, blocker.onPostScroll(consumed, Offset.Zero, NestedScrollSource.UserInput))
    }

    @Test fun preFlingLeavesBothAxesAvailableForTheChild() = runBlocking {
        val blocker = sheetBodyNestedScrollBlocker()

        assertEquals(Velocity.Zero, blocker.onPreFling(Velocity(120f, -250f)))
    }

    @Test fun postFlingConsumesOnlyTheRemainingVerticalVelocity() = runBlocking {
        val blocker = sheetBodyNestedScrollBlocker()
        val consumed = Velocity(70f, 30f)

        assertEquals(Velocity(0f, 250f), blocker.onPostFling(consumed, Velocity(120f, 250f)))
        assertEquals(Velocity(0f, -250f), blocker.onPostFling(consumed, Velocity(-120f, -250f)))
        assertEquals(Velocity.Zero, blocker.onPostFling(consumed, Velocity(120f, 0f)))
        assertEquals(Velocity.Zero, blocker.onPostFling(consumed, Velocity.Zero))
    }

    @Test fun modelListHeightScalesWithTheScreenWithinItsLimits() {
        assertEquals(280.dp, modelListMaxHeight(480.dp))
        assertEquals(448.dp, modelListMaxHeight(800.dp))
        assertEquals(520.dp, modelListMaxHeight(1080.dp))
    }

    @Test fun recognizesNaiNovelAiAndDiffusionAsImageModels() {
        assertTrue(isImageLikeModel("nai-diffusion-4-full"))
        assertTrue(isImageLikeModel("NovelAI-V4.5"))
        assertTrue(isImageLikeModel("custom-diffusion-xl"))
        assertTrue(isImageLikeModel("  NAI-anime-v3  "))
    }

    @Test fun recognizesClassicImageModels() {
        assertTrue(isImageLikeModel("gpt-image-1"))
        assertTrue(isImageLikeModel("dall-e-3"))
        assertTrue(isImageLikeModel("flux-pro-1.1"))
        assertTrue(isImageLikeModel("stable-diffusion-3.5"))
        assertTrue(isImageLikeModel("sdxl-turbo"))
        assertTrue(isImageLikeModel("ideogram-v2"))
        assertTrue(isImageLikeModel("recraft-v3"))
    }

    @Test fun doesNotMisclassifyNormalChatModels() {
        assertFalse(isImageLikeModel("gpt-5"))
        assertFalse(isImageLikeModel("claude-sonnet-4-5"))
        assertFalse(isImageLikeModel("deepseek-chat"))
        assertFalse(isImageLikeModel("deepseek-reasoner"))
        assertFalse(isImageLikeModel("gemini-2.5-pro"))
        assertFalse(isImageLikeModel("grok-4"))
        assertFalse(isImageLikeModel(""))
        assertFalse(isImageLikeModel("   "))
    }
}
