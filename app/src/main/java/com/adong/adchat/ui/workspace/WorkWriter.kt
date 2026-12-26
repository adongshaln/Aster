package com.adong.adchat.ui.workspace

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.adong.adchat.data.WorkVersion
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.markdown.InlinePiece
import com.adong.adchat.ui.markdown.splitInlineImages
import com.adong.adchat.ui.screens.StructuredMessageText
import com.adong.adchat.ui.theme.*

@Composable
internal fun WorkWriter(workspace: WorkspaceViewModel, detail: WorkDetail, onBack: () -> Unit) {
    // Retain the final text during the exit animation. Large drafts never enter the Activity bundle.
    var frozen by remember { mutableStateOf(workspace.draft ?: detail.version) }
    val draft = workspace.draft?.takeIf { workspace.detail?.entry?.id == detail.entry.id } ?: frozen
    SideEffect { frozen = draft }
    val focus = LocalFocusManager.current
    var preview by rememberSaveable(detail.entry.id) { mutableStateOf(false) }
    var field by remember { mutableStateOf(TextFieldValue(draft.text, TextRange(draft.text.length))) }
    val editable = !workspace.busy && workspace.draft != null
    val canSave = editable && draft.title.isNotBlank() && draft.text.isNotBlank() && draft != detail.version &&
        draft.text.length <= 400_000 && draft.title.length <= 512
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { workspace.flushWriting() }
    DisposableEffect(workspace) { onDispose { workspace.flushWriting() } }
    Column(Modifier.fillMaxSize()) {
        DetailHeader(if (detail.entry.image != null) "编辑图片说明" else "写文稿", onBack) {
            AsterIconButton(
                if (preview) Icons.Rounded.Edit else Icons.Rounded.Visibility,
                if (preview) "返回编辑" else "预览文稿",
                { focus.clearFocus(); preview = !preview }, enabled = draft.text.isNotBlank()
            )
            AsterPillButton("保存版本", { workspace.saveRevision(draft) }, primary = true,
                compact = true, enabled = canSave)
        }
        Column(Modifier.weight(1f).align(Alignment.CenterHorizontally).widthIn(max = 760.dp)
            .fillMaxWidth().padding(horizontal = 22.dp)) {
            AsterScene(preview, "work-preview", Modifier.weight(1f).fillMaxWidth()) { reading ->
                if (reading) {
                    WritingPreview(draft, detail.entry.editableMime == "text/markdown")
                } else {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        BasicTextField(
                            value = draft.title,
                            onValueChange = { title -> workspace.editWriting(draft.copy(title = title)) },
                            modifier = Modifier.fillMaxWidth().testTag("work-title").semantics { contentDescription = "作品标题" },
                            singleLine = true, enabled = editable, cursorBrush = SolidColor(AccentInk),
                            textStyle = MaterialTheme.typography.headlineSmall.copy(color = Ink),
                            decorationBox = { editor ->
                                Box(Modifier.heightIn(min = 52.dp), contentAlignment = Alignment.CenterStart) {
                                    if (draft.title.isEmpty()) Text("作品标题", color = MutedInk, style = MaterialTheme.typography.headlineSmall)
                                    editor()
                                }
                            }
                        )
                        HorizontalDivider(color = Hairline)
                        BasicTextField(
                            value = field,
                            onValueChange = { input ->
                                if (input.text != field.text) workspace.editWriting((workspace.draft ?: draft).copy(text = input.text))
                                field = input
                            },
                            modifier = Modifier.fillMaxWidth().weight(1f).testTag("work-body").semantics { contentDescription = "文稿正文" },
                            enabled = editable, cursorBrush = SolidColor(AccentInk),
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink),
                            decorationBox = { editor ->
                                Box(Modifier.fillMaxSize()) {
                                    if (field.text.isEmpty()) Text("开始写作…", color = MutedInk, style = MaterialTheme.typography.bodyLarge)
                                    editor()
                                }
                            }
                        )
                    }
                }
            }
            HorizontalDivider(color = Hairline)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                val warning = when {
                    draft.title.length > 512 -> "标题最多 512 字符"
                    draft.text.length > 400_000 -> "超过 40 万字符，请拆分保存"
                    else -> null
                }
                val status = warning ?: workspace.draftStatus.label
                val failed = workspace.draftStatus == DraftState.Error && warning == null
                AsterScene(status, "work-draft-status", Modifier.weight(1f)) { value ->
                    val saved = value == DraftState.Stored.label
                    val retry = value == DraftState.Error.label
                    val (stateIcon, tone) = when (value) {
                        DraftState.Stored.label -> Icons.Rounded.CheckCircle to MutedInk
                        DraftState.Pending.label -> Icons.Rounded.Schedule to MutedInk
                        DraftState.Local.label -> Icons.Rounded.Description to MutedInk
                        DraftState.Error.label -> Icons.Rounded.Refresh to Danger
                        else -> Icons.Rounded.Info to Danger
                    }
                    Row(Modifier.fillMaxWidth()
                        .then(if (failed && retry) Modifier.clickable(onClick = workspace::retryWriting) else Modifier)
                        .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(stateIcon, null, Modifier.size(16.dp), tint = if (saved) Sage else tone)
                        Text(value, color = tone, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Text("${draft.text.length} 字符", color = MutedInk, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun WritingPreview(draft: WorkVersion, markdown: Boolean) {
    val formatted = remember(draft.text, markdown) {
        markdown && draft.text.length <= 32_000 && splitInlineImages(draft.text).all { it is InlinePiece.Prose }
    }
    val pieces = remember(draft.text, formatted) { if (formatted) emptyList() else draft.text.chunked(6_000) }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(vertical = 16.dp)) {
        item { Text(draft.title.ifBlank { "未命名文稿" }, style = MaterialTheme.typography.headlineMedium, color = Ink) }
        if (formatted) item {
            StructuredMessageText(draft.text, streaming = false, error = false, htmlScriptsAllowed = false)
        } else items(pieces.size) { index ->
            SelectionContainer { Text(pieces[index], style = MaterialTheme.typography.bodyLarge, color = Ink) }
        }
    }
}
