package com.adong.adchat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.adong.adchat.data.ChatMessage
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*

/** A reading layer keeps the original list, draft and active generation mounted underneath. */
@Composable
internal fun ReplyReader(
    message: ChatMessage,
    onDismiss: () -> Unit,
    onQuote: () -> Unit,
    onSave: (() -> Unit)?
) {
    var zoom by rememberSaveable { mutableIntStateOf(0) }
    val scroll = rememberScrollState()
    Dialog(onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Canvas).safeDrawingPadding(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 740.dp).fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AsterIconButton(Icons.Rounded.Close, "退出沉浸阅读", onDismiss)
                Text("沉浸阅读", Modifier.weight(1f).padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium, color = Ink)
                AsterIconButton(Icons.Rounded.TextDecrease, "缩小字号", { zoom-- }, enabled = zoom > -1)
                AsterIconButton(Icons.Rounded.TextIncrease, "放大字号", { zoom++ }, enabled = zoom < 3)
            }
            LinearProgressIndicator(
                progress = { if (scroll.maxValue > 0) (scroll.value.toFloat() / scroll.maxValue).coerceIn(0f, 1f) else 1f },
                modifier = Modifier.widthIn(max = 740.dp).fillMaxWidth().height(2.dp),
                color = Accent, trackColor = Hairline)
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().weight(1f)
                .verticalScroll(scroll).padding(horizontal = 23.dp, vertical = 24.dp)) {
                val base = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density, base.fontScale * (1f + zoom * .12f)),
                    LocalMessageCitations provides message.citations
                ) {
                    StructuredMessageText(message.content, streaming = false, error = false, htmlScriptsAllowed = false)
                    if (message.citations.isNotEmpty()) CitationPanel(message.citations)
                }
            }
            HorizontalDivider(Modifier.widthIn(max = 740.dp), color = Hairline)
            Row(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                ConversationCopyAction(message.content)
                if (onSave != null) ConversationMessageAction(Icons.Rounded.BookmarkAdd, "存为作品", onSave)
                Spacer(Modifier.weight(1f))
                AsterPillButton("引用追问", onQuote, compact = true, icon = Icons.Rounded.FormatQuote)
            }
        }
    }
}
