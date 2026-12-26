package com.adong.adchat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.*
import com.adong.adchat.data.rp.*
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.rp.*
import com.adong.adchat.ui.theme.*
import com.adong.adchat.ui.workspace.*
import kotlinx.coroutines.*

internal enum class FindGroup(val label: String, val icon: ImageVector) {
    Action("快捷操作", Icons.Rounded.Bolt), Chat("对话", Icons.Rounded.Forum),
    Project("项目", Icons.Rounded.FolderOpen), Work("作品", Icons.Rounded.CollectionsBookmark),
    Story("剧情", Icons.Rounded.TheaterComedy), Card("角色", Icons.Rounded.PersonOutline)
}

internal enum class QuickAction(val label: String, val detail: String, val icon: ImageVector) {
    Write("写文稿", "在作品库新建本地文稿", Icons.Rounded.EditNote),
    NewChat("新建对话", "保留当前草稿", Icons.Rounded.AddComment),
    NewProject("新建项目", "整理长期任务的指令与资料", Icons.Rounded.CreateNewFolder),
    Cards("打开角色库", "导入角色卡或创作新角色", Icons.Rounded.TheaterComedy),
    Art("图像创作", "绘图、参考图与漫画翻译", Icons.Rounded.Palette),
    Download("下载", "媒体下载与本地文件", Icons.Rounded.DownloadForOffline),
    Settings("设置", "模型服务、外观、隐私与备份", Icons.Rounded.Tune)
}

internal data class FindItem(
    val group: FindGroup,
    val id: String,
    val title: String,
    val detail: String,
    val message: Long? = null,
    val work: WorkEntry? = null,
    val action: QuickAction? = null,
    val draftId: String? = null
) {
    val key get() = "${group.name}:$id"
}

internal suspend fun findLocalItems(
    input: String,
    group: FindGroup?,
    chats: List<Conversation>,
    projects: List<WorkspaceProject>,
    works: List<WorkEntry>,
    stories: List<RpSession>,
    cards: List<RpCardSummary>,
    readingContext: RpReadingContext = RpReadingContext()
): List<FindItem> {
    val query = input.trim()
    fun accepts(kind: FindGroup) = group == null || group == kind
    val items = mutableListOf<FindItem>()
    fun matches(text: String) = text.contains(query, true)
    if (accepts(FindGroup.Action)) {
        QuickAction.entries.filter { matches(it.label) || matches(it.detail) }.forEach { action ->
            items += FindItem(FindGroup.Action, action.name, action.label, action.detail, action = action)
        }
    }
    if (accepts(FindGroup.Chat)) for (chat in chats) {
        currentCoroutineContext().ensureActive()
        if (chat.archived && query.isBlank()) continue
        val match = if (query.isNotEmpty()) findDrawerMessageMatch(chat, query, 100) else null
        val file = if (query.isEmpty() || match != null) null else chat.messages.asReversed().firstNotNullOfOrNull { message ->
            (message.references + message.generatedFiles).firstOrNull { matches(it.name) }?.let { message.id to it.name }
        }
        if (match != null || file != null || matches(chat.title) || chat.tags.any(::matches)) {
            val prefix = if (chat.archived) "归档 · " else ""
            val detail = match?.snippet ?: file?.second ?: chat.tags.takeIf { it.isNotEmpty() }?.joinToString(" · ")
                ?: "${chat.messages.size} 条消息"
            items += FindItem(FindGroup.Chat, chat.id, drawerReadingText(chat.title), prefix + detail, match?.messageId ?: file?.first)
        }
    }
    if (accepts(FindGroup.Project)) for (project in projects) {
        currentCoroutineContext().ensureActive()
        val material = project.materials.firstOrNull { matches(it.name) || matches(it.text) }
        if (material != null || matches(project.name) || matches(project.instructions)) {
            val detail = when {
                query.isEmpty() -> "${project.materials.size} 份资料"
                material != null -> "资料 · ${material.name}"
                matches(project.instructions) -> project.instructions.excerptFor(query)
                else -> "查看项目"
            }
            items += FindItem(FindGroup.Project, project.id, project.name, detail)
        }
    }
    // WorkArchive.search already restricts these rows to current versions, including body-only hits.
    if (accepts(FindGroup.Work)) works.forEach { work ->
        items += FindItem(FindGroup.Work, work.id, work.header.title,
            work.kind + if (work.header.version > 0) " · 版本 ${work.header.version}" else "", work = work)
    }
    if (accepts(FindGroup.Story)) for (story in stories.sortedByDescending { it.updatedAt }) {
        currentCoroutineContext().ensureActive()
        if (story.archived && query.isBlank()) continue
        val match = if (query.isNotEmpty()) findStoryMatch(story, query, readingContext) else null
        val name = story.config.card.macroName
        if (match != null || matches(story.title) || matches(name) || story.tags.any(::matches)) {
            val prefix = if (story.archived) "归档 · " else ""
            items += FindItem(FindGroup.Story, story.id, story.title.ifBlank { name.ifBlank { "未命名剧情" } },
                prefix + (match?.snippet ?: "${story.messages.size} 条消息"), match?.messageId)
        }
    }
    if (accepts(FindGroup.Card)) cards.forEach { card ->
        if (matches(card.name) || matches(card.nickname) || matches(card.creator) ||
            matches(card.description) || card.tags.any(::matches)) {
            items += FindItem(FindGroup.Card, card.id, card.name,
                card.description.ifBlank { "${card.openingCount} 个开场白" }.excerptFor(query))
        }
    }
    return items
}

@Composable
internal fun QuickFind(
    initial: String, vm: MainViewModel, workspace: WorkspaceViewModel, rp: RpViewModel,
    close: () -> Unit, select: (FindItem) -> Unit
) {
    val context = LocalContext.current.applicationContext
    val focus = remember { FocusRequester() }
    var query by remember { mutableStateOf(initial) }
    var filter by remember { mutableStateOf<FindGroup?>(null) }
    var searching by remember { mutableStateOf(true) }
    var results by remember { mutableStateOf(emptyList<FindItem>()) }
    var failed by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val motion = LocalAsterMotionEnabled.current
    LaunchedEffect(Unit) { workspace.ensureLoaded(); rp.ensureLoaded() }
    val cards by produceState<List<RpCardSummary>>(emptyList()) {
        value = withContext(Dispatchers.IO) { runCatching { RpCardLibrary(context).list() }.getOrDefault(emptyList()) }
    }
    val chats = vm.conversations.toList()
    val images = vm.images.toList()
    val projects = workspace.store.projects
    val saved = workspace.saved
    val stories = rp.sessions.toList()
    val readingContext = rp.readingContext
    val catalog by produceState(emptyList<WorkEntry>(), chats, images, saved) {
        value = withContext(Dispatchers.Default) { workCatalog(chats, images, saved) }
    }
    val draftIndex = workspace.draftIndex
    LaunchedEffect(query, filter, catalog, projects, stories, readingContext, cards, chats, draftIndex) {
        val scope = filter
        val term = query.trim()
        searching = true
        failed = false
        if (term.isNotEmpty()) delay(130L)
        try {
            val works = if (scope == null || scope == FindGroup.Work) workspace.searchWorks(catalog, term) else emptyList()
            val drafts = if (scope == FindGroup.Work || scope == null && term.isNotBlank())
                workspace.searchDrafts(draftIndex, term) else emptyList()
            results = withContext(Dispatchers.Default) {
                val existing = findLocalItems(term, scope, chats, projects, works, stories, cards, readingContext)
                if (drafts.isEmpty()) return@withContext existing
                val sources = catalog.associateBy { it.id }
                existing + drafts.map { header ->
                    FindItem(FindGroup.Work, "draft:${header.id}", header.title.ifBlank { "未命名文稿" },
                        header.summary(), work = sources[header.workId], draftId = header.id)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            results = emptyList()
            failed = true
        }
        searching = false
    }
    LaunchedEffect(query, filter) { list.scrollToItem(0) }
    val groups = remember(results) { results.groupBy { it.group } }
    AsterPanel(onDismiss = close) { finish ->
        val keyboard = LocalFocusManager.current
        fun open(item: FindItem) {
            if (searching) return
            keyboard.clearFocus()
            finish { select(item) }
        }
        Column(Modifier.fillMaxSize().testTag("global-find")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AsterIconButton(Icons.Rounded.Close, "关闭全局查找", { finish {} })
                Text("全局查找", style = MaterialTheme.typography.titleLarge, color = Ink,
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp))
                Text("仅在本机", color = OnSageSoft, style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(end = 8.dp).background(SageSoft, AsterShape.pill)
                        .padding(horizontal = 10.dp, vertical = 5.dp))
            }
            AsterTextField(query, { query = it.take(240) }, Modifier.fillMaxWidth().padding(horizontal = 18.dp)
                .focusRequester(focus).testTag("global-query"), placeholder = "搜索内容或操作",
                showClearButton = true, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard.clearFocus() }))
            LaunchedEffect(Unit) { withFrameNanos { }; focus.requestFocus() }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AsterPillButton("全部", { filter = null }, compact = true, selected = filter == null)
                (FindGroup.entries.drop(1) + FindGroup.Action).forEach { category ->
                    AsterPillButton(category.label, { filter = category }, compact = true, selected = category == filter)
                }
            }
            HorizontalDivider(color = Hairline)
            AsterReveal(searching, label = "global-pending") {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = AccentInk, trackColor = Hairline)
            }
            LazyColumn(Modifier.fillMaxSize().testTag("global-results"), state = list,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                if (!searching && results.isEmpty()) item {
                    AsterEmptyState(Icons.Rounded.Search, if (failed) "暂时无法完成查找" else "没有匹配内容",
                        if (failed) "请缩短关键词后再试。" else "试试其他关键词，或切换到全部范围。")
                }
                groups.forEach { (category, entries) ->
                    val limit = if (filter == null) if (query.isBlank()) 3 else 5 else entries.size
                    item(key = category) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(category.label, style = MaterialTheme.typography.labelLarge, color = MutedInk,
                                modifier = Modifier.weight(1f))
                            if (entries.size > limit) TextButton(onClick = { filter = category }) {
                                Text("查看全部 · ${entries.size}", color = AccentInk)
                            }
                        }
                    }
                    items(entries.take(limit), key = { it.key }) { item ->
                        Row(Modifier.fillMaxWidth().then(if (motion) Modifier.animateItem() else Modifier)
                            .clip(AsterShape.content).clickable(role = Role.Button, enabled = !searching) { open(item) }
                            .padding(horizontal = 10.dp, vertical = 11.dp).testTag("find-${item.key}"),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val quick = category == FindGroup.Action
                            Box(Modifier.size(38.dp).background(if (quick) AccentSoft else SurfaceInset, AsterShape.control),
                                contentAlignment = Alignment.Center) {
                                Icon(item.action?.icon ?: category.icon, null, Modifier.size(20.dp),
                                    tint = if (quick) OnAccentSoft else Ink)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(highlightFind(item.title, query), color = Ink, style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(highlightFind(item.detail, query), color = MutedInk, style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(17.dp), tint = MutedInk)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun highlightFind(text: String, query: String): androidx.compose.ui.text.AnnotatedString {
    val key = query.trim()
    val accent = AccentInk
    val background = AccentSoft
    return remember(text, key, accent, background) {
        buildAnnotatedString {
            append(text)
            val start = if (key.isNotEmpty()) text.indexOf(key, ignoreCase = true) else -1
            if (start >= 0) addStyle(SpanStyle(color = accent, background = background), start, start + key.length)
        }
    }
}
