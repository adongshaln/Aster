package com.adong.adchat.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.TavernPresetConfiguration
import com.adong.adchat.data.TavernPromptSetting
import com.adong.adchat.data.TavernRegexSetting
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*

private enum class TavernConfigurationSection { Prompts, Regex }

private enum class TavernConfigurationFilter { All, Enabled, Disabled, Modified }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TavernPresetConfigurationSheet(
    configuration: TavernPresetConfiguration,
    regexEnabled: Boolean,
    busy: Boolean,
    error: String?,
    onPromptEnabled: (String, Boolean) -> Unit,
    onPromptContent: (String, String) -> Unit,
    onRegexScriptEnabled: (Int, Boolean) -> Unit,
    onRegexEnabled: (Boolean) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
    onDismiss: () -> Unit
) {
    var section by remember(configuration.id) { mutableStateOf(TavernConfigurationSection.Prompts) }
    var filter by remember(configuration.id, section) { mutableStateOf(TavernConfigurationFilter.All) }
    var query by remember(configuration.id, section) { mutableStateOf("") }
    var inspectedPrompt by remember(configuration.id) { mutableStateOf<TavernPromptSetting?>(null) }
    var inspectedRegex by remember { mutableStateOf<TavernRegexSetting?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    val needle = query.trim()
    val visiblePrompts = remember(configuration.prompts, needle, filter) {
        configuration.prompts.filter { prompt ->
            (needle.isBlank() || prompt.name.contains(needle, ignoreCase = true) ||
                prompt.identifier.contains(needle, ignoreCase = true) || prompt.content.contains(needle, ignoreCase = true)) &&
                filter.matches(prompt.enabled, prompt.modified)
        }
    }
    val visibleRegex = remember(configuration.regexScripts, needle, filter) {
        configuration.regexScripts.filter { script ->
            (needle.isBlank() || script.name.contains(needle, ignoreCase = true) ||
                script.findRegex.contains(needle, ignoreCase = true)) &&
                filter.matches(script.enabled, script.modified)
        }
    }
    val maximumHeight = LocalConfiguration.current.screenHeightDp.dp * .93f
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Canvas,
        dragHandle = { BottomSheetDefaults.DragHandle(width = 42.dp, color = Hairline) }
    ) {
        Column(
            Modifier.fillMaxWidth().height(maximumHeight).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    colors = IconButtonDefaults.iconButtonColors(containerColor = Surface, contentColor = MutedInk)
                ) { Icon(Icons.Rounded.ArrowBack, "返回预设列表") }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(configuration.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("提示词与正则配置", color = MutedInk, style = MaterialTheme.typography.bodyMedium)
                }
                IconButton(
                    onClick = onDismiss,
                    colors = IconButtonDefaults.iconButtonColors(containerColor = Surface, contentColor = MutedInk)
                ) { Icon(Icons.Rounded.Close, "关闭") }
            }

            Surface(color = Surface, shape = RoundedCornerShape(17.dp), border = BorderStroke(1.dp, Hairline)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "提示词 ${configuration.enabledPromptCount}/${configuration.prompts.size} · 正则 ${configuration.enabledRegexCount}/${configuration.regexScripts.size}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            if (configuration.modifiedCount == 0) "正在使用文件内的默认启用与停用状态"
                            else "已修改 ${configuration.modifiedCount} 项；未修改项仍跟随文件默认值",
                            color = MutedInk,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (configuration.modifiedCount > 0) TextButton(onClick = { confirmReset = true }, enabled = !busy) {
                        Icon(Icons.Rounded.Restore, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("恢复默认")
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = section == TavernConfigurationSection.Prompts,
                    onClick = { section = TavernConfigurationSection.Prompts },
                    label = { Text("提示词 ${configuration.prompts.size}") },
                    leadingIcon = { Icon(Icons.Rounded.Notes, null, Modifier.size(17.dp)) }
                )
                FilterChip(
                    selected = section == TavernConfigurationSection.Regex,
                    onClick = { section = TavernConfigurationSection.Regex },
                    label = { Text("正则 ${configuration.regexScripts.size}") },
                    leadingIcon = { Icon(Icons.Rounded.Code, null, Modifier.size(17.dp)) }
                )
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = if (query.isBlank()) null else {{
                    IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "清空搜索") }
                }},
                placeholder = { Text(if (section == TavernConfigurationSection.Prompts) "搜索提示词名称或内容" else "搜索正则名称或表达式") },
                shape = RoundedCornerShape(15.dp),
                modifier = Modifier.fillMaxWidth()
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(
                    TavernConfigurationFilter.All to "全部",
                    TavernConfigurationFilter.Enabled to "已启用",
                    TavernConfigurationFilter.Disabled to "已停用",
                    TavernConfigurationFilter.Modified to "已修改"
                ).forEach { (value, label) ->
                    FilterChip(selected = filter == value, onClick = { filter = value }, label = { Text(label) })
                }
            }

            error?.let {
                Surface(color = DangerSoft, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(it, Modifier.padding(11.dp), color = Danger, style = MaterialTheme.typography.labelMedium)
                }
            }

            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                if (section == TavernConfigurationSection.Regex) {
                    item(key = "regex-master") {
                        AdToggleCard(
                            title = "执行预设正则",
                            subtitle = if (regexEnabled) "总开关已开启；下方逐条状态会生效" else "总开关已关闭；逐条选择会保留但暂不执行",
                            checked = regexEnabled,
                            onCheckedChange = onRegexEnabled,
                            enabled = !busy
                        )
                    }
                }
                if (section == TavernConfigurationSection.Prompts) {
                    items(visiblePrompts, key = { it.identifier }) { prompt ->
                        TavernPromptSettingRow(
                            setting = prompt,
                            enabled = !busy,
                            onInspect = { inspectedPrompt = prompt },
                            onEnabled = { onPromptEnabled(prompt.identifier, it) }
                        )
                    }
                    if (visiblePrompts.isEmpty()) item { TavernConfigurationEmptyState() }
                } else {
                    items(visibleRegex, key = { "${it.index}:${it.id}" }) { script ->
                        TavernRegexSettingRow(
                            setting = script,
                            enabled = !busy,
                            onInspect = { inspectedRegex = script },
                            onEnabled = { onRegexScriptEnabled(script.index, it) }
                        )
                    }
                    if (visibleRegex.isEmpty()) item { TavernConfigurationEmptyState() }
                }
            }
        }
    }

    inspectedPrompt?.let { selected ->
        val prompt = configuration.prompts.firstOrNull { it.identifier == selected.identifier } ?: return@let
        if (!prompt.marker) key(configuration.id, prompt.identifier) {
            com.adong.adchat.ui.components.TavernPromptEditor(prompt, busy, error,
                onSave = { onPromptContent(prompt.identifier, it) }, onDismiss = { inspectedPrompt = null })
        } else TavernTextPreviewDialog(
            title = prompt.name,
            meta = "${prompt.role.uppercase()} · ${if (prompt.defaultEnabled) "默认启用" else "默认停用"}${if (prompt.modified) " · 已修改" else ""}",
            sections = listOf("上下文占位标记" to "此项由对话历史或上下文资料填充，不作为普通提示词编辑。", "提示词内容" to prompt.content),
            onDismiss = { inspectedPrompt = null }
        )
    }
    inspectedRegex?.let { script ->
        TavernTextPreviewDialog(
            title = script.name,
            meta = "${script.scopeLabel()} · ${if (script.defaultEnabled) "默认启用" else "默认停用"}${if (script.modified) " · 已修改" else ""}",
            sections = listOf("查找表达式" to script.findRegex, "替换内容" to script.replaceString),
            onDismiss = { inspectedRegex = null }
        )
    }
    if (confirmReset) {
        AdConfirmDialog(
            title = "恢复预设默认？",
            message = "提示词内容、提示词和正则的逐项选择将恢复为文件默认值，已保存的内容修改也会被清除。全局正则开关不受影响。",
            confirmLabel = "恢复默认",
            dismissLabel = "取消",
            icon = Icons.Rounded.Restore,
            onConfirm = { onReset(); confirmReset = false },
            onDismiss = { confirmReset = false }
        )
    }
}

@Composable
private fun TavernPromptSettingRow(
    setting: TavernPromptSetting,
    enabled: Boolean,
    onInspect: () -> Unit,
    onEnabled: (Boolean) -> Unit
) {
    TavernSettingRow(
        title = setting.name,
        subtitle = buildString {
            append(setting.role.uppercase())
            if (setting.marker) append(" · 占位标记")
            append(if (setting.defaultEnabled) " · 默认启用" else " · 默认停用")
            if (setting.modified) append(" · 已修改")
            if (setting.contentModified) append(" · 内容已修改")
        },
        checked = setting.enabled,
        defaultEnabled = setting.defaultEnabled,
        enabled = enabled,
        onInspect = onInspect,
        onEnabled = onEnabled
    )
}

@Composable
private fun TavernRegexSettingRow(
    setting: TavernRegexSetting,
    enabled: Boolean,
    onInspect: () -> Unit,
    onEnabled: (Boolean) -> Unit
) {
    TavernSettingRow(
        title = setting.name,
        subtitle = "${setting.scopeLabel()}${setting.depthLabel()} · ${if (setting.defaultEnabled) "默认启用" else "默认停用"}${if (setting.modified) " · 已修改" else ""}",
        checked = setting.enabled,
        defaultEnabled = setting.defaultEnabled,
        enabled = enabled,
        onInspect = onInspect,
        onEnabled = onEnabled
    )
}

@Composable
private fun TavernSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    defaultEnabled: Boolean,
    enabled: Boolean,
    onInspect: () -> Unit,
    onEnabled: (Boolean) -> Unit
) {
    val modified = checked != defaultEnabled
    val container by animateColorAsState(
        if (modified) MaterialTheme.colorScheme.secondaryContainer else Surface,
        AsterSpring.editorial(), label = "tavern-setting-state"
    )
    Surface(
        color = container,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, if (modified) Accent.copy(alpha = .3f) else Hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.appleSpringPressable(pressedScale = .99f, enabled = enabled, enableHaptics = false)
                .clickable(enabled = enabled, onClick = onInspect).padding(start = 14.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Ink, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = MutedInk, style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.width(9.dp))
            Switch(checked = checked, onCheckedChange = onEnabled, enabled = enabled)
        }
    }
}

@Composable
private fun TavernConfigurationEmptyState() {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Rounded.SearchOff, null, tint = MutedInk)
        Spacer(Modifier.height(8.dp))
        Text("没有符合条件的项目", color = MutedInk, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun TavernTextPreviewDialog(
    title: String,
    meta: String,
    sections: List<Pair<String, String>>,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(meta, color = MutedInk, style = MaterialTheme.typography.labelSmall)
            }
        },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                sections.forEach { (label, value) ->
                    Text(label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                    SelectionContainer {
                        Text(
                            value.take(MAX_TAVERN_PREVIEW_CHARS).ifBlank { "（空）" },
                            color = Ink,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (value.length > MAX_TAVERN_PREVIEW_CHARS) {
                        Text("内容较长，此处仅预览前 $MAX_TAVERN_PREVIEW_CHARS 个字符。发送请求时仍使用完整内容。", color = MutedInk, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

private fun TavernConfigurationFilter.matches(enabled: Boolean, modified: Boolean): Boolean = when (this) {
    TavernConfigurationFilter.All -> true
    TavernConfigurationFilter.Enabled -> enabled
    TavernConfigurationFilter.Disabled -> !enabled
    TavernConfigurationFilter.Modified -> modified
}

private fun TavernRegexSetting.scopeLabel(): String = when {
    promptOnly && !markdownOnly -> "发送给模型"
    markdownOnly && !promptOnly -> "仅显示"
    else -> "请求与显示"
}

private fun TavernRegexSetting.depthLabel(): String {
    val roles = buildList {
        if (1 in placement) add("用户")
        if (2 in placement) add("助手")
    }.joinToString("/").ifBlank { "无角色" }
    val depth = when {
        minDepth != null && minDepth >= 0 && maxDepth != null && maxDepth >= 0 -> " · 深度 $minDepth–$maxDepth"
        minDepth != null && minDepth >= 0 -> " · 深度 ≥$minDepth"
        maxDepth != null && maxDepth >= 0 -> " · 深度 ≤$maxDepth"
        else -> ""
    }
    return " · $roles$depth"
}

private const val MAX_TAVERN_PREVIEW_CHARS = 40_000
