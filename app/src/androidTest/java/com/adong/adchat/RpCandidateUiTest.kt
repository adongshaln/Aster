package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.THEME_FAMILY_PAPER
import com.adong.adchat.data.THEME_MODE_ASTER
import com.adong.adchat.data.rp.RpMessage
import com.adong.adchat.data.rp.RpSwipe
import com.adong.adchat.ui.rp.RpCandidateBody
import com.adong.adchat.ui.rp.RpCandidateCount
import com.adong.adchat.ui.theme.AsterTheme
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RpCandidateUiTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()
    @Test fun draggingOnlyNavigatesExistingVariantsAndChooserJumpsDirectly() {
        val selected = mutableListOf<Int>()
        rule.runOnUiThread {
            rule.activity.setContent {
                var index by remember { mutableIntStateOf(0) }
                val message = RpMessage(role = "assistant", swipeId = index, id = 123,
                    swipes = listOf("第一幕", "第二幕", "第三幕").map { RpSwipe(it) })
                val select: (Int) -> Unit = { selected.add(it); index = it }
                AsterTheme(themeMode = THEME_MODE_ASTER, themeFamily = THEME_FAMILY_PAPER) {
                    CompositionLocalProvider(LocalAsterMotionEnabled provides true) {
                        Column(Modifier.fillMaxSize().statusBarsPadding()) {
                            RpCandidateBody(index, 3, true, select) {
                                Text(message.content, Modifier.fillMaxWidth().height(145.dp))
                            }
                            RpCandidateCount(message, false, select)
                        }
                    }
                }
            }
        }
        val body = rule.onNodeWithTag("rp-candidate-body")
        body.performTouchInput { swipeRight() }
        body.performTouchInput { swipeUp() }
        body.performTouchInput { swipeLeft() }
        rule.onNodeWithText("第二幕").assertExists()
        body.performTouchInput { swipeLeft() }
        body.performTouchInput { swipeLeft() }
        rule.onNodeWithText("第三幕").assertExists()
        rule.onNodeWithTag("rp-candidate-count").performClick()
        rule.onNodeWithTag("rp-choice-0").performClick()
        rule.onNodeWithText("第一幕").assertExists()
        rule.runOnIdle { assertEquals(listOf(1, 2, 0), selected) }
    }
}
