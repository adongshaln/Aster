package com.adong.adchat.ui.screens

import android.Manifest
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun MediaDownloadScreen(vm: MediaDownloadViewModel, onOpenDrawer: () -> Unit) {
    val state by vm.state
    val snackbarHostState = remember { SnackbarHostState() }
    var deleteCandidate by remember { mutableStateOf<MediaDownloadRecord?>(null) }
    var biliAuthDialogVisible by remember { mutableStateOf(false) }
    val gifVm: VideoToGifViewModel = viewModel()
    var gifSource by remember { mutableStateOf<MediaDownloadRecord?>(null) }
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
            vm.showNotice("GIF 已生成，未获得相册权限")
            return@rememberLauncherForActivityResult
        }
        gifScope.launch {
            when (val result = gifVm.saveToGallery(record)) {
                is MediaGallerySaveResult.Saved -> {
                    vm.updateDownloadRecord(record.copy(galleryUri = result.uri))
                    vm.showNotice("GIF 已保存到相册")
                }
                MediaGallerySaveResult.PermissionRequired -> vm.showNotice("GIF 已生成，未获得相册权限")
                is MediaGallerySaveResult.Failed -> vm.showNotice(result.reason)
            }
        }
    }

    LaunchedEffect(Unit) {
        vm.refreshHistory()
    }
    LaunchedEffect(state.notice) {
        state.notice?.let { snackbarHostState.showSnackbar(it); vm.consumeNotice() }
    }
    LaunchedEffect(state.galleryPermissionRecordId) {
        if (state.galleryPermissionRecordId != null) {
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                galleryPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                vm.onGalleryPermissionResult(true)
            }
        }
    }
    BackHandler(enabled = state.phase == MediaWorkspacePhase.Verification) { vm.cancelResolve() }

    val motionEnabled = LocalAsterMotionEnabled.current

    Box(Modifier.fillMaxSize().background(Canvas)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            AsterPageHeader("下载", onOpenDrawer, Modifier.padding(horizontal = 8.dp))
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().imePadding(),
                contentPadding = PaddingValues(20.dp, 16.dp, 20.dp, 32.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                item(key = "header") { MediaHeader() }
                item(key = "input-card") {
                    LinkInputCard(
                        value = state.input,
                        detectedPlatform = state.detectedPlatform,
                        biliSession = state.biliSession,
                        busy = state.phase in setOf(MediaWorkspacePhase.Resolving, MediaWorkspacePhase.Verification, MediaWorkspacePhase.Downloading),
                        onValueChange = vm::updateInput,
                        onOpenBiliAuth = { biliAuthDialogVisible = true },
                        onResolve = vm::resolve
                    )
                }
                item(key = "workspace") {
                    AnimatedContent(
                        targetState = state.phase,
                        // Progress/verification updates belong to the existing card. Retain its
                        // WebView/card state instead of crossfading two copies of the workspace.
                        contentKey = { phase -> when (phase) {
                            MediaWorkspacePhase.Verification -> MediaWorkspacePhase.Resolving
                            MediaWorkspacePhase.Downloading -> MediaWorkspacePhase.Ready
                            else -> phase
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
                    ) { phase ->
                        when (phase) {
                            MediaWorkspacePhase.Idle -> CompactCapabilities()
                            MediaWorkspacePhase.Resolving, MediaWorkspacePhase.Verification -> {
                                state.resolveRequest?.let { request ->
                                    DouyinResolverCard(
                                        request, phase == MediaWorkspacePhase.Verification, state.resolverMessage,
                                        { vm.onResolverProgress(it, request.token) },
                                        { vm.onVerificationRequired(it, request.token) },
                                        { vm.onResolved(it, request.token) },
                                        { vm.onResolveFailed(it, request.token) }, vm::cancelResolve
                                    )
                                } ?: RemoteResolverCard(state.detectedPlatform, state.resolverMessage, vm::cancelResolve)
                            }
                            MediaWorkspacePhase.Ready, MediaWorkspacePhase.Downloading -> state.resolvedMedia?.let { media ->
                                val record = state.downloads.firstOrNull {
                                    it.videoId == media.videoId && it.platform == media.platform &&
                                        (it.qualityLabel == media.qualityLabel || media.availableVariants.size <= 1)
                                }
                                ResolvedMediaCard(
                                    media,
                                    phase == MediaWorkspacePhase.Downloading,
                                    state.savingToGallery,
                                    state.downloadProgress,
                                    record,
                                    state.biliSession,
                                    vm::selectVariant,
                                    { biliAuthDialogVisible = true },
                                    vm::startDownload,
                                    vm::openDownload,
                                    vm::cancelDownload
                                )
                            }
                            MediaWorkspacePhase.Error -> ErrorCard(state.errorMessage, state.input.isNotBlank(), vm::resolve)
                        }
                    }
                }
                item(key = "history-header") { DownloadSectionHeader(state.downloads.size) }
                if (state.downloads.isEmpty()) item(key = "history-empty") { EmptyDownloadHistory() }
                else items(state.downloads, key = MediaDownloadRecord::id) { record ->
                    DownloadHistoryItem(
                        record = record,
                        modifier = Modifier.animateItem(),
                        onOpen = { vm.openDownload(record) },
                        onShare = { vm.shareDownload(record) },
                        onDelete = { deleteCandidate = record },
                        onConvertToGif = if (record.isGifFile()) null else {
                            {
                                gifSource = record
                                gifVm.start(record)
                            }
                        }
                    )
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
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

    if (biliAuthDialogVisible) {
        BilibiliAuthDialog(
            currentSession = state.biliSession,
            onAuthorized = vm::onBilibiliAuthorized,
            onLogout = vm::logoutBilibili,
            onDismiss = { biliAuthDialogVisible = false }
        )
    }

    if (gifSource != null) {
        VideoToGifSheet(
            vm = gifVm,
            onCreated = vm::addDownloadRecord,
            onRecordUpdated = vm::updateDownloadRecord,
            onShare = { record -> gifVm.dismiss(); vm.shareDownload(record) },
            onRequestLegacyGalleryPermission = { record ->
                pendingGifGalleryRecord = record
                gifGalleryPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            },
            onNotice = vm::showNotice,
            onDismiss = {
                gifSource = null
                pendingGifGalleryRecord = null
            }
        )
    }
}

@Composable
private fun MediaHeader() {
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Text("收集喜欢的片刻", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(6.dp))
        Text("粘贴分享链接，保存到你的收藏。", color = MutedInk, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun LinkInputCard(
    value: String,
    detectedPlatform: MediaPlatform?,
    biliSession: BilibiliTvSession?,
    busy: Boolean,
    onValueChange: (String) -> Unit,
    onOpenBiliAuth: () -> Unit,
    onResolve: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    Surface(
        color = Surface,
        shape = AsterShape.editor,
        border = BorderStroke(1.dp, Hairline.copy(alpha = 0.7f))
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Link, null, Modifier.size(21.dp), tint = AccentInk)
                Text("分享链接", Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.labelLarge)
                AsterPillButton(
                    text = "粘贴",
                    icon = Icons.Rounded.ContentPaste,
                    compact = true,
                    enabled = !busy,
                    onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        val clip = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                        clip?.takeIf(String::isNotBlank)?.let(onValueChange)
                    }
                )
            }
            Spacer(Modifier.height(10.dp))
            AsterTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = false,
                minLines = 3,
                maxLines = 4,
                placeholder = "粘贴链接或完整的分享文字…",
                enabled = !busy,
                showClearButton = true,
                clearContentDescription = "清空链接",
                containerColor = Canvas,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    if (value.isNotBlank() && !busy) { focusManager.clearFocus(); onResolve() }
                })
            )
            Spacer(Modifier.height(12.dp))
            // Keep static supported-platform hints separate from the interactive Bilibili auth bar
            // so narrow viewports never clip action text off the trailing edge.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MediaPlatform.entries.forEach { PlatformMiniLabel(it, it == detectedPlatform) }
            }
            Spacer(Modifier.height(10.dp))
            BilibiliHdAuthChip(session = biliSession, onClick = onOpenBiliAuth)
            Spacer(Modifier.height(18.dp))
            AsterPrimaryButton(
                text = if (busy) "正在处理" else "解析链接",
                icon = if (busy) null else Icons.Rounded.ArrowDownward,
                enabled = value.isNotBlank() && !busy,
                onClick = { focusManager.clearFocus(); onResolve() },
                modifier = Modifier.fillMaxWidth()
            )
        }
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
                    "B站 1080P / 4K 无水印授权"
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (active) "管理" else "去解锁",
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
private fun CompactCapabilities() {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Icon(Icons.Rounded.CheckCircleOutline, null, tint = Sage, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(7.dp))
        Text("在线播放 · 选择画质 · 断点续传", color = MutedInk, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun RemoteResolverCard(platform: MediaPlatform?, message: String, onCancel: () -> Unit) {
    Surface(color = Surface, shape = AsterShape.card, border = BorderStroke(1.dp, Hairline)) {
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
        modifier = Modifier.fillMaxWidth()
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
    media: ResolvedMedia,
    downloading: Boolean,
    savingToGallery: Boolean,
    progress: MediaDownloadProgress,
    downloadedRecord: MediaDownloadRecord?,
    biliSession: BilibiliTvSession?,
    onVariantSelected: (String) -> Unit,
    onOpenBiliAuth: () -> Unit,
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

    Surface(color = Surface, shape = AsterShape.card, border = BorderStroke(1.dp, Hairline), shadowElevation = 1.dp) {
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
                    MediaPreviewPlayer(media, Modifier.fillMaxWidth().aspectRatio(16f / 9f)) { previewVisible = false }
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

            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                if (downloading) DownloadProgressBlock(progress, savingToGallery, onCancel)
                else Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    AsterPillButton(
                        text = "预览",
                        icon = Icons.Rounded.PlayArrow,
                        onClick = { previewVisible = true },
                        modifier = Modifier.weight(.4f).height(48.dp)
                    )
                    AsterPillButton(
                        text = if (alreadyDownloaded) "打开" else "下载",
                        icon = if (alreadyDownloaded) Icons.AutoMirrored.Rounded.OpenInNew else Icons.Rounded.Download,
                        primary = true,
                        onClick = { if (alreadyDownloaded) downloadedRecord?.let(onOpenDownloaded) else onDownload() },
                        modifier = Modifier.weight(.6f).height(48.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadProgressBlock(progress: MediaDownloadProgress, savingToGallery: Boolean, onCancel: () -> Unit) {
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
                        if (progress.connectionCount > 1) append(" · ${progress.connectionCount} 路")
                    }, color = MutedInk, style = MaterialTheme.typography.labelMedium
                )
            }
            AsterIconButton(Icons.Rounded.Close, "取消", onCancel, tint = Danger)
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
private fun ErrorCard(message: String, canRetry: Boolean, onRetry: () -> Unit) {
    Surface(color = DangerSoft, shape = AsterShape.card, border = BorderStroke(1.dp, Danger.copy(alpha = .2f))) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.ErrorOutline, null, tint = Danger, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(10.dp))
            Text(message, color = Ink, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (canRetry) AsterIconButton(Icons.Rounded.Refresh, "重试", onRetry, tint = Danger)
        }
    }
}

@Composable
private fun DownloadSectionHeader(count: Int) {
    AsterSectionHeading("已保存", if (count == 0) null else "$count 个文件", Modifier.padding(top = 8.dp))
}

@Composable
private fun EmptyDownloadHistory() {
    AsterEmptyState(Icons.Rounded.VideoLibrary, "喜欢的片刻，慢慢收集", "保存的视频和 GIF 会出现在这里，随时查看或分享")
}

@Composable
private fun DownloadHistoryItem(
    record: MediaDownloadRecord,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onConvertToGif: (() -> Unit)?
) {
    val isGif = record.isGifFile()
    var showActions by remember(record.id) { mutableStateOf(false) }
    val itemInteraction = remember(record.id) { MutableInteractionSource() }
    Surface(
        onClick = rememberAsterClick(onOpen),
        interactionSource = itemInteraction,
        color = Surface,
        shape = AsterShape.content,
        border = BorderStroke(1.dp, Hairline),
        modifier = modifier
            .fillMaxWidth()
            .appleSpringPressable(pressedScale = 0.98f, enableHaptics = false, interactionSource = itemInteraction)
    ) {
        Row(Modifier.padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(76.dp, 48.dp).clip(RoundedCornerShape(11.dp)).background(SurfaceInset), contentAlignment = Alignment.Center) {
                if (isGif) {
                    Icon(Icons.Rounded.Gif, contentDescription = "GIF", tint = AccentInk, modifier = Modifier.size(28.dp))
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
            AsterIconButton(Icons.Rounded.MoreHoriz, if (isGif) "GIF 操作" else "视频操作", { showActions = true })
        }
    }
    if (showActions) {
        AdActionSheet(
            title = if (isGif) "GIF 操作" else "视频操作", subtitle = record.title,
            actions = buildList {
                add(AdActionOption("open", if (isGif) "查看 GIF" else "播放视频", icon = if (isGif) Icons.Rounded.Gif else Icons.Rounded.PlayArrow))
                add(AdActionOption("share", "分享", icon = Icons.Rounded.Share))
                if (onConvertToGif != null) add(AdActionOption("gif", "转为 GIF", icon = Icons.Rounded.Gif))
                add(AdActionOption("delete", "删除", icon = Icons.Rounded.DeleteOutline, destructive = true))
            },
            onAction = {
                showActions = false
                when (it.id) {
                    "open" -> onOpen()
                    "share" -> onShare()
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
    fallbackUrl: String = "",
    referer: String,
    userAgent: String,
    cookieHeader: String,
    videoSource: String = "",
    modifier: Modifier = Modifier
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
    if ((request == null || failed) && frameBitmap != null) {
        Image(
            bitmap = frameBitmap!!.asImageBitmap(),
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
private fun PlatformIcon(platform: MediaPlatform?, modifier: Modifier, tint: Color) {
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
private fun platformColor(platform: MediaPlatform?): Color = when (platform) {
    MediaPlatform.Douyin -> if (LocalThemeDark.current) Color(0xFF87C6AF) else Color(0xFF2F6F62)
    MediaPlatform.Twitter -> if (LocalThemeDark.current) Color(0xFFA9C1D5) else Color(0xFF3D586E)
    MediaPlatform.Bilibili -> if (LocalThemeDark.current) Color(0xFFF0A1B4) else Color(0xFFAC3D5A)
    MediaPlatform.Direct -> AccentInk
    null -> MutedInk
}

@Composable
private fun platformSoftColor(platform: MediaPlatform?): Color = when (platform) {
    MediaPlatform.Douyin -> if (LocalThemeDark.current) Color(0xFF20392F) else Color(0xFFE4F1EC)
    MediaPlatform.Twitter -> if (LocalThemeDark.current) Color(0xFF28343D) else Color(0xFFE8EEF3)
    MediaPlatform.Bilibili -> if (LocalThemeDark.current) Color(0xFF402830) else Color(0xFFF9E8ED)
    MediaPlatform.Direct -> AccentSoft
    null -> SurfaceInset
}

private const val BILIBILI_IMAGE_USER_AGENT = "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36"
private val videoFrameCache = LruCache<String, Bitmap>(24)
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


