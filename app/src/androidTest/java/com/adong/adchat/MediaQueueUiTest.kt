package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.adong.adchat.ui.media.MediaDownloadViewModel
import com.adong.adchat.ui.media.MediaWorkspacePhase
import com.adong.adchat.ui.screens.MediaDownloadScreen
import com.adong.adchat.ui.theme.AsterTheme
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MediaQueueUiTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()

    @Test fun multipleLinksCanBeReorderedAndClearedWithoutNetwork() {
        val vm = rule.runOnIdle { ViewModelProvider(rule.activity)[MediaDownloadViewModel::class.java] }
        rule.runOnUiThread {
            rule.activity.setContent {
                AsterTheme {
                    CompositionLocalProvider(LocalAsterMotionEnabled provides false) { MediaDownloadScreen(vm, {}) }
                }
            }
        }
        val first = "https://example.invalid/one.mp4?token=demo"
        val second = "https://example.invalid/two.mp4"
        rule.onNodeWithTag("media-link").performTextReplacement("$first $second $first")
        rule.onNodeWithText("已去重 1 条", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("加入待处理队列").performScrollTo().performClick()
        rule.onNodeWithTag("media-queue").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("token=demo", substring = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("移到队首").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(MediaWorkspacePhase.Idle, vm.state.value.phase)
            assertEquals(listOf(second, first), vm.state.value.queuedLinks)
        }
        rule.onNodeWithText("清空").performClick()
        rule.onNodeWithText("清空队列").performClick()
        rule.onNodeWithTag("media-queue").assertDoesNotExist()
        rule.runOnIdle { assertTrue(vm.state.value.queuedLinks.isEmpty()) }
    }
}
