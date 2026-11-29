package com.adong.adchat

import android.content.Intent
import android.os.Bundle
import android.view.HapticFeedbackConstants
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.adong.adchat.data.Conversation
import com.adong.adchat.data.THEME_MODE_SYSTEM
import com.adong.adchat.island.IslandService
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.media.MediaDownloadViewModel
import com.adong.adchat.ui.rp.RpScreen
import com.adong.adchat.ui.rp.RpViewModel
import com.adong.adchat.ui.screens.ChatScreen
import com.adong.adchat.ui.screens.DrawScreen
import com.adong.adchat.ui.screens.MediaDownloadScreen
import com.adong.adchat.ui.screens.SettingsScreen
import com.adong.adchat.ui.screens.StoryScreen
import com.adong.adchat.ui.story.StoryViewModel
import com.adong.adchat.ui.theme.*
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class MediaHistoryOpenRequest(
    val historyId: String? = null,
    val localPath: String? = null,
    val token: Long = System.nanoTime()
)

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private var pendingMediaShare by mutableStateOf<String?>(null)
    private var pendingMediaHistory by mutableStateOf<MediaHistoryOpenRequest?>(null)
    private var pendingIslandSettings by mutableStateOf(false)
    private var pendingIslandChatHandoff by mutableStateOf<Triple<String, String, String>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyIncomingIntent(intent)
        enableEdgeToEdge()
        if (com.adong.adchat.island.IslandPermissions.isEnabled(this) &&
            com.adong.adchat.island.IslandPermissions.isReady(this)
        ) com.adong.adchat.island.IslandService.start(this)
        setContent {
            val themeMode = viewModel.appConfig.themeMode
            val dark = com.adong.adchat.ui.theme.themeIsDark(themeMode)
            // Re-sync when the mode changes even if its current effective colour stays the same
            // (for example, fixed dark -> system while the device is already dark). The island
            // keeps an explicit override, so it must receive the mode transition itself.
            LaunchedEffect(dark, themeMode) {
                enableEdgeToEdge(
                    statusBarStyle = if (dark) androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                                     else androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                    navigationBarStyle = if (dark) androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                                         else androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                )
                IslandService.syncTheme(
                    this@MainActivity,
                    dark,
                    followSystem = themeMode == THEME_MODE_SYSTEM
                )
            }
            CompositionLocalProvider(LocalAsterMotionEnabled provides rememberAsterMotionEnabled()) {
                AsterTheme(themeMode = themeMode) {
                    AsterApp(
                        vm = viewModel,
                        incomingMediaText = pendingMediaShare,
                        onMediaTextConsumed = {
                            pendingMediaShare = null
                            clearSharedMediaIntent(intent)
                        },
                        mediaHistoryRequest = pendingMediaHistory,
                        onMediaHistoryConsumed = {
                            pendingMediaHistory = null
                            clearMediaHistoryIntent(intent)
                        },
                        openIslandSettings = pendingIslandSettings,
                        onIslandSettingsConsumed = {
                            pendingIslandSettings = false
                            if (intent?.action == IslandService.ACTION_OPEN_SETTINGS) intent.action = null
                        },
                        islandChatHandoff = pendingIslandChatHandoff,
                        onIslandChatHandoffConsumed = {
                            pendingIslandChatHandoff = null
                            if (intent?.action == IslandService.ACTION_CONTINUE_IN_CHAT) {
                                intent.action = null
                                intent.removeExtra(IslandService.EXTRA_CHAT_SOURCE)
                                intent.removeExtra(IslandService.EXTRA_CHAT_RESULT)
                                intent.removeExtra(IslandService.EXTRA_CHAT_ACTION)
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIncomingIntent(intent)
    }

    private fun applyIncomingIntent(intent: Intent?) {
        extractSharedMediaText(intent)?.let { pendingMediaShare = it }
        extractMediaHistoryRequest(intent)?.let { pendingMediaHistory = it }
        if (intent?.action == IslandService.ACTION_OPEN_SETTINGS) {
            pendingIslandSettings = true
        }
        extractIslandChatHandoff(intent)?.let { pendingIslandChatHandoff = it }
    }

    private fun extractIslandChatHandoff(intent: Intent?): Triple<String, String, String>? {
        if (intent?.action != IslandService.ACTION_CONTINUE_IN_CHAT) return null
        val source = intent.getStringExtra(IslandService.EXTRA_CHAT_SOURCE).orEmpty().trim()
        if (source.isBlank()) return null
        val result = intent.getStringExtra(IslandService.EXTRA_CHAT_RESULT).orEmpty().trim()
        val actionLabel = intent.getStringExtra(IslandService.EXTRA_CHAT_ACTION).orEmpty().trim()
        return Triple(source, result, actionLabel)
    }
}

internal fun extractSharedMediaText(intent: Intent?): String? = when (intent?.action) {
    Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
    Intent.ACTION_VIEW -> intent.dataString
    else -> null
}?.trim()?.takeIf { it.isNotBlank() }

internal fun clearSharedMediaIntent(intent: Intent?) {
    if (intent == null) return
    if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_VIEW) {
        intent.action = null
        intent.removeExtra(Intent.EXTRA_TEXT)
        intent.data = null
    }
}

internal fun extractMediaHistoryRequest(intent: Intent?): MediaHistoryOpenRequest? {
    if (intent?.action != IslandService.ACTION_OPEN_MEDIA_HISTORY) return null
    val historyId = intent.getStringExtra(IslandService.EXTRA_MEDIA_HISTORY_ID)?.trim()?.takeIf { it.isNotBlank() }
    val localPath = intent.getStringExtra(IslandService.EXTRA_MEDIA_LOCAL_PATH)?.trim()?.takeIf { it.isNotBlank() }
    return MediaHistoryOpenRequest(historyId = historyId, localPath = localPath)
}

internal fun clearMediaHistoryIntent(intent: Intent?) {
    if (intent == null) return
    if (intent.action == IslandService.ACTION_OPEN_MEDIA_HISTORY) {
        intent.action = null
        intent.removeExtra(IslandService.EXTRA_MEDIA_HISTORY_ID)
        intent.removeExtra(IslandService.EXTRA_MEDIA_LOCAL_PATH)
    }
}

internal enum class AppPage(val label: String, val icon: ImageVector) {
    Chat("对话", Icons.Rounded.Forum),
    Rp("剧情", Icons.Rounded.TheaterComedy),
    Story("故事", Icons.Rounded.AutoStories),
    Draw("创作", Icons.Rounded.AutoAwesome),
    Media("下载", Icons.Rounded.DownloadForOffline),
    Settings("设置", Icons.Rounded.Tune)
}

private class TransitionZIndexHolder {
    var current: Float = 0f
}

@Composable
private fun AsterApp(
    vm: MainViewModel,
    incomingMediaText: String?,
    onMediaTextConsumed: () -> Unit,
    mediaHistoryRequest: MediaHistoryOpenRequest? = null,
    onMediaHistoryConsumed: () -> Unit = {},
    openIslandSettings: Boolean,
    onIslandSettingsConsumed: () -> Unit,
    islandChatHandoff: Triple<String, String, String>? = null,
    onIslandChatHandoffConsumed: () -> Unit = {},
) {
    var page by rememberSaveable { mutableStateOf(AppPage.Chat) }
    if (!vm.appConfig.userNamePromptDone) {
        UserNamePromptDialog(
            mode = UserNamePromptMode.Onboarding,
            currentName = vm.appConfig.userName,
            onConfirm = vm::setUserName,
            onSkip = vm::skipUserNamePrompt
        )
    }
    val pageStates = rememberSaveableStateHolder()
    val mediaVm: MediaDownloadViewModel = viewModel()
    val storyVm: StoryViewModel = viewModel()
    val rpVm: RpViewModel = viewModel()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showStoryCreator by rememberSaveable { mutableStateOf(false) }
    var storyTitle by rememberSaveable { mutableStateOf("") }
    var mediaLoadedOnce by remember { mutableStateOf(false) }

    val isDrawerOpen by remember(drawerState) {
        derivedStateOf { drawerState.isOpen || drawerState.targetValue == DrawerValue.Open }
    }
    val motionEnabled = LocalAsterMotionEnabled.current

    val pageBackProgress = remember { Animatable(0f) }
    var pageBackEdgeSign by remember { mutableFloatStateOf(1f) }
    var predictiveBackCommitActive by remember { mutableStateOf(false) }
    var predictiveBackExitingPage by remember { mutableStateOf<AppPage?>(null) }

    fun ensurePageViewModelLoaded(target: AppPage) {
        when (target) {
            AppPage.Rp -> rpVm.ensureLoaded()
            AppPage.Media -> {
                mediaVm.ensureLoaded()
                mediaLoadedOnce = true
            }
            AppPage.Story -> storyVm.ensureLoaded()
            else -> Unit
        }
    }

    LaunchedEffect(page) {
        ensurePageViewModelLoaded(page)
    }

    val openDrawer = {
        focusManager.clearFocus()
        scope.launch { drawerState.open() }
        Unit
    }
    fun navigate(target: AppPage, fromPredictiveBack: Boolean = false) {
        focusManager.clearFocus()
        ensurePageViewModelLoaded(target)
        if (!fromPredictiveBack) {
            predictiveBackCommitActive = false
            predictiveBackExitingPage = null
            if (pageBackProgress.value != 0f) {
                scope.launch { pageBackProgress.snapTo(0f) }
            }
        }
        page = target
        scope.launch { drawerState.close() }
    }
    fun requestStoryCreation() {
        storyVm.ensureLoaded()
        storyTitle = ""
        showStoryCreator = true
        scope.launch { drawerState.close() }
    }
    val cardPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            showStoryCreator = false
            storyVm.ensureLoaded()
            storyVm.importCharacterCard(uri, vm.chatProfile) { navigate(AppPage.Story) }
        }
    }
    LaunchedEffect(storyVm.cardImportError) {
        val message = storyVm.cardImportError ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        storyVm.clearCardImportError()
    }

    // Fallback back handler registered before ModalNavigationDrawer so ModalDrawerSheet(drawerState)
    // still drives native Material 3 predictive back when available, while guaranteeing pressing Back
    // with an open drawer closes the drawer instead of exiting the app on every Android version.
    BackHandler(enabled = drawerState.isOpen) {
        focusManager.clearFocus()
        scope.launch { drawerState.close() }
    }

    PredictiveBackHandler(enabled = page != AppPage.Chat && drawerState.isClosed) { events ->
        val exiting = page
        try {
            events.collect { event ->
                pageBackEdgeSign = if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                pageBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            predictiveBackExitingPage = exiting
            predictiveBackCommitActive = true
            navigate(AppPage.Chat, fromPredictiveBack = true)
        } catch (_: CancellationException) {
            predictiveBackCommitActive = false
            predictiveBackExitingPage = null
            if (motionEnabled) {
                pageBackProgress.animateTo(0f, AsterSpring.spatial())
            } else {
                pageBackProgress.snapTo(0f)
            }
        }
    }

    LaunchedEffect(incomingMediaText) {
        incomingMediaText?.takeIf { it.isNotBlank() }?.let { sharedText ->
            mediaVm.ensureLoaded()
            mediaLoadedOnce = true
            mediaVm.acceptSharedText(sharedText)
            navigate(AppPage.Media)
            onMediaTextConsumed()
        }
    }

    LaunchedEffect(mediaHistoryRequest) {
        val request = mediaHistoryRequest ?: return@LaunchedEffect
        val alreadyLoaded = mediaLoadedOnce
        mediaVm.ensureLoaded()
        mediaLoadedOnce = true
        if (alreadyLoaded) {
            mediaVm.refreshHistory()
        }
        navigate(AppPage.Media)
        onMediaHistoryConsumed()
        val localPath = request.localPath
        if (localPath != null) {
            val exists = withContext(Dispatchers.IO) { File(localPath).exists() }
            if (!exists) {
                mediaVm.showNotice("本地文件已移动或删除")
            } else {
                mediaVm.showNotice("已切换到下载记录")
            }
        } else if (request.historyId != null) {
            mediaVm.showNotice("已切换到下载记录")
        }
    }

    LaunchedEffect(openIslandSettings) {
        if (openIslandSettings) {
            navigate(AppPage.Settings)
        }
    }

    LaunchedEffect(islandChatHandoff) {
        val handoff = islandChatHandoff ?: return@LaunchedEffect
        vm.startConversationFromStarIsland(handoff.first, handoff.second, handoff.third)
        navigate(AppPage.Chat)
        onIslandChatHandoffConsumed()
    }

    LaunchedEffect(vm.notice) {
        val message = vm.notice ?: return@LaunchedEffect
        // 删除会话走长时长 + 撤销动作；其余提示保持短时长。
        val action = if (message == "已删除对话" && vm.recentlyDeletedConversation != null) "撤销" else null
        snackbarHostState.currentSnackbarData?.dismiss()
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = action,
            duration = if (action != null) SnackbarDuration.Long else SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed) vm.undoDeleteConversation()
        if (vm.notice == message) vm.dismissNotice()
    }

    LaunchedEffect(vm.keyReentryWarning) {
        val message = vm.keyReentryWarning ?: return@LaunchedEffect
        snackbarHostState.currentSnackbarData?.dismiss()
        snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Long)
        vm.consumeKeyReentryWarning()
    }

    val chatHistory = remember(vm) {
        DrawerHistory.chat(
            vm = vm,
            onOpenMessage = { conversationId, messageId ->
                vm.openConversationAtMessage(conversationId, messageId)
                navigate(AppPage.Chat)
            }
        )
    }
    val rpHistory = remember(rpVm) {
        DrawerHistory.rp(
            vm = rpVm,
            onSelected = { scope.launch { drawerState.close() } },
            onSelectRejected = { reason ->
                scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(message = reason, duration = SnackbarDuration.Short)
                }
            }
        )
    }
    val activeHistory = if (page == AppPage.Rp) rpHistory else chatHistory

    Box(Modifier.fillMaxSize()) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            scrimColor = Night.copy(alpha = 0.36f),
            // Opening by swipe anywhere on screen is too trigger-happy; a narrow mid-screen
            // exclusion band + unconsumed body swipe gates it on Chat, closing keeps built-in gesture.
            gesturesEnabled = drawerState.isOpen,
            drawerContent = {
                AppDrawer(
                    vm = vm,
                    drawerState = drawerState,
                    isDrawerOpen = isDrawerOpen,
                    currentPage = page,
                    onNewChat = { vm.newConversation(); navigate(AppPage.Chat) },
                    onConversation = { vm.selectConversation(it); navigate(AppPage.Chat) },
                    onNavigate = { navigate(it) },
                    onClose = { focusManager.clearFocus(); scope.launch { drawerState.close() } },
                    onNotify = { msg ->
                        scope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar(message = msg, duration = SnackbarDuration.Short)
                        }
                    },
                    history = activeHistory
                )
            }
        ) {
            val density = LocalDensity.current
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val stageCorner by animateDpAsState(
                targetValue = if (isDrawerOpen && motionEnabled) 24.dp else 0.dp,
                animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.spatial() },
                label = "stage-drawer-corner"
            )
            val stageShiftPx = with(density) { 12.dp.toPx() }
            val stageShift by animateFloatAsState(
                targetValue = if (isDrawerOpen && motionEnabled) (if (rtl) -stageShiftPx else stageShiftPx) else 0f,
                animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.spatial() },
                label = "stage-drawer-shift"
            )
            val backTravelPx = with(density) { 26.dp.toPx() }

            // Translate + round corners without scaling during drawer open so Clawd's composer anchor stays exact.
            Scaffold(
                containerColor = Canvas,
                modifier = Modifier.graphicsLayer {
                    translationX = if (motionEnabled) stageShift else 0f
                    val radius = if (motionEnabled) stageCorner.coerceAtLeast(0.dp) else 0.dp
                    if (radius > 0.dp) {
                        shape = RoundedCornerShape(radius)
                        clip = true
                    } else {
                        clip = false
                    }
                }
            ) { padding ->
                val edgeToEdgePage = page == AppPage.Chat || page == AppPage.Story || page == AppPage.Rp
                val pageBottomPadding = if (edgeToEdgePage) 0.dp else padding.calculateBottomPadding()
                val chatEdgeSwipeEnabled = page == AppPage.Chat && !isDrawerOpen
                val statusBarTopPx = WindowInsets.statusBars.getTop(density).toFloat()
                val navBarBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()
                val topExclusionMarginPx = statusBarTopPx + with(density) { 72.dp.toPx() }
                val bottomExclusionMarginPx = navBarBottomPx + with(density) { 96.dp.toPx() }
                val edgeExclusionWidthPx = with(density) { 32.dp.toPx() }
                // Android enforces a strict 200dp per-edge limit on systemGestureExclusion rects.
                val maxExclusionBandHeightPx = with(density) { 188.dp.toPx() }

                val exclusionModifier = if (chatEdgeSwipeEnabled) {
                    Modifier.systemGestureExclusion { coordinates ->
                        drawerEdgeExclusionRect(
                            widthPx = coordinates.size.width.toFloat(),
                            heightPx = coordinates.size.height.toFloat(),
                            edgeWidthPx = edgeExclusionWidthPx,
                            maxBandHeightPx = maxExclusionBandHeightPx,
                            topInsetPx = topExclusionMarginPx,
                            bottomInsetPx = bottomExclusionMarginPx,
                            isRtl = rtl
                        ) ?: Rect.Zero
                    }
                } else {
                    Modifier
                }

                Box(
                    Modifier.fillMaxSize()
                        .padding(bottom = pageBottomPadding)
                        .consumeWindowInsets(PaddingValues(bottom = pageBottomPadding))
                        .background(Brush.verticalGradient(listOf(WarmWhite, Canvas, Canvas)))
                        .then(exclusionModifier)
                        .drawerEdgeSwipe(
                            enabled = chatEdgeSwipeEnabled,
                            topSafeInsetPx = topExclusionMarginPx,
                            bottomSafeInsetPx = bottomExclusionMarginPx,
                            edgeWidthPx = edgeExclusionWidthPx,
                            maxBandHeightPx = maxExclusionBandHeightPx,
                            onOpen = openDrawer
                        ),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val pageTravelPx = with(density) { 20.dp.roundToPx() }
                    val zIndexHolder = remember { TransitionZIndexHolder() }
                    val pageTransition = updateTransition(targetState = page, label = "page-transition")

                    LaunchedEffect(
                        pageTransition.currentState,
                        pageTransition.targetState,
                        pageTransition.isRunning
                    ) {
                        if (!pageTransition.isRunning &&
                            pageTransition.currentState == pageTransition.targetState &&
                            predictiveBackCommitActive
                        ) {
                            predictiveBackCommitActive = false
                            predictiveBackExitingPage = null
                            pageBackProgress.snapTo(0f)
                        }
                    }

                    pageTransition.AnimatedContent(
                        modifier = Modifier.widthIn(max = 900.dp).fillMaxSize(),
                        transitionSpec = {
                            val fromPredictiveBack = predictiveBackCommitActive &&
                                targetState == AppPage.Chat &&
                                initialState == predictiveBackExitingPage
                            if (fromPredictiveBack) {
                                // Exiting page keeps its committed predictive-back layer on top and fades out
                                // cleanly while Chat rests underneath with zero redundant slide-in or 1-frame snap.
                                val exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) else ExitTransition.None
                                ContentTransform(
                                    targetContentEnter = EnterTransition.None,
                                    initialContentExit = exit,
                                    targetContentZIndex = zIndexHolder.current - 0.5f,
                                    sizeTransform = null
                                )
                            } else {
                                zIndexHolder.current += 1f
                                val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                                val enter = if (motionEnabled) {
                                    fadeIn(AsterSpring.editorial()) +
                                        slideInHorizontally(AsterSpring.spatial()) { width ->
                                            minOf(width / 14, pageTravelPx) * direction
                                        }
                                } else EnterTransition.None
                                val exit = if (motionEnabled) {
                                    fadeOut(AsterSpring.fadeOutSpec()) +
                                        slideOutHorizontally(tween(110)) { width ->
                                            -minOf(width / 32, pageTravelPx / 2) * direction
                                        }
                                } else ExitTransition.None
                                ContentTransform(
                                    targetContentEnter = enter,
                                    initialContentExit = exit,
                                    targetContentZIndex = zIndexHolder.current,
                                    sizeTransform = null
                                )
                            }
                        }
                    ) { target ->
                        val pageBackground = MaterialTheme.colorScheme.background
                        val receivesPredictiveBackLayer = target != AppPage.Chat &&
                            (target == page || (predictiveBackCommitActive && target == predictiveBackExitingPage))
                        Box(
                            Modifier.fillMaxSize()
                                .graphicsLayer {
                                    val p = if (motionEnabled && receivesPredictiveBackLayer) {
                                        pageBackProgress.value.coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    }
                                    if (p > 0.001f) {
                                        val s = 1f - 0.045f * p
                                        scaleX = s
                                        scaleY = s
                                        translationX = pageBackEdgeSign * backTravelPx * p
                                        alpha = 1f - 0.12f * p
                                        shape = RoundedCornerShape((24f * p).dp)
                                        clip = true
                                    } else {
                                        scaleX = 1f
                                        scaleY = 1f
                                        translationX = 0f
                                        alpha = 1f
                                        clip = false
                                    }
                                }
                                .background(pageBackground)
                        ) {
                            pageStates.SaveableStateProvider(target.name) {
                                when (target) {
                                    AppPage.Chat -> ChatScreen(
                                        vm,
                                        onOpenDrawer = openDrawer,
                                        onOpenSettings = { navigate(AppPage.Settings) }
                                    )
                                    AppPage.Rp -> RpScreen(
                                        rpVm,
                                        vm,
                                        onOpenDrawer = openDrawer,
                                        onOpenSettings = { navigate(AppPage.Settings) }
                                    )
                                    AppPage.Story -> StoryScreen(
                                        mainVm = vm,
                                        storyVm = storyVm,
                                        onOpenDrawer = openDrawer,
                                        onCreateStory = ::requestStoryCreation,
                                        onOpenSettings = { navigate(AppPage.Settings) }
                                    )
                                    AppPage.Draw -> DrawScreen(
                                        vm,
                                        onOpenDrawer = openDrawer,
                                        onOpenSettings = { navigate(AppPage.Settings) }
                                    )
                                    AppPage.Media -> MediaDownloadScreen(mediaVm, onOpenDrawer = openDrawer)
                                    AppPage.Settings -> SettingsScreen(
                                        vm,
                                        onOpenDrawer = openDrawer,
                                        openIslandSettings = openIslandSettings,
                                        onIslandSettingsConsumed = onIslandSettingsConsumed
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Elevated above ModalNavigationDrawer so Undo/status snackbars stay fully visible & interactive
        // even while the navigation drawer is open.
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.TopCenter)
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

    if (showStoryCreator) {
        AdModalDialog(
            title = "新建故事",
            subtitle = "只需要一个名字，设定可以之后慢慢讨论",
            icon = Icons.Rounded.AutoStories,
            onDismiss = { showStoryCreator = false },
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AsterTextField(
                        value = storyTitle,
                        onValueChange = { if (it.length <= 60) storyTitle = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = "故事名称",
                        placeholder = "例如：庄园物语",
                        supportingText = "${storyTitle.length}/60",
                        showClearButton = true
                    )
                    if (vm.chatProfile.chatModel.isBlank()) {
                        Text("当前没有可用的对话模型，请先在设置中完成服务配置。", color = Danger, style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("使用 ${vm.chatProfile.name} · ${vm.chatProfile.chatModel}", color = MutedInk, style = MaterialTheme.typography.bodySmall)
                    }
                    AsterPillButton(
                        text = "导入角色卡",
                        icon = Icons.Rounded.FileUpload,
                        enabled = vm.chatProfile.chatModel.isNotBlank(),
                        onClick = {
                            cardPicker.launch(arrayOf("image/png", "application/json", "application/zip", "text/plain", "application/octet-stream"))
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    )
                    Text("导入后不进入讨论。开场白会去掉网页和样式，只留下正文。", color = MutedInk, style = MaterialTheme.typography.bodySmall)
                }
            },
            actions = {
                AsterPillButton(
                    text = "取消",
                    onClick = { showStoryCreator = false },
                    modifier = Modifier.weight(1f).height(48.dp)
                )
                AsterPillButton(
                    text = "创建",
                    primary = true,
                    enabled = storyTitle.isNotBlank() && vm.chatProfile.chatModel.isNotBlank(),
                    onClick = {
                        storyVm.ensureLoaded()
                        storyVm.createStory(storyTitle, vm.chatProfile) { navigate(AppPage.Story) }
                        showStoryCreator = false
                    },
                    modifier = Modifier.weight(1f).height(48.dp)
                )
            }
        )
    }
}

/**
 * Computes the centered vertical safe band along the drawer's start edge for Android's
 * [systemGestureExclusion], staying clear of the status bar and bottom gesture zone while
 * strictly respecting Android's 200dp per-edge exclusion ceiling.
 */
internal fun drawerEdgeExclusionRect(
    widthPx: Float,
    heightPx: Float,
    edgeWidthPx: Float,
    maxBandHeightPx: Float,
    topInsetPx: Float,
    bottomInsetPx: Float,
    isRtl: Boolean
): Rect? {
    if (widthPx <= 0f || heightPx <= 0f || edgeWidthPx <= 0f || maxBandHeightPx <= 0f) return null
    val safeTop = topInsetPx.coerceAtLeast(0f)
    val safeBottom = (heightPx - bottomInsetPx.coerceAtLeast(0f)).coerceAtMost(heightPx)
    val availableHeight = safeBottom - safeTop
    if (availableHeight <= 0f) return null
    val bandHeight = minOf(maxBandHeightPx, availableHeight)
    val bandTop = safeTop + (availableHeight - bandHeight) / 2f
    val bandBottom = bandTop + bandHeight
    val clampedEdgeWidth = edgeWidthPx.coerceAtMost(widthPx)
    return if (isRtl) {
        Rect(widthPx - clampedEdgeWidth, bandTop, widthPx, bandBottom)
    } else {
        Rect(0f, bandTop, clampedEdgeWidth, bandBottom)
    }
}

/**
 * Opens the drawer on either:
 * 1) an inward drag starting inside the mid-screen system-gesture-excluded start-edge band, or
 * 2) an unconsumed deliberate horizontal inward drag starting in the main body away from screen edges
 *    (so horizontally scrolling code blocks, tables, sliders, and edge back gestures keep priority).
 *
 * Implemented as a [Modifier.Node] with zero [Modifier.composed] overhead.
 */
private fun Modifier.drawerEdgeSwipe(
    enabled: Boolean,
    topSafeInsetPx: Float,
    bottomSafeInsetPx: Float,
    edgeWidthPx: Float,
    maxBandHeightPx: Float,
    onOpen: () -> Unit
): Modifier = this then DrawerEdgeSwipeElement(
    enabled = enabled,
    topSafeInsetPx = topSafeInsetPx,
    bottomSafeInsetPx = bottomSafeInsetPx,
    edgeWidthPx = edgeWidthPx,
    maxBandHeightPx = maxBandHeightPx,
    onOpen = onOpen
)

private data class DrawerEdgeSwipeElement(
    val enabled: Boolean,
    val topSafeInsetPx: Float,
    val bottomSafeInsetPx: Float,
    val edgeWidthPx: Float,
    val maxBandHeightPx: Float,
    val onOpen: () -> Unit
) : ModifierNodeElement<DrawerEdgeSwipeNode>() {
    override fun create(): DrawerEdgeSwipeNode = DrawerEdgeSwipeNode(
        enabled = enabled,
        topSafeInsetPx = topSafeInsetPx,
        bottomSafeInsetPx = bottomSafeInsetPx,
        edgeWidthPx = edgeWidthPx,
        maxBandHeightPx = maxBandHeightPx,
        onOpen = onOpen
    )

    override fun update(node: DrawerEdgeSwipeNode) {
        node.updateParams(
            enabled = enabled,
            topSafeInsetPx = topSafeInsetPx,
            bottomSafeInsetPx = bottomSafeInsetPx,
            edgeWidthPx = edgeWidthPx,
            maxBandHeightPx = maxBandHeightPx,
            onOpen = onOpen
        )
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "drawerEdgeSwipe"
        properties["enabled"] = enabled
        properties["topSafeInsetPx"] = topSafeInsetPx
        properties["bottomSafeInsetPx"] = bottomSafeInsetPx
        properties["edgeWidthPx"] = edgeWidthPx
        properties["maxBandHeightPx"] = maxBandHeightPx
    }
}

private class DrawerEdgeSwipeNode(
    var enabled: Boolean,
    var topSafeInsetPx: Float,
    var bottomSafeInsetPx: Float,
    var edgeWidthPx: Float,
    var maxBandHeightPx: Float,
    var onOpen: () -> Unit
) : Modifier.Node(),
    PointerInputModifierNode,
    CompositionLocalConsumerModifierNode {

    private var trackedPointerId: PointerId? = null
    private var startedInEdgeBand = false
    private var dx = 0f
    private var dy = 0f
    private var rejected = false
    private var triggered = false

    fun updateParams(
        enabled: Boolean,
        topSafeInsetPx: Float,
        bottomSafeInsetPx: Float,
        edgeWidthPx: Float,
        maxBandHeightPx: Float,
        onOpen: () -> Unit
    ) {
        this.enabled = enabled
        this.topSafeInsetPx = topSafeInsetPx
        this.bottomSafeInsetPx = bottomSafeInsetPx
        this.edgeWidthPx = edgeWidthPx
        this.maxBandHeightPx = maxBandHeightPx
        this.onOpen = onOpen
        if (!enabled) resetTracking()
    }

    override fun onDetach() {
        resetTracking()
    }

    override fun onCancelPointerInput() {
        resetTracking()
    }

    private fun resetTracking() {
        trackedPointerId = null
        startedInEdgeBand = false
        dx = 0f
        dy = 0f
        rejected = false
        triggered = false
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize
    ) {
        if (!enabled || !isAttached) return
        val density = currentValueOf(LocalDensity)
        val rtl = currentValueOf(LocalLayoutDirection) == LayoutDirection.Rtl
        val touchSlop = currentValueOf(LocalViewConfiguration).touchSlop

        val tracked = trackedPointerId
        if (tracked == null) {
            if (pass != PointerEventPass.Main) return
            if (pointerEvent.changes.size != 1) return
            val down = pointerEvent.changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: return
            val widthF = bounds.width.toFloat()
            val heightF = bounds.height.toFloat()
            val exclusionBand = drawerEdgeExclusionRect(
                widthPx = widthF,
                heightPx = heightF,
                edgeWidthPx = edgeWidthPx,
                maxBandHeightPx = maxBandHeightPx,
                topInsetPx = topSafeInsetPx,
                bottomInsetPx = bottomSafeInsetPx,
                isRtl = rtl
            )
            val inEdgeBand = exclusionBand != null &&
                down.position.x in exclusionBand.left..exclusionBand.right &&
                down.position.y in exclusionBand.top..exclusionBand.bottom
            val bodyHorizontalGuardPx = maxOf(edgeWidthPx, with(density) { 40.dp.toPx() })
            val inSafeBody = !inEdgeBand &&
                down.position.x > bodyHorizontalGuardPx &&
                down.position.x < (widthF - bodyHorizontalGuardPx) &&
                down.position.y >= topSafeInsetPx &&
                down.position.y <= (heightF - bottomSafeInsetPx)
            if (!inEdgeBand && !inSafeBody) return

            trackedPointerId = down.id
            startedInEdgeBand = inEdgeBand
            dx = 0f
            dy = 0f
            rejected = false
            triggered = false
            return
        }

        val targetPass = if (startedInEdgeBand) PointerEventPass.Main else PointerEventPass.Final
        if (pass != targetPass) return

        val change = pointerEvent.changes.firstOrNull { it.id == tracked }
        if (change == null || !change.pressed) {
            resetTracking()
            return
        }
        if (pointerEvent.changes.size > 1) {
            rejected = true
            return
        }
        if (rejected || triggered) return

        if (change.isConsumed) {
            rejected = true
            return
        }

        val delta = change.positionChange()
        dx += delta.x
        dy += delta.y
        val inwardTravel = if (rtl) -dx else dx
        val absDy = abs(dy)
        val absDx = abs(dx)

        if (startedInEdgeBand) {
            val triggerPx = with(density) { 64.dp.toPx() }
            if (inwardTravel < -touchSlop || (absDy > touchSlop && absDy >= absDx)) {
                rejected = true
            } else if (inwardTravel > absDy * 1.8f && inwardTravel >= triggerPx) {
                change.consume()
                triggered = true
                onOpen()
            }
        } else {
            val triggerPx = with(density) { 96.dp.toPx() }
            if (inwardTravel < -touchSlop || (absDy > touchSlop && absDy >= absDx * 0.85f)) {
                rejected = true
            } else if (inwardTravel > absDy * 2.4f && inwardTravel >= triggerPx) {
                change.consume()
                triggered = true
                onOpen()
            }
        }
    }
}

private val DRAWER_WHITESPACE_REGEX = Regex("\\s+")

internal data class DrawerMessageMatch(
    val messageId: Long,
    val snippet: String,
    val matchStart: Int,
    val matchEndExclusive: Int,
    val role: String
)

internal data class DrawerConversationEntry(
    val conversation: Conversation,
    val matchedMessage: DrawerMessageMatch? = null
)

/**
 * Pure helper that finds the most recent message in [conversation] matching [query] (case-insensitive)
 * and builds a compact single-line snippet centered around the hit with exact highlight offsets.
 */
internal fun findDrawerMessageMatch(
    conversation: Conversation,
    query: String,
    maxSnippetChars: Int = 64
): DrawerMessageMatch? {
    val needle = query.trim().replace(DRAWER_WHITESPACE_REGEX, " ")
    if (needle.isEmpty()) return null
    val maxChars = maxSnippetChars.coerceAtLeast(12)
    val matchedMsg = conversation.messages.asReversed().firstOrNull { msg ->
        !msg.isContinuation && msg.content.isNotBlank() &&
            msg.content.replace(DRAWER_WHITESPACE_REGEX, " ").contains(needle, ignoreCase = true)
    } ?: return null

    val normalized = matchedMsg.content.replace(DRAWER_WHITESPACE_REGEX, " ").trim()
    val hitIndex = normalized.indexOf(needle, ignoreCase = true)
    if (hitIndex < 0) return null

    val leadingBudget = ((maxChars - needle.length).coerceAtLeast(0)) / 3
    val rawStart = (hitIndex - leadingBudget).coerceAtLeast(0)
    val windowStart = if (rawStart > 0 && rawStart + maxChars > normalized.length) {
        (normalized.length - maxChars).coerceAtLeast(0)
    } else {
        rawStart
    }
    val hasLeadingEllipsis = windowStart > 0
    val contentBudget = (maxChars - if (hasLeadingEllipsis) 1 else 0).coerceAtLeast(1)
    val rawEnd = (windowStart + contentBudget).coerceAtMost(normalized.length)
    val hasTrailingEllipsis = rawEnd < normalized.length
    val sliceEnd = if (hasTrailingEllipsis && rawEnd - windowStart > 1) {
        (rawEnd - 1).coerceAtLeast(windowStart + 1)
    } else {
        rawEnd
    }

    val core = normalized.substring(windowStart, sliceEnd)
    val prefix = if (hasLeadingEllipsis) "…" else ""
    val suffix = if (hasTrailingEllipsis) "…" else ""
    val snippet = "$prefix$core$suffix"

    val highlightStart = (prefix.length + (hitIndex - windowStart)).coerceIn(0, snippet.length)
    val highlightEnd = (highlightStart + needle.length).coerceIn(highlightStart, snippet.length)

    return DrawerMessageMatch(
        messageId = matchedMsg.id,
        snippet = snippet,
        matchStart = highlightStart,
        matchEndExclusive = highlightEnd,
        role = matchedMsg.role
    )
}

internal fun filterDrawerConversations(
    conversations: List<Conversation>,
    query: String,
    filter: String
): List<DrawerConversationEntry> {
    val needle = query.trim()
    val result = ArrayList<DrawerConversationEntry>(conversations.size)
    for (conversation in conversations) {
        val passesFilter = when (filter) {
            "favorites" -> conversation.favorite && !conversation.archived
            "archived" -> conversation.archived
            else -> !conversation.archived
        }
        if (!passesFilter) continue
        if (needle.isEmpty()) {
            result.add(DrawerConversationEntry(conversation, matchedMessage = null))
            continue
        }
        val titleMatch = conversation.title.contains(needle, ignoreCase = true)
        val tagMatch = conversation.tags.any { it.contains(needle, ignoreCase = true) }
        val messageMatch = findDrawerMessageMatch(conversation, needle)
        if (titleMatch || tagMatch || messageMatch != null) {
            result.add(DrawerConversationEntry(conversation, matchedMessage = messageMatch))
        }
    }
    result.sortByDescending { it.conversation.updatedAt }
    return result
}

private data class DrawerListModel(
    val visible: List<DrawerConversationEntry>,
    val pinned: List<DrawerConversationEntry>,
    val grouped: Map<String, List<DrawerConversationEntry>>
) {
    companion object {
        val Empty = DrawerListModel(emptyList(), emptyList(), emptyMap())
    }
}

private fun buildDrawerListModel(
    conversations: List<Conversation>,
    query: String,
    filter: String
): DrawerListModel {
    val visible = filterDrawerConversations(conversations, query, filter)
    val pinned = if (filter == "archived") emptyList() else visible.filter { it.conversation.pinned }
    val unpinned = if (filter == "archived") visible else visible.filterNot { it.conversation.pinned }
    val today = LocalDate.now()
    val zone = ZoneId.systemDefault()
    val grouped = unpinned.groupBy { entry ->
        val day = Instant.ofEpochMilli(entry.conversation.updatedAt).atZone(zone).toLocalDate()
        when {
            day == today -> "今天"
            day == today.minusDays(1) -> "昨天"
            day >= today.minusDays(7) -> "最近七天"
            else -> "更早"
        }
    }
    return DrawerListModel(visible = visible, pinned = pinned, grouped = grouped)
}

/** Each selection animates in its own scope; history search and grouping stay out of the frames. */
@Composable
private fun DrawerWorkspaceEntry(page: AppPage, selected: Boolean, onNavigate: (AppPage) -> Unit, modifier: Modifier) {
    val interaction = remember(page) { MutableInteractionSource() }
    val motionEnabled = LocalAsterMotionEnabled.current
    val fill by animateColorAsState(
        if (selected) Ink else Surface,
        AsterSpring.motion(motionEnabled) { AsterSpring.editorial() },
        label = "workspace-fill"
    )
    Surface(
        onClick = rememberAsterClick({ onNavigate(page) }),
        interactionSource = interaction,
        color = fill,
        contentColor = contrastingContent(fill),
        shape = AsterShape.control,
        modifier = modifier.semantics { this.selected = selected }
            .appleSpringPressable(pressedScale = 0.98f, enableHaptics = false, interactionSource = interaction)
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(page.icon, null, Modifier.size(18.dp))
            Text(page.label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun AppDrawer(
    vm: MainViewModel,
    drawerState: DrawerState = rememberDrawerState(DrawerValue.Closed),
    isDrawerOpen: Boolean = true,
    currentPage: AppPage,
    onNewChat: () -> Unit,
    onConversation: (String) -> Unit,
    onNavigate: (AppPage) -> Unit,
    onClose: () -> Unit,
    onNotify: (String) -> Unit = {},
    history: DrawerHistory = remember(vm) { DrawerHistory.chat(vm) }
) {
    var query by rememberSaveable { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<Conversation?>(null) }
    var renameCandidate by remember { mutableStateOf<Conversation?>(null) }
    var tagsCandidate by remember { mutableStateOf<Conversation?>(null) }
    var renameText by remember { mutableStateOf("") }
    var conversationFilter by rememberSaveable { mutableStateOf("all") }
    var selectionMode by remember(history.page) { mutableStateOf(false) }
    var selectedIds by remember(history.page) { mutableStateOf(emptySet<String>()) }
    var confirmBatchDelete by remember(history.page) { mutableStateOf(false) }

    val focusManager = LocalFocusManager.current
    val view = LocalView.current
    val motionEnabled = LocalAsterMotionEnabled.current
    val normalizedQuery = query.trim()

    // Skip WindowInsets.ime reads completely while closed to eliminate 60-120fps IME recompositions.
    val keyboardVisible = if (isDrawerOpen) {
        WindowInsets.ime.getBottom(LocalDensity.current) > 0
    } else {
        false
    }

    // Skip history snapshot reads, sorting, date grouping, and search filtering while closed.
    val drawerModel by remember(history, isDrawerOpen, normalizedQuery, conversationFilter) {
        derivedStateOf {
            if (!isDrawerOpen) DrawerListModel.Empty
            else buildDrawerListModel(history.items(), normalizedQuery, conversationFilter)
        }
    }
    val visibleEntries = drawerModel.visible
    val pinnedEntries = drawerModel.pinned
    val groupedEntries = drawerModel.grouped

    LaunchedEffect(isDrawerOpen) {
        if (!isDrawerOpen) {
            selectionMode = false
            selectedIds = emptySet()
            confirmBatchDelete = false
        }
    }
    LaunchedEffect(visibleEntries, selectionMode) {
        if (!selectionMode) return@LaunchedEffect
        val validIds = visibleEntries.mapTo(hashSetOf()) { it.conversation.id }
        val filtered = selectedIds.intersect(validIds)
        if (filtered != selectedIds) selectedIds = filtered
        if (validIds.isEmpty()) selectionMode = false
    }

    BackHandler(enabled = isDrawerOpen && selectionMode) {
        selectionMode = false
        selectedIds = emptySet()
    }

    fun toggleSelection(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    fun enterSelectionMode(id: String) {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        focusManager.clearFocus()
        selectionMode = true
        selectedIds = setOf(id)
    }

    fun exitSelectionMode() {
        selectionMode = false
        selectedIds = emptySet()
        confirmBatchDelete = false
    }

    val selectedConversations = remember(visibleEntries, selectedIds) {
        if (selectedIds.isEmpty()) emptyList()
        else visibleEntries.mapNotNull { entry ->
            entry.conversation.takeIf { it.id in selectedIds }
        }
    }
    val batchPinTarget = remember(selectedConversations) {
        selectedConversations.any { !it.pinned }
    }
    val deletableSelectedIds = remember(selectedIds, history, isDrawerOpen) {
        if (!isDrawerOpen || selectedIds.isEmpty()) emptyList()
        else {
            val activeBusyId = if (history.busy()) history.activeId() else null
            selectedIds.filterNot { it == activeBusyId }
        }
    }

    ModalDrawerSheet(
        drawerState = drawerState,
        drawerContainerColor = Canvas,
        drawerContentColor = Ink,
        drawerShape = RoundedCornerShape(topEnd = 32.dp, bottomEnd = 32.dp),
        windowInsets = WindowInsets(0, 0, 0, 0),
        modifier = Modifier.fillMaxWidth(.90f).widthIn(max = 360.dp).fillMaxHeight()
    ) {
        Column(
            Modifier.fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .then(if (isDrawerOpen) Modifier.imePadding() else Modifier)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsterMark(Modifier.size(26.dp))
                Spacer(Modifier.width(8.dp))
                AsterWordmark(size = 26)
                Spacer(Modifier.weight(1f))
                AsterPillButton(
                    "新建",
                    history.onNew ?: onNewChat,
                    compact = true,
                    icon = Icons.Rounded.Add,
                    enabled = !history.busy(),
                    modifier = Modifier.semantics { contentDescription = history.newLabel }
                )
                AsterIconButton(Icons.Rounded.Close, "关闭侧栏", onClose)
            }
            AsterTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = history.searchHint,
                showClearButton = true,
                clearContentDescription = "清空搜索",
                leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(19.dp)) },
                shape = AsterShape.content
            )
            AnimatedVisibility(
                visible = normalizedQuery.isBlank() && !keyboardVisible && !selectionMode,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.editorial()) else ExitTransition.None
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(AppPage.Chat, AppPage.Rp, AppPage.Draw, AppPage.Media).chunked(2).forEach { pages ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            pages.forEach { item ->
                                DrawerWorkspaceEntry(item, currentPage == item, onNavigate, Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            val dividerPad by animateDpAsState(
                targetValue = if (keyboardVisible || selectionMode) 4.dp else 10.dp,
                animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.editorial() },
                label = "drawer-divider-pad"
            )
            HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = dividerPad), color = Hairline)
            if (selectionMode) {
                DrawerBatchActionBar(
                    selectedCount = selectedIds.size,
                    allSelected = visibleEntries.isNotEmpty() && selectedIds.size == visibleEntries.size,
                    pinTarget = batchPinTarget,
                    canAct = selectedIds.isNotEmpty(),
                    canDelete = deletableSelectedIds.isNotEmpty(),
                    onToggleSelectAll = {
                        selectedIds = if (selectedIds.size == visibleEntries.size) {
                            emptySet()
                        } else {
                            visibleEntries.mapTo(linkedSetOf()) { it.conversation.id }
                        }
                    },
                    onBatchPin = {
                        selectedIds.forEach { id -> history.setPinned(id, batchPinTarget) }
                        val count = selectedIds.size
                        exitSelectionMode()
                        onNotify(if (batchPinTarget) "已置顶 $count 项" else "已取消置顶 $count 项")
                    },
                    onBatchDelete = {
                        if (deletableSelectedIds.isEmpty()) {
                            onNotify("当前正在生成的${history.itemNoun}无法删除")
                        } else {
                            confirmBatchDelete = true
                        }
                    },
                    onCancel = ::exitSelectionMode
                )
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 2.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        when {
                            normalizedQuery.isNotBlank() -> "搜索结果"
                            conversationFilter == "archived" -> "已归档"
                            conversationFilter == "favorites" -> "收藏"
                            else -> history.title
                        },
                        color = Ink,
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("${visibleEntries.size}", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                }
            }
            val filters = listOf("all", "favorites", "archived")
            AsterSegmentedControl(
                labels = listOf("全部", "收藏", "归档"),
                selectedIndex = filters.indexOf(conversationFilter).coerceAtLeast(0),
                onSelect = { conversationFilter = filters[it] },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            key(history.page) {
                val historyState = rememberLazyListState()
                LaunchedEffect(normalizedQuery, conversationFilter) {
                    if (isDrawerOpen) historyState.scrollToItem(0)
                }
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    state = historyState,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    if (visibleEntries.isEmpty()) {
                        item(key = "empty-state") {
                            if (normalizedQuery.isNotBlank()) {
                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("没有找到${history.itemNoun}", color = Ink, style = MaterialTheme.typography.titleSmall)
                                    Text("试试其他关键词或标签", color = MutedInk, style = MaterialTheme.typography.bodySmall)
                                }
                            } else AsterEmptyState(
                                Icons.Rounded.ChatBubbleOutline,
                                when {
                                    conversationFilter == "favorites" -> "还没有收藏的${history.itemNoun}"
                                    conversationFilter == "archived" -> "这里还没有归档内容"
                                    history.page == AppPage.Rp -> "还没有剧情存档"
                                    else -> "从一段对话开始"
                                },
                                when {
                                    conversationFilter == "favorites" -> "在菜单中点按“收藏”"
                                    conversationFilter == "archived" -> "归档的内容会收纳在这里"
                                    history.page == AppPage.Rp -> "点右上角新建一段剧情"
                                    else -> "你的想法，会在这里留下记录"
                                }
                            )
                            if (normalizedQuery.isNotBlank() || conversationFilter != "all") {
                                AsterPillButton(
                                    text = if (conversationFilter != "all") "查看全部${history.itemNoun}" else "清除搜索",
                                    onClick = {
                                        if (conversationFilter != "all") conversationFilter = "all"
                                        else { query = ""; focusManager.clearFocus() }
                                    },
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    if (pinnedEntries.isNotEmpty()) {
                        item(key = "pinned-header") {
                            Text(
                                "置顶",
                                color = MutedInk,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 6.dp)
                            )
                        }
                        items(pinnedEntries, key = { it.conversation.id }) { entry ->
                            val conversation = entry.conversation
                            ConversationRow(
                                conversation = conversation,
                                matchedMessage = entry.matchedMessage,
                                selected = currentPage == history.page && history.activeId() == conversation.id,
                                generating = history.busy() && history.activeId() == conversation.id,
                                selectionMode = selectionMode,
                                checked = conversation.id in selectedIds,
                                supportsUndoDelete = history.supportsUndoDelete,
                                deleteLabel = history.deleteLabel,
                                onClick = {
                                    if (selectionMode) {
                                        toggleSelection(conversation.id)
                                    } else {
                                        val match = entry.matchedMessage
                                        val openMessage = history.onSelectMessage
                                        if (match != null && openMessage != null) {
                                            openMessage(conversation.id, match.messageId)
                                        } else {
                                            (history.onSelect ?: onConversation)(conversation.id)
                                        }
                                    }
                                },
                                onLongClick = {
                                    if (selectionMode) toggleSelection(conversation.id)
                                    else enterSelectionMode(conversation.id)
                                },
                                onRename = { renameCandidate = conversation; renameText = conversation.title },
                                onDelete = { deleteCandidate = conversation },
                                onTogglePin = { history.setPinned(conversation.id, !conversation.pinned) },
                                onToggleFavorite = { history.setFavorite(conversation.id, !conversation.favorite) },
                                onToggleArchive = { history.setArchived(conversation.id, !conversation.archived) },
                                onEditTags = { tagsCandidate = conversation }
                            )
                        }
                    }
                    groupedEntries.forEach { (period, entries) ->
                        item(key = "period-$period") {
                            Text(
                                period,
                                color = MutedInk,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 6.dp)
                            )
                        }
                        items(entries, key = { it.conversation.id }) { entry ->
                            val conversation = entry.conversation
                            ConversationRow(
                                conversation = conversation,
                                matchedMessage = entry.matchedMessage,
                                selected = currentPage == history.page && history.activeId() == conversation.id,
                                generating = history.busy() && history.activeId() == conversation.id,
                                selectionMode = selectionMode,
                                checked = conversation.id in selectedIds,
                                supportsUndoDelete = history.supportsUndoDelete,
                                deleteLabel = history.deleteLabel,
                                onClick = {
                                    if (selectionMode) {
                                        toggleSelection(conversation.id)
                                    } else {
                                        val match = entry.matchedMessage
                                        val openMessage = history.onSelectMessage
                                        if (match != null && openMessage != null) {
                                            openMessage(conversation.id, match.messageId)
                                        } else {
                                            (history.onSelect ?: onConversation)(conversation.id)
                                        }
                                    }
                                },
                                onLongClick = {
                                    if (selectionMode) toggleSelection(conversation.id)
                                    else enterSelectionMode(conversation.id)
                                },
                                onRename = { renameCandidate = conversation; renameText = conversation.title },
                                onDelete = { deleteCandidate = conversation },
                                onTogglePin = { history.setPinned(conversation.id, !conversation.pinned) },
                                onToggleFavorite = { history.setFavorite(conversation.id, !conversation.favorite) },
                                onToggleArchive = { history.setArchived(conversation.id, !conversation.archived) },
                                onEditTags = { tagsCandidate = conversation }
                            )
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = !keyboardVisible && !selectionMode,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.editorial()) else ExitTransition.None
            ) {
                Column {
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = Hairline)
                    val settingsSelected = currentPage == AppPage.Settings
                    val settingsInteraction = remember { MutableInteractionSource() }
                    val settingsFill by animateColorAsState(
                        if (settingsSelected) Ink else Color.Transparent,
                        AsterSpring.motion(motionEnabled) { AsterSpring.editorial() },
                        label = "settings-nav-color"
                    )
                    val settingsContent = if (settingsSelected) contrastingContent(settingsFill) else Ink
                    Surface(
                        onClick = rememberAsterClick({ onNavigate(AppPage.Settings) }),
                        interactionSource = settingsInteraction,
                        color = settingsFill,
                        contentColor = settingsContent,
                        shape = AsterShape.control,
                        modifier = Modifier
                            .padding(12.dp)
                            .semantics { selected = settingsSelected }
                            .appleSpringPressable(pressedScale = 0.98f, enableHaptics = false, interactionSource = settingsInteraction)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Tune, null, Modifier.size(20.dp))
                            Text("设置", Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.labelLarge)
                            Text(
                                "Aster ${BuildConfig.VERSION_NAME}",
                                color = if (settingsSelected) settingsContent.copy(alpha = 0.72f) else MutedInk,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmBatchDelete) {
        val count = deletableSelectedIds.size
        val skippedBusy = selectedIds.size - count
        val singleUndoable = history.supportsUndoDelete && count == 1
        val title = if (singleUndoable) "删除这段对话？" else "永久删除所选 $count 条${history.itemNoun}？"
        val message = buildString {
            if (singleUndoable) {
                append("所选对话及其中的全部消息将被删除，删除后顶部会出现一次撤销机会。")
            } else {
                append("所选 $count 条${history.itemNoun}及其中的全部内容将被永久删除，此操作无法撤销。")
            }
            if (skippedBusy > 0) {
                append("\n正在生成的 $skippedBusy 条将自动保留。")
            }
        }
        AdConfirmDialog(
            title = title,
            message = message,
            confirmLabel = if (singleUndoable) "删除" else "永久删除",
            dismissLabel = "取消",
            icon = Icons.Rounded.DeleteOutline,
            destructive = true,
            onConfirm = {
                val targets = deletableSelectedIds.toList()
                targets.forEach(history.delete)
                exitSelectionMode()
                if (!singleUndoable) {
                    onNotify("已删除 ${targets.size} 条${history.itemNoun}")
                }
            },
            onDismiss = { confirmBatchDelete = false }
        )
    }

    deleteCandidate?.let { conversation ->
        val canUndo = history.supportsUndoDelete
        AdConfirmDialog(
            title = if (canUndo) "删除这段对话？" else "永久删除这段剧情？",
            message = if (canUndo) {
                "“${conversation.title}”及其中的全部消息将被删除，删除后顶部会出现一次撤销机会。"
            } else {
                "“${conversation.title}”及其中的全部剧情、记忆和存档数据将被永久删除，此操作无法撤销。"
            },
            confirmLabel = if (canUndo) "删除" else "永久删除",
            dismissLabel = "取消",
            icon = Icons.Rounded.DeleteOutline,
            destructive = true,
            onConfirm = { history.delete(conversation.id); deleteCandidate = null },
            onDismiss = { deleteCandidate = null }
        )
    }

    renameCandidate?.let { conversation ->
        AdModalDialog(
            title = "重命名${history.itemNoun}",
            subtitle = "让历史记录更容易查找",
            icon = Icons.Rounded.Edit,
            onDismiss = { renameCandidate = null },
            content = {
                AsterTextField(
                    value = renameText,
                    onValueChange = { if (it.length <= 40) renameText = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "输入新的名称",
                    supportingText = "${renameText.length}/40",
                    showClearButton = true
                )
            },
            actions = {
                AsterPillButton(
                    text = "取消",
                    onClick = { renameCandidate = null },
                    modifier = Modifier.weight(1f).height(48.dp)
                )
                AsterPillButton(
                    text = "保存",
                    primary = true,
                    enabled = renameText.isNotBlank(),
                    onClick = { history.rename(conversation.id, renameText); renameCandidate = null },
                    modifier = Modifier.weight(1f).height(48.dp)
                )
            }
        )
    }

    tagsCandidate?.let { conversation ->
        var tagsText by remember(conversation.id) { mutableStateOf(conversation.tags.joinToString("，")) }
        AdModalDialog(
            title = "管理标签",
            subtitle = "用逗号分隔，最多保留 5 个标签",
            icon = Icons.AutoMirrored.Rounded.Label,
            onDismiss = { tagsCandidate = null },
            content = {
                AsterTextField(
                    value = tagsText,
                    onValueChange = { tagsText = it.take(160) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "例如：灵感，待办，项目",
                    showClearButton = true
                )
            },
            actions = {
                AsterPillButton(
                    text = "取消",
                    onClick = { tagsCandidate = null },
                    modifier = Modifier.weight(1f).height(48.dp)
                )
                AsterPillButton(
                    text = "保存",
                    primary = true,
                    onClick = {
                        val tags = tagsText.split(Regex("[,，;；\\n]"))
                            .map { it.trim().take(24) }
                            .filter(String::isNotBlank)
                            .distinctBy { it.lowercase() }
                            .take(5)
                        history.setTags(conversation.id, tags)
                        tagsCandidate = null
                    },
                    modifier = Modifier.weight(1f).height(48.dp)
                )
            }
        )
    }
}

@Composable
private fun DrawerBatchActionBar(
    selectedCount: Int,
    allSelected: Boolean,
    pinTarget: Boolean,
    canAct: Boolean,
    canDelete: Boolean,
    onToggleSelectAll: () -> Unit,
    onBatchPin: () -> Unit,
    onBatchDelete: () -> Unit,
    onCancel: () -> Unit
) {
    Surface(
        color = Surface,
        shape = AsterShape.card,
        border = BorderStroke(1.dp, Hairline),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "已选 $selectedCount 项",
                    color = Ink,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).padding(start = 4.dp)
                )
                AsterPillButton(
                    text = if (allSelected) "全不选" else "全选",
                    onClick = onToggleSelectAll,
                    compact = true
                )
                Spacer(Modifier.width(6.dp))
                AsterPillButton(
                    text = "完成",
                    onClick = onCancel,
                    compact = true
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AsterPillButton(
                    text = if (pinTarget) "置顶" else "取消置顶",
                    icon = Icons.Rounded.PushPin,
                    enabled = canAct,
                    compact = true,
                    onClick = onBatchPin,
                    modifier = Modifier.weight(1f)
                )
                AsterPillButton(
                    text = "删除",
                    icon = Icons.Rounded.DeleteOutline,
                    enabled = canDelete,
                    destructive = true,
                    compact = true,
                    onClick = onBatchDelete,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(
    conversation: Conversation,
    matchedMessage: DrawerMessageMatch?,
    selected: Boolean,
    generating: Boolean,
    selectionMode: Boolean,
    checked: Boolean,
    supportsUndoDelete: Boolean,
    deleteLabel: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleArchive: () -> Unit,
    onEditTags: () -> Unit
) {
    var showActions by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val motionEnabled = LocalAsterMotionEnabled.current
    val highlightSelected = if (selectionMode) checked else selected
    val fill by animateColorAsState(
        when {
            selectionMode && checked -> AccentSoft.copy(alpha = 0.65f)
            selected -> Surface
            else -> Color.Transparent
        },
        AsterSpring.motion(motionEnabled) { AsterSpring.editorial() },
        label = "conversation-selection"
    )
    val preview = remember(conversation.messages, generating) {
        if (generating) "正在生成…" else conversation.messages.lastOrNull { it.content.isNotBlank() }
            ?.content?.take(180)?.replace(DRAWER_WHITESPACE_REGEX, " ")?.trim().orEmpty().ifBlank { "还没有消息" }
    }
    val accentInkColor = AccentInk
    val accentSoftColor = AccentSoft
    val highlightedSnippet: AnnotatedString? = remember(matchedMessage, accentInkColor, accentSoftColor) {
        matchedMessage?.let { match ->
            buildAnnotatedString {
                append(match.snippet)
                if (match.matchStart < match.matchEndExclusive && match.matchEndExclusive <= match.snippet.length) {
                    addStyle(
                        style = SpanStyle(
                            color = accentInkColor,
                            fontWeight = FontWeight.SemiBold,
                            background = accentSoftColor
                        ),
                        start = match.matchStart,
                        end = match.matchEndExclusive
                    )
                }
            }
        }
    }
    val clicked = rememberAsterClick(onClick)
    Surface(
        color = fill,
        shape = AsterShape.control,
        border = null,
        modifier = modifier
            .fillMaxWidth()
            .semantics { this.selected = highlightSelected }
            .appleSpringPressable(pressedScale = 0.98f, enableHaptics = false, interactionSource = interactionSource)
            .clip(AsterShape.control)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = clicked,
                onLongClick = onLongClick
            )
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .padding(start = 10.dp, end = if (selectionMode) 12.dp else 2.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                AsterCheckCircle(selected = checked, size = 22.dp)
            } else {
                Box(
                    Modifier.width(3.dp).height(26.dp).clip(RoundedCornerShape(2.dp))
                        .background(if (selected) AccentInk else Color.Transparent)
                )
            }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (conversation.pinned) Icon(Icons.Rounded.PushPin, "已置顶", Modifier.size(14.dp), tint = AccentInk)
                    if (conversation.favorite) Icon(Icons.Rounded.Star, "已收藏", Modifier.size(14.dp), tint = AccentInk)
                    Text(
                        conversation.title.ifBlank { "未命名对话" },
                        Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    )
                }
                Spacer(Modifier.height(4.dp))
                if (highlightedSnippet != null) {
                    Text(
                        text = highlightedSnippet,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MutedInk,
                        style = MaterialTheme.typography.labelMedium
                    )
                } else {
                    Text(
                        preview,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (generating) AccentInk else MutedInk,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                if (conversation.tags.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        conversation.tags.take(2).forEach { tag ->
                            Text(
                                tag,
                                Modifier.clip(RoundedCornerShape(6.dp)).background(AccentSoft)
                                    .widthIn(max = 70.dp).padding(horizontal = 6.dp, vertical = 2.dp),
                                color = OnAccentSoft,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            if (!selectionMode) {
                if (generating) AsterLoadingIndicator(Modifier.padding(horizontal = 4.dp), size = 12.dp)
                AsterIconButton(Icons.Rounded.MoreHoriz, "更多：${conversation.title}", { showActions = true })
            }
        }
    }
    if (showActions) {
        AdActionSheet(
            title = conversation.title,
            subtitle = if (generating) "当前任务正在生成" else "管理这条历史记录",
            actions = listOf(
                AdActionOption(
                    "pin", if (conversation.pinned) "取消置顶" else "置顶",
                    "将常用项目固定在列表顶部", Icons.Rounded.PushPin
                ),
                AdActionOption(
                    "favorite", if (conversation.favorite) "取消收藏" else "收藏",
                    "在收藏筛选中快速找到它", Icons.Rounded.Star
                ),
                AdActionOption("tags", "编辑标签", "标签可用于搜索", Icons.AutoMirrored.Rounded.Label),
                AdActionOption(
                    "archive", if (conversation.archived) "移出归档" else "归档",
                    if (conversation.archived) "恢复到全部列表" else "从主列表收起，可在归档筛选中找回",
                    Icons.Rounded.Archive
                ),
                AdActionOption("rename", "重命名", "修改在侧栏中的名称", Icons.Rounded.Edit),
                AdActionOption(
                    "delete",
                    deleteLabel,
                    when {
                        generating -> "请先停止当前生成"
                        supportsUndoDelete -> "删除后可在顶部提示中撤销"
                        else -> "永久删除全部存档内容，无法撤销"
                    },
                    Icons.Rounded.DeleteOutline,
                    destructive = true,
                    enabled = !generating
                )
            ),
            onAction = { action ->
                showActions = false
                when (action.id) {
                    "pin" -> onTogglePin()
                    "favorite" -> onToggleFavorite()
                    "tags" -> onEditTags()
                    "archive" -> onToggleArchive()
                    "rename" -> onRename()
                    "delete" -> onDelete()
                }
            },
            onDismiss = { showActions = false },
            headerIcon = Icons.Rounded.ChatBubbleOutline
        )
    }
}

/**
 * Which save list the drawer shows: chat conversations normally, RP save files on the 剧情 page.
 * Rows share the chat row UI (pin / favorite / archive / tags / rename / delete).
 */
internal class DrawerHistory(
    val page: AppPage,
    val title: String,
    val itemNoun: String,
    val deleteLabel: String,
    val supportsUndoDelete: Boolean,
    val searchHint: String,
    val newLabel: String,
    val items: () -> List<Conversation>,
    val activeId: () -> String?,
    val busy: () -> Boolean,
    val setPinned: (String, Boolean) -> Unit,
    val setFavorite: (String, Boolean) -> Unit,
    val setArchived: (String, Boolean) -> Unit,
    val setTags: (String, List<String>) -> Unit,
    val rename: (String, String) -> Unit,
    val delete: (String) -> Unit,
    /** Null = use the drawer's default callbacks. */
    val onSelect: ((String) -> Unit)? = null,
    val onSelectMessage: ((String, Long) -> Unit)? = null,
    val onNew: (() -> Unit)? = null
) {
    companion object {
        fun chat(
            vm: MainViewModel,
            onOpenMessage: ((String, Long) -> Unit)? = null
        ) = DrawerHistory(
            page = AppPage.Chat,
            title = "对话记录",
            itemNoun = "对话",
            deleteLabel = "删除对话",
            supportsUndoDelete = true,
            searchHint = "搜索对话、消息或标签",
            newLabel = "新建对话",
            items = { vm.conversations.toList() },
            activeId = { vm.activeConversationId },
            busy = { vm.isChatLoading },
            setPinned = vm::setConversationPinned,
            setFavorite = vm::setConversationFavorite,
            setArchived = vm::setConversationArchived,
            setTags = vm::setConversationTags,
            rename = vm::renameConversation,
            delete = vm::deleteConversation,
            onSelectMessage = onOpenMessage
        )

        fun rp(
            vm: RpViewModel,
            onSelected: () -> Unit,
            onSelectRejected: (String) -> Unit = {}
        ) = DrawerHistory(
            page = AppPage.Rp,
            title = "剧情存档",
            itemNoun = "剧情存档",
            deleteLabel = "删除存档",
            supportsUndoDelete = false,
            searchHint = "搜索剧情或标签",
            newLabel = "新建剧情",
            items = { vm.drawerConversations() },
            activeId = { vm.activeSessionId },
            busy = { vm.generating },
            setPinned = vm::setSessionPinned,
            setFavorite = vm::setSessionFavorite,
            setArchived = vm::setSessionArchived,
            setTags = vm::setSessionTags,
            rename = vm::renameSession,
            delete = vm::deleteSession,
            onSelect = { id ->
                if (vm.selectSession(id)) {
                    vm.draft = ""
                    onSelected()
                } else {
                    vm.error?.takeIf(String::isNotBlank)?.let(onSelectRejected)
                }
            },
            onNew = { vm.requestNewSession(); onSelected() }
        )
    }
}
