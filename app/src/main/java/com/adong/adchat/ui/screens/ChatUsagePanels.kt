package com.adong.adchat.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adong.adchat.data.ASK_USER_TOOL
import com.adong.adchat.data.ChatCitation
import com.adong.adchat.data.ChatFileAttachment
import com.adong.adchat.data.ChatMessage
import com.adong.adchat.data.ChatToolActivity
import com.adong.adchat.data.DELEGATED_WEB_SEARCH_TOOL
import com.adong.adchat.data.FETCH_WEB_TOOL
import com.adong.adchat.data.TOOL_STATUS_FAILED
import com.adong.adchat.data.TOOL_STATUS_RUNNING
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import java.net.URI
import java.util.Locale

@Composable
internal fun StreamRecoveryStatus(
    recovering: Boolean,
    streaming: Boolean,
    interrupted: Boolean,
    stopped: Boolean,
    count: Int
) {
    val label = when {
        recovering -> "连接波动，正在安全续传（$count/1）"
        interrupted || stopped -> "已尝试安全续传 $count 次"
        streaming -> "连接已恢复，继续生成中"
        else -> "已自动续传 $count 次"
    }
    Row(
        Modifier.padding(top = 6.dp, start = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (recovering) {
            AsterLoadingIndicator(size = 13.dp, tint = Accent)
        } else {
            Icon(Icons.Rounded.Sync, null, Modifier.size(14.dp), tint = MutedInk)
        }
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            color = if (recovering) Accent else MutedInk,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
internal fun ToolActivitySummary(activities: List<ChatToolActivity>) {
    var expanded by remember { mutableStateOf(false) }
    val latest = activities.last()
    val waiting = latest.name == ASK_USER_TOOL && latest.status == TOOL_STATUS_RUNNING
    val runningActivity = activities.lastOrNull { it.status == TOOL_STATUS_RUNNING }
    val running = !waiting && runningActivity != null
    val failedActivity = activities.lastOrNull { it.status == TOOL_STATUS_FAILED }
    val failed = !waiting && !running && failedActivity != null
    val expandable = activities.size > 1
    val label = when {
        waiting -> "请从下方选项中选择"
        running -> runningActivity!!.label
        failed -> failedActivity!!.label
        activities.size == 1 -> latest.label
        else -> "已完成 ${activities.size} 项工具操作"
    }
    val textColor = when {
        waiting -> Sage
        failed -> Danger
        else -> MutedInk
    }
    val motionEnabled = LocalAsterMotionEnabled.current
    val chevronRotation by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.jelly() },
        label = "tool-chevron"
    )
    val interactionSource = remember { MutableInteractionSource() }
    val guideColor = Hairline
    val iconState = when {
        waiting -> "waiting"
        running -> "running"
        failed -> "failed"
        else -> "completed"
    }

    // 调用中与完成态完全统一：零外框、零胶囊背景盒，与思考面板同构；展开时以 drawBehind 绘制左侧 1.5dp 导引线。
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(
            modifier = Modifier
                .heightIn(min = 44.dp)
                .clip(AsterShape.icon)
                .clickable(
                    enabled = expandable,
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = rememberAsterClick({ expanded = !expanded }, expandable)
                )
                .appleSpringPressable(pressedScale = 0.96f, enabled = expandable, enableHaptics = false, interactionSource = interactionSource)
                .padding(vertical = 8.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.animation.AnimatedContent(
                targetState = iconState,
                transitionSpec = {
                    if (motionEnabled) {
                        (fadeIn(AsterSpring.editorial()) + androidx.compose.animation.scaleIn(AsterSpring.jelly(), initialScale = 0.72f)) togetherWith
                            (fadeOut(AsterSpring.fadeOutSpec()) + androidx.compose.animation.scaleOut(AsterSpring.snappy(), targetScale = 0.72f))
                    } else {
                        fadeIn(androidx.compose.animation.core.snap()) togetherWith fadeOut(androidx.compose.animation.core.snap())
                    }
                },
                label = "tool-status-icon"
            ) { state ->
                when (state) {
                    "waiting" -> Icon(Icons.AutoMirrored.Rounded.HelpOutline, null, Modifier.size(15.dp), tint = Sage)
                    "running" -> AsterLoadingIndicator(size = 14.dp, tint = Accent)
                    "failed" -> Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(15.dp), tint = Danger)
                    else -> Icon(Icons.Rounded.CheckCircle, null, Modifier.size(15.dp), tint = Sage.copy(alpha = 0.85f))
                }
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp
                ),
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .then(if (running) Modifier.claudeStreamingPulse() else Modifier)
            )
            if (expandable) {
                Spacer(Modifier.width(3.dp))
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = if (expanded) "收起工具详情" else "展开工具详情",
                    modifier = Modifier.size(16.dp).graphicsLayer {
                        rotationZ = if (motionEnabled) chevronRotation else if (expanded) 90f else 0f
                    },
                    tint = MutedInk.copy(alpha = 0.72f)
                )
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(expandFrom = Alignment.Top, animationSpec = AsterSpring.spatial()) else EnterTransition.None,
            exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(shrinkTowards = Alignment.Top, animationSpec = AsterSpring.snappy()) else ExitTransition.None
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, start = 4.dp, bottom = 4.dp)
                    .drawBehind {
                        val barW = 1.5.dp.toPx()
                        drawRoundRect(
                            color = guideColor,
                            topLeft = Offset.Zero,
                            size = androidx.compose.ui.geometry.Size(barW, size.height),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 2f, barW / 2f)
                        )
                    }
                    .padding(start = 13.5.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                activities.forEach { activity ->
                    val itemRunning = activity.status == TOOL_STATUS_RUNNING
                    val itemFailed = activity.status == TOOL_STATUS_FAILED
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        when {
                            itemRunning -> AsterLoadingIndicator(size = 13.dp, tint = Accent)
                            itemFailed -> Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(14.dp), tint = Danger)
                            else -> Icon(
                                if (activity.name in setOf("web_search", DELEGATED_WEB_SEARCH_TOOL, FETCH_WEB_TOOL)) {
                                    Icons.Rounded.TravelExplore
                                } else {
                                    Icons.Rounded.Description
                                },
                                null,
                                Modifier.size(14.dp),
                                tint = MutedInk
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = activity.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (itemFailed) Danger else MutedInk,
                            modifier = if (itemRunning) Modifier.claudeStreamingPulse() else Modifier
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun GeneratedFilesPanel(files: List<ChatFileAttachment>, onSaveFile: (ChatFileAttachment) -> Unit) {
    val dark = LocalThemeDark.current
    val svgBg = if (dark) "#232320" else "#FFFDFA"
    val svgFg = if (dark) "#F0EFEA" else "#141413"
    Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        files.forEach { file ->
            if (file.mimeType.substringBefore(';') == "text/html") {
                HtmlArtifactCard(code = file.content, filename = file.name)
                return@forEach
            }
            if (file.mimeType.substringBefore(';') == "image/svg+xml") {
                // SVG 不是完整 HTML：包一层自适应浅/深主题纸面壳再交给 HtmlArtifactCard。
                HtmlArtifactCard(
                    code = "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><style>html,body{margin:0;padding:8px;background:$svgBg;color:$svgFg;display:flex;justify-content:center}svg{max-width:100%;height:auto}</style></head><body>" +
                        file.content + "</body></html>",
                    filename = file.name,
                    exportSource = file.content,
                    exportMimeType = "image/svg+xml",
                    allowScripts = false
                )
                return@forEach
            }
            Surface(
                color = Surface,
                shape = AsterShape.content,
                border = BorderStroke(1.dp, Hairline.copy(alpha = .8f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).clip(AsterShape.icon).background(AccentSoft), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Description, null, Modifier.size(18.dp), tint = AccentInk)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(file.name, style = MaterialTheme.typography.labelLarge, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(formatFileSize(file.sizeBytes), style = MaterialTheme.typography.labelSmall, color = MutedInk)
                    }
                    Spacer(Modifier.width(8.dp))
                    AsterPillButton(
                        text = "下载",
                        icon = Icons.Rounded.Download,
                        compact = true,
                        onClick = { onSaveFile(file) }
                    )
                }
            }
        }
    }
}

@Composable
internal fun CitationPanel(citations: List<ChatCitation>) {
    val confirmLink = LocalConfirmLink.current ?: NoopConfirmLink
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Public, null, Modifier.size(13.dp), tint = MutedInk.copy(alpha = 0.78f))
            Spacer(Modifier.width(5.dp))
            Text("参考来源 · ${citations.size}", style = MaterialTheme.typography.labelMedium, color = MutedInk)
        }
        Spacer(Modifier.height(7.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            citations.forEachIndexed { index, citation ->
                val interaction = remember(citation.url) { MutableInteractionSource() }
                val domain = remember(citation.url) {
                    runCatching { URI(citation.url).host.orEmpty().removePrefix("www.") }.getOrDefault("")
                }
                Surface(
                    onClick = rememberAsterClick({ confirmLink(citation.url) }),
                    interactionSource = interaction,
                    color = Surface,
                    contentColor = Ink,
                    border = BorderStroke(0.8.dp, Hairline),
                    shape = AsterShape.control,
                    modifier = Modifier.appleSpringPressable(pressedScale = 0.96f, enableHaptics = false, interactionSource = interaction)
                ) {
                    Row(
                        Modifier
                            .widthIn(min = 148.dp, max = 252.dp)
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(20.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(AccentSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "${index + 1}",
                                color = AccentInk,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                citation.title,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (domain.isNotBlank()) {
                                Text(
                                    domain,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = MutedInk.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(13.5.dp), tint = MutedInk.copy(alpha = 0.72f))
                    }
                }
            }
        }
    }
}

private fun formatFileSize(bytes: Int): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
}

@Composable
internal fun TokenUsagePanel(
    usage: com.adong.adchat.data.TokenUsage,
    model: String = "",
    billingCurrency: String = com.adong.adchat.data.BILLING_CURRENCY_CNY,
    customBillingRows: List<com.adong.adchat.data.CustomBillingRow> = emptyList()
) {
    var expanded by remember { mutableStateOf(false) }
    val hitPercent = (usage.cacheHitRate * 100).toInt().coerceIn(0, 100)
    val hasCache = usage.cachedTokens > 0
    val hasCacheWrite = usage.cacheWriteTokens > 0
    val waitingForReuse = usage.cacheRequested && !hasCache && !hasCacheWrite
    val costEstimate = remember(model, usage, billingCurrency, customBillingRows) {
        if (model.isBlank()) null
        else com.adong.adchat.data.OfficialModelPrices.estimateSingleMessage(model, usage, billingCurrency, customBillingRows)
    }
    val costLabel = remember(costEstimate, billingCurrency) {
        costEstimate?.let {
            com.adong.adchat.data.OfficialModelPrices.formatCost(
                it.lowIn(billingCurrency),
                it.highIn(billingCurrency),
                billingCurrency
            )
        }
    }
    val accentColor = when {
        hasCache -> Sage
        hasCacheWrite || (waitingForReuse && usage.cacheEligible) -> AccentInk
        else -> MutedInk
    }
    val motionEnabled = LocalAsterMotionEnabled.current
    val panelInteraction = remember { MutableInteractionSource() }
    val chevronRotation by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.jelly() },
        label = "token-usage-chevron"
    )
    val title = when {
        hasCache -> "缓存命中 $hitPercent%"
        hasCacheWrite -> "已写入缓存 ${formatTokens(usage.cacheWriteTokens)}"
        waitingForReuse && !usage.cacheEligible -> "上下文较短，暂不使用缓存"
        waitingForReuse -> "已提交，下次请求可复用"
        else -> "本次未启用缓存"
    }
    val summary = buildString {
        if (hasCache) {
            append("${formatTokens(usage.cachedTokens)} / ${formatTokens(usage.inputTokens)}")
        } else {
            append("输入 ${formatTokens(usage.inputTokens)}")
        }
        if (costLabel != null) {
            append(" · ")
            append(costLabel)
        }
    }
    // 结果态退到描边线：命中与否靠图标和文字的颜色区分，不再发一整块色块
    // 和过程态、异常态争视觉权重。
    Surface(
        onClick = rememberAsterClick({ expanded = !expanded }),
        interactionSource = panelInteraction,
        color = SurfaceInset.copy(alpha = 0.55f),
        contentColor = Ink,
        shape = AsterShape.control,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .appleSpringPressable(pressedScale = 0.985f, enableHaptics = false, interactionSource = panelInteraction)
    ) {
        Column(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    when {
                        hasCache -> Icons.Rounded.Bolt
                        hasCacheWrite -> Icons.Rounded.Save
                        waitingForReuse -> Icons.Rounded.HourglassTop
                        else -> Icons.Rounded.DataUsage
                    },
                    null,
                    tint = accentColor,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(7.dp))
                Text(title, color = accentColor, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Text(summary, color = MutedInk, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.Rounded.ExpandMore,
                    null,
                    tint = MutedInk,
                    modifier = Modifier.size(17.dp).graphicsLayer {
                        rotationZ = if (motionEnabled) chevronRotation else if (expanded) 180f else 0f
                    }
                )
            }
            if (hasCache || hasCacheWrite) {
                Spacer(Modifier.height(7.dp))
                AsterProgressBar(
                    progress = (if (hasCache) usage.cacheHitRate else usage.cacheWriteTokens.toFloat() / usage.inputTokens.coerceAtLeast(1)).coerceIn(0f, 1f),
                    height = 4.dp,
                    color = if (hasCache) Sage else Accent,
                    trackColor = if (hasCache) Sage.copy(alpha = 0.16f) else Accent.copy(alpha = 0.18f)
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
            ) {
                Column(Modifier.padding(top = 9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    UsageLine(
                        "来源",
                        if (usage.providerUsageReported) "服务端返回" else "未完整报告",
                        if (usage.totalTokens > 0) "合计 ${formatTokens(usage.totalTokens)}" else null
                    )
                    UsageLine("输入", formatTokens(usage.inputTokens), "未缓存 ${formatTokens(usage.uncachedInputTokens)}")
                    UsageLine("缓存", formatTokens(usage.cachedTokens), if (hitPercent > 0) "命中 $hitPercent%" else "尚未命中")
                    if (usage.cacheWriteTokens > 0) {
                        UsageLine("写入", formatTokens(usage.cacheWriteTokens), "来自服务端")
                    } else if (waitingForReuse) {
                        UsageLine("状态", if (usage.cacheEligible) "等待复用" else "暂不使用缓存", null)
                    }
                    UsageLine("输出", formatTokens(usage.outputTokens), usage.reasoningTokens.takeIf { it > 0 }?.let { "推理 ${formatTokens(it)}" })
                    if (costLabel != null) {
                        UsageLine(
                            "本轮费用",
                            costLabel,
                            if (costEstimate?.customOverride == true) "自定义计费表" else "官方标准价估算"
                        )
                    }
                    if (usage.timeToFirstTokenMs != null || usage.durationMs != null) {
                        UsageLine(
                            "速度",
                            usage.timeToFirstTokenMs?.let { "首字 ${formatDuration(it)}" } ?: "首字 -",
                            usage.durationMs?.let { "总用时 ${formatDuration(it)}" } ?: "总用时 -"
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RequestTransparencyPanel(message: ChatMessage) {
    val (icon, tint, status) = when {
        message.failedBeforeDispatch -> Triple(Icons.Rounded.Info, MutedInk, "发送前已拦截")
        message.isError -> Triple(Icons.Rounded.ErrorOutline, Danger, "请求未成功")
        message.isStopped -> Triple(Icons.Rounded.StopCircle, MutedInk, "已停止 · 已保留已生成内容")
        message.isInterrupted -> Triple(Icons.Rounded.CloudOff, Accent, "流中断 · 未确认完整结束")
        message.isStreaming -> Triple(Icons.Rounded.AutoAwesome, Accent, "正在生成")
        else -> Triple(Icons.Rounded.CheckCircle, Sage, "已完成")
    }
    Surface(
        color = SurfaceInset.copy(alpha = 0.55f),
        contentColor = Ink,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
    ) {
        Column(Modifier.padding(horizontal = 11.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(16.dp), tint = tint)
                Spacer(Modifier.width(7.dp))
                Text("本轮请求", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.width(8.dp))
                Text(status, color = tint, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
            }
            if (message.profileName.isNotBlank()) {
                RequestDetailLine("服务配置", message.profileName)
            }
            if (message.model.isNotBlank()) {
                RequestDetailLine("模型", message.model)
            }
            if (message.requestProtocol.isNotBlank()) {
                RequestDetailLine("协议", message.requestProtocol)
            }
            if (message.reasoningEffort.isNotBlank()) {
                RequestDetailLine("思考强度", message.reasoningEffort)
            }
            val requestOptions = buildList {
                if (message.requestWebSearchEnabled == true) add("联网搜索")
                if (message.requestFileCreationEnabled == true) add("创建文件")
                if (message.xSearchEnabled == true) add("X 搜索")
            }
            if (requestOptions.isNotEmpty()) {
                RequestDetailLine("请求选项", requestOptions.joinToString(" · "))
            }
            if (message.delegatedSearchProfileName.isNotBlank() || message.delegatedSearchModel.isNotBlank()) {
                RequestDetailLine(
                    "搜索委托",
                    listOf(message.delegatedSearchProfileName, message.delegatedSearchModel)
                        .filter(String::isNotBlank).joinToString(" · ")
                )
            }
            val usage = message.usage
            if (usage == null) {
                RequestDetailLine("Token 用量", if (message.isError || message.isInterrupted) "没有可用数据" else "服务端未返回")
            } else {
                val knownTotal = usage.totalTokens.takeIf { it > 0 }
                    ?: (usage.inputTokens + usage.outputTokens).takeIf { it > 0 }
                val usageSummary = buildString {
                    if (usage.providerUsageReported) append("服务端计数 · ") else append("部分数据 · ")
                    append("输入 ${formatTokens(usage.inputTokens)} · 输出 ${formatTokens(usage.outputTokens)}")
                    knownTotal?.let { append(" · 合计 ${formatTokens(it)}") }
                }
                RequestDetailLine("Token 用量", usageSummary)
            }
        }
    }
}

@Composable
private fun RequestDetailLine(label: String, value: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(label, color = MutedInk, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(64.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            value,
            color = Ink,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun UsageLine(label: String, value: String, detail: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = MutedInk, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        detail?.let { Spacer(Modifier.width(8.dp)); Text(it, color = MutedInk, style = MaterialTheme.typography.labelSmall) }
    }
}

private fun formatTokens(value: Int): String = when {
    value >= 1_000_000 -> String.format(Locale.ROOT, "%.2fM", value / 1_000_000f)
    value >= 1_000 -> String.format(Locale.ROOT, "%.1fK", value / 1_000f)
    else -> value.toString()
}

private fun formatDuration(ms: Long): String = if (ms < 1_000) "${ms}ms" else String.format(Locale.ROOT, "%.2fs", ms / 1_000f)
