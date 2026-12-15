package com.adong.adchat

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.adong.adchat.ui.components.ComposerReasoningSlider
import com.adong.adchat.ui.theme.AsterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComposerReasoningSliderTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()

    @Test fun continuousDragCommitsOnlyNearestSupportedLevelOnRelease() {
        var effort by mutableStateOf("low")
        val changes = mutableListOf<String>()
        rule.runOnUiThread {
            rule.activity.setContent {
                AsterTheme {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        ComposerReasoningSlider(
                            model = "gpt-5",
                            effort = effort,
                            onEffortChange = {
                                changes += it
                                effort = it
                            }
                        )
                    }
                }
            }
        }

        val slider = rule.onNodeWithTag("reasoning-slider")
        fun dragTo(fraction: Float, expected: String) {
            val previous = changes.toList()
            val thumb = rule.onNodeWithTag("reasoning-thumb", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            val bounds = slider.fetchSemanticsNode().boundsInRoot
            val location = IntArray(2)
            rule.activity.window.decorView.getLocationOnScreen(location)
            val screen = Offset(location[0].toFloat(), location[1].toFloat())
            val start = thumb.center + screen
            val target = Offset(
                bounds.left + thumb.width / 2f + (bounds.width - thumb.width) * fraction,
                bounds.center.y
            ) + screen
        val downTime = SystemClock.uptimeMillis()
            injectTouch(MotionEvent.ACTION_DOWN, downTime, start)
            // Supply a real trajectory. A single jump in < 1 frame is extrapolated by
            // Oreo's native touch resampler, including the final ACTION_UP position.
            for (step in 1..14) {
                SystemClock.sleep(16)
                val t = step / 14f
                val progress = t * t * (3f - 2f * t)
                injectTouch(MotionEvent.ACTION_MOVE, downTime, start + (target - start) * progress)
            }
            rule.waitForIdle()
            rule.runOnIdle { assertEquals("Drag must stay pending until release", previous, changes) }
            injectTouch(MotionEvent.ACTION_UP, downTime, target)
            rule.waitForIdle()
            rule.runOnIdle {
                assertEquals(previous + expected, changes)
                assertEquals(expected, effort)
            }
        }
        // Six steps. Check both sides of the midpoint and reverse direction.
        dragTo(0.49f, "medium")
        dragTo(0.51f, "high")
        dragTo(0.49f, "medium")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun mirroredTrackRespectsTouchArrowsAndAccessibilityProgress() {
        var effort by mutableStateOf("low")
        val changes = mutableListOf<String>()
        rule.runOnUiThread {
            rule.activity.setContent {
                AsterTheme {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        ComposerReasoningSlider(model = "gpt-5", effort = effort, onEffortChange = {
                            changes += it
                            effort = it
                        })
                    }
                }
            }
        }
        val slider = rule.onNodeWithTag("reasoning-slider")
        slider.performTouchInput { click(Offset(width * .4f, center.y)) }
        rule.runOnIdle { assertEquals(listOf("high"), changes) }
        slider.performSemanticsAction(SemanticsActions.RequestFocus)
        slider.performKeyInput { keyDown(Key.DirectionRight) }
        rule.runOnIdle { assertEquals(listOf("high"), changes) }
        slider.performKeyInput { keyUp(Key.DirectionRight) }
        rule.runOnIdle { assertEquals(listOf("high", "medium"), changes) }
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        rule.runOnIdle { assertEquals(listOf("high", "medium", "low"), changes) }
    }

    private fun injectTouch(action: Int, downTime: Long, position: Offset) {
        val event = MotionEvent.obtain(
            downTime,
            SystemClock.uptimeMillis(),
            action,
            position.x,
            position.y,
            0
        ).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        try {
            assertTrue(
                InstrumentationRegistry.getInstrumentation().uiAutomation.injectInputEvent(event, true)
            )
        } finally {
            event.recycle()
        }
    }
}
