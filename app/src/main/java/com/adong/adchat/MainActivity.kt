package com.adong.adchat

import android.content.Intent
import android.os.Bundle
import android.view.HapticFeedbackConstants
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import com.adong.adchat.update.LocalUpdater
import com.adong.adchat.update.UpdateViewModel
import com.adong.adchat.update.UpdateHost
import com.adong.adchat.ui.workspace.WorkspaceScreen
import com.adong.adchat.ui.workspace.WorkspaceViewModel
import com.adong.adchat.island.StarIslandContentParser
import com.adong.adchat.media.MediaInputParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.clickable
import android.net.Uri
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.media.MediaDownloadViewModel
import com.adong.adchat.ui.rp.RpScreen
import com.adong.adchat.ui.rp.RpViewModel
import com.adong.adchat.ui.rp.findStoryMatch
import com.adong.adchat.data.rp.RpReadingContext
import com.adong.adchat.ui.screens.ChatScreen
import com.adong.adchat.ui.screens.DrawScreen
import com.adong.adchat.ui.screens.MediaDownloadScreen
import com.adong.adchat.ui.screens.SettingsScreen
import com.adong.adchat.ui.screens.needsChatSetup
import com.adong.adchat.island.IslandChatHandoff
import com.adong.adchat.island.IslandChatTransfers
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

internal fun ComponentActivity.prepareEditorFocus() {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) {
        // Oreo assigns default focus even in touch mode. Let the non-editable host
        // receive it instead of expanding the composer or opening a hidden search.
        findViewById<android.view.ViewGroup>(android.R.id.content).apply {
            isFocusableInTouchMode = true
            requestFocus()
        }
    }
}

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private val updater: UpdateViewModel by viewModels()
    private var pendingMediaShare by mutableStateOf<String?>(null)
    private var pendingStream by mutableStateOf<Pair<Uri, String>?>(null)
    private var pendingMediaHistory by mutableStateOf<MediaHistoryOpenRequest?>(null)
    private var pendingIslandSettings by mutableStateOf(false)
    private var pendingFind by mutableStateOf(false)
    private val islandQueue: com.adong.adchat.island.IslandTransferQueue by viewModels()
    private val pendingIslandChats get() = islandQueue.items

    // A newly opened page may have no focused Compose node. Dispatch from the activity
    // so the shortcut also works before the first touch, without focusing a text field.
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (event.isFindShortcut()) {
            if (event.repeatCount == 0) pendingFind = true
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (viewModel.screenProtected) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        applyIncomingIntent(intent)
        enableEdgeToEdge()
        prepareEditorFocus()
        // The theme sync below starts an enabled service once with its final appearance.
        setContent {
            val protected = viewModel.screenProtected
            LaunchedEffect(protected) {
                if (protected) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
            val themeMode = viewModel.appConfig.themeMode
            val themeFamily = viewModel.appConfig.themeFamily
            val dark = com.adong.adchat.ui.theme.themeIsDark(themeMode)
            // Re-sync when the mode changes even if its current effective colour stays the same
            // (for example, fixed dark -> system while the device is already dark). The island
            // keeps an explicit override, so it must receive the mode transition itself.
            LaunchedEffect(dark, themeMode, themeFamily) {
                enableEdgeToEdge(
                    statusBarStyle = if (dark) androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                                     else androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                    navigationBarStyle = if (dark) androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                                         else androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                )
                IslandService.syncTheme(
                    this@MainActivity,
                    dark,
                    followSystem = themeMode == THEME_MODE_SYSTEM,
                    family = themeFamily
                )
            }
            CompositionLocalProvider(
                LocalAsterMotionEnabled provides (rememberAsterMotionEnabled() && rememberMotionPreferenceEnabled()),
                LocalUpdater provides updater
            ) {
                AsterTheme(themeMode = themeMode, themeFamily = themeFamily) {
                    com.adong.adchat.ui.theme.ThemeMirrorHost(protected) {
                        AsterApp(
                            vm = viewModel,
                            incomingMediaText = pendingMediaShare,
                            incomingStream = pendingStream,
                            onMediaTextConsumed = {
                                pendingMediaShare = null
                                pendingStream = null
                                clearSharedMediaIntent(intent)
                            },
                            mediaHistoryRequest = pendingMediaHistory,
                            onMediaHistoryConsumed = {
                                pendingMediaHistory = null
                                clearMediaHistoryIntent(intent)
                            },
                            findRequested = pendingFind,
                            onFindConsumed = { pendingFind = false },
                            openIslandSettings = pendingIslandSettings,
                            onIslandSettingsConsumed = {
                                pendingIslandSettings = false
                                if (intent?.action == IslandService.ACTION_OPEN_SETTINGS) intent.action = null
                            },
                            islandChatHandoff = pendingIslandChats.firstOrNull(),
                            onIslandChatHandoffConsumed = {
                                pendingIslandChats.removeFirstOrNull()?.let { IslandChatTransfers.finish(it.token) }
                                if (pendingIslandChats.isEmpty() && intent?.action == IslandService.ACTION_CONTINUE_IN_CHAT) {
                                    intent.action = null
                                    intent.removeExtra(IslandService.EXTRA_CHAT_TRANSFER)
                                }
                            }
                        )
                    }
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
        if (intent?.action == Intent.ACTION_SEND || intent?.action == Intent.ACTION_VIEW) {
            pendingMediaShare = extractSharedMediaText(intent)
            pendingStream = extractSharedStream(intent)
        }
        extractMediaHistoryRequest(intent)?.let { pendingMediaHistory = it }
        if (intent?.action == IslandService.ACTION_OPEN_SETTINGS) {
            pendingIslandSettings = true
        }
        if (intent?.action == IslandService.ACTION_CONTINUE_IN_CHAT) {
            val handoff = IslandChatTransfers.find(intent.getStringExtra(IslandService.EXTRA_CHAT_TRANSFER))
            if (handoff != null && pendingIslandChats.none { it.token == handoff.token }) {
                pendingIslandChats.add(handoff)
            }
        }
    }
}

@Suppress("DEPRECATION")
internal fun extractSharedStream(intent: Intent): Pair<Uri, String>? {
    if (intent.action != Intent.ACTION_SEND) return null
    val type = intent.type ?: return null
    if (!type.startsWith("image/") && type != "application/pdf" && !type.endsWith("wordprocessingml.document")) return null
    val uri = runCatching { intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) }.getOrNull() ?: return null
    if (uri.scheme != "content" || uri.authority.isNullOrBlank() || uri.authority == BuildConfig.APPLICATION_ID + ".files") return null
    return uri to type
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
        intent.removeExtra(Intent.EXTRA_STREAM)
        intent.clipData = null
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
    Projects("项目", Icons.Rounded.FolderOpen),
    Library("作品库", Icons.Rounded.CollectionsBookmark),
    Rp("剧情", Icons.Rounded.TheaterComedy),
    Draw("创作", Icons.Rounded.AutoAwesome),
    Media("下载", Icons.Rounded.DownloadForOffline),
    Settings("设置", Icons.Rounded.Tune)
}

private data class ChatDestination(val id: String? = null, val message: Long? = null)

private class TransitionZIndexHolder {
    var current: Float = 0f
}

@Composable
private fun AsterApp(
    vm: MainViewModel,
    incomingMediaText: String?,
    incomingStream: Pair<Uri, String>? = null,
    onMediaTextConsumed: () -> Unit,
    mediaHistoryRequest: MediaHistoryOpenRequest? = null,
    onMediaHistoryConsumed: () -> Unit = {},
    findRequested: Boolean,
    onFindConsumed: () -> Unit,
    openIslandSettings: Boolean,
    onIslandSettingsConsumed: () -> Unit,
    islandChatHandoff: IslandChatHandoff? = null,
    onIslandChatHandoffConsumed: () -> Unit = {},
) {
    var page by rememberSaveable { mutableStateOf(AppPage.Chat) }
    // Naming is an optional preference. Never interrupt a launch, share intent or restore with a form.
    val pageStates = rememberSaveableStateHolder()
    val mediaVm: MediaDownloadViewModel = viewModel()
    val workspace: WorkspaceViewModel = viewModel()
    val rpVm: RpViewModel = viewModel()
    (LocalUpdater.current as? UpdateViewModel)?.let { updates ->
        UpdateHost(updates) {
            val media = mediaVm.state.value
            vm.isChatLoading || vm.isChatAttachmentLoading || vm.isImageLoading || vm.activeImageCount > 0 ||
                vm.isTemporaryChat || rpVm.generating || rpVm.cardDesk.visible || workspace.busy ||
                workspace.draft != null || workspace.editingProject != null ||
                media.savingToGallery || media.phase in setOf(
                    com.adong.adchat.ui.media.MediaWorkspacePhase.Downloading,
                    com.adong.adchat.ui.media.MediaWorkspacePhase.Resolving
                )
        }
    }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val drawerMotion = remember(drawerState) { DrawerMotion(drawerState) }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    var requestConnectionSetup by rememberSaveable { mutableStateOf(false) }
    var setupStoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var mediaLoadedOnce by remember { mutableStateOf(false) }

    val isDrawerOpen by remember(drawerState, drawerMotion) {
        derivedStateOf {
            drawerState.isOpen || drawerState.targetValue == DrawerValue.Open || drawerMotion.fraction > 0f
        }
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
            else -> Unit
        }
    }

    LaunchedEffect(page) {
        ensurePageViewModelLoaded(page)
    }

    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(isDrawerOpen) {
        // Includes edge drags and programmatic opens. Older IMEs can remain on screen
        // after clearFocus(), which would otherwise immediately hide all destinations.
        if (isDrawerOpen) {
            focusManager.clearFocus(force = true)
            keyboard?.hide()
        }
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
    fun openConnectionSetup() {
        requestConnectionSetup = vm.pendingIllustrationServiceEdit == null && vm.turnProfile.needsChatSetup()
        setupStoryId = if (requestConnectionSetup && page == AppPage.Rp) rpVm.activeSessionId else null
        navigate(AppPage.Settings)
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

    fun openWorkspace(target: AppPage, query: String = "", projectId: String? = null) {
        if (target == AppPage.Library || target == AppPage.Projects) {
            if (workspace.draft != null || workspace.editingProject != null) {
                if (workspace.library != (target == AppPage.Library)) vm.showNotice("请先保存或关闭正在编辑的内容")
                navigate(if (workspace.library) AppPage.Library else AppPage.Projects)
                return
            }
        }
        if (target == AppPage.Projects) workspace.showProjects(query, focusProjectId = projectId)
        if (target == AppPage.Library) workspace.showLibrary(query, focusProjectId = projectId)
        navigate(target)
    }

    val shareText = incomingMediaText.orEmpty()
    val shared = remember(shareText) { runCatching { StarIslandContentParser.parse(shareText) }.getOrNull() }
    if ((shareText.isNotEmpty() || incomingStream != null) && vm.conversationsLoaded) {
        val links = remember(shareText, incomingStream) {
            if (incomingStream == null) MediaInputParser.inspect(shareText).links else emptyList()
        }
        val mediaBusy = mediaVm.state.value.phase in setOf(
            com.adong.adchat.ui.media.MediaWorkspacePhase.Downloading,
            com.adong.adchat.ui.media.MediaWorkspacePhase.Resolving,
            com.adong.adchat.ui.media.MediaWorkspacePhase.Verification
        )
        val image = incomingStream?.second?.startsWith("image/") == true
        val busy = vm.isChatAttachmentLoading || vm.isTemporaryChat || vm.isChatLoading
        AdActionSheet(
            title = when {
                image -> "收到图片"
                incomingStream != null -> "收到文档"
                links.isNotEmpty() -> "收到 ${links.size} 条媒体链接"
                shared?.url != null -> "收到网页"
                else -> "收到文字"
            },
            subtitle = when {
                links.isNotEmpty() -> MediaInputParser.queueLabel(links.first()) + if (links.size > 1) " 等" else ""
                busy -> "请先结束临时对话或等待当前任务完成"
                else -> "只填入草稿，由你确认发送"
            },
            actions = buildList {
                if (links.size == 1 && !mediaBusy) add(AdActionOption("resolve", "查看下载选项",
                    "访问链接并解析，不会自动下载", Icons.Rounded.FileDownload))
                if (links.isNotEmpty()) add(AdActionOption("queue", "加入待处理队列",
                    "保留当前任务，稍后再解析", Icons.AutoMirrored.Rounded.PlaylistAdd))
                add(AdActionOption("chat", "在对话中提问", "保留当前草稿，附加到末尾", Icons.Rounded.Forum, enabled = !busy))
                if (image) add(AdActionOption("draw", "作为创作参考图", "在创作中继续调整", Icons.Rounded.Brush))
                if (incomingStream == null) add(AdActionOption("summary", "整理成摘要", "填入可编辑的摘要请求", Icons.Rounded.Subject, enabled = !busy))
            },
            onAction = { action ->
                if (action.id == "resolve" || action.id == "queue") {
                    mediaVm.ensureLoaded()
                    mediaLoadedOnce = true
                    if (action.id == "queue") mediaVm.queueLinks(shareText)
                    else links.firstOrNull()?.let(mediaVm::acceptSharedText)
                    navigate(AppPage.Media)
                } else if (action.id == "draw" && incomingStream != null) {
                    vm.addReferenceImage(incomingStream.first)
                    navigate(AppPage.Draw)
                } else {
                    val text = when {
                        action.id == "summary" -> "请总结以下内容的要点，保留关键信息：\n$shareText"
                        else -> shareText
                    }
                    if (text.isNotBlank()) vm.updateChatInput(listOf(vm.chatInput, text).filter(String::isNotBlank).joinToString("\n\n"))
                    incomingStream?.first?.let { if (image) vm.attachChatImages(listOf(it)) else vm.attachChatDocument(it) }
                    navigate(AppPage.Chat)
                }
                onMediaTextConsumed()
            },
            onDismiss = onMediaTextConsumed
        )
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

    LaunchedEffect(islandChatHandoff, vm.isChatLoading, vm.isChatAttachmentLoading, vm.conversationsLoaded, vm.isTemporaryChat) {
        val handoff = islandChatHandoff ?: return@LaunchedEffect
        if (vm.isTemporaryChat) {
            vm.showNotice("星岛内容已暂存，退出临时对话后转入")
        } else if (vm.isChatLoading || vm.isChatAttachmentLoading) {
            vm.showNotice("已保留星岛内容，当前任务结束后转入对话")
        } else if (vm.startConversationFromStarIsland(
                handoff.source, handoff.result, handoff.actionLabel, handoff.history
            )) {
            navigate(AppPage.Chat)
            onIslandChatHandoffConsumed()
        }
    }

    val receipt = vm.deleteReceipt
    val feedback = receipt?.message ?: vm.notice
    LaunchedEffect(feedback, receipt?.token) {
        val message = feedback ?: return@LaunchedEffect
        val action = if (receipt != null) "撤销" else null
        snackbarHostState.currentSnackbarData?.dismiss()
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = action,
            duration = if (action != null) SnackbarDuration.Long else SnackbarDuration.Short
        )
        if (vm.notice == message) vm.dismissNotice()
        if (receipt != null) {
            if (result == SnackbarResult.ActionPerformed) vm.undoDeleteConversation(receipt.token)
            else vm.forgetDeletion(receipt.token)
        }
    }

    // A transient receipt belongs to its source. Keep undo and credential warnings actionable.
    LaunchedEffect(page, isDrawerOpen) {
        val data = snackbarHostState.currentSnackbarData ?: return@LaunchedEffect
        if (data.visuals.actionLabel == null && data.visuals.duration == SnackbarDuration.Short) data.dismiss()
    }
    LaunchedEffect(vm.keyReentryWarning) {
        val message = vm.keyReentryWarning ?: return@LaunchedEffect
        snackbarHostState.currentSnackbarData?.dismiss()
        snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Long)
        vm.consumeKeyReentryWarning()
    }

    // An indirect route (drawer, project, search) should never silently discard a temporary draft.
    // Retain only the destination in memory, never a copy of the private transcript.
    var pendingChat by remember(vm.isTemporaryChat) { mutableStateOf<ChatDestination?>(null) }
    fun goToChat(destination: ChatDestination, confirmed: Boolean = false) {
        val id = destination.id
        if (id != null && vm.conversations.none { it.id == id }) return vm.showNotice("这段对话已移除")
        if (vm.isChatAttachmentLoading || (vm.isTemporaryChat && vm.isChatLoading)) {
            vm.showNotice("请先停止生成或等待附件读取完成")
            navigate(AppPage.Chat)
            return
        }
        if (vm.hasTemporaryContent && !confirmed) {
            pendingChat = destination
            return
        }
        if (vm.isTemporaryChat) vm.endTemporaryChat()
        if (vm.isTemporaryChat) return
        when {
            id == null -> vm.newConversation()
            destination.message != null -> vm.openConversationAtMessage(id, destination.message)
            else -> vm.selectConversation(id)
        }
        navigate(AppPage.Chat)
    }
    pendingChat?.let { destination ->
        AdConfirmDialog(
            title = "结束临时对话并切换？",
            message = "本次临时对话的消息、附件和未发送的文字都会清除。普通对话的草稿会保留。",
            confirmLabel = "结束并切换", dismissLabel = "取消", icon = Icons.Rounded.DeleteOutline, destructive = true,
            onDismiss = { pendingChat = null },
            onConfirm = { pendingChat = null; goToChat(destination, confirmed = true) }
        )
    }
    val openMatch by rememberUpdatedState<(String, Long) -> Unit> { id, message ->
        goToChat(ChatDestination(id, message))
    }
    val chatHistory = remember(vm) {
        DrawerHistory.chat(vm = vm, onOpenMessage = { id, message -> openMatch(id, message) })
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

    fun startWriting() {
        if (workspace.busy) return vm.showNotice("正在处理其他作品，请稍后再试")
        workspace.showLibrary(focusProjectId = vm.activeProject?.id)
        workspace.createNote()
        navigate(if (workspace.library) AppPage.Library else AppPage.Projects)
    }

    fun openCards() {
        if (!rpVm.cardDesk.visible) rpVm.cardDesk.openLibrary()
        navigate(AppPage.Rp)
    }

    var findQuery by remember { mutableStateOf<String?>(null) }
    fun showFind(query: String) {
        focusManager.clearFocus()
        findQuery = query
    }
    LaunchedEffect(findRequested) {
        if (findRequested) {
            showFind("")
            onFindConsumed()
        }
    }
    fun openResult(item: FindItem) {
        val writing = item.group in setOf(FindGroup.Project, FindGroup.Work) ||
            item.action == QuickAction.NewProject || item.action == QuickAction.Write
        if (writing && (workspace.busy || workspace.draft != null || workspace.editingProject != null)) {
            vm.showNotice("请先完成正在编辑的项目或作品")
            navigate(if (workspace.library) AppPage.Library else AppPage.Projects)
            return
        }
        when (item.group) {
            FindGroup.Chat -> goToChat(ChatDestination(item.id, item.message))
            FindGroup.Story -> {
                if (rpVm.cardDesk.visible) {
                    vm.showNotice("请先关闭角色编辑器")
                    navigate(AppPage.Rp)
                    return
                }
                val opened = if (item.message != null) rpVm.jumpTo(item.id, item.message)
                    else rpVm.sessions.any { it.id == item.id } && rpVm.selectSession(item.id)
                if (opened) navigate(AppPage.Rp) else vm.showNotice(rpVm.error ?: "这段剧情已变更")
            }
            FindGroup.Project -> openWorkspace(AppPage.Projects, projectId = item.id)
            FindGroup.Work -> {
                workspace.showLibrary()
                if (item.draftId != null) workspace.resumeWriting(item.draftId, listOfNotNull(item.work))
                else item.work?.let { workspace.openWork(it) }
                navigate(AppPage.Library)
            }
            FindGroup.Card -> {
                if (rpVm.cardDesk.editor == null && !rpVm.generating) rpVm.cardDesk.edit(item.id)
                else vm.showNotice("请先结束当前剧情任务或编辑")
                navigate(AppPage.Rp)
            }
            FindGroup.Action -> when (item.action) {
                QuickAction.NewChat -> goToChat(ChatDestination())
                QuickAction.Write -> startWriting()
                QuickAction.NewProject -> {
                    workspace.showProjects()
                    workspace.editingProject = com.adong.adchat.data.WorkspaceProject(name = "")
                    navigate(AppPage.Projects)
                }
                QuickAction.Cards -> openCards()
                QuickAction.Art -> navigate(AppPage.Draw)
                QuickAction.Download -> navigate(AppPage.Media)
                QuickAction.Settings -> navigate(AppPage.Settings)
                null -> Unit
            }
        }
    }
    findQuery?.let { query ->
        QuickFind(query, vm, workspace, rpVm, close = { findQuery = null }, select = ::openResult)
    }

    AdaptiveShell(page, onNavigate = { target ->
        if (target != page) openWorkspace(target)
    }, onFind = { showFind("") }) { wide ->
        val behindDrawer = rememberGlassSource(isDrawerOpen)
        ModalNavigationDrawer(
            modifier = if (page == AppPage.Chat && !wide) {
                Modifier.observeDrawerRelease(drawerMotion, LocalLayoutDirection.current == LayoutDirection.Rtl, scope)
            } else Modifier,
            drawerState = drawerState,
            scrimColor = Night.copy(alpha = 0.36f),
            // Keep Material's recognizer alive throughout a drag in either direction.
            // Chat filters unsuitable starts before they reach that recognizer.
            gesturesEnabled = (!wide && page == AppPage.Chat) || drawerState.isOpen,
            drawerContent = drawerMotion.measuredSheet {
                CompositionLocalProvider(LocalGlassSource provides behindDrawer) {
                    AppDrawer(
                        vm = vm,
                        drawerState = drawerState,
                        isDrawerOpen = isDrawerOpen,
                        currentPage = page,
                        onNewChat = { goToChat(ChatDestination()) },
                        onConversation = { goToChat(ChatDestination(it)) },
                        onNavigate = { openWorkspace(it) },
                        onWorkspaceSearch = { target, q -> openWorkspace(target, q) },
                        onGlobalFind = ::showFind,
                        onClose = { focusManager.clearFocus(); scope.launch { drawerState.close() } },
                        onNotify = { msg ->
                            scope.launch {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                snackbarHostState.showSnackbar(message = msg, duration = SnackbarDuration.Short)
                            }
                        },
                        activityRow = { ActivityCenter(vm, rpVm, mediaVm, compact = false) { navigate(it) } },
                        history = activeHistory
                    )
                }
            }
        ) {
            val density = LocalDensity.current
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val stageShiftPx = with(density) { 12.dp.toPx() } * if (rtl) -1f else 1f
            val backTravelPx = with(density) { 26.dp.toPx() }

            // Translate + round corners without scaling during drawer open so Clawd's composer anchor stays exact.
            Scaffold(
                containerColor = asterPageBackgroundColor(),
                contentColor = Ink,
                modifier = Modifier.glassSource(behindDrawer).graphicsLayer {
                    val progress = if (motionEnabled) drawerMotion.fraction else 0f
                    translationX = stageShiftPx * progress
                    // Follow the gesture continuously, returning flat at both anchors.
                    val lift = 4f * progress * (1f - progress)
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (rtl) 0f else 1f, .5f)
                    cameraDistance = maxOf(1f, size.width, size.height) * 2.6f
                    rotationY = lift * (if (rtl) 4.5f else -4.5f)
                    val radius = 24.dp * progress
                    if (radius > 0.dp) {
                        shape = RoundedCornerShape(radius)
                        clip = true
                    } else {
                        clip = false
                    }
                }
            ) { padding ->
                val bottomInset = padding.calculateBottomPadding()
                val chatEdgeSwipeEnabled = !wide && page == AppPage.Chat && !drawerState.isOpen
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
                        .then(
                            if (LocalAsterGlass.current == null) {
                                Modifier.background(Brush.verticalGradient(listOf(WarmWhite, Canvas, Canvas)))
                            } else {
                                Modifier
                            }
                        )
                        .then(exclusionModifier)
                        .drawerEdgeSwipe(
                            enabled = chatEdgeSwipeEnabled,
                            topSafeInsetPx = topExclusionMarginPx,
                            bottomSafeInsetPx = bottomExclusionMarginPx,
                            edgeWidthPx = edgeExclusionWidthPx,
                            maxBandHeightPx = maxExclusionBandHeightPx,
                            onOpen = { focusManager.clearFocus() }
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
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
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
                                val direction = if ((targetState.ordinal > initialState.ordinal) != rtl) 1 else -1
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
                        val hinge = Modifier.pageFold(this, if (predictiveBackCommitActive) 0f else 9f)
                        val pageBackground = asterPageBackgroundColor()
                        val readingPage = target == AppPage.Chat || target == AppPage.Rp
                        val pageBottomPadding = if (readingPage) 0.dp else bottomInset
                        val receivesPredictiveBackLayer = target != AppPage.Chat &&
                            (target == page || (predictiveBackCommitActive && target == predictiveBackExitingPage))
                        Box(
                            Modifier.widthIn(max = if (readingPage) 900.dp else 1280.dp).fillMaxSize()
                                .padding(bottom = pageBottomPadding)
                                .consumeWindowInsets(PaddingValues(bottom = pageBottomPadding))
                                .then(hinge)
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
                                    AppPage.Chat -> key(vm.isTemporaryChat) {
                                        ChatScreen(
                                            vm,
                                            onOpenDrawer = openDrawer,
                                            onOpenSettings = ::openConnectionSetup,
                                            onLibrary = { openWorkspace(AppPage.Library, projectId = vm.activeProject?.id) },
                                            onWrite = ::startWriting,
                                            onCards = ::openCards,
                                            onGlobalFind = if (wide) null else { { showFind("") } },
                                            onProjects = { openWorkspace(AppPage.Projects, projectId = vm.activeProject?.id) },
                                            activityAction = { ActivityCenter(vm, rpVm, mediaVm, compact = true) { navigate(it) } },
                                            onSaveWork = { message ->
                                                vm.activeConversationId?.let {
                                                    workspace.saveMessage(it, message)
                                                    navigate(AppPage.Library)
                                                }
                                            }
                                        )
                                    }
                                    AppPage.Library, AppPage.Projects -> WorkspaceScreen(
                                        workspace = workspace, vm = vm, onOpenDrawer = openDrawer,
                                        libraryPage = target == AppPage.Library,
                                        onNewChat = { if (vm.startProjectChat(it)) navigate(AppPage.Chat) },
                                        onConversation = { id, message -> goToChat(ChatDestination(id, message)) },
                                        onReference = {
                                            vm.referenceWork(it)
                                            navigate(AppPage.Chat)
                                        },
                                        onSwitchSection = { library ->
                                            val project = workspace.projectId ?: workspace.libraryProjectId.takeIf { workspace.onlyProject }
                                            openWorkspace(if (library) AppPage.Library else AppPage.Projects, projectId = project)
                                        },
                                        onReferenceImage = {
                                            vm.attachChatImages(listOf(Uri.parse(it.source)))
                                            navigate(AppPage.Chat)
                                        },
                                        onOpenSettings = { navigate(AppPage.Settings) }
                                    )
                                    AppPage.Rp -> RpScreen(
                                        rpVm,
                                        vm,
                                        onOpenDrawer = openDrawer,
                                        onOpenSettings = ::openConnectionSetup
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
                                        onIslandSettingsConsumed = onIslandSettingsConsumed,
                                        openConnectionSetup = requestConnectionSetup,
                                        onConnectionSetupConsumed = { requestConnectionSetup = false },
                                        onStoryConnectionSaved = setupStoryId?.let { storyId ->
                                            { profile ->
                                                if (rpVm.activeSessionId == storyId && !rpVm.generating) {
                                                    rpVm.setActiveProfileModel(profile.id, profile.chatModel)
                                                } else {
                                                    vm.showNotice("服务已保存，请回到原剧情选择模型")
                                                }
                                            }
                                        },
                                        onConnectionReady = {
                                            val destination = if (setupStoryId != null) AppPage.Rp else AppPage.Chat
                                            setupStoryId = null
                                            navigate(destination)
                                        }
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
        val workspaceNotice = isDrawerOpen || page == AppPage.Projects || page == AppPage.Library
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = (if (workspaceNotice) {
                // The reader's citation, export and version actions sit directly below the header.
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding()
                    .padding(bottom = if (isDrawerOpen) 76.dp else 18.dp)
            } else {
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp)
            }).padding(horizontal = 16.dp).widthIn(max = 520.dp)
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
            trackedPointerId = down.id
            startedInEdgeBand = inEdgeBand
            dx = 0f
            dy = 0f
            rejected = !inEdgeBand && !inSafeBody
            triggered = false
            return
        }

        // Main travels from child to parent. A code block, table or selection handle has
        // already had the chance to claim this change. Never consume a vertical drag.
        if (pass != PointerEventPass.Main) return

        val change = pointerEvent.changes.firstOrNull { it.id == tracked }
        if (change == null || !change.pressed) {
            resetTracking()
            return
        }
        if (triggered) return
        if (pointerEvent.changes.size > 1) rejected = true
        if (change.isConsumed) {
            rejected = true
            return
        }

        val delta = change.positionChange()
        dx += delta.x
        dy += delta.y
        if (abs(dy) >= touchSlop && abs(dy) >= abs(dx)) rejected = true
        when (drawerSwipe(dx, dy, touchSlop, rtl, startedInEdgeBand, rejected)) {
            DrawerSwipe.Wait -> Unit
            DrawerSwipe.Allow -> {
                // Leave the slop-crossing event and every following delta for Material.
                triggered = true
                onOpen()
            }
            DrawerSwipe.Reject -> {
                // Cancel only the parent's pending drag. Further events belong to the child.
                triggered = true
                change.consume()
            }
        }
    }
}

private val DRAWER_WHITESPACE_REGEX = Regex("\\s+")
private val DRAWER_BLOCK_PREFIX = Regex("(?m)^[ \\t]*(?:#{1,6}|>|[-*+])[ \\t]+")
private val DRAWER_TABLE_RULE = Regex("(?m)^[ \\t]*\\|(?:[ \\t]*:?-{3,}:?[ \\t]*\\|)+[ \\t]*$")
private val DRAWER_TABLE_EDGE = Regex("(?m)^\\||\\|[ \\t]*$")

/** Use the displayed text for both the preview and match offsets. Preserve the original message. */
internal fun drawerReadingText(content: String): String {
    val plain = com.adong.adchat.ui.markdown.stripNameMarks(content)
        .replace(DRAWER_BLOCK_PREFIX, "")
        .replace(DRAWER_TABLE_RULE, "")
        .replace(DRAWER_TABLE_EDGE, "")
    return plain.replace(DRAWER_WHITESPACE_REGEX, " ").trim()
}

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
    val (matchedMsg, normalized) = conversation.messages.asReversed().firstNotNullOfOrNull { msg ->
        if (msg.isContinuation || msg.content.isBlank()) return@firstNotNullOfOrNull null
        // Avoid parsing long non-matches for the usual single-term search.
        if (' ' !in needle && !msg.content.contains(needle, ignoreCase = true) &&
            '<' !in msg.content && '*' !in msg.content && '＜' !in msg.content) return@firstNotNullOfOrNull null
        val visible = drawerReadingText(msg.content)
        if (visible.contains(needle, ignoreCase = true)) msg to visible
        else msg.content.replace(DRAWER_WHITESPACE_REGEX, " ").trim()
            .takeIf { it.contains(needle, ignoreCase = true) }?.let { msg to it }
    } ?: return null
    return matchSnippet(matchedMsg.id, matchedMsg.role, normalized, needle, maxChars)
}

internal fun matchSnippet(messageId: Long, role: String, normalized: String, needle: String, maxChars: Int = 64): DrawerMessageMatch? {
    val excerpt = normalized.searchExcerpt(needle, maxChars) ?: return null
    return DrawerMessageMatch(messageId, excerpt.text, excerpt.markStart, excerpt.markEnd, role)
}

internal fun filterDrawerConversations(
    conversations: List<Conversation>,
    query: String,
    filter: String,
    storyMatches: Map<String, DrawerMessageMatch>? = null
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
        val fileMatch = conversation.messages.any { msg ->
            msg.references.any { it.name.contains(needle, ignoreCase = true) } ||
                msg.generatedFiles.any { it.name.contains(needle, ignoreCase = true) }
        }
        val tagMatch = conversation.tags.any { it.contains(needle, ignoreCase = true) }
        val messageMatch = if (storyMatches != null) storyMatches[conversation.id]
            else findDrawerMessageMatch(conversation, needle)
        if (titleMatch || tagMatch || fileMatch || messageMatch != null) {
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
    filter: String,
    storyMatches: Map<String, DrawerMessageMatch>? = null
): DrawerListModel {
    val visible = filterDrawerConversations(conversations, query, filter, storyMatches)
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
    val fill by animateColorAsState(if (selected) AccentSoft else Color.Transparent,
        AsterSpring.motion(motionEnabled) { AsterSpring.snappy() }, label = "drawer-destination")
    val tint = if (selected) AccentInk else Ink
    val compact = LocalDensity.current.fontScale > 1.15f
    Surface(
        onClick = rememberAsterClick({ onNavigate(page) }),
        interactionSource = interaction, color = fill, contentColor = tint,
        shape = AsterShape.control,
        modifier = modifier.semantics { this.selected = selected }
            .appleSpringPressable(pressedScale = 0.975f, enabled = motionEnabled,
                enableHaptics = false, interactionSource = interaction)
    ) {
        if (compact) {
            Column(Modifier.heightIn(min = 56.dp).padding(vertical = 4.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(page.icon, null, Modifier.size(18.dp))
                Text(page.label, style = MaterialTheme.typography.labelMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        } else {
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                Icon(page.icon, null, Modifier.size(18.dp))
                Text(page.label, style = MaterialTheme.typography.labelLarge)
            }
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
    onWorkspaceSearch: (AppPage, String) -> Unit = { target, _ -> onNavigate(target) },
    onGlobalFind: ((String) -> Unit)? = null,
    history: DrawerHistory = remember(vm) { DrawerHistory.chat(vm) },
    activityRow: @Composable () -> Unit = {}
) {
    // Keep the real width for Material's drag anchors, without creating a hidden search
    // input, lazy history and workspace grid on cold start. Retain them after first use.
    val sheetSize = Modifier.fillMaxWidth(.90f).widthIn(max = 360.dp).fillMaxHeight()
    var mounted by remember { mutableStateOf(false) }
    if (!mounted && !isDrawerOpen) {
        Spacer(sheetSize)
        return
    }
    if (!mounted) SideEffect { mounted = true }
    var arranging by remember { mutableStateOf(false) }
    var query by rememberSaveable(history.page) { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<Conversation?>(null) }
    var renameCandidate by remember { mutableStateOf<Conversation?>(null) }
    var tagsCandidate by remember { mutableStateOf<Conversation?>(null) }
    var renameText by remember { mutableStateOf("") }
    var conversationFilter by rememberSaveable(history.page) { mutableStateOf("all") }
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
    val snapshot = if (isDrawerOpen) history.items() else emptyList()
    val stories = if (isDrawerOpen && normalizedQuery.isNotBlank()) history.rpSessions?.invoke() else null
    val readingContext = if (stories != null) history.readingContext?.invoke() else null
    val drawerModel by produceState(
        DrawerListModel.Empty, snapshot, isDrawerOpen, normalizedQuery, conversationFilter, stories, readingContext
    ) {
        value = when {
            !isDrawerOpen -> DrawerListModel.Empty
            normalizedQuery.isBlank() -> buildDrawerListModel(snapshot, "", conversationFilter)
            else -> {
                kotlinx.coroutines.delay(100L)
                withContext(Dispatchers.Default) {
                    val matches = stories?.mapNotNull { story ->
                        findStoryMatch(story, normalizedQuery, readingContext ?: RpReadingContext())?.let { story.id to it }
                    }?.toMap()
                    buildDrawerListModel(snapshot, normalizedQuery, conversationFilter, matches)
                }
            }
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
    val activeBusyId = if (history.page == AppPage.Chat) vm.generatingConversationId else if (history.busy()) history.activeId() else null
    val loadingId = if (history.page == AppPage.Chat && vm.isChatAttachmentLoading) vm.activeConversationId else null
    val deletableSelectedIds = remember(selectedIds, activeBusyId, loadingId, isDrawerOpen) {
        if (!isDrawerOpen || selectedIds.isEmpty()) emptyList()
        else selectedIds.filterNot { it == activeBusyId || it == loadingId }
    }

    ModalDrawerSheet(
        drawerState = drawerState,
        drawerContainerColor = asterGlassSurfaceColor(Canvas),
        drawerContentColor = Ink,
        drawerShape = RoundedCornerShape(topEnd = 32.dp, bottomEnd = 32.dp),
        windowInsets = WindowInsets(0, 0, 0, 0),
        modifier = sheetSize
            .asterGlass(RoundedCornerShape(topEnd = 32.dp, bottomEnd = 32.dp), readContent = true)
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
                AsterWordmark(size = 23)
                Spacer(Modifier.weight(1f))
                if (!keyboardVisible && !selectionMode && normalizedQuery.isBlank()) {
                    AsterIconButton(Icons.Rounded.Tune, "排列工作区", { arranging = true }, tint = MutedInk)
                }
                AsterIconButton(Icons.Rounded.AddComment, history.newLabel, history.onNew ?: onNewChat,
                    enabled = if (history.page == AppPage.Chat) vm.conversationsLoaded && !vm.isChatAttachmentLoading else !history.busy())
                AsterIconButton(Icons.Rounded.Close, "关闭侧栏", onClose)
            }
            AsterTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                placeholder = history.searchHint,
                showClearButton = true,
                clearContentDescription = "清空搜索",
                leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(19.dp)) },
                trailingIcon = if (onGlobalFind == null || query.isNotBlank() || selectionMode) null else {
                    {
                        TextButton({ onGlobalFind("") }) {
                            Text("全局查找", color = AccentInk, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                },
                shape = AsterShape.content
            )
            AnimatedVisibility(
                visible = normalizedQuery.isBlank() && !keyboardVisible && !selectionMode,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.editorial()) else ExitTransition.None
            ) {
                Column {
                    WorkspaceShortcuts(currentPage, onNavigate, arranging) { arranging = false }
                    if (isDrawerOpen) activityRow()
                }
            }
            AsterReveal(normalizedQuery.isNotEmpty() && !selectionMode, label = "drawer-search-actions") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onGlobalFind != null) AsterIconButton(Icons.Rounded.TravelExplore, "全局查找",
                        { onGlobalFind(normalizedQuery) }, tint = AccentInk)
                    AsterPillButton("搜项目", { onWorkspaceSearch(AppPage.Projects, normalizedQuery) },
                        compact = true, icon = Icons.Rounded.FolderOpen, modifier = Modifier.weight(1f))
                    AsterPillButton("搜作品", { onWorkspaceSearch(AppPage.Library, normalizedQuery) },
                        compact = true, icon = Icons.Rounded.CollectionsBookmark, modifier = Modifier.weight(1f))
                }
            }
            val dividerPad by animateDpAsState(
                targetValue = if (keyboardVisible || selectionMode) 2.dp else 6.dp,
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
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                listOf("全部", "收藏", "归档").forEachIndexed { index, label ->
                    val selected = filters[index] == conversationFilter
                    Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(AsterShape.control)
                        .semantics { this.selected = selected }
                        .clickable(role = androidx.compose.ui.semantics.Role.Tab, onClick = rememberAsterClick({ conversationFilter = filters[index] })),
                        contentAlignment = Alignment.Center) {
                        Text(label, style = MaterialTheme.typography.labelLarge,
                            color = if (selected) AccentInk else MutedInk,
                            modifier = Modifier.padding(vertical = 8.dp))
                        if (selected) Box(Modifier.align(Alignment.BottomCenter).width(24.dp)
                            .height(2.dp).background(AccentInk, RoundedCornerShape(1.dp)))
                    }
                }
            }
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
                                generating = if (history.page == AppPage.Chat) vm.generatingConversationId == conversation.id else history.busy() && history.activeId() == conversation.id,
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
                                generating = if (history.page == AppPage.Chat) vm.generatingConversationId == conversation.id else history.busy() && history.activeId() == conversation.id,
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
                            val updates = LocalUpdater.current
                            val notification by remember(updates) { derivedStateOf { updates?.state?.badge == true } }
                            if (notification) Box(Modifier.padding(end = 7.dp).size(8.dp)
                                .background(Accent, androidx.compose.foundation.shape.CircleShape)
                                .semantics { contentDescription = "有可用的 Aster 更新" })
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
        val undoable = history.supportsUndoDelete
        val title = when {
            !undoable -> "永久删除所选 $count 条${history.itemNoun}？"
            count == 1 -> "删除这段对话？"
            else -> "删除所选 $count 段对话？"
        }
        val message = buildString {
            if (undoable) {
                append("所选对话及其中的消息和草稿将被删除。可在提示消失前一次撤销全部删除。")
            } else {
                append("所选 $count 条${history.itemNoun}及其中的全部内容将被永久删除，此操作无法撤销。")
            }
            if (skippedBusy > 0) {
                append("\n有 $skippedBusy 条正在处理，将自动保留。")
            }
        }
        AdConfirmDialog(
            title = title,
            message = message,
            confirmLabel = if (undoable) "删除" else "永久删除",
            dismissLabel = "取消",
            icon = Icons.Rounded.DeleteOutline,
            destructive = true,
            onConfirm = {
                val targets = deletableSelectedIds.toList()
                if (history.page == AppPage.Chat) vm.deleteConversations(targets)
                else targets.forEach(history.delete)
                exitSelectionMode()
                if (!undoable) {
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
                "“${conversation.title}”及其中的全部消息将被删除，可在提示消失前撤销。"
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
        if (generating) "正在生成…" else conversation.messages.lastOrNull { !it.isContinuation && it.content.isNotBlank() }
            ?.content?.take(180)?.let(::drawerReadingText).orEmpty().ifBlank { "还没有消息" }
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
                        maxLines = 2,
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
                        supportsUndoDelete -> "可在提示消失前撤销"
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
    val onNew: (() -> Unit)? = null,
    val rpSessions: (() -> List<com.adong.adchat.data.rp.RpSession>)? = null,
    val readingContext: (() -> RpReadingContext)? = null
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
            searchHint = "搜索对话、文件或标签",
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
            searchHint = "搜索剧情、台词或标签",
            newLabel = "新建剧情",
            items = { vm.drawerConversations() },
            rpSessions = { vm.sessions.toList() },
            readingContext = { vm.readingContext },
            onSelectMessage = { story, message ->
                if (vm.jumpTo(story, message)) onSelected()
                else onSelectRejected(vm.error ?: "这条消息暂时无法定位")
            },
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
                    onSelected()
                } else {
                    vm.error?.takeIf(String::isNotBlank)?.let(onSelectRejected)
                }
            },
            onNew = { vm.requestNewSession(); onSelected() }
        )
    }
}

@Composable
private fun WorkspaceShortcuts(current: AppPage, navigate: (AppPage) -> Unit, arranging: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("aster_navigation", 0) }
    val order = rememberWorkspaceOrder()
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        (listOf(AppPage.Chat) + order).chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                row.forEach { target ->
                    DrawerWorkspaceEntry(target, current == target, navigate, Modifier.weight(1f))
                }
            }
        }
    }
    if (arranging) AsterOptionsSheet("排列工作区", "对话保持在第一位，其他入口可以调换顺序", close) {
        order.forEachIndexed { index, entry ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(entry.icon, null, tint = if (index == 0) AccentInk else MutedInk)
                Text(entry.label, Modifier.padding(horizontal = 12.dp).weight(1f), color = Ink)
                fun move(to: Int) {
                    val next = order.toMutableList().apply { add(to, removeAt(index)) }
                    prefs.edit().putString("order", next.joinToString(",") { it.name }).apply()
                }
                AsterIconButton(Icons.Rounded.VerticalAlignTop, "固定" + entry.label, { move(0) }, enabled = index > 0)
                AsterIconButton(Icons.Rounded.ArrowUpward, "上移" + entry.label, { move(index - 1) }, enabled = index > 0)
                AsterIconButton(Icons.Rounded.ArrowDownward, "下移" + entry.label, { move(index + 1) }, enabled = index < order.lastIndex)
            }
        }
    }
}
