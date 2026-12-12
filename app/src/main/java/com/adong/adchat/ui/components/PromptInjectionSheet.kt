package com.adong.adchat.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adong.adchat.data.ChatWorldBookPlacement
import com.adong.adchat.data.InjectionModeProfile
import com.adong.adchat.data.NarrativeStylePack
import com.adong.adchat.data.NarrativeStylePackCatalog
import com.adong.adchat.data.NarrativeStyleVariant
import com.adong.adchat.data.OutputLengthTier
import com.adong.adchat.data.PromptInjectionDefaults
import com.adong.adchat.data.PromptInjectionEntry
import com.adong.adchat.data.PromptInjectionPreset
import com.adong.adchat.data.PromptInjectionRuntime
import com.adong.adchat.data.buildOutputLengthPrompt
import com.adong.adchat.data.detectOutputLengthTier
import com.adong.adchat.data.parseOutputLengthRange
import com.adong.adchat.data.recommendedOutputBeats
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.delay

private val QUICK_MACROS = listOf(
    "{{lastUserMessage}}" to "上条用户消息",
    "{{lastCharMessage}}" to "上条助手消息",
    "{{date}}" to "日期",
    "{{time}}" to "时间",
    "{{user}}" to "用户名",
    "{{char}}" to "角色名"
)

private val MEMORY_WINDOW_OPTIONS = listOf(8, 12, 20)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PromptInjectionSheet(
    enabled: Boolean,
    preset: PromptInjectionPreset,
    apiMode: String = "chat",
    customSystemPrompt: String = "",
    hasAttachments: Boolean = false,
    configuredMaxOutputTokens: Int? = null,
    worldEntryCount: Int = 0,
    worldChars: Int = 0,
    worldEstimatedTokens: Int = 0,
    worldPlacement: ChatWorldBookPlacement = ChatWorldBookPlacement.BeforeHistory,
    narrativeStylePackEnabled: Boolean = false,
    narrativeStylePackVariant: NarrativeStyleVariant = NarrativeStyleVariant.DEFAULT,
    narrativeStylePack: NarrativeStylePack? = null,
    onNarrativeStylePackEnabledChange: (Boolean) -> Unit = {},
    onNarrativeStylePackVariantChange: (NarrativeStyleVariant) -> Unit = {},
    onEnabledChange: (Boolean) -> Unit,
    onToggleEntry: (String) -> Unit,
    onUpdateEntry: (id: String, name: String, role: String, position: String, content: String, depth: Int) -> Unit,
    onAddEntry: (name: String, role: String, position: String, content: String, depth: Int) -> Unit,
    onMoveEntry: (id: String, delta: Int) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onOptionsChange: (pureMode: Boolean, zeroWidth: Boolean, preserveSystemPrompt: Boolean, recentHistoryWindow: Int) -> Unit,
    onApplyProfile: (InjectionModeProfile) -> Unit,
    onExportJson: () -> String,
    onImportJson: (String) -> Boolean,
    onRefreshAnchors: () -> Unit = { PromptInjectionRuntime.clearSessionHeaders() },
    onResetPreset: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val motionEnabled = LocalAsterMotionEnabled.current
    var editingEntryId by remember { mutableStateOf<String?>(null) }
    var addingNew by remember { mutableStateOf(false) }
    var showPreview by remember { mutableStateOf(false) }
    var showStylePackDetails by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var importDraft by remember { mutableStateOf("") }
    var exportedNotice by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<PromptInjectionEntry?>(null) }
    var showCustomOutputLengthDialog by remember { mutableStateOf(false) }
    val masterInteraction = remember { MutableInteractionSource() }
    val onMasterClick = rememberAsterClick({ onEnabledChange(!enabled) })
    val stylePackInteraction = remember { MutableInteractionSource() }
    val onStylePackClick = rememberAsterClick({ onNarrativeStylePackEnabledChange(!narrativeStylePackEnabled) })
    val resolvedStylePack = remember(context, narrativeStylePack, narrativeStylePackVariant) {
        narrativeStylePack?.takeIf { it.variant == narrativeStylePackVariant && !it.isEmpty }
            ?: NarrativeStylePackCatalog.load(context, narrativeStylePackVariant)
    }
    val activeStylePack = if (narrativeStylePackEnabled) resolvedStylePack else null

    fun applyOutputLengthPrompt(entry: PromptInjectionEntry, content: String) {
        onUpdateEntry(entry.id, entry.name, entry.role, entry.position, content, entry.depth)
        if (!entry.enabled) onToggleEntry(entry.id)
    }

    LaunchedEffect(exportedNotice) {
        if (exportedNotice) {
            delay(1800)
            exportedNotice = false
        }
    }

    val pipelinePreview = remember(
        enabled, preset, customSystemPrompt, apiMode, hasAttachments,
        worldEntryCount, worldChars, worldEstimatedTokens, worldPlacement, activeStylePack
    ) {
        PromptInjectionRuntime.buildPipelinePreview(
            preset = preset,
            customSystemPrompt = customSystemPrompt,
            protocol = apiMode,
            hasAttachments = hasAttachments,
            worldEntryCount = worldEntryCount,
            worldChars = worldChars,
            worldEstimatedTokens = worldEstimatedTokens,
            worldPlacement = worldPlacement,
            injectionEnabled = enabled,
            stylePack = activeStylePack
        )
    }
    val readinessWarnings = remember(
        enabled, preset, customSystemPrompt, apiMode, hasAttachments,
        configuredMaxOutputTokens, worldEntryCount, worldChars, activeStylePack
    ) {
        PromptInjectionRuntime.buildReadinessWarnings(
            enabled = enabled,
            preset = preset,
            customSystemPrompt = customSystemPrompt,
            protocol = apiMode,
            hasAttachments = hasAttachments,
            configuredMaxOutputTokens = configuredMaxOutputTokens,
            worldEntryCount = worldEntryCount,
            worldChars = worldChars,
            stylePack = activeStylePack
        )
    }
    val matchedProfile = remember(preset) { preset.matchingProfile() }
    var anchorRefreshed by remember { mutableStateOf(false) }
    LaunchedEffect(anchorRefreshed) {
        if (anchorRefreshed) {
            delay(1800)
            anchorRefreshed = false
        }
    }

    val sheetSubtitle = buildString {
        append("${preset.name} · 已启用 ${preset.enabledCount}/${preset.entries.size} 项")
        if (narrativeStylePackEnabled) append(" + 核心文风包")
    }

    AsterOptionsSheet(
        title = "提示词按需注入",
        subtitle = sheetSubtitle,
        onDismiss = onDismiss
    ) {
        // Master Switch Card
        Surface(
            color = Surface,
            shape = AsterShape.control,
            border = BorderStroke(1.dp, if (enabled) Accent.copy(alpha = 0.45f) else Hairline),
            modifier = Modifier.fillMaxWidth().appleSpringPressable(
                pressedScale = 0.985f,
                enableHaptics = false,
                interactionSource = masterInteraction
            )
        ) {
            Row(
                Modifier
                    .clickable(interactionSource = masterInteraction, indication = null, onClick = onMasterClick)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (enabled) "提示词注入已开启（${preset.enabledCount} 项生效）" else "启用提示词按需注入",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (enabled) AccentInk else Ink,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "${pipelinePreview.transportLabel} · 约 ${pipelinePreview.estimatedTokens} tokens",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedInk,
                        lineHeight = 16.sp
                    )
                }
                Spacer(Modifier.width(10.dp))
                AsterSwitch(checked = enabled, onCheckedChange = onEnabledChange)
            }
        }

        // Standalone Narrative Style Pack Card (1 Master Switch, Independently Toggleable)
        Surface(
            color = Surface,
            shape = AsterShape.control,
            border = BorderStroke(1.dp, if (narrativeStylePackEnabled) Accent.copy(alpha = 0.45f) else Hairline),
            modifier = Modifier.fillMaxWidth().appleSpringPressable(
                pressedScale = 0.985f,
                enableHaptics = false,
                interactionSource = stylePackInteraction
            )
        ) {
            Column {
                Row(
                    Modifier
                        .clickable(interactionSource = stylePackInteraction, indication = null, onClick = onStylePackClick)
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "核心叙事文风包",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (narrativeStylePackEnabled) AccentInk else Ink,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            PositionBadge("独立总开关 · ${resolvedStylePack.sections.size} 合 1")
                        }
                        Spacer(Modifier.height(2.dp))
                        val styleSummary = when {
                            narrativeStylePackEnabled && enabled ->
                                "已缝入提示词注入（${narrativeStylePackVariant.shortLabel}）· 约 ${resolvedStylePack.totalChars} 字 / ${resolvedStylePack.estimatedTokens} tokens"
                            narrativeStylePackEnabled ->
                                "已独立直连启用（${narrativeStylePackVariant.shortLabel} · 不启越狱隧道）· 约 ${resolvedStylePack.totalChars} 字 / ${resolvedStylePack.estimatedTokens} tokens"
                            else ->
                                "一键统一启用 🅰️ V30 文风 + 🅱️1 肉体 + 🅱️2 对白 + 🅱️3 词汇 · 可独立开启"
                        }
                        Text(
                            styleSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedInk,
                            lineHeight = 16.sp
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    AsterSwitch(
                        checked = narrativeStylePackEnabled,
                        onCheckedChange = onNarrativeStylePackEnabledChange
                    )
                }

                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    NarrativeStyleVariant.entries.forEach { variant ->
                        AsterPillButton(
                            text = if (variant == NarrativeStyleVariant.Version2) "${variant.shortLabel} · 推荐" else variant.shortLabel,
                            compact = true,
                            selected = narrativeStylePackVariant == variant,
                            onClick = { onNarrativeStylePackVariantChange(variant) }
                        )
                    }
                    AsterPillButton(
                        text = if (showStylePackDetails) "收起条目" else "包含条目 (${resolvedStylePack.sections.size})",
                        icon = if (showStylePackDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        compact = true,
                        onClick = { showStylePackDetails = !showStylePackDetails }
                    )
                }

                AnimatedVisibility(
                    visible = showStylePackDetails,
                    enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                    exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HorizontalDivider(color = Hairline)
                        Text(
                            "以下全部条目由上方总开关统一启停（V30 版本一/二仅示例二不同，单选避免重复注入）：",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedInk,
                            lineHeight = 16.sp
                        )
                        resolvedStylePack.sections.forEach { section ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PositionBadge(section.tag)
                                Text(
                                    section.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    "${section.charCount} 字",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedInk
                                )
                            }
                        }
                    }
                }
            }
        }

        // Live Readiness Warnings
        if (readinessWarnings.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                readinessWarnings.forEach { warning ->
                    Surface(
                        color = AmberSoft.copy(alpha = 0.65f),
                        shape = AsterShape.control,
                        border = BorderStroke(0.8.dp, QuoteAmber.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Info, null, Modifier.size(16.dp), tint = QuoteAmber)
                            Text(
                                warning.message,
                                style = MaterialTheme.typography.labelSmall,
                                color = Ink,
                                lineHeight = 16.sp,
                                modifier = Modifier.weight(1f)
                            )
                            warning.actionLabel?.let { label ->
                                AsterPillButton(
                                    text = label,
                                    compact = true,
                                    onClick = {
                                        when (warning.id) {
                                            "no-active-entries" -> onResetPreset()
                                            "system-prompt-hidden" -> onOptionsChange(
                                                preset.pureMode,
                                                preset.zeroWidthObfuscation,
                                                true,
                                                preset.recentHistoryWindow
                                            )
                                            "tunnel-large-worldbook" -> onApplyProfile(InjectionModeProfile.DirectCompatible)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Auto-Resilience Status + 1-Tap Anchor Refresh
        Surface(
            color = SageSoft.copy(alpha = 0.55f),
            shape = AsterShape.control,
            border = BorderStroke(0.8.dp, Sage.copy(alpha = 0.25f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.VerifiedUser, null, Modifier.size(16.dp), tint = Sage)
                Text(
                    "容错保护已启用：空回/拒答自动重试 · 400 降级回退 · 长上下文防超限",
                    style = MaterialTheme.typography.labelSmall,
                    color = OnSageSoft,
                    lineHeight = 16.sp,
                    modifier = Modifier.weight(1f)
                )
                AsterPillButton(
                    text = if (anchorRefreshed) "已刷新" else "换锚点",
                    icon = if (anchorRefreshed) Icons.Rounded.Check else Icons.Rounded.Refresh,
                    compact = true,
                    onClick = {
                        onRefreshAnchors()
                        anchorRefreshed = true
                    }
                )
            }
        }

        // Quick Strategy Profiles
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "快捷策略",
                style = MaterialTheme.typography.labelMedium,
                color = MutedInk
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                InjectionModeProfile.entries.forEach { profile ->
                    AsterPillButton(
                        text = profile.title,
                        compact = true,
                        selected = matchedProfile == profile,
                        onClick = { onApplyProfile(profile) }
                    )
                }
            }
            matchedProfile?.let { active ->
                Text(
                    active.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedInk
                )
            }
        }

        // 2x2 Fine-Grained Runtime Options
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SmallOptionChip(
                    title = "Tool 序列化隧道",
                    subtitle = when {
                        apiMode != "chat" && preset.pureMode -> "当前协议自动转直连"
                        preset.pureMode -> "已开启 (兼容回退)"
                        else -> "已关闭 (标准直连)"
                    },
                    checked = preset.pureMode,
                    onClick = {
                        onOptionsChange(
                            !preset.pureMode,
                            preset.zeroWidthObfuscation,
                            preset.preserveSystemPrompt,
                            preset.recentHistoryWindow
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
                SmallOptionChip(
                    title = "零宽字符防审查",
                    subtitle = if (preset.zeroWidthObfuscation) "已开启 (回显自动清洗)" else "已关闭",
                    checked = preset.zeroWidthObfuscation,
                    onClick = {
                        onOptionsChange(
                            preset.pureMode,
                            !preset.zeroWidthObfuscation,
                            preset.preserveSystemPrompt,
                            preset.recentHistoryWindow
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SmallOptionChip(
                    title = "保留系统设定/角色卡",
                    subtitle = if (preset.preserveSystemPrompt) "隧道中一并携带设定" else "纯隧道剥离设定",
                    checked = preset.preserveSystemPrompt,
                    onClick = {
                        onOptionsChange(
                            preset.pureMode,
                            preset.zeroWidthObfuscation,
                            !preset.preserveSystemPrompt,
                            preset.recentHistoryWindow
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
                val nextWindow = MEMORY_WINDOW_OPTIONS.firstOrNull { it > preset.recentHistoryWindow }
                    ?: MEMORY_WINDOW_OPTIONS.first()
                SmallOptionChip(
                    title = "隧道记忆窗口",
                    subtitle = "保留最近 ${preset.recentHistoryWindow} 条 · 点按切换",
                    checked = preset.recentHistoryWindow >= 12,
                    onClick = {
                        onOptionsChange(
                            preset.pureMode,
                            preset.zeroWidthObfuscation,
                            preset.preserveSystemPrompt,
                            nextWindow
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Collapsible Live Assembled Pipeline Preview
        Surface(
            color = SurfaceInset.copy(alpha = 0.52f),
            shape = AsterShape.control,
            border = BorderStroke(0.8.dp, Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { showPreview = !showPreview }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Visibility, null, Modifier.size(16.dp), tint = AccentInk)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "组装顺序预览（${pipelinePreview.steps.size} 段 · 约 ${pipelinePreview.estimatedTokens} tokens）",
                        style = MaterialTheme.typography.labelLarge,
                        color = Ink,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        if (showPreview) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (showPreview) "收起预览" else "展开预览",
                        tint = MutedInk,
                        modifier = Modifier.size(18.dp)
                    )
                }
                AnimatedVisibility(
                    visible = showPreview,
                    enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                    exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HorizontalDivider(color = Hairline)
                        pipelinePreview.steps.forEachIndexed { idx, step ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    "${idx + 1}.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedInk,
                                    modifier = Modifier.width(18.dp)
                                )
                                RoleTag(step.role)
                                PositionBadge(step.positionLabel)
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        step.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (step.preview.isNotBlank()) {
                                        Text(
                                            step.preview,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MutedInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("按需注入条目", style = MaterialTheme.typography.labelLarge, color = MutedInk)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AsterPillButton(
                    text = "新增",
                    icon = Icons.Rounded.Add,
                    compact = true,
                    selected = addingNew,
                    onClick = { addingNew = !addingNew }
                )
                AsterPillButton(
                    text = if (exportedNotice) "已复制" else "导出",
                    icon = if (exportedNotice) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    compact = true,
                    onClick = {
                        if (safeCopyText(context, "Aster 注入预设 JSON", onExportJson())) {
                            exportedNotice = true
                        }
                    }
                )
                AsterPillButton(
                    text = "导入",
                    icon = Icons.Rounded.Download,
                    compact = true,
                    onClick = {
                        importDraft = ""
                        showImportDialog = true
                    }
                )
                AsterPillButton(
                    text = "重置",
                    icon = Icons.Rounded.Restore,
                    compact = true,
                    onClick = { confirmReset = true }
                )
            }
        }

        AnimatedVisibility(
            visible = addingNew,
            enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
            exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
        ) {
            EntryEditorCard(
                initialName = "自定义注入指令",
                initialRole = "system",
                initialPosition = "after_history",
                initialDepth = 0,
                initialContent = "",
                canMoveUp = false,
                canMoveDown = false,
                onMoveUp = null,
                onMoveDown = null,
                onSave = { name, role, pos, content, depth ->
                    if (content.isNotBlank()) {
                        onAddEntry(name, role, pos, content, depth)
                        addingNew = false
                    }
                },
                onCancel = { addingNew = false },
                onDelete = null
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            preset.entries.forEachIndexed { idx, entry ->
                key(entry.id) {
                    val isEditing = editingEntryId == entry.id
                    val isOutputLength = entry.id == PromptInjectionDefaults.NY_OUTPUT_LENGTH_ID
                    val lengthRange = if (isOutputLength) {
                        remember(entry.content) { parseOutputLengthRange(entry.content) }
                    } else null
                    Surface(
                        color = Surface,
                        shape = AsterShape.control,
                        border = BorderStroke(1.dp, if (entry.enabled) Hairline else Hairline.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            Row(
                                Modifier
                                    .clickable { editingEntryId = if (isEditing) null else entry.id }
                                    .padding(start = 13.dp, top = 8.dp, bottom = 8.dp, end = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            entry.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (entry.enabled) Ink else MutedInk,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        RoleTag(entry.role)
                                        Spacer(Modifier.width(4.dp))
                                        PositionTag(entry.position, entry.depth)
                                    }
                                    val summary = if (isOutputLength) {
                                        lengthRange?.let { (min, max) ->
                                            "当前目标：${min}–${max} 字 · 叙事细写 / 问答详展，防提前收束"
                                        } ?: entry.description
                                    } else entry.description.ifBlank {
                                        entry.content.replace(Regex("\\s+"), " ").trim()
                                    }
                                    if (summary.isNotBlank()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            summary,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MutedInk,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                AsterIconButton(
                                    icon = Icons.Rounded.Edit,
                                    contentDescription = "编辑",
                                    onClick = { editingEntryId = if (isEditing) null else entry.id },
                                    tint = if (isEditing) AccentInk else MutedInk
                                )
                                AsterSwitch(
                                    checked = entry.enabled,
                                    onCheckedChange = { onToggleEntry(entry.id) }
                                )
                            }

                            if (isOutputLength) {
                                val selectedTier = remember(entry.content) { detectOutputLengthTier(entry.content) }
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth().padding(start = 13.dp, end = 10.dp, bottom = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutputLengthTier.entries.forEach { tier ->
                                        AsterPillButton(
                                            text = tier.label,
                                            compact = true,
                                            selected = tier == selectedTier,
                                            onClick = { applyOutputLengthPrompt(entry, buildOutputLengthPrompt(tier)) }
                                        )
                                    }
                                    AsterPillButton(
                                        text = if (selectedTier == null && lengthRange != null) {
                                            "自定义 (${lengthRange.first}–${lengthRange.second})"
                                        } else "自定义",
                                        compact = true,
                                        selected = selectedTier == null,
                                        onClick = { showCustomOutputLengthDialog = true }
                                    )
                                }
                            }

                            AnimatedVisibility(
                                visible = isEditing,
                                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                                exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                            ) {
                                EntryEditorCard(
                                    initialName = entry.name,
                                    initialRole = entry.role,
                                    initialPosition = entry.position,
                                    initialDepth = entry.depth,
                                    initialContent = entry.content,
                                    canMoveUp = idx > 0,
                                    canMoveDown = idx < preset.entries.lastIndex,
                                    onMoveUp = { onMoveEntry(entry.id, -1) },
                                    onMoveDown = { onMoveEntry(entry.id, 1) },
                                    onSave = { name, role, pos, content, depth ->
                                        onUpdateEntry(entry.id, name, role, pos, content, depth)
                                        editingEntryId = null
                                    },
                                    onCancel = { editingEntryId = null },
                                    onDelete = { pendingDelete = entry }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCustomOutputLengthDialog) {
        preset.entries.firstOrNull { it.id == PromptInjectionDefaults.NY_OUTPUT_LENGTH_ID }?.let { entry ->
            CustomOutputLengthDialog(
                initialRange = parseOutputLengthRange(entry.content),
                onDismiss = { showCustomOutputLengthDialog = false },
                onSave = { min, max ->
                    applyOutputLengthPrompt(entry, buildOutputLengthPrompt(min, max))
                    showCustomOutputLengthDialog = false
                }
            )
        }
    }

    if (showImportDialog) {
        AdModalDialog(
            title = "导入注入预设 JSON",
            subtitle = "粘贴此前导出的预设 JSON，导入后立即生效",
            icon = Icons.Rounded.Download,
            onDismiss = { showImportDialog = false },
            content = {
                AsterTextField(
                    value = importDraft,
                    onValueChange = { importDraft = it },
                    label = "预设 JSON 内容",
                    singleLine = false,
                    minLines = 5,
                    maxLines = 10,
                    containerColor = Canvas,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            actions = {
                AsterPillButton(
                    text = "取消",
                    compact = true,
                    onClick = { showImportDialog = false }
                )
                AsterPillButton(
                    text = "导入",
                    primary = true,
                    compact = true,
                    enabled = importDraft.isNotBlank(),
                    onClick = {
                        if (onImportJson(importDraft)) {
                            editingEntryId = null
                            addingNew = false
                            showImportDialog = false
                        }
                    }
                )
            }
        )
    }

    if (confirmReset) {
        AdConfirmDialog(
            title = "重置为默认预设？",
            message = "所有自定义新增条目与修改都会被覆盖恢复到初始状态。",
            confirmLabel = "重置默认",
            dismissLabel = "取消",
            icon = Icons.Rounded.Restore,
            destructive = true,
            onConfirm = {
                confirmReset = false
                editingEntryId = null
                addingNew = false
                onResetPreset()
            },
            onDismiss = { confirmReset = false }
        )
    }

    pendingDelete?.let { target ->
        AdConfirmDialog(
            title = "删除「${target.name}」？",
            message = "删除后该提示词条目将从当前预设移除。",
            confirmLabel = "删除",
            dismissLabel = "取消",
            icon = Icons.Rounded.DeleteOutline,
            destructive = true,
            onConfirm = {
                onDeleteEntry(target.id)
                if (editingEntryId == target.id) editingEntryId = null
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null }
        )
    }
}

@Composable
private fun CustomOutputLengthDialog(
    initialRange: Pair<Int, Int>?,
    onDismiss: () -> Unit,
    onSave: (minChars: Int, maxChars: Int) -> Unit
) {
    var minDraft by remember { mutableStateOf((initialRange?.first ?: OutputLengthTier.Long.minChars).toString()) }
    var maxDraft by remember { mutableStateOf((initialRange?.second ?: OutputLengthTier.Long.maxChars).toString()) }
    val allowedChars = 500..20_000
    val minChars = minDraft.toIntOrNull()?.takeIf { it in allowedChars }
    val maxChars = maxDraft.toIntOrNull()?.takeIf { it in allowedChars }
    val rangeIsReversed = minChars != null && maxChars != null && minChars > maxChars
    val keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)

    AdModalDialog(
        title = "自定义输出字数区间",
        onDismiss = onDismiss,
        content = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AsterTextField(
                    value = minDraft,
                    onValueChange = { minDraft = it },
                    label = "最少字数",
                    isError = minDraft.isNotEmpty() && minChars == null,
                    keyboardOptions = keyboardOptions,
                    modifier = Modifier.weight(1f)
                )
                AsterTextField(
                    value = maxDraft,
                    onValueChange = { maxDraft = it },
                    label = "最多字数",
                    isError = (maxDraft.isNotEmpty() && maxChars == null) || rangeIsReversed,
                    keyboardOptions = keyboardOptions,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (minChars != null) {
                    "将按约 ${recommendedOutputBeats(minChars)} 个推进节拍展开（范围 500–20000 字）"
                } else "请输入 500–20000 字之间的最少字数",
                style = MaterialTheme.typography.labelMedium,
                color = MutedInk
            )
            if (rangeIsReversed) {
                Text("最多字数须大于或等于最少字数", style = MaterialTheme.typography.labelMedium, color = Danger)
            }
        },
        actions = {
            val cancel = rememberAdDialogDismissAction(onDismiss)
            val save = rememberAdDialogDismissAction {
                if (minChars != null && maxChars != null && !rangeIsReversed) onSave(minChars, maxChars)
            }
            AsterPillButton(text = "取消", compact = true, onClick = cancel)
            AsterPillButton(
                text = "保存",
                compact = true,
                primary = true,
                enabled = minChars != null && maxChars != null && !rangeIsReversed,
                onClick = save
            )
        }
    )
}

@Composable
private fun SmallOptionChip(
    title: String,
    subtitle: String,
    checked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val handleClick = rememberAsterClick(onClick)
    Surface(
        onClick = handleClick,
        interactionSource = interaction,
        color = if (checked) AccentSoft.copy(alpha = 0.55f) else Surface,
        shape = RoundedCornerShape(13.dp),
        border = BorderStroke(1.dp, if (checked) Accent.copy(alpha = 0.4f) else Hairline),
        modifier = modifier.appleSpringPressable(
            pressedScale = 0.975f,
            enableHaptics = false,
            interactionSource = interaction
        )
    ) {
        Column(Modifier.padding(horizontal = 11.dp, vertical = 8.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.labelMedium,
                color = if (checked) AccentInk else Ink,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MutedInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RoleTag(role: String) {
    val (bg, fg) = when (role) {
        "assistant" -> AccentSoft to AccentInk
        "user" -> SageSoft to OnSageSoft
        else -> SurfaceInset to MutedInk
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(
            role.uppercase(),
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = fg
        )
    }
}

@Composable
private fun PositionTag(position: String, depth: Int = 0) {
    val label = when (position) {
        "before_history" -> "前置"
        "in_chat" -> "穿插·D$depth"
        else -> "后置"
    }
    PositionBadge(label)
}

@Composable
private fun PositionBadge(label: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(SurfaceInset)
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = MutedInk
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EntryEditorCard(
    initialName: String,
    initialRole: String,
    initialPosition: String,
    initialDepth: Int,
    initialContent: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onSave: (name: String, role: String, position: String, content: String, depth: Int) -> Unit,
    onCancel: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    var name by remember(initialName) { mutableStateOf(initialName) }
    var role by remember(initialRole) { mutableStateOf(initialRole) }
    var position by remember(initialPosition) { mutableStateOf(initialPosition) }
    var depth by remember(initialDepth) { mutableIntStateOf(initialDepth.coerceIn(0, 12)) }
    var content by remember(initialContent) { mutableStateOf(initialContent) }

    Column(
        Modifier
            .fillMaxWidth()
            .background(SurfaceInset.copy(alpha = 0.5f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AsterTextField(
            value = name,
            onValueChange = { name = it },
            label = "条目名称",
            singleLine = true,
            containerColor = Surface,
            modifier = Modifier.fillMaxWidth()
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("system" to "System", "user" to "User", "assistant" to "Assistant").forEach { (r, label) ->
                AsterPillButton(
                    text = label,
                    compact = true,
                    selected = role == r,
                    onClick = { role = r }
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "before_history" to "对话前 (前置)",
                "in_chat" to "对话中 (穿插)",
                "after_history" to "对话末 (后置)"
            ).forEach { (pos, label) ->
                AsterPillButton(
                    text = label,
                    compact = true,
                    selected = position == pos,
                    onClick = { position = pos }
                )
            }
        }
        AnimatedVisibility(
            visible = position == "in_chat",
            enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
            exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
        ) {
            Surface(
                color = Surface,
                shape = AsterShape.control,
                border = BorderStroke(0.8.dp, Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "穿插深度：距末尾 $depth 条",
                            style = MaterialTheme.typography.labelLarge,
                            color = Ink
                        )
                        Text(
                            "0 表示紧贴最后一条消息，数值越大越靠前",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedInk
                        )
                    }
                    AsterIconButton(
                        icon = Icons.Rounded.Remove,
                        contentDescription = "减小深度",
                        enabled = depth > 0,
                        onClick = { depth = (depth - 1).coerceAtLeast(0) }
                    )
                    AsterIconButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = "增大深度",
                        enabled = depth < 12,
                        onClick = { depth = (depth + 1).coerceAtMost(12) }
                    )
                }
            }
        }
        AsterTextField(
            value = content,
            onValueChange = { content = it },
            label = "提示词内容（点按下方变量快捷插入）",
            singleLine = false,
            minLines = 3,
            maxLines = 7,
            containerColor = Surface,
            modifier = Modifier.fillMaxWidth()
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            QUICK_MACROS.forEach { (macro, hint) ->
                Surface(
                    onClick = { content = if (content.isEmpty() || content.endsWith(" ") || content.endsWith("\n")) content + macro else "$content $macro" },
                    color = Surface,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(0.8.dp, Hairline)
                ) {
                    Text(
                        hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentInk,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onMoveUp != null && onMoveDown != null) {
                AsterIconButton(
                    icon = Icons.Rounded.ArrowUpward,
                    contentDescription = "上移",
                    enabled = canMoveUp,
                    onClick = onMoveUp,
                    tint = if (canMoveUp) Ink else MutedInk.copy(alpha = 0.4f)
                )
                AsterIconButton(
                    icon = Icons.Rounded.ArrowDownward,
                    contentDescription = "下移",
                    enabled = canMoveDown,
                    onClick = onMoveDown,
                    tint = if (canMoveDown) Ink else MutedInk.copy(alpha = 0.4f)
                )
            }
            if (onDelete != null) {
                AsterIconButton(
                    icon = Icons.Rounded.DeleteOutline,
                    contentDescription = "删除",
                    onClick = onDelete,
                    tint = Danger
                )
            }
            Spacer(Modifier.weight(1f))
            AsterPillButton(
                text = "取消",
                compact = true,
                onClick = onCancel
            )
            Spacer(Modifier.width(8.dp))
            AsterPillButton(
                text = "保存条目",
                primary = true,
                compact = true,
                enabled = content.isNotBlank(),
                onClick = { onSave(name, role, position, content, depth) }
            )
        }
    }
}
