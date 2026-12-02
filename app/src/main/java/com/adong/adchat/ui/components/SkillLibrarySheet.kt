package com.adong.adchat.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.ASK_USER_SOURCE
import com.adong.adchat.data.LoadedSkill
import com.adong.adchat.data.SkillRuntime
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import java.io.ByteArrayOutputStream

/** The same library/selection surface is used by ordinary chat, story workspaces and Settings. */
@Composable
fun SkillPickerEntry(conversationScope: String?, enabled: Boolean = true, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    ConversationSheetAction(Icons.Rounded.AutoAwesome, "技能", enabled, { open = true }, modifier.fillMaxWidth(),
        if (conversationScope == null) "安装、查看与管理技能" else "选择此对话可用的技能")
    if (open) SkillLibrarySheet(conversationScope, onDismiss = { open = false })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SkillLibrarySheet(conversationScope: String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val motionEnabled = LocalAsterMotionEnabled.current
    val runtime = remember { SkillRuntime.persistent(context) }
    val coroutineScope = rememberCoroutineScope()
    var skills by remember { mutableStateOf<List<LoadedSkill>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var source by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(true) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeIsError by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<LoadedSkill?>(null) }
    suspend fun reload() {
        val result = withContext(Dispatchers.IO) { runtime.listInstalled() to conversationScope?.let(runtime::selection).orEmpty() }
        skills = result.first.filter { it.sourceUrl != ASK_USER_SOURCE }
        selected = result.second
    }
    fun action(message: String, block: () -> Unit) {
        if (busy) return
        busy = true; notice = null; noticeIsError = false
        coroutineScope.launch {
            try { withContext(Dispatchers.IO) { block() }; reload(); notice = message; noticeIsError = false }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { notice = error.message ?: "操作失败，请重试"; noticeIsError = true }
            finally { busy = false }
        }
    }
    LaunchedEffect(Unit) {
        try { reload() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { notice = error.message ?: "技能列表加载失败，请重新打开"; noticeIsError = true }
        finally { busy = false }
    }
    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) action("技能已安装；可在输入选项中选择使用") {
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer); if (n < 0) break
                    require(output.size() + n <= 10 * 1024 * 1024) { "技能 ZIP 不能超过 10 MB" }
                    output.write(buffer, 0, n)
                }
                output.toByteArray()
            } ?: error("无法打开 ZIP 文件")
            runtime.installZip(bytes)
        }
    }
    AsterOptionsSheet("技能", if (conversationScope == null) "管理你的写作方法、参考资料与工作流程" else
        "最多选 4 个，模型按需读取；选择自动保存", onDismiss, Icons.Rounded.AutoAwesome) {
        AsterTextField(
            value = source,
            onValueChange = { source = it },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
            singleLine = false,
            maxLines = 3,
            label = "GitHub 技能链接",
            placeholder = "粘贴包含 SKILL.md 的目录链接",
            showClearButton = true,
            containerColor = Surface
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            AsterPillButton(
                text = "安装 / 更新",
                primary = true,
                enabled = !busy && source.isNotBlank(),
                onClick = {
                    val url = source.trim()
                    // 首次安装和更新说的是两件事，别用同一句「版本已更新」带过。
                    val alreadyInstalled = skills.any { it.sourceUrl == url }
                    action(if (alreadyInstalled) "技能已更新" else "技能已安装；可在输入选项中选择使用") { runtime.install(url) }
                },
                modifier = Modifier.weight(1f)
            )
            AsterPillButton(
                text = "导入 ZIP",
                enabled = !busy,
                onClick = { zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                modifier = Modifier.weight(1f)
            )
        }
        if (busy) AsterProgressBar()
        // 成功与失败必须能分开：加载失败/URL 非法和「已安装」长得一样就没法判断结果。
        notice?.let {
            Surface(
                color = if (noticeIsError) DangerSoft else SageSoft,
                shape = AsterShape.control,
                border = BorderStroke(1.dp, if (noticeIsError) Danger.copy(alpha = 0.3f) else Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    it,
                    color = if (noticeIsError) OnDangerSoft else OnSageSoft,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }
        if (skills.isEmpty() && !busy) {
            AsterEmptyState(
                icon = Icons.Rounded.AutoAwesome,
                title = "还没有安装技能",
                description = "安装后，可在普通对话与剧情中按需启用。"
            )
        }
        skills.forEach { skill ->
            key(skill.sourceUrl) {
                Surface(
                    shape = AsterShape.card,
                    color = Surface,
                    border = BorderStroke(1.dp, Hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(skill.name, style = MaterialTheme.typography.titleMedium, color = Ink)
                                Text(
                                    skill.description.ifBlank { "此技能未提供简介" },
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MutedInk
                                )
                            }
                            if (conversationScope != null) AsterSwitch(
                                checked = skill.sourceUrl in selected,
                                modifier = Modifier.testTag("skill-select-${skill.sourceUrl}"),
                                enabled = !busy && skill.enabled,
                                onCheckedChange = { checked ->
                                    val next = if (checked) selected + skill.sourceUrl else selected - skill.sourceUrl
                                    action("此对话的技能选择已保存") { runtime.select(conversationScope, next) }
                                }
                            )
                        }
                        val selectedHere = conversationScope != null && skill.sourceUrl in selected
                        Text(
                            when {
                                !skill.enabled -> "已停用${if (selectedHere) "，本次对话不会使用" else ""}"
                                skill.containsScripts -> "含脚本，仅读取说明与资料"
                                else -> "仅读取说明与资料"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedInk
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val detailOpen = detail == skill.sourceUrl
                            AsterPillButton(
                                text = if (detailOpen) "收起" else "详情",
                                compact = true,
                                selected = detailOpen,
                                onClick = { detail = if (detailOpen) null else skill.sourceUrl }
                            )
                            // 停用一个已勾选的技能时，把勾选一起取消：否则勾着却不会生效，本身自相矛盾。
                            AsterPillButton(
                                text = if (skill.enabled) "停用" else "启用",
                                compact = true,
                                enabled = !busy,
                                onClick = {
                                    action(if (skill.enabled) "技能已停用" else "技能已启用") {
                                        if (skill.enabled && conversationScope != null && skill.sourceUrl in selected) {
                                            runtime.select(conversationScope, selected - skill.sourceUrl)
                                        }
                                        runtime.enable(skill.sourceUrl, !skill.enabled)
                                    }
                                }
                            )
                            if (skill.sourceUrl.startsWith("https://")) {
                                AsterPillButton(
                                    text = "更新",
                                    compact = true,
                                    enabled = !busy,
                                    onClick = { action("技能已更新") { runtime.install(skill.sourceUrl) } }
                                )
                            }
                            AsterPillButton(
                                text = "删除",
                                compact = true,
                                destructive = true,
                                enabled = !busy,
                                onClick = { deleting = skill }
                            )
                        }
                        AnimatedVisibility(
                            visible = detail == skill.sourceUrl,
                            enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                            exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                        ) {
                            Surface(
                                color = Canvas,
                                shape = AsterShape.control,
                                border = BorderStroke(1.dp, Hairline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 220.dp)
                                        .verticalScroll(rememberScrollState())
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        "来源：${skill.sourceUrl}\n版本：${skill.sha256.take(12)}\n文件：${skill.files.size.takeIf { it > 0 } ?: 1}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MutedInk
                                    )
                                    if (skill.files.isNotEmpty()) {
                                        Text(
                                            skill.files.keys.sorted().joinToString("\n"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MutedInk
                                        )
                                    }
                                    Text(skill.content, style = MaterialTheme.typography.bodySmall, color = Ink)
                                }
                            }
                        }
                    }
                }
            }
        }
        Text("技能只会在需要时读取自己的说明与资料，不会在手机上运行代码。",
            style = MaterialTheme.typography.bodySmall, color = MutedInk)
    }
    deleting?.let { skill ->
        AdConfirmDialog(
            title = "删除 ${skill.name}？",
            message = "删除本机安装的技能包，已有聊天内容会保留。",
            confirmLabel = "删除",
            dismissLabel = "取消",
            icon = Icons.Rounded.DeleteOutline,
            destructive = true,
            onConfirm = { deleting = null; action("技能已删除") { runtime.remove(skill.sourceUrl) } },
            onDismiss = { deleting = null }
        )
    }
}
