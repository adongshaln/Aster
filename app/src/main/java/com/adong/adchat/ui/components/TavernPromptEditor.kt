package com.adong.adchat.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.adong.adchat.data.MAX_TAVERN_PROMPT_CHARS
import com.adong.adchat.data.TavernPromptSetting
import com.adong.adchat.ui.theme.*

@Composable
internal fun TavernPromptEditor(prompt: TavernPromptSetting, busy: Boolean, error: String?,
                                onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val motionEnabled = LocalAsterMotionEnabled.current
    var draft by rememberSaveable(prompt.identifier) { mutableStateOf(prompt.content) }
    var discard by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var entered by remember { mutableStateOf(!motionEnabled) }
    LaunchedEffect(Unit) { entered = true }
    val alphaAnim by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = if (motionEnabled) AsterSpring.editorial() else snap(),
        label = "tavern-prompt-editor-alpha"
    )
    val dirty = draft != prompt.content
    val tooLong = draft.length > MAX_TAVERN_PROMPT_CHARS
    val close = {
        if (!busy && !saving) {
            if (draft != prompt.content) discard = true else onDismiss()
        }
    }
    LaunchedEffect(saving, busy, prompt.content, error) {
        if (saving && !busy) {
            saving = false
            if (prompt.content == draft) onDismiss()
            else saveError = error ?: "内容未保存，请重试"
        }
    }
    Dialog(onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(
            color = Canvas,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (motionEnabled) alphaAnim else 1f }
        ) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsterIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "关闭条目编辑",
                        onClick = close,
                        enabled = !busy && !saving,
                        tint = MutedInk
                    )
                    Text("编辑条目", Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleMedium, color = Ink)
                    AsterPillButton(
                        text = if (saving || busy) "保存中…" else "保存",
                        primary = true,
                        compact = true,
                        enabled = dirty && !tooLong && !busy && !saving,
                        onClick = { saving = true; saveError = null; onSave(draft) }
                    )
                    Spacer(Modifier.width(4.dp))
                }
                HorizontalDivider(color = Hairline.copy(alpha = 0.7f))
                Spacer(Modifier.height(14.dp))
                Text(
                    prompt.name,
                    Modifier.padding(horizontal = 20.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = Ink,
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    "${prompt.role.uppercase()} · ${if (prompt.enabled) "已启用" else "已停用"} · ${if (prompt.contentModified) "内容已修改" else "原始内容"}",
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    color = MutedInk,
                    style = MaterialTheme.typography.labelMedium
                )
                AsterTextField(
                    value = draft,
                    onValueChange = { draft = it; saveError = null },
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp).testTag("tavern-prompt-content"),
                    label = "条目内容",
                    enabled = !busy && !saving,
                    isError = tooLong,
                    singleLine = false,
                    containerColor = Surface
                )
                val message = if (tooLong) "最多 $MAX_TAVERN_PROMPT_CHARS 个字符" else saveError
                if (message != null) {
                    Text(
                        message,
                        Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                        color = Danger,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsterPillButton(
                        text = "恢复原始内容",
                        compact = true,
                        enabled = draft != prompt.defaultContent && !busy && !saving,
                        onClick = { draft = prompt.defaultContent; saveError = null }
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${draft.length} / $MAX_TAVERN_PROMPT_CHARS",
                        color = if (tooLong) Danger else MutedInk,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Text(
                    "保存后用于后续请求；编辑停用条目不会自动启用。",
                    Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp),
                    color = MutedInk,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
    if (discard) {
        AdConfirmDialog(
            title = "放弃未保存的修改？",
            message = "返回后，本次编辑的内容将丢失。",
            confirmLabel = "放弃修改",
            dismissLabel = "继续编辑",
            icon = Icons.AutoMirrored.Rounded.Undo,
            destructive = true,
            onConfirm = { discard = false; onDismiss() },
            onDismiss = { discard = false }
        )
    }
}
