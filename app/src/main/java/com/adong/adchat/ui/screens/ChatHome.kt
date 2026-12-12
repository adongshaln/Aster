package com.adong.adchat.ui.screens

import androidx.compose.foundation.clickable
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
    onProjects: () -> Unit, onLibrary: () -> Unit, onContinue: (String) -> Unit
) {
    HorizontalDivider(color = Hairline)
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("查看项目" to Icons.Rounded.FolderOpen, "引用作品" to Icons.Rounded.CollectionsBookmark)
            .forEachIndexed { index, (label, icon) ->
                Row(Modifier.weight(1f).heightIn(min = 52.dp).clip(AsterShape.control)
                    .clickable(onClick = rememberAsterClick(if (index == 0) onProjects else onLibrary))
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, Modifier.size(19.dp), tint = AccentInk)
                    Text(label, color = Ink, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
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
