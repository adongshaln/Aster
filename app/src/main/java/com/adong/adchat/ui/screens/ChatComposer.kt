package com.adong.adchat.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adong.adchat.data.ASK_USER_CUSTOM_OPTION
import com.adong.adchat.data.AskUserPrompt
import com.adong.adchat.data.ChatImageAttachment
import com.adong.adchat.data.ReasoningPolicy
import com.adong.adchat.data.usesAnthropicMessages
import com.adong.adchat.data.usesResponses
import com.adong.adchat.ui.ContextUsage
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.clawd.ClawdPileBandHeight
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Isolates per-keystroke draft & context-usage state reads from ChatScreen's root scope so typing
 * never recomposes the message list, header, or empty state.
 */
@Composable
internal fun ChatBottomOverlay(
    vm: MainViewModel,
    composerFocusRequester: FocusRequester,
    onComposerHeightPx: (Int) -> Unit,
    onAutoFollow: () -> Unit,
    onShowSwitcher: () -> Unit,
    onShowIllustrationService: () -> Unit,
    onShowContextDialog: () -> Unit,
    onPickImages: () -> Unit,
    onPickDocument: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onSurfaceBounds: (Rect) -> Unit,
    modifier: Modifier = Modifier
) {
    val contextModel = vm.chatProfile.chatModel
    val contextLimits = vm.chatProfile.modelContexts[contextModel.trim()]
    val completedContextHistory by remember(vm) {
        derivedStateOf { vm.messages.filterNot { it.isStreaming } }
    }
    var contextUsage by remember(vm.activeConversationId, contextModel, contextLimits) {
        mutableStateOf(
            ContextUsage(
                model = contextModel, limits = contextLimits, systemTokens = 0, historyTokens = 0,
                attachmentTokens = 0, overheadTokens = 0, omittedTurns = 0,
                lastRequestInputTokens = 0, lastRequestOutputTokens = 0, lastRequestReasoningTokens = 0
            )
        )
    }
    LaunchedEffect(
        vm.activeConversationId,
        completedContextHistory,
        vm.chatProfile.id,
        contextModel,
        vm.appConfig.systemPrompt,
        contextLimits
    ) {
        snapshotFlow { vm.chatInput to vm.chatAttachments.toList() }
            .collectLatest { (draft, attachments) ->
                delay(120)
                val input = vm.captureContextUsageInput(draft, attachments)
                contextUsage = withContext(Dispatchers.Default) {
                    vm.computeContextUsage(input)
                }
            }
    }

    Box(
        modifier
            .onSizeChanged { onComposerHeightPx(it.height) }
            .navigationBarsPadding()
    ) {
        val motionEnabled = LocalAsterMotionEnabled.current
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            AnimatedVisibility(
                visible = vm.pendingQuestion != null,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
            ) {
                vm.pendingQuestion?.let { prompt ->
                    // Leave room below AskUserCard so Clawd stays perched on the composer without colliding.
                    Box(Modifier.padding(bottom = ClawdPileBandHeight)) {
                        AskUserCard(
                            prompt = prompt,
                            draft = vm.questionDraft,
                            onDraft = vm::updateQuestionDraft,
                            onChoose = vm::chooseQuestionOption,
                            onSubmitDraft = vm::submitQuestionDraft
                        )
                    }
                }
            }
            ChatComposer(
                skillScope = "adchat-${vm.activeConversationId ?: "new"}",
                focusRequester = composerFocusRequester,
                value = vm.chatInput,
                suggestion = vm.inputSuggestion,
                onSuggestionClick = { onAutoFollow(); vm.sendInputSuggestion() },
                attachments = vm.chatAttachments,
                profileName = vm.chatProfile.name,
                model = vm.chatProfile.chatModel,
                loading = vm.isChatLoading,
                attachmentLoading = vm.isChatAttachmentLoading,
                reasoningEffort = vm.chatProfile.reasoningEffort,
                apiMode = when {
                    vm.chatProfile.usesAnthropicMessages() -> "anthropic"
                    vm.chatProfile.usesResponses() -> "responses"
                    else -> "chat"
                },
                customSystemPrompt = vm.appConfig.systemPrompt,
                historyHasAttachments = vm.messages.any { it.attachments.isNotEmpty() },
                webSearchEnabled = vm.chatProfile.webSearchEnabled,
                fileCreationEnabled = vm.chatProfile.fileCreationEnabled,
                promptInjectionEnabled = vm.promptInjectionEnabled,
                promptInjectionPreset = vm.promptInjectionPreset,
                illustrationsEnabled = vm.chatIllustrationsEnabled,
                illustrationChannel = vm.chatIllustrationProfile?.name ?: "未配置服务",
                enterToSend = vm.appConfig.enterToSend,
                onIllustrationsToggle = vm::setChatIllustrationsEnabled,
                onConfigureIllustrationService = onShowIllustrationService,
                onModelClick = onShowSwitcher,
                onReasoningEffortChange = vm::setChatReasoningEffort,
                onWebSearchToggle = vm::setChatWebSearchEnabled,
                onFileCreationToggle = vm::setChatFileCreationEnabled,
                onPromptInjectionToggle = vm::setChatPromptInjectionEnabled,
                onToggleInjectionEntry = vm::togglePromptInjectionEntry,
                onUpdateInjectionEntry = vm::updatePromptInjectionEntry,
                onAddInjectionEntry = vm::addPromptInjectionEntry,
                onMoveInjectionEntry = vm::movePromptInjectionEntry,
                onDeleteInjectionEntry = vm::deletePromptInjectionEntry,
                onInjectionOptionsChange = vm::setPromptInjectionOptions,
                onApplyInjectionProfile = vm::applyPromptInjectionProfile,
                onExportInjectionJson = vm::exportPromptInjectionJson,
                onImportInjectionJson = vm::importPromptInjectionJson,
                onRefreshInjectionAnchors = vm::refreshPromptInjectionAnchors,
                onResetInjectionPreset = vm::resetPromptInjectionPreset,
                contextUsage = contextUsage,
                onSelectContextWindow = { window ->
                    vm.setModelContextWindow(vm.chatProfile.id, contextModel, window)
                },
                onCustomizeContext = onShowContextDialog,
                onResetContext = {
                    vm.setModelContextLimits(vm.chatProfile.id, contextModel, null)
                },
                onValueChange = vm::updateChatInput,
                onPickImages = onPickImages,
                onPickDocument = onPickDocument,
                onRemoveImage = vm::removeChatImage,
                onSend = { onAutoFollow(); vm.sendMessage() },
                onStop = vm::stopGeneration,
                onFocusChange = onFocusChange,
                onSurfaceBounds = onSurfaceBounds,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AskUserCard(
    prompt: AskUserPrompt,
    draft: String,
    onDraft: (String) -> Unit,
    onChoose: (String) -> Unit,
    onSubmitDraft: () -> Unit
) {
    var writing by remember(prompt.question, prompt.options) { mutableStateOf(false) }
    Surface(
        color = Surface,
        contentColor = Ink,
        shape = AsterShape.card,
        border = BorderStroke(1.dp, Hairline),
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 8.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(prompt.question, style = MaterialTheme.typography.titleSmall)
            prompt.options.forEach { option ->
                val custom = option == ASK_USER_CUSTOM_OPTION
                if (custom && writing) {
                    AsterTextField(
                        value = draft,
                        onValueChange = onDraft,
                        placeholder = option,
                        showClearButton = true,
                        containerColor = Canvas,
                        shape = AsterShape.content,
                        modifier = Modifier.fillMaxWidth()
                    )
                    AsterPillButton(
                        text = "发送",
                        primary = true,
                        compact = true,
                        enabled = draft.isNotBlank(),
                        onClick = onSubmitDraft,
                        modifier = Modifier.align(Alignment.End)
                    )
                } else {
                    AsterPillButton(
                        text = option,
                        onClick = { if (custom) writing = true else onChoose(option) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatComposer(
    skillScope: String,
    focusRequester: FocusRequester,
    value: String,
    suggestion: String?,
    onSuggestionClick: () -> Unit,
    attachments: List<ChatImageAttachment>,
    profileName: String,
    model: String,
    loading: Boolean,
    attachmentLoading: Boolean,
    reasoningEffort: String,
    apiMode: String,
    customSystemPrompt: String = "",
    historyHasAttachments: Boolean = false,
    webSearchEnabled: Boolean,
    fileCreationEnabled: Boolean,
    promptInjectionEnabled: Boolean,
    promptInjectionPreset: com.adong.adchat.data.PromptInjectionPreset,
    illustrationsEnabled: Boolean,
    illustrationChannel: String,
    enterToSend: Boolean = false,
    onIllustrationsToggle: (Boolean) -> Unit,
    onConfigureIllustrationService: () -> Unit,
    onModelClick: () -> Unit,
    onReasoningEffortChange: (String) -> Unit,
    onWebSearchToggle: (Boolean) -> Unit,
    onFileCreationToggle: (Boolean) -> Unit,
    onPromptInjectionToggle: (Boolean) -> Unit,
    onToggleInjectionEntry: (String) -> Unit,
    onUpdateInjectionEntry: (id: String, name: String, role: String, position: String, content: String, depth: Int) -> Unit,
    onAddInjectionEntry: (name: String, role: String, position: String, content: String, depth: Int) -> Unit,
    onMoveInjectionEntry: (id: String, delta: Int) -> Unit,
    onDeleteInjectionEntry: (String) -> Unit,
    onInjectionOptionsChange: (pureMode: Boolean, zeroWidth: Boolean, preserveSystemPrompt: Boolean, recentHistoryWindow: Int) -> Unit,
    onApplyInjectionProfile: (com.adong.adchat.data.InjectionModeProfile) -> Unit,
    onExportInjectionJson: () -> String,
    onImportInjectionJson: (String) -> Boolean,
    onRefreshInjectionAnchors: () -> Unit,
    onResetInjectionPreset: () -> Unit,
    onValueChange: (String) -> Unit,
    onPickImages: () -> Unit,
    onPickDocument: () -> Unit,
    onRemoveImage: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onSurfaceBounds: (androidx.compose.ui.geometry.Rect) -> Unit,
    contextUsage: ContextUsage,
    onSelectContextWindow: (Int) -> Unit,
    onCustomizeContext: () -> Unit,
    onResetContext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var showToolsSheet by remember { mutableStateOf(false) }
    var showInjectionSheet by remember { mutableStateOf(false) }
    var showContextSheet by remember { mutableStateOf(false) }
    var showReasoning by remember(model) { mutableStateOf(false) }
    var composerExpanded by remember { mutableStateOf(false) }
    var openReasoningAfterFocus by remember { mutableStateOf(false) }
    LaunchedEffect(value, loading) { showReasoning = false }
    LaunchedEffect(composerExpanded, openReasoningAfterFocus) {
        if (composerExpanded && openReasoningAfterFocus) {
            showReasoning = true
            openReasoningAfterFocus = false
        }
    }
    val effortChoices = remember(model) { ReasoningPolicy.choices(model) }
    ConversationComposer(
        value = value, attachments = attachments, loading = loading, attachmentLoading = attachmentLoading,
        onValueChange = onValueChange, onOptionsClick = { showToolsSheet = true }, onRemoveImage = onRemoveImage,
        onSend = onSend, onStop = onStop, onFocusChange = onFocusChange,
        suggestion = suggestion, onSuggestionClick = onSuggestionClick,
        focusRequester = focusRequester, modifier = modifier,
        enterToSend = enterToSend, onSurfaceBounds = onSurfaceBounds,
        onExpandedChange = { expanded ->
            composerExpanded = expanded
            if (!expanded) showReasoning = false
        },
        contextAction = {
            ComposerContextRing(
                percent = contextUsage.percent,
                configured = contextUsage.configured,
                overflow = contextUsage.overflow,
                onClick = {
                    focus.clearFocus()
                    showContextSheet = true
                }
            )
        },
        reasoningAction = if (effortChoices.isEmpty()) null else {
            {
                ComposerReasoningControl(
                    model = model,
                    effort = reasoningEffort,
                    expanded = showReasoning,
                    onExpandedChange = { showReasoning = it },
                    onModelClick = onModelClick,
                    onEffortChange = onReasoningEffortChange,
                    enabled = !loading,
                )
            }
        },
    )
    if (showToolsSheet) {
        ChatToolsSheet(
            skillScope = skillScope,
            profileName = profileName,
            model = model,
            apiMode = apiMode,
            webSearchEnabled = webSearchEnabled,
            fileCreationEnabled = fileCreationEnabled,
            promptInjectionEnabled = promptInjectionEnabled,
            promptInjectionCount = promptInjectionPreset.enabledCount,
            promptInjectionStrategy = promptInjectionPreset.matchingProfile()?.title
                ?: if (promptInjectionPreset.pureMode) "自定义隧道" else "自定义直连",
            illustrationsEnabled = illustrationsEnabled,
            illustrationChannel = illustrationChannel,
            onIllustrationsToggle = onIllustrationsToggle,
            onConfigureIllustrationService = { showToolsSheet = false; onConfigureIllustrationService() },
            canPickImages = !loading && !attachmentLoading && attachments.size < 4,
            canPickDocuments = !loading && !attachmentLoading,
            onPickImages = { showToolsSheet = false; onPickImages() },
            onPickDocument = { showToolsSheet = false; onPickDocument() },
            onModelClick = { showToolsSheet = false; onModelClick() },
            onReasoningClick = {
                showToolsSheet = false
                openReasoningAfterFocus = true
                scope.launch { withFrameNanos { }; focusRequester.requestFocus() }
            },
            onWebSearchToggle = onWebSearchToggle,
            onFileCreationToggle = onFileCreationToggle,
            onPromptInjectionToggle = onPromptInjectionToggle,
            onOpenPromptInjection = {
                showToolsSheet = false
                showInjectionSheet = true
            },
            reasoningSupported = effortChoices.isNotEmpty(),
            onDismiss = { showToolsSheet = false }
        )
    }
    if (showInjectionSheet) {
        com.adong.adchat.ui.components.PromptInjectionSheet(
            enabled = promptInjectionEnabled,
            preset = promptInjectionPreset,
            apiMode = apiMode,
            customSystemPrompt = customSystemPrompt,
            hasAttachments = historyHasAttachments || attachments.isNotEmpty(),
            configuredMaxOutputTokens = contextUsage.limits?.outputTokens,
            onEnabledChange = onPromptInjectionToggle,
            onToggleEntry = onToggleInjectionEntry,
            onUpdateEntry = onUpdateInjectionEntry,
            onAddEntry = onAddInjectionEntry,
            onMoveEntry = onMoveInjectionEntry,
            onDeleteEntry = onDeleteInjectionEntry,
            onOptionsChange = onInjectionOptionsChange,
            onApplyProfile = onApplyInjectionProfile,
            onExportJson = onExportInjectionJson,
            onImportJson = onImportInjectionJson,
            onRefreshAnchors = onRefreshInjectionAnchors,
            onResetPreset = onResetInjectionPreset,
            onDismiss = { showInjectionSheet = false }
        )
    }
    if (showContextSheet) {
        ComposerContextSheet(
            model = contextUsage.model,
            limits = contextUsage.limits,
            totalTokens = contextUsage.totalTokens,
            systemTokens = contextUsage.systemTokens,
            historyTokens = contextUsage.historyTokens,
            attachmentTokens = contextUsage.attachmentTokens,
            overheadTokens = contextUsage.overheadTokens,
            omittedTurns = contextUsage.omittedTurns,
            lastRequestInputTokens = contextUsage.lastRequestInputTokens,
            lastRequestOutputTokens = contextUsage.lastRequestOutputTokens,
            lastRequestReasoningTokens = contextUsage.lastRequestReasoningTokens,
            onSelectWindow = { window ->
                // 立刻收起面板：用户回到输入框就能看到进度圈变化，同时提示条也能露出来。
                focus.clearFocus()
                showContextSheet = false
                onSelectContextWindow(window)
            },
            onCustomize = { showContextSheet = false; onCustomizeContext() },
            onReset = {
                focus.clearFocus()
                showContextSheet = false
                onResetContext()
            },
            onDismiss = { showContextSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatToolsSheet(
    skillScope: String,
    profileName: String,
    model: String,
    apiMode: String,
    webSearchEnabled: Boolean,
    fileCreationEnabled: Boolean,
    promptInjectionEnabled: Boolean,
    promptInjectionCount: Int,
    promptInjectionStrategy: String = "标准均衡",
    illustrationsEnabled: Boolean,
    illustrationChannel: String,
    onIllustrationsToggle: (Boolean) -> Unit,
    onConfigureIllustrationService: () -> Unit,
    canPickImages: Boolean,
    canPickDocuments: Boolean,
    onPickImages: () -> Unit,
    onPickDocument: () -> Unit,
    onModelClick: () -> Unit,
    onReasoningClick: () -> Unit,
    onWebSearchToggle: (Boolean) -> Unit,
    onFileCreationToggle: (Boolean) -> Unit,
    onPromptInjectionToggle: (Boolean) -> Unit,
    onOpenPromptInjection: () -> Unit,
    onDismiss: () -> Unit,
    reasoningSupported: Boolean = true
) {
    AsterOptionsSheet(
        title = "输入选项",
        subtitle = "$profileName · ${model.ifBlank { "未选择模型" }}",
        onDismiss = onDismiss
    ) {
        com.adong.adchat.ui.components.AsterSectionLabel("添加内容")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ConversationSheetAction(Icons.Rounded.AddPhotoAlternate, "图片", canPickImages, onPickImages, Modifier.weight(1f), "最多 4 张")
            ConversationSheetAction(Icons.Rounded.AttachFile, "文件", canPickDocuments, onPickDocument, Modifier.weight(1f), "文本与文档")
        }
        com.adong.adchat.ui.components.AsterSectionLabel("本轮调整")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ConversationSheetAction(Icons.Rounded.Hub, "模型", true, onModelClick,
                Modifier.weight(1f), model.ifBlank { "选择模型" })
            ConversationSheetAction(Icons.Rounded.Psychology, "思考强度", reasoningSupported, onReasoningClick,
                Modifier.weight(1f), if (reasoningSupported) "调整思考深度" else "当前模型不支持")
        }
        SkillPickerEntry(skillScope, enabled = canPickDocuments)
        com.adong.adchat.ui.components.AsterSectionLabel("会话能力")
        ComposerToolToggle(
            Icons.Rounded.Image, "剧情插图 · 实验", "仅此会话 · 每轮额外提炼一次并绘图一张\n$illustrationChannel · nai-diffusion-5-full",
            illustrationsEnabled, onIllustrationsToggle
        )
        AsterPillButton(
            text = "配置剧情插图服务",
            icon = Icons.Rounded.Dns,
            compact = true,
            onClick = onConfigureIllustrationService,
            modifier = Modifier.fillMaxWidth()
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(color = Surface, shape = AsterShape.card, modifier = Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .clickable(onClick = rememberAsterClick(onOpenPromptInjection))
                        .heightIn(min = 68.dp)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(AsterShape.icon)
                            .background(if (promptInjectionEnabled) AccentSoft else SurfaceInset),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            null,
                            Modifier.size(19.dp),
                            tint = if (promptInjectionEnabled) AccentInk else MutedInk
                        )
                    }
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (promptInjectionEnabled) "提示词注入 · $promptInjectionStrategy（$promptInjectionCount 项）" else "提示词按需注入",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Ink,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "点击配置策略、穿插深度、组装预览与自动容错",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedInk,
                            lineHeight = 16.sp
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    AsterSwitch(checked = promptInjectionEnabled, onCheckedChange = onPromptInjectionToggle)
                }
            }
            ComposerToolToggle(Icons.Rounded.TravelExplore, "联网搜索", "回答时参考网页信息",
                webSearchEnabled, onWebSearchToggle)
            ComposerToolToggle(Icons.Rounded.NoteAdd, "创建文件", "将内容整理为可下载的文档",
                fileCreationEnabled, onFileCreationToggle)
            if (apiMode != "responses") Text("当前 Chat 服务的联网搜索不能与创建文件或技能同时使用。",
                style = MaterialTheme.typography.labelSmall, color = MutedInk)
        }
    }
}
