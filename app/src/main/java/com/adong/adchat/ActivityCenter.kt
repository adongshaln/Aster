package com.adong.adchat

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.*
import com.adong.adchat.update.LocalUpdater
import com.adong.adchat.update.UpdatePhase
import com.adong.adchat.update.UpdateState
import com.adong.adchat.ui.components.AsterOptionsSheet
import com.adong.adchat.ui.components.asterFlowBorder
import com.adong.adchat.ui.components.rememberSheetAction
import com.adong.adchat.ui.media.*
import com.adong.adchat.ui.rp.RpViewModel
import com.adong.adchat.ui.theme.*
import com.adong.adchat.ui.theme.Surface

/** Live view of in-process work. No second task database or stored copy of the prompts. */
internal data class ActivityItem(
    val page: AppPage, val title: String, val status: String, val icon: ImageVector,
    val percent: Int? = null, val attention: Boolean = false, val conversationId: String? = null, val messageId: Long? = null,
    val running: Boolean = !attention
)

internal fun imageActivity(task: ImageTaskUiState): ActivityItem {
    val phase = when (task.phase) {
        ImageGenerationPhase.Idle -> "准备中"
        ImageGenerationPhase.AnalyzingManga -> "分析漫画"
        ImageGenerationPhase.UploadingReference -> "上传参考图"
        ImageGenerationPhase.Rendering -> if (task.mangaTranslation) "翻译画面" else "生成图像"
        ImageGenerationPhase.Saving -> "保存原图"
    }
    val count = task.total.coerceAtLeast(task.imageCount).coerceAtLeast(1)
    val done = task.completed.coerceIn(0, count)
    return ActivityItem(AppPage.Draw, task.title.ifBlank { if (task.mangaTranslation) "漫画翻译" else "图像创作" },
        if (count > 1) "$phase · $done / $count" else phase, Icons.Rounded.Palette,
        percent = if (count > 1) (100L * done / count).toInt() else null)
}

internal fun mediaActivity(state: MediaDownloadUiState): ActivityItem? {
    val progress = state.downloadProgress
    val queue = state.queuedLinks.size
    val percent = if (state.phase == MediaWorkspacePhase.Downloading && progress.totalBytes > 0L)
        (progress.fraction * 100).toInt().coerceIn(0, 100) else null
    val phase = when (state.phase) {
        MediaWorkspacePhase.Resolving -> "解析链接"
        MediaWorkspacePhase.Verification -> "等待验证"
        MediaWorkspacePhase.Downloading -> percent?.let { "已下载 $it%" } ?: "下载中"
        MediaWorkspacePhase.Error -> if (state.canRetryDownload || queue > 0) "下载未完成" else return null
        else -> if (state.savingToGallery) "保存至相册" else if (queue > 0) "等待处理" else return null
    }
    return ActivityItem(AppPage.Media, "媒体下载", if (queue > 0) "$phase · 排队 $queue 项" else phase,
        Icons.Rounded.FileDownload, percent, attention = state.phase in listOf(MediaWorkspacePhase.Verification, MediaWorkspacePhase.Error),
        running = state.phase == MediaWorkspacePhase.Downloading || state.phase == MediaWorkspacePhase.Resolving || state.savingToGallery)
}

private fun activities(vm: MainViewModel, rp: RpViewModel, media: MediaDownloadViewModel): List<ActivityItem> =
    buildList {
        if (vm.isChatLoading) {
            val id = vm.generatingConversationId
            val title = if (vm.isTemporaryChat) "临时对话" else vm.conversations.firstOrNull { it.id == id }?.title ?: "对话"
            add(ActivityItem(AppPage.Chat, title, if (vm.waitingForUser) "等你回答" else "正在回复",
                Icons.Rounded.Forum, attention = vm.waitingForUser, conversationId = id.takeUnless { vm.isTemporaryChat }))
        }
        if (rp.generating) add(ActivityItem(AppPage.Rp, "剧情 RP", "正在续写", Icons.Rounded.TheaterComedy))
        vm.activeImageTasks.forEach { add(imageActivity(it)) }
        vm.activeIllustrationTargets.forEach { (chat, message) ->
            add(ActivityItem(AppPage.Chat, "剧情插图", "正在绘制", Icons.Rounded.Image,
                conversationId = chat, messageId = message))
        }
        mediaActivity(media.state.value)?.let { add(it) }
        if (vm.failedImageTasks.isNotEmpty()) add(ActivityItem(AppPage.Draw, "图像创作",
            "${vm.failedImageTasks.size} 项未完成", Icons.Rounded.ErrorOutline, attention = true))
    }.sortedByDescending { it.attention }

private data class TaskHeader(val attention: Boolean, val status: String, val count: Int)

@Composable
internal fun ActivityCenter(
    vm: MainViewModel, rp: RpViewModel, media: MediaDownloadViewModel,
    compact: Boolean, navigate: (AppPage) -> Unit
) {
    val updater = LocalUpdater.current
    val items by remember(vm, rp, media, updater) {
        derivedStateOf {
            val active = activities(vm, rp, media)
            val update = updater?.state?.let(::updateActivity)
            if (update == null) active else (active + update).sortedByDescending { it.attention }
        }
    }
    var expanded by remember { mutableStateOf(false) }
    val motion = LocalAsterMotionEnabled.current
    // Keep only the small, non-sensitive status line during the exit. Do not retain task prompts.
    val current = items.firstOrNull()?.let { TaskHeader(it.attention, it.status, items.size) }
    var last by remember { mutableStateOf(current) }
    SideEffect { if (current != null) last = current }
    AnimatedVisibility(
        visible = current != null,
        enter = when {
            !motion -> EnterTransition.None
            compact -> fadeIn(AsterSpring.editorial()) + expandHorizontally(AsterSpring.spatial(), expandFrom = Alignment.End)
            else -> fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial())
        },
        exit = when {
            !motion -> ExitTransition.None
            compact -> fadeOut(AsterSpring.fadeOutSpec()) + shrinkHorizontally(AsterSpring.snappy(), shrinkTowards = Alignment.End)
            else -> fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy())
        }, label = "activity-indicator"
    ) {
        val first = current ?: last ?: return@AnimatedVisibility
        val label = if (first.attention) "需要处理" else "进行中"
        val description = "任务动态，$label ${first.count} 项"
        if (compact) {
            IconButton(onClick = { expanded = true }, enabled = current != null, modifier = Modifier.size(48.dp).semantics { contentDescription = description }) {
                Box(Modifier.size(32.dp).background(if (first.attention) DangerSoft else AccentSoft, CircleShape)
                    .asterFlowBorder(items.firstOrNull()?.running == true && !first.attention, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Timeline, null, tint = AccentInk, modifier = Modifier.size(23.dp))
                    Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(if (first.attention) Danger else Accent, CircleShape))
                }
            }
        } else {
            Surface(color = SurfaceInset, shape = AsterShape.content,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 3.dp).fillMaxWidth()
                    .asterFlowBorder(items.firstOrNull()?.running == true && !first.attention, AsterShape.content)) {
                Row(Modifier.clickable(enabled = current != null) { expanded = true }.heightIn(min = 48.dp).padding(horizontal = 13.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Icon(Icons.Rounded.Timeline, null, tint = AccentInk, modifier = Modifier.size(19.dp))
                    Text("$label · ${first.count}", color = Ink, style = MaterialTheme.typography.labelLarge)
                    Text(first.status, color = MutedInk, modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.ExpandMore, "查看任务动态", tint = MutedInk, modifier = Modifier.size(17.dp))
                }
            }
        }
    }
    if (expanded) AsterOptionsSheet("任务动态", if (items.isEmpty()) "没有待处理的任务" else "点按任务，回到对应页面",
        onDismiss = { expanded = false }, headerIcon = Icons.Rounded.Timeline) {
        items.forEach { item ->
            val open = rememberSheetAction {
                expanded = false
                if (item.page == AppPage.Settings && updater != null) {
                    updater.open()
                    return@rememberSheetAction
                }
                if (item.page == AppPage.Chat && item.conversationId != null) {
                    if (item.messageId != null) vm.openConversationAtMessage(item.conversationId, item.messageId)
                    else vm.selectConversation(item.conversationId)
                    if (vm.activeConversationId != item.conversationId) return@rememberSheetAction
                }
                navigate(item.page)
            }
            Column(Modifier.fillMaxWidth().clip(AsterShape.control).clickable(onClick = open)
                .padding(horizontal = 6.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(item.icon, null, tint = if (item.attention) Danger else AccentInk)
                    Column(Modifier.weight(1f)) {
                        Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Ink, style = MaterialTheme.typography.titleSmall)
                        Text(item.status, color = MutedInk, style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = MutedInk)
                }
                item.percent?.let { percent ->
                    val progress by androidx.compose.animation.core.animateFloatAsState(percent / 100f,
                        animationSpec = if (motion) tween(180) else androidx.compose.animation.core.snap(), label = "task-progress")
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.padding(top = 10.dp)
                        .fillMaxWidth().height(3.dp), color = Accent, trackColor = Hairline)
                }
            }
        }
    }
}

internal fun updateActivity(state: UpdateState): ActivityItem? {
    val release = state.release ?: return null
    if (!state.badge || !state.supported) return null
    val text = when (state.phase) {
        UpdatePhase.Downloading -> "正在下载 " + (state.progress * 100).toInt() + "%"
        UpdatePhase.Paused -> "下载已暂停"
        UpdatePhase.Verifying -> "正在校验安装包"
        UpdatePhase.Ready, UpdatePhase.Permission -> "已验证，等待安装"
        UpdatePhase.Installing -> "等待系统安装"
        UpdatePhase.Failed -> "更新未完成"
        else -> return null
    }
    return ActivityItem(AppPage.Settings, "Aster " + release.versionName, text, Icons.Rounded.SystemUpdate,
        percent = if (state.phase == UpdatePhase.Downloading) (state.progress * 100).toInt() else null,
        attention = state.phase == UpdatePhase.Failed || state.phase == UpdatePhase.Permission,
        running = state.phase == UpdatePhase.Downloading || state.phase == UpdatePhase.Verifying ||
            state.phase == UpdatePhase.Installing)
}
