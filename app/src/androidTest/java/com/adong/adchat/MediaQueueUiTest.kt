package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import com.adong.adchat.ui.media.MediaDownloadViewModel
import com.adong.adchat.ui.media.MediaWorkspacePhase
import com.adong.adchat.ui.screens.MediaDownloadScreen
import com.adong.adchat.ui.screens.MediaQueue
import com.adong.adchat.ui.theme.AsterTheme
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MediaQueueUiTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()

    @Test fun movingQueueRowsKeepTheirAddressesAndControlsOnANarrowDisplay() {
        val vm = rule.runOnIdle { ViewModelProvider(rule.activity)[MediaDownloadViewModel::class.java] }
        val first = "https://example.invalid/first.mp4?token=private"
        val second = "https://example.invalid/second.mp4"
        var links by mutableStateOf(listOf(first, second))
        var motion by mutableStateOf(true)
        var busy by mutableStateOf(false)
        rule.runOnUiThread {
            rule.activity.setContent {
                AsterTheme {
                    CompositionLocalProvider(
                        LocalDensity provides Density(LocalDensity.current.density, 1.45f),
                        LocalAsterMotionEnabled provides motion
                    ) {
                        Box(Modifier.width(268.dp).verticalScroll(rememberScrollState())) {
                            MediaQueue(vm, links, busy)
                        }
                    }
                }
            }
        }
        fun top(label: String) = rule.onNodeWithText(label, substring = true).fetchSemanticsNode().boundsInRoot.top
        rule.onNodeWithText("token=private", substring = true).assertDoesNotExist()
        assertTrue(top("first.mp4") < top("second.mp4"))
        rule.runOnIdle { links = listOf(second, first) }
        assertTrue(top("first.mp4") > top("second.mp4"))
        rule.onAllNodesWithText("解析").assertCountEquals(2)
        rule.onNodeWithContentDescription("移到队首").performScrollTo().assertIsDisplayed()
        rule.runOnIdle { motion = false; busy = true; links = listOf(first, second) }
        rule.onNodeWithText("解析").assertDoesNotExist()
        rule.onAllNodesWithContentDescription("从队列移除链接").assertCountEquals(2)
        rule.onNodeWithContentDescription("移到队首").performScrollTo().assertIsDisplayed()
        assertTrue(top("first.mp4") < top("second.mp4"))
    }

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
