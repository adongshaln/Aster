package com.adong.adchat.ui.screens

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.adong.adchat.data.ChatFileAttachment
import com.adong.adchat.ui.*
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.*

/** Keep binary attachments and long transcripts out of the Android saved-state transaction. */
internal class PendingExport : ViewModel() {
    var file: ChatFileAttachment? = null
}

@Composable
internal fun rememberFileExport(vm: MainViewModel, key: String): (ChatFileAttachment) -> Unit {
    val pending: PendingExport = viewModel(key = "export-$key")
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val file = pending.file
        pending.file = null
        if (result.resultCode == Activity.RESULT_OK && file != null) {
            result.data?.data?.let { target -> vm.exportGeneratedFile(file, target) }
        }
    }
    return { file ->
        pending.file = file
        try {
            launcher.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = file.mimeType
                putExtra(Intent.EXTRA_TITLE, file.name)
            })
        } catch (_: Exception) {
            pending.file = null
            vm.showNotice("无法打开文件选择器，请检查系统文件应用")
        }
    }
}

@Composable
internal fun TranscriptExport(
    story: Boolean, source: () -> Transcript, close: () -> Unit, save: (ChatFileAttachment) -> Unit,
    notify: (String) -> Unit
) {
    val context = LocalContext.current
    val document by produceState<Transcript?>(null) { value = withContext(Dispatchers.Default) { source() } }
    val scope = rememberCoroutineScope()
    var range by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    var settings by remember { mutableStateOf(TranscriptOptions()) }
    var preview by remember { mutableStateOf<ChatFileAttachment?>(null) }
    var preparing by remember { mutableStateOf(false) }
    val all = document?.lines.orEmpty()
    val rows = remember(document, range, selected) {
        when (range) {
            0 -> all
            1 -> document?.latestTurn.orEmpty()
            else -> all.filter { it.id in selected }
        }
    }
    val visibleCount = remember(rows, settings.reasoning) {
        rows.count { it.text.isNotBlank() || settings.reasoning && it.reasoning.isNotBlank() }
    }
    fun back(): Boolean {
        if (preview == null) return false
        preview = null
        return true
    }
    AsterPanel(onDismiss = close, consumeBack = ::back) { finish ->
        Column(Modifier.fillMaxSize().testTag("transcript-export")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AsterIconButton(if (preview == null) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,
                    if (preview == null) "关闭导出" else "返回导出选项", { if (!back()) finish {} })
                Text(if (preview != null) "导出预览" else if (story) "导出剧情" else "导出对话",
                    color = Ink, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(horizontal = 6.dp))
                Text("$visibleCount 条", color = AccentInk, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(end = 10.dp))
            }
            AsterReveal(preparing || document == null, label = "export-loading") {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = AccentInk, trackColor = Hairline)
            }
            AsterScene(preview, "export-preview", Modifier.weight(1f).fillMaxWidth(),
                identity = { it?.id }, depth = { if (it == null) 0 else 1 }) { file ->
                if (file != null) {
                    val parts = remember(file.id) { file.content.chunked(4000) }
                    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
                        Text(file.name, color = MutedInk, style = MaterialTheme.typography.bodySmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("transcript-preview"),
                            contentPadding = PaddingValues(vertical = 16.dp)) {
                            items(parts.size) { index -> Text(parts[index], color = Ink, style = MaterialTheme.typography.bodyMedium) }
                        }
                        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (file.content.length <= 180_000) AsterPillButton("复制", {
                                val copied = safeCopyText(context, "Aster", file.content, sensitive = true)
                                finish { notify(if (copied) "已复制所选内容" else "无法复制，请尝试保存文件") }
                            }, icon = Icons.Rounded.ContentCopy)
                            AsterPillButton("保存文件", { finish { save(file) } }, Modifier.weight(1f), primary = true,
                                icon = Icons.Rounded.FileDownload)
                        }
                    }
                } else if (document != null) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
                        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(vertical = 8.dp)) {
                            item {
                                Text(if (story) "仅导出当前选中的剧情正文，不含隐藏消息、其他候选、脚本和思考。"
                                    else "仅导出已完成的文字，不含附件原件、错误提示和草稿。保存前可核对全文。",
                                    color = MutedInk, style = MaterialTheme.typography.bodyMedium)
                            }
                            item {
                                AsterSegmentedControl(listOf("Markdown", "纯文本"), if (settings.markdown) 0 else 1,
                                    { settings = settings.copy(markdown = it == 0) }, enabled = !preparing)
                            }
                            if (all.any { it.reasoning.isNotBlank() }) item {
                                ComposerToolToggle(Icons.Rounded.Psychology, "包含思考过程", "思考中可能有私人信息",
                                    settings.reasoning) { settings = settings.copy(reasoning = it) }
                            }
                            if (all.any { it.citations.isNotEmpty() }) item {
                                ComposerToolToggle(Icons.Rounded.Link, "附上来源", "包含参考链接及查询参数",
                                    settings.references) { settings = settings.copy(references = it) }
                            }
                            if (all.any { it.model.isNotBlank() }) item {
                                ComposerToolToggle(Icons.Rounded.Hub, "显示模型名", "在回答标题旁注明模型",
                                    settings.models) { settings = settings.copy(models = it) }
                            }
                            item {
                                AsterSegmentedControl(listOf("全部", "最近一轮", "自选"), range,
                                    { range = it }, enabled = !preparing)
                            }
                            if (range == 2) item {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("按原顺序导出", color = MutedInk, modifier = Modifier.weight(1f))
                                    TextButton(onClick = {
                                        selected = if (selected.size == all.size) emptySet() else all.mapTo(hashSetOf()) { it.id }
                                    }) { Text(if (selected.size == all.size) "取消全选" else "全选", color = AccentInk) }
                                }
                            }
                            items(if (range == 2) all else rows, key = { it.id }) { entry ->
                                val checked = entry.id in selected
                                val action = if (range != 2) Modifier else Modifier.toggleable(checked,
                                    role = Role.Checkbox, enabled = !preparing) {
                                    selected = if (it) selected + entry.id else selected - entry.id
                                }
                                Row(Modifier.fillMaxWidth().clip(AsterShape.control).then(action)
                                    .testTag("export-line-${entry.id}").padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(entry.author, style = MaterialTheme.typography.labelLarge, color = AccentInk)
                                        Text(entry.text.take(180).ifBlank { "仅有思考内容" }, maxLines = 2,
                                            overflow = TextOverflow.Ellipsis, color = Ink, style = MaterialTheme.typography.bodyMedium)
                                    }
                                    if (range == 2) Checkbox(checked, null, Modifier.clearAndSetSemantics {})
                                }
                            }
                        }
                        AsterPillButton("预览所选内容", {
                            val snapshot = document ?: return@AsterPillButton
                            val options = settings
                            val filtered = rows.filter { it.text.isNotBlank() || options.reasoning && it.reasoning.isNotBlank() }
                            val heading = if (range == 0) snapshot.title else if (story) "剧情片段" else "对话片段"
                            preparing = true
                            scope.launch {
                                try {
                                    preview = withContext(Dispatchers.Default) { Transcript(heading, filtered).file(options) }
                                } finally { preparing = false }
                            }
                        }, enabled = visibleCount > 0 && !preparing, primary = true,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp))
                    }
                }
            }
        }
    }
}
