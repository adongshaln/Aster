package com.adong.adchat.ui.screens

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import com.adong.adchat.ui.markdown.linkAt
import com.adong.adchat.ui.clawd.ClawdGreetingChoreography
import com.adong.adchat.ui.clawd.ClawdGreetingMascotStage
import com.adong.adchat.ui.clawd.ClawdHost
import com.adong.adchat.ui.clawd.ClawdPileBandHeight
import com.adong.adchat.ui.clawd.rememberClawdGreetingController
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.adong.adchat.data.ChatImageAttachment
import com.adong.adchat.data.chatImageHeaders
import com.adong.adchat.data.downloadChatImage
import com.adong.adchat.data.fetchPixivPreviewUrl
import com.adong.adchat.data.ReasoningPolicy
import com.adong.adchat.data.usesAnthropicMessages
import com.adong.adchat.data.usesResponses
import com.adong.adchat.data.ChatFileAttachment
import com.adong.adchat.data.ChatMessage
import com.adong.adchat.data.ChatCitation
import com.adong.adchat.data.ChatToolActivity
import com.adong.adchat.data.DELEGATED_WEB_SEARCH_TOOL
import com.adong.adchat.data.FETCH_WEB_TOOL
import com.adong.adchat.data.TOOL_STATUS_COMPLETED
import com.adong.adchat.data.TOOL_STATUS_FAILED
import com.adong.adchat.data.TOOL_STATUS_RUNNING
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.ForegroundEffect
import com.adong.adchat.ui.fittedImageDp
import com.adong.adchat.ui.modelWorkingCaption
import com.adong.adchat.ui.showModelWorkingFoot
import com.adong.adchat.ui.waitingOnUser
import com.adong.adchat.ui.ContextUsage
import com.adong.adchat.ui.chat.findInChatMatches
import com.adong.adchat.ui.chat.questionNavigationTargets
import com.adong.adchat.ui.chat.stepInChatMatchIndex
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.components.AdChoiceOption
import com.adong.adchat.ui.components.AdSelectionSheet
import com.adong.adchat.ui.components.QuickModelSwitcher
import com.adong.adchat.ui.components.RouteKind
import com.adong.adchat.data.ASK_USER_CUSTOM_OPTION
import com.adong.adchat.data.ASK_USER_TOOL
import com.adong.adchat.data.AskUserPrompt
import com.adong.adchat.ui.markdown.CodeSyntaxHighlighter
import com.adong.adchat.ui.markdown.LEGACY_STAR_NAME_MARKS
import com.adong.adchat.ui.markdown.MarkdownTable
import com.adong.adchat.ui.markdown.MarkdownTableAlignment
import com.adong.adchat.ui.markdown.backtickRunEnd
import com.adong.adchat.ui.markdown.containsMarkdownTable
import com.adong.adchat.ui.markdown.markdownTableToTsv
import com.adong.adchat.ui.markdown.containsCjkOrFullwidth
import com.adong.adchat.ui.markdown.emphasisSpanAllowed
import com.adong.adchat.ui.markdown.isChapterHeading
import com.adong.adchat.ui.markdown.isMarkdownHorizontalRule
import com.adong.adchat.ui.markdown.isSceneBreak
import com.adong.adchat.ui.markdown.inlineCodeSpanAt
import com.adong.adchat.ui.markdown.isStarredProseLine
import com.adong.adchat.ui.markdown.joinProseLine
import com.adong.adchat.ui.markdown.parseListItemLine
import com.adong.adchat.ui.markdown.parseMarkdownTableAt
import com.adong.adchat.ui.markdown.readingSpans
import com.adong.adchat.ui.markdown.sanitizeDisplayText
import com.adong.adchat.ui.markdown.shouldSplitProseLine
import com.adong.adchat.ui.markdown.splitInlineImages
import com.adong.adchat.ui.markdown.stripNameMarks
import com.adong.adchat.ui.markdown.nextPlainEnd
import com.adong.adchat.ui.markdown.InlinePiece
import com.adong.adchat.ui.markdown.ReadingSpan
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.net.URI
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(vm: MainViewModel, onOpenDrawer: () -> Unit, onOpenSettings: () -> Unit) {
    val composerFocusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val activeConversationId = vm.activeConversationId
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
    val imeInsets = WindowInsets.ime
    val imeAnimationTarget = WindowInsets.imeAnimationTarget
    val userDragging by listState.interactionSource.collectIsDraggedAsState()
    // 滚动信号：给 Clawd 的 peek（原版监听滚动）。仅在实际的拖拽/惯性滚动且位置真正变化时计数，
    // 排除首次组合、程序化定位与回弹无位移的干扰。
    val clawdScrollTickState = remember { mutableIntStateOf(0) }
    LaunchedEffect(listState, activeConversationId) {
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
    val streamScrollSignals = remember {
        MutableSharedFlow<Unit>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
    }
    var showSwitcher by remember { mutableStateOf(false) }
    var showIllustrationService by remember { mutableStateOf(false) }
    var showContextDialog by remember { mutableStateOf(false) }
    var pendingEditResend by remember { mutableStateOf<com.adong.adchat.data.ChatMessage?>(null) }
    var highlightedMessageId by remember(activeConversationId) { mutableStateOf<Long?>(null) }
    var searchOpen by remember(activeConversationId) { mutableStateOf(false) }
    var searchQuery by remember(activeConversationId) { mutableStateOf("") }
    var selectedSearchMessageId by remember(activeConversationId) { mutableStateOf<Long?>(null) }
    var searchNavigationStep by remember(activeConversationId) { mutableIntStateOf(0) }
    val focusManager = LocalFocusManager.current
    val contextModel = vm.chatProfile.chatModel
    var autoFollow by remember(activeConversationId) { mutableStateOf(true) }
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
    var pendingFileExport by remember { mutableStateOf<ChatFileAttachment?>(null) }
    val fileExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val file = pendingFileExport
        pendingFileExport = null
        if (result.resultCode == Activity.RESULT_OK && file != null) {
            result.data?.data?.let { target -> vm.exportGeneratedFile(file, target) }
        }
    }
    val chatDocumentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::attachChatDocument)
    }
    val chatImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        if (uris.isNotEmpty()) vm.attachChatImages(uris)
    }
    val jumpToBottomVisible = rememberTowardBottomScrollVisible(listState)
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
        derivedStateOf { vm.messages.mapIndexedNotNull { index, message -> index.takeIf { message.role == "user" } } }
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
    // 用用户消息下方的「编辑重发」，它按原位截断而不是追加。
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

    LaunchedEffect(activeConversationId, listState) {
        val pendingTarget = vm.pendingScrollToMessageId
        var previousSize = vm.messages.size
        if (pendingTarget == null) {
            autoFollow = true
            if (previousSize > 0) {
                listState.scrollToItem(previousSize)
            }
        }
        snapshotFlow { vm.messages.size }
            .collect { currentSize ->
                val wasEmpty = previousSize == 0
                val grew = currentSize > previousSize
                previousSize = currentSize
                if (grew && vm.pendingScrollToMessageId == null && autoFollow && !userDragging && !searchOpen) {
                    if (wasEmpty) listState.scrollToItem(currentSize)
                    else listState.animateScrollToItem(currentSize)
                }
            }
    }

    LaunchedEffect(activeConversationId, listState, vm.pendingScrollToMessageId) {
        val targetId = vm.pendingScrollToMessageId ?: return@LaunchedEffect
        val targetIndex = vm.messages.indexOfFirst { it.id == targetId }
        vm.pendingScrollToMessageId = null
        if (targetIndex >= 0) {
            autoFollow = false
            listState.scrollToItem(targetIndex)
            highlightedMessageId = targetId
        }
    }

    LaunchedEffect(listState, searchOpen, searchQuery, searchTarget, searchNavigationStep) {
        if (!searchOpen) return@LaunchedEffect
        highlightedMessageId = null
        val match = searchTarget ?: return@LaunchedEffect
        selectedSearchMessageId = match.messageId
        autoFollow = false
        withFrameNanos { }
        listState.animateScrollToItem(match.messageIndex)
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
            if (dragging) autoFollow = false
            // Reaching the end during a fling happens after drag release; observe the end too.
            else if (!scrolling && !canScrollForward && !searchOpen) autoFollow = true
        }
    }

    LaunchedEffect(streamScrollSignals, activeConversationId, listState) {
        streamScrollSignals.conflate().collect {
            if (vm.messages.isNotEmpty() && autoFollow && !userDragging && !composerFocused && !searchOpen) {
                try {
                    withFrameNanos { }
                    val layoutInfo = listState.layoutInfo
                    val total = layoutInfo.totalItemsCount
                    val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()
                    if (total > 0 && lastVisible != null && lastVisible.index >= total - 2) {
                        val viewportBottom = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
                        val gap = (lastVisible.offset + lastVisible.size) - viewportBottom
                        if (gap > 0) listState.scrollBy(gap.toFloat())
                    } else if (total > 0) {
                        listState.scrollToItem(total - 1)
                    }
                } catch (cancelled: CancellationException) {
                    // A gesture or detail reveal cancels this scroll, not the signal collector.
                    // Still propagate cancellation when the conversation itself leaves composition.
                    currentCoroutineContext().ensureActive()
                }
            }
        }
    }

    LaunchedEffect(composerFocused, activeConversationId, listState) {
        if (!composerFocused) return@LaunchedEffect
        // 只在用户本来就在看底部时才跟随键盘：回看历史时一碰输入框就被拽回末尾，
        // 阅读位置丢了，还得自己滚回来。
        autoFollow = listState.isCloseToBottom()

        snapshotFlow {
            imeInsets.getBottom(density) to imeAnimationTarget.getBottom(density)
        }
            .distinctUntilChanged()
            .collect { (imeBottom, imeTargetBottom) ->
                if (vm.messages.isNotEmpty() && autoFollow && !userDragging && !searchOpen) {
                    // Preserve the accepted IME behaviour: the conversation follows every inset
                    // update so keyboard and content move together rather than serially.
                    listState.scrollToItem(vm.messages.size)
                }
            }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        ChatHeader(
            vm, onOpenDrawer, onSwitchModel = { showSwitcher = true },
            hasMessages = hasMessages,
            canExportMarkdown = hasMessages && !vm.isChatLoading,
            onSearch = { searchOpen = true },
            onExportMarkdown = {
                vm.buildConversationMarkdownExport()?.let { (filename, bytes) ->
                    val file = ChatFileAttachment(
                        name = filename,
                        mimeType = "text/markdown",
                        content = String(bytes, Charsets.UTF_8)
                    )
                    pendingFileExport = file
                    fileExportLauncher.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "text/markdown"
                        putExtra(Intent.EXTRA_TITLE, filename)
                    })
                }
            }
        )
        InChatSearchBar(
            visible = searchOpen,
            query = searchQuery,
            onQueryChange = {
                searchQuery = it
                selectedSearchMessageId = null
            },
            matchIndex = searchMatchIndex,
            matchCount = searchMatches.size,
            onPrevious = { navigateSearch(-1) },
            onNext = { navigateSearch(1) },
            onClose = {
                searchOpen = false
                searchQuery = ""
                selectedSearchMessageId = null
                highlightedMessageId = null
            }
        )
        Box(Modifier.weight(1f).fillMaxWidth().imePadding()
            .onGloballyPositioned { chatAnchorState.value = it.boundsInWindow() }) {
            val hasPendingQuestion = vm.pendingQuestion != null
            val clawdExtraClearance = if (hasPendingQuestion) 0.dp else ClawdPileBandHeight
            Box(
                Modifier.fillMaxSize()
            ) {
                if (!hasMessages) {
                    val emptyDraftProvider = remember(vm) { { vm.chatInput } }
                    EmptyChat(
                        model = vm.chatProfile.chatModel,
                        onConfigure = onOpenSettings,
                        onStart = { vm.updateChatInput(it); composerFocusRequester.requestFocus() },
                        compact = composerFocused,
                        userName = vm.appConfig.userName,
                        draftTextProvider = emptyDraftProvider,
                        modifier = Modifier.fillMaxSize().padding(bottom = composerClearance + ClawdPileBandHeight)
                    )
                } else {
                    val customBillingRows = remember(vm.appConfig.customBillingRows) {
                        com.adong.adchat.data.CustomBillingTable.parseTable(vm.appConfig.customBillingRows)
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
                                        top = 24.dp,
                                        bottom = composerClearance + clawdExtraClearance + 20.dp
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(24.dp)
                                ) {
                                    items(
                                        items = vm.messages,
                                        key = { it.id },
                                        contentType = { it.role }
                                    ) { message ->
                                        ChatMessageItem(
                                            message = message,
                                            canRegenerate = message.id == regeneratableMessageId,
                                            canRetry = message.id == retryableMessageId,
                                            canFork = !vm.isChatLoading && !message.isStreaming && !message.isError,
                                            highlighted = message.id == highlightedMessageId,
                                            billingCurrency = billingCurrency,
                                            customBillingRows = customBillingRows,
                                            onRetry = { vm.retryMessage(message.id) },
                                            onRegenerate = { vm.regenerateMessage(message.id) },
                                            onFork = { vm.forkConversationFromMessage(message.id) },
                                            onCancelIllustration = { vm.cancelChatIllustration(message.id) },
                                            onRetryIllustration = { vm.retryChatIllustration(message.id) },
                                            onSaveIllustration = { vm.saveChatIllustration(message.id) },
                                            onEditResend = {
                                                val index = vm.messages.indexOfFirst { it.id == message.id }
                                                val removedAfter = (vm.messages.size - index - 1).coerceAtLeast(0)
                                                if (removedAfter > 0) pendingEditResend = message
                                                else {
                                                    vm.editUserMessage(message.id)
                                                    composerFocusRequester.requestFocus()
                                                }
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
                                            onSaveFile = { file ->
                                                pendingFileExport = file
                                                fileExportLauncher.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                                                    addCategory(Intent.CATEGORY_OPENABLE)
                                                    type = file.mimeType
                                                    putExtra(Intent.EXTRA_TITLE, file.name)
                                                })
                                            },
                                            onStreamingTextAdvanced = { streamScrollSignals.tryEmit(Unit) },
                                            onDetailsExpanded = {
                                                autoFollow = false
                                                val index = vm.messages.indexOfFirst { it.id == message.id }
                                                if (index >= 0) scope.launch {
                                                    listState.revealConversationDetails(
                                                        index,
                                                        with(density) { (composerHeight + clawdExtraClearance + 16.dp).toPx() }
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
                    autoFollow = false
                    scope.launch {
                        listState.animateScrollToItem(target)
                        highlightedMessageId = messageId
                    }
                },
                modifier = Modifier.matchParentSize()
            )
            ConversationReadingVeil(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(composerHeight + 28.dp)
            )
            ChatBottomOverlay(
                vm = vm,
                composerFocusRequester = composerFocusRequester,
                onComposerHeightPx = { composerHeightPx = it },
                onAutoFollow = { autoFollow = true },
                onShowSwitcher = { showSwitcher = true },
                onShowIllustrationService = { showIllustrationService = true },
                onShowContextDialog = { showContextDialog = true },
                onPickImages = {
                    chatImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onPickDocument = { chatDocumentPicker.launch(com.adong.adchat.data.DocumentImport.mimeTypes) },
                onFocusChange = { composerFocused = it },
                onSurfaceBounds = { formAnchorState.value = it },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            )
            // Isolate Clawd's fast-changing scroll/streaming/anchor reads from ChatScreen's root scope.
            ChatClawdLayer(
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
                loading = vm.isChatLoading,
                onClick = { autoFollow = true; scope.launch { listState.animateScrollToItem(vm.messages.size) } },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = composerHeight + clawdExtraClearance + 10.dp),
                fadeMillisIn = 220,
                fadeMillisOut = 220
            )
        }
    }
    pendingEditResend?.let { candidate ->
        val index = vm.messages.indexOfFirst { it.id == candidate.id }
        val removedAfter = (vm.messages.size - index - 1).coerceAtLeast(0)
        // 三个后果都要摆出来：后续消息没了、图片会一起载回、输入框当前草稿被替换。
        val images = candidate.attachments.size
        AdConfirmDialog(
            title = "编辑重发？",
            message = buildString {
                append("这条消息之后的 $removedAfter 条对话会被移除（本地记录不保留）。")
                if (images > 0) append("其中的 $images 张图片会和正文一起载回输入框。")
                append("输入框当前的草稿会被这条消息的原文替换。")
            },
            confirmLabel = "编辑重发",
            dismissLabel = "取消",
            icon = Icons.Rounded.Edit,
            onConfirm = {
                pendingEditResend = null
                vm.editUserMessage(candidate.id)
                composerFocusRequester.requestFocus()
            },
            onDismiss = { pendingEditResend = null }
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
        val limits = vm.chatProfile.modelContexts[contextModel.trim()]
        ModelContextDialog(
            model = contextModel,
            initial = limits,
            onDismiss = { showContextDialog = false },
            onApply = { applied ->
                showContextDialog = false
                vm.setModelContextLimits(vm.chatProfile.id, contextModel, applied)
            }
        )
    }
}

/** 输入框上的 Clawd 层由 ui/clawd/ClawdHost.kt 接管：原生 Compose 宿主。 */

private val WHITESPACE_COLLAPSE_REGEX = Regex("\\s+")
private val CODE_LANGUAGE_REGEX = Regex("[A-Za-z0-9_+.#-]{1,20}")
private val MARKDOWN_HEADING_REGEX = Regex("""^#{1,6}\s+.*""")
private val INLINE_MARKDOWN_TOKENS = LEGACY_STAR_NAME_MARKS + listOf("***", "**", "__", "~~", "`", "*", "_")
private val INLINE_EMPHASIS_TOKENS = setOf("*", "_")

internal fun quoteReplySnippet(content: String): String {
    val cleaned = stripNameMarks(content).replace(WHITESPACE_COLLAPSE_REGEX, " ").trim()
    val limit = 96
    return if (cleaned.length > limit) "${cleaned.take(limit)}…" else cleaned
}

/**
 * Isolates per-keystroke draft & context-usage state reads from ChatScreen's root scope so typing
 * never recomposes the message list, header, or empty state.
 */
@Composable
private fun ChatBottomOverlay(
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
        generating = vm.isChatLoading,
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
    onSwitchModel: () -> Unit,
    hasMessages: Boolean,
    canExportMarkdown: Boolean,
    onSearch: () -> Unit,
    onExportMarkdown: () -> Unit
) {
    var showActions by remember(vm.activeConversationId) { mutableStateOf(false) }
    val canShowActions = hasMessages || canExportMarkdown
    val headerTitle by remember(vm) {
        derivedStateOf {
            if (vm.messages.isEmpty()) "Aster"
            else vm.conversations.firstOrNull { it.id == vm.activeConversationId }?.title ?: "对话"
        }
    }
    ConversationHeader(
        title = headerTitle,
        model = vm.chatProfile.chatModel.ifBlank { "选择对话模型" },
        onOpenDrawer = onOpenDrawer, onModelClick = onSwitchModel
    ) {
        val motionEnabled = LocalAsterMotionEnabled.current
        AnimatedVisibility(
            visible = canShowActions,
            enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) else EnterTransition.None,
            exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) else ExitTransition.None
        ) {
            AsterIconButton(Icons.Rounded.MoreHoriz, "对话操作", { showActions = true })
        }
        AsterIconButton(Icons.Outlined.AddComment, "新建对话", { vm.newConversation() }, enabled = !vm.isChatLoading)
    }
    if (showActions && canShowActions) AdActionSheet(
        title = "对话操作", subtitle = "当前对话",
        actions = buildList {
            if (hasMessages) add(
                AdActionOption("search", "会话内查找", "在当前对话中查找关键词并定位", icon = Icons.Rounded.Search)
            )
            if (canExportMarkdown) add(
                AdActionOption("export_md", "导出为 Markdown", "保存包含思考过程与参考来源的完整问答记录", icon = Icons.Rounded.FileDownload)
            )
        },
        onAction = {
            showActions = false
            when (it.id) {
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
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var searchFocused by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            withFrameNanos { }
            focusRequester.requestFocus()
            keyboard?.show()
        } else if (searchFocused) {
            focusManager.clearFocus()
            keyboard?.hide()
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
                Text(
                    "${matchIndex + 1}/$matchCount",
                    color = MutedInk,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"
                    )
                )
                AsterIconButton(Icons.Rounded.ArrowUpward, "上一条命中", onPrevious, enabled = matchCount > 0)
                AsterIconButton(Icons.Rounded.ArrowDownward, "下一条命中", onNext, enabled = matchCount > 0)
                AsterIconButton(Icons.Rounded.Close, "关闭查找", onClose)
            }
        }
    }
}

@Composable
internal fun EmptyChat(
    model: String,
    onConfigure: () -> Unit,
    modifier: Modifier = Modifier,
    onStart: (String) -> Unit = {},
    compact: Boolean = false,
    userName: String = "",
    draftTextProvider: () -> String = { "" },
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
    val greetingText = emptyChatGreeting(hourOfDay, roll)

    val topInset by androidx.compose.animation.core.animateDpAsState(
        if (compact) 16.dp else 44.dp,
        AsterSpring.motion(motionEnabled) { AsterSpring.editorial() },
        label = "welcome-inset"
    )
    val stageGap by androidx.compose.animation.core.animateDpAsState(
        if (compact) 10.dp else 16.dp,
        AsterSpring.motion(motionEnabled) { AsterSpring.editorial() },
        label = "welcome-stage-gap"
    )
    Box(modifier, contentAlignment = Alignment.TopStart) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = topInset),
            horizontalAlignment = Alignment.Start
        ) {
            ClawdGreetingMascotStage(
                band = band,
                roll = roll,
                hasModel = hasModel,
                compact = compact,
                userName = userName,
                draftTextProvider = draftTextProvider,
                controller = greetingController,
                onCycleGreeting = { roll = if (roll == Int.MAX_VALUE) 0 else roll + 1 },
                onSubtitleChanged = { subtitle = it },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(stageGap))
            Box(
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClickLabel = "换一句问候语",
                    onClick = rememberAsterClick({
                        roll = if (roll == Int.MAX_VALUE) 0 else roll + 1
                        greetingController.notifyGreetingTapped()
                    })
                )
            ) {
                AnimatedContent(
                    targetState = greetingText,
                    transitionSpec = {
                        if (motionEnabled) {
                            (fadeIn(AsterSpring.editorial()) + slideInVertically(AsterSpring.editorial()) { it / 4 }) togetherWith
                                fadeOut(AsterSpring.fadeOutSpec())
                        } else {
                            fadeIn(snap()) togetherWith fadeOut(snap())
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
                        targetState = subtitle,
                        transitionSpec = {
                            if (motionEnabled) {
                                fadeIn(AsterSpring.editorial()) togetherWith fadeOut(AsterSpring.fadeOutSpec())
                            } else {
                                fadeIn(snap()) togetherWith fadeOut(snap())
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
                        Spacer(Modifier.height(26.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        }
                    }
                }
            }
            if (!hasModel) {
                Spacer(Modifier.height(20.dp))
                AsterPillButton(
                    text = "连接第一个模型",
                    icon = Icons.Rounded.Hub,
                    primary = true,
                    onClick = onConfigure
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatMessageItem(
    message: ChatMessage,
    canRegenerate: Boolean,
    canRetry: Boolean,
    canFork: Boolean,
    highlighted: Boolean = false,
    billingCurrency: String = com.adong.adchat.data.BILLING_CURRENCY_CNY,
    customBillingRows: List<com.adong.adchat.data.CustomBillingRow> = emptyList(),
    onRetry: () -> Unit,
    onRegenerate: () -> Unit,
    onFork: () -> Unit,
    onSaveFile: (ChatFileAttachment) -> Unit,
    onStreamingTextAdvanced: () -> Unit,
    onDetailsExpanded: () -> Unit,
    onEditResend: () -> Unit = {},
    onConfigureContext: () -> Unit = {},
    onQuoteReply: () -> Unit = {},
    onCancelIllustration: () -> Unit = {},
    onRetryIllustration: () -> Unit = {},
    onSaveIllustration: () -> Unit = {},
    modifier: Modifier = Modifier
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
    Row(
        modifier
            .fillMaxWidth()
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
        val messageWidth = if (user) {
            Modifier.widthIn(max = 520.dp)
        } else {
            Modifier.weight(1f).widthIn(max = 680.dp)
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
                    ConversationMessageAction(Icons.Rounded.Edit, "编辑重发", onEditResend)
                    if (canFork) ConversationMessageAction(Icons.AutoMirrored.Rounded.CallSplit, "分叉", onFork)
                }
            } else {
                if (!waitingForFirstToken) {
                    ConversationAuthor(error = message.isError)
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
                            "未收到有效回复；服务端处理与计费以供应商记录为准",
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
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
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
                            if (canFork) ConversationMessageAction(Icons.AutoMirrored.Rounded.CallSplit, "分叉", onFork)
                            if (message.profileName.isNotBlank() || message.usage != null) {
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
                                RequestTransparencyPanel(message)
                                if (message.previousContent.isNotBlank()) {
                                    var showPrevious by remember(message.id) { mutableStateOf(false) }
                                    ConversationMessageAction(
                                        Icons.Rounded.History, if (showPrevious) "收起上一版" else "查看上一版",
                                        { showPrevious = !showPrevious }, accent = showPrevious
                                    )
                                    AnimatedVisibility(
                                        visible = showPrevious,
                                        enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                                        exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                                    ) {
                                        Surface(
                                            color = SurfaceInset.copy(alpha = .7f), contentColor = Ink,
                                            shape = AsterShape.control,
                                            modifier = Modifier.fillMaxWidth().padding(top = 7.dp)
                                        ) {
                                            Text(
                                                message.previousContent,
                                                Modifier.padding(11.dp),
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

@Composable
private fun StreamRecoveryStatus(
    recovering: Boolean,
    streaming: Boolean,
    interrupted: Boolean,
    stopped: Boolean,
    count: Int
) {
    val label = when {
        recovering -> "连接波动，正在安全续传（$count/1）"
        interrupted || stopped -> "已尝试安全续传 $count 次"
        streaming -> "连接已恢复，继续生成中"
        else -> "已自动续传 $count 次"
    }
    Row(
        Modifier.padding(top = 6.dp, start = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (recovering) {
            AsterLoadingIndicator(size = 13.dp, tint = Accent)
        } else {
            Icon(Icons.Rounded.Sync, null, Modifier.size(14.dp), tint = MutedInk)
        }
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            color = if (recovering) Accent else MutedInk,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ToolActivitySummary(activities: List<ChatToolActivity>) {
    var expanded by remember { mutableStateOf(false) }
    val latest = activities.last()
    val waiting = latest.name == ASK_USER_TOOL && latest.status == TOOL_STATUS_RUNNING
    val runningActivity = activities.lastOrNull { it.status == TOOL_STATUS_RUNNING }
    val running = !waiting && runningActivity != null
    val failedActivity = activities.lastOrNull { it.status == TOOL_STATUS_FAILED }
    val failed = !waiting && !running && failedActivity != null
    val expandable = activities.size > 1
    val label = when {
        waiting -> "请从下方选项中选择"
        running -> runningActivity!!.label
        failed -> failedActivity!!.label
        activities.size == 1 -> latest.label
        else -> "已完成 ${activities.size} 项工具操作"
    }
    val textColor = when {
        waiting -> Sage
        failed -> Danger
        else -> MutedInk
    }
    val motionEnabled = LocalAsterMotionEnabled.current
    val chevronRotation by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.jelly() },
        label = "tool-chevron"
    )
    val interactionSource = remember { MutableInteractionSource() }
    val guideColor = Hairline
    val iconState = when {
        waiting -> "waiting"
        running -> "running"
        failed -> "failed"
        else -> "completed"
    }

    // 调用中与完成态完全统一：零外框、零胶囊背景盒，与思考面板同构；展开时以 drawBehind 绘制左侧 1.5dp 导引线。
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(
            modifier = Modifier
                .heightIn(min = 44.dp)
                .clip(AsterShape.icon)
                .clickable(
                    enabled = expandable,
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = rememberAsterClick({ expanded = !expanded }, expandable)
                )
                .appleSpringPressable(pressedScale = 0.96f, enabled = expandable, enableHaptics = false, interactionSource = interactionSource)
                .padding(vertical = 8.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.animation.AnimatedContent(
                targetState = iconState,
                transitionSpec = {
                    if (motionEnabled) {
                        (fadeIn(AsterSpring.editorial()) + androidx.compose.animation.scaleIn(AsterSpring.jelly(), initialScale = 0.72f)) togetherWith
                            (fadeOut(AsterSpring.fadeOutSpec()) + androidx.compose.animation.scaleOut(AsterSpring.snappy(), targetScale = 0.72f))
                    } else {
                        fadeIn(androidx.compose.animation.core.snap()) togetherWith fadeOut(androidx.compose.animation.core.snap())
                    }
                },
                label = "tool-status-icon"
            ) { state ->
                when (state) {
                    "waiting" -> Icon(Icons.AutoMirrored.Rounded.HelpOutline, null, Modifier.size(15.dp), tint = Sage)
                    "running" -> AsterLoadingIndicator(size = 14.dp, tint = Accent)
                    "failed" -> Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(15.dp), tint = Danger)
                    else -> Icon(Icons.Rounded.CheckCircle, null, Modifier.size(15.dp), tint = Sage.copy(alpha = 0.85f))
                }
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp
                ),
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .then(if (running) Modifier.claudeStreamingPulse() else Modifier)
            )
            if (expandable) {
                Spacer(Modifier.width(3.dp))
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = if (expanded) "收起工具详情" else "展开工具详情",
                    modifier = Modifier.size(16.dp).graphicsLayer {
                        rotationZ = if (motionEnabled) chevronRotation else if (expanded) 90f else 0f
                    },
                    tint = MutedInk.copy(alpha = 0.72f)
                )
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(expandFrom = Alignment.Top, animationSpec = AsterSpring.spatial()) else EnterTransition.None,
            exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(shrinkTowards = Alignment.Top, animationSpec = AsterSpring.snappy()) else ExitTransition.None
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, start = 4.dp, bottom = 4.dp)
                    .drawBehind {
                        val barW = 1.5.dp.toPx()
                        drawRoundRect(
                            color = guideColor,
                            topLeft = Offset.Zero,
                            size = androidx.compose.ui.geometry.Size(barW, size.height),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 2f, barW / 2f)
                        )
                    }
                    .padding(start = 13.5.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                activities.forEach { activity ->
                    val itemRunning = activity.status == TOOL_STATUS_RUNNING
                    val itemFailed = activity.status == TOOL_STATUS_FAILED
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        when {
                            itemRunning -> AsterLoadingIndicator(size = 13.dp, tint = Accent)
                            itemFailed -> Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(14.dp), tint = Danger)
                            else -> Icon(
                                if (activity.name in setOf("web_search", DELEGATED_WEB_SEARCH_TOOL, FETCH_WEB_TOOL)) {
                                    Icons.Rounded.TravelExplore
                                } else {
                                    Icons.Rounded.Description
                                },
                                null,
                                Modifier.size(14.dp),
                                tint = MutedInk
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = activity.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (itemFailed) Danger else MutedInk,
                            modifier = if (itemRunning) Modifier.claudeStreamingPulse() else Modifier
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GeneratedFilesPanel(files: List<ChatFileAttachment>, onSaveFile: (ChatFileAttachment) -> Unit) {
    val dark = LocalThemeDark.current
    val svgBg = if (dark) "#232320" else "#FFFDFA"
    val svgFg = if (dark) "#F0EFEA" else "#141413"
    Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        files.forEach { file ->
            if (file.mimeType.substringBefore(';') == "text/html") {
                HtmlArtifactCard(code = file.content, filename = file.name)
                return@forEach
            }
            if (file.mimeType.substringBefore(';') == "image/svg+xml") {
                // SVG 不是完整 HTML：包一层自适应浅/深主题纸面壳再交给 HtmlArtifactCard。
                HtmlArtifactCard(
                    code = "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><style>html,body{margin:0;padding:8px;background:$svgBg;color:$svgFg;display:flex;justify-content:center}svg{max-width:100%;height:auto}</style></head><body>" +
                        file.content + "</body></html>",
                    filename = file.name
                )
                return@forEach
            }
            Surface(
                color = Surface,
                shape = AsterShape.content,
                border = BorderStroke(1.dp, Hairline.copy(alpha = .8f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).clip(AsterShape.icon).background(AccentSoft), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Description, null, Modifier.size(18.dp), tint = AccentInk)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(file.name, style = MaterialTheme.typography.labelLarge, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(formatFileSize(file.sizeBytes), style = MaterialTheme.typography.labelSmall, color = MutedInk)
                    }
                    Spacer(Modifier.width(8.dp))
                    AsterPillButton(
                        text = "下载",
                        icon = Icons.Rounded.Download,
                        compact = true,
                        onClick = { onSaveFile(file) }
                    )
                }
            }
        }
    }
}

@Composable
private fun CitationPanel(citations: List<ChatCitation>) {
    val confirmLink = LocalConfirmLink.current ?: NoopConfirmLink
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Public, null, Modifier.size(13.dp), tint = MutedInk.copy(alpha = 0.78f))
            Spacer(Modifier.width(5.dp))
            Text("参考来源 · ${citations.size}", style = MaterialTheme.typography.labelMedium, color = MutedInk)
        }
        Spacer(Modifier.height(7.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            citations.forEachIndexed { index, citation ->
                val interaction = remember(citation.url) { MutableInteractionSource() }
                val domain = remember(citation.url) {
                    runCatching { URI(citation.url).host.orEmpty().removePrefix("www.") }.getOrDefault("")
                }
                Surface(
                    onClick = rememberAsterClick({ confirmLink(citation.url) }),
                    interactionSource = interaction,
                    color = Surface,
                    contentColor = Ink,
                    border = BorderStroke(0.8.dp, Hairline),
                    shape = AsterShape.control,
                    modifier = Modifier.appleSpringPressable(pressedScale = 0.96f, enableHaptics = false, interactionSource = interaction)
                ) {
                    Row(
                        Modifier
                            .widthIn(min = 148.dp, max = 252.dp)
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(20.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(AccentSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "${index + 1}",
                                color = AccentInk,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                citation.title,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (domain.isNotBlank()) {
                                Text(
                                    domain,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = MutedInk.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(13.5.dp), tint = MutedInk.copy(alpha = 0.72f))
                    }
                }
            }
        }
    }
}

private fun formatFileSize(bytes: Int): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
}

@Composable
internal fun TokenUsagePanel(
    usage: com.adong.adchat.data.TokenUsage,
    model: String = "",
    billingCurrency: String = com.adong.adchat.data.BILLING_CURRENCY_CNY,
    customBillingRows: List<com.adong.adchat.data.CustomBillingRow> = emptyList()
) {
    var expanded by remember { mutableStateOf(false) }
    val hitPercent = (usage.cacheHitRate * 100).toInt().coerceIn(0, 100)
    val hasCache = usage.cachedTokens > 0
    val hasCacheWrite = usage.cacheWriteTokens > 0
    val waitingForReuse = usage.cacheRequested && !hasCache && !hasCacheWrite
    val costEstimate = remember(model, usage, billingCurrency, customBillingRows) {
        if (model.isBlank()) null
        else com.adong.adchat.data.OfficialModelPrices.estimateSingleMessage(model, usage, billingCurrency, customBillingRows)
    }
    val costLabel = remember(costEstimate, billingCurrency) {
        costEstimate?.let {
            com.adong.adchat.data.OfficialModelPrices.formatCost(
                it.lowIn(billingCurrency),
                it.highIn(billingCurrency),
                billingCurrency
            )
        }
    }
    val accentColor = when {
        hasCache -> Sage
        hasCacheWrite || (waitingForReuse && usage.cacheEligible) -> AccentInk
        else -> MutedInk
    }
    val motionEnabled = LocalAsterMotionEnabled.current
    val panelInteraction = remember { MutableInteractionSource() }
    val chevronRotation by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.jelly() },
        label = "token-usage-chevron"
    )
    val title = when {
        hasCache -> "缓存命中 $hitPercent%"
        hasCacheWrite -> "已写入缓存 ${formatTokens(usage.cacheWriteTokens)}"
        waitingForReuse && !usage.cacheEligible -> "上下文较短，暂不使用缓存"
        waitingForReuse -> "已提交，下次请求可复用"
        else -> "本次未启用缓存"
    }
    val summary = buildString {
        if (hasCache) {
            append("${formatTokens(usage.cachedTokens)} / ${formatTokens(usage.inputTokens)}")
        } else {
            append("输入 ${formatTokens(usage.inputTokens)}")
        }
        if (costLabel != null) {
            append(" · ")
            append(costLabel)
        }
    }
    // 结果态退到描边线：命中与否靠图标和文字的颜色区分，不再发一整块色块
    // 和过程态、异常态争视觉权重。
    Surface(
        onClick = rememberAsterClick({ expanded = !expanded }),
        interactionSource = panelInteraction,
        color = SurfaceInset.copy(alpha = 0.55f),
        contentColor = Ink,
        shape = AsterShape.control,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .appleSpringPressable(pressedScale = 0.985f, enableHaptics = false, interactionSource = panelInteraction)
    ) {
        Column(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    when {
                        hasCache -> Icons.Rounded.Bolt
                        hasCacheWrite -> Icons.Rounded.Save
                        waitingForReuse -> Icons.Rounded.HourglassTop
                        else -> Icons.Rounded.DataUsage
                    },
                    null,
                    tint = accentColor,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(7.dp))
                Text(title, color = accentColor, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Text(summary, color = MutedInk, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.Rounded.ExpandMore,
                    null,
                    tint = MutedInk,
                    modifier = Modifier.size(17.dp).graphicsLayer {
                        rotationZ = if (motionEnabled) chevronRotation else if (expanded) 180f else 0f
                    }
                )
            }
            if (hasCache || hasCacheWrite) {
                Spacer(Modifier.height(7.dp))
                AsterProgressBar(
                    progress = (if (hasCache) usage.cacheHitRate else usage.cacheWriteTokens.toFloat() / usage.inputTokens.coerceAtLeast(1)).coerceIn(0f, 1f),
                    height = 4.dp,
                    color = if (hasCache) Sage else Accent,
                    trackColor = if (hasCache) Sage.copy(alpha = 0.16f) else Accent.copy(alpha = 0.18f)
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
            ) {
                Column(Modifier.padding(top = 9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    UsageLine(
                        "来源",
                        if (usage.providerUsageReported) "服务端返回" else "未完整报告",
                        if (usage.totalTokens > 0) "合计 ${formatTokens(usage.totalTokens)}" else null
                    )
                    UsageLine("输入", formatTokens(usage.inputTokens), "未缓存 ${formatTokens(usage.uncachedInputTokens)}")
                    UsageLine("缓存", formatTokens(usage.cachedTokens), if (hitPercent > 0) "命中 $hitPercent%" else "尚未命中")
                    if (usage.cacheWriteTokens > 0) {
                        UsageLine("写入", formatTokens(usage.cacheWriteTokens), "来自服务端")
                    } else if (waitingForReuse) {
                        UsageLine("状态", if (usage.cacheEligible) "等待复用" else "暂不使用缓存", null)
                    }
                    UsageLine("输出", formatTokens(usage.outputTokens), usage.reasoningTokens.takeIf { it > 0 }?.let { "推理 ${formatTokens(it)}" })
                    if (costLabel != null) {
                        UsageLine(
                            "本轮费用",
                            costLabel,
                            if (costEstimate?.customOverride == true) "自定义计费表" else "官方标准价估算"
                        )
                    }
                    if (usage.timeToFirstTokenMs != null || usage.durationMs != null) {
                        UsageLine(
                            "速度",
                            usage.timeToFirstTokenMs?.let { "首字 ${formatDuration(it)}" } ?: "首字 -",
                            usage.durationMs?.let { "总用时 ${formatDuration(it)}" } ?: "总用时 -"
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RequestTransparencyPanel(message: ChatMessage) {
    val (icon, tint, status) = when {
        message.isError -> Triple(Icons.Rounded.ErrorOutline, Danger, "请求未成功")
        message.isStopped -> Triple(Icons.Rounded.StopCircle, MutedInk, "已停止 · 已保留已生成内容")
        message.isInterrupted -> Triple(Icons.Rounded.CloudOff, Accent, "流中断 · 未确认完整结束")
        message.isStreaming -> Triple(Icons.Rounded.AutoAwesome, Accent, "正在生成")
        else -> Triple(Icons.Rounded.CheckCircle, Sage, "已完成")
    }
    Surface(
        color = SurfaceInset.copy(alpha = 0.55f),
        contentColor = Ink,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
    ) {
        Column(Modifier.padding(horizontal = 11.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(16.dp), tint = tint)
                Spacer(Modifier.width(7.dp))
                Text("本轮请求", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.width(8.dp))
                Text(status, color = tint, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
            }
            if (message.profileName.isNotBlank()) {
                RequestDetailLine("服务配置", message.profileName)
            }
            if (message.model.isNotBlank()) {
                RequestDetailLine("模型", message.model)
            }
            if (message.requestProtocol.isNotBlank()) {
                RequestDetailLine("协议", message.requestProtocol)
            }
            if (message.reasoningEffort.isNotBlank()) {
                RequestDetailLine("思考强度", message.reasoningEffort)
            }
            val requestOptions = buildList {
                if (message.requestWebSearchEnabled == true) add("联网搜索")
                if (message.requestFileCreationEnabled == true) add("创建文件")
                if (message.xSearchEnabled == true) add("X 搜索")
            }
            if (requestOptions.isNotEmpty()) {
                RequestDetailLine("请求选项", requestOptions.joinToString(" · "))
            }
            if (message.delegatedSearchProfileName.isNotBlank() || message.delegatedSearchModel.isNotBlank()) {
                RequestDetailLine(
                    "搜索委托",
                    listOf(message.delegatedSearchProfileName, message.delegatedSearchModel)
                        .filter(String::isNotBlank).joinToString(" · ")
                )
            }
            val usage = message.usage
            if (usage == null) {
                RequestDetailLine("Token 用量", if (message.isError || message.isInterrupted) "没有可用数据" else "服务端未返回")
            } else {
                val knownTotal = usage.totalTokens.takeIf { it > 0 }
                    ?: (usage.inputTokens + usage.outputTokens).takeIf { it > 0 }
                val usageSummary = buildString {
                    if (usage.providerUsageReported) append("服务端计数 · ") else append("部分数据 · ")
                    append("输入 ${formatTokens(usage.inputTokens)} · 输出 ${formatTokens(usage.outputTokens)}")
                    knownTotal?.let { append(" · 合计 ${formatTokens(it)}") }
                }
                RequestDetailLine("Token 用量", usageSummary)
            }
        }
    }
}

@Composable
private fun RequestDetailLine(label: String, value: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(label, color = MutedInk, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(64.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            value,
            color = Ink,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun UsageLine(label: String, value: String, detail: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = MutedInk, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        detail?.let { Spacer(Modifier.width(8.dp)); Text(it, color = MutedInk, style = MaterialTheme.typography.labelSmall) }
    }
}

private fun formatTokens(value: Int): String = when {
    value >= 1_000_000 -> String.format(Locale.ROOT, "%.2fM", value / 1_000_000f)
    value >= 1_000 -> String.format(Locale.ROOT, "%.1fK", value / 1_000f)
    else -> value.toString()
}

private fun formatDuration(ms: Long): String = if (ms < 1_000) "${ms}ms" else String.format(Locale.ROOT, "%.2fs", ms / 1_000f)

private data class BufferedStreamingText(
    val text: String,
    val animating: Boolean
)

@Composable
private fun rememberBufferedStreamingText(
    messageId: Long,
    content: String,
    streaming: Boolean,
    onAdvanced: () -> Unit
): BufferedStreamingText {
    val motionEnabled = LocalAsterMotionEnabled.current
    if (!motionEnabled) {
        LaunchedEffect(messageId, content, streaming) { if (streaming) onAdvanced() }
        return BufferedStreamingText(text = content, animating = streaming)
    }
    val latestContent by rememberUpdatedState(content)
    val latestOnAdvanced by rememberUpdatedState(onAdvanced)
    var displayed by remember(messageId) { mutableStateOf(if (streaming) "" else content) }
    var animating by remember(messageId) { mutableStateOf(streaming) }

    LaunchedEffect(messageId, streaming) {
        if (streaming) {
            animating = true
            var charBudget = 0f
            while (true) {
                var target = latestContent
                if (!target.startsWith(displayed)) {
                    displayed = target
                    charBudget = 0f
                    if (target.isNotEmpty()) latestOnAdvanced()
                }
                if (target.length <= displayed.length) {
                    // Suspend with zero frame wakeups while waiting for the next network token.
                    charBudget = 0f
                    snapshotFlow { latestContent }.first { it != displayed }
                    continue
                }
                var lastNanos = withFrameNanos { it }
                while (true) {
                    val now = withFrameNanos { it }
                    val dtSec = ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    lastNanos = now
                    target = latestContent
                    if (!target.startsWith(displayed)) {
                        displayed = target
                        charBudget = 0f
                        if (target.isNotEmpty()) latestOnAdvanced()
                        break
                    }
                    val backlog = target.length - displayed.length
                    if (backlog <= 0) break
                    charBudget += revealCharsPerSecond(backlog, displayed.lastOrNull()) * dtSec
                    val step = charBudget.toInt()
                    if (step > 0) {
                        charBudget -= step
                        val end = advanceCodePoints(target, displayed.length, step)
                        if (end != displayed.length) {
                            displayed = target.substring(0, end)
                            latestOnAdvanced()
                        }
                    }
                }
            }
        } else {
            val initialTarget = latestContent
            if (displayed == initialTarget) {
                animating = false
                return@LaunchedEffect
            }
            if (!initialTarget.startsWith(displayed)) {
                displayed = initialTarget
                animating = false
                return@LaunchedEffect
            }
            animating = true
            var charBudget = 0f
            var lastNanos = withFrameNanos { it }
            while (displayed != latestContent) {
                val now = withFrameNanos { it }
                val dtSec = ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = now
                val target = latestContent
                if (!target.startsWith(displayed)) {
                    displayed = target
                    break
                }
                val backlog = target.length - displayed.length
                if (backlog <= 0) break
                charBudget += maxOf(revealCharsPerSecond(backlog, null), 260f) * dtSec
                val step = charBudget.toInt().coerceAtLeast(1)
                charBudget = (charBudget - step).coerceAtLeast(0f)
                val end = advanceCodePoints(target, displayed.length, step)
                if (end == displayed.length) break
                displayed = target.substring(0, end)
                latestOnAdvanced()
            }
            displayed = latestContent
            animating = false
            latestOnAdvanced()
        }
    }

    return BufferedStreamingText(
        text = if (!streaming && !animating) content else displayed,
        animating = streaming || animating
    )
}

private fun revealCharsPerSecond(backlog: Int, lastChar: Char?): Float {
    val base = when {
        backlog > 300 -> 900f
        backlog > 140 -> 480f
        backlog > 60 -> 240f
        backlog > 24 -> 125f
        else -> 68f
    }
    if (backlog > 60) return base
    return when (lastChar) {
        '\n' -> base * 0.45f
        '。', '！', '？', '!', '?' -> base * 0.55f
        '，', '、', '；', '：' -> base * 0.75f
        else -> base
    }
}

private fun advanceCodePoints(text: String, start: Int, count: Int): Int {
    var cursor = start.coerceIn(0, text.length)
    repeat(count) {
        if (cursor >= text.length) return cursor
        cursor += Character.charCount(Character.codePointAt(text, cursor))
    }
    return cursor.coerceAtMost(text.length)
}

@Composable
private fun RichMessageText(
    messageId: Long,
    content: String,
    streaming: Boolean,
    error: Boolean,
    onStreamingTextAdvanced: () -> Unit
) {
    val buffered = rememberBufferedStreamingText(messageId, content, streaming, onStreamingTextAdvanced)
    val visibleContent = buffered.text
    val writing = buffered.animating

    if (writing && containsMarkdownTable(visibleContent)) {
        StructuredMessageText(content = visibleContent, streaming = true, error = error)
        return
    }
    if (writing && visibleContent.contains("```")) {
        StructuredMessageText(content = visibleContent, streaming = true, error = error)
        return
    }
    if (writing) {
        MarkdownTextBlock(raw = visibleContent, showCursor = true, error = error)
        return
    }
    StructuredMessageText(content = visibleContent, streaming = false, error = error)
}

internal fun splitFrozenFencePrefix(frozenPrefix: String): List<String> =
    if (frozenPrefix.isEmpty()) listOf("") else frozenPrefix.split("```")

internal fun splitStructuredMessageParts(content: String, streaming: Boolean): List<String> {
    val lastFence = if (streaming) content.lastIndexOf("```") else -1
    if (!streaming || lastFence < 0) return content.split("```")
    val frozenPrefix = content.substring(0, lastFence)
    val liveTail = content.substring(lastFence + 3)
    return splitFrozenFencePrefix(frozenPrefix) + liveTail
}

@Composable
internal fun StructuredMessageText(
    content: String,
    streaming: Boolean,
    error: Boolean,
    htmlScriptsAllowed: Boolean = true
) {
    LinkConfirm {
        val lastFence = remember(content, streaming) {
            if (streaming) content.lastIndexOf("```") else -1
        }
        val parts = if (!streaming || lastFence < 0) {
            remember(content) { content.split("```") }
        } else {
            val frozenPrefix = content.substring(0, lastFence)
            val frozenParts = remember(frozenPrefix) { splitFrozenFencePrefix(frozenPrefix) }
            val liveTail = content.substring(lastFence + 3)
            remember(frozenParts, liveTail) { frozenParts + liveTail }
        }
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            parts.forEachIndexed { index, raw ->
                if (raw.isBlank() && index != parts.lastIndex) return@forEachIndexed
                key(index) {
                    if (index % 2 == 1) {
                        val lines = raw.trim('\n').lines()
                        val language = lines.firstOrNull()?.takeIf { it.matches(CODE_LANGUAGE_REGEX) }
                        val code = if (language != null) lines.drop(1).joinToString("\n") else raw.trim('\n')
                        if (language?.lowercase() in setOf("html", "htm")) {
                            HtmlArtifactCard(
                                code = code,
                                ready = !streaming && index < parts.lastIndex,
                                allowScripts = htmlScriptsAllowed
                            )
                        } else if (language?.lowercase() == "mermaid") {
                            MermaidArtifactCard(
                                code = code,
                                ready = !streaming && index < parts.lastIndex
                            )
                        } else CodeBlock(
                            language = language,
                            code = if (streaming && index == parts.lastIndex) "$code  ▍" else code,
                            selectable = !streaming
                        )
                    } else {
                        MarkdownTextBlock(
                            raw = raw,
                            showCursor = streaming && index == parts.lastIndex,
                            error = error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeBlock(language: String?, code: String, selectable: Boolean) {
    val context = LocalContext.current
    var copied by remember(code) { mutableStateOf(false) }
    var softWrap by remember { mutableStateOf(false) }
    val totalLines = remember(code) { code.count { it == '\n' } + 1 }
    val collapsible = selectable && totalLines > 28
    var collapsed by remember(collapsible) { mutableStateOf(collapsible) }
    val displayedCode = remember(code, collapsed) {
        if (collapsed) code.lineSequence().take(20).joinToString("\n") + "\n…" else code
    }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1800)
            copied = false
        }
    }
    val motionEnabled = LocalAsterMotionEnabled.current
    Surface(
        color = SurfaceInset,
        contentColor = Ink,
        shape = AsterShape.content,
        border = BorderStroke(1.dp, Hairline),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (collapsible) Modifier.animateContentSize(AsterSpring.motion(motionEnabled) { AsterSpring.spatial() })
                else Modifier
            )
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    buildString {
                        append(language?.uppercase() ?: "CODE")
                        if (totalLines > 4) append(" · $totalLines 行")
                    },
                    color = MutedInk,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                val wrapInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = rememberAsterClick({ softWrap = !softWrap }),
                    interactionSource = wrapInteraction,
                    color = Color.Transparent,
                    contentColor = if (softWrap) AccentInk else MutedInk,
                    shape = AsterShape.icon,
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .appleSpringPressable(pressedScale = 0.93f, enableHaptics = false, interactionSource = wrapInteraction)
                ) {
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.WrapText, "自动换行", Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(if (softWrap) "已换行" else "换行", style = MaterialTheme.typography.labelSmall)
                    }
                }
                val copyInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = rememberAsterClick({
                        if (safeCopyText(context, "code", code)) {
                            copied = true
                        }
                    }),
                    interactionSource = copyInteraction,
                    color = Color.Transparent,
                    contentColor = if (copied) AccentInk else MutedInk,
                    shape = AsterShape.icon,
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .appleSpringPressable(pressedScale = 0.93f, enableHaptics = false, interactionSource = copyInteraction)
                ) {
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (copied) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                            "复制代码",
                            Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (copied) "已复制" else "复制",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
            val darkTheme = LocalThemeDark.current
            val highlightedCode = remember(displayedCode, language, darkTheme) {
                CodeSyntaxHighlighter.highlight(displayedCode, language, darkTheme)
            }
            val contentBlock: @Composable () -> Unit = {
                Text(
                    highlightedCode,
                    color = Ink,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    softWrap = softWrap,
                    modifier = Modifier
                        .then(if (softWrap) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState()))
                        .padding(start = 14.dp, end = 14.dp, bottom = if (collapsible) 4.dp else 14.dp, top = 4.dp)
                )
            }
            if (selectable) SelectionContainer { contentBlock() } else contentBlock()
            if (collapsible) {
                val expandInteraction = remember { MutableInteractionSource() }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .clickable(
                            interactionSource = expandInteraction,
                            indication = null,
                            onClick = rememberAsterClick({ collapsed = !collapsed })
                        )
                        .appleSpringPressable(pressedScale = 0.97f, enableHaptics = false, interactionSource = expandInteraction)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (collapsed) "展开全部 $totalLines 行代码" else "收起长代码",
                        color = AccentInk,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium)
                    )
                }
            }
        }
    }
}

internal data class MarkdownBlock(
    val kind: Int,
    val text: String,
    val level: Int = 0,
    val marker: String = "",
    val table: MarkdownTable? = null,
    val indentLevel: Int = 0,
    val ordered: Boolean = false
)

private const val MARKDOWN_SCENE_BREAK = 5
private const val MARKDOWN_HORIZONTAL_RULE = 6
private val MARKDOWN_QUOTE_PREFIX = Regex("""^\s*>\s?""")

private fun normalizeQuoteHeavyMarkdown(text: String): String {
    val lines = text.lines()
    val meaningful = lines.filter { it.isNotBlank() }
    if (meaningful.isEmpty()) return text
    val quoteCount = meaningful.count { MARKDOWN_QUOTE_PREFIX.containsMatchIn(it) }
    val quoteHeavy = quoteCount >= 3 && quoteCount * 10 >= meaningful.size * 6
    if (!quoteHeavy) return text
    return lines.joinToString("\n") { line ->
        if (MARKDOWN_QUOTE_PREFIX.containsMatchIn(line)) line.replaceFirst(MARKDOWN_QUOTE_PREFIX, "") else line
    }
}

internal fun parseMarkdownBlocks(text: String): List<MarkdownBlock> {
    val result = mutableListOf<MarkdownBlock>()
    val paragraph = StringBuilder()
    var lastParagraphSourceLine = ""
    val quote = StringBuilder()
    var lastQuoteSourceLine = ""
    fun flushParagraph() {
        if (paragraph.isNotBlank()) result += MarkdownBlock(0, paragraph.toString().trim())
        paragraph.clear()
        lastParagraphSourceLine = ""
    }
    fun flushQuote() {
        if (quote.isNotBlank()) result += MarkdownBlock(3, quote.toString().trim())
        quote.clear()
        lastQuoteSourceLine = ""
    }
    val lines = normalizeQuoteHeavyMarkdown(sanitizeDisplayText(text)).lines()
    var lineIndex = 0
    while (lineIndex < lines.size) {
        val tableMatch = parseMarkdownTableAt(lines, lineIndex)
        if (tableMatch != null) {
            flushParagraph()
            flushQuote()
            result += MarkdownBlock(kind = 4, text = "", table = tableMatch.table)
            lineIndex = tableMatch.nextLineIndex
            continue
        }

        val sourceLine = lines[lineIndex]
        val line = sourceLine.trimEnd()
        val listItem = parseListItemLine(sourceLine)
        when {
            line.isBlank() -> {
                flushParagraph()
                flushQuote()
            }
            isMarkdownHorizontalRule(line) -> {
                flushParagraph()
                flushQuote()
                result += MarkdownBlock(MARKDOWN_HORIZONTAL_RULE, "")
            }
            isSceneBreak(line) -> {
                flushParagraph()
                flushQuote()
                result += MarkdownBlock(MARKDOWN_SCENE_BREAK, "")
            }
            isChapterHeading(line.trim()) -> {
                flushParagraph()
                flushQuote()
                result += MarkdownBlock(1, line.trim(), level = 2)
            }
            line.trimStart().matches(MARKDOWN_HEADING_REGEX) -> {
                flushParagraph()
                flushQuote()
                val heading = line.trimStart()
                val level = heading.takeWhile { it == '#' }.length
                result += MarkdownBlock(1, heading.drop(level).trimStart(), level = level)
            }
            listItem != null -> {
                flushParagraph()
                flushQuote()
                result += MarkdownBlock(
                    kind = 2,
                    text = listItem.text,
                    marker = listItem.marker,
                    indentLevel = listItem.indentLevel,
                    ordered = listItem.ordered
                )
            }
            MARKDOWN_QUOTE_PREFIX.containsMatchIn(line) -> {
                flushParagraph()
                val stripped = line.replaceFirst(MARKDOWN_QUOTE_PREFIX, "")
                val quoteBody = stripped.trim()
                if (quoteBody.isEmpty()) {
                    flushQuote()
                } else {
                    if (quote.isNotEmpty() && shouldSplitProseLine(lastQuoteSourceLine, stripped)) {
                        quote.append('\n')
                        quote.append(quoteBody)
                    } else {
                        joinProseLine(quote, quoteBody)
                    }
                    lastQuoteSourceLine = stripped
                }
            }
            else -> {
                flushQuote()
                val trimmed = line.trim()
                if (paragraph.isNotEmpty() && shouldSplitProseLine(lastParagraphSourceLine, sourceLine)) {
                    flushParagraph()
                }
                joinProseLine(paragraph, trimmed)
                lastParagraphSourceLine = sourceLine
            }
        }
        lineIndex++
    }
    flushParagraph()
    flushQuote()
    return result
}

@Composable
private fun MarkdownTextBlock(raw: String, showCursor: Boolean, error: Boolean) {
    val pieces = remember(raw) { splitInlineImages(raw.replace("\r\n", "\n")) }
    Column(verticalArrangement = Arrangement.spacedBy(READING_BLOCK_GAP_DP.dp)) {
        pieces.forEachIndexed { pieceIndex, piece ->
            when (piece) {
                is InlinePiece.RemoteImage -> ChatRemoteImage(piece.url, piece.alt)
                is InlinePiece.PixivArtwork -> PixivArtworkPreview(piece.id, piece.pageUrl)
                is InlinePiece.Prose -> MarkdownProseBlock(
                    raw = piece.text,
                    showCursor = showCursor && pieceIndex == pieces.lastIndex,
                    error = error
                )
            }
        }
        if (showCursor && pieces.lastOrNull() !is InlinePiece.Prose) AsterWritingCursorLine(error)
    }
}

@Composable
private fun PixivArtworkPreview(id: String, pageUrl: String) {
    var preview by remember(id) { mutableStateOf<String?>(null) }
    var failed by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) {
        val found = withContext(Dispatchers.IO) { runCatching { fetchPixivPreviewUrl(id) }.getOrNull() }
        if (found != null) preview = found else failed = true
    }
    val confirm = LocalConfirmLink.current ?: NoopConfirmLink
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.width(280.dp).height(210.dp).clip(RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
            when {
                preview != null -> ChatRemoteImage(preview!!, "Pixiv $id", lockSlot = true)
                !failed -> Text("正在读取 Pixiv 预览…", color = MutedInk, style = MaterialTheme.typography.labelLarge)
            }
        }
        Text(
            pageUrl,
            color = NameInk,
            textDecoration = TextDecoration.Underline,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.clickable { confirm(pageUrl) }
        )
    }
}

private val LocalImageFrames = staticCompositionLocalOf<MutableMap<String, Pair<Int, Int>>> { mutableMapOf() }

private class ChatImageBoundsRef(var rect: Rect? = null)

@Composable
private fun ChatRemoteImage(url: String, alt: String, lockSlot: Boolean = false) {
    val context = LocalContext.current
    val frames = LocalImageFrames.current
    val known = remember(url) { frames[url] }
    var bytes by remember(url) { mutableStateOf<ByteArray?>(null) }
    var directFailed by remember(url) { mutableStateOf(false) }
    var downloadFailed by remember(url) { mutableStateOf(false) }
    var zoomed by remember(url) { mutableStateOf(false) }
    val boundsRef = remember(url) { ChatImageBoundsRef() }
    var zoomedOriginRect by remember(url) { mutableStateOf<Rect?>(null) }
    LaunchedEffect(url, directFailed) {
        if (!directFailed || bytes != null || downloadFailed) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) { runCatching { downloadChatImage(url) }.getOrNull() }
        if (loaded != null) bytes = loaded else downloadFailed = true
    }
    val shown = bytes ?: url
    val model = remember(context, shown, bytes == null) {
        val request = ImageRequest.Builder(context).data(shown).crossfade(false)
        if (bytes == null) chatImageHeaders(url).forEach { (name, value) -> request.addHeader(name, value) }
        request.build()
    }
    if (zoomed) ZoomedChatImage(model, alt.ifBlank { "图片" }, originRect = zoomedOriginRect) { zoomed = false }
    val fitted = known?.let { fittedImageDp(it.first, it.second, maxWidth = 440f, maxHeight = 480f) }
    val frame = when {
        lockSlot -> Modifier.fillMaxSize()
        fitted != null -> Modifier.size(fitted.first.dp, fitted.second.dp)
        else -> Modifier.width(280.dp).height(210.dp)
    }
    Box(frame.clip(RoundedCornerShape(14.dp)).onGloballyPositioned { boundsRef.rect = it.boundsInWindow() }) {
        when {
            bytes == null && directFailed && downloadFailed -> {
                val confirm = LocalConfirmLink.current ?: NoopConfirmLink
                Text(
                    url,
                    color = NameInk,
                    textDecoration = TextDecoration.Underline,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.align(Alignment.Center).padding(8.dp).clickable { confirm(url) }
                )
            }
            bytes == null && directFailed -> Text(
                "正在下载图片…",
                color = MutedInk,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.align(Alignment.Center)
            )
            else -> AsyncImage(
                model = model,
                contentDescription = alt.ifBlank { "图片" },
                modifier = Modifier.fillMaxSize().clickable {
                    zoomedOriginRect = boundsRef.rect
                    zoomed = true
                },
                contentScale = ContentScale.Fit,
                onSuccess = { state ->
                    if (url !in frames) {
                        val width = state.painter.intrinsicSize.width
                        val height = state.painter.intrinsicSize.height
                        if (width.isFinite() && height.isFinite() && width > 0f && height > 0f) {
                            frames[url] = width.toInt() to height.toInt()
                        }
                    }
                },
                onError = { if (bytes == null) directFailed = true }
            )
        }
    }
}

@Composable
private fun ZoomedChatImage(
    model: ImageRequest,
    description: String,
    originRect: Rect? = null,
    onDismiss: () -> Unit
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val scope = rememberCoroutineScope()
    val scaleAnim = remember { androidx.compose.animation.core.Animatable(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var dismissDragY by remember { mutableFloatStateOf(0f) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    val animatedDragY by androidx.compose.animation.core.animateFloatAsState(
        targetValue = dismissDragY,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.spatial() },
        label = "zoomed-image-drag-y"
    )
    var visible by remember { mutableStateOf(!motionEnabled) }
    var exiting by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    fun requestDismiss() {
        if (exiting) return
        if (!motionEnabled) { onDismiss(); return }
        exiting = true
        visible = false
        scope.launch { delay(155); onDismiss() }
    }
    val transform = rememberTransformableState { zoom, pan, _ ->
        val next = (scaleAnim.value * zoom).coerceIn(1f, 5f)
        scope.launch { scaleAnim.snapTo(next) }
        offset = if (next <= 1f) Offset.Zero else offset + pan
    }
    val morphProgress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (!motionEnabled) androidx.compose.animation.core.snap()
            else if (visible) AsterSpring.spatial() else tween(150, easing = AsterEase),
        label = "zoomed-image-morph"
    )
    val entryAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (!motionEnabled) androidx.compose.animation.core.snap()
            else if (visible) AsterSpring.editorial() else tween(140, easing = AsterEase),
        label = "zoomed-image-alpha"
    )
    val backdropBase = Night
    Dialog(
        onDismissRequest = ::requestDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        CompositionLocalProvider(
            LocalAsterPalette provides AsterPaletteDark,
            LocalThemeDark provides true
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { viewportSize = it }
                    .drawBehind {
                        val dragFade = 1f - (abs(animatedDragY) / 720f).coerceIn(0f, 0.55f)
                        val a = 0.94f * dragFade * (if (motionEnabled) entryAlpha.coerceIn(0f, 1f) else 1f)
                        drawRect(backdropBase.copy(alpha = a))
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                val target = if (scaleAnim.value > 1.05f) 1f else 2.4f
                                if (target == 1f) offset = Offset.Zero
                                scope.launch {
                                    if (motionEnabled) scaleAnim.animateTo(target, AsterSpring.spatial())
                                    else scaleAnim.snapTo(target)
                                }
                            },
                            onTap = { if (scaleAnim.value <= 1.02f) requestDismiss() }
                        )
                    }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (scaleAnim.value <= 1.02f && abs(dismissDragY) > 160f) requestDismiss()
                                else dismissDragY = 0f
                            },
                            onDragCancel = { dismissDragY = 0f }
                        ) { _, dragAmount ->
                            if (scaleAnim.value <= 1.02f) dismissDragY += dragAmount
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = model,
                    contentDescription = description,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().graphicsLayer {
                        val p = if (motionEnabled) morphProgress else 1f
                        val startScale = if (originRect != null && viewportSize.width > 0) {
                            (originRect.width / viewportSize.width.toFloat()).coerceIn(0.24f, 0.92f)
                        } else 0.88f
                        val startTx = if (originRect != null && viewportSize.width > 0) {
                            originRect.center.x - viewportSize.width * 0.5f
                        } else 0f
                        val startTy = if (originRect != null && viewportSize.height > 0) {
                            originRect.center.y - viewportSize.height * 0.5f
                        } else 0f
                        val heroScale = startScale + (1f - startScale) * p
                        val dragScale = 1f - (abs(animatedDragY) / 1800f).coerceIn(0f, 0.14f)
                        scaleX = scaleAnim.value * heroScale * dragScale
                        scaleY = scaleAnim.value * heroScale * dragScale
                        translationX = offset.x + startTx * (1f - p)
                        translationY = offset.y + animatedDragY + startTy * (1f - p)
                        alpha = if (motionEnabled) (entryAlpha * 1.15f).coerceIn(0f, 1f) else 1f
                    }.transformable(transform)
                )
                AsterPillButton(
                    text = "关闭",
                    compact = true,
                    onClick = ::requestDismiss,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(14.dp)
                        .graphicsLayer { alpha = if (motionEnabled) entryAlpha.coerceIn(0f, 1f) else 1f }
                )
            }
        }
    }
}

@Composable
private fun MarkdownProseBlock(raw: String, showCursor: Boolean, error: Boolean) {
    val cursorOnNewParagraph = showCursor && raw.substringAfterLast("\n\n").isBlank()
    val blocks = if (!showCursor) {
        remember(raw) { parseMarkdownBlocks(raw) }
    } else {
        val splitAt = raw.lastIndexOf("\n\n")
        val head = if (splitAt >= 0) raw.substring(0, splitAt) else ""
        val tail = if (splitAt >= 0) raw.substring(splitAt + 2) else raw
        val headBlocks = remember(head) { if (head.isBlank()) emptyList() else parseMarkdownBlocks(head) }
        val tailBlocks = remember(tail) { if (tail.isBlank()) emptyList() else parseMarkdownBlocks(tail) }
        remember(headBlocks, tailBlocks) { headBlocks + tailBlocks }
    }
    val bodyStyle = MaterialTheme.typography.bodyLarge
    Column {
        blocks.forEachIndexed { index, block ->
            val prev = blocks.getOrNull(index - 1)
            val topGap = when {
                index == 0 -> 0.dp
                block.kind == 1 -> when (block.level) {
                    1 -> 24.dp
                    2 -> 20.dp
                    3 -> 16.dp
                    else -> 12.dp
                }
                prev?.kind == 1 -> when (prev.level) {
                    1 -> 8.dp
                    2 -> 7.dp
                    else -> 5.dp
                }
                prev?.kind == 2 && block.kind == 2 -> READING_LIST_ITEM_GAP_DP.dp
                block.kind == MARKDOWN_SCENE_BREAK || prev?.kind == MARKDOWN_SCENE_BREAK ||
                    block.kind == MARKDOWN_HORIZONTAL_RULE || prev?.kind == MARKDOWN_HORIZONTAL_RULE -> 12.dp
                block.kind == 3 || prev?.kind == 3 -> 13.dp
                block.kind == 2 || prev?.kind == 2 -> READING_LIST_GROUP_GAP_DP.dp
                else -> READING_BLOCK_GAP_DP.dp
            }
            if (topGap > 0.dp) Spacer(Modifier.height(topGap))
            val hasCursor = showCursor && !cursorOnNewParagraph && index == blocks.lastIndex
            val streaming = hasCursor && !raw.endsWith('\n') && !raw.endsWith('\r')
            when (block.kind) {
                1 -> ReadableText(
                    text = inlineMarkdown(block.text, streaming = streaming),
                    style = when (block.level) {
                        1 -> bodyStyle.copy(
                            fontFamily = FontFamily.Serif,
                            fontSize = 21.sp,
                            lineHeight = 30.sp
                        )
                        2 -> bodyStyle.copy(
                            fontFamily = FontFamily.Serif,
                            fontSize = 18.5.sp,
                            lineHeight = 27.sp
                        )
                        3 -> bodyStyle.copy(fontSize = 16.5.sp, lineHeight = 25.sp)
                        else -> bodyStyle.copy(fontSize = 15.5.sp, lineHeight = 24.sp)
                    }.copy(fontWeight = FontWeight.SemiBold, lineBreak = LineBreak.Heading),
                    color = if (error) Danger else Ink.copy(alpha = if (block.level >= 4) 0.90f else 1f),
                    selectable = !hasCursor,
                    showWritingCursor = hasCursor,
                    error = error
                )
                2 -> MarkdownListRow(
                    marker = block.marker,
                    text = inlineMarkdown(block.text, streaming = streaming),
                    indentLevel = block.indentLevel,
                    ordered = block.ordered,
                    error = error,
                    selectable = !hasCursor,
                    showCursor = hasCursor
                )
                3 -> Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp).height(IntrinsicSize.Min)
                ) {
                    Box(
                        Modifier.width(2.5.dp).fillMaxHeight().clip(CircleShape)
                            .background(if (error) Danger.copy(alpha = 0.48f) else Accent.copy(alpha = 0.48f))
                    )
                    Spacer(Modifier.width(12.dp))
                    ReadableText(
                        inlineMarkdown(block.text, streaming = streaming),
                        bodyStyle,
                        if (error) Danger else Ink.copy(alpha = 0.80f),
                        selectable = !hasCursor,
                        showWritingCursor = hasCursor,
                        modifier = Modifier.weight(1f).padding(vertical = 2.dp),
                        error = error
                    )
                }
                4 -> block.table?.let {
                    MarkdownTableBlock(table = it, selectable = !hasCursor, error = error, streaming = streaming)
                    if (hasCursor) AsterWritingCursorLine(error)
                }
                MARKDOWN_SCENE_BREAK -> {
                    SceneBreak()
                    if (hasCursor) AsterWritingCursorLine(error)
                }
                MARKDOWN_HORIZONTAL_RULE -> {
                    HorizontalDivider(thickness = 0.8.dp, color = Hairline)
                    if (hasCursor) AsterWritingCursorLine(error)
                }
                else -> ReadableText(
                    inlineMarkdown(block.text, streaming = streaming),
                    bodyStyle,
                    if (error) Danger else Ink,
                    selectable = !hasCursor,
                    showWritingCursor = hasCursor,
                    error = error
                )
            }
        }
        if (showCursor && (blocks.isEmpty() || cursorOnNewParagraph)) {
            if (blocks.isNotEmpty()) Spacer(Modifier.height(READING_BLOCK_GAP_DP.dp))
            AsterWritingCursorLine(error)
        }
    }
}

@Composable
private fun SceneBreak() {
    Box(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            "•   •   •",
            // 场景分隔符是装饰，不承载语义，可以弱；但别弱到看不见。
            color = MutedInk.copy(alpha = .72f),
            style = MaterialTheme.typography.labelMedium,
            letterSpacing = 2.sp
        )
    }
}

@Composable
private fun MarkdownTableBlock(table: MarkdownTable, selectable: Boolean, error: Boolean, streaming: Boolean) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val naturalWidths = remember(table) { estimateTableColumnWidths(table) }
        val dividerWidth = (table.columnCount - 1).coerceAtLeast(0).dp
        val naturalTotal = naturalWidths.fold(dividerWidth) { total, width -> total + width }
        val widths = if (naturalTotal < maxWidth) {
            val extraPerColumn = (maxWidth - naturalTotal) / table.columnCount.coerceAtLeast(1)
            naturalWidths.map { it + extraPerColumn }
        } else {
            naturalWidths
        }
        val totalWidth = widths.fold(dividerWidth) { total, width -> total + width }
        val horizontallyScrollable = totalWidth > maxWidth

        Surface(
            color = Surface,
            contentColor = if (error) Danger else Ink,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(0.6.dp, if (error) Danger.copy(alpha = .24f) else Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (horizontallyScrollable) "左右滑动查看" else "${table.rows.size} 行 · ${table.columnCount} 列",
                        modifier = Modifier.weight(1f), color = MutedInk,
                        style = MaterialTheme.typography.labelSmall
                    )
                    var tableCopied by remember(table) { mutableStateOf(false) }
                    LaunchedEffect(tableCopied) {
                        if (tableCopied) {
                            kotlinx.coroutines.delay(1600)
                            tableCopied = false
                        }
                    }
                    if (horizontallyScrollable) {
                        Icon(
                            Icons.Rounded.SwapHoriz,
                            contentDescription = "左右滑动查看完整表格",
                            tint = AccentInk,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                    }
                    AsterIconButton(
                        icon = if (tableCopied) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                        contentDescription = if (tableCopied) "已复制表格" else "复制表格",
                        tint = if (tableCopied) AccentInk else MutedInk,
                        onClick = {
                            if (safeCopyText(context, "Aster 表格", markdownTableToTsv(table))) {
                                tableCopied = true
                            }
                        }
                    )
                }
                HorizontalDivider(color = Hairline)
                Column(
                    Modifier.horizontalScroll(scrollState).width(totalWidth)
                ) {
                    MarkdownTableRow(
                        cells = table.header,
                        widths = widths,
                        alignments = table.alignments,
                        header = true,
                        striped = false,
                        selectable = selectable,
                        error = error
                    )
                    if (table.rows.isNotEmpty()) HorizontalDivider(color = Hairline)
                    table.rows.forEachIndexed { rowIndex, row ->
                        MarkdownTableRow(
                            cells = row,
                            widths = widths,
                            alignments = table.alignments,
                            header = false,
                            striped = rowIndex % 2 == 1,
                            selectable = selectable,
                            error = error,
                            streaming = streaming && rowIndex == table.rows.lastIndex
                        )
                        if (rowIndex != table.rows.lastIndex) HorizontalDivider(color = Hairline.copy(alpha = .78f))
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownTableRow(
    cells: List<String>,
    widths: List<Dp>,
    alignments: List<MarkdownTableAlignment>,
    header: Boolean,
    striped: Boolean,
    selectable: Boolean,
    error: Boolean,
    streaming: Boolean = false
) {
    val liveColumn = if (streaming) cells.indexOfLast { it.isNotBlank() } else -1
    Row(
        Modifier.background(
            when {
                header && error -> DangerSoft
                header -> AccentSoft.copy(alpha = .58f)
                striped -> SurfaceInset
                else -> Surface
            }
        ).height(IntrinsicSize.Min)
    ) {
        widths.indices.forEach { columnIndex ->
            val value = cells.getOrElse(columnIndex) { "" }
            val display = value.ifBlank { "—" }
            val textAlign = when (alignments.getOrElse(columnIndex) { MarkdownTableAlignment.Start }) {
                MarkdownTableAlignment.Start -> TextAlign.Start
                MarkdownTableAlignment.Center -> TextAlign.Center
                MarkdownTableAlignment.End -> TextAlign.End
            }
            Box(
                Modifier.width(widths[columnIndex])
                    .defaultMinSize(minHeight = if (header) 46.dp else 44.dp)
                    .padding(horizontal = 11.dp, vertical = if (header) 11.dp else 10.dp),
                contentAlignment = Alignment.Center
            ) {
                ReadableText(
                    text = inlineMarkdown(display, streaming = columnIndex == liveColumn),
                    modifier = Modifier.fillMaxWidth(),
                    color = when {
                        error -> Danger
                        value.isBlank() -> MutedInk.copy(alpha = .72f)
                        else -> Ink
                    },
                    style = if (header) {
                        MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = 20.sp, textAlign = textAlign)
                    } else {
                        MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp, textAlign = textAlign)
                    },
                    selectable = selectable,
                    error = error
                )
            }
            if (columnIndex != widths.lastIndex) {
                VerticalDivider(Modifier.fillMaxHeight(), color = Hairline.copy(alpha = .9f))
            }
        }
    }
}

private fun estimateTableColumnWidths(table: MarkdownTable): List<Dp> = table.header.indices.map { columnIndex ->
    val longestUnits = sequence {
        yield(table.header.getOrElse(columnIndex) { "" })
        table.rows.forEach { yield(it.getOrElse(columnIndex) { "" }) }
    }.maxOfOrNull(::tableTextVisualUnits) ?: 0f
    (36f + longestUnits.coerceAtMost(30f) * 7.1f).coerceIn(104f, 244f).dp
}

private fun tableTextVisualUnits(value: String): Float {
    val plain = stripNameMarks(value)
        .replace(Regex("[*_~`]"), "")
        .lineSequence()
        .maxByOrNull { it.length }
        .orEmpty()
    var units = 0f
    plain.forEach { char ->
        units += when {
            char.code >= 0x2E80 -> 1.78f
            char.isUpperCase() -> 1.08f
            char.isWhitespace() -> .56f
            else -> .92f
        }
    }
    return units
}

@Composable
private fun MarkdownListRow(
    marker: String,
    text: AnnotatedString,
    indentLevel: Int,
    ordered: Boolean,
    error: Boolean,
    selectable: Boolean,
    showCursor: Boolean
) {
    val bodyStyle = MaterialTheme.typography.bodyLarge
    Row(
        Modifier.fillMaxWidth().padding(start = (indentLevel * 18).dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            marker,
            color = if (error) Danger else if (ordered) MutedInk else MutedInk.copy(alpha = 0.85f),
            style = if (ordered) bodyStyle.copy(fontFeatureSettings = "tnum") else bodyStyle,
            modifier = Modifier.padding(end = 6.dp).widthIn(min = 22.dp)
        )
        ReadableText(
            text,
            bodyStyle,
            if (error) Danger else Ink,
            selectable,
            Modifier.weight(1f),
            showWritingCursor = showCursor,
            error = error
        )
    }
}

private const val ASTER_CURSOR_TAG = "aster-writing-cursor"
private const val PROPER_NAME_TAG = "aster-proper-name"

@Composable
private fun ReadableText(
    text: AnnotatedString,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    selectable: Boolean,
    modifier: Modifier = Modifier,
    showWritingCursor: Boolean = false,
    error: Boolean = false
) {
    val rendered = remember(text, showWritingCursor) {
        if (!showWritingCursor) text else buildAnnotatedString {
            append(text)
            append(" ")
            appendInlineContent(ASTER_CURSOR_TAG, "✦")
        }
    }
    val inlineContent = remember(showWritingCursor) {
        if (showWritingCursor) {
            mapOf(
                ASTER_CURSOR_TAG to InlineTextContent(
                    Placeholder(
                        width = 14.sp,
                        height = 14.sp,
                        placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
                    )
                ) {
                    AsterMark(Modifier.fillMaxSize().graphicsLayer { alpha = 0.72f })
                }
            )
        } else {
            emptyMap()
        }
    }
    var textLayout by remember(rendered) { mutableStateOf<TextLayoutResult?>(null) }
    val underlineText = if (rendered.hasLinkAnnotations(0, rendered.length)) {
        // Compose adds link styles to the layout input, leaving character offsets intact.
        textLayout?.layoutInput?.text?.takeIf { it.text == rendered.text } ?: rendered
    } else {
        rendered
    }
    val properNameLineColor = if (error) Danger.copy(alpha = 0.55f)
        else Accent.copy(alpha = if (LocalThemeDark.current) 0.64f else 0.52f)
    val contentBlock: @Composable () -> Unit = {
        Text(
            text = rendered,
            style = style,
            color = color,
            modifier = modifier.drawProperNameUnderlines(underlineText, { textLayout }, properNameLineColor),
            inlineContent = inlineContent,
            onTextLayout = { textLayout = it }
        )
    }
    if (selectable) SelectionContainer { contentBlock() } else contentBlock()
}

private fun Modifier.drawProperNameUnderlines(
    text: AnnotatedString,
    layoutResultProvider: () -> TextLayoutResult?,
    lineColor: Color
): Modifier {
    val names = text.getStringAnnotations(PROPER_NAME_TAG, 0, text.length)
    if (names.isEmpty()) return this
    return drawBehind {
        val layout = layoutResultProvider() ?: return@drawBehind
        if (layout.layoutInput.text != text) return@drawBehind
        val inset = 0.5.dp.toPx()
        names.forEach { name ->
            if (name.start >= name.end || name.end > layout.layoutInput.text.length) return@forEach
            val firstLine = layout.getLineForOffset(name.start)
            val lastLine = layout.getLineForOffset(name.end - 1)
            for (line in firstLine..lastLine) {
                val segStart = maxOf(name.start, layout.getLineStart(line))
                val segEnd = minOf(name.end, layout.getLineEnd(line, visibleEnd = true))
                if (segStart >= segEnd) continue
                val first = layout.getBoundingBox(segStart)
                val last = layout.getBoundingBox(segEnd - 1)
                val left = minOf(first.left, last.left) + inset
                val right = maxOf(first.right, last.right) - inset
                if (left >= right) continue
                val y = (layout.getLineBaseline(line) + 3.dp.toPx())
                    .coerceAtMost(layout.getLineBottom(line) - 1.dp.toPx())
                drawLine(lineColor, Offset(left, y), Offset(right, y), 1.2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun AsterWritingCursorLine(error: Boolean) {
    ReadableText(
        text = AnnotatedString(""),
        style = MaterialTheme.typography.bodyLarge,
        color = if (error) Danger else Ink,
        selectable = false,
        showWritingCursor = true
    )
}

@Composable
internal fun ModelWorkingFoot(caption: String) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val density = LocalDensity.current
    val maxLiftPx = with(density) { 4.dp.toPx() }
    val motionModifier = if (motionEnabled) {
        val transition = rememberInfiniteTransition(label = "model-working")
        val beat = transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(720, easing = LinearEasing), RepeatMode.Restart),
            label = "model-working-beat"
        )
        Modifier.graphicsLayer { translationY = -maxLiftPx * sin(PI * beat.value).toFloat() }
    } else Modifier
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        AsterMark(Modifier.size(18.dp).then(motionModifier))
        Spacer(Modifier.width(8.dp))
        Text(caption, color = MutedInk, style = MaterialTheme.typography.labelLarge)
    }
}

private val NoopConfirmLink: (String) -> Unit = {}
private val LocalConfirmLink = staticCompositionLocalOf<((String) -> Unit)?> { null }
private val LocalMessageCitations = staticCompositionLocalOf<List<ChatCitation>> { emptyList() }
private val INLINE_CITATION_REGEX = Regex("^\\[(\\d{1,2})]")

@Composable
private fun LinkConfirm(content: @Composable () -> Unit) {
    if (LocalConfirmLink.current != null) {
        content()
        return
    }
    var pending by remember { mutableStateOf<String?>(null) }
    val handler = LocalUriHandler.current
    val onConfirm = remember { { url: String -> pending = url } }
    CompositionLocalProvider(LocalConfirmLink provides onConfirm) { content() }
    val url = pending ?: return
    AdConfirmDialog(
        title = "打开外部链接",
        message = "即将离开 Aster，在浏览器中打开：\n$url",
        confirmLabel = "打开",
        dismissLabel = "取消",
        icon = Icons.AutoMirrored.Rounded.OpenInNew,
        onConfirm = {
            pending = null
            runCatching { handler.openUri(url) }
        },
        onDismiss = { pending = null }
    )
}

@Composable
private fun inlineMarkdown(text: String, streaming: Boolean = false): AnnotatedString {
    val confirmLink = LocalConfirmLink.current ?: NoopConfirmLink
    val citations = LocalMessageCitations.current
    val nameInk = NameInk
    val accentInk = AccentInk
    val accentSoft = AccentSoft
    val emphasisInk = lerp(Ink, MutedInk, 0.34f)
    val codeBg = SurfaceInset.copy(alpha = 0.92f)
    return remember(text, streaming, citations, nameInk, accentInk, accentSoft, emphasisInk, codeBg, confirmLink) {
        buildReadingInlineMarkdown(text, confirmLink, citations, nameInk, accentInk, accentSoft, emphasisInk, codeBg, streaming)
    }
}

internal fun buildReadingInlineMarkdown(
    text: String,
    confirmLink: (String) -> Unit,
    citations: List<ChatCitation>,
    nameInk: Color,
    accentInk: Color,
    accentSoft: Color,
    emphasisInk: Color,
    codeBg: Color,
    streaming: Boolean = false
): AnnotatedString {
    val base = buildAnnotatedString {
        readingSpans(sanitizeDisplayText(text), streaming = streaming).forEach { span ->
            when (span) {
                is ReadingSpan.Name -> {
                    pushStringAnnotation(tag = PROPER_NAME_TAG, annotation = span.value)
                    pushStyle(SpanStyle(fontWeight = FontWeight.Medium))
                    append(span.value)
                    pop()
                    pop()
                }
                is ReadingSpan.Text -> append(
                    buildBasicInlineMarkdown(
                        span.value, confirmLink, citations, nameInk, accentInk, accentSoft, emphasisInk, codeBg
                    )
                )
            }
        }
    }
    val source = base.text
    if ('『' !in source) return base
    return buildAnnotatedString {
        append(base)
        var cursor = 0
        val bracketStyle = SpanStyle(color = accentInk)
        while (cursor < source.length) {
            val start = source.indexOf('『', cursor)
            if (start < 0) break
            val close = source.indexOf('』', start + 1)
            if (close < 0) break
            val end = close + 1
            var from = start
            base.getStringAnnotations(PROPER_NAME_TAG, start, end).forEach { name ->
                if (from < name.start) addStyle(bracketStyle, from, name.start)
                from = maxOf(from, name.end)
            }
            if (from < end) addStyle(bracketStyle, from, end)
            cursor = end
        }
    }
}

internal fun buildBasicInlineMarkdown(
    text: String,
    confirmLink: (String) -> Unit,
    citations: List<ChatCitation>,
    nameInk: Color,
    accentInk: Color,
    accentSoft: Color,
    emphasisInk: Color = Color.Unspecified,
    codeBg: Color = Color.Unspecified
): AnnotatedString = buildAnnotatedString {
    var index = 0
    val linkStyle = TextLinkStyles(SpanStyle(color = nameInk, textDecoration = TextDecoration.Underline))
    val citationStyle = TextLinkStyles(
        SpanStyle(
            color = accentInk,
            background = accentSoft.copy(alpha = 0.78f),
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.5.sp
        )
    )
    val tokens = INLINE_MARKDOWN_TOKENS
    while (index < text.length) {
        if (text[index] == '`') {
            val runEnd = backtickRunEnd(text, index)
            val code = inlineCodeSpanAt(text, index, runEnd)
            if (code != null) {
                pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = accentInk, background = codeBg))
                append(text, code.contentStart, code.contentEnd)
                pop()
            } else {
                append(text, index, runEnd)
            }
            index = code?.end ?: runEnd
            continue
        }
        val link = linkAt(text, index)
        if (link != null) {
            pushLink(LinkAnnotation.Clickable(link.url, linkStyle) { _ -> confirmLink(link.url) })
            append(link.label)
            pop()
            index = link.end
            continue
        }
        if (citations.isNotEmpty() && text[index] == '[') {
            val match = INLINE_CITATION_REGEX.find(text, index)?.takeIf { it.range.first == index }
            val num = match?.groupValues?.get(1)?.toIntOrNull()
            if (match != null && num != null && num in 1..citations.size) {
                val targetCitation = citations[num - 1]
                pushLink(LinkAnnotation.Clickable(targetCitation.url, citationStyle) { _ -> confirmLink(targetCitation.url) })
                append(" [$num] ")
                pop()
                index += match.value.length
                continue
            }
        }
        val token = tokens.firstOrNull { text.startsWith(it, index) }
        if (token != null) {
            val end = if (token in LEGACY_STAR_NAME_MARKS) -1 else text.indexOf(token, index + token.length)
            val inner = if (end > index + token.length) text.substring(index + token.length, end) else null
            val allowed = inner != null && (token !in INLINE_EMPHASIS_TOKENS || emphasisSpanAllowed(inner))
            if (inner != null && allowed) {
                val hasCjk = containsCjkOrFullwidth(inner)
                val style = when (token) {
                    "***" -> if (hasCjk) {
                        SpanStyle(fontWeight = FontWeight.Bold)
                    } else {
                        SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
                    }
                    "**", "__" -> SpanStyle(fontWeight = FontWeight.Bold)
                    "~~" -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                    else -> if (hasCjk) {
                        // Avoid Android's faux-oblique CJK shear (`textSkewX = -0.25f`), which
                        // physically collides with trailing punctuation marks (`，。：”』`).
                        SpanStyle(color = emphasisInk)
                    } else {
                        SpanStyle(fontStyle = FontStyle.Italic)
                    }
                }
                pushStyle(style)
                append(
                    buildBasicInlineMarkdown(
                        inner,
                        confirmLink,
                        citations,
                        nameInk,
                        accentInk,
                        accentSoft,
                        emphasisInk,
                        codeBg
                    )
                )
                pop()
                index = end + token.length
            } else {
                append(token); index += token.length
            }
        } else {
            val target = nextPlainEnd(text, index, tokens)
            append(text.substring(index, target))
            index = target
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
