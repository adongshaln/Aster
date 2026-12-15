package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.adong.adchat.data.THEME_FAMILY_LIQUID
import com.adong.adchat.data.THEME_FAMILY_PAPER
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.media.MediaDownloadViewModel
import com.adong.adchat.ui.screens.DrawScreen
import com.adong.adchat.ui.screens.MediaDownloadScreen
import com.adong.adchat.ui.screens.SettingsScreen
import com.adong.adchat.ui.theme.AsterTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdaptiveToolsUiTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()

    private fun layout(width: Float, content: @Composable () -> Unit) {
        rule.runOnUiThread {
            rule.activity.setContent {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val simulated = Density(constraints.maxWidth / width, fontScale = 1f)
                    CompositionLocalProvider(LocalDensity provides simulated) {
                        AsterTheme(themeFamily = if (width > 780f) THEME_FAMILY_LIQUID else THEME_FAMILY_PAPER) {
                            content()
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    @Test fun downloadAuthorizationAppearsOnlyForBilibili() {
        val media = rule.runOnIdle { ViewModelProvider(rule.activity)[MediaDownloadViewModel::class.java] }
        layout(370f) { MediaDownloadScreen(media, {}) }
        rule.onNodeWithTag("tool-results").assertDoesNotExist()
        rule.onNodeWithTag("media-bili-auth").assertDoesNotExist()
        rule.runOnIdle { media.updateInput("https://www.bilibili.com/video/BV1xx411c7mD") }
        rule.onNodeWithTag("media-bili-auth").assertIsDisplayed()
        rule.runOnIdle { media.updateInput("https://example.invalid/video.mp4") }
        rule.onNodeWithTag("media-bili-auth").assertDoesNotExist()
        rule.onNodeWithText("解析链接").assertIsEnabled()
    }

    @Test fun studioAndResultsHaveIndependentScrollAreasOnWideScreens() {
        val model = rule.runOnIdle { ViewModelProvider(rule.activity)[MainViewModel::class.java] }
        layout(940f) { DrawScreen(model, {}, {}) }
        rule.onNodeWithTag("tool-editor").assertIsDisplayed()
        rule.onNodeWithTag("tool-results").assertIsDisplayed()
        rule.onNodeWithText("画面设置").performScrollTo().performClick()
        rule.onNodeWithText("画布比例").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("开始生成").assertIsDisplayed()
    }

    @Test fun tabletSettingsKeepTheDirectoryWhenChangingDetail() {
        val model = rule.runOnIdle { ViewModelProvider(rule.activity)[MainViewModel::class.java] }
        layout(940f) { SettingsScreen(model, {}) }
        rule.onNodeWithTag("settings-navigation").assertIsDisplayed()
        rule.onNodeWithText("助手偏好").performScrollTo().performClick()
        rule.onNodeWithText("回车发送").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("settings-search").assertIsDisplayed()
        rule.onNodeWithText("外观与阅读").performScrollTo().performClick()
        rule.onNodeWithText("减弱动态效果").performScrollTo().assertIsDisplayed()
    }

    @Test fun changingDisplayedCostsDoesNotChangeThePriceEditorUnit() {
        val vm = rule.runOnIdle { ViewModelProvider(rule.activity)[MainViewModel::class.java] }
        val original = rule.runOnIdle { vm.appConfig }
        try {
            rule.runOnIdle {
                vm.setCustomBillingRows(listOf("demo-test|1|0.5|2"), "USD")
                vm.setBillingCurrency("CNY")
            }
            layout(940f) { SettingsScreen(vm, {}) }
            rule.onNodeWithText("用量与成本").performScrollTo().performClick()
            rule.onNodeWithText("编辑").performScrollTo().performClick()
            val editor = hasAnyAncestor(isDialog())
            rule.onNode(hasText("美元 $") and editor).assertIsSelected()
            rule.onNode(hasText("人民币 ¥") and editor).performClick()
            rule.onNodeWithText("保存后将按 CNY", substring = true).assertIsDisplayed()
            rule.onNodeWithText("取消").performClick()
            rule.runOnIdle {
                org.junit.Assert.assertEquals("USD", vm.appConfig.customBillingCurrency)
                org.junit.Assert.assertEquals("CNY", vm.appConfig.billingCurrency)
                org.junit.Assert.assertEquals(listOf("demo-test|1|0.5|2"), vm.appConfig.customBillingRows)
            }
        } finally {
            rule.runOnUiThread {
                vm.setCustomBillingRows(original.customBillingRows, original.customBillingCurrency)
                vm.setBillingCurrency(original.billingCurrency)
            }
        }
    }
}
