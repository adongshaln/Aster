package com.adong.adchat.ui.screens

import com.adong.adchat.ui.components.asterFlowBorder

import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.adong.adchat.BuildConfig
import com.adong.adchat.ui.components.AsterOptionsSheet
import com.adong.adchat.ui.components.AsterPrimaryButton
import com.adong.adchat.ui.components.AsterProgressBar
import com.adong.adchat.ui.components.AsterSwitch
import com.adong.adchat.ui.theme.*
import com.adong.adchat.update.UpdateActions
import com.adong.adchat.update.UpdatePhase
import com.adong.adchat.update.UpdateState
import java.util.Date

/** Keep the settings directory stable during byte-by-byte progress changes. */
internal fun updateSettingsSummary(state: UpdateState): String {
    val label = when {
        !state.supported -> "版本说明"
        state.phase == UpdatePhase.Current -> "已是最新版本"
        state.phase == UpdatePhase.Checking -> "正在检查"
        state.phase == UpdatePhase.Downloading -> "正在下载"
        state.phase == UpdatePhase.Paused -> "下载已暂停"
        state.phase == UpdatePhase.Verifying -> "正在验证"
        state.phase == UpdatePhase.Ready || state.phase == UpdatePhase.Permission -> "可安装更新"
        state.phase == UpdatePhase.Installing -> "等待系统安装"
        state.phase == UpdatePhase.Incompatible -> "新版本与设备不兼容"
        state.phase == UpdatePhase.Failed -> "更新遇到问题"
        state.badge || state.phase == UpdatePhase.Available -> "有新版本"
        state.showWhatsNew -> "查看新特性"
        else -> "检查更新"
    }
    return "Aster ${BuildConfig.VERSION_NAME} · $label"
}

@Composable
internal fun UpdateSheet(updater: UpdateActions, busy: Boolean) {
    val state = updater.state
    val phase = state.phase
    val release = state.release?.takeIf { state.supported }
    val installationBlocked = busy && (phase == UpdatePhase.Ready || phase == UpdatePhase.Permission)
    val context = LocalContext.current
    val lastCheck = remember(context, state.lastCheckedAt) {
        if (state.lastCheckedAt <= 0) "尚未检查更新"
        else {
            val date = Date(state.lastCheckedAt)
            "上次检查  ${DateFormat.getMediumDateFormat(context).format(date)} ${DateFormat.getTimeFormat(context).format(date)}"
        }
    }
    AsterOptionsSheet(
        title = "软件更新",
        subtitle = "当前版本  Aster ${BuildConfig.VERSION_NAME}",
        onDismiss = updater::dismiss
    ) {
        Column(
            Modifier.fillMaxWidth().testTag("update-sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            UpdateStatus(state, installationBlocked)
            if (state.supported) {
                UpdateControls(updater, state, installationBlocked)
                Text(lastCheck, style = MaterialTheme.typography.bodySmall, color = MutedInk,
                    modifier = Modifier.testTag("update-last-check"))
            }
            if (release != null && phase != UpdatePhase.Current && release.notes.isNotBlank()) {
                Notes("版本 ${release.versionName} 的更新内容", release.notes, "update-notes", true)
            }
            if (state.currentNotes.isNotBlank()) {
                Notes("本版新特性", state.currentNotes, "update-whats-new", state.showWhatsNew || !state.supported)
            }
            if (state.supported) {
                HorizontalDivider(color = Hairline)
                UpdatePreference(
                    title = "自动检查更新",
                    description = "每天最多自动检查一次。",
                    checked = state.autoCheck, tag = "update-auto-check",
                    onChange = updater::setAutoCheck
                )
                UpdatePreference(
                    title = "仅在 Wi-Fi 下自动下载",
                    description = if (!state.autoCheck) "先开启自动检查更新。"
                        else "仅使用非计费 Wi-Fi，下载后由你确认安装。",
                    checked = state.autoCheck && state.wifiAutoDownload, enabled = state.autoCheck,
                    tag = "update-wifi", onChange = updater::setWifiAutoDownload
                )
            }
            HorizontalDivider(color = Hairline)
            Row(
                Modifier.fillMaxWidth().testTag("update-releases").clip(AsterShape.control)
                    .clickable(role = Role.Button, onClick = updater::openReleases)
                    .heightIn(min = 48.dp).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("在 GitHub 查看发布日志", color = AccentInk, modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium)
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(19.dp), tint = AccentInk)
            }
        }
    }
}

@Composable
private fun UpdateStatus(state: UpdateState, installationBlocked: Boolean) {
    val phase = state.phase
    val release = state.release
    val context = LocalContext.current
    val title = if (!state.supported) "此版本不支持应用内更新" else when (phase) {
        UpdatePhase.Idle -> "获取 Aster 正式版更新"
        UpdatePhase.Checking -> "正在检查更新"
        UpdatePhase.Current -> "已是最新版本"
        UpdatePhase.Available -> "发现新版本"
        UpdatePhase.Downloading -> "正在下载更新"
        UpdatePhase.Paused -> "下载已暂停"
        UpdatePhase.Verifying -> "正在验证安装包"
        UpdatePhase.Ready -> "更新已就绪"
        UpdatePhase.Permission -> "需要安装权限"
        UpdatePhase.Installing -> "等待系统安装"
        UpdatePhase.Failed -> "更新遇到问题"
        UpdatePhase.Incompatible -> "设备不兼容"
    }
    val icon = when {
        !state.supported -> Icons.Rounded.Info
        phase == UpdatePhase.Failed || phase == UpdatePhase.Incompatible -> Icons.Rounded.ErrorOutline
        phase == UpdatePhase.Permission -> Icons.Rounded.Lock
        phase == UpdatePhase.Current || phase == UpdatePhase.Ready -> Icons.Rounded.CheckCircleOutline
        phase == UpdatePhase.Paused -> Icons.Rounded.Pause
        else -> Icons.Rounded.SystemUpdate
    }
    val failed = phase == UpdatePhase.Failed && state.supported
    val transferring = phase == UpdatePhase.Downloading || phase == UpdatePhase.Paused
    val bytes = release?.apkBytes?.takeIf { it > 0L }
    val size = bytes?.let { Formatter.formatShortFileSize(context, it) }
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(42.dp).background(if (failed) DangerSoft else AccentSoft, CircleShape)
            .asterFlowBorder(phase == UpdatePhase.Checking || phase == UpdatePhase.Verifying ||
                phase == UpdatePhase.Installing || phase == UpdatePhase.Downloading, CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(23.dp), tint = if (failed) Danger else AccentInk)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Ink,
                modifier = Modifier.testTag("update-status").semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                })
            if (state.supported && release != null && phase != UpdatePhase.Current && phase != UpdatePhase.Checking) {
                Text(listOfNotNull("Aster ${release.versionName}", size.takeUnless { transferring }).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = MutedInk)
            }
        }
    }
    if (!state.supported) {
        Text("预览版或非正式签名的版本可在 GitHub 查看发布记录。", color = MutedInk,
            style = MaterialTheme.typography.bodyMedium)
        return
    }
    if (transferring) {
        val done = Formatter.formatShortFileSize(context, state.bytes.coerceIn(0L, bytes ?: Long.MAX_VALUE))
        AsterProgressBar(Modifier.testTag("update-progress"), state.progress.takeIf { bytes != null })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (size != null) "$done / $size" else done, modifier = Modifier.weight(1f),
                color = MutedInk, style = MaterialTheme.typography.labelMedium)
            if (bytes != null) Text("${(state.progress * 100).toInt()}%", color = Ink,
                style = MaterialTheme.typography.labelLarge)
        }
    } else if (phase == UpdatePhase.Checking || phase == UpdatePhase.Verifying || phase == UpdatePhase.Installing) {
        AsterProgressBar(Modifier.testTag("update-progress"))
    }
    val hint = when {
        installationBlocked -> "还有任务在进行。请等任务完成后再安装，以免中断。"
        phase == UpdatePhase.Permission -> "请在系统设置中允许 Aster 安装应用。返回后，在系统安装界面确认更新。"
        else -> null
    }
    if (hint != null) Text(hint, color = AccentInk, style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.testTag(if (installationBlocked) "update-busy" else "update-permission-hint"))
    state.message?.takeIf { it.isNotBlank() && it != title && it != hint }?.let { message ->
        Text(message, color = if (failed) Danger else MutedInk, style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateControls(updater: UpdateActions, state: UpdateState, installationBlocked: Boolean) {
    val phase = state.phase
    @Composable
    fun PrimaryAction(text: String, tag: String, enabled: Boolean = true, action: () -> Unit) {
        AsterPrimaryButton(text, action, Modifier.fillMaxWidth().testTag("update-$tag"), enabled = enabled)
    }
    when (phase) {
        UpdatePhase.Idle, UpdatePhase.Current, UpdatePhase.Incompatible ->
            PrimaryAction("检查更新", "check", action = updater::check)
        UpdatePhase.Available -> PrimaryAction("下载更新", "download", action = updater::download)
        UpdatePhase.Downloading -> PrimaryAction("暂停下载", "pause", action = updater::pause)
        UpdatePhase.Paused -> PrimaryAction("继续下载", "resume", action = updater::download)
        UpdatePhase.Ready -> PrimaryAction("安装更新", "install", !installationBlocked, updater::install)
        UpdatePhase.Permission -> PrimaryAction("前往系统设置", "permission", !installationBlocked, updater::install)
        UpdatePhase.Failed -> PrimaryAction("重试", "retry", action = updater::retry)
        UpdatePhase.Checking, UpdatePhase.Verifying, UpdatePhase.Installing -> Unit
    }
    if (phase == UpdatePhase.Failed || phase == UpdatePhase.Available || phase == UpdatePhase.Paused ||
        phase == UpdatePhase.Ready || phase == UpdatePhase.Permission) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            if (phase == UpdatePhase.Failed || phase == UpdatePhase.Available) {
                TextButton(onClick = updater::check, modifier = Modifier.testTag("update-check")) {
                    Text("重新检查", color = AccentInk)
                }
            }
            if (state.release != null) {
                TextButton(onClick = updater::skip, modifier = Modifier.testTag("update-skip")) {
                    Text("跳过此版本", color = MutedInk)
                }
                TextButton(onClick = updater::remindLater, modifier = Modifier.testTag("update-later")) {
                    Text("稍后提醒", color = AccentInk)
                }
            }
        }
    }
}

/** Release notes are plain text. Only the dedicated GitHub action opens an external page. */
@Composable
internal fun Notes(title: String, body: String, tag: String, initiallyOpen: Boolean) {
    var open by rememberSaveable(tag, title) { mutableStateOf(initiallyOpen) }
    val motion = LocalAsterMotionEnabled.current
    val turn by animateFloatAsState(
        if (open) 180f else 0f,
        animationSpec = AsterSpring.motion(motion) { AsterSpring.spatial() },
        label = "release-notes-chevron"
    )
    HorizontalDivider(color = Hairline)
    Column {
        Row(
            Modifier.fillMaxWidth().clip(AsterShape.control).testTag(tag)
                .clickable(role = Role.Button) { open = !open }
                .semantics { stateDescription = if (open) "已展开" else "已收起" }
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), color = Ink)
            Icon(Icons.Rounded.ExpandMore,
                null, Modifier.size(20.dp).graphicsLayer { rotationZ = turn }, tint = MutedInk)
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = open,
            modifier = Modifier.testTag("$tag-reveal"),
            enter = if (motion) expandVertically(AsterSpring.spatial(), expandFrom = Alignment.Top) +
                fadeIn(AsterSpring.editorial()) else EnterTransition.None,
            exit = if (motion) shrinkVertically(AsterSpring.snappy(), shrinkTowards = Alignment.Top) +
                fadeOut(AsterSpring.editorial()) else ExitTransition.None
        ) {
            SelectionContainer {
                Text(body.trim(), color = Ink, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 6.dp).testTag("$tag-content"))
            }
        }
    }
}

@Composable
private fun UpdatePreference(
    title: String, description: String, checked: Boolean, tag: String,
    enabled: Boolean = true, onChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clip(AsterShape.control).testTag(tag)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 60.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (enabled) Ink else MutedInk)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MutedInk)
        }
        AsterSwitch(checked, onChange, enabled = enabled, modifier = Modifier.clearAndSetSemantics { })
    }
}
