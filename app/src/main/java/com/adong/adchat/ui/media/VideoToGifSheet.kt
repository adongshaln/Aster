package com.adong.adchat.ui.media

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.widget.ImageView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Gif
import androidx.compose.material.icons.rounded.GifBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.adong.adchat.media.MediaDownloadRecord
import com.adong.adchat.media.MediaGallerySaveResult
import com.adong.adchat.media.gif.GifPreset
import com.adong.adchat.ui.components.AdConfirmDialog
import com.adong.adchat.ui.components.AdModalDialog
import com.adong.adchat.ui.components.AsterCheckCircle
import com.adong.adchat.ui.components.AsterLoadingIndicator
import com.adong.adchat.ui.components.AsterPillButton
import com.adong.adchat.ui.components.AsterProgressBar
import com.adong.adchat.ui.components.rememberAdDialogDismissAction
import com.adong.adchat.ui.theme.*
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun VideoToGifSheet(
    vm: VideoToGifViewModel,
    onCreated: (MediaDownloadRecord) -> Unit,
    onRecordUpdated: (MediaDownloadRecord) -> Unit,
    onShare: (MediaDownloadRecord) -> Unit,
    onRequestLegacyGalleryPermission: (MediaDownloadRecord) -> Unit,
    onDismiss: () -> Unit,
    onNotice: (String) -> Unit = {}
) {
    val state by vm.state.collectAsState()
    val scope = rememberCoroutineScope()
    val motionEnabled = LocalAsterMotionEnabled.current
    var confirmCancelConverting by remember { mutableStateOf(false) }
    val closeNow = {
        vm.dismiss()
        onDismiss()
    }

    LaunchedEffect(state.phase, state.result?.id) {
        if (state.phase == VideoToGifState.Phase.Done) {
            state.result?.let(onCreated)
        }
    }

    AdModalDialog(
        title = "转为 GIF",
        subtitle = state.source?.title,
        icon = Icons.Rounded.GifBox,
        onDismiss = closeNow,
        interceptDismiss = {
            if (state.phase == VideoToGifState.Phase.Converting && state.progress > 0.15f) {
                confirmCancelConverting = true
                true
            } else {
                false
            }
        },
        content = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedContent(
                    targetState = state.phase,
                    transitionSpec = {
                        if (motionEnabled) {
                            fadeIn(AsterSpring.editorial()) togetherWith fadeOut(AsterSpring.fadeOutSpec())
                        } else {
                            fadeIn(snap()) togetherWith fadeOut(snap())
                        }
                    },
                    label = "gif-phase"
                ) { phase ->
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        when (phase) {
                            VideoToGifState.Phase.Idle -> {
                                val colorSpec = AsterSpring.motion<Color>(motionEnabled) { AsterSpring.editorial() }
                                GifPreset.entries.forEach { preset ->
                                    val selected = state.preset == preset
                                    val interactionSource = remember(preset) { MutableInteractionSource() }
                                    val fill by animateColorAsState(
                                        if (selected) AccentSoft else Surface,
                                        colorSpec,
                                        label = "gif-preset-fill"
                                    )
                                    val border by animateColorAsState(
                                        if (selected) Accent.copy(alpha = 0.5f) else Hairline,
                                        colorSpec,
                                        label = "gif-preset-border"
                                    )
                                    Surface(
                                        onClick = rememberAsterClick({ vm.update(preset = preset) }),
                                        interactionSource = interactionSource,
                                        color = fill,
                                        shape = AsterShape.content,
                                        border = BorderStroke(1.dp, border),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .appleSpringPressable(pressedScale = 0.975f, enableHaptics = false, interactionSource = interactionSource)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    preset.label,
                                                    color = if (selected) OnAccentSoft else Ink,
                                                    fontWeight = FontWeight.SemiBold,
                                                    style = MaterialTheme.typography.titleSmall
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    "最长边 ${preset.widthPx}px · ${preset.fps} fps · 最长 ${preset.maxDurationMs / 1000}s",
                                                    color = MutedInk,
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            }
                                            AsterCheckCircle(selected = selected, size = 22.dp)
                                        }
                                    }
                                }
                                Text(
                                    "超过时长上限时只转换视频开头；原视频不会修改。",
                                    color = MutedInk,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            VideoToGifState.Phase.Converting -> {
                                Surface(
                                    color = Surface,
                                    shape = AsterShape.card,
                                    border = BorderStroke(1.dp, Hairline),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        AsterLoadingIndicator(size = 30.dp)
                                        Spacer(Modifier.height(12.dp))
                                        Text(
                                            "正在逐帧转换 ${(state.progress * 100).toInt()}%",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = Ink
                                        )
                                        Spacer(Modifier.height(10.dp))
                                        AsterProgressBar(
                                            progress = state.progress.coerceIn(0f, 1f),
                                            height = 6.dp
                                        )
                                    }
                                }
                            }

                            VideoToGifState.Phase.Done -> {
                                val info = state.convertInfo
                                val gifFile = remember(state.result?.filePath) {
                                    state.result?.filePath?.takeIf(String::isNotBlank)?.let(::File)?.takeIf(File::exists)
                                }
                                Surface(
                                    color = Surface,
                                    shape = AsterShape.content,
                                    border = BorderStroke(1.dp, Hairline),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (gifFile != null) {
                                            AnimatedGifView(
                                                file = gifFile,
                                                contentDescription = "GIF 预览",
                                                scaleType = ImageView.ScaleType.FIT_CENTER,
                                                maxDimensionPx = 720,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 120.dp, max = 200.dp)
                                                    .clip(AsterShape.control)
                                                    .background(SurfaceInset)
                                            )
                                        }
                                        if (info != null) {
                                            Text(
                                                "${info.width} × ${info.height} · ${info.frameCount} 帧 · ${formatGifDuration(info.durationMs)} · ${formatGifBytes(state.result?.fileSize ?: 0L)}",
                                                color = Ink,
                                                textAlign = TextAlign.Center,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                        Text("GIF 已加入下载历史。", color = MutedInk, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                AnimatedVisibility(
                                    visible = !state.saveMessage.isNullOrBlank(),
                                    enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) else EnterTransition.None,
                                    exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) else ExitTransition.None
                                ) {
                                    val isErr = state.saveMessageIsError
                                    Surface(
                                        color = if (isErr) DangerSoft else SageSoft,
                                        shape = AsterShape.control,
                                        border = BorderStroke(1.dp, if (isErr) Danger.copy(alpha = 0.28f) else Sage.copy(alpha = 0.28f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = if (isErr) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = if (isErr) Danger else Sage,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                state.saveMessage.orEmpty(),
                                                color = if (isErr) OnDangerSoft else Sage,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            }

                            VideoToGifState.Phase.Failed -> {
                                Surface(
                                    color = DangerSoft,
                                    shape = AsterShape.control,
                                    border = BorderStroke(1.dp, Danger.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        state.error ?: "转换失败",
                                        modifier = Modifier.padding(16.dp),
                                        color = OnDangerSoft,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    }
                }

                state.error?.takeIf { state.phase != VideoToGifState.Phase.Failed && state.saveMessage == null }?.let {
                    Text(it, color = Danger, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        actions = {
            val animatedClose = rememberAdDialogDismissAction(closeNow)
            when (state.phase) {
                VideoToGifState.Phase.Idle -> {
                    AsterPillButton(
                        text = "取消",
                        onClick = animatedClose,
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                    AsterPillButton(
                        text = "开始转换",
                        primary = true,
                        onClick = { vm.convert() },
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                }

                VideoToGifState.Phase.Converting -> {
                    AsterPillButton(
                        text = "取消转换",
                        onClick = {
                            if (state.progress > 0.15f) confirmCancelConverting = true else vm.cancel()
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    )
                }

                VideoToGifState.Phase.Done -> {
                    AsterPillButton(
                        text = when {
                            state.savingToGallery -> "保存中…"
                            state.result?.galleryUri.isNullOrBlank() -> "保存到相册"
                            else -> "已保存 ✓"
                        },
                        enabled = !state.savingToGallery && state.result?.galleryUri.isNullOrBlank(),
                        onClick = {
                            val record = state.result ?: return@AsterPillButton
                            scope.launch {
                                when (val result = vm.saveToGallery()) {
                                    is MediaGallerySaveResult.Saved -> {
                                        onRecordUpdated(record.copy(galleryUri = result.uri))
                                    }
                                    MediaGallerySaveResult.PermissionRequired -> onRequestLegacyGalleryPermission(record)
                                    is MediaGallerySaveResult.Failed -> Unit
                                }
                            }
                        },
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                    AsterPillButton(
                        text = "分享",
                        primary = true,
                        onClick = {
                            val record = state.result ?: return@AsterPillButton
                            closeNow()
                            onShare(record)
                        },
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                }

                VideoToGifState.Phase.Failed -> {
                    AsterPillButton(
                        text = "关闭",
                        onClick = animatedClose,
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                    AsterPillButton(
                        text = "重试",
                        primary = true,
                        onClick = { vm.convert() },
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                }
            }
        }
    )

    if (confirmCancelConverting) {
        AdConfirmDialog(
            title = "中止 GIF 转换？",
            message = "当前已转换 ${(state.progress * 100).toInt()}%，取消后会丢失本次进度。",
            confirmLabel = "中止转换",
            dismissLabel = "继续等待",
            icon = Icons.Rounded.Close,
            destructive = true,
            onConfirm = {
                confirmCancelConverting = false
                vm.cancel()
            },
            onDismiss = { confirmCancelConverting = false }
        )
    }
}

/**
 * Renders animated GIFs using Android API 28+ native ImageDecoder + AnimatedImageDrawable,
 * falling back to Coil's first-frame decode on API 26-27 without adding extra dependencies.
 */
@Composable
internal fun AnimatedGifView(
    file: File,
    contentDescription: String,
    modifier: Modifier = Modifier,
    scaleType: ImageView.ScaleType = ImageView.ScaleType.FIT_CENTER,
    maxDimensionPx: Int = 720,
    animate: Boolean = true
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val lifecycleOwner = LocalLifecycleOwner.current
        var lifecycleStarted by remember(lifecycleOwner) {
            mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        }
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> lifecycleStarted = true
                    Lifecycle.Event.ON_STOP -> lifecycleStarted = false
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
        val drawable by produceState<Drawable?>(
            initialValue = null,
            key1 = file.absolutePath,
            key2 = file.lastModified(),
            key3 = maxDimensionPx
        ) {
            value = withContext(Dispatchers.IO) {
                if (!file.isFile || file.length() <= 0L) return@withContext null
                runCatching {
                    val source = ImageDecoder.createSource(file)
                    ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
                        val maxSide = maxOf(info.size.width, info.size.height)
                        if (maxDimensionPx > 0 && maxSide > maxDimensionPx) {
                            val sample = (maxSide.toFloat() / maxDimensionPx.toFloat()).toInt().coerceAtLeast(1)
                            decoder.setTargetSampleSize(sample)
                        }
                    }
                }.getOrNull()
            }
        }
        DisposableEffect(drawable, animate, lifecycleStarted) {
            val animated = drawable as? AnimatedImageDrawable
            if (animate && lifecycleStarted) animated?.start() else animated?.stop()
            onDispose { animated?.stop() }
        }
        if (drawable != null) {
            AndroidView(
                factory = { ctx ->
                    ImageView(ctx).apply {
                        this.scaleType = scaleType
                        this.contentDescription = contentDescription
                        adjustViewBounds = true
                        setImageDrawable(drawable)
                    }
                },
                update = { view ->
                    view.scaleType = scaleType
                    view.contentDescription = contentDescription
                    if (view.drawable !== drawable) view.setImageDrawable(drawable)
                    val animated = drawable as? AnimatedImageDrawable
                    if (animate && lifecycleStarted) {
                        if (animated?.isRunning == false) animated.start()
                    } else {
                        animated?.stop()
                    }
                },
                onRelease = { view ->
                    (view.drawable as? AnimatedImageDrawable)?.stop()
                    view.setImageDrawable(null)
                },
                modifier = modifier
            )
        } else {
            Box(modifier.background(SurfaceInset), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Gif, contentDescription = contentDescription, tint = AccentInk, modifier = Modifier.size(28.dp))
            }
        }
    } else {
        AsyncImage(
            model = file,
            contentDescription = contentDescription,
            contentScale = if (scaleType == ImageView.ScaleType.CENTER_CROP) ContentScale.Crop else ContentScale.Fit,
            modifier = modifier
        )
    }
}

private fun formatGifDuration(durationMs: Long): String =
    if (durationMs % 1000L == 0L) "${durationMs / 1000L}s" else String.format(Locale.ROOT, "%.1fs", durationMs / 1000.0)

private fun formatGifBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit += 1
    }
    return if (unit == 0) "${value.toLong()} ${units[unit]}" else String.format(Locale.ROOT, "%.1f %s", value, units[unit])
}
