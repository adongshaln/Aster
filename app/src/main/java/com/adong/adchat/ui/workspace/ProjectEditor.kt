package com.adong.adchat.ui.workspace

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.DocumentImport
import com.adong.adchat.data.SkillRuntime
import com.adong.adchat.data.WorkspaceMaterial
import com.adong.adchat.data.WorkspaceProject
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.Ink
import com.adong.adchat.ui.theme.MutedInk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ProjectEditor(
    workspace: WorkspaceViewModel,
    vm: MainViewModel,
    project: WorkspaceProject,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier
) {
    val existing = workspace.store.project(project.id) != null
    val focus = LocalFocusManager.current
    val context = LocalContext.current.applicationContext
    val skills by produceState(emptyList<Pair<String, String>>(), context) {
        value = withContext(Dispatchers.IO) {
            runCatching { SkillRuntime.persistent(context).listInstalled().filter { it.enabled }.map { it.sourceUrl to it.name } }
                .getOrDefault(emptyList())
        }
    }
    var options by remember { mutableStateOf("") }
    var activeReference by remember { mutableStateOf<WorkspaceMaterial?>(null) }
    var removeReference by remember { mutableStateOf<WorkspaceMaterial?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(workspace::importMaterial)
    }
    fun update(change: (WorkspaceProject) -> WorkspaceProject) {
        workspace.editingProject = change(workspace.editingProject ?: return)
    }
    fun choose(category: String) {
        focus.clearFocus()
        options = category
    }
    Column(modifier.fillMaxSize()) {
        DetailHeader(if (existing) "编辑项目" else "新建项目", onBack) {
            AsterPillButton("保存", workspace::saveProject, enabled = project.name.isNotBlank() && !workspace.busy,
                primary = true, compact = true)
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                AsterTextField(project.name, { name -> update { it.copy(name = name) } },
                    label = "项目名称", placeholder = "例如，旅行手记", modifier = Modifier.fillMaxWidth())
            }
            item {
                AsterTextField(project.instructions, { instructions -> update { it.copy(instructions = instructions) } },
                    singleLine = false, minLines = 4, maxLines = 10, label = "项目指令",
                    placeholder = "写下目标、背景和回答偏好", modifier = Modifier.fillMaxWidth())
            }
            item {
                AsterSectionLabel("参考资料")
                Spacer(Modifier.height(8.dp))
                Text("资料保存在本机。项目指令和开启默认引用的资料会随对话发送至所选模型服务。导入文件只提取文字，默认不发送。",
                    color = MutedInk, style = MaterialTheme.typography.bodySmall)
            }
            items(project.materials, key = { it.id }) { ref ->
                WorkspaceRow(Icons.AutoMirrored.Rounded.Article, ref.name, "${ref.text.length} 字符 · " +
                    if (ref.enabled) "默认引用" else "按需引用",
                    onClick = { activeReference = ref },
                    trailing = {
                        AsterSwitch(ref.enabled, { enabled ->
                            update { p ->
                                p.copy(materials = p.materials.map { if (it.id == ref.id) it.copy(enabled = enabled) else it })
                            }
                        })
                        AsterIconButton(Icons.Rounded.DeleteOutline, "移除资料 ${ref.name}", { removeReference = ref })
                    }
                )
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AsterPillButton("导入文件", {
                        focus.clearFocus()
                        picker.launch(DocumentImport.mimeTypes)
                    }, Modifier.weight(1f), enabled = !workspace.busy, icon = Icons.Rounded.AttachFile)
                    AsterPillButton("添加文本", {
                        focus.clearFocus()
                        activeReference = WorkspaceMaterial(name = "", text = "", enabled = false)
                    }, Modifier.weight(1f), icon = Icons.Rounded.EditNote)
                }
            }
            item { AsterSectionLabel("项目偏好") }
            item {
                val service = vm.profiles.firstOrNull { it.id == project.profileId }
                WorkspaceRow(Icons.Rounded.Hub, project.model.ifBlank { "跟随默认模型" },
                    service?.let { "新对话使用 ${it.name}" } ?: if (project.profileId.isBlank()) "为新对话选择模型" else "原连接已移除，请重新选择",
                    onClick = { choose("model") },
                    trailing = if (project.profileId.isNotBlank()) {
                        { AsterIconButton(Icons.Rounded.RestartAlt, "跟随默认模型", {
                            update { it.copy(profileId = "", model = "") }
                        }) }
                    } else null
                )
            }
            item {
                WorkspaceRow(Icons.Rounded.Public, "世界书",
                    if (project.lorebookIds.isEmpty()) "选择背景和角色设定" else "已选 ${project.lorebookIds.size} 本",
                    { choose("books") })
            }
            item {
                WorkspaceRow(Icons.Rounded.Extension, "技能",
                    if (project.skillSources.isEmpty()) "从已安装的技能中选择" else "已选 ${project.skillSources.size} 项",
                    { choose("skills") })
            }
        }
    }
    when (options) {
        "model" -> QuickModelSwitcher(
            kind = RouteKind.Chat, vm = vm, onDismiss = { options = "" }, onManageApis = onOpenSettings,
            routeProfileId = project.profileId.ifBlank { vm.defaultChatProfile.id },
            routeModel = project.model.ifBlank { vm.defaultChatProfile.chatModel },
            onSelectChatModel = { id, model -> update { it.copy(profileId = id, model = model) } }
        )
        "books", "skills" -> {
            val books = options == "books"
            val items = if (books) vm.lorebooks.map { it.id to it.name } else skills
            val selected = if (books) project.lorebookIds else project.skillSources
            val stale = selected.filterNot { id -> items.any { it.first == id } }
            AsterOptionsSheet(if (books) "项目世界书" else "项目技能", "保存后，项目内对话从下一条消息起使用这些选项。", { options = "" }) {
                if (items.isEmpty()) Text(if (books) "先在对话的输入选项中导入世界书。" else "先在设置中安装并开启技能。",
                    color = MutedInk, style = MaterialTheme.typography.bodyMedium)
                (items + stale.map { it to "已不可用，点按移除" }).forEach { (id, name) ->
                    val checked = id in selected
                    WorkspaceRow(if (books) Icons.Rounded.Public else Icons.Rounded.Extension, name, "",
                        onClick = {
                            val next = if (checked) selected - id else selected + id
                            update { if (books) it.copy(lorebookIds = next) else it.copy(skillSources = next) }
                        }, selected = checked, trailing = { AsterCheckCircle(checked) })
                }
                AsterPillButton("完成", { options = "" }, Modifier.fillMaxWidth(), primary = true)
            }
        }
    }
    activeReference?.let { source ->
        var ref by remember(source.id) { mutableStateOf(source) }
        var confirmDiscard by remember(source.id) { mutableStateOf(false) }
        AsterOptionsSheet("编辑资料", "可在每次发送前更改引用范围。", {
            if (ref != source) confirmDiscard = true else activeReference = null
        }) {
            AsterTextField(ref.name, { ref = ref.copy(name = it) }, label = "资料名称", modifier = Modifier.fillMaxWidth())
            AsterTextField(ref.text, { ref = ref.copy(text = it) }, label = "正文", singleLine = false,
                minLines = 5, maxLines = 12, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("默认引用", Modifier.weight(1f), color = Ink)
                AsterSwitch(ref.enabled, { ref = ref.copy(enabled = it) })
            }
            AsterPrimaryButton("完成", {
                update { p ->
                    val refs = if (p.materials.any { it.id == ref.id }) p.materials.map { if (it.id == ref.id) ref else it }
                        else p.materials + ref
                    p.copy(materials = refs)
                }
                activeReference = null
            }, Modifier.fillMaxWidth(), enabled = ref.name.isNotBlank() && ref.text.isNotBlank())
        }
        if (confirmDiscard) AdConfirmDialog(
            "放弃这次资料编辑？", "当前资料的修改将不会保存。", "放弃修改", "继续编辑", Icons.Rounded.Edit,
            { activeReference = null }, { confirmDiscard = false }, destructive = true)
    }
    removeReference?.let { ref ->
        AdConfirmDialog("移除这份资料？", "保存项目后将移除“${ref.name}”。设备上的原文件会保留。", "移除", "取消",
            Icons.Rounded.DeleteOutline, {
                update { p -> p.copy(materials = p.materials.filterNot { it.id == ref.id }) }
                removeReference = null
            }, { removeReference = null }, destructive = true)
    }
}
