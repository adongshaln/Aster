package com.adong.adchat.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.ChatFileAttachment
import com.adong.adchat.data.ChatMessage
import com.adong.adchat.data.TOOL_STATUS_RUNNING
import com.adong.adchat.ui.ForegroundEffect
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.chat.findInChatMatches
import com.adong.adchat.ui.chat.questionNavigationTargets
import com.adong.adchat.ui.chat.stepInChatMatchIndex
import com.adong.adchat.ui.clawd.ClawdGreetingChoreography
import com.adong.adchat.ui.clawd.ClawdGreetingMascotStage
import com.adong.adchat.ui.clawd.ClawdHost
import com.adong.adchat.ui.clawd.rememberClawdMode
import com.adong.adchat.ui.clawd.ClawdPileBandHeight
import com.adong.adchat.ui.clawd.rememberClawdGreetingController
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.markdown.stripNameMarks
import com.adong.adchat.ui.modelWorkingCaption
import com.adong.adchat.ui.showModelWorkingFoot
import com.adong.adchat.ui.theme.*
import com.adong.adchat.ui.waitingOnUser
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** A dismissed sheet can leave its keyboard moving in the activity window. Wait for
 * the actual hand-off so the outgoing IME isn't mistaken for Back on the next editor. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FocusEditorAfterPanel(requester: FocusRequester, onReady: () -> Unit = {}) {
    val window = LocalWindowInfo.current
    val keyboard = LocalSoftwareKeyboardController.current
    val ime = WindowInsets.ime
    val target = WindowInsets.imeAnimationTarget
    val density = LocalDensity.current
    val complete by rememberUpdatedState(onReady)
    LaunchedEffect(requester) {
        snapshotFlow { window.isWindowFocused }.first { it }
        // Oreo can deliver window focus before the new window insets. Synchronize
        // with the host's actual display frame, not just the Compose animation clock.
        kotlinx.coroutines.android.awaitFrame()
        val legacyIme = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R
        if (ime.getBottom(density) > 0 && (legacyIme || target.getBottom(density) == 0)) {
            // The legacy inset animator can run the outgoing and incoming animations
            // together. End the old session first. Some hardware IMEs never report zero.
            if (legacyIme) keyboard?.hide()
            kotlinx.coroutines.withTimeoutOrNull(700L) {
                snapshotFlow { ime.getBottom(density) }.first { it == 0 }
            }
            snapshotFlow { window.isWindowFocused }.first { it }
        }
        if (requester.requestFocus()) {
            // The input connection is installed by the focused field on the next frame.
            withFrameNanos { }
            keyboard?.show()
        }
        complete()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    vm: MainViewModel, onOpenDrawer: () -> Unit, onOpenSettings: () -> Unit,
    onLibrary: () -> Unit = {}, onProjects: () -> Unit = {}, onSaveWork: (ChatMessage) -> Unit = {},
    onWrite: (() -> Unit)? = null, onCards: (() -> Unit)? = null,
    onGlobalFind: (() -> Unit)? = null,
    activityAction: @Composable () -> Unit = {}
) {
    if (!vm.conversationsLoaded) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(26.dp), color = AccentInk, strokeWidth = 2.dp)
        }
        return
    }
    val clawd = rememberClawdMode()
    val profile = vm.turnProfile
    val isUnconfigured = remember(profile) { profile.needsChatSetup() }
    var showTurnSwitcher by remember { mutableStateOf(false) }
    val composerFocusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val activeConversationId = vm.activeConversationId
    var promptsOpen by rememberSaveable(activeConversationId, vm.isTemporaryChat) { mutableStateOf(false) }
    var focusAfterPrompt by remember(activeConversationId, vm.isTemporaryChat) { mutableStateOf(false) }
    if (focusAfterPrompt && !promptsOpen) {
        FocusEditorAfterPanel(composerFocusRequester) { focusAfterPrompt = false }
    }
    if (promptsOpen && !vm.isTemporaryChat) {
        PromptDesk(activeConversationId, vm.chatInput, onDismiss = { promptsOpen = false }) { text, wrapped ->
            if (vm.activeConversationId == activeConversationId && !vm.isTemporaryChat) {
                vm.updateChatInput(com.adong.adchat.data.promptDraft(vm.chatInput, text, wrapped))
                focusAfterPrompt = true
            }
        }
    }
    val listState = key(activeConversationId) {
        val initialIndex = remember {
            androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
                val targetId = vm.pendingScrollToMessageId
                if (targetId != null) {
                    vm.messages.indexOfFirst { it.id == targetId }.takeIf { it >= 0 } ?: 0
                } else {
                    vm.messages.size
                }
            }
        }
        rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val motion = LocalAsterMotionEnabled.current
    val userDragging by listState.interactionSource.collectIsDraggedAsState()
    // 滚动信号：给 Clawd 的 peek（原版监听滚动）。仅在实际的拖拽/惯性滚动且位置真正变化时计数，
    // 排除首次组合、程序化定位与回弹无位移的干扰。
    val clawdScrollTickState = remember { mutableIntStateOf(0) }
    if (clawd.showComposer) LaunchedEffect(listState, activeConversationId) {
        var manualScroll = false
        var previousPosition = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        snapshotFlow {
            Triple(
                listState.isScrollInProgress,
                userDragging,
                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            )
        }.collect { (inProgress, dragging, position) ->
            if (dragging) manualScroll = true
            if (!inProgress && !dragging) manualScroll = false
            if (inProgress && manualScroll && position != previousPosition) {
                clawdScrollTickState.intValue++
            }
            previousPosition = position
        }
    }
    val streamScrollSignals = remember(listState) {
        MutableSharedFlow<Unit>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
    }
    var showSwitcher by remember { mutableStateOf(false) }
    var showIllustrationService by remember { mutableStateOf(false) }
    var showContextDialog by remember { mutableStateOf(false) }
    var editingMessageId by androidx.compose.runtime.saveable.rememberSaveable(activeConversationId, vm.isTemporaryChat) { mutableStateOf<Long?>(null) }
    var highlightedMessageId by remember(activeConversationId) { mutableStateOf<Long?>(null) }
    var searchOpen by remember(activeConversationId) { mutableStateOf(false) }
    var searchQuery by remember(activeConversationId) { mutableStateOf("") }
    var selectedSearchMessageId by remember(activeConversationId) { mutableStateOf<Long?>(null) }
    var searchNavigationStep by remember(activeConversationId) { mutableIntStateOf(0) }
    val focusManager = LocalFocusManager.current
    val contextModel = vm.turnProfile.chatModel
    var browsingHistory by key(activeConversationId) { androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) } }
    var autoFollow by remember(activeConversationId) { mutableStateOf(!browsingHistory && vm.pendingScrollToMessageId == null) }
    val imageFrames = remember { mutableMapOf<String, Pair<Int, Int>>() }
    var composerFocused by remember { mutableStateOf(false) }
    var composerHeightPx by remember { mutableIntStateOf(0) }
    val formAnchorState = remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val chatAnchorState = remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val dismissThresholdPx = with(density) { 36.dp.toPx() }
    val currentComposerFocused by rememberUpdatedState(composerFocused)
    val dismissImeOnScroll = remember(dismissThresholdPx, focusManager, keyboard) {
        object : NestedScrollConnection {
            private var downwardDragPx = 0f
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!currentComposerFocused || source != NestedScrollSource.UserInput) {
                    downwardDragPx = 0f
                    return Offset.Zero
                }
                if (available.y > 0f) {
                    downwardDragPx += available.y
                    if (downwardDragPx >= dismissThresholdPx) {
                        downwardDragPx = 0f
                        focusManager.clearFocus()
                        keyboard?.hide()
                    }
                } else if (available.y < -4f) {
                    downwardDragPx = 0f
                }
                return Offset.Zero
            }
        }
    }
    val saveExport = rememberFileExport(vm, "chat")
    var exportOpen by remember(activeConversationId, vm.isTemporaryChat) { mutableStateOf(false) }
    if (exportOpen && !vm.isTemporaryChat) {
        val title = vm.conversations.firstOrNull { it.id == activeConversationId }?.title ?: "Aster 对话"
        val snapshot = remember { vm.messages.toList() }
        TranscriptExport(story = false, source = { com.adong.adchat.ui.Transcript.chat(title, snapshot) },
            close = { exportOpen = false }, save = saveExport, notify = vm::showNotice)
    }
    val chatDocumentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::attachChatDocument)
    }
    val chatImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        if (uris.isNotEmpty()) vm.attachChatImages(uris)
    }
    fun closeSearch() {
        searchOpen = false
        searchQuery = ""
        selectedSearchMessageId = null
        highlightedMessageId = null
    }
    fun followNewReply() {
        if (searchOpen) closeSearch()
        browsingHistory = false
        autoFollow = true
    }
    BackHandler(enabled = searchOpen) { closeSearch() }
    val jumpToBottomVisible by remember(listState) {
        derivedStateOf { browsingHistory && !searchOpen && !autoFollow && listState.canScrollForward }
    }
    val hasMessages by remember(vm) {
        derivedStateOf { vm.messages.isNotEmpty() }
    }
    val searchMatches by remember(vm, activeConversationId) {
        derivedStateOf {
            if (searchOpen && searchQuery.isNotBlank()) findInChatMatches(vm.messages.toList(), searchQuery)
            else emptyList()
        }
    }
    val searchMatchIndex = searchMatches.indexOfFirst { it.messageId == selectedSearchMessageId }
        .takeIf { it >= 0 } ?: searchMatches.lastIndex
    val searchTarget = searchMatches.getOrNull(searchMatchIndex)
    fun navigateSearch(delta: Int) {
        val next = stepInChatMatchIndex(searchMatchIndex, searchMatches.size, delta)
        val match = searchMatches.getOrNull(next) ?: return
        selectedSearchMessageId = match.messageId
        searchNavigationStep++
    }
    val questionIndices by remember(vm) {
        derivedStateOf { vm.messages.mapIndexedNotNull { index, message -> index.takeIf { message.role == "user" && !message.isContinuation } } }
    }
    val questionNavigation by remember(listState) {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val visibleItems = layoutInfo.visibleItemsInfo
            val viewportHeight = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).coerceAtLeast(0)
            val anchorY = layoutInfo.viewportStartOffset + (viewportHeight * .7f).toInt()
            val anchorItemIndex = visibleItems.firstOrNull { item ->
                anchorY >= item.offset && anchorY < item.offset + item.size
            }?.index ?: visibleItems.minByOrNull { item ->
                kotlin.math.abs((item.offset + item.size / 2) - anchorY)
            }?.index ?: listState.firstVisibleItemIndex
            questionNavigationTargets(
                questionIndices = questionIndices,
                anchorItemIndex = anchorItemIndex,
                visibleQuestionIndices = visibleItems.asSequence()
                    .map { it.index }
                    .filter { it in questionIndices }
                    .toSet()
            ) to currentQuestionNumber(questionIndices, anchorItemIndex)
        }
    }
    val regeneratableMessageId by remember(vm) {
        derivedStateOf {
            vm.messages.lastOrNull()?.takeIf {
                it.role == "assistant" && !it.isStreaming && !it.isInterrupted && !it.isStopped && it.content.isNotBlank()
            }?.id
        }
    }
    // 重试与继续生成只对最后一条消息开放：这会把该问答追加到列表末尾，作用在中间消息上
    // 等于把这一轮挪到别的提问后面，对话顺序和发给模型的历史会一起错乱。要重做更早的一轮，
    // 可先分叉再继续。铅笔只在原位置保存文本。
    val retryableMessageId by remember(vm) {
        derivedStateOf {
            vm.messages.lastOrNull()?.takeIf {
                it.role == "assistant" && !it.isStreaming && (it.isError || it.isInterrupted || it.isStopped)
            }?.id
        }
    }
    val composerHeight = with(density) { composerHeightPx.toDp() }.coerceAtLeast(72.dp)
    val composerClearance = composerHeight + 18.dp
    val htmlPreviewScrolling = remember(listState) { derivedStateOf { listState.isScrollInProgress } }

    // A single writer follows the visible tail. The IME, the editor, streamed
    // text and final rich blocks can all invalidate the same layout frame.
    LaunchedEffect(listState) {
        snapshotFlow {
            val layout = listState.layoutInfo
            val count = layout.totalItemsCount
            TailLayout(count, layout.viewportEndOffset - layout.afterContentPadding,
                layout.visibleItemsInfo.lastOrNull { it.index == count - 2 }?.size ?: 0,
                vm.isViewingGeneration)
        }.collect { streamScrollSignals.tryEmit(Unit) }
    }

    LaunchedEffect(activeConversationId, listState, vm.pendingScrollToMessageId) {
        val targetId = vm.pendingScrollToMessageId ?: return@LaunchedEffect
        val targetIndex = vm.messages.indexOfFirst { it.id == targetId }
        if (targetIndex >= 0) {
            browsingHistory = true
            autoFollow = false
            listState.scrollToItem(targetIndex)
            highlightedMessageId = targetId
        }
        vm.pendingScrollToMessageId = null
    }

    LaunchedEffect(listState, searchOpen, searchQuery, searchTarget, searchNavigationStep) {
        if (!searchOpen) return@LaunchedEffect
        highlightedMessageId = null
        val match = searchTarget ?: return@LaunchedEffect
        selectedSearchMessageId = match.messageId
        browsingHistory = true
        autoFollow = false
        withFrameNanos { }
        if (motion) listState.animateScrollToItem(match.messageIndex) else listState.scrollToItem(match.messageIndex)
        highlightedMessageId = match.messageId
    }

    LaunchedEffect(highlightedMessageId) {
        val current = highlightedMessageId ?: return@LaunchedEffect
        delay(1600L)
        if (highlightedMessageId == current) highlightedMessageId = null
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            Triple(userDragging, listState.isScrollInProgress, listState.canScrollForward)
        }.collect { (dragging, scrolling, canScrollForward) ->
            if (dragging) {
                browsingHistory = true
                autoFollow = false
            } else if (!scrolling && !canScrollForward && !searchOpen && vm.pendingScrollToMessageId == null) {
                autoFollow = true
                browsingHistory = false
            }
        }
    }

    LaunchedEffect(listState, streamScrollSignals) {
        streamScrollSignals.conflate().collect {
            withFrameNanos { }
            if (vm.messages.isEmpty() || !autoFollow || userDragging || searchOpen ||
                vm.pendingScrollToMessageId != null || listState.isScrollInProgress) return@collect
            val layout = listState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull() ?: return@collect
            val distance = chatTailDistance(layout.totalItemsCount, last.index, last.offset + last.size,
                layout.viewportEndOffset - layout.afterContentPadding)
            try {
                if (distance == null) listState.scrollToItem(layout.totalItemsCount - 1)
                else if (distance > 0) listState.scrollBy(distance.toFloat())
            } catch (cancelled: CancellationException) {
                currentCoroutineContext().ensureActive()
            }
        }
    }

    Column(Modifier.fillMaxSize().background(asterPageBackgroundColor()).statusBarsPadding()) {
        val behindComposer = rememberGlassSource(hasMessages && !searchOpen)
        var barHeight by remember { mutableIntStateOf(0) }
        val underlap = if (behindComposer == null) 0 else barHeight
        val bar = if (behindComposer == null) Modifier else Modifier.zIndex(1f).onSizeChanged { barHeight = it.height }
        Box(bar) {
            CompositionLocalProvider(LocalGlassSource provides behindComposer) {
                ChatHeader(
                    vm, onOpenDrawer, isUnconfigured, onSwitchModel = {
                        if (isUnconfigured && vm.profiles.none { !it.needsChatSetup() }) onOpenSettings()
                        else if (vm.turn.profileId != null) showTurnSwitcher = true else showSwitcher = true
                    },
                    activityAction = activityAction,
                    onGlobalFind = onGlobalFind,
                    hasMessages = hasMessages,
                    canExportMarkdown = hasMessages && !vm.isViewingGeneration && !vm.isTemporaryChat,
                    onLibrary = onLibrary, onProjects = onProjects,
                    onSearch = { searchOpen = true },
                    onExportMarkdown = { exportOpen = true }
                )
            }
        }
        InChatSearchBar(
            visible = searchOpen,
            query = searchQuery,
            onQueryChange = {
                searchQuery = it
                selectedSearchMessageId = null
            },
            matchIndex = searchMatchIndex,
            matchCount = searchMatches.size,
            excerpt = searchTarget?.excerpt,
            onPrevious = { navigateSearch(-1) },
            onNext = { navigateSearch(1) },
            onClose = ::closeSearch
        )
        Box(Modifier.weight(1f).fillMaxWidth().imePadding()
            .onGloballyPositioned { chatAnchorState.value = it.boundsInWindow() }) {
            val reserveQuestionNav = questionIndices.size > 1
            val hasPendingQuestion = vm.pendingQuestion != null
            // D-pad navigation and physical keyboards can focus the editor on launch.
            // Keep offline actions accessible until typing starts or the soft keyboard opens.
            val hasDraft by remember(vm) { derivedStateOf { vm.chatInput.isNotEmpty() } }
            val compactHome = composerFocused && (hasDraft || WindowInsets.isImeVisible)
            val showPile = clawd.showComposer && (hasMessages || compactHome) && !hasPendingQuestion
            val clawdExtraClearance = if (showPile) ClawdPileBandHeight else 0.dp
            Box(Modifier.fillMaxSize().readingSurface(hasMessages).underGlassHeader(underlap).glassSource(behindComposer)
                .transcriptArrival(activeConversationId to hasMessages)) {
                if (!hasMessages) {
                    val emptyDraftProvider = remember(vm) { { vm.chatInput } }
                    EmptyChat(
                        model = if (isUnconfigured) "" else vm.turnProfile.chatModel,
                        onConfigure = onOpenSettings,
                        onStart = { if (vm.chatInput.isBlank()) vm.updateChatInput(it); composerFocusRequester.requestFocus() },
                        compact = compactHome,
                        userName = vm.appConfig.userName,
                        draftTextProvider = emptyDraftProvider,
                        onProjects = onProjects.takeUnless { vm.isTemporaryChat },
                        onPrompts = if (vm.isTemporaryChat) null else { { promptsOpen = true } },
                        onWrite = onWrite.takeUnless { vm.isTemporaryChat },
                        onCards = onCards.takeUnless { vm.isTemporaryChat },
                        onLibrary = onLibrary.takeUnless { vm.isTemporaryChat },
                        projectName = vm.activeProject?.name,
                        recent = if (vm.isTemporaryChat || vm.activeProject != null) null else vm.conversations.firstOrNull {
                            it.id != vm.activeConversationId && !it.archived && it.messages.isNotEmpty()
                        },
                        onContinue = { vm.selectConversation(it) },
                        temporary = vm.isTemporaryChat,
                        modifier = Modifier.fillMaxSize().testTag("chat-welcome").padding(bottom = composerClearance + clawdExtraClearance)
                    )
                } else {
                    val customBillingRows = remember(vm.appConfig.customBillingRows, vm.appConfig.customBillingCurrency) {
                        com.adong.adchat.data.CustomBillingTable.parseTable(vm.appConfig.customBillingRows, vm.appConfig.customBillingCurrency)
                    }
                    val billingCurrency = vm.appConfig.billingCurrency
                    LinkConfirm {
                        CompositionLocalProvider(
                            LocalImageFrames provides imageFrames,
                            com.adong.adchat.ui.components.LocalHtmlPreviewDeferral provides htmlPreviewScrolling
                        ) {
                            key(activeConversationId) {
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .nestedScroll(dismissImeOnScroll)
                                        .testTag("chat-messages"),
                                    contentPadding = PaddingValues(
                                        start = 18.dp,
                                        end = 18.dp,
                                        top = 24.dp + with(density) { underlap.toDp() },
                                        bottom = composerClearance + clawdExtraClearance + 20.dp
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    items(
                                        items = vm.messages,
                                        key = { it.id },
                                        contentType = { it.role }
                                    ) { message ->
                                        ChatMessageItem(
                                            message = message,
                                            reserveQuestionNav = reserveQuestionNav,
                                            canRegenerate = !vm.isChatLoading && message.id == regeneratableMessageId,
                                            canRetry = !vm.isChatLoading && message.id == retryableMessageId,
                                            canEdit = message.role == "user" && !message.isContinuation && !message.isRecovering &&
                                                !vm.isViewingGeneration && !vm.isChatAttachmentLoading && !message.isError && !message.isStreaming,
                                            canFork = !vm.isTemporaryChat && !vm.isViewingGeneration && !message.isStreaming && !message.isError,
                                            onSaveWork = if (vm.isTemporaryChat) null else { { onSaveWork(message) } },
                                            onReference = { if (!vm.isTemporaryChat) vm.referenceWork(it) },
                                            highlighted = message.id == highlightedMessageId,
                                            billingCurrency = billingCurrency,
                                            customBillingRows = customBillingRows,
                                            onRetry = { followNewReply(); vm.retryMessage(message.id) },
                                            onRegenerate = { followNewReply(); vm.regenerateMessage(message.id) },
                                            onFork = { vm.forkConversationFromMessage(message.id) },
                                            onCancelIllustration = { vm.cancelChatIllustration(message.id) },
                                            onRetryIllustration = { vm.retryChatIllustration(message.id) },
                                            onSaveIllustration = { vm.saveChatIllustration(message.id) },
                                            onEdit = {
                                                focusManager.clearFocus(force = true)
                                                editingMessageId = message.id
                                            },
                                            onConfigureContext = { showContextDialog = true },
                                            onQuoteReply = {
                                                val snippet = quoteReplySnippet(message.content)
                                                val prefix = "> $snippet\n\n"
                                                val nextInput = if (vm.chatInput.isBlank()) prefix else "${vm.chatInput.trimEnd()}\n\n$prefix"
                                                vm.updateChatInput(nextInput)
                                                scope.launch {
                                                    withFrameNanos { }
                                                    composerFocusRequester.requestFocus()
                                                }
                                            },
                                            onSaveFile = saveExport,
                                            onStreamingTextAdvanced = { streamScrollSignals.tryEmit(Unit) },
                                            onPreviousLaidOut = { top, height ->
                                                val area = chatAnchorState.value
                                                if (area != null) {
                                                    val margin = with(density) { 16.dp.toPx() }
                                                    val bottom = area.bottom - composerHeightPx -
                                                        with(density) { clawdExtraClearance.toPx() } - margin
                                                    val overflow = (top + height - bottom)
                                                        .coerceAtMost(top - area.top - margin)
                                                    if (overflow > 0f) scope.launch { if (motion) listState.animateScrollBy(overflow) else listState.scrollBy(overflow) }
                                                }
                                            },
                                            onDetailsExpanded = {
                                                // Make room for the first action before revealing request details.
                                                if (searchOpen) closeSearch()
                                                focusManager.clearFocus()
                                                keyboard?.hide()
                                                browsingHistory = false
                                                autoFollow = false
                                                val index = vm.messages.indexOfFirst { it.id == message.id }
                                                if (index >= 0) scope.launch {
                                                    listState.revealConversationDetails(
                                                        index,
                                                        with(density) { (composerHeight + clawdExtraClearance + 16.dp).toPx() }, motion
                                                    )
                                                }
                                            }
                                        )
                                    }
                                    item { Spacer(Modifier.height(4.dp)) }
                                }
                            }
                        }
                    }
                }
            }
            val (questionTargets, questionNumber) = questionNavigation
            QuestionNavCapsule(
                visible = questionIndices.size > 1 && !composerFocused && !searchOpen,
                targets = questionTargets,
                questionNumber = questionNumber,
                questionCount = questionIndices.size,
                bottomClearance = composerHeight + clawdExtraClearance + 76.dp,
                onNavigate = { target ->
                    val messageId = vm.messages.getOrNull(target)?.id
                    browsingHistory = true
                    autoFollow = false
                    scope.launch {
                        if (motion) listState.animateScrollToItem(target) else listState.scrollToItem(target)
                        highlightedMessageId = messageId
                    }
                },
                modifier = Modifier.matchParentSize()
            )
            ConversationReadingVeil(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(composerHeight + 28.dp)
            )
            CompositionLocalProvider(LocalGlassSource provides behindComposer) {
                ChatBottomOverlay(
                    vm = vm,
                    composerFocusRequester = composerFocusRequester,
                    onComposerHeightPx = { composerHeightPx = it },
                    onAutoFollow = ::followNewReply,
                    onShowSwitcher = { if (vm.isTemporaryChat) showSwitcher = true else showTurnSwitcher = true },
                    onLibrary = onLibrary,
                    onPrompts = { promptsOpen = true },
                    onConfigure = if (isUnconfigured) onOpenSettings else null,
                    onShowIllustrationService = { showIllustrationService = true },
                    onShowContextDialog = { showContextDialog = true },
                    onPickImages = {
                        chatImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onPickDocument = { chatDocumentPicker.launch(com.adong.adchat.data.DocumentImport.mimeTypes) },
                    onFocusChange = { focused ->
                        composerFocused = focused
                        if (focused && searchOpen) closeSearch()
                    },
                    onSurfaceBounds = { formAnchorState.value = it },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                )
            }
            // Isolate Clawd's fast-changing scroll/streaming/anchor reads from ChatScreen's root scope.
            if (showPile) ChatClawdLayer(
                vm = vm,
                composerFocused = composerFocused,
                formAnchorState = formAnchorState,
                chatAnchorState = chatAnchorState,
                scrollTickState = clawdScrollTickState,
                modifier = Modifier.align(AbsoluteAlignment.TopLeft)
            )
            // Keep Jump-to-Bottom above Clawd in both position and z-order so Clawd never obscures or steals taps.
            ConversationJumpToBottom(
                visible = jumpToBottomVisible,
                loading = vm.isViewingGeneration,
                onClick = { followNewReply(); scope.launch { if (motion) listState.animateScrollToItem(vm.messages.size) else listState.scrollToItem(vm.messages.size) } },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = composerHeight + clawdExtraClearance + 10.dp),
                fadeMillisIn = 220,
                fadeMillisOut = 220
            )
        }
    }
    editingMessageId?.let { id ->
        vm.messages.firstOrNull { it.id == id && it.role == "user" }?.let { candidate ->
            key(activeConversationId, id) {
                MessageEditSheet(
                    messageId = id, initial = candidate.content,
                    hasMaterials = candidate.attachments.isNotEmpty() || candidate.references.isNotEmpty(),
                    onSave = { text, original -> vm.editUserMessage(id, text, activeConversationId, original) },
                    onDismiss = { editingMessageId = null }
                )
            }
        }
    }
    if (showTurnSwitcher) {
        QuickModelSwitcher(
            kind = RouteKind.Chat, vm = vm, onDismiss = { showTurnSwitcher = false }, onManageApis = onOpenSettings,
            routeProfileId = vm.turnProfile.id, routeModel = vm.turnProfile.chatModel,
            onSelectChatModel = vm::selectTurnModel, selectionHint = "用于下一次发送、重试或重新生成，随后恢复当前模型"
        )
    }
    if (showSwitcher) {
        QuickModelSwitcher(kind = RouteKind.Chat, vm = vm, onDismiss = { showSwitcher = false }, onManageApis = onOpenSettings)
    }
    if (showIllustrationService) {
        AsterOptionsSheet("剧情插图设置", "每轮额外提炼一次画面，并生成一张插图", { showIllustrationService = false }) {
            ChatIllustrationServiceCard(
                profile = vm.chatIllustrationProfile, profiles = vm.profiles,
                onSelect = vm::selectChatIllustrationProfile,
                onEdit = {
                    showIllustrationService = false
                    vm.requestIllustrationServiceEditor()
                    onOpenSettings()
                },
                onCreate = {
                    showIllustrationService = false
                    vm.requestIllustrationServiceEditor(createNew = true)
                    onOpenSettings()
                }
            )
        }
    }
    if (showContextDialog) {
        val limits = vm.turnProfile.modelContexts[contextModel.trim()]
        ModelContextDialog(
            model = contextModel,
            initial = limits,
            onDismiss = { showContextDialog = false },
            onApply = { applied ->
                showContextDialog = false
                vm.setModelContextLimits(vm.turnProfile.id, contextModel, applied)
            }
        )
    }
}

/** 输入框上的 Clawd 层由 ui/clawd/ClawdHost.kt 接管：原生 Compose 宿主。 */

private val WHITESPACE_COLLAPSE_REGEX = Regex("\\s+")

internal fun quoteReplySnippet(content: String): String {
    val cleaned = stripNameMarks(content).replace(WHITESPACE_COLLAPSE_REGEX, " ").trim()
    val limit = 96
    return if (cleaned.length > limit) "${cleaned.take(limit)}…" else cleaned
}

@Composable
private fun ChatClawdLayer(
    vm: MainViewModel,
    composerFocused: Boolean,
    formAnchorState: State<androidx.compose.ui.geometry.Rect?>,
    chatAnchorState: State<androidx.compose.ui.geometry.Rect?>,
    scrollTickState: State<Int>,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val surface = formAnchorState.value ?: return
    val viewport = chatAnchorState.value ?: return
    val insetPx = with(density) { 22.dp.toPx() }.coerceAtMost(surface.width * .08f)
    val ground = androidx.compose.ui.geometry.Rect(
        surface.left + insetPx, surface.top, surface.right - insetPx, surface.bottom
    )
    val bandHeightPx = with(density) { ClawdPileBandHeight.toPx() }
    val widthDp = with(density) { ground.width.toDp() }
    ChatClawdContent(
        vm = vm,
        composerFocused = composerFocused,
        ground = ground,
        viewport = viewport,
        scrollTickState = scrollTickState,
        modifier = modifier
            .absoluteOffset {
                androidx.compose.ui.unit.IntOffset(
                    (ground.left - viewport.left).roundToInt(),
                    (ground.top - viewport.top - bandHeightPx).roundToInt()
                )
            }
            .width(widthDp)
    )
}

internal fun resolveChatClawdOutcome(isChatLoading: Boolean, lastMessage: ChatMessage?): String {
    if (isChatLoading) return "done"
    val lastAssistant = lastMessage?.takeIf { it.role == "assistant" }
    return when {
        lastAssistant == null -> "stopped"
        lastAssistant.isError -> "error"
        lastAssistant.isStopped || lastAssistant.isInterrupted -> "stopped"
        else -> "done"
    }
}

/** Leaf scope for fast-changing streaming/typing/scroll reads so ChatClawdLayer & ChatScreen stay skipped. */
@Composable
private fun ChatClawdContent(
    vm: MainViewModel,
    composerFocused: Boolean,
    ground: androidx.compose.ui.geometry.Rect,
    viewport: androidx.compose.ui.geometry.Rect,
    scrollTickState: State<Int>,
    modifier: Modifier = Modifier
) {
    val lastTextProvider = remember(vm) {
        { vm.messages.lastOrNull()?.takeIf { it.role == "assistant" }?.content ?: "" }
    }
    val generationOutcome by remember(vm) {
        derivedStateOf {
            if (vm.isChatLoading) "done"
            else resolveChatClawdOutcome(isChatLoading = false, lastMessage = vm.messages.lastOrNull())
        }
    }
    ClawdHost(
        modifier = modifier,
        inputText = vm.chatInput,
        inputFocused = composerFocused,
        generating = vm.isViewingGeneration,
        lastText = "",
        formAnchor = ground,
        chatAnchor = viewport,
        scrollTick = scrollTickState.value,
        lastTextProvider = lastTextProvider,
        generationOutcome = generationOutcome,
    )
}

@Composable
private fun ChatHeader(
    vm: MainViewModel,
    onOpenDrawer: () -> Unit,
    needsConnection: Boolean,
    onSwitchModel: () -> Unit,
    onProjects: () -> Unit,
    onLibrary: () -> Unit,
    hasMessages: Boolean,
    canExportMarkdown: Boolean,
    onSearch: () -> Unit,
    onExportMarkdown: () -> Unit,
    onGlobalFind: (() -> Unit)?,
    activityAction: @Composable () -> Unit
) {
    var showActions by remember(vm.activeConversationId) { mutableStateOf(false) }
    val headerTitle by remember(vm) {
        derivedStateOf {
            if (vm.isTemporaryChat) "临时对话"
            else if (vm.messages.isEmpty()) vm.activeProject?.name ?: "Aster"
            else vm.conversations.firstOrNull { it.id == vm.activeConversationId }?.title ?: "对话"
        }
    }
    ConversationHeader(
        title = headerTitle,
        model = if (needsConnection) "未连接模型" else vm.turnProfile.chatModel,
        needsConnection = needsConnection,
        oneTurn = vm.turn.profileId != null,
        onOpenDrawer = onOpenDrawer, onModelClick = onSwitchModel
    ) {
        activityAction()
        if (onGlobalFind != null && !hasMessages && !vm.isTemporaryChat) {
            AsterIconButton(Icons.Rounded.Search, "全局查找", onGlobalFind)
        }
        AsterIconButton(Icons.Rounded.MoreHoriz, "对话操作", { showActions = true })
        if (vm.isTemporaryChat) AsterIconButton(Icons.Rounded.Close, "结束临时对话", vm::endTemporaryChat, enabled = !vm.isChatLoading)
        else AsterIconButton(Icons.Outlined.AddComment, "新建对话", { vm.newConversation() }, enabled = !vm.isChatAttachmentLoading)
    }
    if (showActions) AdActionSheet(
        title = "对话操作", subtitle = "当前对话",
        actions = buildList {
            if (!vm.isTemporaryChat) {
                if (onGlobalFind != null) add(AdActionOption("quick-find", "全局查找", "搜索对话、项目、作品、剧情与角色", Icons.Rounded.TravelExplore))
                add(AdActionOption("projects", "项目", "管理项目资料、指令与对话", Icons.Rounded.FolderOpen))
                add(AdActionOption("library", "作品库", "查看、编辑和引用已有作品", Icons.Rounded.CollectionsBookmark))
            }
            add(AdActionOption("temporary", if (vm.isTemporaryChat) "结束临时对话" else "临时对话",
                "本机不保存这段对话，模型服务商仍会接收消息", Icons.Rounded.HistoryToggleOff,
                enabled = !vm.isChatLoading && !vm.isChatAttachmentLoading))
            if (hasMessages) add(
                AdActionOption("search", "会话内查找", "在当前对话中查找关键词并定位", icon = Icons.Rounded.Search)
            )
            if (canExportMarkdown) add(
                AdActionOption("export_md", "导出对话", "选择消息，预览 Markdown 或纯文本", icon = Icons.Rounded.FileDownload)
            )
        },
        onAction = {
            showActions = false
            when (it.id) {
                "quick-find" -> onGlobalFind?.invoke()
                "projects" -> onProjects()
                "library" -> onLibrary()
                "temporary" -> if (vm.isTemporaryChat) vm.endTemporaryChat() else vm.startTemporaryChat()
                "search" -> onSearch()
                "export_md" -> onExportMarkdown()
            }
        },
        onDismiss = { showActions = false }
    )
}

@Composable
private fun InChatSearchBar(
    visible: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    matchIndex: Int,
    matchCount: Int,
    excerpt: String?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var searchFocused by remember { mutableStateOf(false) }
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val currentOnClose by rememberUpdatedState(onClose)
    LaunchedEffect(visible, searchFocused) {
        if (!visible || !searchFocused) return@LaunchedEffect
        // The IME can consume system Back before the activity's BackHandler on Android 14.
        var wasVisible = false
        snapshotFlow { ime.getBottom(density) > 0 }.collect { imeVisible ->
            if (wasVisible && !imeVisible) currentOnClose()
            wasVisible = imeVisible
        }
    }
    if (visible) {
        FocusEditorAfterPanel(focusRequester)
    } else {
        LaunchedEffect(Unit) {
            if (searchFocused) {
                focusManager.clearFocus()
                keyboard?.hide()
            }
        }
    }
    AnimatedVisibility(
        visible = visible,
        enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) +
            expandVertically(AsterSpring.spatial(), expandFrom = Alignment.Top) else EnterTransition.None,
        exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) +
            shrinkVertically(AsterSpring.snappy(), shrinkTowards = Alignment.Top) else ExitTransition.None
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
            shape = RoundedCornerShape(18.dp),
            color = Surface,
            border = BorderStroke(0.8.dp, Hairline)
        ) {
            Column {
                Row(
                    Modifier.padding(start = 12.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, Modifier.size(18.dp), tint = MutedInk)
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                            .focusRequester(focusRequester)
                            .onFocusChanged { searchFocused = it.isFocused }
                            .semantics { contentDescription = "搜索关键词" },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink),
                        singleLine = true,
                        cursorBrush = SolidColor(Accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onNext() }),
                        decorationBox = { input ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) {
                                    Text(
                                        "搜索关键词",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MutedInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                input()
                            }
                        }
                    )
                    if (query.isNotBlank()) {
                        Text(
                            if (matchCount == 0) "无匹配" else "${matchIndex + 1}/$matchCount",
                            color = MutedInk,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"
                            )
                        )
                    }
                    AsterIconButton(Icons.Rounded.ArrowUpward, "上一条命中", onPrevious, enabled = matchCount > 0)
                    AsterIconButton(Icons.Rounded.ArrowDownward, "下一条命中", onNext, enabled = matchCount > 0)
                    if (query.isNotEmpty()) {
                        AsterIconButton(Icons.Rounded.Clear, "清空关键词", { onQueryChange("") })
                    } else {
                        AsterIconButton(Icons.Rounded.Close, "关闭查找", onClose)
                    }
                }
                if (excerpt != null) Text(
                    excerpt, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
                    color = Ink, style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EmptyChat(
    model: String,
    onConfigure: () -> Unit,
    modifier: Modifier = Modifier,
    onStart: (String) -> Unit = {},
    compact: Boolean = false,
    userName: String = "",
    draftTextProvider: () -> String = { "" },
    onProjects: (() -> Unit)? = null,
    onLibrary: (() -> Unit)? = null,
    projectName: String? = null,
    recent: com.adong.adchat.data.Conversation? = null,
    onContinue: (String) -> Unit = {},
    onPrompts: (() -> Unit)? = null,
    onWrite: (() -> Unit)? = null,
    onCards: (() -> Unit)? = null,
    temporary: Boolean = false
) {
    // 迎宾大 Clawd + 时段语境开场白；轻点大 Clawd 或问候语可切换同语境开场，长按/轻抚触发顺毛比心。
    fun nowHour() = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    var hourOfDay by remember { mutableIntStateOf(nowHour()) }
    var band by remember { mutableIntStateOf(greetingBand(hourOfDay)) }
    var roll by remember(band) { mutableIntStateOf((0..Int.MAX_VALUE).random()) }
    ForegroundEffect(Unit) {
        while (true) {
            hourOfDay = nowHour().also { band = greetingBand(it) }
            delay(60_000L)
        }
    }

    val motionEnabled = LocalAsterMotionEnabled.current
    val hasModel = model.isNotBlank()
    val greetingController = rememberClawdGreetingController()
    var subtitle by remember {
        mutableStateOf(ClawdGreetingChoreography.sceneFor(band, roll, hasModel).subtitle)
    }
    val greetingText = when {
        temporary -> "这次想聊什么？"
        projectName != null -> "接着这个项目聊聊"
        !hasModel -> if (userName.isBlank()) "欢迎来到 Aster" else "欢迎回来，$userName"
        else -> emptyChatGreeting(hourOfDay, roll)
    }
    val clawd = rememberClawdMode()
    val caption = when {
        temporary -> "退出后本机不保留聊天记录。发送的内容仍会提供给模型服务商。"
        !hasModel -> "连接模型开始对话，或先在本机写点东西。"
        projectName != null -> "已应用项目设置。发送前可在「本轮资料」中调整引用。"
        !clawd.showGreeting -> "从一个问题开始，或接着上次的作品继续。"
        else -> subtitle
    }

    val topInset by androidx.compose.animation.core.animateDpAsState(
        if (compact) 14.dp else if (hasModel) 26.dp else 20.dp,
        AsterSpring.motion(motionEnabled) { AsterSpring.editorial() },
        label = "welcome-inset"
    )
    val stageGap by androidx.compose.animation.core.animateDpAsState(
        if (compact) 10.dp else 16.dp,
        AsterSpring.motion(motionEnabled) { AsterSpring.editorial() },
        label = "welcome-stage-gap"
    )
    // Keep the animation outside the keyboard-driven reveal. Closing the keyboard
    // should uncover the same scene, without running the sunrise a second time.
    val personal = !temporary && projectName == null
    val landscape = if (personal) Modifier.welcomeLandscape(band) else Modifier
    val greetingAction = if (hasModel && personal) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null, role = Role.Button, onClickLabel = "换一句问候语",
            onClick = rememberAsterClick({
                roll = if (roll == Int.MAX_VALUE) 0 else roll + 1
                greetingController.notifyGreetingTapped()
            })
        )
    } else Modifier
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = topInset, bottom = 16.dp),
            horizontalAlignment = Alignment.Start
        ) {
            AsterReveal(!compact, label = "home-identity") {
                if (clawd.showGreeting && personal) ClawdGreetingMascotStage(
                    band = band,
                    roll = roll,
                    hasModel = hasModel,
                    compact = compact,
                    userName = userName,
                    draftTextProvider = draftTextProvider,
                    controller = greetingController,
                    onCycleGreeting = { roll = if (roll == Int.MAX_VALUE) 0 else roll + 1 },
                    onSubtitleChanged = { subtitle = it },
                    modifier = Modifier.fillMaxWidth().then(landscape)
                )
                else if (personal) Box(
                    Modifier.fillMaxWidth().heightIn(min = 68.dp).then(landscape),
                    contentAlignment = Alignment.BottomStart
                ) { AsterMark(Modifier.size(46.dp)) }
                else Icon(if (temporary) Icons.Rounded.HistoryToggleOff else Icons.Rounded.FolderOpen,
                    null, Modifier.size(32.dp), tint = AccentInk)
            }
            Spacer(Modifier.height(stageGap))
            Box(greetingAction.semantics { heading() }) {
                AnimatedContent(
                    targetState = greetingText,
                    transitionSpec = {
                        if (motionEnabled) {
                            (fadeIn(AsterSpring.editorial()) + slideInVertically(AsterSpring.editorial()) { it / 4 }) togetherWith
                                fadeOut(AsterSpring.fadeOutSpec())
                        } else {
                            ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
                        }
                    },
                    label = "welcome-greeting-text"
                ) { line ->
                    Text(
                        text = line,
                        style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
                        color = Ink,
                        textAlign = TextAlign.Start
                    )
                }
            }
            AnimatedVisibility(
                visible = !compact,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
            ) {
                Column {
                    Spacer(Modifier.height(10.dp))
                    AnimatedContent(
                        targetState = caption,
                        transitionSpec = {
                            if (motionEnabled) {
                                fadeIn(AsterSpring.editorial()) togetherWith fadeOut(AsterSpring.fadeOutSpec())
                            } else {
                                ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
                            }
                        },
                        label = "welcome-greeting-subtitle"
                    ) { note ->
                        Text(
                            text = note,
                            color = MutedInk,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    if (hasModel) {
                        Spacer(Modifier.height(20.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp), maxItemsInEachRow = 3) {
                            AsterPillButton(
                                "一起想想",
                                {
                                    greetingController.notifyStarterSelected("一起想想")
                                    onStart("帮我梳理一下这个想法：")
                                },
                                compact = true,
                                icon = Icons.Rounded.Lightbulb
                            )
                            AsterPillButton(
                                "写点什么",
                                {
                                    greetingController.notifyStarterSelected("写点什么")
                                    onStart("我想写一段文字，帮我从这里开始：")
                                },
                                compact = true,
                                icon = Icons.Rounded.EditNote
                            )
                            if (onPrompts != null) AsterPillButton("提示词", onPrompts,
                                compact = true, icon = Icons.Rounded.Bookmarks)
                        }
                        if (onProjects != null && onLibrary != null) {
                            Spacer(Modifier.height(26.dp))
                            HomeWorkspaceLinks(projectName, recent, onProjects, onLibrary, onContinue, onWrite, onCards)
                        }
                    }
                }
            }
            AsterReveal(!hasModel, label = "home-connect") {
                HomeStart(onConfigure, onWrite, onCards, onLibrary, compact || temporary || projectName != null)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatMessageItem(
    message: ChatMessage,
    reserveQuestionNav: Boolean,
    canRegenerate: Boolean,
    canRetry: Boolean,
    canEdit: Boolean,
    canFork: Boolean,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    billingCurrency: String = com.adong.adchat.data.BILLING_CURRENCY_CNY,
    customBillingRows: List<com.adong.adchat.data.CustomBillingRow> = emptyList(),
    onRetry: () -> Unit,
    onRegenerate: () -> Unit,
    onFork: () -> Unit,
    onSaveWork: (() -> Unit)?,
    onReference: (ChatFileAttachment) -> Unit,
    onSaveFile: (ChatFileAttachment) -> Unit,
    onStreamingTextAdvanced: () -> Unit,
    onDetailsExpanded: () -> Unit,
    onPreviousLaidOut: (Float, Int) -> Unit,
    onEdit: () -> Unit = {},
    onConfigureContext: () -> Unit = {},
    onQuoteReply: () -> Unit = {},
    onCancelIllustration: () -> Unit = {},
    onRetryIllustration: () -> Unit = {},
    onSaveIllustration: () -> Unit = {}
) {
    val user = message.role == "user"
    if (message.isContinuation) {
        // 「继续生成」的指令是应用代发的，用户从没打过这行字：渲染成居中状态条，
        // 不冒充用户气泡，也不占阅读流的位置。
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Surface(color = SurfaceInset, shape = RoundedCornerShape(12.dp)) {
                Text(
                    "已请求从上一处继续生成",
                    color = MutedInk,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                )
            }
        }
        return
    }
    val waitingForFirstToken = !user && message.content.isBlank() && message.isStreaming
    val motionEnabled = LocalAsterMotionEnabled.current
    val highlightAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (highlighted) 1f else 0f,
        animationSpec = if (motionEnabled) tween(durationMillis = if (highlighted) 180 else 420)
            else androidx.compose.animation.core.snap(),
        label = "message-jump-highlight"
    )
    val highlightColor = AccentSoft
    var showDetails by remember(message.id) { mutableStateOf(false) }
    var reading by remember(message.id) { mutableStateOf(false) }
    if (reading) ReplyReader(message,
        onDismiss = { reading = false },
        onQuote = { reading = false; onQuoteReply() },
        onSave = onSaveWork?.let { save -> { reading = false; save() } })
    var showMenu by remember(message.id) { mutableStateOf(false) }
    val context = LocalContext.current
    if (showMenu && !message.isStreaming) {
        AdActionSheet(
            title = if (user) "我的消息" else "回复操作",
            subtitle = if (user) "当前提问" else message.model.ifBlank { "Aster" },
            actions = buildList {
                if (message.content.isNotBlank()) add(AdActionOption("copy", "复制", icon = Icons.Rounded.ContentCopy))
                if (user && canEdit) add(AdActionOption("edit", "编辑", "修改这条消息，保留后续回复", Icons.Rounded.Edit))
                if (!user && !message.isError && message.content.isNotBlank()) {
                    add(AdActionOption("read", "沉浸阅读", icon = Icons.AutoMirrored.Rounded.MenuBook))
                    add(AdActionOption("quote", "引用追问", icon = Icons.Rounded.FormatQuote))
                    if (onSaveWork != null) add(AdActionOption("save", "存为作品", icon = Icons.Rounded.BookmarkAdd))
                }
                if (!user && canRetry) add(AdActionOption("retry", if (message.isError) "重试" else "继续生成", icon = Icons.Rounded.PlayArrow))
                if (!user && canRegenerate) add(AdActionOption("again", "重新生成", icon = Icons.Rounded.Refresh))
                if (canFork) add(AdActionOption("branch", "从这里分叉", icon = Icons.AutoMirrored.Rounded.CallSplit))
                if (!user) add(AdActionOption("details", "查看请求详情", icon = Icons.Rounded.Info))
            },
            onAction = { option ->
                showMenu = false
                when (option.id) {
                    "copy" -> safeCopyText(context, "Aster", stripNameMarks(message.content))
                    "edit" -> onEdit()
                    "read" -> reading = true
                    "quote" -> onQuoteReply()
                    "save" -> onSaveWork?.invoke()
                    "retry" -> onRetry()
                    "again" -> onRegenerate()
                    "branch" -> onFork()
                    "details" -> { showDetails = true; onDetailsExpanded() }
                }
            },
            onDismiss = { showMenu = false }
        )
    }
    Row(
        modifier
            .fillMaxWidth()
            .pointerInput(message.id, message.isStreaming, canFork, canEdit) {
                if (!message.isStreaming && (!user || canEdit || canFork || message.content.isNotBlank())) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        // Child buttons, text selection and scrolling keep their own gestures.
                        awaitLongPressOrCancellation(down.id)?.let { showMenu = true }
                    }
                }
            }
            .drawBehind {
                if (highlightAlpha > 0.005f) {
                    val pad = 8.dp.toPx()
                    drawRoundRect(
                        color = highlightColor.copy(alpha = 0.65f * highlightAlpha),
                        topLeft = Offset(-pad, -pad / 2f),
                        size = androidx.compose.ui.geometry.Size(size.width + pad * 2f, size.height + pad),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx(), 16.dp.toPx())
                    )
                }
            },
        horizontalArrangement = if (user) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        // The list already has an 18 dp end inset. Keep actions outside the draggable capsule at every height.
        val actionInset = if (reserveQuestionNav) QuestionNavEndClearance - 18.dp else 0.dp
        val readingInset = if (LocalAsterGlass.current != null) actionInset else 0.dp
        val messageWidth = if (user) {
            Modifier.padding(end = actionInset).widthIn(max = 520.dp)
        } else {
            Modifier.weight(1f).padding(end = readingInset).widthIn(max = 680.dp)
        }
        Column(
            messageWidth,
            horizontalAlignment = if (user) Alignment.End else Alignment.Start
        ) {
            if (user) {
                Surface(
                    color = Accent.copy(alpha = 0.08f), contentColor = Ink, shape = RoundedCornerShape(20.dp)
                ) {
                    Column(Modifier.padding(horizontal = 15.dp, vertical = 10.dp)) {
                        message.references.forEach { doc ->
                            ReferenceChip(doc, onReference)
                        }
                        if (message.attachments.isNotEmpty()) {
                            ConversationImages(message.attachments)
                        }
                        if (message.content.isNotBlank()) {
                            ExpandableUserMessage(message.id, message.content)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.End) {
                    if (message.content.isNotBlank()) ConversationCopyAction(message.content)
                    if (canEdit) ConversationMessageAction(Icons.Rounded.Edit, "编辑", onEdit)
                    if (canFork) ConversationMessageAction(Icons.AutoMirrored.Rounded.CallSplit, "分叉", onFork)
                }
            } else {
                if (!waitingForFirstToken) {
                    Row(Modifier.fillMaxWidth().padding(end = actionInset - readingInset),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).heightIn(min = 44.dp).clickable(
                            onClickLabel = "回复操作", enabled = !message.isStreaming, onClick = { showMenu = true }),
                            contentAlignment = Alignment.CenterStart) {
                            ConversationAuthor(error = message.isError)
                        }
                        if (!message.isStreaming && !message.isError && message.content.length > 360) {
                            AsterIconButton(Icons.AutoMirrored.Rounded.MenuBook, "沉浸阅读", { reading = true }, tint = MutedInk)
                        }
                    }
                }
                ConversationReasoningPanel(
                    reasoning = message.reasoning,
                    streaming = message.isStreaming,
                    bodyStarted = message.content.isNotBlank()
                )
                if (message.toolActivities.isNotEmpty()) {
                    ToolActivitySummary(message.toolActivities)
                }
                if (waitingForFirstToken && message.reasoning.isBlank() && message.toolActivities.isEmpty()) {
                    ConversationThinkingIndicator()
                } else {
                    if (message.content.isNotEmpty() || message.isStreaming) {
                        CompositionLocalProvider(LocalMessageCitations provides message.citations) {
                            RichMessageText(
                                messageId = message.id,
                                content = message.content,
                                streaming = message.isStreaming,
                                error = message.isError,
                                onStreamingTextAdvanced = onStreamingTextAdvanced
                            )
                        }
                    }
                    if (showModelWorkingFoot(
                            message.isStreaming,
                            message.content.isBlank(),
                            waitingOnUser(message.toolActivities)
                        ) && message.toolActivities.none { it.status == TOOL_STATUS_RUNNING }
                    ) {
                        ModelWorkingFoot(modelWorkingCaption(message.toolActivities, message.isRecovering))
                    }
                }
                message.illustration?.let { image ->
                    ChatIllustrationCard(image, onCancelIllustration, onRetryIllustration, onSaveIllustration,
                        onLayoutChanged = onStreamingTextAdvanced)
                }
                if (message.generatedFiles.isNotEmpty()) {
                    GeneratedFilesPanel(message.generatedFiles, onSaveFile)
                }
                if (message.citations.isNotEmpty()) {
                    CitationPanel(message.citations)
                }
                AnimatedVisibility(
                    visible = message.streamRecoveryCount > 0,
                    enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                    exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                ) {
                    StreamRecoveryStatus(
                        recovering = message.isRecovering,
                        streaming = message.isStreaming,
                        interrupted = message.isInterrupted,
                        stopped = message.isStopped,
                        count = message.streamRecoveryCount
                    )
                }
                AnimatedVisibility(
                    visible = message.isInterrupted || message.isStopped,
                    enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                    exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                ) {
                    Row(
                        Modifier.padding(top = 6.dp, start = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (message.isStopped) Icons.Rounded.StopCircle else Icons.Rounded.CloudOff,
                            null,
                            Modifier.size(14.dp),
                            tint = if (message.isStopped) MutedInk else AccentInk
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (message.isStopped) "已停止生成，内容已保留" else "流中断，未确认完整结束；已保留已生成内容",
                            color = MutedInk,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
                AnimatedVisibility(
                    visible = message.isError,
                    enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                    exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                ) {
                    Row(
                        Modifier.padding(top = 6.dp, start = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(14.dp), tint = Danger)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (message.failedBeforeDispatch) "调整后可手动重试"
                            else "未收到有效回复；服务端处理与计费以供应商记录为准",
                            color = Danger,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                AnimatedVisibility(
                    visible = !message.isStreaming && (
                        message.content.isNotBlank() ||
                            message.reasoning.isNotBlank() ||
                            message.isError ||
                            message.isInterrupted ||
                            message.isStopped ||
                            canFork
                        ),
                    enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                    exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                ) {
                    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        FlowRow(Modifier.padding(end = actionInset - readingInset), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (message.content.isNotBlank()) {
                                ConversationCopyAction(message.content)
                                if (!message.isError) {
                                    ConversationMessageAction(Icons.Rounded.FormatQuote, "引用追问", onQuoteReply)
                                }
                            }
                            if (message.isError) {
                                if (canRetry) {
                                    ConversationMessageAction(Icons.Rounded.Refresh, "重试", onRetry)
                                }
                                if (message.content.contains("上下文预算")) {
                                    ConversationMessageAction(Icons.Rounded.Tune, "调整上下文", onConfigureContext, accent = true)
                                }
                            } else if (message.isInterrupted || message.isStopped) {
                                if (canRetry) {
                                    ConversationMessageAction(Icons.Rounded.PlayArrow, "继续生成", onRetry)
                                }
                                // 中断/停止的回复也给重新回答：不想看不连贯续写的用户可整轮重问。
                                if (canRegenerate || canRetry) {
                                    ConversationMessageAction(Icons.Rounded.Refresh, "重新回答", onRegenerate)
                                }
                            } else if (canRegenerate) {
                                ConversationMessageAction(Icons.Rounded.Refresh, "重新生成", onRegenerate, accent = true)
                            }
                            if (onSaveWork != null && !message.isError && message.content.isNotBlank()) {
                                ConversationMessageAction(Icons.Rounded.BookmarkAdd, "存为作品", onSaveWork)
                            }
                            if (canFork || message.profileName.isNotBlank() || message.usage != null || message.previousContent.isNotBlank()) {
                                ConversationMessageAction(
                                    Icons.Rounded.MoreHoriz,
                                    if (showDetails) "收起" else "详情",
                                    { showDetails = !showDetails; if (showDetails) onDetailsExpanded() },
                                    accent = showDetails
                                )
                            }
                        }
                        AnimatedVisibility(
                            visible = showDetails,
                            enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                            exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                        ) {
                            Column(Modifier.fillMaxWidth().padding(top = 5.dp)) {
                                if (canFork) ConversationMessageAction(Icons.AutoMirrored.Rounded.CallSplit, "分叉", onFork)
                                RequestTransparencyPanel(message)
                                if (message.previousContent.isNotBlank()) {
                                    var showPrevious by remember(message.id) { mutableStateOf(false) }
                                    ConversationMessageAction(
                                        Icons.Rounded.History, if (showPrevious) "收起上一版" else "查看上一版",
                                        { showPrevious = !showPrevious }, accent = showPrevious
                                    )
                                    if (showPrevious) {
                                        var revealed by remember { mutableStateOf(false) }
                                        Surface(
                                            color = SurfaceInset.copy(alpha = .7f), contentColor = Ink,
                                            shape = AsterShape.control,
                                            modifier = Modifier.fillMaxWidth().padding(top = 7.dp)
                                        ) {
                                            Text(
                                                remember(message.previousContent) { stripNameMarks(message.previousContent) },
                                                Modifier.onGloballyPositioned { coordinates ->
                                                    if (!revealed) {
                                                        revealed = true
                                                        onPreviousLaidOut(coordinates.positionInWindow().y, coordinates.size.height)
                                                    }
                                                }.padding(11.dp),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MutedInk
                                            )
                                        }
                                    }
                                }
                                message.usage?.takeIf { it.inputTokens > 0 || it.outputTokens > 0 || it.cachedTokens > 0 }?.let { usage ->
                                    TokenUsagePanel(
                                        usage = usage,
                                        model = message.model,
                                        billingCurrency = billingCurrency,
                                        customBillingRows = customBillingRows
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
