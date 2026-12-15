package com.adong.adchat.ui.screens

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.adong.adchat.data.backup.*
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.rp.RpViewModel
import com.adong.adchat.ui.theme.*
import com.adong.adchat.ui.theme.Surface
import com.adong.adchat.ui.workspace.WorkspaceViewModel
import kotlinx.coroutines.*
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal enum class TransferStep(val title: String) {
    Create("创建加密备份"), Select("恢复备份"), Save("保存备份文件"),
    Review("核对备份内容"), Done("操作完成")
}

internal class BackupModel(application: Application) : AndroidViewModel(application) {
    var step by mutableStateOf<TransferStep?>(null)
        private set
    var selected by mutableStateOf(BackupSection.entries.toSet())
    var pendingFile by mutableStateOf<Uri?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var status by mutableStateOf("")
        private set
    var counts by mutableStateOf<List<Pair<String, Int>>>(emptyList())
        private set
    var created by mutableLongStateOf(0L)
        private set
    val busy get() = status.isNotEmpty()
    var receipt by mutableStateOf("")
        private set
    private var preview: BackupContent? = null
    private var encrypted: ByteArray? = null
    private val resolver get() = getApplication<Application>().contentResolver

    fun reset(next: TransferStep? = null) {
        if (busy) return
        preview = null
        encrypted?.fill(0)
        encrypted = null
        receipt = ""
        pendingFile = null
        selected = BackupSection.entries.toSet()
        counts = emptyList()
        created = 0L
        error = null
        step = next
    }

    fun pickerFailed() { error = "无法打开文件选择器，请检查系统文件应用" }

    private fun checkDocument(uri: Uri) {
        require(uri.scheme == "content" && !uri.authority.isNullOrBlank() &&
            uri.authority != getApplication<Application>().packageName + ".files") { "请选择系统文件中的备份" }
    }

    fun select(uri: Uri?) {
        if (busy || uri == null) return
        error = null
        pendingFile = uri
    }

    private fun run(label: String, block: suspend () -> Unit) {
        if (busy) return
        status = label
        error = null
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = when (failure) {
                    is IllegalArgumentException -> failure.message?.take(120)
                    is SecurityException -> "文件权限已失效，请重新选择"
                    else -> null
                } ?: "操作未完成，请检查文件、访问权限与设备剩余空间"
            } finally {
                status = ""
            }
        }
    }

    private fun checkReady(vm: MainViewModel, rp: RpViewModel, workspace: WorkspaceViewModel) {
        require(vm.conversationsLoaded && !vm.isChatLoading && !vm.isChatAttachmentLoading &&
            !vm.isTemporaryChat && !rp.generating && !workspace.busy && !rp.cardDesk.busy) {
            "请先结束临时对话或等待当前任务完成"
        }
        require(workspace.editingProject == null && workspace.draft == null && rp.cardDesk.editor == null) {
            "请先保存正在编辑的项目、文稿或角色卡"
        }
    }

    fun seal(vm: MainViewModel, rp: RpViewModel, workspace: WorkspaceViewModel, password: CharArray) =
        run("正在整理并加密资料") {
            try {
                checkReady(vm, rp, workspace)
                require(BackupSection.Chats !in selected || !vm.hasUnreadableChats) { "部分对话无法读取，请先检查，或只选择其他类型" }
                val chats = vm.conversations.toList()
                val sections = selected
                val result = withContext(Dispatchers.IO) {
                    val repo = BackupRepository(getApplication(), rp.transferStore)
                    val snapshot = repo.collect(sections, chats)
                    Triple(repo.export(snapshot, password), snapshot.counts, snapshot.createdAt)
                }
                encrypted = result.first
                counts = result.second
                created = result.third
                step = TransferStep.Save
            } finally {
                password.fill(0.toChar())
            }
        }

    fun write(uri: Uri?) {
        val bytes = encrypted ?: return
        if (uri == null || step != TransferStep.Save) return
        run("正在写入并核对文件") {
            val verified = withContext(Dispatchers.IO) {
                checkDocument(uri)
                val output = resolver.openOutputStream(uri, "wt") ?: error("write")
                output.use { it.write(bytes) }
                val digest = MessageDigest.getInstance("SHA-256")
                val expected = digest.digest(bytes)
                val stream = try { resolver.openInputStream(uri) } catch (_: SecurityException) { null }
                stream?.use { input ->
                    val buffer = ByteArray(16_384)
                    var total = 0
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= bytes.size) { "写入后校验不一致，请更换保存位置" }
                        digest.update(buffer, 0, n)
                    }
                    require(expected.contentEquals(digest.digest())) { "写入后校验不一致，请更换保存位置" }
                    true
                } ?: false
            }
            receipt = if (verified) "加密备份已保存，文件校验通过。" else "备份已写入，文件提供方未允许回读。请用恢复入口核对文件。"
            bytes.fill(0)
            encrypted = null
            step = TransferStep.Done
        }
    }

    fun verify(password: CharArray, rp: RpViewModel) = run("正在验证密码与文件完整性") {
        try {
            val uri = requireNotNull(pendingFile)
            val result = withContext(Dispatchers.IO) {
                checkDocument(uri)
                val repo = BackupRepository(getApplication(), rp.transferStore)
                resolver.openInputStream(uri)?.use { repo.preview(it, password) } ?: error("read")
            }
            preview = result
            counts = result.counts
            created = result.createdAt
            step = TransferStep.Review
        } finally {
            password.fill(0.toChar())
        }
    }

    fun apply(vm: MainViewModel, rp: RpViewModel, workspace: WorkspaceViewModel) {
        val source = preview ?: return
        run("正在添加独立副本") {
            checkReady(vm, rp, workspace)
            val copies = withContext(Dispatchers.IO + NonCancellable) {
                BackupRepository(getApplication(), rp.transferStore).restore(source)
            }
            preview = null
            vm.acceptRestored(copies.chats)
            rp.acceptRestored(copies.sessions)
            workspace.reloadAfterImport()
            receipt = "已添加副本，原资料保留。请核对模型、项目资料和角色权限后再开始对话。"
            step = TransferStep.Done
        }
    }
}

@Composable
internal fun BackupCenter(model: BackupModel, vm: MainViewModel) {
    val step = model.step ?: return
    val rp: RpViewModel = viewModel()
    val workspace: WorkspaceViewModel = viewModel()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream"), model::write)
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), model::select)
    AsterPanel(onDismiss = { model.reset() }, consumeBack = { model.busy }, secure = true) { finish ->
        val focus = LocalFocusManager.current
        Column(Modifier.fillMaxSize().testTag("backup-center")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AsterIconButton(Icons.Rounded.Close, "关闭备份", { finish {} }, enabled = !model.busy)
                AsterScene(step.title, "transfer-title", Modifier.weight(1f)) { title ->
                    Text(title, style = MaterialTheme.typography.titleLarge, color = Ink, modifier = Modifier.fillMaxWidth())
                }
            }
            AsterReveal(model.busy, label = "transfer-progress") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(model.status, color = AccentInk, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = AccentInk, trackColor = Hairline)
                }
            }
            AsterReveal(model.error != null, label = "transfer-error") {
                Text(model.error.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = Danger,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Assertive })
            }
            AsterScene(step, "transfer-step", Modifier.weight(1f).fillMaxWidth(), depth = { it.ordinal }) { page ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (page) {
                        TransferStep.Create, TransferStep.Select -> BackupForm(model, page == TransferStep.Create,
                            choose = { runCatching { open.launch(arrayOf("*/*")) }.onFailure { model.pickerFailed() } },
                            confirm = { password ->
                                focus.clearFocus()
                                if (page == TransferStep.Create) model.seal(vm, rp, workspace, password)
                                else model.verify(password, rp)
                            })
                        TransferStep.Save, TransferStep.Review, TransferStep.Done -> {
                            BackupSummary(model, page)
                            when (page) {
                                TransferStep.Save -> AsterPillButton("选择保存位置", {
                                    runCatching { save.launch("Aster-${LocalDate.now()}.aster") }.onFailure { model.pickerFailed() }
                                }, Modifier.fillMaxWidth(), enabled = !model.busy, primary = true, icon = Icons.Rounded.SaveAlt)
                                TransferStep.Review -> AsterPillButton("确认添加副本", { model.apply(vm, rp, workspace) },
                                    Modifier.fillMaxWidth(), enabled = !model.busy, primary = true, icon = Icons.Rounded.LibraryAdd)
                                else -> AsterPillButton("完成", { finish {} }, Modifier.fillMaxWidth(), primary = true)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupForm(model: BackupModel, create: Boolean, choose: () -> Unit, confirm: (CharArray) -> Unit) {
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val valid = password.length in 8..128 && password.isNotBlank()
    if (create) {
        Text("选择要带走的文字资料", style = MaterialTheme.typography.titleMedium, color = Ink)
        Column(Modifier.fillMaxWidth().background(Surface, AsterShape.card)) {
            BackupSection.entries.forEach { option ->
                val checked = option in model.selected
                Row(Modifier.fillMaxWidth().clip(AsterShape.control)
                    .toggleable(checked, enabled = !model.busy, role = Role.Checkbox) {
                        model.selected = if (it) model.selected + option else model.selected - option
                    }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(option.title, style = MaterialTheme.typography.titleSmall, color = Ink)
                        Text(option.detail, style = MaterialTheme.typography.bodySmall, color = MutedInk)
                    }
                    Checkbox(checked, null, Modifier.padding(start = 10.dp).clearAndSetSemantics {})
                }
            }
        }
        Text("仅备份已保存的文字。临时对话、聊天和角色卡草稿、媒体原件、二进制附件、用量、剧情记忆与变量、独立人设与预设、连接配置和脚本授权不会迁移。单次上限 32 MiB，单项 6 MiB，加密前压缩包 12 MiB。",
            color = MutedInk, style = MaterialTheme.typography.bodySmall)
    } else {
        AsterPillButton(if (model.pendingFile == null) "选择 .aster 备份文件" else "已选择文件 · 重新选择",
            choose, Modifier.fillMaxWidth(), enabled = !model.busy, icon = Icons.Rounded.FolderOpen)
        Text("只打开来自可信来源的文件。密码验证后先核对内容，确认前不会修改本机资料。",
            color = MutedInk, style = MaterialTheme.typography.bodyMedium)
    }
    AsterTextField(password, { password = it }, Modifier.fillMaxWidth().testTag("backup-password"),
        label = if (create) "设置备份密码" else "备份密码", placeholder = "8 至 128 位", enabled = !model.busy,
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
    if (create) {
        AsterTextField(repeat, { repeat = it }, Modifier.fillMaxWidth().testTag("backup-confirm"), label = "确认密码",
            isError = repeat.isNotEmpty() && repeat != password, enabled = !model.busy, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        Text(if (repeat.isNotEmpty() && repeat != password) "两次密码不一致" else "请另行保管密码。忘记密码后，Aster 无法恢复此文件。",
            color = if (repeat.isNotEmpty() && repeat != password) Danger else MutedInk, style = MaterialTheme.typography.bodySmall)
    }
    AsterPillButton(if (create) "加密并预览" else "验证备份", { confirm(password.toCharArray()) },
        Modifier.fillMaxWidth().padding(bottom = 10.dp), primary = true,
        enabled = !model.busy && valid && if (create) password == repeat && model.selected.isNotEmpty() else model.pendingFile != null)
}

@Composable
private fun BackupSummary(model: BackupModel, page: TransferStep) {
    val date = remember(model.created) {
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(model.created))
    }
    Text(when (page) {
        TransferStep.Save -> "文件已加密，选择位置后才会写入。"
        TransferStep.Review -> "将以下内容作为副本添加。重复恢复会产生多份记录，相同创作配方只保留一份。"
        else -> model.receipt
    }, style = MaterialTheme.typography.titleMedium, color = Ink)
    Text("备份时间 · $date", color = MutedInk, style = MaterialTheme.typography.bodyMedium)
    Column(Modifier.fillMaxWidth().background(Surface, AsterShape.card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        model.counts.forEach { (title, count) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Ink, modifier = Modifier.weight(1f))
                Text(count.toString(), color = AccentInk, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
    if (page == TransferStep.Review) {
        Text("项目资料默认不随请求发送，服务绑定和脚本授权不会恢复。请在使用前核对导入的项目指令、世界书和角色内容。",
            color = MutedInk, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun PrivacyNotes(vm: MainViewModel) {
    val profile = vm.turnProfile
    val destination = profile.publicOrigin() ?: "尚未设置"
    val entries = listOf(
        "本机记录" to "普通对话、项目、文稿和剧情保存在应用数据中。卸载或清除数据会移除这些记录，换机前请先备份。临时对话退出后不保留本段聊天记录。",
        "模型请求" to "当前对话的服务地址为 $destination。发送时，服务可能收到相关历史、指令、附件和本轮资料。输入建议、联网搜索、绘图可使用单独的服务。请核对各服务的数据处理方式。",
        "星岛与分享" to "星岛是可选功能。主动点按可读取剪贴板，框选快问会使用屏幕选区。分享的链接可交给下载工具解析。请避开含凭据或私人信息的区域。",
        "在线更新" to "检查更新时访问 GitHub Releases。检查请求不附加对话或 API Key，自动检查可在软件更新中关闭。",
        "备份与导出" to "个人资料备份使用独立密码。另行导出的 JSON、Markdown、图片和文档由你选择保存位置，可能包含隐私内容。"
    )
    var expanded by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth().background(Surface, AsterShape.card).padding(horizontal = 16.dp)) {
        entries.forEachIndexed { index, entry ->
            if (index > 0) HorizontalDivider(color = Hairline)
            val active = index == expanded
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(AsterShape.control)
                .semantics { stateDescription = if (active) "已展开" else "已收起" }
                .clickable(role = Role.Button) { expanded = if (active) -1 else index },
                verticalAlignment = Alignment.CenterVertically) {
                Text(entry.first, color = Ink, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                val rotation by animateFloatAsState(if (active) 180f else 0f,
                    animationSpec = AsterSpring.motion(LocalAsterMotionEnabled.current) { AsterSpring.spatial() },
                    label = "privacy-disclosure")
                Icon(Icons.Rounded.ExpandMore, null, Modifier.graphicsLayer { rotationZ = rotation }, tint = MutedInk)
            }
            AsterReveal(active, label = "privacy-description") {
                Text(entry.second, color = MutedInk, modifier = Modifier.padding(bottom = 16.dp),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
