package com.adong.adchat.ui.media

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GifBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.adong.adchat.ui.theme.*
import java.io.File
import java.util.Locale
import kotlinx.coroutines.launch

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
    val requestClose = {
        if (state.phase == VideoToGifState.Phase.Converting && state.progress > 0.15f) {
            confirmCancelConverting = true
        } else {
            closeNow()
        }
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
        onDismiss = requestClose,
        content = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedContent(
                    targetState = state.phase,
                    transitionSpec = {
                        if (motionEnabled) {
                            fadeIn(AsterSpring.editorial()) togetherWith fadeOut(AsterSpring.snappy())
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
                                            AsyncImage(
                                                model = gifFile,
                                                contentDescription = "GIF 预览",
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 100.dp, max = 180.dp)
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

                state.error?.takeIf { state.phase != VideoToGifState.Phase.Failed }?.let {
                    Text(it, color = Danger, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        actions = {
            when (state.phase) {
                VideoToGifState.Phase.Idle -> {
                    AsterPillButton(
                        text = "取消",
                        onClick = closeNow,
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
                            else -> "已保存"
                        },
                        enabled = !state.savingToGallery && state.result?.galleryUri.isNullOrBlank(),
                        onClick = {
                            val record = state.result ?: return@AsterPillButton
                            scope.launch {
                                when (val result = vm.saveToGallery()) {
                                    is MediaGallerySaveResult.Saved -> {
                                        onRecordUpdated(record.copy(galleryUri = result.uri))
                                        onNotice("GIF 已保存到相册")
                                    }
                                    MediaGallerySaveResult.PermissionRequired -> onRequestLegacyGalleryPermission(record)
                                    is MediaGallerySaveResult.Failed -> onNotice(result.reason)
                                }
                            }
                        },
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                    AsterPillButton(
                        text = "分享",
                        primary = true,
                        onClick = { state.result?.let { record -> closeNow(); onShare(record) } },
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                }

                VideoToGifState.Phase.Failed -> {
                    AsterPillButton(
                        text = "关闭",
                        onClick = closeNow,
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
