package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.adong.adchat.ui.components.StarIslandUsageDemo
import com.adong.adchat.ui.theme.AsterTheme
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The settings rehearsal works without the service, overlay permission or a real clipboard. */
@RunWith(AndroidJUnit4::class)
class StarIslandPreviewTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()

    private fun show(motion: Boolean) {
        rule.runOnUiThread {
            rule.activity.setContent {
                CompositionLocalProvider(LocalAsterMotionEnabled provides motion) {
                    AsterTheme {
                        Box(Modifier.width(272.dp)) { StarIslandUsageDemo() }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    @Test fun reducedMotionStillAllowsTapLongPressAndDirectNavigation() {
        show(motion = false)
        val stage = rule.onNodeWithContentDescription("星岛交互动画演示")
        rule.onNodeWithContentDescription("暂停演示").assertDoesNotExist()
        rule.onNodeWithContentDescription("播放演示").assertDoesNotExist()
        stage.performClick()
        rule.onNodeWithText("点按处理剪贴板").assertIsDisplayed()
        stage.performClick()
        rule.onNodeWithText("找到入口").assertIsDisplayed()
        stage.performSemanticsAction(SemanticsActions.OnLongClick)
        rule.onNodeWithText("长按框选提问").assertIsDisplayed()
        rule.onNodeWithContentDescription("演示第 3 步").assertIsSelected()
        rule.onNodeWithContentDescription("演示第 1 步").performClick()
        rule.onNodeWithContentDescription("演示第 1 步").assertIsSelected()
    }

    @Test fun reversingDuringOpeningStopsTheWalkthroughAndRestoresTheAnchor() {
        show(motion = true)
        val stage = rule.onNodeWithContentDescription("星岛交互动画演示")
        val before = stage.fetchSemanticsNode().boundsInRoot
        rule.mainClock.autoAdvance = false
        try {
            stage.performClick()
            rule.mainClock.advanceTimeBy(128L)
            rule.onNodeWithContentDescription("演示第 2 步").assertIsSelected()
            stage.performClick()
            rule.mainClock.advanceTimeBy(1200L)
            rule.onNodeWithContentDescription("演示第 1 步").assertIsSelected()
            rule.onNodeWithContentDescription("播放演示").assertIsDisplayed()
            org.junit.Assert.assertEquals(before, stage.fetchSemanticsNode().boundsInRoot)
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }
}
