package com.adong.adchat.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.ChatFileAttachment
import com.adong.adchat.ui.ContextUsage
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.TurnContext
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*

@Composable
internal fun TurnSummary(vm: MainViewModel, usage: ContextUsage, onClick: () -> Unit) {
    if (vm.isChatLoading && !vm.isViewingGeneration) {
        AsterPillButton("另一段对话正在生成 · 返回", vm::returnToGeneratingConversation,
            modifier = Modifier.fillMaxWidth().padding(6.dp), compact = true, icon = Icons.Rounded.Forum)
        return
    }
    if (vm.isTemporaryChat) {
        Text("临时对话 · 退出后不保留本机历史", color = MutedInk, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(start = 19.dp, top = 10.dp))
        return
    }
    val turn = vm.turn
    val profile = vm.turnProfile
    val count = turn.selected.size + vm.projectMaterials.size + vm.activeChatLorebookIds.count { it !in turn.excluded }
    if (count == 0 && turn == TurnContext() && vm.activeProject == null) return
    val hint = listOfNotNull(
        turn.model, turn.effort?.let { when (it) {
            "none" -> "不思考"
            "low" -> "快速"
            "medium" -> "均衡"
            "high" -> "深入"
            else -> it
        } }, turn.search?.let { if (it) "联网" else "不联网" }, turn.files?.let { if (it) "文件" else "不创建文件" }
    ).joinToString(" · ").ifBlank { turn.selected.singleOrNull()?.name ?: vm.activeProject?.name ?: profile.name }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Icon(Icons.Rounded.Layers, null, tint = AccentInk, modifier = Modifier.size(16.dp))
        Text(if (count > 0 || turn.documents.isNotEmpty()) "本轮资料 · $count" else "仅本次",
            color = AccentInk, style = MaterialTheme.typography.labelLarge)
        Text(hint, Modifier.weight(1f), color = MutedInk, style = MaterialTheme.typography.labelMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (usage.overflow) Icon(Icons.Rounded.WarningAmber, "超出上下文预算", tint = Danger, modifier = Modifier.size(17.dp))
        Icon(Icons.Rounded.ExpandLess, null, tint = MutedInk, modifier = Modifier.size(18.dp))
    }
}

@Composable
internal fun ReferenceChip(file: ChatFileAttachment, onReference: (ChatFileAttachment) -> Unit) {
    var preview by remember(file.id) { mutableStateOf(false) }
    TextButton(onClick = { preview = true }) {
        Icon(Icons.Rounded.Description, null, Modifier.size(17.dp), tint = AccentInk)
        Spacer(Modifier.width(5.dp))
        Text(file.name, maxLines = 1, color = AccentInk, overflow = TextOverflow.Ellipsis)
    }
    if (preview) ReferencePreview(file, { preview = false }) { onReference(file); preview = false }
}

@Composable
private fun ReferencePreview(file: ChatFileAttachment, close: () -> Unit, onReference: (() -> Unit)? = null) {
    AlertDialog(
        onDismissRequest = close, containerColor = Surface, titleContentColor = Ink, textContentColor = Ink,
        title = { Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            SelectionContainer {
                Text(file.content, modifier = Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()))
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("关闭", color = Ink) } },
        dismissButton = { if (onReference != null) TextButton(onClick = onReference) { Text("再次引用", color = AccentInk) } }
    )
}

@Composable
internal fun TurnSheet(vm: MainViewModel, usage: ContextUsage, onLibrary: () -> Unit, onDismiss: () -> Unit) {
    val turn = vm.turn
    val profile = vm.turnProfile
    var preview by remember { mutableStateOf<ChatFileAttachment?>(null) }
    fun flip(id: String) = vm.updateTurn {
        it.copy(excluded = if (id in it.excluded) it.excluded - id else it.excluded + id)
    }
    AsterOptionsSheet("本轮资料", "${profile.name} · ${profile.chatModel}", onDismiss, Icons.Rounded.Layers) {
        Text("预计使用 ${usage.totalTokens} tokens" + (if (usage.configured) " / ${usage.budgetTokens}" else "") +
            (if (usage.omittedTurns > 0) " · 省略最早 ${usage.omittedTurns} 轮" else ""),
            color = if (usage.overflow) Danger else MutedInk, style = MaterialTheme.typography.bodySmall)
        if (usage.configured) LinearProgressIndicator(progress = { usage.progress },
            modifier = Modifier.fillMaxWidth().height(3.dp), color = if (usage.overflow) Danger else Accent,
            trackColor = Hairline)
        Text("仅对这次发送生效。未选的附件保留在草稿里。", style = MaterialTheme.typography.bodySmall, color = MutedInk)
        if (turn.documents.isNotEmpty()) AsterSectionLabel("附件与引用")
        turn.documents.forEach { file ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(file.id !in turn.excluded, { flip(file.id) }, modifier = Modifier.testTag("reference-" + file.id)
                    .semantics { contentDescription = "本次引用" + file.name })
                Column(Modifier.weight(1f).clickable { preview = file }.padding(vertical = 7.dp)) {
                    Text(file.name, color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${file.content.length} 字符 · 点按预览", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                }
                AsterIconButton(Icons.Rounded.Close, "移除" + file.name, {
                    vm.updateTurn { it.copy(documents = it.documents - file, excluded = it.excluded - file.id) }
                })
            }
        }
        vm.activeProject?.let { project ->
            AsterSectionLabel("项目 · " + project.name)
            if (project.instructions.isNotBlank()) Text("项目指令 · " + project.instructions,
                style = MaterialTheme.typography.bodySmall, color = MutedInk)
            project.materials.forEach { item ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(turn.includesMaterial(item), { checked ->
                        vm.updateTurn { it.withMaterial(item.id, checked) }
                    }, modifier = Modifier.testTag("project-material-" + item.id))
                    Text(item.name, modifier = Modifier.weight(1f).clickable {
                        preview = ChatFileAttachment(name = item.name, content = item.text, mimeType = "text/plain")
                    }.padding(vertical = 10.dp), color = Ink)
                    Text("${item.text.length} 字符", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                }
            }
            if (project.skillSources.isNotEmpty()) Text("项目技能 · " + project.skillSources.size, color = MutedInk)
        }
        val books = vm.lorebooks.filter { it.id in vm.activeChatLorebookIds }
        if (books.isNotEmpty()) AsterSectionLabel("参与本轮匹配的世界书")
        books.forEach { book ->
            Row(Modifier.fillMaxWidth().clickable { flip(book.id) }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(book.id !in turn.excluded, { flip(book.id) })
                Text(book.name, color = Ink)
            }
        }
        AsterPillButton("从作品库引用", onLibrary, Modifier.fillMaxWidth(), icon = Icons.Rounded.CollectionsBookmark)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AsterPillButton("恢复默认", { vm.updateTurn { TurnContext(documents = it.documents) } }, Modifier.weight(1f))
            AsterPillButton("完成", onDismiss, Modifier.weight(1f), primary = true)
        }
    }
    preview?.let { ReferencePreview(it, { preview = null }) }
}
