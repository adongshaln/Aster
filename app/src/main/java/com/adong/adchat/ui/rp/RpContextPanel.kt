package com.adong.adchat.ui.rp

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.ContextTokenEstimate
import com.adong.adchat.data.NarrativeStylePackCatalog
import com.adong.adchat.data.PromptInjectionPreset
import com.adong.adchat.data.rp.RpSession
import com.adong.adchat.data.rp.prompt.RpPromptStats
import com.adong.adchat.ui.theme.*

/** No prompt text, no rerolling the world scan, no generation when the panel opens. */
internal data class RpContextSummary(
    val stats: RpPromptStats,
    val model: String,
    val estimatedTokens: Long,
    val budget: Int?,
    val injectionCount: Int
)

internal fun rpStyleTokens(preset: PromptInjectionPreset?): Int {
    val style = preset?.entries?.firstOrNull {
        it.id == NarrativeStylePackCatalog.ENTRY_ID && it.enabled && it.content.isNotBlank()
    } ?: return 0
    return ContextTokenEstimate.text(style.content) + 1
}

/** Undo only the optimistic floor belonging to this send, never newer edits or a different session. */
internal data class RpPendingInput(val before: RpSession, val raw: String) {
    fun restore(current: RpSession, submitted: RpSession, draft: String): Pair<RpSession, String>? {
        if (before.id != current.id || submitted.id != current.id || current.messages != submitted.messages ||
            submitted.messages.lastOrNull()?.isUser != true) return null
        val restoredDraft = if (draft.isEmpty() || draft == raw) raw else raw + "\n" + draft
        return current.copy(
            messages = before.messages, timedWorldInfo = before.timedWorldInfo, tainted = before.tainted
        ) to restoredDraft
    }
}

@Composable
internal fun RpContextPanel(summary: RpContextSummary?) {
    var expanded by remember { mutableStateOf(false) }
    val motion = LocalAsterMotionEnabled.current
    val angle by animateFloatAsState(
        if (expanded) 180f else 0f,
        animationSpec = AsterSpring.motion(motion) { AsterSpring.snappy() },
        label = "rp-context-chevron"
    )
    Surface(color = SurfaceInset, shape = AsterShape.control, modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                Modifier.fillMaxWidth().testTag("rp-context")
                    .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
                    .clickable { expanded = !expanded }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("本轮上下文", color = Ink, style = MaterialTheme.typography.titleSmall)
                    val caption = if (summary == null) "尚无本次会话的请求记录" else {
                        val limit = summary.budget?.let { " / $it" }.orEmpty()
                        "约 " + summary.estimatedTokens + limit + " Token · 命中 " +
                            summary.stats.activatedEntries.size + " 条世界书"
                    }
                    Text(caption, color = MutedInk, style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.Rounded.ExpandMore, null, Modifier.rotate(angle), tint = AccentInk)
            }
            AnimatedVisibility(
                visible = expanded,
                enter = if (motion) expandVertically(AsterSpring.spatial()) + fadeIn(AsterSpring.editorial()) else EnterTransition.None,
                exit = if (motion) shrinkVertically(AsterSpring.snappy()) + fadeOut(AsterSpring.fadeOutSpec()) else ExitTransition.None
            ) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = Hairline)
                    if (summary == null) {
                        Text("生成后可查看最近一次请求所用的预设、历史和世界书。查看此处不会调用模型。",
                            color = MutedInk, style = MaterialTheme.typography.bodySmall)
                    } else {
                        val s = summary.stats
                        ContextLine("生成模型", summary.model)
                        ContextLine("角色与身份", s.character.ifBlank { "未命名角色" } + " · " + s.persona)
                        ContextLine("酒馆预设", s.preset ?: "内置默认")
                        ContextLine("历史消息", "保留 " + s.keptMessages + " 条 · 裁剪 " + s.omittedMessages + " 条")
                        ContextLine("剧情记忆", if (s.includedSummary) "摘要覆盖 " + s.summarizedMessages + " 条" else "本轮未使用")
                        ContextLine("作者注释", if (s.includedNote) "已加入" else "本轮未使用")
                        ContextLine("示例对话", "使用 " + s.exampleBlocks + " 组")
                        if (summary.injectionCount > 0) ContextLine("附加设定", "启用 " + summary.injectionCount + " 项")
                        if (s.activatedEntries.isNotEmpty()) {
                            Text("世界书命中", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                            Text(s.activatedEntries.joinToString("、"), color = Ink, style = MaterialTheme.typography.bodySmall)
                        }
                        if (s.skippedEntries > 0) {
                            Text("另有 " + s.skippedEntries + " 条世界书因预算不足而略过。", color = AccentInk,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Text("仅显示最近一次请求的组装记录。Token 为本地估算，含请求预留。裁剪不会删除存档。",
                            color = MutedInk, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextLine(title: String, detail: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, modifier = Modifier.weight(.37f), style = MaterialTheme.typography.bodySmall, color = MutedInk)
        Text(detail, modifier = Modifier.weight(.63f), style = MaterialTheme.typography.bodySmall, color = Ink)
    }
}
