package com.adong.adchat.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.adong.adchat.data.ChatIllustration
import com.adong.adchat.data.IllustrationStatus
import com.adong.adchat.data.illustrationErrorMessage
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val IllustrationPreviewDarkColors = AsterPaletteDark.toColorScheme(dark = true)

/** 强制深色预览时跟随当前主题家族，而不是固定纸墨深色。 */
private fun illustrationPreviewDarkColors(family: ThemeFamily) =
    if (family == ThemeFamily.Paper) IllustrationPreviewDarkColors
    else asterPaletteFor(family, dark = true).toColorScheme(dark = true, family = family)

@Composable
fun ChatIllustrationCard(
    image: ChatIllustration,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    onLayoutChanged: () -> Unit = {}
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    var preview by remember(image.id) { mutableStateOf(false) }
    var loadFailed by remember(image.source) { mutableStateOf(false) }
    LaunchedEffect(image.status) { onLayoutChanged() }
    Surface(
        color = Surface,
        shape = AsterShape.card,
        border = BorderStroke(0.8.dp, Hairline),
        modifier = modifier.fillMaxWidth().padding(top = 14.dp).testTag("chat-illustration-${image.status.name}")
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 14.dp, end = 6.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Image, null, Modifier.size(16.dp), tint = AccentInk)
                Spacer(Modifier.width(7.dp))
                Text("剧情插图", style = MaterialTheme.typography.labelMedium, color = MutedInk, modifier = Modifier.weight(1f))
                if (image.status == IllustrationStatus.Complete) {
                    AsterIconButton(Icons.Rounded.Download, "保存插图", onSave, tint = MutedInk)
                } else if (image.isRunning) {
                    AsterIconButton(Icons.Rounded.Close, "停止等待插图", onCancel, tint = MutedInk)
                }
            }
            AnimatedContent(
                targetState = image.status == IllustrationStatus.Complete,
                transitionSpec = {
                    if (motionEnabled) fadeIn(AsterSpring.editorial()) togetherWith fadeOut(AsterSpring.fadeOutSpec())
                    else fadeIn(snap()) togetherWith fadeOut(snap())
                },
                label = "illustration-state"
            ) { complete ->
                if (complete) {
                    Column {
                        AsyncImage(
                            model = image.source,
                            contentDescription = image.focus.ifBlank { image.title.ifBlank { "剧情插图" } },
                            contentScale = ContentScale.Fit,
                            onError = { loadFailed = true },
                            onSuccess = { loadFailed = false },
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(SurfaceInset)
                                .clickable(onClickLabel = "放大插图", onClick = rememberAsterClick({ preview = true }))
                        )
                        if (loadFailed) Text(
                            "无法读取本地图片",
                            color = MutedInk,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(14.dp)
                        )
                        Text(
                            image.title.ifBlank { "剧情瞬间" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = Ink,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (image.isRunning) {
                                AsterLoadingIndicator(size = 18.dp)
                                Spacer(Modifier.width(10.dp))
                            }
                            Text(
                                when (image.status) {
                                    IllustrationStatus.Planning -> "正在提炼画面…"
                                    IllustrationStatus.Queued -> "等待绘图…"
                                    IllustrationStatus.Generating -> "正在生成插图…"
                                    IllustrationStatus.Saving -> "正在保存插图…"
                                    IllustrationStatus.Cancelled -> "已停止等待插图"
                                    else -> "插图未完成"
                                },
                                color = Ink,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            if (!image.isRunning) {
                                AsterPillButton(
                                    text = "重试",
                                    icon = Icons.Rounded.Refresh,
                                    compact = true,
                                    onClick = onRetry
                                )
                            }
                        }
                        if (image.error.isNotBlank()) {
                            Text(
                                illustrationErrorMessage(image.error),
                                style = MaterialTheme.typography.bodySmall,
                                color = MutedInk,
                                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                            )
                        } else {
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
        }
    }
    if (preview) {
        val scope = rememberCoroutineScope()
        var visible by remember { mutableStateOf(!motionEnabled) }
        var exiting by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { visible = true }
        fun dismissPreview() {
            if (exiting) return
            if (!motionEnabled) { preview = false; return }
            exiting = true
            visible = false
            scope.launch { delay(145); preview = false }
        }
        val dialogAlphaState = animateFloatAsState(
            targetValue = if (visible) 1f else 0f,
            animationSpec = if (!motionEnabled) snap() else if (visible) AsterSpring.editorial() else tween(140, easing = AsterEase),
            label = "illus-preview-alpha"
        )
        val dialogScaleState = animateFloatAsState(
            targetValue = if (visible) 1f else 0.92f,
            animationSpec = if (!motionEnabled) snap() else if (visible) AsterSpring.spatial() else tween(140, easing = AsterEase),
            label = "illus-preview-scale"
        )
        Dialog(onDismissRequest = ::dismissPreview, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }
            var viewport by remember { mutableStateOf(IntSize.Zero) }
            fun clampOffset(raw: Offset, s: Float): Offset {
                if (s <= 1f || viewport.width == 0 || viewport.height == 0) return Offset.Zero
                val maxX = viewport.width * (s - 1f) * 0.5f
                val maxY = viewport.height * (s - 1f) * 0.5f
                return Offset(raw.x.coerceIn(-maxX, maxX), raw.y.coerceIn(-maxY, maxY))
            }
            val transform = rememberTransformableState { zoom, pan, _ ->
                val next = (scale * zoom).coerceIn(1f, 5f)
                scale = next
                offset = clampOffset(offset + pan, next)
            }
            val backdropBase = Night
            val previewFamily = LocalThemeFamily.current
            val previewPalette = asterPaletteFor(previewFamily, dark = true)
            CompositionLocalProvider(LocalAsterPalette provides previewPalette, LocalThemeDark provides true) {
                MaterialTheme(colorScheme = illustrationPreviewDarkColors(previewFamily)) {
                    Surface(
                        color = Color.Transparent,
                        modifier = Modifier
                            .fillMaxSize()
                            .drawBehind {
                                val a = if (motionEnabled) dialogAlphaState.value.coerceIn(0f, 1f) else 1f
                                drawRect(backdropBase.copy(alpha = 0.96f * a))
                            }
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .safeDrawingPadding()
                                .onSizeChanged { viewport = it }
                        ) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .pointerInput(Unit) {
                                        detectTapGestures(
                                            onDoubleTap = {
                                                scale = if (scale > 1.2f) 1f else 2.5f
                                                offset = Offset.Zero
                                            },
                                            onTap = { if (scale <= 1.05f) dismissPreview() }
                                        )
                                    }
                                    .transformable(transform),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = image.source,
                                    contentDescription = image.title,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().graphicsLayer {
                                        val s = scale * (if (motionEnabled) dialogScaleState.value else 1f)
                                        scaleX = s
                                        scaleY = s
                                        alpha = if (motionEnabled) dialogAlphaState.value.coerceIn(0f, 1f) else 1f
                                        translationX = offset.x
                                        translationY = offset.y
                                    }
                                )
                            }
                            AsterIconButton(
                                icon = Icons.Rounded.Close,
                                contentDescription = "关闭预览",
                                tint = AsterIvoryThumb,
                                onClick = ::dismissPreview,
                                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                            )
                            AsterPillButton(
                                text = "保存到相册",
                                icon = Icons.Rounded.Download,
                                primary = true,
                                onClick = onSave,
                                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
