package com.adong.adchat.ui.workspace

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.WorkspaceProject
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*

/** A starter only fills an unsaved editor. It has no model, injected files or external actions. */
internal enum class WorkspaceStart(
    val library: Boolean, val title: String, val description: String, val icon: ImageVector, val content: String
) {
    Study(false, "专题研读", "读资料，核对依据，整理待查问题", Icons.Rounded.School,
        "优先使用我提供的资料，注明引用的文件和段落。区分原文观点、你的推断和仍待核实之处。遇到互相矛盾的材料，保留分歧并解释各自依据。不要虚构出处。"),
    Novel(false, "长篇写作", "保留人物关系、叙事视角和时间线", Icons.Rounded.AutoStories,
        "遵循已经确认的人物关系、时间线与叙事视角。续写前核对上一场景的结尾。遇到设定矛盾，先指出冲突并提供可选改法。没有我的确认时，不替主角作出关键决定。"),
    Design(false, "产品迭代", "从用户反馈到改动方案和验收条件", Icons.Rounded.Architecture,
        "先明确使用场景和用户遇到的具体障碍，区分事实、推测和建议。结合已有反馈梳理影响范围，给出可实施的改动、验收步骤和回退办法。缺少数据时说明应当如何验证。"),
    Minutes(true, "会议纪要", "记录决定和责任分工", Icons.Rounded.EventNote,
        "## 时间与参与人\n\n\n## 已达成的决定\n\n1. 待补充\n\n## 后续行动\n\n| 事项 | 负责人 | 截止日期 |\n| --- | --- | --- |\n|  |  |  |\n\n## 待确认\n\n- 下次跟进时间"),
    Article(true, "文章大纲", "梳理主张、论据与结尾", Icons.Rounded.EditNote,
        "## 写给谁\n\n\n## 想说明什么\n\n\n## 开头\n\n\n## 主要内容\n\n1. 观点与例子\n2. 另一种看法\n3. 我的判断\n\n## 结尾\n\n\n## 参考资料\n\n- 资料名称与出处"),
    Scene(true, "场景手记", "从人物写到故事转折", Icons.Rounded.TheaterComedy,
        "## 时间与地点\n\n\n## 在场人物\n\n\n## 这一场的目标\n\n\n## 发生了什么\n\n\n## 关键对白\n\n\n## 下一场的线索\n\n")
}

internal fun WorkspaceViewModel.startFrom(start: WorkspaceStart) {
    if (busy || editingProject != null || draft != null || library != start.library) return
    if (start.library) {
        createNote()
        draft?.let { editWriting(it.copy(title = start.title, text = start.content)) }
    } else {
        editingProject = WorkspaceProject(name = start.title, instructions = start.content)
    }
}

@Composable
internal fun WorkspaceStarts(
    workspace: WorkspaceViewModel, library: Boolean, onDismiss: (() -> Unit)? = null
) {
    val options = remember(library) { WorkspaceStart.entries.filter { it.library == library } }
    val title = if (library) "从文稿模板开始" else "从项目模板开始"
    val hint = if (library) "填入标题和正文结构，自动保留为本地草稿。" else "先填入项目名称和写作要求，编辑后再保存。"
    val focus = LocalFocusManager.current
    fun select(option: WorkspaceStart) {
        focus.clearFocus()
        workspace.startFrom(option)
    }
    if (onDismiss != null) {
        AdActionSheet(title, hint,
            options.map { AdActionOption(it.name, it.title, it.description, it.icon, enabled = !workspace.busy) },
            onAction = { action ->
                onDismiss()
                options.find { it.name == action.id }?.let(::select)
            }, onDismiss = onDismiss, headerIcon = Icons.Rounded.DashboardCustomize)
        return
    }
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
        contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PortfolioCover(if (library) Icons.Rounded.AutoStories else Icons.Rounded.FolderOpen,
                Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall, color = Ink)
            Text(hint, style = MaterialTheme.typography.bodyMedium, color = MutedInk)
            Spacer(Modifier.height(12.dp))
            options.forEach { option ->
                HorizontalDivider(color = Hairline)
                WorkspaceRow(option.icon, option.title, option.description, onClick = { select(option) })
            }
        }
    }
}
