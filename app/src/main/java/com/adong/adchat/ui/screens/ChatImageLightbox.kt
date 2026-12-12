package com.adong.adchat.ui.screens

import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.adong.adchat.data.chatImageHeaders
import com.adong.adchat.data.downloadChatImage
import com.adong.adchat.data.fetchPixivPreviewUrl
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.fittedImageDp
import com.adong.adchat.ui.theme.*
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PixivArtworkPreview(id: String, pageUrl: String) {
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

internal val LocalImageFrames = staticCompositionLocalOf<MutableMap<String, Pair<Int, Int>>> { mutableMapOf() }

private class ChatImageBoundsRef(var rect: Rect? = null)

@Composable
internal fun ChatRemoteImage(url: String, alt: String, lockSlot: Boolean = false) {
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
            LocalAsterPalette provides asterPaletteFor(LocalThemeFamily.current, dark = true),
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
                    }.transformable(state = transform, canPan = { scaleAnim.value > 1.02f })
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
