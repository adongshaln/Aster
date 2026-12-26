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
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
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
import com.adong.adchat.data.ChatWorldBookActivation
import com.adong.adchat.data.ChatWorldBookEngine
import com.adong.adchat.data.ChatWorldBookPlacement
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
    onLibrary: () -> Unit,
    onPrompts: () -> Unit,
    onConfigure: (() -> Unit)?,
    onShowIllustrationService: () -> Unit,
    onShowContextDialog: () -> Unit,
    onPickImages: () -> Unit,
    onPickDocument: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onSurfaceBounds: (Rect) -> Unit,
    modifier: Modifier = Modifier
) {
    val contextModel = vm.turnProfile.chatModel
    val contextLimits = vm.turnProfile.modelContexts[contextModel.trim()]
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
        vm.turn, vm.activeProject,
        completedContextHistory,
        vm.turnProfile.id,
        contextModel,
        vm.appConfig.systemPrompt,
        contextLimits,
        vm.lorebookRevision,
        vm.promptInjectionEnabled,
        vm.promptInjectionPreset,
        vm.narrativeStylePackEnabled,
        vm.narrativeStylePackVariant,
        vm.narrativeStylePack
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

    var showWorldBookSheet by remember { mutableStateOf(false) }
    val activeWorldIds = vm.activeChatLorebookIds
    val worldBookSummary = remember(vm.lorebooks, activeWorldIds, vm.lorebookRevision) {
        val byId = vm.lorebooks.associateBy { it.id }
        val mounted = activeWorldIds.mapNotNull { byId[it] }
        if (mounted.isEmpty()) {
            "导入与挂载酒馆世界书"
        } else {
            var enabledEntries = 0
            var estTokens = 0
            mounted.forEach { book ->
                val stats = ChatWorldBookEngine.statsOf(book)
                enabledEntries += stats.enabledEntries
                estTokens += stats.estimatedEnabledTokens
            }
            "已挂 ${mounted.size} 本 · $enabledEntries 条启用（~${formatCompactCount(estTokens)} tok）"
        }
    }
    val worldPreview by produceState(
        initialValue = ChatWorldBookActivation(),
        vm.activeConversationId,
        vm.turn, vm.activeProject,
        completedContextHistory,
        vm.lorebookRevision,
        vm.chatWorldBookPlacement,
        contextLimits,
        vm.appConfig.userName
    ) {
        val books = vm.activeChatWorldBooks()
        if (books.isEmpty()) {
            value = ChatWorldBookActivation()
        } else {
            val userName = vm.appConfig.userName
            val placement = vm.chatWorldBookPlacement
            val inputBudget = contextLimits?.inputTokens
            value = withContext(Dispatchers.Default) {
                ChatWorldBookEngine.activate(
                    books = books,
                    history = completedContextHistory,
                    userName = userName,
                    placement = placement,
                    inputBudgetTokens = inputBudget
                )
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
                    Box(Modifier.padding(bottom = if (com.adong.adchat.ui.clawd.rememberClawdMode().showComposer) ClawdPileBandHeight else 0.dp)) {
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
                vm = vm, onLibrary = onLibrary, onPrompts = onPrompts, onConfigure = onConfigure,
                skillScope = "adchat-${vm.activeConversationId ?: "new"}",
                focusRequester = composerFocusRequester,
                value = vm.chatInput,
                suggestion = vm.inputSuggestion,
                onSuggestionClick = { onAutoFollow(); vm.sendInputSuggestion() },
                attachments = vm.chatAttachments,
                profileName = vm.turnProfile.name,
                model = vm.turnProfile.chatModel,
                loading = vm.isViewingGeneration,
                attachmentLoading = vm.isChatAttachmentLoading,
                reasoningEffort = vm.turnProfile.reasoningEffort,
                apiMode = when {
                    vm.turnProfile.usesAnthropicMessages() -> "anthropic"
                    vm.turnProfile.usesResponses() -> "responses"
                    else -> "chat"
                },
                customSystemPrompt = vm.appConfig.systemPrompt,
                historyHasAttachments = vm.messages.any { it.attachments.isNotEmpty() },
                webSearchEnabled = vm.turnProfile.webSearchEnabled,
                fileCreationEnabled = vm.turnProfile.fileCreationEnabled,
                promptInjectionEnabled = vm.promptInjectionEnabled,
                promptInjectionPreset = vm.promptInjectionPreset,
                narrativeStylePackEnabled = vm.narrativeStylePackEnabled,
                narrativeStylePackVariant = vm.narrativeStylePackVariant,
                narrativeStylePack = vm.narrativeStylePack,
                onNarrativeStylePackEnabledChange = vm::updateNarrativeStylePackEnabled,
                onNarrativeStylePackVariantChange = vm::updateNarrativeStylePackVariant,
                worldBookSummary = worldBookSummary,
                worldBookActive = activeWorldIds.isNotEmpty(),
                worldPreview = worldPreview,
                worldPlacement = vm.chatWorldBookPlacement,
                onOpenWorldBook = { showWorldBookSheet = true },
                illustrationsEnabled = vm.chatIllustrationsEnabled,
                illustrationChannel = vm.chatIllustrationProfile?.name ?: "未配置服务",
                enterToSend = vm.appConfig.enterToSend,
                onIllustrationsToggle = vm::setChatIllustrationsEnabled,
                onConfigureIllustrationService = onShowIllustrationService,
                onModelClick = onShowSwitcher,
                onReasoningEffortChange = { effort -> vm.updateTurn { it.copy(effort = effort) } },
                onWebSearchToggle = vm::toggleTurnSearch,
                onFileCreationToggle = vm::toggleTurnFiles,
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
                    vm.setModelContextWindow(vm.turnProfile.id, contextModel, window)
                },
                onCustomizeContext = onShowContextDialog,
                onResetContext = {
                    vm.setModelContextLimits(vm.turnProfile.id, contextModel, null)
                },
                onValueChange = vm::updateChatInput,
                onPickImages = onPickImages,
                onPickDocument = onPickDocument,
                onRemoveImage = vm::removeChatImage,
                onSend = {
                    when {
                        vm.isChatLoading -> vm.returnToGeneratingConversation()
                        onConfigure != null -> onConfigure()
                        else -> { onAutoFollow(); vm.sendMessage() }
                    }
                },
                onStop = vm::stopGeneration,
                onFocusChange = onFocusChange,
                onSurfaceBounds = onSurfaceBounds,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
    if (showWorldBookSheet) {
        WorldBookLibrarySheet(
            title = "对话世界书",
            subtitle = "与剧情共享书库 · 可按本对话或对话全局挂载，点开可搜索挑选蓝灯词条",
            books = vm.lorebooks,
            boundIds = vm.activeConversationLorebookIds.toSet(),
            globalIds = vm.chatGlobalLorebookIds,
            boundLabel = "绑定本对话",
            boundActiveLabel = "已绑定本对话",
            globalLabel = "对话全局",
            globalActiveLabel = "对话全局中",
            placement = vm.chatWorldBookPlacement,
            onPlacementChange = vm::updateChatWorldBookPlacement,
            onImport = { bytes, fileName -> vm.importLorebook(bytes, fileName, bindToChat = true) },
            onToggleBound = vm::setConversationLorebook,
            onToggleGlobal = vm::setChatGlobalLorebook,
            onToggleEntry = vm::setLorebookEntryEnabled,
            onSetAllEntries = vm::setLorebookAllEntriesEnabled,
            onRename = vm::renameLorebook,
            onDelete = vm::deleteLorebook,
            onNotice = vm::showNotice,
            onDismiss = { showWorldBookSheet = false }
        )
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
        color = asterGlassSurfaceColor(),
        contentColor = Ink,
        shape = AsterShape.card,
        border = BorderStroke(1.dp, Hairline),
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 8.dp)
            .asterGlass(AsterShape.card, backdrop = false)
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
    vm: MainViewModel,
    onLibrary: () -> Unit,
    onPrompts: () -> Unit,
    onConfigure: (() -> Unit)?,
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
    modifier: Modifier = Modifier,
    customSystemPrompt: String = "",
    historyHasAttachments: Boolean = false,
    webSearchEnabled: Boolean,
    fileCreationEnabled: Boolean,
    promptInjectionEnabled: Boolean,
    promptInjectionPreset: com.adong.adchat.data.PromptInjectionPreset,
    narrativeStylePackEnabled: Boolean,
    narrativeStylePackVariant: com.adong.adchat.data.NarrativeStyleVariant,
    narrativeStylePack: com.adong.adchat.data.NarrativeStylePack?,
    onNarrativeStylePackEnabledChange: (Boolean) -> Unit,
    onNarrativeStylePackVariantChange: (com.adong.adchat.data.NarrativeStyleVariant) -> Unit,
    worldBookSummary: String,
    worldBookActive: Boolean,
    worldPreview: ChatWorldBookActivation,
    worldPlacement: ChatWorldBookPlacement,
    onOpenWorldBook: () -> Unit,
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
    onResetContext: () -> Unit
) {
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var showToolsSheet by remember { mutableStateOf(false) }
    var showTurn by remember(vm.activeConversationId, vm.isTemporaryChat) { mutableStateOf(false) }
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
    // A real submit appends the user's message synchronously. Tapping setup, returning
    // to an ongoing reply or failing validation must not suggest the draft was sent.
    val motion = LocalAsterMotionEnabled.current
    val trail = remember(motion) { if (motion) ChatSendTrail() else null }
    fun submit(action: () -> Unit) {
        val before = vm.messages.size
        val busy = vm.isChatLoading
        action()
        if (!busy && trail != null && vm.messages.getOrNull(before)?.role == "user") {
            trail.release(scope)
        }
    }
    ConversationComposer(
        value = value, attachments = attachments, loading = loading, attachmentLoading = attachmentLoading,
        configureRequired = onConfigure != null || vm.isChatLoading && !loading,
        returnToGeneration = vm.isChatLoading && !loading,
        hasDocuments = vm.turn.selected.isNotEmpty(),
        aboveInput = {
            TurnSummary(vm, contextUsage, { showTurn = true })
        },
        onValueChange = onValueChange, onOptionsClick = { showToolsSheet = true }, onRemoveImage = onRemoveImage,
        onSend = { submit(onSend) }, onStop = onStop, onFocusChange = onFocusChange,
        suggestion = suggestion, onSuggestionClick = { submit(onSuggestionClick) },
        focusRequester = focusRequester, modifier = modifier.chatSendTrail(trail),
        enterToSend = enterToSend, onSurfaceBounds = { bounds ->
            trail?.shellWidth = bounds.width
            onSurfaceBounds(bounds)
        },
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
        reasoningAction = if (vm.isTemporaryChat || effortChoices.isEmpty()) null else {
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
    if (showTurn && !vm.isTemporaryChat) {
        TurnSheet(vm, contextUsage, onLibrary = { showTurn = false; onLibrary() }, onDismiss = { showTurn = false })
    }
    if (showToolsSheet && vm.isTemporaryChat) {
        AsterOptionsSheet("临时对话", "关闭后本机不保留本段历史和草稿。模型服务商仍会接收消息。", { showToolsSheet = false }) {
            ConversationSheetAction(Icons.Rounded.AddPhotoAlternate, "图片", !loading && !attachmentLoading && attachments.size < 4,
                { showToolsSheet = false; onPickImages() }, Modifier.fillMaxWidth(), "仅在本次对话中使用")
            AsterPillButton("结束临时对话", { showToolsSheet = false; vm.endTemporaryChat() }, enabled = !loading)
        }
    } else if (showToolsSheet) {
        ChatToolsSheet(
            onTurn = { showToolsSheet = false; showTurn = true },
            onPrompts = { showToolsSheet = false; onPrompts() },
            onLibrary = { showToolsSheet = false; onLibrary() },
            exclusiveSearch = vm.exclusiveSearch,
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
            narrativeStylePackEnabled = narrativeStylePackEnabled,
            worldBookSummary = worldBookSummary,
            worldBookActive = worldBookActive,
            onOpenWorldBook = {
                showToolsSheet = false
                onOpenWorldBook()
            },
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
            worldEntryCount = worldPreview.activatedNames.size,
            worldChars = worldPreview.totalChars,
            worldEstimatedTokens = worldPreview.estimatedTokens,
            worldPlacement = worldPlacement,
            narrativeStylePackEnabled = narrativeStylePackEnabled,
            narrativeStylePackVariant = narrativeStylePackVariant,
            narrativeStylePack = narrativeStylePack,
            onNarrativeStylePackEnabledChange = onNarrativeStylePackEnabledChange,
            onNarrativeStylePackVariantChange = onNarrativeStylePackVariantChange,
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
    onTurn: () -> Unit,
    onLibrary: () -> Unit,
    onPrompts: () -> Unit,
    exclusiveSearch: Boolean,
    skillScope: String,
    profileName: String,
    model: String,
    apiMode: String,
    webSearchEnabled: Boolean,
    fileCreationEnabled: Boolean,
    promptInjectionEnabled: Boolean,
    promptInjectionCount: Int,
    promptInjectionStrategy: String = "标准均衡",
    narrativeStylePackEnabled: Boolean = false,
    worldBookSummary: String = "导入与挂载酒馆世界书",
    worldBookActive: Boolean = false,
    onOpenWorldBook: () -> Unit = {},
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
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 302.dp && androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.18f
            val tools = listOf(
                QuickTool(Icons.Rounded.AddPhotoAlternate, "图片", canPickImages, onPickImages),
                QuickTool(Icons.Rounded.AttachFile, "文件", canPickDocuments, onPickDocument),
                QuickTool(Icons.Rounded.Layers, "本轮资料", true, onTurn),
                QuickTool(Icons.Rounded.CollectionsBookmark, "作品库", true, onLibrary)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                tools.chunked(if (wide) 4 else 2).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { option ->
                            Column(Modifier.weight(1f).clip(AsterShape.content)
                                .clickable(enabled = option.enabled, onClick = rememberAsterClick(rememberSheetAction(option.action), option.enabled))
                                .padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Box(Modifier.size(46.dp).background(if (option.enabled) AccentSoft else SurfaceInset,
                                    androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                                    Icon(option.icon, null, Modifier.size(21.dp), tint = if (option.enabled) AccentInk else MutedInk)
                                }
                                Text(option.title, color = if (option.enabled) Ink else MutedInk, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
        ConversationSheetAction(Icons.Rounded.Bookmarks, "提示词", true, rememberSheetAction(onPrompts),
            Modifier.fillMaxWidth(), "常用模板 · 自定义填空")
        com.adong.adchat.ui.components.AsterSectionLabel("本轮调整")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ConversationSheetAction(Icons.Rounded.Hub, "模型", true, rememberSheetAction(onModelClick),
                Modifier.weight(1f), model.ifBlank { "选择模型" })
            ConversationSheetAction(Icons.Rounded.Psychology, "思考强度", reasoningSupported, rememberSheetAction(onReasoningClick),
                Modifier.weight(1f), if (reasoningSupported) "调整思考深度" else "当前模型不支持")
        }
        ComposerToolToggle(Icons.Rounded.TravelExplore, "联网搜索", "仅本次 · 回答时参考网页", webSearchEnabled, onWebSearchToggle)
        ComposerToolToggle(Icons.AutoMirrored.Rounded.NoteAdd, "创建文件", "仅本次 · 生成可下载的文档", fileCreationEnabled, onFileCreationToggle)
        if (exclusiveSearch) Text("当前模型使用原生搜索，不能与文件和技能同时开启。",
            style = MaterialTheme.typography.labelSmall, color = MutedInk)
        var advanced by remember { mutableStateOf(false) }
        AsterPillButton(if (advanced) "收起高级工具" else "高级工具 · 技能、世界书、插图与文风",
            { advanced = !advanced }, Modifier.fillMaxWidth(), icon = if (advanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore)
        AsterReveal(advanced, label = "composer-advanced") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        SkillPickerEntry(skillScope, enabled = canPickDocuments)
                    }
                    ConversationSheetAction(
                        icon = Icons.Rounded.Public,
                        label = if (worldBookActive) "世界书 · 已挂载" else "世界书",
                        enabled = true,
                        onClick = onOpenWorldBook,
                        modifier = Modifier.weight(1f),
                        detail = worldBookSummary
                    )
                }
                com.adong.adchat.ui.components.AsterSectionLabel("会话插图")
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
                com.adong.adchat.ui.components.AsterSectionLabel("全局提示词与文风")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(color = Surface, shape = AsterShape.card, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            Modifier
                                .clickable(onClick = rememberAsterClick(onOpenPromptInjection))
                                .heightIn(min = 68.dp)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val anyInjectionActive = promptInjectionEnabled || narrativeStylePackEnabled
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .clip(AsterShape.icon)
                                    .background(if (anyInjectionActive) AccentSoft else SurfaceInset),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    null,
                                    Modifier.size(19.dp),
                                    tint = if (anyInjectionActive) AccentInk else MutedInk
                                )
                            }
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    when {
                                        promptInjectionEnabled && narrativeStylePackEnabled ->
                                            "提示词注入 · $promptInjectionStrategy（$promptInjectionCount 项 + 文风包）"
                                        promptInjectionEnabled ->
                                            "提示词注入 · $promptInjectionStrategy（$promptInjectionCount 项）"
                                        narrativeStylePackEnabled ->
                                            "提示词按需注入 · 核心文风包已独立开启"
                                        else ->
                                            "提示词按需注入"
                                    },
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
                }
            }
        }
    }
}

private data class QuickTool(
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val title: String,
    val enabled: Boolean,
    val action: () -> Unit
)
