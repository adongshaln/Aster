package com.adong.adchat.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickModelSwitcherTest {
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
