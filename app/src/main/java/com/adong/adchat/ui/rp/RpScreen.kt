@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.adong.adchat.ui.rp

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.adong.adchat.data.rp.RpMemoryState
import com.adong.adchat.data.rp.RpMemory
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.adong.adchat.data.ApiProfile
import com.adong.adchat.data.DocumentImport
import com.adong.adchat.data.TavernPreset
import com.adong.adchat.data.TavernPresetSummary
import com.adong.adchat.data.contextLimits
import com.adong.adchat.data.usesAnthropicMessages
import com.adong.adchat.data.usesResponses
import com.adong.adchat.data.rp.RpCardExtensions
import com.adong.adchat.data.rp.RpConfig
import com.adong.adchat.data.rp.RpPresentation
import com.adong.adchat.data.rp.RpSession
import com.adong.adchat.data.rp.RpSource
import com.adong.adchat.data.character.CharacterCard
import com.adong.adchat.data.character.CharacterCardFile
import com.adong.adchat.ui.chat.questionNavigationTargets
import com.adong.adchat.ui.components.AdConfirmDialog
import com.adong.adchat.ui.components.AsterCheckCircle
import com.adong.adchat.ui.components.AsterEmptyState
import com.adong.adchat.ui.components.AsterIconButton
import com.adong.adchat.ui.components.AsterOptionsSheet
import com.adong.adchat.ui.components.AsterPaperSnackbar
import com.adong.adchat.ui.components.AsterPillButton
import com.adong.adchat.ui.components.AsterPrimaryButton
import com.adong.adchat.ui.components.AsterSectionLabel
import com.adong.adchat.ui.components.AsterSegmentedControl
import com.adong.adchat.ui.components.AsterTextField
import com.adong.adchat.ui.components.ComposerToolToggle
import com.adong.adchat.ui.components.ConversationComposer
import com.adong.adchat.ui.components.ConversationCopyAction
import com.adong.adchat.ui.components.ConversationMessageAction
import com.adong.adchat.ui.components.ConversationSheetAction
import com.adong.adchat.ui.components.OfflineArtifactView
import com.adong.adchat.ui.components.QuestionNavCapsule
import com.adong.adchat.ui.components.ProseContent
import com.adong.adchat.ui.components.TavernHelperAssets
import com.adong.adchat.ui.components.currentQuestionNumber
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.StickyNote2
import com.adong.adchat.data.TavernRegexScript
import com.adong.adchat.data.rp.RpAuthorsNote
import com.adong.adchat.data.rp.RpGenerationType
import com.adong.adchat.data.rp.RpHelperScript
import com.adong.adchat.data.rp.RpMessage
import com.adong.adchat.data.rp.RpNotePosition
import com.adong.adchat.data.rp.RpPersona
import com.adong.adchat.data.rp.RpPersonaPosition
import com.adong.adchat.data.rp.helper.RpTavernHelper
import com.adong.adchat.data.rp.prompt.RpMacroContext
import com.adong.adchat.ui.components.HtmlPreviewDocument
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.VisibilityOff
import com.adong.adchat.ui.components.AdActionOption
import com.adong.adchat.ui.components.AdActionSheet
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.onSizeChanged
import com.adong.adchat.ui.components.isCloseToBottom
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import com.adong.adchat.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val OPENING_HTML = Regex("<(?:div|span|style|html|body|details|section|article|table|img|iframe)\\b", RegexOption.IGNORE_CASE)

/** Session-scoped cache key so branched sessions sharing message ids never collide in [HtmlHeightCache]. */
internal fun rpMessageHeightKey(sessionId: String, messageId: Long, swipeIndex: Int): String =
    "$sessionId:$messageId:$swipeIndex"

/**
 * Unified RP surface: one session = a config panel (card import or plain-text setup) plus a chat.
 * Reuses the main chat composer and structured renderer; nothing here runs at app startup.
 */
@Composable
fun RpScreen(
    vm: RpViewModel,
    mainVm: com.adong.adchat.ui.MainViewModel,
    onOpenDrawer: () -> Unit,
    onOpenSettings: () -> Unit
) {
    LaunchedEffect(Unit) { vm.ensureLoaded() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(vm, lifecycle) {
        val listener = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) vm.flushPendingSaves()
        }
        lifecycle.addObserver(listener)
        onDispose {
            lifecycle.removeObserver(listener)
            vm.flushPendingSaves()
        }
    }
    val saveFailed by vm.saveFailed.collectAsState()
    val legacyRetained by vm.legacyRetained.collectAsState()
    var migrationDismissed by remember { mutableStateOf(false) }
    var memoryOpen by remember { mutableStateOf(false) }
    val session = vm.activeSession
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var configOpen by remember { mutableStateOf(false) }
    var modelPickerOpen by remember { mutableStateOf(false) }
    var presetPickerOpen by remember { mutableStateOf(false) }
    var personaOpen by remember { mutableStateOf(false) }
    var noteOpen by remember { mutableStateOf(false) }
    var actionsOpen by remember { mutableStateOf(false) }
    var worldOpen by remember { mutableStateOf(false) }
    var toolsOpen by remember { mutableStateOf(false) }
    var injectionOpen by remember { mutableStateOf(false) }
    var reasoningExpanded by remember { mutableStateOf(false) }
    var editResendCandidate by remember { mutableStateOf<RpMessage?>(null) }
    var renameTarget by remember { mutableStateOf<RpSession?>(null) }
    var draftConfig by remember { mutableStateOf<RpConfig?>(null) }
    var deleteCandidate by remember { mutableStateOf<RpSession?>(null) }
    var editTarget by remember { mutableStateOf<RpMessage?>(null) }
    var menuTarget by remember { mutableStateOf<RpMessage?>(null) }
    var deleteMessageCandidate by remember { mutableStateOf<RpMessage?>(null) }
    var rewriteCandidate by remember { mutableStateOf<RpMessage?>(null) }
    var deleteSwipeConfirm by remember { mutableStateOf(false) }
    var consentDismissed by remember(session?.id, session?.cardKey) { mutableStateOf(false) }
    val rpSnackbarState = remember { SnackbarHostState() }
    fun showRpNotice(message: String) {
        scope.launch {
            rpSnackbarState.currentSnackbarData?.dismiss()
            rpSnackbarState.showSnackbar(message)
        }
    }
    val userName = vm.cachedUserName
    val helper = session?.let { s -> remember(s.id) { vm.helperFor(s) } }
    val composerFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }

    val cardPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                val bytes = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use {
                        DocumentImport.boundedBytes(it, CharacterCardFile.MAX_BYTES, "角色卡不能超过 32 MB")
                    }
                } ?: error("无法读取所选文件")
                draftConfig = vm.parseCardAsync(bytes)
            }.onFailure {
                showRpNotice("角色卡导入失败：${it.message ?: "未知错误"}")
            }
        }
    }

    val presetFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                val name = uri.lastPathSegment?.substringAfterLast('/') ?: "preset.json"
                val bytes = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use {
                        DocumentImport.boundedBytes(it, 8 * 1024 * 1024, "酒馆预设不能超过 8 MB")
                    }
                } ?: error("无法读取所选文件")
                val preset = vm.importPreset(bytes, name)
                draftConfig = draftConfig?.copy(presetId = preset.id)
                showRpNotice("已导入并选用预设「${preset.name}」")
            }.onFailure {
                showRpNotice("预设导入失败：${it.message ?: "不是有效的酒馆预设"}")
            }
        }
    }

    fun openConfig() {
        draftConfig = vm.activeSession?.config
        configOpen = true
    }

    fun newSession() {
        vm.requestNewSession()
    }

    LaunchedEffect(vm.setupRequest) {
        if (vm.setupRequest > 0) {
            openConfig()
            vm.consumeSetupRequest()
        }
    }
    LaunchedEffect(vm.error) {
        vm.error?.let { message ->
            showRpNotice(message)
            vm.clearError()
        }
    }
    LaunchedEffect(vm.draftFocusRequest) {
        if (vm.draftFocusRequest > 0) runCatching { composerFocusRequester.requestFocus() }
    }

    val screenBackground = asterPageBackgroundColor()
    Surface(color = screenBackground, modifier = Modifier.fillMaxSize().background(screenBackground)) {
        Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            val header = if (LocalAsterGlass.current == null) Modifier else {
                Modifier.padding(horizontal = 10.dp, vertical = 4.dp).asterGlass(AsterShape.card, backdrop = true)
            }
            Box(header) {
                com.adong.adchat.ui.components.ConversationHeader(
                    title = session?.title?.ifBlank { session.config.card.name.ifBlank { "剧情" } } ?: "剧情",
                    model = session?.model?.ifBlank { "选择剧情模型" } ?: "选择剧情模型",
                    onOpenDrawer = onOpenDrawer,
                    onModelClick = { if (session != null) modelPickerOpen = true else newSession() }
                ) {
                    if (session != null) AsterIconButton(Icons.Rounded.MoreHoriz, "剧情操作", { actionsOpen = true })
                    AsterIconButton(Icons.Outlined.AddComment, "新建剧情", { newSession() }, enabled = !vm.generating)
                }
            }

            if (saveFailed || (legacyRetained && !migrationDismissed)) {
                Surface(color = DangerSoft, shape = AsterShape.control,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (saveFailed) "剧情或草稿尚未保存，请检查存储空间。" else "部分旧存档未能迁移，已保留原始记录。",
                            modifier = Modifier.weight(1f), color = OnDangerSoft, style = MaterialTheme.typography.bodySmall)
                        AsterPillButton(if (saveFailed) "重试" else "知道了", compact = true,
                            onClick = { if (saveFailed) vm.retrySave() else migrationDismissed = true })
                    }
                }
            }
            if (session == null) {
                RpEmpty(onNew = { newSession() }, modifier = Modifier.weight(1f).fillMaxWidth())
            } else key(session.id) {
                val motionEnabled = LocalAsterMotionEnabled.current
                val conversationScope = rememberCoroutineScope()
                val isGeneratingSession = vm.generating && vm.generatingSessionId == session.id
                val scripts = remember(session.config.card, session.cardScriptsAllowed) { vm.helperScripts(session) }
                if (helper != null && scripts.any { it.enabled }) {
                    key(session.id) { RpHelperEngine(helper, scripts) }
                }
                val regexScripts = remember(session.config.card, session.config.presetId, session.cardRegexAllowed, vm.tavernRegexEnabled, vm.presetConfiguration) {
                    vm.regexScripts(session)
                }
                val allowed = vm.scriptsAllowed(session)
                val density = androidx.compose.ui.platform.LocalDensity.current
                val hasReplyFooter = if (isGeneratingSession) {
                    vm.generationType !in setOf(RpGenerationType.Swipe, RpGenerationType.Continue, RpGenerationType.Impersonate)
                } else session.messages.lastOrNull()?.isUser == true
                val tailIndex = session.messages.size + if (hasReplyFooter) 1 else 0
                val listState = rememberLazyListState(
                    initialFirstVisibleItemIndex = if (session.messages.isNotEmpty()) tailIndex else 0
                )
                val userDragging by listState.interactionSource.collectIsDraggedAsState()
                var autoFollow by remember { mutableStateOf(true) }
                var autoFollowPausedByNavigation by remember { mutableStateOf(false) }
                var initializedScroll by remember { mutableStateOf(false) }
                var composerFocused by remember { mutableStateOf(false) }
                var composerHeightPx by remember { mutableIntStateOf(0) }
                var highlightedMessageId by remember(session.id) { mutableStateOf<Long?>(null) }
                val composerHeight = with(density) { composerHeightPx.toDp() }.coerceAtLeast(72.dp)
                val composerClearance = composerHeight + 18.dp
                val latestTailIndex by rememberUpdatedState(tailIndex)
                val hasMessages by rememberUpdatedState(session.messages.isNotEmpty())
                val listScrolling = remember(listState) { derivedStateOf { listState.isScrollInProgress } }
                val rpAnchors = remember(session.messages) { rpNavigationAnchors(session.messages) }
                val anchorIndices = remember(rpAnchors) { rpAnchors.toSet() }
                val questionNavigation by remember(listState, rpAnchors) {
                    derivedStateOf {
                        val layoutInfo = listState.layoutInfo
                        val visibleItems = layoutInfo.visibleItemsInfo
                        val viewportHeight = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).coerceAtLeast(0)
                        val anchorY = layoutInfo.viewportStartOffset + (viewportHeight * .7f).toInt()
                        val anchorItemIndex = visibleItems.firstOrNull { item ->
                            anchorY >= item.offset && anchorY < item.offset + item.size
                        }?.index ?: visibleItems.minByOrNull { item ->
                            abs((item.offset + item.size / 2) - anchorY)
                        }?.index ?: listState.firstVisibleItemIndex
                        val visibleAnchors = visibleItems.mapNotNullTo(mutableSetOf()) { item ->
                            item.index.takeIf { it in anchorIndices }
                        }
                        questionNavigationTargets(rpAnchors, anchorItemIndex, visibleAnchors) to
                            currentQuestionNumber(rpAnchors, anchorItemIndex)
                    }
                }

                suspend fun navigateToMessage(target: Int) {
                    if (shouldAnimateRpJump(listState.firstVisibleItemIndex, target, motionEnabled)) {
                        listState.animateScrollToItem(target)
                    } else listState.scrollToItem(target)
                }

                fun resumeAutoFollow() {
                    autoFollowPausedByNavigation = false
                    autoFollow = true
                }

                LaunchedEffect(highlightedMessageId) {
                    val current = highlightedMessageId ?: return@LaunchedEffect
                    delay(1600L)
                    if (highlightedMessageId == current) highlightedMessageId = null
                }

                LaunchedEffect(listState) {
                    snapshotFlow { Triple(userDragging, listState.isScrollInProgress, listState.canScrollForward) }
                        .collect { (dragging, scrolling, canScrollForward) ->
                            if (dragging) {
                                autoFollowPausedByNavigation = false
                                autoFollow = false
                            } else if (!scrolling && !canScrollForward && !autoFollowPausedByNavigation) {
                                autoFollow = true
                            }
                        }
                }
                // First frame on session switch jumps directly; animate only when floors grow in the same session.
                LaunchedEffect(session.messages.size, isGeneratingSession, motionEnabled) {
                    if (!initializedScroll) {
                        initializedScroll = true
                        if (hasMessages) listState.scrollToItem(latestTailIndex)
                    } else if (hasMessages && autoFollow && !userDragging) {
                        navigateToMessage(latestTailIndex)
                    }
                }
                val focusManager = LocalFocusManager.current
                val keyboard = LocalSoftwareKeyboardController.current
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
                // Observe tokens in the coroutine, not as an effect key: only the live reply should recompose.
                LaunchedEffect(vm, listState) {
                    snapshotFlow {
                        vm.streamingContent.length to vm.streamingReasoning.length
                    }.conflate().collect {
                        if (vm.generating && vm.generatingSessionId == session.id && hasMessages && autoFollow && !userDragging && !composerFocused) {
                            try {
                                withFrameNanos { }
                                if (autoFollow && !userDragging) {
                                    val layoutInfo = listState.layoutInfo
                                    val total = layoutInfo.totalItemsCount
                                    val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()
                                    if (total > 0 && lastVisible != null && lastVisible.index >= total - 2) {
                                        val viewportBottom = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
                                        val gap = (lastVisible.offset + lastVisible.size) - viewportBottom
                                        if (gap > 0) listState.scrollBy(gap.toFloat())
                                    } else if (total > 0) {
                                        listState.scrollToItem(latestTailIndex)
                                    }
                                }
                            } catch (cancelled: CancellationException) {
                                currentCoroutineContext().ensureActive()
                            }
                        }
                    }
                }
                val imeInsets = WindowInsets.ime
                LaunchedEffect(composerFocused) {
                    if (!composerFocused) return@LaunchedEffect
                    autoFollow = listState.isCloseToBottom()
                    if (autoFollow) autoFollowPausedByNavigation = false
                    snapshotFlow { imeInsets.getBottom(density) }.distinctUntilChanged().collect {
                        if (hasMessages && autoFollow && !userDragging) listState.scrollToItem(latestTailIndex)
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth().imePadding()) {
                    if (session.messages.isEmpty() && !isGeneratingSession) {
                        RpEmpty(
                            title = session.config.card.name.ifBlank { "新剧情" },
                            subtitle = "写下第一句对话或行动，${session.config.card.macroName.ifBlank { "角色" }}会回应你。",
                            onNew = null,
                            onConfigure = ::openConfig,
                            modifier = Modifier.fillMaxSize().padding(bottom = composerClearance)
                        )
                    } else androidx.compose.runtime.CompositionLocalProvider(
                        com.adong.adchat.ui.components.LocalHtmlPreviewDeferral provides listScrolling
                    ) { RpConversation(
                        session = session,
                        vm = vm,
                        regexScripts = regexScripts,
                        userName = userName,
                        helper = helper.takeIf { allowed },
                        scriptsAllowed = allowed,
                        listState = listState,
                        bottomPadding = composerClearance + 24.dp,
                        highlightedMessageId = highlightedMessageId,
                        onPanelAction = { if (!allowed) vm.sendMessage(it) },
                        onLongPress = { menuTarget = it },
                        onEditResend = { message ->
                            if (session.messages.lastOrNull()?.id == message.id && vm.draft.isBlank()) {
                                vm.loadDraftForEdit(message.content)
                                vm.truncateFromMessage(message.id)
                            } else editResendCandidate = message
                        },
                        modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 760.dp)
                            .fillMaxSize().nestedScroll(dismissImeOnScroll)
                    ) }
                    val (questionTargets, questionNumber) = questionNavigation
                    QuestionNavCapsule(
                        visible = rpAnchors.size > 1 && !composerFocused,
                        targets = questionTargets,
                        questionNumber = questionNumber,
                        questionCount = rpAnchors.size,
                        bottomClearance = composerHeight + 70.dp,
                        onNavigate = { target ->
                            val messageId = session.messages.getOrNull(target)?.id
                            autoFollowPausedByNavigation = true
                            autoFollow = false
                            conversationScope.launch {
                                navigateToMessage(target)
                                highlightedMessageId = messageId
                            }
                        },
                        modifier = Modifier.matchParentSize(),
                        previousDescription = "上一轮剧情",
                        nextDescription = "下一轮剧情",
                        tuckDescription = "收起剧情导航",
                        expandDescription = "展开剧情导航"
                    )
                    com.adong.adchat.ui.components.ConversationReadingVeil(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(composerHeight + 24.dp)
                    )
                    RpJumpToBottom(
                        listState = listState, loading = isGeneratingSession,
                        onClick = {
                            resumeAutoFollow()
                            conversationScope.launch { navigateToMessage(latestTailIndex) }
                        },
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = composerHeight + 8.dp)
                    )
                    Column(
                        Modifier.align(Alignment.BottomCenter).widthIn(max = 760.dp).fillMaxWidth()
                            .onSizeChanged { composerHeightPx = it.height }
                            .navigationBarsPadding()
                    ) {
                        AnimatedVisibility(
                            visible = helper != null && allowed && helper.buttons.isNotEmpty(),
                            enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                            exit = if (motionEnabled) fadeOut(tween(110)) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                        ) {
                            if (helper != null && allowed && helper.buttons.isNotEmpty()) {
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    helper.buttons.forEach { button ->
                                        AsterPillButton(button.name, compact = true, onClick = { helper.clickButton(button) })
                                    }
                                }
                            }
                        }
                        RpComposerBar(
                            vm = vm,
                            mainVm = mainVm,
                            session = session,
                            userName = userName,
                            focusRequester = composerFocusRequester,
                            reasoningExpanded = reasoningExpanded,
                            onReasoningExpandedChange = { reasoningExpanded = it },
                            onOpenTools = { toolsOpen = true },
                            onOpenModelPicker = { modelPickerOpen = true },
                            onAutoFollow = { resumeAutoFollow() },
                            onFocusChange = { composerFocused = it }
                        )
                    }
                }
            }
        }
        SnackbarHost(
            hostState = rpSnackbarState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 64.dp, start = 16.dp, end = 16.dp)
                .widthIn(max = 520.dp)
        ) { data ->
            AsterPaperSnackbar(
                message = data.visuals.message,
                actionLabel = data.visuals.actionLabel,
                onAction = { data.performAction() },
                onDismiss = { data.dismiss() }
            )
        }
        }
    }

    val needsConsent = session?.let { s ->
        remember(s.id, s.config.card, s.cardRegexAllowed, s.cardScriptsAllowed) { vm.needsCardConsent(s) }
    } ?: false
    if (session != null && !consentDismissed && needsConsent) {
        val regexCount = RpCardExtensions.scripts(session.config.card).size
        val scriptCount = RpCardExtensions.helperScripts(session.config.card, null).count { it.content.isNotBlank() }
        AdConfirmDialog(
            title = "允许角色卡的脚本？",
            message = buildString {
                append("「${session.config.card.name}」自带")
                if (regexCount > 0) append(" $regexCount 条正则")
                if (regexCount > 0 && scriptCount > 0) append(" 和")
                if (scriptCount > 0) append(" $scriptCount 个前端脚本")
                append("，用于状态栏、按钮等界面。脚本在离线沙箱中运行，不能联网，但可以读写本段剧情的消息与变量。")
            },
            confirmLabel = "允许",
            dismissLabel = "不允许",
            icon = Icons.Rounded.Code,
            onConfirm = { vm.setCardPermissions(regex = true, scripts = true); consentDismissed = true },
            onDismiss = { vm.setCardPermissions(regex = false, scripts = false); consentDismissed = true }
        )
    }

    if (actionsOpen && session != null) {
        AdActionSheet(
            title = "剧情操作",
            subtitle = session.title.ifBlank { "当前剧情" },
            actions = listOf(
                AdActionOption("sessions", "剧情存档", "在侧栏切换、置顶、收藏或归档剧情", Icons.Rounded.Forum),
                AdActionOption("config", "角色与设定", session.config.card.macroName.ifBlank { "角色卡、开场白与高级设定" }, Icons.Rounded.Tune),
                AdActionOption("persona", "你的身份", userName, Icons.Rounded.Person),
                AdActionOption("memory", "剧情记忆", when {
                    vm.memoryBusy -> "正在整理摘要"
                    session.memoryEnabled -> "查看或修订自动摘要"
                    else -> "仅使用原始对话，未启用自动摘要"
                }, Icons.Rounded.AutoStories),
                AdActionOption("model", "切换剧情模型", session.model.ifBlank { "尚未选择模型" }, Icons.Rounded.Hub),
                AdActionOption("tools", "更多剧情工具", "预设、世界书、身份、继续写与生成选项", Icons.Rounded.AutoAwesome)
            ),
            onAction = { action ->
                actionsOpen = false
                when (action.id) {
                    "sessions" -> onOpenDrawer()
                    "config" -> openConfig()
                    "persona" -> personaOpen = true
                    "memory" -> memoryOpen = true
                    "model" -> modelPickerOpen = true
                    "tools" -> toolsOpen = true
                }
            },
            onDismiss = { actionsOpen = false },
            headerIcon = Icons.Rounded.TheaterComedy
        )
    }

    if (memoryOpen && session != null) key(session.id) {
        AsterOptionsSheet(
            title = "剧情记忆",
            subtitle = session.title.ifBlank { "当前剧情" },
            headerIcon = Icons.Rounded.AutoStories,
            onDismiss = { memoryOpen = false }
        ) {
            ComposerToolToggle(Icons.Rounded.AutoStories, "自动记忆", "摘要只在此存档生效，整理时会调用当前剧情模型。",
                session.memoryEnabled, vm::setMemoryEnabled)
            RpMemoryPanel(vm, session, initiallyExpanded = true)
        }
    }

    if (toolsOpen && session != null) {
        RpToolsSheet(
            vm = vm, session = session,
            injectionStrategy = mainVm.promptInjectionPreset.matchingProfile()?.title
                ?: if (mainVm.promptInjectionPreset.pureMode) "自定义隧道" else "自定义直连",
            injectionEntryCount = mainVm.promptInjectionPreset.enabledCount,
            narrativeStylePackEnabled = mainVm.narrativeStylePackEnabled,
            onModel = { toolsOpen = false; modelPickerOpen = true },
            onPreset = { toolsOpen = false; presetPickerOpen = true },
            onWorld = { toolsOpen = false; worldOpen = true },
            onPersona = { toolsOpen = false; personaOpen = true },
            onNote = { toolsOpen = false; noteOpen = true },
            onConfig = { toolsOpen = false; openConfig() },
            onConfigureInjection = { toolsOpen = false; injectionOpen = true },
            onDismiss = { toolsOpen = false }
        )
    }

    if (injectionOpen && session != null) {
        val routeProfile = remember(session.profileId, session.model) { vm.resolveRouteProfile(session) }
        val rpApiMode = when {
            routeProfile?.usesAnthropicMessages(session.model) == true -> "anthropic"
            routeProfile?.usesResponses(session.model) == true -> "responses"
            else -> "chat"
        }
        com.adong.adchat.ui.components.PromptInjectionSheet(
            enabled = session.injectionEnabled,
            preset = mainVm.promptInjectionPreset,
            apiMode = rpApiMode,
            customSystemPrompt = session.config.card.name.ifBlank { session.config.card.description },
            hasAttachments = false,
            configuredMaxOutputTokens = mainVm.profiles.firstOrNull { it.id == session.profileId }
                ?.contextLimits(session.model)?.outputTokens,
            narrativeStylePackEnabled = mainVm.narrativeStylePackEnabled,
            narrativeStylePackVariant = mainVm.narrativeStylePackVariant,
            narrativeStylePack = mainVm.narrativeStylePack,
            onNarrativeStylePackEnabledChange = mainVm::updateNarrativeStylePackEnabled,
            onNarrativeStylePackVariantChange = mainVm::updateNarrativeStylePackVariant,
            onEnabledChange = vm::setInjectionEnabled,
            onToggleEntry = mainVm::togglePromptInjectionEntry,
            onUpdateEntry = mainVm::updatePromptInjectionEntry,
            onAddEntry = mainVm::addPromptInjectionEntry,
            onMoveEntry = mainVm::movePromptInjectionEntry,
            onDeleteEntry = mainVm::deletePromptInjectionEntry,
            onOptionsChange = mainVm::setPromptInjectionOptions,
            onApplyProfile = mainVm::applyPromptInjectionProfile,
            onExportJson = mainVm::exportPromptInjectionJson,
            onImportJson = mainVm::importPromptInjectionJson,
            onRefreshAnchors = {
                mainVm.refreshPromptInjectionAnchors()
                showRpNotice("已刷新隧道会话锚点")
            },
            onResetPreset = mainVm::resetPromptInjectionPreset,
            onDismiss = { injectionOpen = false }
        )
    }

    if (worldOpen && session != null) {
        RpWorldBookSheet(vm = vm, session = session, onNotice = ::showRpNotice, onDismiss = { worldOpen = false })
    }

    if (configOpen && session != null && draftConfig != null) {
        RpConfigSheet(
            config = draftConfig!!,
            session = session,
            vm = vm,
            regexEnabled = vm.tavernRegexEnabled,
            helper = helper,
            onConfigChange = { draftConfig = it },
            onImportCard = { cardPicker.launch(arrayOf("application/json", "image/png", "application/zip", "application/octet-stream")) },
            onApply = {
                draftConfig?.let { vm.updateActiveConfig(it) }
                configOpen = false
            },
            onDismiss = { configOpen = false }
        )
    }

    if (personaOpen && session != null) {
        RpPersonaSheet(vm = vm, session = session, onDismiss = { personaOpen = false })
    }

    if (noteOpen && session != null) {
        RpAuthorsNoteSheet(note = session.authorsNote, onSave = { vm.setAuthorsNote(it); noteOpen = false }, onDismiss = { noteOpen = false })
    }

    if (modelPickerOpen && session != null) {
        // Same switcher as the chat page, scoped to this session's route.
        com.adong.adchat.ui.components.QuickModelSwitcher(
            kind = com.adong.adchat.ui.components.RouteKind.Chat, vm = mainVm,
            routeProfileId = session.profileId.ifBlank { null }, routeModel = session.model.ifBlank { null },
            onSelectChatModel = { profileId, model -> vm.setActiveProfileModel(profileId, model) },
            modelSelectionEnabled = !vm.generating,
            onDismiss = { modelPickerOpen = false },
            onManageApis = { modelPickerOpen = false; onOpenSettings() }
        )
    }


    if (presetPickerOpen && session != null) {
        RpPresetPickerSheet(
            presets = vm.tavernPresets,
            selectedId = session.config.presetId,
            onSelect = { id ->
                vm.setPreset(id)
                draftConfig = draftConfig?.copy(presetId = id)
                presetPickerOpen = false
            },
            onImport = { presetFilePicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            onEdit = if (session.config.presetId != null) ({ presetPickerOpen = false; vm.openPresetEditor() }) else null,
            onDismiss = { presetPickerOpen = false }
        )
    }

    vm.presetConfiguration?.let { configuration ->
        com.adong.adchat.ui.screens.TavernPresetConfigurationSheet(
            configuration = configuration,
            regexEnabled = vm.tavernRegexEnabled,
            busy = vm.presetBusy || vm.generating,
            error = vm.presetError,
            onPromptEnabled = vm::setPresetPromptEnabled,
            onPromptContent = vm::setPresetPromptContent,
            onRegexScriptEnabled = vm::setPresetRegexScriptEnabled,
            onRegexEnabled = vm::setRegexEnabled,
            onReset = vm::resetPresetConfiguration,
            onBack = { vm.closePresetEditor(); presetPickerOpen = true },
            onDismiss = vm::closePresetEditor
        )
    }


    renameTarget?.let { target ->
        RpTextSheet("重命名剧情", "修改这段剧情在列表中的名称", target.title, singleLine = true,
            onSave = { vm.renameSession(target.id, it); renameTarget = null }, onDismiss = { renameTarget = null })
    }

    editResendCandidate?.let { target ->
        val removed = session?.let { it.messages.size - it.indexOf(target.id) - 1 } ?: 0
        AdConfirmDialog(
            title = "编辑重发？",
            message = if (removed == 0) "当前草稿会被这条消息的原文替换。" else
                "之后的 $removed 条消息会被移除，当前草稿也会被替换。要保留后续剧情，请在「更多」中选择「编辑」。",
            confirmLabel = "编辑重发",
            dismissLabel = "取消",
            icon = Icons.Rounded.Edit,
            onConfirm = {
                vm.loadDraftForEdit(target.content)
                vm.truncateFromMessage(target.id)
                editResendCandidate = null
            },
            onDismiss = { editResendCandidate = null }
        )
    }

    menuTarget?.let { target ->
        RpMessageMenu(
            message = target,
            isLast = session?.messages?.lastOrNull()?.id == target.id,
            onEdit = { menuTarget = null; editTarget = target },
            onRewrite = {
                menuTarget = null
                rewriteCandidate = target
            },
            onHide = { menuTarget = null; vm.setHidden(target.id, !target.hidden) },
            onBranch = {
                menuTarget = null
                vm.branchFrom(target.id)
                showRpNotice("已从此处创建新的剧情分支")
            },
            onDeleteSwipe = { menuTarget = null; deleteSwipeConfirm = true },
            onDelete = { menuTarget = null; deleteMessageCandidate = target },
            onDismiss = { menuTarget = null }
        )
    }

    rewriteCandidate?.let { target ->
        val removed = session?.let { it.messages.size - it.indexOf(target.id) } ?: 1
        AdConfirmDialog(
            title = "回到这条之前？",
            message = "这条消息及其后的共 $removed 条剧情将被移除（本地记录不保留）。",
            confirmLabel = "确认回退",
            dismissLabel = "取消",
            icon = Icons.Rounded.Undo,
            destructive = true,
            onConfirm = {
                if (target.isUser) vm.draft = target.content
                vm.truncateFromMessage(target.id)
                rewriteCandidate = null
            },
            onDismiss = { rewriteCandidate = null }
        )
    }

    if (deleteSwipeConfirm) {
        AdConfirmDialog(
            title = "删除当前回复版本？",
            message = "将永久移除这一条回复版本，其他候选版本会保留。",
            confirmLabel = "删除版本",
            dismissLabel = "取消",
            icon = Icons.Rounded.DeleteSweep,
            destructive = true,
            onConfirm = { vm.deleteSwipe(); deleteSwipeConfirm = false },
            onDismiss = { deleteSwipeConfirm = false }
        )
    }

    editTarget?.let { target ->
        RpEditSheet(
            initial = target.content,
            onSave = { vm.editMessage(target.id, it); editTarget = null },
            onDismiss = { editTarget = null }
        )
    }

    deleteCandidate?.let { target ->
        AdConfirmDialog(
            title = "删除这段剧情？",
            message = "「${target.title.ifBlank { "未命名剧情" }}」的设定与对话记录会被永久删除。",
            confirmLabel = "删除",
            dismissLabel = "取消",
            icon = Icons.Rounded.DeleteOutline,
            destructive = true,
            onConfirm = { vm.deleteSession(target.id); deleteCandidate = null },
            onDismiss = { deleteCandidate = null }
        )
    }

    deleteMessageCandidate?.let { target ->
        AdConfirmDialog(
            title = "删除这条消息？",
            message = "删除后无法恢复；之后的消息保持不变。",
            confirmLabel = "删除",
            dismissLabel = "取消",
            icon = Icons.Rounded.DeleteOutline,
            destructive = true,
            onConfirm = { vm.deleteMessage(target.id); deleteMessageCandidate = null },
            onDismiss = { deleteMessageCandidate = null }
        )
    }
}

/** Isolated composer wrapper so per-keystroke draft edits never recompose the RP screen or touch ConfigStore disk I/O. */
@Composable
private fun RpComposerBar(
    vm: RpViewModel,
    mainVm: com.adong.adchat.ui.MainViewModel,
    session: RpSession,
    userName: String,
    focusRequester: androidx.compose.ui.focus.FocusRequester,
    reasoningExpanded: Boolean,
    onReasoningExpandedChange: (Boolean) -> Unit,
    onOpenTools: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onAutoFollow: () -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val needsModel = session.model.isBlank()
    val generatingSession = vm.generating && vm.generatingSessionId == session.id
    ConversationComposer(
        value = vm.draft,
        attachments = emptyList(),
        loading = generatingSession,
        attachmentLoading = false,
        onValueChange = { vm.draft = it },
        onOptionsClick = onOpenTools,
        onRemoveImage = {},
        onSend = {
            if (needsModel) {
                onOpenModelPicker()
            } else {
                onAutoFollow()
                val text = vm.draft
                if (vm.sendMessage(text) && vm.draft == text) vm.draft = ""
            }
        },
        onStop = { vm.stopGeneration() },
        onFocusChange = onFocusChange,
        modifier = Modifier.fillMaxWidth(),
        focusRequester = focusRequester,
        reasoningAction = if (com.adong.adchat.data.ReasoningPolicy.choices(session.model).isEmpty()) null else {
            {
                com.adong.adchat.ui.components.ComposerReasoningControl(
                    model = session.model,
                    effort = vm.reasoningEffortFor(session, mainVm.profiles),
                    expanded = reasoningExpanded,
                    onExpandedChange = onReasoningExpandedChange,
                    onModelClick = onOpenModelPicker,
                    onEffortChange = vm::setReasoningEffort,
                    enabled = !vm.generating
                )
            }
        },
        configureRequired = needsModel,
        enterToSend = mainVm.appConfig.enterToSend,
        testTag = "rp",
        placeholder = if (needsModel) "先选择剧情模型" else "以 $userName 的身份行动或对话…"
    )
}

@Composable
private fun RpConversation(
    session: RpSession,
    vm: RpViewModel,
    regexScripts: List<TavernRegexScript>,
    userName: String,
    helper: RpTavernHelper?,
    scriptsAllowed: Boolean,
    listState: androidx.compose.foundation.lazy.LazyListState,
    bottomPadding: androidx.compose.ui.unit.Dp,
    highlightedMessageId: Long?,
    onPanelAction: (String) -> Unit,
    onLongPress: (RpMessage) -> Unit,
    onEditResend: (RpMessage) -> Unit,
    modifier: Modifier = Modifier
) {
    val characterName = session.config.card.macroName.ifBlank { "角色" }
    val macros = remember(session.id, session.config.card, userName, session.personaId, vm.personas, session.model) {
        vm.macroContext(session)
    }
    val worldKey = vm.worldBookKey(session)
    val generatingSession = vm.generating && vm.generatingSessionId == session.id
    val swipingLast = generatingSession && vm.generationType == RpGenerationType.Swipe
    val continuing = generatingSession && vm.generationType == RpGenerationType.Continue
    LazyColumn(
        state = listState,
        modifier = modifier,
        // The final 25dp (24dp item spacing + 1dp tail) count toward the composer clearance.
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 24.dp, bottom = (bottomPadding - 25.dp).coerceAtLeast(0.dp)),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        itemsIndexed(session.messages, key = { _, message -> message.id },
            contentType = { _, message -> if (message.isUser) "user" else "assistant" }) { index, message ->
            val isLast = index == session.messages.lastIndex
            if (isLast && (swipingLast || continuing)) {
                val separator = vm.continueSeparator(session)
                val base = message.content.replace(com.adong.adchat.data.rp.helper.RpMvu.PLACEHOLDER, "").trimEnd()
                val content = when {
                    !continuing -> vm.streamingContent
                    base.isEmpty() || vm.streamingContent.isEmpty() -> base + vm.streamingContent
                    else -> base + separator + vm.streamingContent
                }
                RpStreamingItem(content, vm.streamingReasoning, characterName, regexScripts, macros)
                return@itemsIndexed
            }
            RpMessageItem(
                sessionId = session.id,
                message = message,
                index = index,
                characterName = characterName,
                regexScripts = regexScripts,
                macros = macros,
                depth = session.messages.lastIndex - index,
                highlighted = message.id == highlightedMessageId,
                isLast = isLast,
                generating = vm.generating,
                swipeable = isLast && !message.isUser && !message.isError && (message.swipeCount > 1 || index > 0),
                onSwipe = vm::swipe,
                onPanelAction = onPanelAction,
                onLongPress = { onLongPress(message) },
                onEditResend = { onEditResend(message) },
                onRegenerate = vm::regenerateLast,
                onContinue = vm::continueLast,
                onRetry = vm::retryLast,
                helper = helper,
                scriptsAllowed = scriptsAllowed,
                revision = helper?.revision(message.id) ?: 0,
                templates = vm.templatesEnabled,
                worldKey = worldKey,
                buildPresentation = { content, role ->
                    vm.presentation(session, index, content, role, session.messages.lastIndex - index, regexScripts, macros, helper?.revision(message.id) ?: 0)
                }
            )
        }
        if (generatingSession && !swipingLast && !continuing && vm.generationType != RpGenerationType.Impersonate) {
            item(key = "rp-streaming") {
                RpStreamingItem(vm.streamingContent, vm.streamingReasoning, characterName, regexScripts, macros)
            }
        }
        if (!generatingSession && session.messages.lastOrNull()?.isUser == true) {
            item(key = "rp-resume") {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    AsterPillButton(
                        text = "轮到 $characterName 了 · 点按让 TA 回应",
                        compact = true,
                        onClick = vm::resumeGeneration
                    )
                }
            }
        }
        item(key = "rp-tail", contentType = "tail") { Spacer(Modifier.height(1.dp)) }
    }
}

@Composable
private fun RpHelperEngine(helper: RpTavernHelper, scripts: List<RpHelperScript>) {
    val context = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val bundle by produceState(initialValue = TavernHelperAssets.cachedBundle(), context) {
        if (value == null) value = TavernHelperAssets.bundleAsync(context)
    }
    val resolvedBundle = bundle ?: return
    val document = remember(scripts, resolvedBundle) { HtmlPreviewDocument.engine(scripts, resolvedBundle) }
    AndroidView(
        factory = { OfflineArtifactView(it) },
        modifier = Modifier.size(0.dp),
        update = {
            it.render(
                html = document,
                allowScripts = true,
                baseUrl = HtmlPreviewDocument.ORIGIN + "/",
                panelActions = null,
                onHeight = null,
                helper = helper,
                lifecycle = lifecycle,
                helperIdentity = helper.sessionId
            ) {}
        },
        onRelease = OfflineArtifactView::release
    )
}

@Composable
private fun RpSwiper(index: Int, count: Int, canGenerate: Boolean, onSwipe: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (count > 1) ConversationMessageAction(Icons.Rounded.ChevronLeft, "上一个回复", { onSwipe(-1) })
        if (count > 1) Text("${index + 1}/$count", color = MutedInk, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.semantics { contentDescription = "第 ${index + 1} 个回复，共 $count 个" })
        if (canGenerate || count > 1) ConversationMessageAction(
            Icons.Rounded.ChevronRight,
            if (canGenerate && index == count - 1) "生成新回复" else "下一个回复",
            { onSwipe(1) }
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun RpMessageItem(
    sessionId: String,
    message: RpMessage,
    index: Int,
    characterName: String,
    regexScripts: List<TavernRegexScript>,
    macros: RpMacroContext,
    depth: Int,
    isLast: Boolean,
    generating: Boolean,
    swipeable: Boolean,
    onSwipe: (Int) -> Unit,
    onPanelAction: (String) -> Unit,
    onLongPress: () -> Unit,
    onEditResend: () -> Unit,
    onRegenerate: () -> Unit,
    onContinue: () -> Unit,
    onRetry: () -> Unit,
    helper: RpTavernHelper?,
    scriptsAllowed: Boolean,
    revision: Int,
    templates: Boolean,
    worldKey: String,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier,
    buildPresentation: (String, String) -> com.adong.adchat.data.character.ProsePresentation
) {
    val user = message.isUser
    val motionEnabled = LocalAsterMotionEnabled.current
    val highlightAlpha by animateFloatAsState(
        targetValue = if (highlighted) 1f else 0f,
        animationSpec = if (motionEnabled) tween(durationMillis = if (highlighted) 180 else 420) else snap(),
        label = "rp-message-jump-highlight"
    )
    val highlightColor = AccentSoft
    var showDetails by remember(message.id) { mutableStateOf(false) }
    val latestMenu by rememberUpdatedState(onLongPress)
    val menuLabel = if (user) "你的消息操作" else "角色回复操作"
    val messageMenu = Modifier
        .pointerInput(message.id) { detectTapGestures(onLongPress = { latestMenu() }) }
        .semantics { onLongClick(menuLabel) { latestMenu(); true } }
    Row(
        modifier
            .fillMaxWidth()
            .drawBehind {
                if (highlightAlpha > 0.005f) {
                    val pad = 8.dp.toPx()
                    drawRoundRect(
                        color = highlightColor.copy(alpha = 0.65f * highlightAlpha),
                        topLeft = Offset(-pad, -pad / 2f),
                        size = Size(size.width + pad * 2f, size.height + pad),
                        cornerRadius = CornerRadius(16.dp.toPx())
                    )
                }
            },
        horizontalArrangement = if (user) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        Column(
            if (user) Modifier.widthIn(max = 520.dp) else Modifier.weight(1f).widthIn(max = 680.dp),
            horizontalAlignment = if (user) Alignment.End else Alignment.Start
        ) {
            if (message.hidden) {
                Row(
                    Modifier.padding(bottom = 8.dp).background(SurfaceInset, AsterShape.control)
                        .padding(horizontal = 10.dp, vertical = 6.dp).semantics(mergeDescendants = true) {},
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.VisibilityOff, null, tint = MutedInk, modifier = Modifier.size(16.dp))
                    Text("已隐藏 · 不发送给模型", style = MaterialTheme.typography.labelMedium, color = Ink)
                }
            }
            when {
                message.isError -> {
                    com.adong.adchat.ui.components.ConversationAuthor(error = true, name = message.name.ifBlank { characterName })
                    Text(message.errorText, color = Ink, style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.padding(top = 6.dp, start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(14.dp), tint = Danger)
                        Spacer(Modifier.width(6.dp))
                        Text("未收到有效回复", color = Danger, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                    }
                    if (!generating) Row(Modifier.padding(top = 6.dp)) {
                        ConversationMessageAction(Icons.Rounded.Refresh, "重试", onRetry, accent = true)
                        ConversationMessageAction(Icons.Rounded.MoreHoriz, "更多", onLongPress)
                    }
                }
                user -> {
                    val displayText = remember(message.content, regexScripts, macros, depth, templates, worldKey) {
                        buildPresentation(message.content, "user").blocks.joinToString("\n\n") { it.text.ifBlank { it.html.orEmpty() } }
                    }
                    Surface(
                        color = SurfaceInset,
                        contentColor = Ink,
                        shape = RoundedCornerShape(20.dp),
                        modifier = messageMenu
                    ) {
                        Column(Modifier.padding(horizontal = 15.dp, vertical = 10.dp)) {
                            com.adong.adchat.ui.components.ExpandableUserMessage(message.id, displayText)
                        }
                    }
                    Row(
                        Modifier.padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        ConversationCopyAction(message.content)
                        if (!generating) {
                            ConversationMessageAction(Icons.Rounded.Edit, "编辑重发", onEditResend)
                            ConversationMessageAction(Icons.Rounded.MoreHoriz, "更多", onLongPress)
                        }
                    }
                }
                else -> {
                    com.adong.adchat.ui.components.ConversationAuthor(
                        name = message.name.ifBlank { characterName }
                    )
                    com.adong.adchat.ui.components.ConversationReasoningPanel(
                        reasoning = message.current.reasoning, streaming = false, bodyStarted = true
                    )
                    val swipeIdx = message.currentIndex
                    key(swipeIdx) {
                        val swipeContent = message.swipes.getOrNull(swipeIdx)?.content ?: message.content
                        val presentation = remember(swipeContent, regexScripts, macros, depth, revision, templates, worldKey) {
                            buildPresentation(swipeContent, "assistant")
                        }
                        Box(messageMenu) {
                            ProseContent(
                                presentation, streaming = false, onPanelAction = onPanelAction, helper = helper,
                                messageId = index, revision = revision, heightKey = rpMessageHeightKey(sessionId, message.id, swipeIdx),
                                allowScripts = scriptsAllowed, remoteMedia = true
                            )
                        }
                    }
                    if (message.current.interrupted) {
                        Row(Modifier.padding(top = 6.dp, start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.StopCircle, null, Modifier.size(14.dp), tint = MutedInk)
                            Spacer(Modifier.width(6.dp))
                            Text("生成已中断，内容已保留", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    FlowRow(
                        Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        ConversationCopyAction(message.content)
                        if (swipeable && !generating) RpSwiper(message.currentIndex, message.swipeCount, canGenerate = index > 0, onSwipe = onSwipe)
                        if (isLast && index > 0 && !generating) {
                            if (message.current.interrupted) ConversationMessageAction(Icons.Rounded.PlayArrow, "继续生成", onContinue)
                            ConversationMessageAction(Icons.Rounded.Refresh, "重新生成", onRegenerate, accent = !message.current.interrupted)
                        }
                        if (message.current.model.isNotBlank() || message.current.usage != null) {
                            ConversationMessageAction(Icons.Outlined.Info, if (showDetails) "收起" else "详情", { showDetails = !showDetails }, accent = showDetails)
                        }
                        ConversationMessageAction(Icons.Rounded.MoreHoriz, "更多", onLongPress)
                    }
                    AnimatedVisibility(
                        visible = showDetails,
                        enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                        exit = if (motionEnabled) fadeOut(tween(110)) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                    ) {
                        Column(Modifier.fillMaxWidth().padding(top = 5.dp)) {
                            com.adong.adchat.ui.screens.RequestTransparencyPanel(message.toChatMessage())
                            message.current.usage?.let { usage -> com.adong.adchat.ui.screens.TokenUsagePanel(usage, message.current.model) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RpStreamingItem(
    content: String,
    reasoning: String,
    characterName: String,
    regexScripts: List<TavernRegexScript>,
    macros: RpMacroContext
) {
    val latestContent by rememberUpdatedState(content)
    val latestScripts by rememberUpdatedState(regexScripts)
    val latestMacros by rememberUpdatedState(macros)
    var presentation by remember { mutableStateOf<com.adong.adchat.data.character.ProsePresentation?>(null) }
    LaunchedEffect(Unit) {
        snapshotFlow { Triple(latestContent, latestScripts, latestMacros) }
            .distinctUntilChanged()
            .conflate()
            .collect { (text, scripts, macroCtx) ->
                if (text.isBlank()) {
                    presentation = null
                } else {
                    val built = withContext(kotlinx.coroutines.Dispatchers.Default) {
                        RpPresentation.build(text, "assistant", 0, scripts, macroCtx)
                    }
                    presentation = built
                }
            }
    }
    Column(Modifier.fillMaxWidth().widthIn(max = 680.dp)) {
        if (content.isNotBlank() || reasoning.isNotBlank()) com.adong.adchat.ui.components.ConversationAuthor(name = characterName)
        com.adong.adchat.ui.components.ConversationReasoningPanel(
            reasoning = reasoning, streaming = true, bodyStarted = content.isNotBlank()
        )
        if (content.isBlank()) {
            if (reasoning.isBlank()) com.adong.adchat.ui.components.ConversationThinkingIndicator()
        } else {
            presentation?.let { current ->
                ProseContent(current, streaming = true, allowScripts = false, remoteMedia = true)
            }
            com.adong.adchat.ui.screens.ModelWorkingFoot("正在书写…")
        }
    }
}

@Composable
private fun RpMessageMenu(
    message: RpMessage,
    isLast: Boolean,
    onEdit: () -> Unit,
    onRewrite: () -> Unit,
    onHide: () -> Unit,
    onBranch: () -> Unit,
    onDeleteSwipe: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    AdActionSheet(
        title = if (message.isUser) "你的消息" else message.name.ifBlank { "角色回复" },
        subtitle = message.content.take(40).replace('\n', ' ').ifBlank { "空消息" },
        actions = buildList {
            if (!message.isError) add(AdActionOption("edit", "编辑", "直接修改这条消息，之后的剧情保留", Icons.Rounded.Edit))
            add(AdActionOption("hide", if (message.hidden) "取消隐藏" else "隐藏", "隐藏的消息仍显示，但不再发给模型", Icons.Rounded.VisibilityOff))
            add(AdActionOption("branch", "从这里分支", "复制到此为止的剧情，开一段新的", Icons.Rounded.CallSplit))
            if (!message.isUser) add(AdActionOption("rewrite", "回到这条之前", "删除这条及之后的消息", Icons.Rounded.Undo))
            if (isLast && message.swipeCount > 1) add(AdActionOption("swipe", "删除当前版本", "只删除这一个回复版本", Icons.Rounded.DeleteSweep))
            add(AdActionOption("delete", "删除这条", "只删除这一条，之后的剧情保留", Icons.Rounded.DeleteOutline, destructive = true))
        },
        onAction = {
            when (it.id) {
                "edit" -> onEdit()
                "hide" -> onHide()
                "branch" -> onBranch()
                "rewrite" -> onRewrite()
                "swipe" -> onDeleteSwipe()
                "delete" -> onDelete()
            }
        },
        onDismiss = onDismiss
    )
}

@Composable
private fun RpTextSheet(
    title: String,
    subtitle: String,
    initial: String,
    singleLine: Boolean = false,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember(title, initial) { mutableStateOf(initial) }
    AsterOptionsSheet(title = title, subtitle = subtitle, onDismiss = onDismiss, headerIcon = Icons.Rounded.Edit) {
        AsterTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = singleLine,
            minLines = if (singleLine) 1 else 4,
            showClearButton = singleLine,
            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
        )
        AsterPrimaryButton("保存", enabled = text.isNotBlank(), onClick = { onSave(text) }, modifier = Modifier.fillMaxWidth())
    }
}

private fun worldSummary(vm: RpViewModel, session: RpSession): String {
    val chat = session.chatLorebookIds.size
    val global = vm.globalLorebookIds.size
    val card = if (session.config.card.worldBook.entries.isNotEmpty() && session.cardBookEnabled) "角色卡 · " else ""
    return "${card}聊天 $chat 本 · 全局 $global 本"
}

@Composable
private fun RpEditSheet(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember(initial) { mutableStateOf(initial) }
    AsterOptionsSheet(title = "编辑消息", subtitle = "保存后直接替换当前版本", onDismiss = onDismiss, headerIcon = Icons.Rounded.Edit) {
        AsterTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = false,
            minLines = 4,
            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
        )
        AsterPrimaryButton("保存", enabled = text.isNotBlank(), onClick = { onSave(text) }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun RpAuthorsNoteSheet(note: RpAuthorsNote, onSave: (RpAuthorsNote) -> Unit, onDismiss: () -> Unit) {
    var text by remember(note) { mutableStateOf(note.text) }
    var depth by remember(note) { mutableStateOf(note.depth.toString()) }
    var interval by remember(note) { mutableStateOf(note.interval.toString()) }
    var position by remember(note) { mutableStateOf(note.position) }
    AsterOptionsSheet(title = "作者注释", subtitle = "每隔几轮插入一次的固定提示，对应酒馆 Author's Note", onDismiss = onDismiss, headerIcon = Icons.Rounded.StickyNote2) {
        RpField("内容", text, { text = it }, "例如：保持悬疑氛围，{{char}} 不会轻易透露秘密", minLines = 3)
        AsterSegmentedControl(
            labels = listOf("聊天中", "主提示后", "主提示前"),
            selectedIndex = when (position) { RpNotePosition.InChat -> 0; RpNotePosition.AfterMain -> 1; RpNotePosition.BeforeMain -> 2 },
            onSelect = { position = listOf(RpNotePosition.InChat, RpNotePosition.AfterMain, RpNotePosition.BeforeMain)[it] }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { RpField("插入深度", depth, { depth = it.filter(Char::isDigit) }, "4", singleLine = true, numeric = true) }
            Box(Modifier.weight(1f)) { RpField("间隔轮数", interval, { interval = it.filter(Char::isDigit) }, "1（0 为关闭）", singleLine = true, numeric = true) }
        }
        AsterPrimaryButton("保存", onClick = {
            onSave(note.copy(text = text, depth = depth.toIntOrNull() ?: 4, interval = interval.toIntOrNull() ?: 1, position = position))
        }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun RpPersonaSheet(vm: RpViewModel, session: RpSession, onDismiss: () -> Unit) {
    val resolved = vm.resolvedPersona(session)
    var editing by remember { mutableStateOf<RpPersona?>(null) }
    var deleteCandidate by remember { mutableStateOf<RpPersona?>(null) }
    val motionEnabled = LocalAsterMotionEnabled.current
    AsterOptionsSheet(title = "你的身份", subtitle = "选择本段剧情使用的名字和人设", onDismiss = onDismiss, headerIcon = Icons.Rounded.Person) {
        val current = editing
        if (current != null) {
            var name by remember(current.id) { mutableStateOf(current.name) }
            var description by remember(current.id) { mutableStateOf(current.description) }
            var position by remember(current.id) { mutableStateOf(current.position) }
            var depth by remember(current.id) { mutableStateOf(current.depth.toString()) }
            RpField("名字", name, { name = it }, "你在剧情中的名字", singleLine = true)
            RpField("人设", description, { description = it }, "外貌、身份、与角色的关系…", minLines = 3)
            Text("插入位置", color = Ink, style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    RpPersonaPosition.InPrompt to "提示词中", RpPersonaPosition.AtDepth to "按深度",
                    RpPersonaPosition.TopAuthorsNote to "作者注释前", RpPersonaPosition.BottomAuthorsNote to "作者注释后",
                    RpPersonaPosition.None to "不插入"
                ).forEach { (value, label) -> AsterPillButton(label, compact = true, selected = position == value, onClick = { position = value }) }
            }
            AnimatedVisibility(
                visible = position == RpPersonaPosition.AtDepth,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(tween(110)) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
            ) {
                RpField("深度", depth, { depth = it.filter(Char::isDigit) }, "2", singleLine = true, numeric = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AsterPillButton("取消", onClick = { editing = null }, modifier = Modifier.weight(1f))
                AsterPrimaryButton("保存", enabled = name.isNotBlank(), onClick = {
                    vm.savePersona(current.copy(name = name.trim(), description = description, position = position, depth = depth.toIntOrNull() ?: 2))
                    editing = null
                }, modifier = Modifier.weight(1f))
            }
        } else {
            val library = vm.personas
            val defaultId = vm.personaStore.library().defaultId
            library.forEach { persona ->
                val active = resolved?.persona?.id == persona.id
                val tags = listOfNotNull(
                    "默认".takeIf { persona.id == defaultId },
                    "已锁定本剧情".takeIf { session.personaId == persona.id },
                    "已绑定此角色卡".takeIf { session.cardKey in persona.connections }
                ).joinToString(" · ")
                RpPresetOption(persona.name, listOf(tags, persona.description.take(40)).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "无人设" }, active) {
                    vm.lockPersona(persona.id)
                }
                AnimatedVisibility(
                    visible = active,
                    enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                    exit = if (motionEnabled) fadeOut(tween(110)) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
                    ) {
                        AsterPillButton("编辑", compact = true, onClick = { editing = persona })
                        if (persona.id != defaultId) AsterPillButton("设为默认", compact = true, onClick = { vm.setDefaultPersona(persona.id) })
                        AsterPillButton(
                            if (session.cardKey in persona.connections) "解除绑定" else "绑定此角色卡", compact = true,
                            onClick = { vm.connectPersonaToCard(persona.id, session.cardKey !in persona.connections) }
                        )
                        if (session.personaId == persona.id) AsterPillButton("解除锁定", compact = true, onClick = { vm.lockPersona(null) })
                        AsterPillButton("删除", compact = true, destructive = true, onClick = { deleteCandidate = persona })
                    }
                }
            }
            if (library.isEmpty()) {
                Surface(color = Surface, shape = AsterShape.card, border = BorderStroke(0.8.dp, Hairline), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "当前使用：${resolved?.persona?.name ?: RpPersona.DEFAULT_NAME}（来自设置中的用户名）",
                        color = MutedInk,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
            AsterPrimaryButton("新建身份", icon = Icons.Rounded.Add, onClick = { editing = RpPersona(name = vm.userName()) }, modifier = Modifier.fillMaxWidth())
        }
    }
    deleteCandidate?.let { persona ->
        AdConfirmDialog(
            title = "删除身份「${persona.name}」？",
            message = "删除后无法恢复；已绑定的角色卡与剧情会自动回退至默认身份。",
            confirmLabel = "删除",
            dismissLabel = "取消",
            icon = Icons.Rounded.DeleteOutline,
            destructive = true,
            onConfirm = { vm.deletePersona(persona.id); deleteCandidate = null },
            onDismiss = { deleteCandidate = null }
        )
    }
}

@Composable
private fun RpConfigSheet(
    config: RpConfig,
    session: RpSession,
    vm: RpViewModel,
    regexEnabled: Boolean,
    helper: RpTavernHelper?,
    onConfigChange: (RpConfig) -> Unit,
    onImportCard: () -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit
) {
    val card = config.card
    AsterOptionsSheet(
        title = "角色与设定",
        subtitle = "导入角色卡，或自己写下角色与开场。",
        onDismiss = onDismiss,
        headerIcon = Icons.Rounded.Tune
    ) {
        AsterSegmentedControl(
            labels = listOf("角色卡", "纯文本"),
            selectedIndex = if (config.source == RpSource.CharacterCard) 0 else 1,
            onSelect = { onConfigChange(config.copy(source = if (it == 0) RpSource.CharacterCard else RpSource.Text)) }
        )
        if (config.source == RpSource.CharacterCard) {
            AsterPillButton(
                text = if (card.imported) "重新导入角色卡" else "导入角色卡",
                icon = Icons.Rounded.FileUpload,
                onClick = onImportCard,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "支持 JSON、PNG 和 CHARX，导入后可编辑。",
                color = MutedInk,
                style = MaterialTheme.typography.bodySmall
            )
        }

        RpField("角色或剧情名称", card.name, { onConfigChange(config.copy(card = card.copy(name = it))) }, "例如：艾莉娅 / 迷雾之城", singleLine = true)
        RpField("背景与世界观", card.description, { onConfigChange(config.copy(card = card.copy(description = it))) }, "背景设定、世界规则、人物外貌与关系…", minLines = 3)
        RpField("性格", card.personality, { onConfigChange(config.copy(card = card.copy(personality = it))) }, "语气、性格、行为倾向…", minLines = 2)
        RpField("场景", card.scenario, { onConfigChange(config.copy(card = card.copy(scenario = it))) }, "当前情境与开场环境…", minLines = 2)
        RpField("开场白", config.opening, { onConfigChange(config.copy(opening = it)) }, "第一段由角色发出的开场（可选）", minLines = 2, maxHeight = 180.dp)
        if (config.opening.isNotBlank() && OPENING_HTML.containsMatchIn(config.opening)) {
            Surface(
                color = Surface,
                shape = AsterShape.card,
                border = BorderStroke(0.8.dp, Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("开场白预览", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                    val preview = remember(config.opening, config.card.name, regexEnabled, session.cardRegexAllowed) {
                        val previewSession = session.copy(config = config)
                        RpPresentation.build(config.opening, "assistant", 0, vm.regexScripts(previewSession), vm.macroContext(previewSession))
                    }
                    val allowed = vm.scriptsAllowed(session)
                    ProseContent(preview, streaming = false, helper = helper.takeIf { allowed }, messageId = 0, allowScripts = allowed, remoteMedia = true)
                }
            }
        }
        RpCardAdvanced(config, onConfigChange)

        if (config.source == RpSource.CharacterCard && card.imported) {
            RpCardMetadata(card, session, vm)
        }

        AsterPrimaryButton(
            text = "应用设定",
            onClick = onApply,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun RpCardMetadata(card: CharacterCard, session: RpSession, vm: RpViewModel) {
    val helpers = RpCardExtensions.helperScripts(card, null).count { it.content.isNotBlank() }
    val regex = RpCardExtensions.scripts(card).size
    val byline = listOf(card.creator, card.characterVersion).filter { it.isNotBlank() }.joinToString(" · ")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("角色卡信息", color = MutedInk, style = MaterialTheme.typography.labelMedium)
        if (card.creatorNotes.isNotBlank()) {
            Text("作者备注", color = Ink, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
            Text(card.creatorNotes, color = MutedInk, style = MaterialTheme.typography.bodySmall)
        }
        if (card.tags.isNotEmpty()) {
            Text("标签：${card.tags.joinToString("、")}", color = MutedInk, style = MaterialTheme.typography.bodySmall)
        }
        if (byline.isNotBlank()) {
            Text(byline, color = MutedInk, style = MaterialTheme.typography.bodySmall)
        }
        if (helpers > 0 || regex > 0) {
            val allowed = session.cardScriptsAllowed == true || session.cardRegexAllowed == true
            ComposerToolToggle(
                icon = Icons.Rounded.Code,
                title = "允许角色卡前端脚本与正则",
                subtitle = "包含 $regex 条正则、$helpers 个前端脚本；在离线沙箱运行",
                checked = allowed,
                onCheckedChange = { vm.setCardPermissions(regex = it, scripts = it) }
            )
        }
        if (card.worldBook.entries.isNotEmpty()) {
            Text("世界书 ${card.worldBook.entries.count { it.enabled }}/${card.worldBook.entries.size} 条启用", color = MutedInk, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun RpCardAdvanced(config: RpConfig, onConfigChange: (RpConfig) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val motionEnabled = LocalAsterMotionEnabled.current
    val card = config.card
    AsterPillButton(if (open) "收起高级设定" else "高级设定：示例对话、系统提示", icon = if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
        compact = true, onClick = { open = !open }, modifier = Modifier.fillMaxWidth())
    AnimatedVisibility(
        visible = open,
        enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
        exit = if (motionEnabled) fadeOut(tween(110)) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RpField("示例对话", card.mesExample, { onConfigChange(config.copy(card = card.copy(mesExample = it))) }, "<START>\n{{user}}: …\n{{char}}: …", minLines = 3, maxHeight = 220.dp)
            RpField("角色系统提示", card.systemPrompt, { onConfigChange(config.copy(card = card.copy(systemPrompt = it))) }, "覆盖预设主提示；用 {{original}} 保留原文", minLines = 2, maxHeight = 180.dp)
            RpField("历史后指令", card.postHistory, { onConfigChange(config.copy(card = card.copy(postHistory = it))) }, "放在聊天记录之后的指令（Post-History Instructions）", minLines = 2, maxHeight = 180.dp)
        }
    }
}

@Composable
private fun RpField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxHeight: androidx.compose.ui.unit.Dp? = null,
    numeric: Boolean = false
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = Ink, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
        AsterTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            singleLine = singleLine,
            minLines = minLines,
            showClearButton = singleLine && !numeric,
            keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
            modifier = Modifier.fillMaxWidth().then(
                if (maxHeight != null) Modifier.heightIn(max = maxHeight) else Modifier
            )
        )
    }
}

@Composable
private fun RpPresetPickerSheet(
    presets: List<TavernPresetSummary>,
    selectedId: String?,
    onSelect: (String?) -> Unit,
    onImport: () -> Unit,
    onEdit: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    AsterOptionsSheet(
        title = "选择预设",
        subtitle = "复用酒馆预设的提示词与正则",
        onDismiss = onDismiss,
        headerIcon = Icons.Rounded.AutoStories
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AsterPillButton("导入预设", icon = Icons.Rounded.FileUpload, onClick = onImport, modifier = Modifier.weight(1f))
            if (onEdit != null) AsterPillButton("编辑当前预设", icon = Icons.Rounded.Edit, primary = true, onClick = onEdit, modifier = Modifier.weight(1f))
        }
        RpPresetOption("无预设", "仅使用角色设定与基础指令", selectedId == null) { onSelect(null) }
        presets.forEach { preset ->
            RpPresetOption(
                title = preset.name,
                subtitle = "${preset.enabledPromptCount}/${preset.promptCount} 提示词 · ${preset.enabledRegexCount} 正则",
                selected = preset.id == selectedId,
                onClick = { onSelect(preset.id) }
            )
        }
    }
}

@Composable
private fun RpPresetOption(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember(title) { MutableInteractionSource() }
    Surface(
        onClick = rememberAsterClick(onClick),
        interactionSource = interaction,
        color = if (selected) AccentSoft else Color.Transparent,
        shape = AsterShape.control,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { this.selected = selected }
            .appleSpringPressable(pressedScale = 0.98f, enableHaptics = false, interactionSource = interaction)
    ) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = if (selected) OnAccentSoft else Ink, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, color = if (selected) OnAccentSoft else MutedInk, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.width(10.dp))
            AsterCheckCircle(selected = selected, size = 24.dp)
        }
    }
}

@Composable
private fun RpWorldBookSheet(vm: RpViewModel, session: RpSession, onNotice: (String) -> Unit, onDismiss: () -> Unit) {
    val cardKey = session.cardKey
    val cardBookId = vm.lorebooks.firstOrNull { it.source == com.adong.adchat.data.rp.RpLorebookSource.Card && it.cardKey == cardKey }?.id
    com.adong.adchat.ui.components.WorldBookLibrarySheet(
        title = "世界书",
        subtitle = "与对话共享书库 · 全局书对所有剧情生效；聊天书只对本段剧情生效",
        books = vm.lorebooks,
        boundIds = session.chatLorebookIds.toSet(),
        globalIds = vm.globalLorebookIds,
        boundLabel = "绑定本剧情",
        boundActiveLabel = "已绑定本剧情",
        globalLabel = "全局启用",
        globalActiveLabel = "全局启用中",
        cardBookId = cardBookId,
        headerExtra = if (session.config.card.worldBook.entries.isNotEmpty()) {
            {
                ComposerToolToggle(
                    Icons.Rounded.AutoStories,
                    "角色卡自带世界书",
                    "${session.config.card.worldBook.entries.size} 条 · 已保存到世界书库，可在其他剧情复用",
                    session.cardBookEnabled,
                    vm::setCardBookEnabled
                )
            }
        } else null,
        onImport = { bytes, fileName -> vm.importLorebook(bytes, fileName, bindToChat = true) },
        onToggleBound = vm::setChatLorebook,
        onToggleGlobal = vm::setGlobalLorebook,
        onToggleEntry = vm::setLorebookEntryEnabled,
        onSetAllEntries = vm::setLorebookAllEntriesEnabled,
        onRename = vm::renameLorebook,
        onDelete = vm::deleteLorebook,
        onNotice = onNotice,
        onDismiss = onDismiss
    )
}

/** Empty state in the chat page's language: mark, one line, one primary pill. */
@Composable
private fun RpEmpty(
    modifier: Modifier = Modifier,
    title: String = "开始一段剧情",
    subtitle: String = "导入酒馆角色卡，或用文字描述世界观与人物。",
    onNew: (() -> Unit)?,
    onConfigure: (() -> Unit)? = null
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp).verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            com.adong.adchat.ui.components.AsterMark(
                Modifier.size(48.dp).claudeBreathingFloat(amplitudeDp = 1.5.dp, durationMillis = 2000)
            )
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.headlineMedium, color = Ink, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MutedInk, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            if (onNew != null) {
                Spacer(Modifier.height(20.dp))
                AsterPillButton(text = "新建剧情", icon = Icons.Rounded.Add, primary = true, onClick = onNew)
            } else if (onConfigure != null) {
                Spacer(Modifier.height(16.dp))
                AsterPillButton(text = "角色与设定", icon = Icons.Rounded.Tune, onClick = onConfigure)
            }
        }
    }
}

/** Composer "+" sheet, grouped clearly by immediate writing actions, role/world setup, and generation toggles. */
@Composable
private fun RpToolsSheet(
    vm: RpViewModel,
    session: RpSession,
    injectionStrategy: String,
    injectionEntryCount: Int,
    narrativeStylePackEnabled: Boolean = false,
    onModel: () -> Unit,
    onPreset: () -> Unit,
    onWorld: () -> Unit,
    onPersona: () -> Unit,
    onNote: () -> Unit,
    onConfig: () -> Unit,
    onConfigureInjection: () -> Unit,
    onDismiss: () -> Unit
) {
    val canContinue = session.messages.lastOrNull()?.let { !it.isUser && !it.isError } == true
    val cardHasExtensions = remember(session.config.card) {
        RpCardExtensions.scripts(session.config.card).isNotEmpty() ||
            RpCardExtensions.helperScripts(session.config.card, null).any { it.content.isNotBlank() }
    }
    AsterOptionsSheet(title = "剧情工具", subtitle = session.title.ifBlank { "当前剧情" }, onDismiss = onDismiss, headerIcon = Icons.Rounded.TheaterComedy) {
        val perRow = if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f ||
            androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 360) 1 else 2
        AsterSectionLabel("本轮写作")
        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = perRow,
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ConversationSheetAction(Icons.Rounded.FastForward, "继续写", canContinue && !vm.generating, { onDismiss(); vm.continueLast() }, Modifier.weight(1f), "接着上一条写")
            ConversationSheetAction(Icons.Rounded.EditNote, "代写", !vm.generating, { onDismiss(); vm.impersonate() }, Modifier.weight(1f), "替你写一句")
        }
        AsterSectionLabel("角色与世界设定")
        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = perRow,
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ConversationSheetAction(Icons.Rounded.Hub, "模型", true, onModel, Modifier.weight(1f), session.model.ifBlank { "未选择" })
            ConversationSheetAction(Icons.Rounded.AutoStories, "预设", true, onPreset, Modifier.weight(1f), vm.presetFor(session.config)?.name ?: "未选择")
        }
        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = perRow,
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ConversationSheetAction(Icons.Rounded.Public, "世界书", true, onWorld, Modifier.weight(1f), worldSummary(vm, session))
            ConversationSheetAction(Icons.Rounded.Person, "你的身份", true, onPersona, Modifier.weight(1f), vm.userName())
        }
        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = perRow,
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ConversationSheetAction(Icons.Rounded.StickyNote2, "作者注释", true, onNote, Modifier.weight(1f), session.authorsNote.text.take(14).ifBlank { "未设置" })
            ConversationSheetAction(Icons.Rounded.Tune, "角色与设定", true, onConfig, Modifier.weight(1f), session.config.card.name.ifBlank { "未设置" })
        }
        AsterSectionLabel("生成选项")
        ComposerToolToggle(Icons.Rounded.AutoStories, "自动记忆", "整理分层摘要，让长剧情记得前文", session.memoryEnabled, vm::setMemoryEnabled)
        RpMemoryPanel(vm, session)
        ComposerToolToggle(Icons.Rounded.FindReplace, "正则脚本", "应用预设与角色卡中的酒馆正则替换", vm.tavernRegexEnabled, vm::setRegexEnabled)
        ComposerToolToggle(Icons.Rounded.Code, "提示词模板", "执行 <% %> 模板与 [GENERATE]/[RENDER] 世界书条目", vm.templatesEnabled, vm::updateTemplatesEnabled)
        if (cardHasExtensions) {
            val scriptsAllowed = session.cardScriptsAllowed == true || session.cardRegexAllowed == true
            ComposerToolToggle(
                Icons.Rounded.Extension,
                "角色卡脚本权限",
                "允许本角色卡的离线状态栏脚本与内置正则",
                scriptsAllowed
            ) { vm.setCardPermissions(regex = it, scripts = it) }
        }
        ComposerToolToggle(
            Icons.Rounded.AutoAwesome,
            "注入预设",
            when {
                session.injectionEnabled && narrativeStylePackEnabled ->
                    "$injectionStrategy · $injectionEntryCount 项 + 核心文风包（保留角色卡与世界书）"
                !session.injectionEnabled && narrativeStylePackEnabled ->
                    "核心文风包已独立开启（未启越狱隧道 · 可在下方配置）"
                else ->
                    "$injectionStrategy · $injectionEntryCount 项生效（保留角色卡与世界书）"
            },
            session.injectionEnabled,
            vm::setInjectionEnabled
        )
        AsterPillButton(
            text = "配置注入策略与条目",
            icon = Icons.Rounded.Tune,
            compact = true,
            onClick = onConfigureInjection,
            modifier = Modifier.fillMaxWidth()
        )
        if (vm.lastWorldEntries.isNotEmpty()) {
            Text("上次请求触发的世界书条目：${vm.lastWorldEntries.joinToString("、")}", color = MutedInk, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * Hosts the "back to bottom" button's scroll tracking. That tracker updates state on every frame of a
 * downward scroll; reading it here keeps those updates from recomposing the whole RP screen.
 */
@Composable
private fun RpJumpToBottom(
    listState: androidx.compose.foundation.lazy.LazyListState,
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier
) {
    val visible = com.adong.adchat.ui.components.rememberTowardBottomScrollVisible(listState)
    com.adong.adchat.ui.components.ConversationJumpToBottom(
        visible = visible, loading = loading, onClick = onClick, modifier = modifier,
        fadeMillisIn = 220, fadeMillisOut = 220
    )
}

/** Memory status, summary preview and clear — lives with the memory switch in the tools sheet. */
@Composable
private fun RpMemoryPanel(vm: RpViewModel, session: RpSession, initiallyExpanded: Boolean = false) {
    if (!session.memoryEnabled) return
    val motionEnabled = LocalAsterMotionEnabled.current
    var showSummary by remember { mutableStateOf(initiallyExpanded) }
    var confirmClear by remember { mutableStateOf(false) }
    var editing by remember(session.id) { mutableStateOf<String?>(null) }
    var editingOriginal by remember(session.id) { mutableStateOf<RpMemoryState?>(null) }
    var revision by remember(session.id) { mutableIntStateOf(0) }
    var conflict by remember { mutableStateOf(false) }
    val preview by produceState<RpMemoryState?>(null, session.id, session.messages, vm.memoryStatus, revision) {
        value = vm.memoryPreview(session)
    }
    val summary = preview?.summary
    val covered = preview?.coveredUntilId?.let { id -> session.messages.indexOfFirst { it.id == id } + 1 } ?: 0
    Text(if (covered > 0) "摘要覆盖到第 $covered 条消息。最近 4 条有效消息保留原文。"
        else "积累 6 条有效消息后开始整理，最近 4 条保留原文。", color = MutedInk, style = MaterialTheme.typography.bodySmall)
    if (vm.memoryStatus.isNotBlank()) Text(vm.memoryStatus, color = MutedInk, style = MaterialTheme.typography.bodySmall)
    if (summary.isNullOrBlank()) {
        if (session.messages.size >= RpMemory.MIN_MESSAGES) AsterPillButton("立即整理", enabled = !vm.memoryBusy && !vm.generating,
            icon = Icons.Rounded.Refresh, compact = true, onClick = vm::summarizeNow)
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AsterPillButton(if (showSummary) "收起摘要" else "查看摘要 · ${summary.length} 字", compact = true, selected = showSummary,
            onClick = { showSummary = !showSummary })
        AsterPillButton("修订", compact = true, enabled = !vm.memoryBusy && !vm.generating,
            onClick = { editing = summary; editingOriginal = preview; conflict = false })
        if (session.messages.size - covered >= RpMemory.MIN_MESSAGES) {
            AsterPillButton("立即整理", enabled = !vm.memoryBusy && !vm.generating && editing == null,
                icon = Icons.Rounded.Refresh, compact = true, onClick = vm::summarizeNow)
        }
        AsterPillButton("清空", compact = true, destructive = true, onClick = { confirmClear = true })
    }
    editing?.let { text ->
        RpField("修改摘要 · ${text.length}/3000", text, { if (it.length <= 3000) editing = it },
            "修正角色关系或遗漏的线索", minLines = 4, maxHeight = 260.dp)
        if (conflict) Text("剧情已变更，请重新打开摘要再试。", color = Danger, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AsterPillButton("取消", compact = true, onClick = { editing = null })
            AsterPillButton("保存修订", compact = true, primary = true, enabled = text.isNotBlank(), onClick = {
                if (editingOriginal?.let { vm.reviseMemory(session.id, it, text) } == true) {
                    revision++
                    editing = null
                    showSummary = true
                } else conflict = true
            })
        }
    }
    AnimatedVisibility(
        visible = showSummary && editing == null,
        enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
        exit = if (motionEnabled) fadeOut(tween(110)) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
    ) {
        Surface(
            color = SurfaceInset.copy(alpha = 0.6f), shape = AsterShape.control,
            border = BorderStroke(0.8.dp, Hairline.copy(alpha = 0.6f)), modifier = Modifier.fillMaxWidth()
        ) { Text(summary, Modifier.padding(12.dp), color = Ink, style = MaterialTheme.typography.bodySmall) }
    }
    if (confirmClear) {
        AdConfirmDialog(
            title = "清空自动记忆摘要？",
            message = "已整理的分层摘要将被清空，后续会按当前对话重新积累。",
            confirmLabel = "清空",
            dismissLabel = "取消",
            icon = Icons.Rounded.DeleteOutline,
            destructive = true,
            onConfirm = { showSummary = false; editing = null; revision++; vm.clearMemory(session.id); confirmClear = false },
            onDismiss = { confirmClear = false }
        )
    }
}
