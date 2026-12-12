package com.adong.adchat.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adong.adchat.data.ChatWorldBookEngine
import com.adong.adchat.data.ChatWorldBookPlacement
import com.adong.adchat.data.rp.RpLorebook
import com.adong.adchat.data.rp.RpLorebookSource
import com.adong.adchat.data.rp.RpLorebookStore
import com.adong.adchat.data.character.WorldBookEntry
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class WorldBookEntryFilter { All, Enabled, Disabled }

private data class IndexedWorldBookEntry(
    val index: Int,
    val title: String,
    val entry: WorldBookEntry
)

/**
 * Shared world-book library sheet used by both Chat ("对话") and RP ("剧情").
 * Large lorebooks (e.g. 475-entry blue-light collections) open in a dedicated LazyColumn browser
 * ([WorldBookEntriesSheet]) with search, status filters, batch toggles and live token budgeting.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WorldBookLibrarySheet(
    title: String = "世界书",
    subtitle: String,
    books: List<RpLorebook>,
    boundIds: Set<String>,
    globalIds: Set<String>,
    boundLabel: String = "绑定本对话",
    boundActiveLabel: String = "已绑定本对话",
    globalLabel: String = "对话全局",
    globalActiveLabel: String = "对话全局中",
    cardBookId: String? = null,
    placement: ChatWorldBookPlacement? = null,
    onPlacementChange: ((ChatWorldBookPlacement) -> Unit)? = null,
    headerExtra: (@Composable ColumnScope.() -> Unit)? = null,
    onImport: suspend (bytes: ByteArray, fileName: String) -> String,
    onToggleBound: (bookId: String, bound: Boolean) -> Unit,
    onToggleGlobal: (bookId: String, enabled: Boolean) -> Unit,
    onToggleEntry: (bookId: String, index: Int, enabled: Boolean) -> Unit,
    onSetAllEntries: (bookId: String, enabled: Boolean) -> Unit,
    onRename: (bookId: String, name: String) -> Unit,
    onDelete: (bookId: String) -> Unit,
    onNotice: (String) -> Unit,
    onEditEntry: ((book: RpLorebook, index: Int?) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var inspectingBookId by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<RpLorebook?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<RpLorebook?>(null) }
    var importing by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importing) {
            importing = true
            scope.launch {
                try {
                    val result = runCatching {
                        val displayName = withContext(Dispatchers.IO) {
                            RpLorebookStore.resolveDocumentDisplayName(context, uri, "lorebook.json")
                        }
                        val bytes = withContext(Dispatchers.IO) {
                            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        } ?: error("无法读取所选文件")
                        onImport(bytes, displayName)
                    }
                    result.onSuccess { importedName ->
                        onNotice("已导入世界书「$importedName」并绑定到当前会话")
                    }.onFailure { err ->
                        onNotice("世界书导入失败：${err.message ?: "格式不支持"}")
                    }
                } finally {
                    importing = false
                }
            }
        }
    }

    AsterOptionsSheet(
        title = title,
        subtitle = subtitle,
        onDismiss = onDismiss,
        headerIcon = Icons.Rounded.Public
    ) {
        headerExtra?.invoke(this)

        AsterPillButton(
            text = if (importing) "正在解析世界书…" else "导入世界书（酒馆 JSON / 角色卡）",
            icon = Icons.Rounded.FileUpload,
            enabled = !importing,
            onClick = { picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) },
            modifier = Modifier.fillMaxWidth()
        )

        if (placement != null && onPlacementChange != null && books.isNotEmpty()) {
            Surface(
                color = SurfaceInset.copy(alpha = 0.55f),
                shape = AsterShape.control,
                border = BorderStroke(0.8.dp, Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("对话注入位置", style = MaterialTheme.typography.labelLarge, color = Ink)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ChatWorldBookPlacement.entries.forEach { option ->
                            AsterPillButton(
                                text = option.label,
                                compact = true,
                                selected = option == placement,
                                onClick = { onPlacementChange(option) }
                            )
                        }
                    }
                    Text(
                        placement.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedInk,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        if (books.isEmpty()) {
            AsterEmptyState(
                icon = Icons.Rounded.Public,
                title = "世界书库为空",
                description = "导入 SillyTavern 世界书 JSON 或带世界书的角色卡，对话与剧情共享同一书库",
                modifier = Modifier.padding(vertical = 4.dp)
            )
        }

        books.forEach { book ->
            key(book.id) {
                val isCardBook = book.id == cardBookId
                val bound = book.id in boundIds
                val global = book.id in globalIds
                val active = bound || global
                val stats = remember(book) { ChatWorldBookEngine.statsOf(book) }
                val source = when (book.source) {
                    RpLorebookSource.Card -> if (isCardBook) "本角色卡" else "来自角色卡"
                    RpLorebookSource.Imported -> "导入"
                    RpLorebookSource.Created -> "自建"
                }

                Surface(
                    color = Surface,
                    shape = AsterShape.card,
                    border = BorderStroke(1.dp, if (active) Accent.copy(alpha = 0.45f) else Hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { inspectingBookId = book.id },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    book.name,
                                    color = Ink,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "$source · ${stats.enabledEntries}/${stats.totalEntries} 条启用 · 约 ${formatCompactCount(stats.enabledChars)} 字（~${formatCompactCount(stats.estimatedEnabledTokens)} tok）",
                                    color = MutedInk,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            AsterIconButton(
                                icon = Icons.Rounded.ChevronRight,
                                contentDescription = "管理词条",
                                onClick = { inspectingBookId = book.id },
                                tint = AccentInk
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AsterPillButton(
                                text = "挑选词条 (${stats.enabledEntries}/${stats.totalEntries})",
                                icon = Icons.Rounded.Tune,
                                compact = true,
                                onClick = { inspectingBookId = book.id }
                            )
                            if (!isCardBook) {
                                AsterPillButton(
                                    text = if (bound) boundActiveLabel else boundLabel,
                                    compact = true,
                                    selected = bound,
                                    onClick = { onToggleBound(book.id, !bound) }
                                )
                            }
                            AsterPillButton(
                                text = if (global) globalActiveLabel else globalLabel,
                                compact = true,
                                selected = global,
                                onClick = { onToggleGlobal(book.id, !global) }
                            )
                            AsterPillButton(
                                text = "重命名",
                                compact = true,
                                onClick = {
                                    renameTarget = book
                                    renameDraft = book.name
                                }
                            )
                            AsterPillButton(
                                text = "删除",
                                compact = true,
                                destructive = true,
                                onClick = { deleteTarget = book }
                            )
                        }
                    }
                }
            }
        }
    }

    inspectingBookId?.let { targetId ->
        val inspectingBook = books.firstOrNull { it.id == targetId }
        if (inspectingBook != null) {
            WorldBookEntriesSheet(
                book = inspectingBook,
                onToggleEntry = { index, enabled -> onToggleEntry(inspectingBook.id, index, enabled) },
                onSetAllEntries = { enabled -> onSetAllEntries(inspectingBook.id, enabled) },
                onEditEntry = onEditEntry,
                onDismiss = { inspectingBookId = null }
            )
        } else {
            inspectingBookId = null
        }
    }

    renameTarget?.let { target ->
        AdModalDialog(
            title = "重命名世界书",
            subtitle = "修改世界书在共享库中的显示名称",
            icon = Icons.Rounded.Edit,
            onDismiss = { renameTarget = null },
            content = {
                AsterTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    label = "世界书名称",
                    singleLine = true,
                    showClearButton = true,
                    containerColor = Canvas,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            actions = {
                AsterPillButton(text = "取消", compact = true, onClick = { renameTarget = null })
                AsterPillButton(
                    text = "保存",
                    compact = true,
                    primary = true,
                    enabled = renameDraft.isNotBlank(),
                    onClick = {
                        onRename(target.id, renameDraft.trim())
                        renameTarget = null
                    }
                )
            }
        )
    }

    deleteTarget?.let { target ->
        AdConfirmDialog(
            title = "删除这本世界书？",
            message = "「${target.name}」会从共享世界书库中删除，并从所有对话与剧情的绑定中移除。角色卡自带的原始世界书不受影响。",
            confirmLabel = "删除",
            dismissLabel = "取消",
            icon = Icons.Rounded.DeleteOutline,
            destructive = true,
            onConfirm = {
                if (inspectingBookId == target.id) inspectingBookId = null
                onDelete(target.id)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null }
        )
    }
}

/**
 * Virtualized LazyColumn browser for large world books (smooth even at 500+ entries) with search,
 * status filter pills, one-tap disable-all, and expandable full entry previews.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WorldBookEntriesSheet(
    book: RpLorebook,
    onToggleEntry: (index: Int, enabled: Boolean) -> Unit,
    onSetAllEntries: (enabled: Boolean) -> Unit,
    onEditEntry: ((book: RpLorebook, index: Int?) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val motionEnabled = LocalAsterMotionEnabled.current
    var dismissing by remember { mutableStateOf(false) }
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    fun dismissAnimated() {
        if (dismissing) return
        dismissing = true
        scope.launch {
            runCatching { sheetState.hide() }
            latestOnDismiss()
        }
    }

    var searchQuery by remember(book.id) { mutableStateOf("") }
    var filter by remember(book.id) { mutableStateOf(WorldBookEntryFilter.All) }
    var expandedIndex by remember(book.id, book.book.entries.size) { mutableStateOf<Int?>(null) }
    var confirmEnableAll by remember(book.id) { mutableStateOf(false) }

    val stats = remember(book) { ChatWorldBookEngine.statsOf(book) }
    val indexedEntries = remember(book) {
        book.book.entries.mapIndexed { idx, entry ->
            IndexedWorldBookEntry(idx, ChatWorldBookEngine.entryTitle(entry, idx), entry)
        }
    }
    val filteredEntries = remember(indexedEntries, searchQuery, filter) {
        val needle = searchQuery.trim().lowercase(Locale.ROOT)
        indexedEntries.filter { item ->
            val matchesFilter = when (filter) {
                WorldBookEntryFilter.All -> true
                WorldBookEntryFilter.Enabled -> item.entry.enabled
                WorldBookEntryFilter.Disabled -> !item.entry.enabled
            }
            if (!matchesFilter) return@filter false
            if (needle.isEmpty()) return@filter true
            item.title.lowercase(Locale.ROOT).contains(needle) ||
                item.entry.keys.any { it.lowercase(Locale.ROOT).contains(needle) } ||
                item.entry.content.lowercase(Locale.ROOT).contains(needle)
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (!dismissing) {
                dismissing = true
                latestOnDismiss()
            }
        },
        sheetState = sheetState,
        containerColor = Canvas,
        shape = AsterShape.sheet,
        dragHandle = { BottomSheetDefaults.DragHandle(width = 32.dp, height = 4.dp, color = Hairline) }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AsterSheetHeader(
                title = book.name,
                subtitle = "已启用 ${stats.enabledEntries}/${stats.totalEntries} 条 · 约 ${formatCompactCount(stats.enabledChars)} 字（~${formatCompactCount(stats.estimatedEnabledTokens)} tok）",
                icon = Icons.Rounded.AutoStories,
                onDismiss = ::dismissAnimated
            )

            AsterTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "搜索词条名称、关键词或正文…",
                leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(18.dp), tint = MutedInk) },
                showClearButton = true,
                modifier = Modifier.fillMaxWidth()
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (onEditEntry != null) {
                    AsterPillButton(
                        text = "新建词条",
                        icon = Icons.Rounded.Add, compact = true,
                        onClick = { onEditEntry(book, null) }
                    )
                }
                AsterPillButton(
                    text = "全部 (${stats.totalEntries})",
                    compact = true,
                    selected = filter == WorldBookEntryFilter.All,
                    onClick = { filter = WorldBookEntryFilter.All }
                )
                AsterPillButton(
                    text = "已启用 (${stats.enabledEntries})",
                    compact = true,
                    selected = filter == WorldBookEntryFilter.Enabled,
                    onClick = { filter = WorldBookEntryFilter.Enabled }
                )
                AsterPillButton(
                    text = "未启用 (${stats.totalEntries - stats.enabledEntries})",
                    compact = true,
                    selected = filter == WorldBookEntryFilter.Disabled,
                    onClick = { filter = WorldBookEntryFilter.Disabled }
                )
                AsterPillButton(
                    text = "一键全关",
                    compact = true,
                    enabled = stats.enabledEntries > 0,
                    onClick = { onSetAllEntries(false) }
                )
                AsterPillButton(
                    text = "全开",
                    compact = true,
                    enabled = stats.enabledEntries < stats.totalEntries,
                    onClick = {
                        if (stats.totalEntries > 30) confirmEnableAll = true
                        else onSetAllEntries(true)
                    }
                )
            }

            if (stats.enabledChars > 20_000) {
                Surface(
                    color = AmberSoft.copy(alpha = 0.65f),
                    shape = AsterShape.control,
                    border = BorderStroke(0.8.dp, QuoteAmber.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Info, null, Modifier.size(16.dp), tint = QuoteAmber)
                        Text(
                            "当前启用约 ${formatCompactCount(stats.enabledChars)} 字（~${formatCompactCount(stats.estimatedEnabledTokens)} tok），词条过多会增加上下文消耗，可先「一键全关」再按需点选。",
                            style = MaterialTheme.typography.labelSmall,
                            color = Ink,
                            lineHeight = 16.sp
                        )
                    }
                }
            }

            if (filteredEntries.isEmpty()) {
                AsterEmptyState(
                    icon = Icons.Rounded.SearchOff,
                    title = "没有匹配的词条",
                    description = if (searchQuery.isNotBlank()) "换个关键词试试，或切换到「全部」查看" else "当前筛选下暂无词条",
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 460.dp)
                        .asterSheetBodyGestures(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 8.dp)
                ) {
                    items(filteredEntries, key = { it.index }) { item ->
                        val isExpanded = expandedIndex == item.index
                        WorldBookEntryRow(
                            item = item,
                            expanded = isExpanded,
                            motionEnabled = motionEnabled,
                            onEdit = if (onEditEntry == null) null else ({ onEditEntry(book, item.index) }),
                            onToggleExpand = { expandedIndex = if (isExpanded) null else item.index },
                            onToggleEnabled = { onToggleEntry(item.index, it) }
                        )
                    }
                }
            }
        }
    }

    if (confirmEnableAll) {
        AdConfirmDialog(
            title = "确认全部启用 ${stats.totalEntries} 条词条？",
            message = "这本世界书词条较多，全部开启常驻蓝灯可能会极大增加上下文与 Token 消耗。更推荐先「一键全关」，再搜索挑选本次需要用的几条。",
            confirmLabel = "仍要全开",
            dismissLabel = "取消",
            icon = Icons.Rounded.WarningAmber,
            onConfirm = {
                confirmEnableAll = false
                onSetAllEntries(true)
            },
            onDismiss = { confirmEnableAll = false }
        )
    }
}

@Composable
private fun WorldBookEntryRow(
    item: IndexedWorldBookEntry,
    expanded: Boolean,
    motionEnabled: Boolean,
    onEdit: (() -> Unit)?,
    onToggleExpand: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit
) {
    val entry = item.entry
    val snippet = remember(entry.content) {
        entry.content.replace(Regex("\\s+"), " ").trim().take(72)
    }
    val positionLabel = when (entry.position) {
        0 -> "前置"
        1 -> "后置"
        4 -> "@D${entry.depth}"
        7 -> "出口"
        else -> "位置 ${entry.position}"
    }
    Surface(
        color = Surface,
        shape = AsterShape.control,
        border = BorderStroke(1.dp, if (entry.enabled) Accent.copy(alpha = 0.35f) else Hairline.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(start = 13.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            item.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (entry.enabled) Ink else MutedInk,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        WorldEntryTag(
                            label = if (entry.constant) "蓝灯" else "绿灯",
                            highlight = entry.constant
                        )
                        WorldEntryTag(label = positionLabel, highlight = false)
                    }
                    val subtitle = if (!entry.constant && entry.keys.isNotEmpty()) {
                        "关键词：${entry.keys.take(4).joinToString("、")} · ${entry.content.length} 字"
                    } else {
                        "${entry.content.length} 字 · $snippet"
                    }
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                AsterSwitch(
                    checked = entry.enabled,
                    onCheckedChange = onToggleEnabled
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(tween(110)) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 13.dp, end = 13.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HorizontalDivider(color = Hairline)
                    if (onEdit != null) {
                        AsterPillButton("编辑词条", onClick = onEdit, icon = Icons.Rounded.Edit, compact = true)
                    }
                    if (entry.keys.isNotEmpty()) {
                        Text(
                            "触发关键词：${entry.keys.joinToString("、")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentInk
                        )
                    }
                    Text(
                        entry.content.trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = Ink,
                        lineHeight = 19.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun WorldEntryTag(label: String, highlight: Boolean) {
    Box(
        Modifier
            .clip(AsterShape.pill)
            .background(if (highlight) AccentSoft else SurfaceInset)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlight) AccentInk else MutedInk,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

internal fun formatCompactCount(value: Int): String = when {
    value >= 10_000 -> String.format(Locale.US, "%.1f万", value / 10_000.0)
    value >= 1_000 -> String.format(Locale.US, "%.1fK", value / 1_000.0)
    else -> value.toString()
}
