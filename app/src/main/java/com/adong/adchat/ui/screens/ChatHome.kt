package com.adong.adchat.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.Conversation
import com.adong.adchat.ui.components.*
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
    Column(
        Modifier.fillMaxWidth().asterGlass(AsterShape.card)
            .then(if (LocalAsterGlass.current == null) Modifier.border(1.dp, Hairline, AsterShape.card) else Modifier).padding(6.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HomeLink(Icons.Rounded.FolderOpen, "查看项目", onProjects, Modifier.weight(1f))
            HomeLink(Icons.Rounded.CollectionsBookmark, "引用作品", onLibrary, Modifier.weight(1f))
        }
        if (onWrite != null && onCards != null && projectName == null) {
            HorizontalDivider(Modifier.padding(horizontal = 10.dp), color = Hairline)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HomeLink(Icons.Rounded.EditNote, "写文稿", onWrite, Modifier.weight(1f))
                HomeLink(Icons.Rounded.TheaterComedy, "角色库", onCards, Modifier.weight(1f))
            }
        }
    }
    if (recent != null && projectName == null) {
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().clip(AsterShape.control)
            .clickable(role = Role.Button, onClick = rememberAsterClick({ onContinue(recent.id) }))
            .padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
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
    val touch = remember { MutableInteractionSource() }
    Row(modifier.heightIn(min = 50.dp).clip(AsterShape.control)
        .clickable(interactionSource = touch, indication = LocalIndication.current,
            role = Role.Button, onClick = rememberAsterClick(onClick))
        .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp).appleSpringPressable(
            pressedScale = .85f, interactionSource = touch), tint = AccentInk)
        Text(label, color = Ink, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeStart(
    connect: () -> Unit, write: (() -> Unit)?, cards: (() -> Unit)?, library: (() -> Unit)?, compact: Boolean
) {
    var guide by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().testTag("home-start")) {
        Spacer(Modifier.height(20.dp))
        FlowRow(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AsterPillButton("连接第一个模型", connect, primary = true, icon = Icons.Rounded.AddLink)
            AsterIconButton(Icons.AutoMirrored.Rounded.HelpOutline, "如何连接模型", { guide = true }, tint = MutedInk)
        }
        AsterReveal(!compact && write != null && cards != null, label = "offline-tools") {
            Column(Modifier.fillMaxWidth().padding(top = 22.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("在本机开始", style = MaterialTheme.typography.labelLarge, color = MutedInk,
                        modifier = Modifier.weight(1f).semantics { heading() })
                    if (library != null) TextButton(onClick = library) {
                        Text("作品库", style = MaterialTheme.typography.labelLarge, color = AccentInk)
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(16.dp), tint = AccentInk)
                    }
                }
                if (write != null && cards != null) LocalStarters(write, cards)
            }
        }
    }
    if (guide) AsterOptionsSheet("如何连接模型", "Aster 使用你选择的模型服务。",
        onDismiss = { guide = false }, headerIcon = Icons.Rounded.AddLink) {
        listOf("选择服务" to "使用自己的 API Key，或填写自建服务的地址。模型服务可能会单独计费。",
            "同步或手填模型" to "测试连接会向你选择的服务请求模型列表。若服务未提供列表，直接填写模型 ID。",
            "确认后再发送" to "连接完成后，聊天草稿仍会保留。发送时，所选服务会收到提问、相关上下文和你附加的资料。"
        ).forEachIndexed { index, (title, detail) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(30.dp).background(AccentSoft, AsterShape.pill), contentAlignment = Alignment.Center) {
                    Text((index + 1).toString(), color = OnAccentSoft, style = MaterialTheme.typography.labelLarge)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = Ink)
                    Text(detail, style = MaterialTheme.typography.bodyMedium, color = MutedInk)
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        AsterPillButton("开始连接", rememberSheetAction { guide = false; connect() }, primary = true, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun LocalStarters(write: () -> Unit, cards: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val paired = showPairedStarters(maxWidth.value, LocalDensity.current.fontScale)
        if (paired) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LocalStarter(true, write, Modifier.weight(1f).fillMaxHeight(), paired = true)
                LocalStarter(false, cards, Modifier.weight(1f).fillMaxHeight(), paired = true)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LocalStarter(true, write, Modifier.fillMaxWidth(), paired = false)
                LocalStarter(false, cards, Modifier.fillMaxWidth(), paired = false)
            }
        }
    }
}

internal fun showPairedStarters(widthDp: Float, fontScale: Float) =
    widthDp >= 300f * fontScale.coerceAtLeast(1f)

@Composable
private fun LocalStarter(writing: Boolean, launch: () -> Unit, modifier: Modifier, paired: Boolean) {
    val motion = LocalAsterMotionEnabled.current
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val advance by animateFloatAsState(if (pressed && motion) 1f else 0f,
        animationSpec = AsterSpring.motion(motion) { AsterSpring.jelly() }, label = "home-start-arrow")
    val ink = if (writing) OnAccentSoft else OnSageSoft
    val surface = modifier.appleSpringPressable(pressedScale = .976f, interactionSource = touch)
        .asterGlass(AsterShape.card).clip(AsterShape.card)
        .then(if (LocalAsterGlass.current == null) Modifier.border(1.dp, Hairline, AsterShape.card) else Modifier)
        .clickable(interactionSource = touch, indication = LocalIndication.current,
            role = Role.Button, onClick = rememberAsterClick(launch))
        .padding(16.dp)
    val badge: @Composable () -> Unit = {
        Box(Modifier.size(40.dp).background(if (writing) AccentSoft else SageSoft, AsterShape.control),
            contentAlignment = Alignment.Center) {
            Icon(if (writing) Icons.Rounded.EditNote else Icons.Rounded.TheaterComedy,
                null, Modifier.size(23.dp), tint = ink)
        }
    }
    val copy: @Composable () -> Unit = {
        Text(if (writing) "写一份文稿" else "打开角色库", style = MaterialTheme.typography.titleMedium, color = Ink)
        Spacer(Modifier.height(4.dp))
        Text(if (writing) "草稿自动保存" else "导入、创作与试读",
            style = MaterialTheme.typography.bodySmall, color = MutedInk)
    }
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val arrow: @Composable () -> Unit = {
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(19.dp).graphicsLayer {
            translationX = 3.dp.toPx() * advance * direction
        }, tint = MutedInk)
    }
    if (paired) {
        Column(surface) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) { badge(); arrow() }
            Spacer(Modifier.height(14.dp))
            copy()
        }
    } else {
        Row(surface, horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            badge()
            Column(Modifier.weight(1f)) { copy() }
            arrow()
        }
    }
}
