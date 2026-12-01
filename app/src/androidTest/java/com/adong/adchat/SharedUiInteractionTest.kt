package com.adong.adchat

import android.graphics.Bitmap
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.adong.adchat.data.ChatImageAttachment
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.AsterTheme
import com.adong.adchat.ui.theme.Canvas
import com.adong.adchat.ui.MainViewModel
import androidx.lifecycle.ViewModelProvider
import com.adong.adchat.data.Conversation
import com.adong.adchat.data.ChatMessage
import com.adong.adchat.data.TavernPresetConfiguration
import com.adong.adchat.data.TavernPromptSetting
import com.adong.adchat.data.TavernRegexSetting
import com.adong.adchat.data.story.StoryMessage
import com.adong.adchat.data.story.StoryMessageRevision
import com.adong.adchat.data.story.StoryMessageWithRevision
import com.adong.adchat.data.story.StoryRevisionState
import com.adong.adchat.data.story.StoryWorkspace
import com.adong.adchat.ui.screens.EmptyChat
import com.adong.adchat.ui.screens.emptyChatGreeting
import com.adong.adchat.ui.screens.StoryMessageItem
import com.adong.adchat.ui.screens.StoryWorkspaceEmpty
import com.adong.adchat.ui.screens.StructuredMessageText
import com.adong.adchat.ui.screens.TavernPresetConfigurationSheet
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Exercise the same controls used by both modes, without an API or story database fixture. */
@RunWith(AndroidJUnit4::class)
class SharedUiInteractionTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()

    private fun content(block: @Composable () -> Unit) {
        // Dismiss only the known cold-boot launcher ANR, never an Aster error dialog.
        val root = InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow
        if (root?.packageName?.toString() == "android" &&
            root.findAccessibilityNodeInfosByText("Pixel Launcher isn't responding").isNotEmpty()) {
            root.findAccessibilityNodeInfosByText("Close app").firstOrNull()
                ?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        // Install only the component fixture. Starting the full app here introduces
        // unrelated onboarding windows and Clawd animations into every idling check.
        rule.runOnUiThread { rule.activity.setContent { AsterTheme { block() } } }
        // A fixture may open its own Dialog/ModalBottomSheet, which legitimately owns
        // focus instead of the Activity. System dialogs and other apps still fail this check.
        rule.waitUntil(10_000) {
            rule.activity.hasWindowFocus() ||
                InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow
                    ?.packageName?.toString() == rule.activity.packageName
        }
    }

    @Test fun completedStoryReplyKeepsRegenerateAction() {
        val revision = StoryMessageRevision(
            id = "revision-complete",
            messageId = "message-complete",
            storyId = "story",
            timelineId = "timeline",
            workspace = StoryWorkspace.Discussion,
            content = "已经完整生成的讨论回复",
            state = StoryRevisionState.Complete
        )
        val row = StoryMessageWithRevision(
            message = StoryMessage(
                id = revision.messageId,
                storyId = revision.storyId,
                timelineId = revision.timelineId,
                workspace = revision.workspace,
                role = "assistant",
                sequence = 2,
                activeRevisionId = revision.id,
                createdAt = 1
            ),
            revision = revision
        )
        var regenerateClicks = 0
        var deleteClicks = 0

        content {
            Box(Modifier.fillMaxSize().background(Canvas).padding(20.dp)) {
                StoryMessageItem(
                    row = row,
                    displayContent = revision.content,
                    regexHtml = false,
                    prose = null,
                    workspace = StoryWorkspace.Discussion,
                    pendingCount = 0,
                    actionsEnabled = true,
                    regenerateEnabled = true,
                    onRegenerate = { regenerateClicks++ },
                    onDelete = { deleteClicks++ },
                    onOpenDiscussionAction = {},
                    onOpenPendingCandidates = {},
                    onOpenRevision = {},
                    onDetailsExpanded = {}
                )
            }
        }

        rule.onNodeWithText("重新生成", substring = false).assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(1, regenerateClicks) }
        rule.onNodeWithText("删除消息").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(1, deleteClicks) }
    }

    @Test fun tavernPromptContentCanBeSavedDiscardedAndRestored() {
        val store = com.adong.adchat.data.TavernPresetStore(rule.activity)
        val raw = """{"prompts":[{"identifier":"custom","name":"自定义写作要求","role":"system","content":"写作长度为700字。","enabled":true}],"prompt_order":[{"order":[{"identifier":"custom","enabled":true}]}]}"""
        val preset = store.importPreset(raw.byteInputStream(), "Native editor.json")
        var config by mutableStateOf(store.configuration(preset.id)!!)
        val edited = "写作长度为1000字。\n保持第一人称，不代替用户做决定。"
        try {
            content {
                TavernPresetConfigurationSheet(config, true, false, null,
                    onPromptEnabled = { id, enabled -> store.setPromptEnabled(preset.id, id, enabled); config = store.configuration(preset.id)!! },
                    onPromptContent = { id, text -> store.setPromptContent(preset.id, id, text); config = store.configuration(preset.id)!! },
                    onRegexScriptEnabled = { _, _ -> }, onRegexEnabled = {}, onReset = {}, onBack = {}, onDismiss = {})
            }
            rule.onNodeWithText("自定义写作要求").performClick()
            rule.onNodeWithTag("tavern-prompt-content").performClick().performTextReplacement(edited)
            screenshot("tavern-prompt-content-editor")
            rule.onNodeWithText("保存", substring = false).performClick()
            rule.onNodeWithTag("tavern-prompt-content").assertDoesNotExist()
            rule.runOnIdle { assertEquals(edited, store.configuration(preset.id)!!.prompts.single().content) }
            rule.onNodeWithText("自定义写作要求").performClick()
            rule.onNodeWithTag("tavern-prompt-content").assertTextContains(edited)
            rule.onNodeWithTag("tavern-prompt-content").performTextReplacement("不保存这一段")
            rule.onNodeWithText("保存").assertIsEnabled()
            rule.onNodeWithContentDescription("关闭条目编辑").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            rule.onNodeWithText("放弃修改", substring = false).performClick()
            rule.runOnIdle { assertEquals(edited, store.configuration(preset.id)!!.prompts.single().content) }
            rule.onNodeWithText("自定义写作要求").performClick()
            rule.onNodeWithText("恢复原始内容").performClick()
            rule.onNodeWithText("保存", substring = false).performClick()
            rule.runOnIdle { assertFalse(store.configuration(preset.id)!!.prompts.single().contentModified) }
        } finally { store.delete(preset.id) }
    }

    @Test fun storyThoughtSectionsAreIndependent() {
        val raw = "<think>分析\n```\n试写</think><konatan_planning~>最终规划</konatan_planning~>最终正文"
        val display = com.adong.adchat.data.story.StoryProsePresenter.present(raw, null, "assistant", 0, false, false)
        content {
            Column(Modifier.fillMaxSize().background(Canvas).statusBarsPadding().padding(20.dp).verticalScroll(rememberScrollState())) {
                Text("故事正文", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(16.dp))
                StoryProseContent(display, false)
            }
        }
        rule.onNodeWithText("最终正文").assertIsDisplayed()
        rule.onNodeWithText("思考文本").performClick()
        rule.onNodeWithText("分析\n```\n试写").assertIsDisplayed()
        rule.onNodeWithText("最终规划").assertDoesNotExist()
        rule.onNodeWithText("思考过程").performClick()
        rule.onNodeWithText("最终规划").assertIsDisplayed()
        screenshot("story-thought-sections")
        rule.onNodeWithText("思考文本").performClick()
        rule.onNodeWithText("分析\n```\n试写").assertDoesNotExist()
        rule.onNodeWithText("最终规划").assertIsDisplayed()
        rule.onNodeWithText("最终正文").assertIsDisplayed()
        rule.onNodeWithText("原始回复").assertDoesNotExist()
    }

    @Test fun storyProseUsesNativeSectionsAndRetainsPlanning() {
        val preset = com.adong.adchat.data.TavernPresetStore(rule.activity).list().first { it.builtIn }
        val raw = "<konatan_planning~>核对人物关系与地点</konatan_planning~>\n她推开了城门。\n<details><summary>摘要</summary>主角抵达新城</details>"
        val display = com.adong.adchat.data.story.StoryProsePresenter.present(raw, preset, "assistant", 0, true, false)
        content {
            Column(Modifier.fillMaxSize().background(Canvas).statusBarsPadding().padding(20.dp).verticalScroll(rememberScrollState())) {
                Text("故事正文", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(16.dp))
                StoryProseContent(display, false)
            }
        }
        rule.onNodeWithText("思考过程").performClick()
        rule.onNodeWithText("核对人物关系与地点").assertExists()
        rule.onNodeWithText("剧情摘要").performClick()
        rule.onNodeWithText("主角抵达新城").assertExists()
        rule.onNodeWithText("她推开了城门。").assertExists()
        fun hasWebView(view: android.view.View): Boolean = view is android.webkit.WebView ||
            (view is android.view.ViewGroup && (0 until view.childCount).any { hasWebView(view.getChildAt(it)) })
        rule.runOnUiThread { assertFalse(hasWebView(rule.activity.window.decorView)) }
        screenshot("story-native-prose")
        rule.onNodeWithText("思考过程").performClick()
        rule.onNodeWithText("核对人物关系与地点").assertDoesNotExist()
        rule.onNodeWithText("原始回复").assertDoesNotExist()
    }

    @Test fun storyThoughtCollapsesWhenStreamingBodyStarts() {
        var raw by mutableStateOf("<konatan_planning~>正在规划")
        content {
            val display = remember(raw) {
                com.adong.adchat.data.story.StoryProsePresenter.present(raw, null, "assistant", 0, false, true)
            }
            Column(Modifier.fillMaxSize().background(Canvas).statusBarsPadding().padding(20.dp).verticalScroll(rememberScrollState())) {
                StoryProseContent(display, true)
            }
        }
        rule.onNodeWithText("正在规划").assertIsDisplayed()
        rule.runOnIdle {
            raw = "<konatan_planning~>规划完成</konatan_planning~>正文已经开始。"
        }
        rule.waitForIdle()
        rule.onNodeWithText("正文已经开始。", substring = true).assertExists().performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("规划完成").assertDoesNotExist()
        screenshot("story-thought-auto-collapsed")
        rule.onNodeWithText("思考过程").performClick()
        rule.onNodeWithText("规划完成").assertIsDisplayed()
        rule.onNodeWithText("原始回复").assertDoesNotExist()
    }

    @Test fun builtinRegexProseRendersAndSurvivesUpdates() {
        val store = com.adong.adchat.data.TavernPresetStore(rule.activity)
        val active = requireNotNull(store.list().firstOrNull { it.builtIn })
        var prose by mutableStateOf("<konatan_planning~>正在规划。</konatan_planning~>\n正文开始。<konatan_chat>你好。</konatan_chat>")
        content {
            val display = remember(prose) {
                com.adong.adchat.data.TavernPresetRuntime.display(active, prose, "assistant", 0, true)
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                StructuredMessageText(display.structuredText(), false, false, false)
            }
        }
        rule.waitForIdle()
        repeat(3) { index ->
            rule.runOnIdle {
                prose = "<konatan_planning~>下一段规划。</konatan_planning~>\n" +
                    "长篇正文第${index}段。".repeat(500) + "<konatan_chat>更新后的气泡。</konatan_chat>"
            }
            rule.waitForIdle()
        }
        rule.runOnIdle { prose = "普通正文。" }
        rule.onNodeWithText("普通正文。").assertExists()
    }

    @Test fun tavernMacrosCompileAndExpandOnAndroid() {
        val base = com.adong.adchat.data.TavernPresetStore(rule.activity).list().first { it.builtIn }
        val prompt = base.prompts.first().copy(identifier = "macro-probe", role = "system", marker = false,
            content = "{{user}}/{{setvar::tone::温柔}}{{getvar::tone}}")
        val preset = base.copy(prompts = listOf(prompt),
            promptOrder = listOf(com.adong.adchat.data.TavernPromptOrderEntry("macro-probe", true)),
            assistantPrefill = "")
        val prepared = com.adong.adchat.data.TavernPresetRuntime.prepare(preset, "BASE", emptyList(), regexEnabled = false)
        assertEquals("用户/温柔", prepared.history.single().content)
        val script = base.regexScripts.first().copy(findRegex = "/{{user}}/g", replaceString = "作者",
            substituteRegex = 2, trimStrings = emptyList(), disabled = false, placement = setOf(2),
            markdownOnly = true, promptOnly = false, minDepth = null, maxDepth = null)
        val displayed = com.adong.adchat.data.TavernPresetRuntime.display(
            base.copy(regexScripts = listOf(script)), "用户说话", "assistant", 0, true)
        assertEquals("作者说话", displayed.text)
        assertTrue(displayed.skippedScripts.isEmpty())
    }

    @Test fun sharedSkillSelectionPersistsAndDoesNotLeakIntoOtherWorkspaces() {
        val context = rule.activity.applicationContext
        val runtime = com.adong.adchat.data.SkillRuntime.persistent(context)
        val output = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(output).use { zip ->
            mapOf("SKILL.md" to "---\nname: native-writing-test\ndescription: 检查人物动机与剧情边界\n---\n读取 references/rules.md", "references/rules.md" to "不让人物知晓未获知的信息").forEach { (path, text) ->
                zip.putNextEntry(java.util.zip.ZipEntry(path)); zip.write(text.toByteArray()); zip.closeEntry()
            }
        }
        val skill = runtime.installZip(output.toByteArray())
        val tag = "skill-select-${skill.sourceUrl}"
        var open by mutableStateOf(true)
        fun awaitSelection() {
            rule.waitUntil(10_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
            rule.waitUntil(10_000) {
                rule.onAllNodes(hasTestTag(tag) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
        }
        try {
            runtime.select("native-discussion", emptySet())
            runtime.select("native-prose", emptySet())
            assertEquals("Imported manifest name", "native-writing-test", skill.name)
            assertTrue("Installed package must be visible to a newly opened library",
                com.adong.adchat.data.SkillRuntime.persistent(context).listInstalled().any { it.sourceUrl == skill.sourceUrl })
            content { if (open) SkillLibrarySheet("native-discussion", { open = false }) }
            awaitSelection()
            rule.onNodeWithTag(tag).performScrollTo().performClick()
            rule.waitUntil(10_000) { runtime.selected("native-discussion").isNotEmpty() }
            rule.onNodeWithTag(tag).assertIsOn()
            screenshot("skill-library-selection")
            assertTrue(runtime.selected("native-prose").isEmpty())
            // Reopen through the same modal state, as a user would, to verify persisted selection.
            rule.onNodeWithContentDescription("关闭").performScrollTo().performClick()
            rule.onNodeWithTag(tag).assertDoesNotExist()
            rule.runOnIdle { open = true }
            awaitSelection()
            rule.onNodeWithTag(tag).performScrollTo().assertIsOn()
            rule.onNodeWithText("停用", substring = false).performScrollTo().performClick()
            rule.waitUntil(10_000) {
                runtime.selected("native-discussion").isEmpty() && runtime.selection("native-discussion").isEmpty()
            }
            rule.onNodeWithTag(tag).performScrollTo().assertIsOff().assertIsNotEnabled()
            rule.onNodeWithText("启用", substring = false).performScrollTo().performClick()
            awaitSelection()
            rule.onNodeWithTag(tag).performScrollTo().assertIsOff().performClick()
            rule.waitUntil(10_000) { runtime.selected("native-discussion").isNotEmpty() }
            rule.onNodeWithTag(tag).assertIsOn().performClick()
            rule.waitUntil(10_000) { runtime.selection("native-discussion").isEmpty() }
            rule.onNodeWithTag(tag).assertIsOff()
        } finally {
            runtime.remove(skill.sourceUrl)
            runtime.select("native-discussion", emptySet())
            runtime.select("native-prose", emptySet())
        }
    }

    @Test fun ordinaryComposerCollapsesWithoutLosingDraft() = checkKeyboard("chat")
    @Test fun storyComposerCollapsesWithoutLosingDraft() = checkKeyboard("story")

    @Test fun tavernPresetConfigurationExposesDefaultsAndChoices() {
        var promptChanged = false
        var configuration by mutableStateOf(
            TavernPresetConfiguration(
                id = "preview",
                name = "泉此方周年预设",
                builtIn = true,
                prompts = listOf(
                    TavernPromptSetting("base", "基础规则", "system", "保持人物设定。", false, true, true),
                    TavernPromptSetting("style", "可选文风", "system", "采用轻快叙事。", false, false, false)
                ),
                regexScripts = listOf(
                    TavernRegexSetting(0, "card", "回复卡片", "/<card>(.*?)<\\/card>/g", "$1", setOf(2), false, true, null, 1, true, true)
                ),
                helperScriptCount = 1
            )
        )
        content {
            TavernPresetConfigurationSheet(
                configuration = configuration,
                regexEnabled = true,
                busy = false,
                error = null,
                onPromptEnabled = { id, enabled ->
                    promptChanged = id == "style" && enabled
                    configuration = configuration.copy(prompts = configuration.prompts.map {
                        if (it.identifier == id) it.copy(enabled = enabled) else it
                    })
                },
                onRegexScriptEnabled = { _, _ -> },
                onPromptContent = { _, _ -> },
                onRegexEnabled = {},
                onReset = {},
                onBack = {},
                onDismiss = {}
            )
        }
        rule.onNodeWithText("提示词 2").assertIsDisplayed()
        rule.onNodeWithText("基础规则").assertIsDisplayed()
        rule.onNodeWithText("可选文风").assertIsDisplayed()
        rule.onNodeWithText("已停用").performClick()
        rule.onNodeWithText("基础规则").assertDoesNotExist()
        rule.onAllNodes(isToggleable()).onFirst().performClick()
        rule.runOnIdle { assertTrue(promptChanged) }
        rule.onNodeWithText("正则 1").performClick()
        rule.onNodeWithText("回复卡片").assertIsDisplayed().performClick()
        rule.onNodeWithText("查找表达式").assertIsDisplayed()
        rule.onNodeWithText("关闭").performClick()
        screenshot("tavern-preset-configuration")
    }

    @Test fun inlineSuggestionStaysOutOfDraftAndDoesNotMoveTheCapsule() {
        var draft by mutableStateOf("")
        var suggestion by mutableStateOf<String?>(null)
        var sent = ""
        content {
            Box(Modifier.fillMaxSize()) {
                ConversationComposer(draft, emptyList(), false, false,
                    { draft = it; suggestion = null }, {}, {}, { sent = draft }, {}, {},
                    modifier = Modifier.align(Alignment.BottomCenter),
                    suggestion = suggestion,
                    onSuggestionClick = { sent = suggestion.orEmpty(); suggestion = null })
            }
        }
        val before = rule.onNodeWithTag("chat-composer").fetchSemanticsNode().boundsInRoot
        rule.runOnIdle { suggestion = "请给一个带注释的缓存示例" }
        rule.onNodeWithText("请给一个带注释的缓存示例", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(before, rule.onNodeWithTag("chat-composer").fetchSemanticsNode().boundsInRoot)
        rule.onNodeWithTag("chat-input").assert(SemanticsMatcher.expectValue(
            SemanticsProperties.EditableText, androidx.compose.ui.text.AnnotatedString("")))
        rule.onNodeWithContentDescription("发送建议").performClick()
        rule.runOnIdle {
            assertEquals("请给一个带注释的缓存示例", sent)
            assertEquals("", draft)
            suggestion = "请说明离线修改如何合并"
        }
        rule.onNodeWithTag("chat-input").performTextInput("我来输入")
        rule.onNodeWithText("请说明离线修改如何合并", useUnmergedTree = true).assertDoesNotExist()
        rule.runOnIdle { assertEquals("我来输入", draft) }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun expandedDraftPreservesTextAndSelection() {
        var draft by mutableStateOf("第一行\n第二行")
        var sent = ""
        content {
            Box(Modifier.fillMaxSize().imePadding().navigationBarsPadding()) {
                ConversationComposer(draft, emptyList(), false, false, { draft = it }, {}, {},
                    { sent = draft }, {}, {}, modifier = Modifier.align(Alignment.BottomCenter))
            }
        }
        rule.onNodeWithTag("chat-input").performClick()
        rule.onNodeWithContentDescription("展开草稿").performClick()
        val revised = "第一行：补充世界观\n第二行：安排人物出场\n第三行：暂时保留悬念"
        rule.onNodeWithTag("chat-expanded-input").performTextReplacement(revised)
        rule.onNodeWithTag("chat-expanded-input").performTextInputSelection(TextRange(3, 8))
        rule.runOnIdle { assertEquals(revised, draft); assertEquals("", sent) }
        screenshot("long-draft-editor")
        rule.onNodeWithContentDescription("收起草稿").performClick()
        rule.onNodeWithTag("chat-expanded-input").assertDoesNotExist()
        rule.onNodeWithTag("chat-input").assertTextEquals(revised)
        rule.onNodeWithTag("chat-input").assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(3, 8)))
        rule.onNodeWithTag("chat-input").performClick()
        rule.onNodeWithContentDescription("展开草稿").performClick()
        rule.onNodeWithText("发送").performClick()
        rule.runOnIdle { assertEquals(revised, sent) }
        rule.onNodeWithTag("chat-expanded-input").assertDoesNotExist()
    }

    @Test fun expandedDraftHonorsImportAndStopState() {
        var draft by mutableStateOf("草稿")
        var importing by mutableStateOf(false)
        var loading by mutableStateOf(false)
        var stops = 0
        var sends = 0
        content {
            ConversationComposer(draft, emptyList(), loading, importing, { draft = it }, {}, {},
                { sends++ }, { stops++ }, {})
        }
        rule.onNodeWithTag("chat-input").performClick()
        rule.onNodeWithContentDescription("展开草稿").performClick()
        rule.runOnIdle { importing = true }
        rule.onNodeWithText("发送").assertIsNotEnabled()
        rule.runOnIdle { loading = true }
        rule.onNodeWithText("停止生成").assertIsEnabled().performClick()
        rule.runOnIdle { assertEquals(1, stops); assertEquals(0, sends); loading = false; importing = false }
        rule.onNodeWithText("发送").assertIsEnabled().performClick()
        rule.runOnIdle { assertEquals(1, sends) }
    }

    private fun checkKeyboard(mode: String) {
        var draft by mutableStateOf("第一行\n第二行\n第三行")
        content {
            Box(Modifier.fillMaxSize().imePadding().navigationBarsPadding()) {
                ConversationComposer(draft, emptyList(), false, false, { draft = it }, {}, {}, {}, {}, {},
                    modifier = Modifier.align(Alignment.BottomCenter), testTag = mode)
            }
        }
        val compact = rule.onNodeWithTag("$mode-composer").fetchSemanticsNode().boundsInRoot.height
        rule.onNodeWithTag("$mode-input").performClick()
        rule.onNodeWithTag("$mode-input").assertIsFocused()
        // Request the software IME explicitly: CI emulators also have a hardware keyboard.
        rule.runOnUiThread {
            WindowCompat.getInsetsController(rule.activity.window, rule.activity.window.decorView)
                .show(WindowInsetsCompat.Type.ime())
        }
        try { rule.waitUntil(10_000) { imeVisible() } }
        catch (error: Throwable) { throw AssertionError("$mode: software keyboard did not open", error) }
        rule.waitUntil(5_000) {
            rule.onNodeWithTag("$mode-composer").fetchSemanticsNode().boundsInRoot.height > compact + 20
        }
        screenshot("$mode-expanded")
        rule.runOnUiThread {
            WindowCompat.getInsetsController(rule.activity.window, rule.activity.window.decorView)
                .hide(WindowInsetsCompat.Type.ime())
        }
        try { rule.waitUntil(10_000) { !imeVisible() } }
        catch (error: Throwable) { throw AssertionError("$mode: software keyboard did not close", error) }
        // Window visibility changes before the final IME / Compose animation frames.
        rule.waitUntil(5_000) {
            kotlin.math.abs(rule.onNodeWithTag("$mode-composer").fetchSemanticsNode().boundsInRoot.height - compact) < 3
        }
        rule.onNodeWithTag("$mode-input").assertIsNotFocused()
        rule.runOnIdle { assertEquals("第一行\n第二行\n第三行", draft) }
        screenshot("$mode-collapsed")
    }

    @Test fun importingBlocksSendAndRemovalButNeverBlocksStop() {
        var importing by mutableStateOf(true)
        var generating by mutableStateOf(false)
        var sends = 0
        var stops = 0
        var removals = 0
        val attachments = listOf(ChatImageAttachment(id = "image", uri = "file:///missing-preview.jpg", name = "参考图"))
        content {
            ConversationComposer("草稿", attachments, generating, importing, {}, {}, { removals++ },
                { sends++ }, { stops++ }, {})
        }
        rule.onNodeWithContentDescription("发送").assertIsNotEnabled()
        rule.onNodeWithContentDescription("移除 参考图").assertIsNotEnabled()
        rule.runOnIdle { generating = true }
        rule.onNodeWithContentDescription("停止生成").assertIsEnabled().performClick()
        rule.runOnIdle { assertEquals(1, stops); assertEquals(0, sends); generating = false; importing = false }
        rule.onNodeWithContentDescription("移除 参考图").performClick()
        rule.onNodeWithContentDescription("发送").performClick()
        rule.runOnIdle { assertEquals(1, removals); assertEquals(1, sends) }
    }

    @Test fun selectionsRevealCurrentChoiceAndResetAfterSearch() {
        content {
            AdSelectionSheet("选择模型", "当前使用的模型", (0..59).map { AdChoiceOption("$it", "模型 $it") },
                "54", {}, {})
        }
        rule.onNodeWithText("模型 54", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("搜索").performTextInput("模型 2")
        rule.onNode(hasText("模型 2") and hasClickAction() and !hasSetTextAction()).assertIsDisplayed()
        rule.onNodeWithText("模型 54", useUnmergedTree = true).assertDoesNotExist()
        screenshot("model-search")
    }

    @Test fun longOptionsRemainReachableAtLargeFontSize() {
        content {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                AsterOptionsSheet("输入选项", "添加参考资料与选择工具", {}) {
                    repeat(12) { index ->
                        ConversationSheetAction(Icons.Rounded.AttachFile, "操作 $index", true, {}, Modifier.fillMaxWidth(), "详细说明")
                    }
                }
            }
        }
        rule.onNodeWithText("操作 11").performScrollTo().assertIsDisplayed().performClick()
        screenshot("large-font-options")
    }

    @Test fun copyConfirmsAndSelectedTabDoesNotRetrigger() {
        var switches = 0
        content {
            Column {
                ConversationCopyAction("需要复制的内容")
                AsterSegmentedControl(listOf("讨论", "正文"), 0, { switches++ })
            }
        }
        rule.onNodeWithText("复制").performClick()
        rule.onNodeWithText("已复制").assertIsDisplayed()
        rule.onNodeWithText("讨论").performClick()
        rule.runOnIdle { assertEquals(0, switches) }
        rule.onNodeWithText("正文").performClick()
        rule.runOnIdle { assertEquals(1, switches) }
    }

    @Test fun welcomeCardsAndSharedReadingPreview() {
        var screen by mutableStateOf(0)
        var chosen = ""
        content {
            Column(Modifier.fillMaxSize().background(Canvas).statusBarsPadding().navigationBarsPadding()) {
                ConversationHeader(if (screen == 2) "林间回声" else "Aster", "gemini · 创作伙伴", {}, {}) {}
                if (screen == 2) AsterSegmentedControl(listOf("讨论", "正文"), 0, {})
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (screen) {
                        0 -> BaselineEmptyChat("gemini", {}, {}, Modifier.fillMaxSize().padding(bottom = 82.dp))
                        1 -> EmptyChat("gemini", {}, Modifier.fillMaxSize().padding(bottom = 82.dp))
                        2 -> StoryWorkspaceEmpty(StoryWorkspace.Discussion, Modifier.fillMaxSize().padding(bottom = 82.dp)) { chosen = it }
                        else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(horizontal = 22.dp, vertical = 20.dp).padding(bottom = 82.dp)) {
                            ConversationAuthor()
                            StructuredMessageText("# 雨后的森林\n\n晨光穿过树梢，在湿润的石阶上留下细碎的光。远处传来鸟鸣，溪水沿着林间的小路缓缓流过。\n\n## 留给这一幕的细节\n\n- 树叶上尚未落下的雨滴\n- 旧木门轻轻开启的声音\n- 一封还没有拆开的信\n\n> 她停在门前，没有立刻推门。那些想说的话，似乎都被清晨的风留在了身后。\n\n故事可以在这里放慢一点，让人物的犹豫通过动作显露出来。", false, false)
                        }
                    }
                    ConversationComposer("", emptyList(), false, false, {}, {}, {}, {}, {}, {},
                        modifier = Modifier.align(Alignment.BottomCenter))
                }
            }
        }
        screenshot("welcome-before")
        rule.runOnIdle { screen = 1 }
        // Selection has dedicated unit coverage; render any valid opening naturally,
        // without coupling this screenshot test to the emulator's clock or a user name.
        val greetings = (0..23).flatMap { hour -> (0..3).map { roll -> emptyChatGreeting(hour, roll) } }.toSet()
        rule.onNode(SemanticsMatcher("有效时段问候") { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text in greetings } == true
        }).assertIsDisplayed()
        screenshot("welcome-after")
        rule.runOnIdle { screen = 2 }
        rule.onNodeWithText("故事，从想象开始。").assertIsDisplayed()
        screenshot("story-welcome-after")
        rule.onNodeWithText("梳理走向").performClick()
        rule.runOnIdle { assertTrue(chosen.contains("不要把讨论当作已发生的剧情")); screen = 3 }
        screenshot("reading-after")
    }

    @Test fun drawerKeepsSearchNavigationAndActionsReachable() {
        lateinit var vm: MainViewModel
        val now = System.currentTimeMillis()
        var redesigned by mutableStateOf(false)
        var destination: AppPage? = null
        var selected = ""
        rule.runOnUiThread {
            vm = ViewModelProvider(rule.activity)[MainViewModel::class.java]
            vm.conversations.clear()
            vm.conversations.addAll(listOf(
                Conversation(id = "forest", title = "林间回声 · 第一幕", messages = listOf(ChatMessage(role = "assistant", content = "晨光穿过树梢，她在旧木门前停下。")), updatedAt = now),
                Conversation(id = "notes", title = "晨间笔记", messages = listOf(ChatMessage(role = "user", content = "把今天最重要的三件事整理一下。")), updatedAt = now - 3600000),
                Conversation(id = "ideas", title = "一个新故事的想法", messages = listOf(ChatMessage(role = "assistant", content = "我们可以先从人物的动机开始。")), updatedAt = now - 86400000),
                Conversation(id = "reading", title = "最近读到的一句话", messages = listOf(ChatMessage(role = "user", content = "帮我理解这段文字中的比喻。")), updatedAt = now - 172800000)
            ))
            vm.selectConversation("forest")
        }
        content {
            if (redesigned) AppDrawer(
                vm = vm,
                currentPage = AppPage.Chat,
                onNewChat = {},
                onConversation = { selected = it },
                onNavigate = { destination = it },
                onClose = {}
            )
            else BaselineAppDrawer(vm, AppPage.Chat, {}, {}, {}, {}, {})
        }
        screenshot("drawer-before")
        rule.runOnIdle { redesigned = true }
        rule.onNodeWithText("对话记录").assertIsDisplayed()
        screenshot("drawer-after")
        rule.onNodeWithText("剧情").performClick()
        rule.runOnIdle { assertEquals(AppPage.Rp, destination) }
        rule.onNode(hasSetTextAction()).performTextReplacement("林间")
        rule.onNodeWithText("晨间笔记").assertDoesNotExist()
        rule.onNodeWithText("林间回声 · 第一幕").performClick()
        rule.runOnIdle { assertEquals("forest", selected) }
        rule.onNodeWithContentDescription("更多：林间回声 · 第一幕").performClick()
        rule.onNodeWithText("重命名").assertIsDisplayed()
        rule.onNodeWithText("删除对话").assertIsDisplayed()
    }

    @Test fun modelContextEditorValidatesAppliesAndResets() {
        var applied: com.adong.adchat.data.ModelContextLimits? = null
        var changes = 0
        content {
            com.adong.adchat.ui.screens.ModelContextDialog("gemini-custom",null,{}, { applied=it;changes++ })
        }
        rule.onNodeWithText("应用").assertIsNotEnabled()
        rule.onNodeWithText("128K").performClick()
        rule.onNodeWithText("应用").assertIsEnabled().performClick()
        rule.runOnIdle { assertEquals(131072,applied?.windowTokens);assertEquals(8192,applied?.outputTokens) }
        rule.onNodeWithText("上下文窗口 · Token").performTextReplacement("4096")
        rule.onNodeWithText("应用").assertIsNotEnabled()
        rule.onNodeWithText("最大输出 · Token").performTextReplacement("512")
        rule.onNodeWithText("应用").assertIsEnabled()
        screenshot("model-context")
        rule.onNodeWithText("恢复默认").performClick()
        rule.runOnIdle { assertNull(applied);assertEquals(2,changes) }
    }

    @Test fun modelPickerPresetsSaveWithoutChangingRoutesOrClosingSheet() {
        lateinit var vm: MainViewModel
        val profile=com.adong.adchat.data.ApiProfile(id="context-picker-test", name="创作 API",baseUrl="https://example.com",
            chatModel="gemini-a",cachedModels=listOf(com.adong.adchat.data.ApiModel("gemini-a"),com.adong.adchat.data.ApiModel("gemini-b")),
            modelContexts=mapOf("gemini-b" to com.adong.adchat.data.ModelContextLimits(131072,16384)))
        var picked=""
        var dismissed=false
        rule.runOnUiThread {
            vm=ViewModelProvider(rule.activity)[MainViewModel::class.java]
            vm.saveProfile(profile)
        }
        content {
            QuickModelSwitcher(RouteKind.Chat,vm,{dismissed=true},{},routeProfileId=profile.id,routeModel="gemini-b",
                onSelectChatModel={ id,model -> picked="$id/$model" })
        }
        rule.onNodeWithContentDescription("设置 gemini-b 的上下文").performScrollTo().performClick()
        rule.onNodeWithText("512K").performScrollTo().performClick()
        rule.onNode(hasText("512K") and SemanticsMatcher.expectValue(SemanticsProperties.Selected,true)).assertExists()
        rule.runOnIdle {
            assertFalse(dismissed);assertEquals("",picked)
            val saved=com.adong.adchat.data.ConfigStore(rule.activity).load().profiles.first { it.id==profile.id }
            assertEquals(524288,saved.modelContexts["gemini-b"]?.windowTokens)
            assertEquals(16384,saved.modelContexts["gemini-b"]?.outputTokens)
            assertNull(saved.modelContexts["gemini-a"])
            assertEquals("gemini-a",saved.chatModel)
        }
        screenshot("quick-context-presets")
        rule.onNodeWithText("gemini-a").performScrollTo().performClick()
        rule.runOnIdle { assertEquals("context-picker-test/gemini-a",picked);assertTrue(dismissed) }
    }

    @Test fun htmlPreviewWaitsForCompletionRunsOfflineAndOpensFullscreen() {
        var streaming by mutableStateOf(true)
        val html = """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <style>body{margin:0;background:#d9f0eb;font-family:sans-serif;padding:24px;color:#21483c}button{padding:14px;border:0;border-radius:20px;background:#21483c;color:white}</style></head>
            <body><h1>灵感花园</h1><p>HTML · CSS · JavaScript</p><button onclick="this.textContent='已点亮 ✨'">点亮灵感</button>
            <script>addEventListener('message',async()=>{
              let storageBlocked=false,parentBlocked=false,networkBlocked=false;
              try{localStorage.setItem('test','x')}catch(e){storageBlocked=true}
              try{parent.document.body.innerHTML}catch(e){parentBlocked=true}
              try{await fetch('https://example.com/aster-preview-probe')}catch(e){networkBlocked=true}
              document.querySelector('button').click();
              parent.postMessage({rendered:document.querySelector('button').textContent==='已点亮 ✨',storageBlocked,parentBlocked,networkBlocked},'*');
            });</script></body></html>""".trimIndent()
        content {
            Column(Modifier.fillMaxSize().background(Canvas).statusBarsPadding().padding(16.dp)) {
                Text("Aster", style=MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(20.dp))
                StructuredMessageText("```html\n$html\n```", streaming, false)
            }
        }
        rule.onNodeWithContentDescription("全屏预览 HTML").assertIsNotEnabled()
        rule.runOnIdle { streaming = false }
        fun findWebView(view: android.view.View): android.webkit.WebView? {
            if (view is android.webkit.WebView) return view
            if (view is android.view.ViewGroup) for (i in 0 until view.childCount) {
                findWebView(view.getChildAt(i))?.let { return it }
            }
            return null
        }
        var web: android.webkit.WebView? = null
        rule.waitUntil(10_000) {
            rule.runOnUiThread { web = findWebView(rule.activity.window.decorView) }
            web != null
        }
        fun evaluate(script: String): String {
            val latch = java.util.concurrent.CountDownLatch(1)
            var result = ""
            rule.runOnUiThread { web!!.evaluateJavascript(script) { result = it; latch.countDown() } }
            assertTrue(latch.await(5, java.util.concurrent.TimeUnit.SECONDS))
            return result
        }
        rule.waitUntil(15_000) {
            evaluate("document.readyState") == "\"complete\""
        }
        evaluate("window.addEventListener('message',e=>window.__htmlProbe=e.data)")
        rule.waitUntil(15_000) {
            evaluate("document.querySelector('iframe').contentWindow.postMessage('probe','*')")
            evaluate("JSON.stringify(window.__htmlProbe)").contains("rendered")
        }
        val report = org.json.JSONTokener(evaluate("JSON.stringify(window.__htmlProbe)")).nextValue() as String
        val checks = org.json.JSONObject(report)
        listOf("rendered", "storageBlocked", "parentBlocked", "networkBlocked").forEach { assertTrue(it, checks.getBoolean(it)) }
        fun awaitPaintedHtml(fullscreen: Boolean = false) {
            // A running DOM is not proof that WebView has submitted visible pixels.
            rule.waitUntil(20_000) {
                val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                var green = 0
                var toolbarInk = 0
                if (bitmap != null) {
                    for (y in 0 until bitmap.height step 12) for (x in 0 until bitmap.width step 12) {
                        val pixel = bitmap.getPixel(x, y)
                        if (kotlin.math.abs(android.graphics.Color.red(pixel) - 217) < 5 &&
                            kotlin.math.abs(android.graphics.Color.green(pixel) - 240) < 5 &&
                            kotlin.math.abs(android.graphics.Color.blue(pixel) - 235) < 5) green++
                    }
                    if (fullscreen) {
                        // Check the 56 dp close/title bar below the status bar as well as HTML.
                        val density = rule.activity.resources.displayMetrics.density
                        val top = (28 * density).toInt()
                        val bottom = (72 * density).toInt().coerceAtMost(bitmap.height)
                        for (y in top until bottom step 2) for (x in 0 until bitmap.width step 2) {
                            val pixel = bitmap.getPixel(x, y)
                            if (android.graphics.Color.red(pixel) < 110 && android.graphics.Color.green(pixel) < 110 &&
                                android.graphics.Color.blue(pixel) < 110) toolbarInk++
                        }
                    }
                    bitmap.recycle()
                }
                green > 100 && (!fullscreen || toolbarInk > 100)
            }
        }
        android.util.Log.i("HtmlPreviewTest", evaluate("JSON.stringify({width:innerWidth,height:innerHeight,frame:document.querySelector('iframe').getBoundingClientRect().toJSON()})"))
        awaitPaintedHtml()
        screenshot("html-inline-preview")
        rule.onNodeWithContentDescription("全屏预览 HTML").performClick()
        rule.onNodeWithContentDescription("关闭 HTML 预览").assertExists()
        awaitPaintedHtml(fullscreen = true)
        screenshot("html-fullscreen-preview")
        rule.onNodeWithContentDescription("关闭 HTML 预览").performClick()
        rule.onNodeWithContentDescription("复制 HTML 代码").assertExists()
        rule.onNodeWithText(html).assertDoesNotExist()
        rule.onNodeWithText("下载 HTML").assertIsEnabled()
    }

    @Test fun generatedPdfAndOfficeFilesHaveRealBytesAndSurviveSaving() {
        val markdown = "# 中文文档验证\n\n| 项目 | 金额 |\n| --- | --- |\n| 木材 | 12.5 |\n\n" +
            (1..90).joinToString("\n\n") { "第${it}段：这是用于验证自动分页、中文字体以及正文完整性的文档内容。Document paragraph $it." } + "\n\nEND_OF_DOCUMENT"
        val samples = listOf(
            Triple("generated-sample.pdf", com.adong.adchat.data.DocumentFiles.PDF, markdown),
            Triple("generated-sample.docx", com.adong.adchat.data.DocumentFiles.DOCX, markdown),
            Triple("generated-sample.xlsx", com.adong.adchat.data.DocumentFiles.XLSX, """{"sheets":[{"name":"预算","rows":[["项目","金额"],["木材",12.5],["石材",20],["合计",{"formula":"SUM(B2:B3)"}]]},{"name":"人物","rows":[["姓名","状态"],["爱丽丝","已确认"]]}]}"""),
            Triple("generated-sample.pptx", com.adong.adchat.data.DocumentFiles.PPTX, """{"slides":[{"title":"故事创作计划","bullets":["建立世界观与人物关系","讨论设定后再推进正文"]},{"title":"下一步行动","bullets":["确认关键剧情","完成第一章"]}]}""")
        )
        samples.forEach { (name, mime, source) ->
            val call = com.adong.adchat.data.PendingToolCall(name, name, com.adong.adchat.data.CREATE_FILE_TOOL,
                org.json.JSONObject().put("filename", name).put("mime_type", mime).put("content", source).toString())
            val result = com.adong.adchat.data.executeAppTool(call)
            assertEquals(result.output, com.adong.adchat.data.TOOL_STATUS_COMPLETED, result.activity.status)
            val file = requireNotNull(result.generatedFile)
            val attachment = com.adong.adchat.data.ChatFileAttachment(name = file.name, mimeType = file.mimeType, content = file.content, encoding = file.encoding)
            val bytes = attachment.bytes()
            assertEquals(bytes.size, attachment.sizeBytes)
            if (mime == com.adong.adchat.data.DocumentFiles.PDF) {
                assertTrue(bytes.copyOfRange(0, 5).decodeToString().startsWith("%PDF-"))
                val local = File(rule.activity.cacheDir, name).apply { writeBytes(bytes) }
                android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(local, android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use {
                    assertTrue("PDF must paginate", it.pageCount >= 3)
                }
            } else assertEquals("PK", bytes.copyOfRange(0, 2).decodeToString())
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime)
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download/aster-ui-preview")
            }
            val resolver = rule.activity.contentResolver
            val uri = requireNotNull(resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
            requireNotNull(resolver.openOutputStream(uri)).use { it.write(bytes) }
            val saved = requireNotNull(resolver.openInputStream(uri)).use { it.readBytes() }
            assertArrayEquals(bytes, saved)
        }
    }

    private fun imeVisible() = ViewCompat.getRootWindowInsets(rule.activity.window.decorView)
        ?.isVisible(WindowInsetsCompat.Type.ime()) == true

    private fun screenshot(name: String) {
        rule.waitForIdle()
        // Compose semantics can settle before SurfaceFlinger presents the new frame.
        // Finish transient ripples and allow the native window to draw before capture.
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        android.os.SystemClock.sleep(350)
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        assertNotNull(bitmap)
        val directory = File(rule.activity.getExternalFilesDir(null), "ui-preview").apply { mkdirs() }
        val file = File(directory, "shared-$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // UTP can uninstall the app after tests. Preserve screenshots outside its data directory.
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "shared-$name.png")
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download/aster-ui-preview")
        }
        val resolver = rule.activity.contentResolver
        val uri = requireNotNull(resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        requireNotNull(resolver.openOutputStream(uri)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
