package com.adong.adchat.ui.workspace

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.adong.adchat.data.*
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.markdown.InlinePiece
import com.adong.adchat.ui.markdown.splitInlineImages
import com.adong.adchat.ui.screens.ImageLightbox
import com.adong.adchat.ui.screens.StructuredMessageText
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun WorkReader(
    workspace: WorkspaceViewModel,
    detail: WorkDetail,
    chats: List<Conversation>,
    onBack: () -> Unit,
    onConversation: (String, Long?) -> Unit,
    onReference: (ChatFileAttachment) -> Unit,
    onReferenceImage: (GeneratedImage) -> Unit,
    onOpenArtwork: ((GeneratedImage) -> Unit)?
) {
    val entry = detail.entry
    val header = entry.header
    val version = detail.version
    val context = LocalContext.current
    val draft = workspace.draft
    val image = entry.image
    val originalFile = entry.file
    val textFile = remember(entry, version) { entry.attachment(version) }
    val canEdit = !detail.unavailable && !workspace.busy
    val hasOriginal = entry.binary || image != null
    val source = chats.firstOrNull { it.id == header.chatId }
    val sourceMessage = source?.messages?.firstOrNull { it.id == header.messageId }
    var history by remember(entry.id) { mutableStateOf(false) }
    var deleting by remember(entry.id) { mutableStateOf(false) }
    var options by remember(entry.id) { mutableStateOf(false) }
    var chooseProject by remember(entry.id) { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        workspace.finishExport(it.data?.data?.takeIf { _ -> it.resultCode == Activity.RESULT_OK })
    }
    fun export(file: WorkExport) {
        workspace.startExport(file)
        launcher.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = file.mime
            putExtra(Intent.EXTRA_TITLE, file.name)
        })
    }
    val localImage by produceState<Pair<File, WorkExport>?>(null, image?.source) {
        value = null
        if (image != null) value = withContext(Dispatchers.IO) {
            runCatching { localArtwork(context, image.source)?.let { it to WorkExport.image(it) } }.getOrNull()
        }
    }
    if (draft != null) {
        Column(Modifier.fillMaxSize()) {
            DetailHeader(if (image != null) "编辑图片说明" else "编辑文稿", onBack) {
                AsterPillButton("保存版本", { workspace.saveRevision(draft) }, primary = true, compact = true,
                    enabled = !workspace.busy && draft.title.isNotBlank() && draft.text.isNotBlank() && draft != version)
            }
            Column(Modifier.weight(1f).align(Alignment.CenterHorizontally).widthIn(max = 760.dp)
                .fillMaxWidth().padding(horizontal = 22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                BasicTextField(
                    value = draft.title,
                    onValueChange = { title -> workspace.draft = workspace.draft?.copy(title = title) },
                    modifier = Modifier.fillMaxWidth().testTag("work-title"),
                    singleLine = true, enabled = !workspace.busy, cursorBrush = SolidColor(Accent),
                    textStyle = MaterialTheme.typography.headlineMedium.copy(color = Ink),
                    decorationBox = { editor ->
                        Box(Modifier.heightIn(min = 52.dp), contentAlignment = Alignment.CenterStart) {
                            if (draft.title.isEmpty()) Text("作品标题", color = MutedInk, style = MaterialTheme.typography.headlineMedium)
                            editor()
                        }
                    }
                )
                HorizontalDivider(color = Hairline)
                BasicTextField(
                    value = draft.text,
                    onValueChange = { text -> workspace.draft = workspace.draft?.copy(text = text) },
                    modifier = Modifier.fillMaxWidth().weight(1f).testTag("work-body"),
                    enabled = !workspace.busy, cursorBrush = SolidColor(Accent),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink),
                    decorationBox = { editor ->
                        Box(Modifier.fillMaxSize()) {
                            if (draft.text.isEmpty()) Text("开始写作…", color = MutedInk, style = MaterialTheme.typography.bodyLarge)
                            editor()
                        }
                    }
                )
                Text("${draft.text.length} 字符 · 保存会创建新版本", color = MutedInk,
                    modifier = Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.labelMedium)
            }
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        DetailHeader(version.title, onBack) {
            AsterIconButton(Icons.Rounded.Edit, if (image == null) "编辑文稿" else "编辑图片说明",
                { workspace.draft = version }, enabled = canEdit)
            if (version.text.isNotBlank() || header.version > 0) {
                AsterIconButton(Icons.Rounded.MoreHoriz, "作品操作", { options = true }, enabled = !workspace.busy)
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (image != null) {
                AsterPillButton("引用图片", { onReferenceImage(image) }, primary = true, compact = true,
                    icon = Icons.Rounded.Image, enabled = localImage != null)
            } else {
                AsterPillButton(if (entry.binary) "引用文字" else "引用到对话",
                    { onReference(textFile) }, primary = true, compact = true,
                    icon = Icons.Rounded.FormatQuote, enabled = !detail.unavailable)
            }
            if (header.version > 0) AsterPillButton("版本 ${version.number}", { history = true },
                icon = Icons.Rounded.History, compact = true)
            if (image != null) {
                AsterPillButton("导出图片", { localImage?.second?.let(::export) }, icon = Icons.Rounded.FileDownload,
                    compact = true, enabled = localImage != null)
            } else if (entry.binary && originalFile != null) {
                AsterPillButton("导出原件", { export(WorkExport.file(originalFile)) }, icon = Icons.Rounded.FileDownload, compact = true)
            } else AsterPillButton("导出", { export(WorkExport.file(textFile)) }, icon = Icons.Rounded.FileDownload, compact = true)
        }
        HorizontalDivider(Modifier.padding(start = 18.dp, end = 18.dp, top = 6.dp), color = Hairline)
        key(entry.id, version.number) {
            LazyColumn(
                modifier = Modifier.weight(1f).align(Alignment.CenterHorizontally)
                    .widthIn(max = 760.dp).fillMaxWidth(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (version.number < header.version) item {
                    WorkspaceRow(Icons.Rounded.Restore, "恢复为最新版本", "会创建新版本，原有记录保留。",
                        { workspace.saveRevision(version) })
                }
                if (source != null && sourceMessage != null) item {
                    WorkspaceRow(Icons.Rounded.Forum, source.title, "查看来源消息",
                        { onConversation(source.id, sourceMessage.id) })
                } else if (header.chatId != null) item {
                    WorkHint("来源消息已移除，本地保存的版本仍可使用。")
                } else if (image != null && onOpenArtwork != null) item {
                    WorkspaceRow(Icons.Rounded.Palette, "查看绘图来源", image.model, { onOpenArtwork(image) })
                }
                if (image != null) item { ArtworkPreview(localImage?.first, version.title, image) }
                if (detail.unavailable) item {
                    WorkHint("暂时无法提取文字。可导出原件，用支持此格式的应用打开。")
                } else {
                    if (hasOriginal) item {
                        WorkHint(if (image != null) "可以编辑图片说明并保存多个版本，原图会保留。"
                            else "当前为文字预览。编辑会保存独立文字版本，原文件和版式可通过“导出原件”获取。")
                    }
                    val body = version.text
                    when {
                        body.isBlank() -> item { WorkHint("还没有图片说明。") }
                        entry.editableMime == "text/html" -> item {
                            HtmlArtifactCard(body, textFile.name, allowScripts = false, actions = false)
                        }
                        entry.editableMime == "image/svg+xml" -> item {
                            HtmlArtifactCard("<html><body>$body</body></html>", allowScripts = false, actions = false)
                        }
                        entry.editableMime == "text/markdown" && body.length <= 32_000 &&
                            splitInlineImages(body).all { it is InlinePiece.Prose } -> item {
                            StructuredMessageText(body, streaming = false, error = false, htmlScriptsAllowed = false)
                        }
                        else -> {
                            val chunks = body.chunked(6_000)
                            itemsIndexed(chunks) { _, text ->
                                SelectionContainer {
                                    Text(text, color = Ink, style = MaterialTheme.typography.bodyLarge,
                                        fontFamily = if (entry.editableMime in setOf("text/plain", "text/markdown")) null
                                            else FontFamily.Monospace)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (history) AdSelectionSheet(
        title = "历史版本", subtitle = "选择版本查看、引用或恢复。恢复不会覆盖已有记录。",
        options = (header.version downTo 1).map { n ->
            AdChoiceOption(n.toString(), "版本 $n", if (n == header.version) "当前最新版本" else null)
        }, selectedId = version.number.toString(), onSelect = { history = false; workspace.openWork(entry, it.id.toInt()) },
        onDismiss = { history = false }, searchEnabled = false
    )
    if (options) AdActionSheet(
        title = "作品操作", subtitle = version.title,
        actions = buildList {
            if (version.text.isNotBlank()) {
                add(AdActionOption("copy", "复制全文", icon = Icons.Rounded.ContentCopy))
                if (workspace.store.projects.isNotEmpty()) add(AdActionOption("project", "添加为项目资料",
                    "复制此版本的文字，默认按需引用", Icons.Rounded.CreateNewFolder))
                add(AdActionOption("export", if (hasOriginal) "导出文字版本" else "导出此版本",
                    textFile.name, Icons.Rounded.FileDownload))
                if (image != null) add(AdActionOption("quote", "引用图片说明", icon = Icons.Rounded.FormatQuote))
            }
            if (header.version > 0) add(AdActionOption("delete", "删除本地版本", "来源对话和原件会保留",
                Icons.Rounded.DeleteOutline, destructive = true))
        },
        onAction = { option ->
            options = false
            when (option.id) {
                "copy" -> workspace.notice = if (safeCopyText(context, version.title, version.text)) "已复制全文" else "复制失败"
                "project" -> chooseProject = true
                "export" -> export(WorkExport.file(textFile))
                "quote" -> onReference(textFile)
                "delete" -> deleting = true
            }
        }, onDismiss = { options = false }
    )
    if (chooseProject) AdSelectionSheet(
        "添加为项目资料", "复制此版本的文字。之后编辑作品不会改变项目中保存的副本。",
        workspace.store.projects.map { AdChoiceOption(it.id, it.name, "${it.materials.size} 份资料") },
        selectedId = null,
        onSelect = { chooseProject = false; workspace.addToProject(it.id, version) },
        onDismiss = { chooseProject = false }, searchPlaceholder = "搜索项目"
    )
    if (deleting) AdConfirmDialog("删除全部本地版本？", "“${version.title}”的 ${header.version} 个版本将永久删除。来源对话和原件会保留。",
        "删除版本", "取消", Icons.Rounded.DeleteOutline, { deleting = false; workspace.deleteWork() },
        { deleting = false }, destructive = true)
}

@Composable
private fun WorkHint(text: String) {
    Text(text, color = MutedInk, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ArtworkPreview(file: File?, label: String, image: GeneratedImage) {
    if (file == null) {
        WorkHint("本地图片暂不可用。")
        return
    }
    var fullscreen by remember(file) { mutableStateOf(false) }
    AsyncImage(model = file, contentDescription = label, contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(AsterShape.card)
            .clickable(onClickLabel = "查看大图") { fullscreen = true })
    if (fullscreen) ImageLightbox("file://${file.absolutePath}", label, image.model, image.prompt,
        onDismiss = { fullscreen = false })
}
