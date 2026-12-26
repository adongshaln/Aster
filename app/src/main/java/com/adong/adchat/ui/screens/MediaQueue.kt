package com.adong.adchat.ui.screens

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.adong.adchat.media.MediaInputParser
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.media.MediaDownloadViewModel
import com.adong.adchat.ui.theme.*
import com.adong.adchat.ui.theme.Surface

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun MediaQueue(vm: MediaDownloadViewModel, links: List<String>, busy: Boolean) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    val motion = LocalAsterMotionEnabled.current
    Column(Modifier.fillMaxWidth().background(Surface, AsterShape.card)
        .border(1.dp, Hairline, AsterShape.card).testTag("media-queue")
        .then(if (motion) Modifier.animateContentSize(AsterSpring.spatial()) else Modifier)
        .padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("待解析 · ${links.size}", style = MaterialTheme.typography.titleMedium, color = Ink, modifier = Modifier.weight(1f))
            TextButton(onClick = { clear = true }) { Text("清空", color = MutedInk) }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Keep the address readable even at 200% font size. The queue stays a
            // single scroll surface; positions are tracked by link, not by index.
            val narrow = maxWidth < 276.dp || LocalDensity.current.fontScale > 1.25f
            LookaheadScope {
                val placement = this
                Column(Modifier.fillMaxWidth()) {
                    links.take(if (expanded) links.size else 3).forEachIndexed { index, link ->
                        key(link) {
                            val travel = if (motion) Modifier.animateBounds(placement,
                                boundsTransform = { _, _ -> AsterSpring.spatial() }) else Modifier
                            QueuedLink(vm, index, link, busy, narrow, travel.zIndex(if (index == 0) 1f else 0f))
                        }
                    }
                }
            }
        }
        if (links.size > 3) TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
            Text(if (expanded) "收起队列" else "展开余下 ${links.size - 3} 条", color = AccentInk)
        }
    }
    if (clear) AdConfirmDialog("清空待处理链接？", "即将移除 ${links.size} 条待处理链接。当前任务和已保存文件会保留。",
        "清空队列", "取消", Icons.Rounded.DeleteOutline, { clear = false; vm.clearQueue() }, { clear = false }, destructive = true)
}

@Composable
private fun QueuedLink(
    vm: MediaDownloadViewModel,
    index: Int,
    link: String,
    busy: Boolean,
    narrow: Boolean,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth().background(Surface)) {
        HorizontalDivider(color = Hairline)
        val actions: @Composable () -> Unit = {
            if (index > 0) AsterIconButton(Icons.Rounded.VerticalAlignTop, "移到队首",
                { vm.prioritize(link) }, tint = MutedInk)
            AsterReveal(!busy, label = "queued-action") {
                AsterPillButton("解析", { vm.acceptSharedText(link) }, compact = true,
                    enabled = !busy, selected = index == 0)
            }
            AsterIconButton(Icons.Rounded.Close, "从队列移除链接",
                { vm.removeQueuedLink(link) }, tint = MutedInk)
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val platform = remember(link) { MediaInputParser.parse(link)?.platform }
            val tint = platformColor(platform)
            val well by animateColorAsState(
                if (index == 0) platformSoftColor(platform) else SurfaceInset,
                AsterSpring.motion(LocalAsterMotionEnabled.current) { AsterSpring.editorial() }, label = "queue-priority")
            Box(Modifier.size(34.dp).background(well, AsterShape.icon),
                contentAlignment = Alignment.Center) {
                PlatformIcon(platform, Modifier.size(18.dp), if (index == 0) tint else MutedInk)
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val source = platform?.displayName ?: "链接"
                Text("${index + 1}  ·  $source", color = tint, style = MaterialTheme.typography.labelMedium)
                Text(remember(link) { MediaInputParser.queueLabel(link) }, color = MutedInk,
                    style = MaterialTheme.typography.bodySmall, maxLines = if (narrow) 2 else 1,
                    overflow = TextOverflow.Ellipsis)
            }
            if (!narrow) actions()
        }
        if (narrow) {
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically) { actions() }
        }
    }
}

@Composable
internal fun MediaQueueOptions(vm: MediaDownloadViewModel, close: () -> Unit) {
    val keep by remember(vm) { derivedStateOf { vm.state.value.rememberQueue } }
    val next by remember(vm) { derivedStateOf { vm.state.value.resolveNext } }
    AsterOptionsSheet("队列设置", "可以一次粘贴多条链接，最多保留 24 条。", close, Icons.AutoMirrored.Rounded.PlaylistAdd) {
        ComposerToolToggle(Icons.Rounded.SaveAlt, "重启后保留队列",
            "在本机保存完整待处理链接，可能包含临时访问参数。关闭后会清除已保存的队列副本。", keep, vm::rememberQueue)
        ComposerToolToggle(Icons.Rounded.SkipNext, "完成后解析下一条",
            "仅本次使用。当前下载成功后解析队首，下载文件仍需手动确认。", next, vm::resolveNext)
        Text("请只保存你有权下载的内容。部分链接有时效，失效后请重新分享。",
            style = MaterialTheme.typography.bodySmall, color = MutedInk, modifier = Modifier.padding(vertical = 10.dp))
    }
}
