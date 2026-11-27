package com.adong.adchat.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock

/** Renders fenced ```mermaid code blocks with the bundled assets/mermaid.min.js, fully offline. */
@Composable
internal fun MermaidArtifactCard(code: String, ready: Boolean = true) {
    val context = LocalContext.current
    var copied by remember(code) { mutableStateOf(false) }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }
    Surface(
        color = Surface,
        shape = AsterShape.card,
        border = BorderStroke(0.8.dp, Hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth()) {
            if (ready && !fullscreen) {
                MermaidPreview(code, Modifier.fillMaxWidth().height(320.dp))
            } else if (fullscreen) {
                Spacer(Modifier.fillMaxWidth().height(320.dp))
            } else {
                Box(Modifier.fillMaxWidth().heightIn(min = 120.dp), contentAlignment = Alignment.Center) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(20.dp)
                    ) {
                        AsterLoadingIndicator(size = 18.dp)
                        Text("图表生成中…", color = MutedInk, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            HorizontalDivider(color = Hairline.copy(alpha = 0.7f))
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "图表",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MutedInk
                )
                AsterIconButton(
                    icon = Icons.Rounded.OpenInFull,
                    contentDescription = "全屏预览图表",
                    enabled = ready,
                    tint = MutedInk,
                    onClick = { fullscreen = true }
                )
                AsterIconButton(
                    icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = if (copied) "已复制 Mermaid 代码" else "复制 Mermaid 代码",
                    tint = if (copied) AccentInk else MutedInk,
                    onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("mermaid", code))
                        copied = true
                    }
                )
            }
        }
    }
    if (fullscreen && ready) {
        val motionEnabled = LocalAsterMotionEnabled.current
        var closing by remember { mutableStateOf(false) }
        val progress = remember { Animatable(if (motionEnabled) 0f else 1f) }
        val travelPx = with(LocalDensity.current) { 18.dp.toPx() }
        LaunchedEffect(closing, motionEnabled) {
            val target = if (closing) 0f else 1f
            if (motionEnabled) {
                if (!closing) withFrameNanos { }
                progress.animateTo(target, tween(if (closing) 140 else 220, easing = AsterEase))
            } else progress.snapTo(target)
            if (closing) fullscreen = false
        }
        Dialog(
            onDismissRequest = { closing = true },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            Surface(
                color = Canvas,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = progress.value
                        translationY = (1f - progress.value) * travelPx
                    }
            ) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsterIconButton(Icons.Rounded.Close, "关闭图表预览", { closing = true })
                        Text(
                            "图表预览",
                            Modifier.weight(1f).padding(start = 6.dp),
                            color = Ink,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    HorizontalDivider(color = Hairline)
                    MermaidPreview(code, Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }
}

@Composable
private fun MermaidPreview(code: String, modifier: Modifier) {
    val dark = LocalThemeDark.current
    val document = remember(code, dark) { MermaidPreviewDocument.wrapWithLocalAsset(code, dark = dark) }
    val scrolling = LocalHtmlPreviewDeferral.current
    var mounted by remember { mutableStateOf(false) }
    if (!mounted) LaunchedEffect(scrolling) {
        while (!mounted) {
            snapshotFlow { scrolling?.value ?: false }.first { !it }
            sharedHtmlMountMutex.withLock {
                withFrameNanos { }
                if (scrolling?.value != true) mounted = true
            }
        }
    }
    if (!mounted) HtmlPreviewPlaceholder(modifier, showProgress = scrolling?.value != true)
    else OfflineArtifactPreview(document, modifier, allowScripts = true, baseUrl = "https://mermaid.local/")
}
