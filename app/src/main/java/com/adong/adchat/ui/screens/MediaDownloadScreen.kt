package com.adong.adchat.ui.screens

import android.Manifest
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.adong.adchat.media.*
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.media.*
import com.adong.adchat.ui.theme.*
import com.adong.adchat.ui.workspace.EmptyPortfolio
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun MediaDownloadScreen(vm: MediaDownloadViewModel, onOpenDrawer: () -> Unit) {
    val context = LocalContext.current
    val phase by remember(vm) { derivedStateOf { vm.state.value.phase } }
    val downloads by remember(vm) { derivedStateOf { vm.state.value.downloads } }
    val queuedLinks by remember(vm) { derivedStateOf { vm.state.value.queuedLinks } }
    val listState = rememberLazyListState()
    val resultState = rememberLazyListState()
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var queueOptions by rememberSaveable { mutableStateOf(false) }
    if (queueOptions) MediaQueueOptions(vm) { queueOptions = false }
    var query by rememberSaveable { mutableStateOf("") }
    var fileFilter by rememberSaveable { mutableIntStateOf(0) }
    val visibleDownloads = remember(downloads, query, fileFilter) {
        val needle = query.trim()
        downloads.filter { record ->
            (fileFilter == 0 || record.isGifFile() == (fileFilter == 2)) &&
                (needle.isEmpty() || record.title.contains(needle, true) || record.author.contains(needle, true) ||
                    record.platform.displayName.contains(needle, true) || record.qualityLabel.contains(needle, true))
        }
    }
    val biliSession by remember(vm) { derivedStateOf { vm.state.value.biliSession } }
    val notice by remember(vm) { derivedStateOf { vm.state.value.notice } }
    val galleryPermissionRecordId by remember(vm) { derivedStateOf { vm.state.value.galleryPermissionRecordId } }

    val snackbarHostState = remember { SnackbarHostState() }
    var deleteCandidate by remember { mutableStateOf<MediaDownloadRecord?>(null) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    var biliAuthDialogVisible by remember { mutableStateOf(false) }
    val gifVm: VideoToGifViewModel = viewModel()
    val gifSheetVisible by gifVm.hasActiveSource.collectAsState()
    var pendingGifGalleryRecord by remember { mutableStateOf<MediaDownloadRecord?>(null) }
    val gifScope = rememberCoroutineScope()
    val galleryPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.onGalleryPermissionResult(it)
    }
    val gifGalleryPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val record = pendingGifGalleryRecord
        pendingGifGalleryRecord = null
        if (record == null) return@rememberLauncherForActivityResult
        if (!granted) {
            gifVm.reportSaveFeedback("GIF 已生成，未获得相册权限", isError = true)
            vm.showNotice("GIF 已生成，未获得相册权限")
            return@rememberLauncherForActivityResult
        }
        gifScope.launch {
            when (val result = gifVm.saveToGallery(record)) {
                is MediaGallerySaveResult.Saved -> {
                    vm.updateDownloadRecord(record.copy(galleryUri = result.uri))
                }
                MediaGallerySaveResult.PermissionRequired -> {
                    gifVm.reportSaveFeedback("GIF 已生成，未获得相册权限", isError = true)
                }
                is MediaGallerySaveResult.Failed -> Unit
            }
        }
    }

    LaunchedEffect(Unit) {
        vm.ensureLoaded()
    }
    LaunchedEffect(visibleDownloads) {
        if (visibleDownloads.isEmpty()) {
            selectionMode = false
            selectedIds = emptySet()
        } else if (selectedIds.isNotEmpty()) {
            val validIds = visibleDownloads.mapTo(hashSetOf()) { it.id }
            selectedIds = selectedIds.intersect(validIds)
        }
    }
    LaunchedEffect(notice) {
        notice?.let {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(it)
            vm.consumeNotice()
        }
    }
    LaunchedEffect(galleryPermissionRecordId) {
        if (galleryPermissionRecordId != null) {
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                galleryPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                vm.onGalleryPermissionResult(true)
            }
        }
    }
    BackHandler(enabled = selectionMode) {
        selectionMode = false
        selectedIds = emptySet()
    }
    BackHandler(enabled = !selectionMode && phase == MediaWorkspacePhase.Verification) { vm.cancelResolve() }

    val motionEnabled = LocalAsterMotionEnabled.current

    Box(Modifier.fillMaxSize().background(asterPageBackgroundColor())) {
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            val width = toolPaneWidth(maxWidth)
            val split = width != null
            val target = if (split) resultState else listState
            val historyIndex = (if (split) 0 else if (queuedLinks.isEmpty()) 1 else 2) +
                (if (phase == MediaWorkspacePhase.Idle) 0 else 1)
            val atHistory by remember(listState, historyIndex) {
                derivedStateOf { listState.firstVisibleItemIndex >= historyIndex }
            }
            val focus = LocalFocusManager.current
            LaunchedEffect(phase, split) {
                if (phase == MediaWorkspacePhase.Resolving || phase == MediaWorkspacePhase.Verification) {
                    val index = if (split) 0 else if (queuedLinks.isEmpty()) 1 else 2
                    if (motionEnabled) target.animateScrollToItem(index) else target.scrollToItem(index)
                }
            }
            val editor: LazyListScope.() -> Unit = {
                item(key = "input-card") {
                    LinkInputSection(
                        vm = vm,
                        biliSession = biliSession,
                        busy = phase in setOf(MediaWorkspacePhase.Resolving, MediaWorkspacePhase.Verification, MediaWorkspacePhase.Downloading),
                        onOpenBiliAuth = { biliAuthDialogVisible = true }
                    )
                }
                if (queuedLinks.isNotEmpty()) item(key = "queue") {
                    val busy = phase in setOf(MediaWorkspacePhase.Resolving, MediaWorkspacePhase.Verification, MediaWorkspacePhase.Downloading)
                    Box(if (motionEnabled) Modifier.animateItem() else Modifier) {
                        MediaQueue(vm, queuedLinks, busy)
                    }
                }
            }
            val results: LazyListScope.() -> Unit = {
                if (phase != MediaWorkspacePhase.Idle) item(key = "workspace") {
                    MediaWorkspaceSection(
                        vm = vm,
                        phase = phase,
                        downloads = downloads,
                        biliSession = biliSession,
                        motionEnabled = motionEnabled,
                        onOpenBiliAuth = { biliAuthDialogVisible = true }
                    )
                }
                item(key = "history-header") {
                    DownloadSectionHeader(
                        count = visibleDownloads.size,
                        total = downloads.size,
                        searching = showSearch,
                        onSearch = {
                            showSearch = !showSearch
                            if (!showSearch) { query = ""; fileFilter = 0 }
                        },
                        selectionMode = selectionMode,
                        selectedCount = selectedIds.size,
                        onToggleSelectionMode = {
                            selectionMode = !selectionMode
                            if (!selectionMode) selectedIds = emptySet()
                        },
                        onToggleSelectAll = {
                            selectedIds = if (selectedIds.size == visibleDownloads.size) emptySet()
                            else visibleDownloads.mapTo(hashSetOf()) { it.id }
                        },
                        onRequestBatchDelete = {
                            if (selectedIds.isNotEmpty()) confirmBatchDelete = true
                        }
                    )
                    AsterReveal(showSearch && !selectionMode, label = "download-search") {
                        Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                            LibrarySearch(query, { query = it }, "搜索名称、作者、平台或清晰度",
                                listOf("全部", "视频", "GIF"), fileFilter, { fileFilter = it })
                        }
                    }
                }
                if (downloads.isEmpty()) item(key = "history-empty") { EmptyDownloadHistory() }
                else if (visibleDownloads.isEmpty()) item(key = "history-no-match") { Text("没有匹配的文件", color = MutedInk) }
                else items(visibleDownloads, key = MediaDownloadRecord::id) { record ->
                    val isSelected = record.id in selectedIds
                    DownloadHistoryItem(
                        record = record,
                        selectionMode = selectionMode,
                        selected = isSelected,
                        modifier = if (motionEnabled) Modifier.animateItem() else Modifier,
                        onOpen = { vm.openDownload(record) },
                        onShare = { vm.shareDownload(record) },
                        onResolveSource = {
                            vm.acceptSharedText(record.sourceUrl)
                            gifScope.launch {
                                if (motionEnabled) listState.animateScrollToItem(0) else listState.scrollToItem(0)
                            }
                        },
                        onCopyLink = record.sourceUrl.takeIf(String::isNotBlank)?.let { url ->
                            {
                                val copied = safeCopyText(context, "原链接", url)
                                vm.showNotice(if (copied) "原链接已复制" else "无法访问剪贴板")
                            }
                        },
                        onResaveToGallery = { vm.saveRecordToGallery(record) },
                        onDelete = { deleteCandidate = record },
                        onConvertToGif = if (record.isGifFile()) null else {
                            { gifVm.start(record) }
                        },
                        onToggleSelect = {
                            selectedIds = if (isSelected) selectedIds - record.id else selectedIds + record.id
                        },
                        onEnterSelection = {
                            selectionMode = true
                            selectedIds = selectedIds + record.id
                        }
                    )
                }
            }
            Column(Modifier.fillMaxSize()) {
                AsterPageHeader("下载", onOpenDrawer, Modifier.padding(horizontal = 8.dp)) {
                    AsterIconButton(Icons.AutoMirrored.Rounded.PlaylistAdd, "队列设置", { queueOptions = true })
                    if (biliSession != null) {
                        AsterIconButton(Icons.Rounded.ManageAccounts, "管理 B 站授权", { biliAuthDialogVisible = true })
                    }
                    if (!split && downloads.isNotEmpty()) TextButton(onClick = {
                        focus.clearFocus()
                        val index = if (atHistory) 0 else historyIndex
                        gifScope.launch {
                            if (motionEnabled) listState.animateScrollToItem(index) else listState.scrollToItem(index)
                        }
                    }) { Text(if (atHistory) "粘贴链接" else "下载记录", color = AccentInk) }
                }
                ToolPanes(width, listState, resultState, editor, results)
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) { data ->
            AsterPaperSnackbar(
                message = data.visuals.message,
                actionLabel = data.visuals.actionLabel,
                onAction = { data.performAction() },
                onDismiss = { data.dismiss() }
            )
        }
    }

    deleteCandidate?.let { record ->
        AdConfirmDialog(
            title = if (record.isGifFile()) "删除 GIF？" else "删除视频？",
            message = if (record.galleryUri.isBlank()) "应用内文件也会被删除。" else "应用内文件会被删除，相册中的副本会保留。",
            confirmLabel = "删除", dismissLabel = "保留",
            icon = Icons.Rounded.DeleteOutline, destructive = true,
            onConfirm = { vm.removeDownload(record.id, true); deleteCandidate = null },
            onDismiss = { deleteCandidate = null }
        )
    }

    if (confirmBatchDelete && selectedIds.isNotEmpty()) {
        val count = selectedIds.size
        AdConfirmDialog(
            title = "删除选中的 $count 个文件？",
            message = "应用内保存的文件会被删除，已写入系统相册的副本不受影响。",
            confirmLabel = "删除 ($count)",
            dismissLabel = "取消",
            icon = Icons.Rounded.DeleteOutline,
            destructive = true,
            onConfirm = {
                val idsToRemove = selectedIds
                confirmBatchDelete = false
                selectionMode = false
                selectedIds = emptySet()
                vm.removeDownloads(idsToRemove, deleteFiles = true)
            },
            onDismiss = { confirmBatchDelete = false }
        )
    }

    if (biliAuthDialogVisible) {
        BilibiliAuthDialog(
            currentSession = biliSession,
            onAuthorized = vm::onBilibiliAuthorized,
            onLogout = vm::logoutBilibili,
            onDismiss = { biliAuthDialogVisible = false }
        )
    }

    if (gifSheetVisible) {
        VideoToGifSheet(
            vm = gifVm,
            onCreated = vm::addDownloadRecord,
            onRecordUpdated = vm::updateDownloadRecord,
            onShare = { record -> vm.shareDownload(record) },
            onRequestLegacyGalleryPermission = { record ->
                pendingGifGalleryRecord = record
                gifGalleryPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            },
            onNotice = vm::showNotice,
            onDismiss = {
                pendingGifGalleryRecord = null
            }
        )
    }
}

@Composable
private fun LinkInputSection(
    vm: MediaDownloadViewModel,
    biliSession: BilibiliTvSession?,
    busy: Boolean,
    onOpenBiliAuth: () -> Unit
) {
    val input by remember(vm) { derivedStateOf { vm.state.value.input } }
    val detectedPlatform by remember(vm) { derivedStateOf { vm.state.value.detectedPlatform } }
    LinkInputCard(
        value = input,
        detectedPlatform = detectedPlatform,
        biliSession = biliSession,
        busy = busy,
        onValueChange = vm::updateInput,
        onEmptyClipboard = { vm.showNotice("剪贴板为空") },
        onOpenBiliAuth = onOpenBiliAuth,
        onResolve = vm::resolve,
        onQueue = { vm.queueLinks(input, clearInput = true) }
    )
}

@Composable
private fun MediaWorkspaceSection(
    vm: MediaDownloadViewModel,
    phase: MediaWorkspacePhase,
    downloads: List<MediaDownloadRecord>,
    biliSession: BilibiliTvSession?,
    motionEnabled: Boolean,
    onOpenBiliAuth: () -> Unit
) {
    val resolveRequest by remember(vm) { derivedStateOf { vm.state.value.resolveRequest } }
    val resolverMessage by remember(vm) { derivedStateOf { vm.state.value.resolverMessage } }
    val detectedPlatform by remember(vm) { derivedStateOf { vm.state.value.detectedPlatform } }
    val resolvedMedia by remember(vm) { derivedStateOf { vm.state.value.resolvedMedia } }
    val errorMessage by remember(vm) { derivedStateOf { vm.state.value.errorMessage } }
    val hasInput by remember(vm) { derivedStateOf { vm.state.value.input.isNotBlank() } }

    AnimatedContent(
        targetState = phase,
        // Progress/verification updates belong to the existing card. Retain its
        // WebView/card state instead of crossfading two copies of the workspace.
        contentKey = { current -> when (current) {
            MediaWorkspacePhase.Verification -> MediaWorkspacePhase.Resolving
            MediaWorkspacePhase.Downloading -> MediaWorkspacePhase.Ready
            else -> current
        } },
        transitionSpec = {
            if (motionEnabled) {
                ((fadeIn(AsterSpring.editorial()) + slideInVertically(AsterSpring.spatial()) { it / 20 }) togetherWith
                    (fadeOut(AsterSpring.editorial()) + slideOutVertically(AsterSpring.spatial()) { -it / 24 }))
                    .using(null)
            } else {
                (fadeIn(snap()) togetherWith fadeOut(snap())).using(null)
            }
        },
        label = "media-workspace"
    ) { currentPhase ->
        when (currentPhase) {
            MediaWorkspacePhase.Idle -> Unit
            MediaWorkspacePhase.Resolving, MediaWorkspacePhase.Verification -> {
                resolveRequest?.let { request ->
                    DouyinResolverCard(
                        request, currentPhase == MediaWorkspacePhase.Verification, resolverMessage,
                        { vm.onResolverProgress(it, request.token) },
                        { vm.onVerificationRequired(it, request.token) },
                        { vm.onResolved(it, request.token) },
                        { vm.onResolveFailed(it, request.token) }, vm::cancelResolve
                    )
                } ?: RemoteResolverCard(detectedPlatform, resolverMessage, vm::cancelResolve)
            }
            MediaWorkspacePhase.Ready, MediaWorkspacePhase.Downloading -> resolvedMedia?.let { media ->
                val record = remember(downloads, media.videoId, media.platform, media.qualityLabel, media.availableVariants.size) {
                    downloads.firstOrNull {
                        it.videoId == media.videoId && it.platform == media.platform &&
                            (it.qualityLabel == media.qualityLabel || media.availableVariants.size <= 1)
                    }
                }
                ResolvedMediaCard(
                    vm = vm,
                    media = media,
                    downloading = currentPhase == MediaWorkspacePhase.Downloading,
                    downloadedRecord = record,
                    biliSession = biliSession,
                    onVariantSelected = vm::selectVariant,
                    onOpenBiliAuth = onOpenBiliAuth,
                    onReResolve = vm::resolve,
                    onDownload = vm::startDownload,
                    onOpenDownloaded = vm::openDownload,
                    onCancel = vm::cancelDownload
                )
            }
            MediaWorkspacePhase.Error -> ErrorCard(errorMessage, hasInput,
                vm.state.value.canRetryDownload && resolvedMedia != null, vm::retry, vm::resolve)
        }
    }
}

@Composable
private fun LinkInputCard(
    value: String,
    detectedPlatform: MediaPlatform?,
    biliSession: BilibiliTvSession?,
    busy: Boolean,
    onValueChange: (String) -> Unit,
    onEmptyClipboard: () -> Unit,
    onOpenBiliAuth: () -> Unit,
    onResolve: () -> Unit,
    onQueue: () -> Unit
) {
    val inspection = remember(value) { MediaInputParser.inspect(value) }
    val batch = inspection.multiple && inspection.links.isNotEmpty() || inspection.tooMany
    val proceed = if (batch) onQueue else onResolve
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    Column(Modifier.fillMaxWidth().testTag("download-input")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("分享链接", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Ink)
            AsterPillButton(
                text = "粘贴",
                icon = Icons.Rounded.ContentPaste,
                compact = true,
                enabled = !busy,
                onClick = {
                    val clip = safePasteText(context)
                    if (clip != null) onValueChange(clip) else onEmptyClipboard()
                }
            )
        }
        Spacer(Modifier.height(10.dp))
        AsterTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().testTag("media-link"),
            singleLine = false,
            minLines = 2,
            maxLines = 4,
            placeholder = "粘贴单条或多条链接，也可直接粘贴分享文字…",
            enabled = !busy,
            showClearButton = true,
            clearContentDescription = "清空链接",
            containerColor = Surface,
            shape = AsterShape.card,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (value.isNotBlank() && !busy) { focusManager.clearFocus(); proceed() }
            })
        )
        Spacer(Modifier.height(12.dp))
        AsterReveal(!batch && detectedPlatform == MediaPlatform.Bilibili, label = "bili-login") {
            Box(Modifier.testTag("media-bili-auth").padding(bottom = 12.dp)) {
                BilibiliHdAuthChip(session = biliSession, onClick = onOpenBiliAuth)
            }
        }
        AsterReveal(batch, label = "download-review") {
            Text(if (inspection.tooMany) "内容过长，请拆成几批。" else buildString {
                append("识别到 ${inspection.links.size} 条支持的链接")
                if (inspection.duplicates > 0) append(" · 已去重 ${inspection.duplicates} 条")
                if (inspection.unsupported > 0) append(" · 跳过 ${inspection.unsupported} 条")
                append("。加入队列后可逐条确认。")
            }, style = MaterialTheme.typography.bodySmall, color = MutedInk, modifier = Modifier.padding(bottom = 12.dp))
        }
        AsterPrimaryButton(
            text = if (busy) "正在处理" else if (batch) "加入待处理队列" else "解析链接",
            icon = if (busy) null else if (batch) Icons.AutoMirrored.Rounded.PlaylistAdd else Icons.Rounded.ArrowDownward,
            enabled = value.isNotBlank() && !busy,
            onClick = { focusManager.clearFocus(); proceed() },
            modifier = Modifier.fillMaxWidth()
        )
        AsterReveal(value.isBlank(), label = "platform-list") {
            Row(Modifier.fillMaxWidth().padding(top = 14.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                MediaPlatform.entries.forEach { PlatformMiniLabel(it, false) }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun BilibiliHdAuthChip(
    session: BilibiliTvSession?,
    onClick: () -> Unit
) {
    val active = session != null
    val tint = if (active) platformColor(MediaPlatform.Bilibili) else MutedInk
    val bg = if (active) platformSoftColor(MediaPlatform.Bilibili) else Canvas
    val border = if (active) tint.copy(alpha = 0.24f) else Hairline
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = rememberAsterClick(onClick),
        interactionSource = interaction,
        color = bg,
        contentColor = tint,
        shape = AsterShape.control,
        border = BorderStroke(1.dp, border),
        modifier = Modifier
            .fillMaxWidth()
            .appleSpringPressable(pressedScale = 0.98f, enableHaptics = false, interactionSource = interaction)
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (active) Icons.Rounded.CheckCircle else Icons.Rounded.Hd,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = if (active) {
                    "B站 ${session?.uname?.ifBlank { "已授权" }} · ${session?.vipLabel?.ifBlank { "1080P 无水印" }}"
                } else {
                    "B 站高清画质授权"
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (active) "管理" else "去授权",
                style = MaterialTheme.typography.labelSmall,
                color = if (active) tint else AccentInk
            )
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (active) tint else AccentInk
            )
        }
    }
}

@Composable
private fun RemoteResolverCard(platform: MediaPlatform?, message: String, onCancel: () -> Unit) {
    Surface(modifier = Modifier.asterFlowBorder(true, AsterShape.card, platformColor(platform)),
        color = Surface, shape = AsterShape.card, border = BorderStroke(1.dp, Hairline)) {
        Column(Modifier.padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(AsterShape.control).background(platformSoftColor(platform)), contentAlignment = Alignment.Center) {
                    PlatformIcon(platform, Modifier.size(21.dp), platformColor(platform))
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(platform?.displayName ?: "视频", style = MaterialTheme.typography.titleSmall, color = Ink)
                    Text(message.ifBlank { "正在解析" }, color = MutedInk, style = MaterialTheme.typography.bodySmall)
                }
                AsterIconButton(Icons.Rounded.Close, "取消", onCancel, tint = MutedInk)
            }
            Spacer(Modifier.height(12.dp))
            AsterProgressBar(color = platformColor(platform), trackColor = platformSoftColor(platform))
        }
    }
}

@Composable
private fun DouyinResolverCard(
    request: DouyinResolveRequest,
    verificationVisible: Boolean,
    message: String,
    onProgress: (String) -> Unit,
    onVerificationRequired: (String) -> Unit,
    onResolved: (ResolvedMedia) -> Unit,
    onFailure: (String) -> Unit,
    onCancel: () -> Unit
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    Surface(
        color = Surface, shape = AsterShape.card, border = BorderStroke(1.dp, Hairline),
        shadowElevation = if (verificationVisible) 4.dp else 0.dp,
        modifier = Modifier.fillMaxWidth().asterFlowBorder(!verificationVisible, AsterShape.card, Sage)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(AsterShape.control).background(if (verificationVisible) AccentSoft else SageSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (verificationVisible) Icons.Rounded.Security else Icons.Rounded.MusicNote, null, tint = if (verificationVisible) AccentInk else Sage, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (verificationVisible) "完成验证" else "抖音", style = MaterialTheme.typography.titleSmall, color = Ink)
                    Text(message.ifBlank { request.message }, color = MutedInk, style = MaterialTheme.typography.bodySmall)
                }
                AsterIconButton(Icons.Rounded.Close, "取消", onCancel, tint = MutedInk)
            }
            Spacer(Modifier.height(10.dp))
            Box(
                // Animate the viewport around one measured WebView, not its browser layout on
                // every frame. Resolver text/progress updates cannot restart this size change.
                Modifier.fillMaxWidth()
                    .then(if (motionEnabled) Modifier.animateContentSize(AsterSpring.spatial()) else Modifier)
                    .height(if (verificationVisible) 500.dp else 150.dp)
                    .clip(AsterShape.content).background(Canvas)
            ) {
                DouyinResolverWebView(request, Modifier.fillMaxSize(), onProgress, onVerificationRequired, onResolved, onFailure)
                if (!verificationVisible) {
                    Column(Modifier.fillMaxSize().background(Canvas), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        AsterLoadingIndicator(size = 30.dp, tint = Accent)
                        Spacer(Modifier.height(10.dp))
                        Text("正在读取视频信息", color = MutedInk, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun ResolvedMediaCard(
    vm: MediaDownloadViewModel,
    media: ResolvedMedia,
    downloading: Boolean,
    downloadedRecord: MediaDownloadRecord?,
    biliSession: BilibiliTvSession?,
    onVariantSelected: (String) -> Unit,
    onOpenBiliAuth: () -> Unit,
    onReResolve: () -> Unit,
    onDownload: () -> Unit,
    onOpenDownloaded: (MediaDownloadRecord) -> Unit,
    onCancel: () -> Unit
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    var previewVisible by remember(media.mediaUrl) { mutableStateOf(false) }
    val needsWatermarkUpgrade = downloadedRecord != null && media.prefersWatermarkFree && !downloadedRecord.watermarkFree
    val alreadyDownloaded = downloadedRecord != null && !needsWatermarkUpgrade
    BackHandler(enabled = previewVisible) { previewVisible = false }
    LaunchedEffect(downloading) { if (downloading) previewVisible = false }

    Surface(modifier = Modifier.asterFlowBorder(downloading, AsterShape.card, platformColor(media.platform)),
        color = Surface, shape = AsterShape.card, border = BorderStroke(1.dp, Hairline), shadowElevation = 1.dp) {
        Column {
            AnimatedContent(
                targetState = previewVisible,
                transitionSpec = {
                    if (motionEnabled) {
                        ((fadeIn(AsterSpring.editorial()) + scaleIn(AsterSpring.spatial(), initialScale = .98f)) togetherWith
                            fadeOut(AsterSpring.editorial())).using(SizeTransform { _, _ -> AsterSpring.spatial() })
                    } else {
                        fadeIn(snap()) togetherWith fadeOut(snap())
                    }
                },
                label = "preview"
            ) { showingPreview ->
                if (showingPreview) {
                    MediaPreviewPlayer(
                        media = media,
                        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                        onReResolve = {
                            previewVisible = false
                            onReResolve()
                        },
                        onClose = { previewVisible = false }
                    )
                } else {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        val thumbInteraction = remember(media.mediaUrl) { MutableInteractionSource() }
                        Box(
                            Modifier.width(124.dp).aspectRatio(16f / 9f).clip(AsterShape.control).background(SurfaceInset)
                                .appleSpringPressable(pressedScale = .97f, enableHaptics = false, interactionSource = thumbInteraction)
                                .clickable(interactionSource = thumbInteraction, indication = null, onClick = rememberAsterClick({ previewVisible = true })),
                            contentAlignment = Alignment.Center
                        ) {
                            MediaThumbnail(
                                url = media.thumbnailUrl,
                                fallbackUrl = media.thumbnailFallbackUrl,
                                referer = media.referer,
                                userAgent = media.userAgent,
                                cookieHeader = media.cookieHeader,
                                videoSource = media.mediaUrl,
                                modifier = Modifier.fillMaxSize()
                            )
                            Surface(color = Night.copy(alpha = .72f), shape = CircleShape) {
                                Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.PlayArrow, "预览", tint = Color.White, modifier = Modifier.size(24.dp)) }
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            PlatformBadge(media.platform)
                            Spacer(Modifier.height(7.dp))
                            Text(media.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, lineHeight = 20.sp)
                            if (media.author.isNotBlank()) {
                                Spacer(Modifier.height(3.dp))
                                Text(media.author, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MutedInk, style = MaterialTheme.typography.labelMedium)
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                buildString {
                                    append(media.qualityLabel.ifBlank { "原始画质" })
                                    if (media.expectedFileSize > 0L) append(" · ${formatBytes(media.expectedFileSize)}")
                                    if (media.prefersWatermarkFree && "无水印" !in media.qualityLabel) append(" · 无水印")
                                },
                                color = platformColor(media.platform), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            if ((media.availableVariants.size > 1 || (media.platform == MediaPlatform.Bilibili && biliSession == null)) && !downloading) {
                val variantScroll = rememberScrollState()
                val fadeSurface = Surface
                Box(
                    Modifier
                        .fillMaxWidth()
                        .drawWithContent {
                            drawContent()
                            if (variantScroll.canScrollForward) {
                                val fadeWidth = 28.dp.toPx()
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(Color.Transparent, fadeSurface),
                                        startX = size.width - fadeWidth,
                                        endX = size.width
                                    ),
                                    topLeft = Offset(size.width - fadeWidth, 0f),
                                    size = Size(fadeWidth, size.height)
                                )
                            }
                        }
                ) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(variantScroll).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        media.availableVariants.forEach { variant ->
                            val selected = variant.mediaUrl == media.mediaUrl
                            val chipInteraction = remember(variant.id) { MutableInteractionSource() }
                            Surface(
                                onClick = rememberAsterClick({ onVariantSelected(variant.id) }),
                                interactionSource = chipInteraction,
                                color = if (selected) platformSoftColor(media.platform) else Canvas,
                                contentColor = if (selected) platformColor(media.platform) else MutedInk,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, if (selected) platformColor(media.platform).copy(alpha = .24f) else Hairline),
                                modifier = Modifier.appleSpringPressable(pressedScale = 0.95f, enableHaptics = false, interactionSource = chipInteraction)
                            ) {
                                Row(Modifier.padding(horizontal = 11.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (selected) { Icon(Icons.Rounded.Check, null, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)) }
                                    Text(variant.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        if (media.platform == MediaPlatform.Bilibili && biliSession == null) {
                            val unlockInteraction = remember { MutableInteractionSource() }
                            Surface(
                                onClick = rememberAsterClick(onOpenBiliAuth),
                                interactionSource = unlockInteraction,
                                color = Canvas,
                                contentColor = platformColor(MediaPlatform.Bilibili),
                                shape = CircleShape,
                                border = BorderStroke(1.dp, platformColor(MediaPlatform.Bilibili).copy(alpha = 0.28f)),
                                modifier = Modifier.appleSpringPressable(pressedScale = 0.95f, enableHaptics = false, interactionSource = unlockInteraction)
                            ) {
                                Row(Modifier.padding(horizontal = 11.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Hd, null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("解锁 1080P/4K 无水印", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            val action = when {
                downloading -> MediaAction.Transfer
                alreadyDownloaded -> MediaAction.Open
                else -> MediaAction.Download
            }
            AsterScene(action, "media-action", Modifier.fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                .then(if (motionEnabled) Modifier.animateContentSize(AsterSpring.spatial()) else Modifier)) { shown ->
                if (shown == MediaAction.Transfer) DownloadProgressSection(vm, onCancel, shown == action)
                else Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    AsterPillButton(
                        text = "预览",
                        icon = Icons.Rounded.PlayArrow,
                        enabled = shown == action,
                        onClick = { previewVisible = true },
                        modifier = Modifier.weight(.4f).heightIn(min = 48.dp)
                    )
                    AsterPillButton(
                        text = if (shown == MediaAction.Open) "打开" else "下载",
                        icon = if (shown == MediaAction.Open) Icons.AutoMirrored.Rounded.OpenInNew else Icons.Rounded.Download,
                        primary = true, enabled = shown == action,
                        onClick = { if (shown == MediaAction.Open) downloadedRecord?.let(onOpenDownloaded) else onDownload() },
                        modifier = Modifier.weight(.6f).heightIn(min = 48.dp)
                    )
                }
            }
        }
    }
}

private enum class MediaAction { Download, Transfer, Open }

@Composable
private fun DownloadProgressSection(vm: MediaDownloadViewModel, onCancel: () -> Unit, active: Boolean) {
    val progress by remember(vm) { derivedStateOf { vm.state.value.downloadProgress } }
    val savingToGallery by remember(vm) { derivedStateOf { vm.state.value.savingToGallery } }
    DownloadProgressBlock(progress, savingToGallery, onCancel, active)
}

@Composable
private fun DownloadProgressBlock(progress: MediaDownloadProgress, savingToGallery: Boolean, onCancel: () -> Unit, active: Boolean) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        savingToGallery -> "正在保存到相册"
                        progress.totalBytes > 0L -> "${(progress.fraction.coerceIn(0f, 1f) * 100).toInt()}%"
                        else -> "正在连接"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = Ink
                )
                Text(
                    buildString {
                        append(formatBytes(progress.downloadedBytes))
                        if (progress.totalBytes > 0L) append(" / ${formatBytes(progress.totalBytes)}")
                        if (progress.bytesPerSecond > 0L) append(" · ${formatSpeed(progress.bytesPerSecond)}")
                        if (progress.totalBytes > progress.downloadedBytes && progress.bytesPerSecond > 0) {
                            val seconds = (progress.totalBytes - progress.downloadedBytes) / progress.bytesPerSecond
                            if (seconds >= 1L) append(if (seconds >= 60) " · 约 ${seconds / 60} 分钟" else " · 约 $seconds 秒")
                        }
                        if (progress.connectionCount > 1) append(" · ${progress.connectionCount} 路")
                    }, color = MutedInk, style = MaterialTheme.typography.labelMedium
                )
            }
            if (!savingToGallery) {
                AsterIconButton(Icons.Rounded.Close, "取消", onCancel, enabled = active, tint = Danger)
            }
        }
        Spacer(Modifier.height(9.dp))
        AsterProgressBar(
            progress = if (progress.totalBytes > 0L) progress.fraction.coerceIn(0f, 1f) else null,
            height = 6.dp,
            color = Accent
        )
    }
}

@Composable
private fun ErrorCard(message: String, canRetry: Boolean, downloadFailed: Boolean, onRetry: () -> Unit, onResolve: () -> Unit) {
    Surface(color = DangerSoft, shape = AsterShape.card, border = BorderStroke(1.dp, Danger.copy(alpha = .2f))) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = Danger, modifier = Modifier.size(22.dp))
                Text(message, color = Ink, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f).padding(start = 10.dp))
            }
            if (canRetry) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AsterPillButton(if (downloadFailed) "重试下载" else "重新解析", onRetry, icon = Icons.Rounded.Refresh, compact = true)
                if (downloadFailed) AsterPillButton("重新解析", onResolve, compact = true)
            }
        }
    }
}

@Composable
private fun DownloadSectionHeader(
    count: Int,
    total: Int,
    searching: Boolean,
    onSearch: () -> Unit,
    selectionMode: Boolean,
    selectedCount: Int,
    onToggleSelectionMode: () -> Unit,
    onToggleSelectAll: () -> Unit,
    onRequestBatchDelete: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("已保存", style = MaterialTheme.typography.titleLarge, color = Ink)
                if (count > 0) {
                    Text(
                        if (selectionMode) "已选 $selectedCount / $count" else if (searching) "$count / $total 个文件" else "$count 个文件",
                        color = MutedInk,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            if (!selectionMode && (total > 0 || searching)) {
                AsterIconButton(if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
                    if (searching) "关闭文件搜索" else "搜索下载记录", onSearch)
            }
            if (count > 0) {
                if (selectionMode) {
                    Row(Modifier.weight(2.6f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        AsterPillButton(
                            text = if (selectedCount == count) "取消全选" else "全选",
                            compact = true,
                            onClick = onToggleSelectAll
                        )
                        AsterPillButton(
                            text = if (selectedCount > 0) "删除 ($selectedCount)" else "删除",
                            destructive = true,
                            compact = true,
                            enabled = selectedCount > 0,
                            onClick = onRequestBatchDelete
                        )
                        AsterPillButton(
                            text = "完成",
                            compact = true,
                            onClick = onToggleSelectionMode
                        )
                    }
                } else {
                    AsterPillButton(
                        text = "批量管理",
                        icon = Icons.Rounded.Checklist,
                        compact = true,
                        onClick = onToggleSelectionMode
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyDownloadHistory() {
    EmptyPortfolio(Icons.Rounded.VideoLibrary, "保存的视频和 GIF 会显示在这里")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadHistoryItem(
    record: MediaDownloadRecord,
    selectionMode: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onCopyLink: (() -> Unit)?,
    onResolveSource: () -> Unit,
    onResaveToGallery: () -> Unit,
    onDelete: () -> Unit,
    onConvertToGif: (() -> Unit)?,
    onToggleSelect: () -> Unit,
    onEnterSelection: () -> Unit
) {
    val isGif = record.isGifFile()
    var showActions by remember(record.id) { mutableStateOf(false) }
    val itemInteraction = remember(record.id) { MutableInteractionSource() }
    val gifFile = remember(record.filePath, isGif) {
        if (isGif) File(record.filePath).takeIf { it.isFile && it.length() > 0L } else null
    }
    val motion = LocalAsterMotionEnabled.current
    val tint by animateColorAsState(if (selectionMode && selected) AccentSoft else Surface,
        AsterSpring.motion(motion) { AsterSpring.editorial() }, label = "download-tint")
    val line by animateColorAsState(if (selectionMode && selected) Accent.copy(alpha = .45f) else Hairline,
        AsterSpring.motion(motion) { AsterSpring.editorial() }, label = "download-border")
    Surface(
        color = tint, shape = AsterShape.content, border = BorderStroke(1.dp, line),
        modifier = modifier
            .fillMaxWidth()
            .clip(AsterShape.content)
            .appleSpringPressable(pressedScale = 0.98f, enableHaptics = false, interactionSource = itemInteraction)
            .combinedClickable(
                interactionSource = itemInteraction,
                indication = null,
                onClick = rememberAsterClick({ if (selectionMode) onToggleSelect() else onOpen() }),
                onLongClick = { if (!selectionMode) onEnterSelection() else onToggleSelect() }
            )
    ) {
        Row(Modifier.padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selectionMode) {
                AsterCheckCircle(selected = selected, size = 22.dp)
                Spacer(Modifier.width(9.dp))
            }
            Box(Modifier.size(76.dp, 48.dp).clip(RoundedCornerShape(11.dp)).background(SurfaceInset), contentAlignment = Alignment.Center) {
                if (isGif) {
                    if (gifFile != null) {
                        AnimatedGifView(
                            file = gifFile,
                            contentDescription = "GIF 缩略图",
                            scaleType = ImageView.ScaleType.CENTER_CROP,
                            maxDimensionPx = 240,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(Icons.Rounded.Gif, contentDescription = "GIF", tint = AccentInk, modifier = Modifier.size(28.dp))
                    }
                    Surface(
                        color = Night.copy(alpha = 0.72f),
                        contentColor = Color.White,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp)
                    ) {
                        Text(
                            "GIF",
                            Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    MediaThumbnail(
                        url = if (record.platform == MediaPlatform.Bilibili) BilibiliMediaPolicy.normalizeThumbnail(record.thumbnailUrl) else record.thumbnailUrl,
                        fallbackUrl = record.thumbnailFallbackUrl,
                        referer = record.sourceUrl,
                        userAgent = if (record.platform == MediaPlatform.Bilibili) BILIBILI_IMAGE_USER_AGENT else "",
                        cookieHeader = "",
                        videoSource = record.filePath,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(record.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    buildString {
                        append(if (isGif) "GIF" else record.platform.displayName)
                        if (!isGif && record.qualityLabel.isNotBlank()) append(" · ${record.qualityLabel}")
                        append(" · ${formatBytes(record.fileSize)} · ${formatDate(record.createdAt)}")
                    }, color = MutedInk, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            if (!selectionMode) {
                AsterIconButton(Icons.Rounded.MoreHoriz, if (isGif) "GIF 操作" else "视频操作", { showActions = true })
            }
        }
    }
    if (showActions) {
        AdActionSheet(
            title = if (isGif) "GIF 操作" else "视频操作", subtitle = record.title,
            actions = buildList {
                add(AdActionOption("open", if (isGif) "查看 GIF" else "播放视频", icon = if (isGif) Icons.Rounded.Gif else Icons.Rounded.PlayArrow))
                add(AdActionOption("share", "分享", icon = Icons.Rounded.Share))
                add(AdActionOption("resave", "重新保存到相册", icon = Icons.Rounded.Download))
                if (onCopyLink != null) add(AdActionOption("copy_link", "复制原链接", icon = Icons.Rounded.ContentCopy))
                if (onCopyLink != null) add(AdActionOption("resolve", "重新解析原链接", icon = Icons.Rounded.Refresh))
                if (onConvertToGif != null) add(AdActionOption("gif", "转为 GIF", icon = Icons.Rounded.Gif))
                add(AdActionOption("delete", "删除", icon = Icons.Rounded.DeleteOutline, destructive = true))
            },
            onAction = {
                showActions = false
                when (it.id) {
                    "open" -> onOpen()
                    "share" -> onShare()
                    "resave" -> onResaveToGallery()
                    "copy_link" -> onCopyLink?.invoke()
                    "resolve" -> onResolveSource()
                    "gif" -> onConvertToGif?.invoke()
                    "delete" -> onDelete()
                }
            },
            onDismiss = { showActions = false }
        )
    }
}

@Composable
private fun MediaThumbnail(
    url: String,
    modifier: Modifier = Modifier,
    fallbackUrl: String = "",
    referer: String,
    userAgent: String,
    cookieHeader: String,
    videoSource: String = ""
) {
    val context = LocalContext.current
    val candidates = remember(url, fallbackUrl) {
        buildList {
            fun addCandidate(value: String) {
                if (value.isBlank() || value in this) return
                add(value)
                val original = value.substringBeforeLast('@', missingDelimiterValue = "")
                if (original.startsWith("http") && original !in this) add(original)
            }
            addCandidate(url)
            addCandidate(fallbackUrl)
        }
    }
    var candidateIndex by remember(url, fallbackUrl) { mutableIntStateOf(0) }
    var failed by remember(url, fallbackUrl) { mutableStateOf(candidates.isEmpty()) }
    val activeUrl = candidates.getOrNull(candidateIndex).orEmpty()
    val request = remember(activeUrl, referer, userAgent, cookieHeader) {
        if (activeUrl.isBlank()) null else ImageRequest.Builder(context)
            .data(activeUrl)
            .crossfade(180)
            .apply {
                if (userAgent.isNotBlank()) addHeader("User-Agent", userAgent)
                if (referer.isNotBlank()) addHeader("Referer", referer)
                if (cookieHeader.isNotBlank()) addHeader("Cookie", cookieHeader)
            }
            .build()
    }
    val frameSource = videoSource.takeIf { failed && it.isNotBlank() }.orEmpty()
    val frameBitmap by produceState<Bitmap?>(videoFrameCache.get(frameSource), frameSource, referer, userAgent, cookieHeader) {
        if (frameSource.isBlank() || value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            videoFrameCache.get(frameSource) ?: runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    if (frameSource.startsWith("http://", true) || frameSource.startsWith("https://", true)) {
                        val headers = buildMap {
                            if (userAgent.isNotBlank()) put("User-Agent", userAgent)
                            if (referer.isNotBlank()) put("Referer", referer)
                            if (cookieHeader.isNotBlank()) put("Cookie", cookieHeader)
                        }
                        retriever.setDataSource(frameSource, headers)
                    } else {
                        retriever.setDataSource(frameSource)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 270)
                    } else {
                        retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }
                } finally {
                    retriever.release()
                }
            }.getOrNull()?.also { videoFrameCache.put(frameSource, it) }
        }
    }
    if (request != null && !failed) {
        AsyncImage(
            model = request,
            contentDescription = "视频封面",
            modifier = modifier,
            contentScale = ContentScale.Crop,
            onSuccess = { failed = false },
            onError = {
                if (candidateIndex < candidates.lastIndex) candidateIndex += 1
                else failed = true
            }
        )
    }
    val imageBitmap = remember(frameBitmap) { frameBitmap?.asImageBitmap() }
    if ((request == null || failed) && imageBitmap != null) {
        Image(
            bitmap = imageBitmap,
            contentDescription = "视频首帧",
            modifier = modifier,
            contentScale = ContentScale.Crop
        )
    } else if (request == null || failed) {
        Box(modifier.background(SurfaceInset), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.VideoFile, null, tint = MutedInk.copy(alpha = .55f), modifier = Modifier.size(25.dp))
        }
    }
}

@Composable
private fun PlatformBadge(platform: MediaPlatform) {
    Row(Modifier.clip(CircleShape).background(platformSoftColor(platform)).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        PlatformIcon(platform, Modifier.size(13.dp), platformColor(platform)); Spacer(Modifier.width(4.dp))
        Text(platform.displayName, color = platformColor(platform), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PlatformMiniLabel(platform: MediaPlatform, selected: Boolean) {
    val color = if (selected) platformColor(platform) else MutedInk
    Row(
        Modifier.clip(CircleShape).background(if (selected) platformSoftColor(platform) else Color.Transparent).padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlatformIcon(platform, Modifier.size(12.dp), color); Spacer(Modifier.width(3.dp))
        Text(platform.displayName, color = color, style = MaterialTheme.typography.labelSmall, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun PlatformDot(platform: MediaPlatform) {
    Box(Modifier.size(26.dp).clip(CircleShape).background(platformSoftColor(platform)), contentAlignment = Alignment.Center) {
        PlatformIcon(platform, Modifier.size(14.dp), platformColor(platform))
    }
}

@Composable
internal fun PlatformIcon(platform: MediaPlatform?, modifier: Modifier, tint: Color) {
    Icon(
        when (platform) {
            MediaPlatform.Douyin -> Icons.Rounded.MusicNote
            MediaPlatform.Twitter -> Icons.Rounded.AlternateEmail
            MediaPlatform.Bilibili -> Icons.Rounded.SmartDisplay
            MediaPlatform.Direct -> Icons.Rounded.Link
            null -> Icons.Rounded.VideoFile
        }, null, modifier, tint
    )
}

@Composable
internal fun platformColor(platform: MediaPlatform?): Color = when (platform) {
    MediaPlatform.Douyin -> if (LocalThemeDark.current) Color(0xFF87C6AF) else Color(0xFF2F6F62)
    MediaPlatform.Twitter -> if (LocalThemeDark.current) Color(0xFFA9C1D5) else Color(0xFF3D586E)
    MediaPlatform.Bilibili -> if (LocalThemeDark.current) Color(0xFFF0A1B4) else Color(0xFFAC3D5A)
    MediaPlatform.Direct -> AccentInk
    null -> MutedInk
}

@Composable
internal fun platformSoftColor(platform: MediaPlatform?): Color = when (platform) {
    MediaPlatform.Douyin -> if (LocalThemeDark.current) Color(0xFF20392F) else Color(0xFFE4F1EC)
    MediaPlatform.Twitter -> if (LocalThemeDark.current) Color(0xFF28343D) else Color(0xFFE8EEF3)
    MediaPlatform.Bilibili -> if (LocalThemeDark.current) Color(0xFF402830) else Color(0xFFF9E8ED)
    MediaPlatform.Direct -> AccentSoft
    null -> SurfaceInset
}

private const val BILIBILI_IMAGE_USER_AGENT = "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36"
private const val VIDEO_FRAME_CACHE_MAX_BYTES = 8 * 1024 * 1024
private val videoFrameCache = object : LruCache<String, Bitmap>(VIDEO_FRAME_CACHE_MAX_BYTES) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
}
private val mediaDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.CHINA)

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble(); var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) { value /= 1024.0; unit += 1 }
    return if (unit == 0) "${value.toLong()} ${units[unit]}" else String.format(Locale.US, "%.1f %s", value, units[unit])
}

private fun formatSpeed(bytesPerSecond: Long): String = "${formatBytes(bytesPerSecond)}/s"
private fun formatDate(timestamp: Long): String =
    Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).format(mediaDateFormatter)

private fun MediaDownloadRecord.isGifFile(): Boolean =
    mimeType.equals("image/gif", ignoreCase = true) || fileExtension.equals("gif", ignoreCase = true)


