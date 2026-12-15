package com.adong.adchat

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.adong.adchat.data.ChatMessage
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.clawd.ClawdMode
import com.adong.adchat.ui.clawd.ClawdModeStore
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Real native layouts and interactions on a small phone. No service requests or real API keys. */
@RunWith(AndroidJUnit4::class)
class AsterUiSmokeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun readyForChat(): MainViewModel {
        val vm = rule.runOnIdle { ViewModelProvider(rule.activity)[MainViewModel::class.java] }
        rule.waitUntil(15_000) { vm.conversationsLoaded }
        rule.runOnIdle {
            vm.skipUserNamePrompt()
            val local = com.adong.adchat.data.ApiProfile(id = "ui-fixture", name = "本地测试",
                baseUrl = "http://127.0.0.1", chatModel = "gemini-test")
            vm.saveProfile(local)
            vm.selectDefaultChatProfile(local.id)
        }
        return vm
    }

    @Test fun drawerDismissesComposerKeyboardWithoutLosingDraftAndSearchCanStillTakeFocus() {
        val vm = readyForChat()
        val modes = ClawdModeStore(rule.activity)
        previousMode = modes.load()
        modes.save(ClawdMode.Quiet)
        rule.runOnIdle {
            vm.newConversation()
            vm.updateChatInput("尚未发送")
            vm.dismissNotice()
        }
        try {
            val input = rule.onNodeWithTag("chat-input")
            input.performClick()
            rule.waitUntil(10_000) { imeVisible() }
            rule.onNodeWithContentDescription("打开侧栏").performClick()
            rule.waitUntil(8_000) {
                !imeVisible() && rule.onAllNodesWithText("设置").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("设置").assertIsDisplayed()
            rule.onNodeWithText("搜索对话、文件或标签").performClick()
            rule.waitUntil(8_000) { imeVisible() }
            rule.onNodeWithContentDescription("关闭侧栏").performClick()
            rule.waitUntil(8_000) { !imeVisible() }
            input.assertIsNotFocused().assertTextContains("尚未发送")
            rule.runOnIdle { assertTrue(vm.messages.isEmpty()) }
        } finally {
            rule.runOnIdle { vm.updateChatInput("") }
        }
    }

    @Test fun slowHomeDragSettlesByPositionWhenReleasedAfterAPause() {
        val vm = readyForChat()
        val modes = ClawdModeStore(rule.activity)
        previousMode = modes.load()
        modes.save(ClawdMode.Quiet)
        rule.runOnIdle {
            vm.newConversation()
            vm.updateChatInput("")
            vm.dismissNotice()
        }
        val home = rule.onNodeWithTag("chat-welcome")
        val close = rule.onNodeWithContentDescription("关闭侧栏")
        fun drag(fraction: Float) = home.performTouchInput {
            down(androidx.compose.ui.geometry.Offset(width * .18f, height * .73f))
            repeat(20) { moveBy(androidx.compose.ui.geometry.Offset(width * fraction / 20, 0f), 55L) }
            advanceEventTime(180)
            up()
        }
        drag(.30f)
        close.assertIsNotDisplayed()
        drag(.66f)
        close.assertIsDisplayed().performClick()
        home.assertIsDisplayed()
    }

    @Test fun drawerReversesPartWayAndOpensOnAFullSwipe() {
        val vm = readyForChat()
        val modes = ClawdModeStore(rule.activity)
        previousMode = modes.load()
        modes.save(ClawdMode.Quiet)
        rule.runOnIdle {
            vm.newConversation()
            vm.messages.add(ChatMessage(role = "assistant", content = "沿河走到桥头，再往西走。"))
        }
        val list = rule.onNodeWithTag("chat-messages")
        val close = rule.onNodeWithContentDescription("关闭侧栏")
        list.performTouchInput {
            down(androidx.compose.ui.geometry.Offset(width * .17f, height * .53f))
            repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(width * .04f, 0f), 22L) }
            repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(-width * .04f, 0f), 22L) }
            up()
        }
        close.assertIsNotDisplayed()
        list.performTouchInput { swipeRight(startX = width * .17f, endX = width * .91f, durationMillis = 420) }
        close.assertIsDisplayed().performClick()
        close.assertIsNotDisplayed()
        list.assertIsDisplayed()
    }

    @Test fun taskCenterReportsLiveProgressAndOpensTheRightWorkspace() {
        val vm = readyForChat()
        val media = rule.runOnIdle {
            vm.newConversation()
            ViewModelProvider(rule.activity)[com.adong.adchat.ui.media.MediaDownloadViewModel::class.java]
        }
        try {
            rule.runOnIdle {
                media.setStateForTesting {
                    copy(phase = com.adong.adchat.ui.media.MediaWorkspacePhase.Downloading,
                        downloadProgress = com.adong.adchat.media.MediaDownloadProgress(24, 100),
                        queuedLinks = listOf("https://example.invalid/next.mp4"))
                }
            }
            rule.onNodeWithContentDescription("任务动态，进行中 1 项").performClick()
            rule.onNodeWithText("已下载 24%", substring = true).assertIsDisplayed()
            rule.runOnIdle {
                media.setStateForTesting {
                    copy(downloadProgress = com.adong.adchat.media.MediaDownloadProgress(65, 100))
                }
            }
            rule.onNodeWithText("已下载 65%", substring = true).assertIsDisplayed()
            screenshot("18-activity")
            rule.onNodeWithText("媒体下载").performClick()
            rule.onNodeWithText("分享链接").assertIsDisplayed()
            rule.onNodeWithText("待解析 · 1").assertIsDisplayed()
        } finally {
            rule.runOnIdle { media.setStateForTesting { com.adong.adchat.ui.media.MediaDownloadUiState() } }
        }
    }

    @Test fun projectToWorkAndBackPreservesDraft() {
        val vm = readyForChat()
        var createdNote: String? = null
        val project = com.adong.adchat.data.WorkspaceProject(name = "江南旅行手记",
            instructions = "用简短、生动的中文记录沿途见闻，保留地名与日期。",
            materials = listOf(
                com.adong.adchat.data.WorkspaceMaterial(name = "苏州散步路线", text = "从平江路出发，沿河步行到拙政园。"),
                com.adong.adchat.data.WorkspaceMaterial(name = "摄影笔记", text = "傍晚拍水巷和桥影。", enabled = false)
            ))
        rule.runOnIdle {
            vm.newConversation()
            vm.updateChatInput("")
            vm.activeWorkspace.save(project)
        }
        try {
            rule.onNodeWithText("查看项目").performClick()
            rule.waitUntil(10_000) { rule.onAllNodesWithText(project.name).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText(project.name).performClick()
            rule.onNodeWithText("在项目中新建对话").assertIsDisplayed()
            screenshot("14-project")
            rule.onNodeWithText("在项目中新建对话").performClick()
            rule.waitUntil(10_000) { vm.activeProject?.id == project.id }
            rule.runOnIdle { vm.updateChatInput("帮我整理今天的散步笔记。") }
            rule.onNodeWithText("本轮资料 · 1").performClick()
            rule.onNodeWithText("苏州散步路线").assertIsDisplayed()
            screenshot("15-context")
            rule.onNodeWithText("从作品库引用").performScrollTo().performClick()
            rule.waitUntil(10_000) {
                rule.onAllNodesWithContentDescription("新建文稿").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithContentDescription("新建文稿").performClick()
            rule.onNodeWithTag("work-title").performTextReplacement("水巷日记")
            rule.onNodeWithTag("work-body").performTextReplacement("## 清晨的平江路\n\n第一艘摇橹船经过时，河岸边的店铺才刚刚开门。")
            rule.onNodeWithText("保存版本").performClick()
            rule.waitUntil(10_000) { rule.onAllNodesWithText("引用到对话").fetchSemanticsNodes().isNotEmpty() }
            createdNote = rule.runOnIdle {
                ViewModelProvider(rule.activity)[com.adong.adchat.ui.workspace.WorkspaceViewModel::class.java]
                    .detail?.entry?.id
            }
            screenshot("16-work")
            rule.onNodeWithText("引用到对话").performClick()
            rule.onNodeWithTag("chat-input").assertTextContains("帮我整理今天的散步笔记。")
            rule.onNodeWithText("本轮资料 · 2").assertIsDisplayed()
            rule.runOnIdle {
                assertEquals(project.id, vm.activeProject?.id)
                assertEquals(1, vm.turn.selected.size)
                assertTrue(vm.turn.selected.single().content.contains("摇橹船"))
                assertFalse(vm.isChatLoading)
            }
            screenshot("17-project-chat")
        } finally {
            rule.runOnIdle {
                if (vm.activeProject?.id == project.id) vm.activeConversationId?.let { vm.deleteConversation(it) }
                vm.activeWorkspace.delete(project.id)
            }
            createdNote?.takeIf { it.startsWith("note:") }?.let { id ->
                com.adong.adchat.data.WorkArchive(rule.activity).use { it.delete(id) }
            }
        }
    }

    private var previousMode: ClawdMode? = null

    @org.junit.After fun restoreMascotPreference() {
        previousMode?.let { ClawdModeStore(rule.activity).save(it) }
    }

    @Test fun primaryPagesAndKeyboardRemainUsable() {
        // This path waits for UI idleness across several screens. The normal-mode
        // composer mascots run continuously and are exercised with a fixed clock separately.
        val modes = ClawdModeStore(rule.activity)
        previousMode = modes.load()
        modes.save(ClawdMode.Quiet)
        val vm = readyForChat()
        rule.runOnIdle {
            vm.newConversation()
            vm.updateChatInput("")
            vm.selectChatModel(vm.chatProfile.id, "gpt-5.6")
        }
        rule.onNodeWithText("一起想想").assertIsDisplayed()
        screenshot("01-chat-home")
        val compactHeight = rule.onNodeWithTag("chat-composer").fetchSemanticsNode().boundsInRoot.height
        rule.onNodeWithText("一起想想").performClick()
        rule.onNodeWithTag("chat-input").assertIsFocused()
        rule.waitUntil(10_000) { imeVisible() }
        rule.runOnIdle {
            assertTrue("Suggestions must remain editable drafts", vm.messages.isEmpty())
            assertFalse(vm.isChatLoading)
        }
        val expandedHeight = rule.onNodeWithTag("chat-composer").fetchSemanticsNode().boundsInRoot.height
        assertTrue("Composer should expand with the keyboard", expandedHeight > compactHeight + 30)
        screenshot("02-chat-keyboard")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.waitUntil(10_000) { !imeVisible() }
        // Android reports the IME target before the animated insets reach Compose.
        // Wait for the actual focus and layout changes, without dismissing either from the test.
        rule.waitUntil(5_000) {
            rule.onNodeWithTag("chat-input").fetchSemanticsNode().config
                .getOrNull(SemanticsProperties.Focused) == false &&
                rule.onNodeWithTag("chat-composer").fetchSemanticsNode().boundsInRoot.height <= compactHeight + 8
        }
        rule.waitForIdle()
        assertFalse("Keyboard must stay hidden", imeVisible())
        rule.onNodeWithTag("chat-input").assertIsNotFocused()
        assertTrue("Composer must collapse when the keyboard closes",
            rule.onNodeWithTag("chat-composer").fetchSemanticsNode().boundsInRoot.height <= compactHeight + 8)
        rule.runOnIdle {
            vm.updateChatInput("")
            vm.messages.addAll(listOf(
                ChatMessage(role = "user", content = "怎样开始一个小而美的个人项目？"),
                ChatMessage(role = "assistant", content = "## 从一个值得解决的问题开始\n\n先把目标缩小到：**一周内，做出自己愿意每天使用的东西。**\n\n1. 找到日常生活里一个反复出现的小麻烦。\n2. 只保留解决它所需的核心操作。\n3. 做出第一版，在真实使用中慢慢打磨。\n\n> 质感，来自每一个被认真对待的细节。", model = "gpt-5.6")
            ))
        }
        rule.onAllNodesWithContentDescription("复制").assertCountEquals(2)
        screenshot("03-chat-reading")
        rule.onNodeWithContentDescription("打开侧栏").performClick()
        screenshot("04-navigation")
        rule.onNodeWithText("创作").performClick()
        rule.onNodeWithText("图像创作").assertIsDisplayed()
        rule.onNodeWithText("开始生成").assertIsDisplayed()
        screenshot("05-studio")
        rule.onNodeWithText("画面设置").performScrollTo().performClick()
        rule.onNodeWithText("画布比例").performScrollTo().assertIsDisplayed()
        screenshot("06-studio-options")
        rule.onNodeWithContentDescription("打开侧栏").performClick()
        rule.onNodeWithText("下载").performClick()
        rule.onNodeWithText("解析链接").assertIsDisplayed().assertIsNotEnabled()
        screenshot("07-downloads")
        rule.onNodeWithContentDescription("打开侧栏").performClick()
        rule.onNodeWithText("设置").performClick()
        rule.onNodeWithText("服务与连接").assertIsDisplayed()
        rule.onNodeWithText("我的服务").assertDoesNotExist()
        screenshot("08-settings-home")
        rule.onNodeWithText("服务与连接").performClick()
        rule.onNodeWithText("我的服务").performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("返回设置").performClick()
        rule.onNodeWithText("默认模型").performScrollTo().performClick()
        rule.onNodeWithText("默认对话模型用于新对话和星岛。已有对话的模型在对话页单独切换。").assertIsDisplayed()
        screenshot("09-default-models")
        rule.onNodeWithContentDescription("返回设置").performClick()
        rule.onNodeWithText("助手偏好").performScrollTo().performClick()
        rule.onNodeWithText("修改自动保存，仅用于对话。").performScrollTo().assertIsDisplayed()
        screenshot("10-assistant-settings")
    }

    @Test fun scrollingWideCodeAndTablesKeepsTheDrawerClosed() {
        val code = "val route = " + "walkEast().".repeat(35)
        val table = "| 路标 | 方向 | 建筑 | 距离 | 河岸 | 路面 |\n|---|---|---|---|---|---|\n" +
            "| 旧城钟楼 | 沿街向东 | 石桥入口 | 一千二百米 | 南岸步道 | 花岗岩路面 |"
        val vm = readyForChat()
        rule.runOnIdle {
            vm.newConversation()
            vm.messages += ChatMessage(role = "assistant", content = "```kotlin\n$code\n```\n\n$table")
        }
        val range = SemanticsProperties.HorizontalScrollAxisRange
        val wide = rule.onAllNodes(SemanticsMatcher("有可横向滚动的内容") { node ->
            (node.config.getOrNull(range)?.maxValue?.invoke() ?: 0f) > 0f
        })
        wide.assertCountEquals(2)
        for (index in 0..1) {
            val reader = wide[index]
            reader.performTouchInput { swipeLeft(startX = width * .80f, endX = width * .22f) }
            assertTrue(reader.fetchSemanticsNode().config[range].value() > 0f)
            reader.performTouchInput { swipeRight(startX = width * .22f, endX = width * .80f) }
            rule.onNodeWithContentDescription("关闭侧栏").assertIsNotDisplayed()
            rule.onNodeWithTag("chat-composer").assertIsDisplayed()
        }
    }

    @Test fun settingsEditorKeepsAdvancedOptionsCollapsed() {
        rule.runOnIdle {
            ViewModelProvider(rule.activity)[MainViewModel::class.java].skipUserNamePrompt()
        }
        rule.onNodeWithContentDescription("打开侧栏").performClick()
        rule.onNodeWithText("设置").performClick()
        rule.onNodeWithText("服务与连接").assertIsDisplayed()
        screenshot("11-settings-home")
        rule.onNodeWithText("服务与连接").performClick()
        rule.onNodeWithText("我的服务").performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithContentDescription("更多")[0].performScrollTo().performClick()
        rule.onNodeWithText("地址、密钥与模型参数").performClick()
        rule.onNodeWithText("连接信息").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("GPT-5.6 Sol 优化").assertDoesNotExist()
        rule.onNodeWithText("额外请求头").assertDoesNotExist()
        screenshot("12-settings-editor")
        rule.onNodeWithTag("profile-editor-list").performScrollToNode(hasText("高级设置"))
        rule.onNode(hasText("高级设置") and hasClickAction()).performClick()
        rule.onNodeWithText("额外请求头").performScrollTo().assertIsDisplayed()
        screenshot("13-settings-advanced")
        rule.onNodeWithContentDescription("返回").performClick()
        rule.onNodeWithText("服务与连接").assertIsDisplayed()
        rule.onNodeWithText("我的服务").performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("返回设置").performClick()
        rule.onNodeWithText("默认模型").assertIsDisplayed()
    }

    private fun imeVisible(): Boolean = ViewCompat.getRootWindowInsets(rule.activity.window.decorView)
        ?.isVisible(WindowInsetsCompat.Type.ime()) == true

    private fun screenshot(name: String) {
        rule.waitForIdle()
        // Allow the Android window compositor to finish the last frame, including IME animation.
        Thread.sleep(400)
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        assertNotNull("Android screenshot unavailable", bitmap)
        val directory = File(rule.activity.getExternalFilesDir(null), "ui-preview").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap!!.recycle()
    }
}
