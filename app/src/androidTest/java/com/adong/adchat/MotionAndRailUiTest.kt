package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import com.adong.adchat.data.*
import com.adong.adchat.ui.components.AsterPageHeader
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.components.AsterReveal
import com.adong.adchat.ui.theme.AsterTheme
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MotionAndRailUiTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()

    @Test fun resizingDoesNotReplaceTheContentOrLoseNavigation() {
        var width by mutableFloatStateOf(960f)
        var page by mutableStateOf(AppPage.Chat)
        var created = 0
        rule.runOnUiThread {
            rule.activity.setContent {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalDensity provides Density(constraints.maxWidth / width)) {
                        AsterTheme {
                            AdaptiveShell(page, { page = it }, {}) { wide ->
                                val identity = remember { ++created }
                                Text("${page.name}-$wide-$identity")
                            }
                        }
                    }
                }
            }
        }
        rule.onNodeWithTag("workspace-rail").assertIsDisplayed()
        rule.onNodeWithTag("rail-Rp").performClick()
        rule.onNodeWithText("Rp-true-1").assertIsDisplayed()
        rule.onNodeWithTag("rail-Rp").assertIsSelected()
        rule.runOnIdle { width = 390f }
        rule.onNodeWithTag("workspace-rail").assertDoesNotExist()
        rule.onNodeWithText("Rp-false-1").assertIsDisplayed()
        rule.runOnIdle { width = 900f }
        rule.onNodeWithText("Rp-true-1").assertIsDisplayed()
        assertEquals(1, created)
    }

    @Test fun offStageDrawerNeverPaintsOverNavigation() {
        rule.runOnUiThread {
            rule.activity.setContent {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalDensity provides Density(constraints.maxWidth / 960f)) {
                        AsterTheme {
                            AdaptiveShell(AppPage.Chat, {}, {}) {
                                Box(Modifier.offset(x = (-84).dp).fillMaxHeight().width(82.dp).background(Color.Magenta))
                            }
                        }
                    }
                }
            }
        }
        val rail = rule.onNodeWithTag("workspace-rail").assertIsDisplayed().captureToImage()
        val color = rail.toPixelMap()[rail.width / 2, rail.height / 2]
        assertNotEquals("Content has obscured rail", Color.Magenta, color)
    }

    @Test fun transparentPageHeadersInheritTheSelectedInk() {
        var mode by mutableStateOf(THEME_MODE_DARK)
        var family by mutableStateOf(THEME_FAMILY_LIQUID)
        rule.runOnUiThread {
            rule.activity.setContent {
                AsterTheme(mode, family) { AsterPageHeader("创作", {}) }
            }
        }
        fun titleLuminance(): Float {
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText("创作").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.single().layoutInput.style.color.luminance()
        }
        for (next in listOf(THEME_FAMILY_LIQUID, THEME_FAMILY_PAPER)) {
            rule.runOnIdle { mode = THEME_MODE_DARK; family = next }
            assertTrue("Dark $next uses light text", titleLuminance() > .65f)
            rule.runOnIdle { mode = THEME_MODE_ASTER }
            assertTrue("Light $next uses dark text", titleLuminance() < .1f)
        }
    }

    @Test fun disclosureHasMeasurableIntermediateFramesAndHonorsReducedMotion() {
        var active by mutableStateOf(false)
        var motion by mutableStateOf(true)
        rule.runOnUiThread {
            rule.activity.setContent {
                AsterTheme {
                    CompositionLocalProvider(LocalAsterMotionEnabled provides motion) {
                        Column(Modifier.testTag("height")) {
                            Spacer(Modifier.height(20.dp).width(100.dp))
                            AsterReveal(active) { Spacer(Modifier.size(160.dp)) }
                        }
                    }
                }
            }
        }
        fun height() = rule.onNodeWithTag("height").fetchSemanticsNode().boundsInRoot.height
        val closed = height()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { active = true }
        rule.mainClock.advanceTimeBy(96)
        val opening = height()
        rule.mainClock.advanceTimeBy(900)
        val expanded = height()
        assertTrue("Missing reveal frame $closed → $opening → $expanded", opening > closed && opening < expanded)
        rule.runOnUiThread { active = false }
        rule.mainClock.advanceTimeBy(80)
        val closing = height()
        assertTrue("Missing closing frame $expanded → $closing → $closed", closing < expanded && closing > closed)
        rule.mainClock.advanceTimeBy(900)
        assertEquals(closed, height(), 1f)
        rule.runOnUiThread { motion = false; active = true }
        rule.mainClock.advanceTimeBy(64)
        assertEquals(expanded, height(), 1f)
        rule.mainClock.autoAdvance = true
    }
}
