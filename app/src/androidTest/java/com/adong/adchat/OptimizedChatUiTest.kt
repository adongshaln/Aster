package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.adong.adchat.ui.components.ExpandableUserMessage
import com.adong.adchat.ui.theme.AsterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OptimizedChatUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun longMessageRemainsReadableAndCanExpandWithLargeFonts() {
        val text = (1..30).joinToString("\n") { "第 $it 行消息" }
        rule.runOnUiThread {
            rule.activity.setContent {
                AsterTheme {
                    val density = LocalDensity.current.density
                    CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(12.dp)) {
                            Column(Modifier.width(220.dp)) {
                                ExpandableUserMessage(100L, text)
                            }
                        }
                    }
                }
            }
        }
        val collapsed = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(collapsed) }
        assertEquals(12, collapsed.single().lineCount)
        assertTrue(collapsed.single().isLineEllipsized(11))
        rule.onNodeWithText("展开").performScrollTo().assertHeightIsAtLeast(48.dp)
        screenshot("large-font-collapsed")
        rule.onNodeWithText("展开").performClick()

        val expanded = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(expanded) }
        assertTrue(expanded.single().lineCount >= 30)
        rule.onNodeWithText("收起").performScrollTo().assertHeightIsAtLeast(48.dp)
        screenshot("large-font-expanded")
        rule.onNodeWithText("收起").performClick()
        rule.onNodeWithText("展开").performScrollTo().assertHeightIsAtLeast(48.dp)
    }

    private fun screenshot(name: String) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        // Allow SurfaceFlinger to present the frame after Compose semantics have settled.
        android.os.SystemClock.sleep(350)
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        rule.activity.saveAuditPng(bitmap, "optimized-$name.png")
    }
}
