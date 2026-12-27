package com.adong.adchat.ui.workspace

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.adong.adchat.data.*
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private data class WorkspaceScene(
    val editing: WorkspaceProject?, val detail: WorkDetail?, val project: WorkspaceProject?, val writing: Boolean
) {
    val depth get() = when {
        editing != null || writing -> 3
        detail != null -> 2
        project != null -> 1
        else -> 0
    }
    val key get() = when {
        editing != null -> "project:${editing.id}"
        writing -> "write:${detail?.entry?.id}"
        detail != null -> "read:${detail.entry.id}:${detail.version.number}"
        project != null -> "folder:${project.id}"
        else -> "index"
    }
}

@Composable
fun WorkspaceScreen(
    workspace: WorkspaceViewModel,
    vm: MainViewModel,
    onOpenDrawer: () -> Unit,
    onNewChat: (WorkspaceProject) -> Unit,
    onConversation: (String, Long?) -> Unit,
    onReference: (ChatFileAttachment) -> Unit,
    onReferenceImage: (GeneratedImage) -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenArtwork: ((GeneratedImage) -> Unit)? = null,
    onSwitchSection: ((Boolean) -> Unit)? = null,
    libraryPage: Boolean = workspace.library
) {
    val store = workspace.store
    // AnimatedContent keeps both destinations alive. Freeze the outgoing selection during the fade.
    val active = libraryPage == workspace.library
    var lastProject by remember(libraryPage) { mutableStateOf(workspace.projectId) }
    var lastDetail by remember(libraryPage) { mutableStateOf(workspace.detail) }
    if (active) SideEffect {
        lastProject = workspace.projectId
        lastDetail = workspace.detail
    }
    val project = if (libraryPage) null else store.project(if (active) workspace.projectId else lastProject)
    val detail = if (active) workspace.detail else lastDetail
    val indexState = rememberLazyListState()
    val contentState = rememberLazyListState()
    var kind by rememberSaveable(libraryPage) { mutableIntStateOf(0) }
    val scope = store.project(workspace.libraryProjectId)
    LaunchedEffect(workspace.query, kind, libraryPage, workspace.onlyProject) { indexState.scrollToItem(0) }
    LaunchedEffect(project?.id, workspace.projectQuery) { contentState.scrollToItem(0) }
    val chats = vm.conversations.toList()
    val images = vm.images.toList()
    val saved = workspace.saved
    val catalog by produceState(emptyList<WorkEntry>(), chats, images, saved) {
        value = withContext(Dispatchers.Default) { workCatalog(chats, images, saved) }
    }
    LaunchedEffect(workspace) { workspace.ensureLoaded() }
    LaunchedEffect(workspace.notice) {
        workspace.notice?.let {
            workspace.notice = null
            vm.showNotice(it)
        }
    }

    val editingProject = workspace.editingProject
    val focus = LocalFocusManager.current
    var discard by remember { mutableStateOf(false) }
    fun cancelEdit() {
        workspace.editingProject = null
        if (workspace.draft != null) workspace.stopWriting(keep = false)
    }
    fun back() {
        focus.clearFocus()
        when {
            editingProject != null -> {
                val original = store.project(editingProject.id) ?: WorkspaceProject(
                    id = editingProject.id, name = "", updatedAt = editingProject.updatedAt)
                if (original != editingProject) discard = true else cancelEdit()
            }
            workspace.draft != null && workspace.busy -> Unit
            workspace.draft != null -> if (workspace.draft != detail?.version) discard = true else cancelEdit()
            detail != null -> workspace.closeWork()
            else -> workspace.openProject(null)
        }
    }
    BackHandler(enabled = active && (editingProject != null || detail != null || project != null)) { back() }
    if (discard && workspace.draft != null) AdModalDialog(
        title = "离开文稿？", subtitle = "保留草稿后可从作品库继续编辑，已保存的版本不会改变。",
        icon = Icons.Rounded.EditNote, onDismiss = { discard = false },
        content = {
            AsterPillButton("保留草稿", rememberAdDialogDismissAction {
                discard = false
                workspace.stopWriting(keep = true)
            }, Modifier.fillMaxWidth(), primary = true)
        },
        actions = {
            AsterPillButton("继续编辑", rememberAdDialogDismissAction { discard = false }, Modifier.weight(1f))
            AsterPillButton("放弃修改", rememberAdDialogDismissAction {
                discard = false
                cancelEdit()
            }, Modifier.weight(1f), destructive = true)
        }
    ) else if (discard) AdConfirmDialog(
        title = "放弃未保存的修改？",
        message = "上次保存的内容和历史版本会保留。",
        confirmLabel = "放弃修改", dismissLabel = "继续编辑", icon = Icons.Rounded.Edit,
        onConfirm = { discard = false; cancelEdit() }, onDismiss = { discard = false }, destructive = true
    )
    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        val wide = maxWidth >= 760.dp
        val indexWidth = (maxWidth * 0.34f).coerceIn(314.dp, 396.dp)
        val scene = WorkspaceScene(editingProject, detail, project, workspace.draft != null && detail != null)
        AsterScene(scene, "workspace", Modifier.fillMaxSize(), identity = { it.key }, depth = { it.depth }) { pane ->
            val split = wide && !pane.writing
            when {
                pane.editing != null -> ProjectEditor(workspace, vm, pane.editing, ::back, onOpenSettings,
                    Modifier.widthIn(max = 720.dp))
                pane.writing && pane.detail != null -> WorkWriter(workspace, pane.detail, ::back)
                else -> Row(Modifier.fillMaxSize()) {
                    if (split || pane.project == null && pane.detail == null) {
                        Box(if (split) Modifier.width(indexWidth) else Modifier.weight(1f)) {
                            WorkspaceIndex(workspace, chats, catalog, onOpenDrawer, onSwitchSection, libraryPage,
                                indexState, scope, kind) { kind = it }
                        }
                        if (split) VerticalDivider(color = Hairline)
                    }
                    if (split || pane.project != null || pane.detail != null) {
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            when {
                                pane.detail != null -> WorkReader(workspace, pane.detail, chats, ::back, onConversation,
                                    onReference, onReferenceImage, onOpenArtwork)
                                pane.project != null -> key(pane.project.id) {
                                    ProjectContents(workspace, pane.project, chats, catalog, ::back, onNewChat, onConversation, contentState)
                                }
                                else -> WorkspaceStarts(workspace, libraryPage)
                            }
                        }
                    }
                }
            }
        }
        AsterReveal(workspace.busy, Modifier.align(Alignment.TopCenter), "workspace-busy") {
            AsterProgressBar(height = 2.dp, color = Accent, trackColor = Hairline)
        }
    }
}

private val draftTime = java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm")

internal fun WritingDraftHeader.summary(): String {
    val local = java.time.Instant.ofEpochMilli(changedAt).atZone(java.time.ZoneId.systemDefault())
    return "草稿 · $characters 字符 · ${local.format(draftTime)}"
}

@Composable
private fun WorkspaceIndex(
    workspace: WorkspaceViewModel,
    conversations: List<Conversation>,
    catalog: List<WorkEntry>,
    onOpenDrawer: () -> Unit,
    onSwitchSection: ((Boolean) -> Unit)?,
    library: Boolean,
    state: LazyListState,
    scope: WorkspaceProject?,
    kind: Int,
    setKind: (Int) -> Unit
) {
    val projects = workspace.store.projects
    val query = workspace.query.trim()
    val focus = LocalFocusManager.current
    val labels = listOf("全部", "文稿", "文件", "图片")
    val chatsByProject = rememberChatGroups(workspace.store, conversations)
    val matches = matchingWorks(workspace, catalog, query)
    val worksByProject = rememberWorkGroups(workspace.store, catalog)
    val matchingByProject = rememberWorkGroups(workspace.store, matches)
    val visibleProjects by produceState(projects, projects, query, chatsByProject, matchingByProject, library) {
        value = when {
            library -> emptyList()
            query.isEmpty() -> projects
            else -> withContext(Dispatchers.Default) {
                delay(100)
                projects.filter { p ->
                    p.name.contains(query, true) || p.instructions.contains(query, true) ||
                        p.materials.any { it.matches(query) } ||
                        chatsByProject[p.id].orEmpty().any { it.matchesQuery(query) } ||
                        matchingByProject[p.id].orEmpty().isNotEmpty()
                }
            }
        }
    }
    val scoped = library && scope != null && workspace.onlyProject
    val results = if (scoped) matchingByProject[scope?.id].orEmpty() else matches
    val visibleWorks = remember(results, kind, library) {
        if (!library) emptyList() else results.filter { kind == 0 || it.kind == labels[kind] }
    }
    var choosingStarter by rememberSaveable(library) { mutableStateOf(false) }
    if (choosingStarter) WorkspaceStarts(workspace, library) { choosingStarter = false }
    var deleteDraft by remember { mutableStateOf<WritingDraftHeader?>(null) }
    deleteDraft?.let { item ->
        AdConfirmDialog("删除草稿？", "只删除「${item.title.ifBlank { "未命名文稿" }}」的这份草稿，历史版本会保留。",
            "删除草稿", "取消", Icons.Rounded.DeleteOutline,
            { deleteDraft = null; workspace.deleteDraft(item.id) }, { deleteDraft = null }, destructive = true)
    }
    val draftIndex = if (library && kind <= 1) workspace.draftIndex else emptyList()
    val drafts by key(query, draftIndex) {
        produceState<List<WritingDraftHeader>?>(if (query.isEmpty() || draftIndex.isEmpty()) draftIndex else null) {
            if (value == null) {
                delay(120)
                value = workspace.searchDrafts(draftIndex, query)
            }
        }
    }
    val visibleDrafts = if (scoped) drafts.orEmpty().filter { it.projectId == scope?.id } else drafts.orEmpty()
    val create = {
        focus.clearFocus()
        if (library) workspace.createNote() else workspace.editingProject = WorkspaceProject(name = "")
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().liquidHeader().heightIn(min = 60.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            AsterIconButton(Icons.Rounded.Menu, "打开侧栏", onOpenDrawer)
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                listOf("项目", "作品库").forEachIndexed { index, label ->
                    val chosen = library == (index == 1)
                    val tint by animateColorAsState(if (chosen) AccentSoft else Color.Transparent,
                        AsterSpring.motion(LocalAsterMotionEnabled.current) { AsterSpring.editorial() }, label = "workspace-tab")
                    Text(label, Modifier.clip(AsterShape.control).background(tint).semantics { selected = chosen }
                        .clickable(enabled = !chosen, role = Role.Tab) {
                            focus.clearFocus()
                            if (onSwitchSection != null) onSwitchSection(!library)
                            else if (library) workspace.showProjects() else workspace.showLibrary()
                        }.padding(horizontal = 11.dp, vertical = 10.dp), maxLines = 1,
                        style = MaterialTheme.typography.titleMedium, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (chosen) AccentInk else MutedInk)
                }
            }
            AsterIconButton(Icons.Rounded.DashboardCustomize, if (library) "文稿模板" else "项目模板",
                { focus.clearFocus(); choosingStarter = true }, enabled = !workspace.busy)
            AsterIconButton(Icons.Rounded.Add, if (library) "新建文稿" else "新建项目", create, enabled = !workspace.busy)
        }
        WorkspaceSearch(workspace.query, if (library) "搜索作品名称和正文" else "搜项目、资料、对话") { workspace.query = it }
        if (library && scope != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.FolderOpen, null, tint = AccentInk, modifier = Modifier.size(18.dp))
                Text(if (scoped) scope.name else "全部项目", Modifier.weight(1f).padding(horizontal = 8.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ink, style = MaterialTheme.typography.labelLarge)
                TextButton(onClick = { workspace.onlyProject = !scoped; setKind(0) },
                    modifier = Modifier.testTag("workspace-library-scope")) {
                    Text(if (scoped) "查看全部" else "仅此项目", color = AccentInk)
                }
            }
        }
        if (library) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(labels.size) { index ->
                AsterPillButton(labels[index], { setKind(index) }, compact = true, selected = kind == index)
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = state,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (visibleDrafts.isNotEmpty()) {
                item(key = "drafts-title") {
                    Text("继续写作 · ${visibleDrafts.size} 份草稿", color = AccentInk, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                }
                items(visibleDrafts, key = { "draft:${it.id}" }) { item ->
                    Box(if (LocalAsterMotionEnabled.current) Modifier.animateItem() else Modifier) {
                        WorkspaceRow(Icons.Rounded.EditNote, item.title.ifBlank { "未命名文稿" },
                            item.summary(), {
                                focus.clearFocus()
                                workspace.resumeWriting(item.id, catalog)
                            }, trailing = {
                                AsterIconButton(Icons.Rounded.DeleteOutline, "删除这份草稿", { deleteDraft = item })
                            })
                    }
                }
                item(key = "drafts-divider") { HorizontalDivider(color = Hairline) }
            }
            if (if (library) visibleWorks.isEmpty() && visibleDrafts.isEmpty() else visibleProjects.isEmpty()) {
                item {
                    if (drafts == null) return@item
                    val filtered = query.isNotEmpty() || library && kind != 0
                    if (filtered) {
                        AsterEmptyState(Icons.Rounded.Search, "没有找到匹配内容", "试试其他关键词，或清除筛选。")
                    } else {
                        EmptyPortfolio(
                            if (library) Icons.Rounded.AutoStories else Icons.Rounded.FolderOpen,
                            title = when {
                                scoped -> "当前项目还没有作品"
                                library -> "把好回答留下来"
                                else -> "为长期任务建个项目"
                            },
                            description = when {
                                scoped -> "可以先写一份文稿，或切换到全部项目引用已有作品。"
                                library -> "对话中保存的回答、文件和绘图会出现在这里。"
                                else -> "把对话、资料和写作要求放在一起，下次从这里继续。"
                            }
                        )
                    }
                    AsterPillButton(
                        if (filtered) "清除筛选" else if (library) "新建文稿" else "创建项目",
                        { if (filtered) { workspace.query = ""; setKind(0) } else create() },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), primary = true
                    )
                }
            } else if (library) {
                items(visibleWorks, key = { it.id }) { work ->
                    Box(if (LocalAsterMotionEnabled.current) Modifier.animateItem() else Modifier) {
                        WorkRow(work, workspace.detail?.entry?.id == work.id) {
                            focus.clearFocus()
                            workspace.openWork(work)
                        }
                    }
                }
            } else {
                items(visibleProjects, key = { it.id }) { p ->
                    val chatCount = chatsByProject[p.id].orEmpty().size
                    val workCount = worksByProject[p.id].orEmpty().size
                    WorkspaceRow(Icons.Rounded.FolderOpen, p.name,
                        "$chatCount 段对话 · ${p.materials.size} 份资料 · $workCount 件作品",
                        selected = workspace.projectId == p.id, layers = 1 + p.materials.size + workCount + chatCount,
                        onClick = {
                            focus.clearFocus()
                            workspace.openProject(p.id)
                            if (query.isNotBlank() && !p.name.contains(query, true)) workspace.projectQuery = query
                        })
                }
            }
        }
    }
}

@Composable
private fun matchingWorks(workspace: WorkspaceViewModel, catalog: List<WorkEntry>, query: String): List<WorkEntry> {
    if (query.isBlank()) return catalog
    return produceState(emptyList<WorkEntry>(), workspace, catalog, query) {
        delay(120)
        value = workspace.searchWorks(catalog, query)
    }.value
}

@Composable
private fun rememberChatGroups(store: WorkspaceStore, chats: List<Conversation>): Map<String?, List<Conversation>> {
    return remember(store, chats) {
        derivedStateOf { chats.groupBy { store.projectFor(it.id)?.id } }
    }.value
}

@Composable
private fun rememberWorkGroups(store: WorkspaceStore, works: List<WorkEntry>): Map<String?, List<WorkEntry>> {
    return remember(store, works) {
        derivedStateOf { works.groupBy { it.header.projectId ?: store.projectFor(it.header.chatId)?.id } }
    }.value
}

internal fun WorkspaceMaterial.matches(query: String): Boolean =
    name.contains(query, true) || text.contains(query, true)

internal fun Conversation.matchingMessage(query: String): ChatMessage? =
    if (query.isBlank()) null else messages.lastOrNull { !it.isContinuation && it.content.contains(query, true) }

internal fun Conversation.matchesQuery(query: String): Boolean =
    query.isBlank() || title.contains(query, true) || tags.any { it.contains(query, true) } || matchingMessage(query) != null

@Composable
internal fun WorkspaceSearch(query: String, placeholder: String, project: Boolean = false, onChange: (String) -> Unit) {
    AsterTextField(
        query, onChange, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag(if (project) "workspace-project-search" else "workspace-search"),
        showClearButton = true, leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(20.dp)) },
        placeholder = placeholder, shape = AsterShape.content
    )
}

@Composable
internal fun DetailHeader(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().liquidHeader().heightIn(min = 56.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        AsterIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack)
        Text(title, Modifier.weight(1f).padding(horizontal = 6.dp), style = MaterialTheme.typography.titleLarge,
            color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
internal fun WorkspaceRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    selected: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
    thumbnail: GeneratedImage? = null,
    layers: Int = 1
) {
    val source = remember { MutableInteractionSource() }
    val selection by animateColorAsState(if (selected) AccentSoft else Color.Transparent,
        AsterSpring.motion(LocalAsterMotionEnabled.current) { AsterSpring.editorial() }, label = "workspace-selection")
    Row(
        Modifier.fillMaxWidth().clip(AsterShape.content).background(selection)
            .clickable(interactionSource = source, indication = ripple(), role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (thumbnail == null) {
            Box(Modifier.size(40.dp, 44.dp).appleSpringPressable(.93f, interactionSource = source),
                contentAlignment = Alignment.BottomCenter) {
                val depth = layers.coerceIn(1, 3)
                for (i in depth - 1 downTo 1) {
                    Box(Modifier.width((38 - i * 6).dp).height((37 + i * 3).dp)
                        .background(Accent.copy(alpha = if (i == 2) .2f else .4f), AsterShape.icon))
                }
                Box(Modifier.size(38.dp).background(if (selected) Surface else AccentSoft, AsterShape.icon)
                    .border(1.dp, Accent.copy(alpha = .12f), AsterShape.icon), contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(21.dp), tint = AccentInk)
                }
            }
        } else {
            val context = LocalContext.current
            val picture by produceState<java.io.File?>(null, thumbnail.source) {
                value = withContext(Dispatchers.IO) {
                    runCatching { localArtwork(context, thumbnail.source) }.getOrNull()
                }
            }
            if (picture == null) Icon(icon, null, Modifier.size(22.dp), tint = AccentInk)
            else AsyncImage(model = picture, contentDescription = null,
                modifier = Modifier.size(50.dp).appleSpringPressable(.96f, interactionSource = source)
                    .clip(AsterShape.icon), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MutedInk, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (trailing == null) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = MutedInk)
        else trailing()
    }
}

@Composable
internal fun WorkRow(work: WorkEntry, selected: Boolean = false, onClick: () -> Unit) {
    val header = work.header
    val icon = when {
        work.image != null -> Icons.Rounded.Image
        work.file != null -> Icons.Rounded.Description
        else -> Icons.Rounded.EditNote
    }
    val source = when {
        header.version > 0 -> "版本 ${header.version}"
        work.file != null -> work.file.name.substringAfterLast('.', "文件").uppercase()
        work.image != null -> work.image.model.ifBlank { "插图" }
        else -> "摘录"
    }
    WorkspaceRow(icon, header.title, "${work.kind} · $source", onClick, selected, thumbnail = work.image, layers = header.version)
}

@Composable
private fun ProjectContents(
    workspace: WorkspaceViewModel, project: WorkspaceProject, allChats: List<Conversation>, works: List<WorkEntry>,
    onBack: () -> Unit, onNewChat: (WorkspaceProject) -> Unit, onConversation: (String, Long?) -> Unit,
    list: LazyListState
) {
    val store = workspace.store
    val chats = rememberChatGroups(store, allChats)[project.id].orEmpty()
    val projectWorks = rememberWorkGroups(store, works)[project.id].orEmpty()
    val query = workspace.projectQuery.trim()
    var addChat by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var unlink by remember { mutableStateOf<Conversation?>(null) }
    var move by remember { mutableStateOf<Conversation?>(null) }
    var material by remember { mutableStateOf<WorkspaceMaterial?>(null) }
    val visibleChats by produceState(emptyList<Pair<Conversation, ChatMessage?>>(), chats, query) {
        value = withContext(Dispatchers.Default) {
            if (query.isNotBlank()) delay(100)
            chats.sortedByDescending { it.updatedAt }.mapNotNull { chat ->
                val hit = chat.matchingMessage(query)
                if (hit != null || chat.title.contains(query, true) || chat.tags.any { it.contains(query, true) }) chat to hit
                else null
            }
        }
    }
    val materials = remember(query, project) { project.materials.filter { it.matches(query) } }
    val entries = matchingWorks(workspace, projectWorks, query)
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxSize()) {
        DetailHeader(project.name, onBack) {
            var menu by remember { mutableStateOf(false) }
            AsterIconButton(Icons.Rounded.MoreHoriz, "项目操作", { menu = true })
            if (menu) AdActionSheet(project.name, "项目管理", listOf(
                AdActionOption("edit", "编辑项目", "修改名称、指令、资料与模型", Icons.Rounded.Tune),
                AdActionOption("delete", "删除项目", "对话和作品会保留", Icons.Rounded.DeleteOutline, destructive = true)
            ), onAction = {
                menu = false
                if (it.id == "edit") workspace.editingProject = project else delete = true
            }, onDismiss = { menu = false })
        }
        WorkspaceSearch(workspace.projectQuery, "在项目中查找", project = true) { workspace.projectQuery = it }
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (query.isBlank()) item {
                AsterPrimaryButton("在项目中新建对话", { onNewChat(project) }, Modifier.fillMaxWidth(),
                    icon = Icons.Rounded.AddComment)
                Spacer(Modifier.height(10.dp))
            }
            if (query.isBlank() || project.instructions.contains(query, true)) item {
                Surface(color = asterGlassSurfaceColor(Surface), shape = AsterShape.card,
                    modifier = Modifier.fillMaxWidth().asterGlass(AsterShape.card)) {
                    Box(Modifier.padding(horizontal = 8.dp)) {
                    WorkspaceRow(Icons.Rounded.Tune, project.model.ifBlank { "跟随默认模型" },
                        project.instructions.ifBlank { "设置项目指令、世界书和技能" }, { workspace.editingProject = project })
                    }
                }
            }
            if (query.isBlank() || visibleChats.isNotEmpty()) item {
                SectionActions("对话", "加入已有对话") { addChat = true }
            }
            items(visibleChats, key = { "chat:" + it.first.id }) { (chat, hit) ->
                val excerpt = if (hit != null) {
                    val offset = (hit.content.indexOf(query, ignoreCase = true) - 22).coerceAtLeast(0)
                    hit.content.drop(offset).take(90).replace('\n', ' ')
                } else chat.model
                WorkspaceRow(Icons.Rounded.Forum, chat.title, excerpt, { onConversation(chat.id, hit?.id) },
                    trailing = { AsterIconButton(Icons.Rounded.LinkOff, "移出项目", { unlink = chat }) })
            }
            if (query.isBlank() || materials.isNotEmpty()) item {
                SectionActions("参考资料", "管理资料") { workspace.editingProject = project }
            }
            items(materials, key = { "ref:" + it.id }) { ref ->
                WorkspaceRow(Icons.Rounded.Description, ref.name,
                    (if (ref.enabled) "默认引用" else "按需引用") + " · ${ref.text.length} 字符",
                    { material = ref })
            }
            if (query.isBlank() || entries.isNotEmpty()) item {
                SectionActions("作品", "新建文稿") { workspace.createNote() }
            }
            items(entries, key = { "work:" + it.id }) { work ->
                WorkRow(work) { focus.clearFocus(); workspace.openWork(work) }
            }
            if (query.isNotBlank() && materials.isEmpty() && entries.isEmpty() && visibleChats.isEmpty() &&
                !project.instructions.contains(query, true)) item {
                AsterEmptyState(Icons.Rounded.Search, "没有找到匹配内容", "试试对话正文、资料内容或作品名称。")
            }
        }
    }

    if (addChat) {
        val available = allChats.filterNot { store.projectFor(it.id)?.id == project.id }
        AdSelectionSheet(
            title = "加入已有对话", subtitle = if (available.isEmpty()) "没有可加入的对话" else "此后发送的消息将使用项目指令和默认资料。",
            options = available.map { AdChoiceOption(it.id, it.title, store.projectFor(it.id)?.name ?: it.model) },
            selectedId = null, onSelect = { option ->
                addChat = false
                val chat = available.firstOrNull { it.id == option.id }
                if (chat != null) {
                    if (store.projectFor(chat.id) != null) move = chat else store.bind(chat.id, project.id)
                }
            }, onDismiss = { addChat = false }, searchPlaceholder = "搜索对话"
        )
    }
    move?.let { chat ->
        AdConfirmDialog("移动对话？", "“${chat.title}”将离开原项目，改为使用本项目的指令与资料。", "移动", "取消",
        Icons.AutoMirrored.Rounded.DriveFileMove, { store.bind(chat.id, project.id); move = null }, { move = null })
    }
    unlink?.let { chat ->
        AdConfirmDialog("移出项目？", "对话和其中的文件会保留，此后不再应用项目指令与资料。", "移出", "取消",
            Icons.Rounded.LinkOff, { store.bind(chat.id, null); unlink = null }, { unlink = null })
    }
    if (delete) AdConfirmDialog("删除项目？", "项目指令、资料和偏好会永久删除。已有对话和作品会保留。", "删除项目", "取消",
        Icons.Rounded.DeleteOutline, { delete = false; store.delete(project.id); workspace.openProject(null) },
        { delete = false }, destructive = true)
    material?.let { ref ->
        AsterOptionsSheet(ref.name, if (ref.enabled) "每次发送时默认引用" else "仅在勾选后引用", { material = null }) {
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(ref.text, color = Ink, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
internal fun SectionActions(title: String, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = Ink, style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onClick) { Text(label, color = AccentInk, style = MaterialTheme.typography.labelLarge) }
    }
}
