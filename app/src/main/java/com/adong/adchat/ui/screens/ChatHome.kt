package com.adong.adchat.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import com.adong.adchat.ui.components.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.Conversation
import com.adong.adchat.ui.markdown.stripNameMarks
import com.adong.adchat.ui.theme.*

internal data class TailLayout(val count: Int, val bottom: Int, val replyHeight: Int, val streaming: Boolean)

/** Null means that even the final message isn't laid out yet. The last item is a spacer. */
internal fun chatTailDistance(total: Int, index: Int, itemEnd: Int, viewportBottom: Int): Int? = when {
    total <= 0 -> 0
    index < total - 2 -> null
    else -> (itemEnd - viewportBottom).coerceAtLeast(0)
}

@Composable
internal fun HomeWorkspaceLinks(
    projectName: String?, recent: Conversation?,
    onProjects: () -> Unit, onLibrary: () -> Unit, onContinue: (String) -> Unit,
    onWrite: (() -> Unit)? = null, onCards: (() -> Unit)? = null
) {
    HorizontalDivider(color = Hairline)
    Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        HomeLink(Icons.Rounded.FolderOpen, "查看项目", onProjects, Modifier.weight(1f))
        HomeLink(Icons.Rounded.CollectionsBookmark, "引用作品", onLibrary, Modifier.weight(1f))
    }
    if (onWrite != null && onCards != null && projectName == null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HomeLink(Icons.Rounded.EditNote, "写文稿", onWrite, Modifier.weight(1f))
            HomeLink(Icons.Rounded.TheaterComedy, "角色库", onCards, Modifier.weight(1f))
        }
    }
    if (recent != null && projectName == null) {
        HorizontalDivider(color = Hairline)
        Row(Modifier.fillMaxWidth().clip(AsterShape.control)
            .clickable(onClick = rememberAsterClick({ onContinue(recent.id) }))
            .padding(horizontal = 4.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.History, null, Modifier.size(19.dp), tint = MutedInk)
            Column(Modifier.weight(1f)) {
                Text("继续上次对话", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                Text(remember(recent.title) { stripNameMarks(recent.title) }, color = Ink, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(18.dp), tint = MutedInk)
        }
    }
}

@Composable
private fun HomeLink(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier) {
    Row(modifier.heightIn(min = 50.dp).clip(AsterShape.control)
        .clickable(role = Role.Button, onClick = rememberAsterClick(onClick))
        .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = AccentInk)
        Text(label, color = Ink, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun HomeStart(
    connect: () -> Unit, write: (() -> Unit)?, cards: (() -> Unit)?, library: (() -> Unit)?, compact: Boolean
) {
    var guide by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().testTag("home-start")) {
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AsterPillButton("连接第一个模型", connect, primary = true, icon = Icons.Rounded.AddLink)
            AsterIconButton(Icons.Rounded.HelpOutline, "如何连接模型", { guide = true }, tint = MutedInk)
        }
        AsterReveal(!compact && write != null && cards != null, label = "offline-tools") {
            Column(Modifier.fillMaxWidth().padding(top = 30.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("在本机开始", style = MaterialTheme.typography.labelLarge, color = MutedInk,
                        modifier = Modifier.weight(1f))
                    if (library != null) TextButton(onClick = library) {
                        Text("作品库", style = MaterialTheme.typography.labelLarge, color = AccentInk)
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(16.dp), tint = AccentInk)
                    }
                }
                HorizontalDivider(color = Hairline)
                if (write != null) LocalStartRow(Icons.Rounded.EditNote, "写一份文稿", "自动存草稿，随时回来接着写", write)
                HorizontalDivider(color = Hairline)
                if (cards != null) LocalStartRow(Icons.Rounded.TheaterComedy, "打开角色库", "创作角色、编排开场白，或导入角色卡", cards)
            }
        }
    }
    if (guide) AsterOptionsSheet("如何连接模型", "Aster 使用你选择的模型服务。",
        onDismiss = { guide = false }, headerIcon = Icons.Rounded.AddLink) {
        listOf("选择服务" to "使用自己的 API Key，或填写自建服务的地址。模型服务可能会单独计费。",
            "同步或手填模型" to "测试连接会向你选择的服务请求模型列表。若服务未提供列表，直接填写模型 ID。",
            "确认后再发送" to "连接完成后，聊天草稿仍会保留。发送时，所选服务会收到提问、相关上下文和你附加的资料。"
        ).forEach { (title, detail) ->
            Text(title, style = MaterialTheme.typography.titleMedium, color = Ink)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MutedInk)
            Spacer(Modifier.height(6.dp))
        }
        AsterPillButton("开始连接", rememberSheetAction { guide = false; connect() }, primary = true, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun LocalStartRow(icon: ImageVector, title: String, detail: String, launch: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(AsterShape.content).clickable(role = Role.Button,
        onClick = rememberAsterClick(launch)).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(44.dp).background(AccentSoft, AsterShape.control), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(24.dp), tint = AccentInk)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Ink)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MutedInk)
        }
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(18.dp), tint = MutedInk)
    }
}
