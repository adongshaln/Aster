package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.adong.adchat.data.THEME_FAMILY_LIQUID
import com.adong.adchat.ui.theme.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LiquidGlassUiTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()

    @Test @SdkSuppress(minSdkVersion = 33)
    fun refractionProgramCompilesOnDevice() {
        rule.runOnIdle { assertTrue(Lens33.available) }
    }

    @Test @SdkSuppress(minSdkVersion = 31)
    fun lensReadsChangingSiblingAndNeverBlursItsOwnContents() {
        var backing by mutableStateOf(Color.Red)
        var taps = 0
        rule.runOnUiThread {
            rule.activity.setContent {
                AsterTheme(themeFamily = THEME_FAMILY_LIQUID) {
                    val source = rememberGlassSource()
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        AsterBackdrop()
                        Box(Modifier.size(260.dp, 158.dp).glassSource(source).background(backing))
                        CompositionLocalProvider(LocalGlassSource provides source) {
                            Box(Modifier.size(216.dp, 88.dp).asterGlass(AsterShape.pill, readContent = true)
                                .testTag("lens").clickable { taps++ }, contentAlignment = Alignment.Center) {
                                Box(Modifier.size(9.dp).background(Color.Black))
                            }
                        }
                    }
                }
            }
        }
        val lens = rule.onNodeWithTag("lens")
        fun sample(): Color {
            rule.waitForIdle()
            val pixels = lens.captureToImage().toPixelMap()
            val ink = pixels[pixels.width / 2, pixels.height / 2]
            assertTrue("Foreground should stay black", ink.red + ink.green + ink.blue < .1f)
            return pixels[pixels.width / 3, pixels.height / 2]
        }
        val first = sample()
        assertTrue("Missing red backdrop: $first", first.red > first.blue + .18f)
        rule.runOnIdle { backing = Color.Blue }
        val next = sample()
        assertTrue("Stale backdrop: $next", next.blue > next.red + .18f)
        lens.performTouchInput { click() }
        rule.runOnIdle { assertEquals(1, taps) }
    }

    @Test fun reducedMotionKeepsGlassControlsAccessible() {
        var taps = 0
        rule.runOnUiThread {
            rule.activity.setContent {
                CompositionLocalProvider(LocalAsterMotionEnabled provides false) {
                    AsterTheme(themeFamily = THEME_FAMILY_LIQUID) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            AsterBackdrop()
                            Box(Modifier.size(182.dp, 60.dp).asterGlass(AsterShape.card)
                                .testTag("cell").clickable { taps++ })
                        }
                    }
                }
            }
        }
        rule.onNodeWithTag("cell").assertHasClickAction().performTouchInput { click() }
        rule.runOnIdle { assertEquals(1, taps) }
    }
}
