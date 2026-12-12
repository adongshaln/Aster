package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.adong.adchat.data.THEME_FAMILY_LIQUID
import com.adong.adchat.data.THEME_FAMILY_PAPER
import com.adong.adchat.data.THEME_MODE_ASTER
import com.adong.adchat.data.THEME_MODE_DARK
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.screens.SettingsScreen
import com.adong.adchat.ui.screens.UpdateSheet
import com.adong.adchat.ui.theme.AsterTheme
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import com.adong.adchat.update.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Only exercises callbacks. No real network, package installer or permission requests. */
@RunWith(AndroidJUnit4::class)
class UpdateSheetUiTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()

    private val release = UpdateRelease(
        versionCode = BuildConfig.VERSION_CODE + 1, versionName = "9.2.1",
        minSdk = 26, apkBytes = 40_000_000, apkSha256 = "1".repeat(64),
        notes = "可以在画布中直接查看最近的作品。"
    )
    private val actions = FakeActions()
    private var busy by mutableStateOf(false)

    private fun display(
        initial: UpdateState = UpdateState(visible = true),
        settings: Boolean = false,
        largeDark: Boolean = false
    ) {
        rule.runOnUiThread {
            actions.state = initial
            val model = if (settings) ViewModelProvider(rule.activity)[MainViewModel::class.java] else null
            rule.activity.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalUpdater provides actions,
                    LocalAsterMotionEnabled provides false,
                    LocalDensity provides Density(density.density, if (largeDark) 1.5f else 1f)
                ) {
                    AsterTheme(
                        themeMode = if (largeDark) THEME_MODE_DARK else THEME_MODE_ASTER,
                        themeFamily = if (largeDark) THEME_FAMILY_LIQUID else THEME_FAMILY_PAPER
                    ) {
                        if (model != null) SettingsScreen(model, {})
                        if (actions.state.visible) UpdateSheet(actions, busy)
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun press(tag: String) = rule.onNodeWithTag("update-$tag").performScrollTo().performClick()

    @Test fun notesRevealHasIntermediateFramesAndCanReverse() {
        rule.runOnUiThread {
            rule.activity.setContent {
                AsterTheme(themeMode = THEME_MODE_ASTER, themeFamily = THEME_FAMILY_PAPER) {
                    CompositionLocalProvider(LocalAsterMotionEnabled provides true) {
                        androidx.compose.foundation.layout.Column {
                            com.adong.adchat.ui.screens.Notes("本版新特性", "新增角色库\n编写开场\n保存草稿\n试读", "notes", false)
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        val header = rule.onNodeWithTag("notes")
        val body = rule.onNodeWithTag("notes-reveal", useUnmergedTree = true)
        fun height() = body.fetchSemanticsNode().boundsInRoot.height
        rule.mainClock.autoAdvance = false
        try {
            header.performClick()
            rule.mainClock.advanceTimeBy(80)
            val part = height()
            rule.mainClock.advanceTimeBy(900)
            val full = height()
            assertTrue("Expected a real reveal, got $part / $full", part > 0f && part < full)
            header.performClick()
            rule.mainClock.advanceTimeBy(80)
            val closing = height()
            assertTrue("Expected a real collapse", closing > 0f && closing < full)
            header.performClick()
            rule.mainClock.advanceTimeBy(900)
            assertEquals(full, height(), 1f)
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    @Test fun settingsAndSearchOpenTheSameUpdateSheet() {
        display(UpdateState(phase = UpdatePhase.Available, release = release, badge = true), settings = true)
        rule.onNodeWithTag("settings-list").performScrollToNode(hasTestTag("settings-update"))
        rule.onNodeWithTag("settings-update").assertTextContains(BuildConfig.VERSION_NAME, substring = true)
            .assertTextContains("有新版本", substring = true)
        rule.onNodeWithTag("settings-search").performTextReplacement("更新日志")
        rule.onNodeWithTag("settings-update").assertIsDisplayed().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("update-sheet").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("update-status").assertTextContains("发现新版本").assertIsDisplayed()
        rule.runOnIdle { assertEquals(listOf("open"), actions.events) }
    }

    @Test fun togglesRememberExplicitChoiceAndNeverInstallAutomatically() {
        display()
        rule.onNodeWithTag("update-auto-check").assertIsOn()
        rule.onNodeWithTag("update-wifi").assertIsOff()
        press("wifi")
        rule.onNodeWithTag("update-wifi").assertIsOn()
        press("auto-check")
        rule.onNodeWithTag("update-wifi").assertIsOff().assertIsNotEnabled()
        press("check")
        rule.runOnIdle { assertEquals(listOf("wifi:true", "auto:false", "check"), actions.events) }
    }

    @Test fun transferProgressPauseResumeAndManualRetry() {
        display(UpdateState(phase = UpdatePhase.Available, release = release, visible = true,
            lastCheckedAt = 1_700_000_000_000L))
        rule.onNodeWithText(release.notes).assertExists()
        rule.onNodeWithTag("update-last-check").assertTextContains("上次检查", substring = true)
        press("download")
        rule.onNodeWithText("25%").assertExists()
        press("pause")
        rule.onNodeWithText("下载已暂停").assertExists()
        press("resume")
        rule.runOnIdle { actions.state = actions.state.copy(phase = UpdatePhase.Failed, message = "下载中断") }
        rule.onNodeWithText("下载中断").assertExists()
        press("retry")
        press("check")
        rule.runOnIdle { assertEquals(listOf("download", "pause", "download", "retry", "check"), actions.events) }
    }

    @Test fun installationAndPermissionAlwaysRequireAnExplicitTapAndAnIdleApp() {
        busy = true
        display(UpdateState(phase = UpdatePhase.Ready, release = release, visible = true), largeDark = true)
        rule.onNodeWithTag("update-busy").assertExists()
        rule.onNodeWithTag("update-install").assertIsNotEnabled()
        rule.runOnIdle {
            assertTrue(actions.events.isEmpty())
            busy = false
        }
        press("install")
        rule.runOnIdle {
            assertEquals(listOf("install"), actions.events)
            actions.state = actions.state.copy(phase = UpdatePhase.Permission)
            busy = true
        }
        rule.onNodeWithTag("update-permission").assertIsNotEnabled()
        rule.runOnIdle { busy = false }
        rule.onNodeWithTag("update-permission-hint").assertExists()
        press("permission")
        rule.runOnIdle { assertEquals(listOf("install", "install"), actions.events) }
    }

    @Test fun releaseActionsRemainReachableWithLargeText() {
        display(UpdateState(phase = UpdatePhase.Available, release = release, visible = true), largeDark = true)
        press("later")
        press("skip")
        press("releases")
        rule.runOnIdle { assertEquals(listOf("later", "skip", "releases"), actions.events) }
    }

    @Test fun previewBuildOffersOnlyReleaseInformation() {
        display(UpdateState(phase = UpdatePhase.Ready, release = release, supported = false,
            currentNotes = "改进了长文阅读。", visible = true, showWhatsNew = true))
        rule.onNodeWithText("改进了长文阅读。").assertExists()
        listOf("check", "install", "auto-check", "wifi", "download").forEach {
            rule.onNodeWithTag("update-$it").assertDoesNotExist()
        }
        press("whats-new")
        rule.onNodeWithTag("update-whats-new-content").assertDoesNotExist()
        press("releases")
        rule.runOnIdle { assertEquals(listOf("releases"), actions.events) }
    }

    private class FakeActions : UpdateActions {
        override var state by mutableStateOf(UpdateState())
        val events = mutableListOf<String>()
        override fun open() { events += "open"; state = state.copy(visible = true) }
        override fun dismiss() { state = state.copy(visible = false) }
        override fun check() { events += "check" }
        override fun setAutoCheck(enabled: Boolean) {
            events += "auto:$enabled"
            state = state.copy(autoCheck = enabled, wifiAutoDownload = enabled && state.wifiAutoDownload)
        }
        override fun setWifiAutoDownload(enabled: Boolean) {
            events += "wifi:$enabled"
            state = state.copy(wifiAutoDownload = enabled)
        }
        override fun download() {
            events += "download"
            state = state.copy(phase = UpdatePhase.Downloading, bytes = 10_000_000)
        }
        override fun pause() { events += "pause"; state = state.copy(phase = UpdatePhase.Paused) }
        override fun retry() { events += "retry" }
        override fun install() { events += "install" }
        override fun skip() { events += "skip" }
        override fun remindLater() { events += "later" }
        override fun openReleases() { events += "releases" }
    }
}
