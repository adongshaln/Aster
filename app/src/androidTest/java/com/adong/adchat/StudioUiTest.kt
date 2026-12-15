package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.adong.adchat.data.StudioDraft
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.screens.DrawScreen
import com.adong.adchat.ui.theme.AsterTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class StudioUiTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()

    @Test fun presetsAreManualAndModeSwitchKeepsCanvas() {
        val vm = rule.runOnIdle { ViewModelProvider(rule.activity)[MainViewModel::class.java] }
        val original = vm.studio.draft
        val saved = vm.studio.saved
        try {
            rule.runOnUiThread {
                vm.useStudioDraft(StudioDraft())
                rule.activity.setContent { AsterTheme { DrawScreen(vm, {}, {}) } }
            }
            rule.onNodeWithText("山野海报").performScrollTo().performClick()
            rule.onNodeWithTag("studio-prompt").assertTextContains("竖版旅行海报", substring = true)
            val choice = rule.runOnIdle { vm.studio.draft }
            assertEquals("1024x1536", choice.size)
            assertEquals("插画", choice.style)
            rule.onNodeWithText("漫画翻译").performScrollTo().performClick()
            rule.onNodeWithText("图像创作").performScrollTo().performClick()
            rule.onNodeWithTag("studio-prompt").assertTextContains("竖版旅行海报", substring = true)
            rule.onNodeWithContentDescription("创作配方").performScrollTo().performClick()
            if (choice !in saved) rule.onNodeWithText("保存当前配方").performClick()
            rule.onNodeWithText("已保存当前配方").assertIsNotEnabled()
            rule.onNodeWithText("夜行列车").performScrollTo().performClick()
            rule.onNodeWithText("保留当前").performClick()
            rule.runOnIdle {
                assertEquals(choice, vm.studio.draft)
                assertFalse(vm.isImageLoading)
            }
        } finally {
            rule.runOnUiThread {
                vm.studio.saved.filterNot { it in saved }.forEach(vm.studio::remove)
                vm.useStudioDraft(original)
            }
        }
    }
}
