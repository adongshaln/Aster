package com.adong.adchat.ui.rp

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.adong.adchat.data.rp.RpCardSummary
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.delay

private enum class ConfirmCardAction { Replace, Delete, Discard, DiscardNew }

/** Use a full-screen window to keep the keyboard, navigation and back handling local to writing. */
@Composable
internal fun RpCardDeskHost(vm: RpViewModel) {
    val desk = vm.cardDesk
    if (desk.hasUnreadableDraft) {
        AdConfirmDialog("草稿无法读取", "可保留文件稍后重试，或只删除损坏的草稿。已保存的角色卡和剧情不会受到影响。",
            "删除草稿", "保留", Icons.Rounded.WarningAmber, onConfirm = desk::discardCorrupt,
            onDismiss = desk::dismissCorrupt, destructive = true)
    }
    val show = remember { MutableTransitionState(false) }
    show.targetState = desk.visible
    if (!show.targetState && !show.currentState && show.isIdle) return
    val motion = LocalAsterMotionEnabled.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) desk.importCard(vm, uri)
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json"), desk::export)
    val messages = remember { SnackbarHostState() }
    LaunchedEffect(desk.notice) {
        val text = desk.notice ?: return@LaunchedEffect
        messages.currentSnackbarData?.dismiss()
        messages.showSnackbar(text)
        if (desk.notice == text) desk.clearNotice()
    }
    var confirm by remember { mutableStateOf<ConfirmCardAction?>(null) }
    var deleting by remember { mutableStateOf<RpCardSummary?>(null) }
    fun choose() = picker.launch(arrayOf("application/json", "image/png", "application/zip", "application/octet-stream", "text/plain"))
    fun chooseImport() {
        if (desk.editor != null || desk.unsaved != null) confirm = ConfirmCardAction.Replace else choose()
    }
    Dialog(
        onDismissRequest = { if (desk.visible) desk.back() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)
    ) {
        AnimatedVisibility(
            visibleState = show,
            enter = if (motion) fadeIn(AsterSpring.editorial()) + slideInVertically(AsterSpring.spatial()) { it / 8 } else EnterTransition.None,
            exit = if (motion) fadeOut(AsterSpring.snappy()) + slideOutVertically(AsterSpring.snappy()) { it / 9 } else ExitTransition.None
        ) {
            CompositionLocalProvider(LocalAsterBackdropState provides remember { AsterBackdropState() }) {
            Box(Modifier.fillMaxSize().background(Canvas).pointerInput(desk) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (desk.busy) event.changes.forEach { it.consume() }
                    }
                }
            }) {
                AsterBackdrop(Modifier.matchParentSize())
                val writing by remember { derivedStateOf { desk.editor != null } }
                val navigation = rememberSaveableStateHolder()
                AnimatedContent(
                    targetState = writing,
                    transitionSpec = {
                        val direction = if (targetState) 1 else -1
                        if (!motion) EnterTransition.None togetherWith ExitTransition.None
                        else (fadeIn(AsterSpring.editorial()) + slideInHorizontally(AsterSpring.spatial()) { it * direction / 7 })
                            .togetherWith(fadeOut(AsterSpring.snappy()) + slideOutHorizontally(AsterSpring.snappy()) { -it * direction / 9 })
                    },
                    label = "card-library-editor"
                ) { edit ->
                    if (!edit) navigation.SaveableStateProvider("library") {
                        RpCardLibraryScreen(desk, onImport = ::chooseImport, onStart = { desk.play(vm, it) },
                            onDelete = { deleting = it; confirm = ConfirmCardAction.Delete },
                            onDiscard = { confirm = ConfirmCardAction.DiscardNew })
                    } else {
                        // Keep the outgoing editor drawn through its last transition frame.
                        val last = remember { arrayOf(desk.editor) }
                        val existing = remember { desk.editingSession }
                        val value = desk.editor ?: last[0] ?: return@AnimatedContent
                        SideEffect { last[0] = value }
                        Box(Modifier.fillMaxSize().pageFold(this, 10f)) {
                            RpCardEditor(
                                config = value, onChange = desk::change, userName = vm.cachedUserName,
                                editingSession = existing, onSave = { desk.save(vm) }, onStart = { desk.save(vm, play = true) },
                                onBack = desk::back, onImport = ::chooseImport, draftStatus = desk.status,
                                onExport = { desk.prepareExport { exporter.launch(it) } },
                                onSaveCopy = { desk.save(vm, copy = true) },
                                onDiscard = { confirm = ConfirmCardAction.Discard }
                            )
                        }
                    }
                }
                SnackbarHost(messages, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(12.dp))
                var delayedBusy by remember { mutableStateOf(false) }
                LaunchedEffect(desk.busy) {
                    if (desk.busy) delay(180)
                    delayedBusy = desk.busy
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = delayedBusy, modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding(),
                    enter = if (motion) fadeIn(AsterSpring.editorial()) else EnterTransition.None,
                    exit = if (motion) fadeOut(AsterSpring.snappy()) else ExitTransition.None
                ) { AsterProgressBar(Modifier.fillMaxWidth()) }
            }
            }
        }
    }
    val action = confirm ?: return
    val (title, body, verb) = when (action) {
        ConfirmCardAction.Replace -> if (desk.importingFromSavedCard) Triple(
            "导入为新角色？", "当前角色和修改将保留。成功读取文件后会替换新卡草稿。", "选择文件"
        ) else Triple("导入另一张角色卡？", "选择文件并成功读取后，会替换当前草稿。已保存的角色卡和剧情保持不变。", "选择文件")
        ConfirmCardAction.Delete -> Triple("删除「"+deleting?.name+"」？", "将从角色库移除这张卡及其编辑草稿。已开始的剧情保留各自的角色设定。", "删除")
        else -> Triple("放弃这份草稿？", "尚未保存到角色库或应用到剧情的改动将丢失。", "放弃草稿")
    }
    AdConfirmDialog(title, body, verb, "取消", Icons.Rounded.DeleteOutline, onConfirm = {
        confirm = null
        when (action) {
            ConfirmCardAction.Replace -> choose()
            ConfirmCardAction.Delete -> deleting?.let { desk.remove(it.id) }
            ConfirmCardAction.Discard -> desk.discardChanges(vm)
            ConfirmCardAction.DiscardNew -> desk.discardNew()
        }
    }, onDismiss = { confirm = null }, destructive = action != ConfirmCardAction.Replace)
}

@Composable
private fun RpCardLibraryScreen(
    desk: RpCardDesk, onImport: () -> Unit, onStart: (String) -> Unit,
    onDelete: (RpCardSummary) -> Unit, onDiscard: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    val items = remember(desk.cards, query) {
        val q = query.trim()
        if (q.isEmpty()) desk.cards else desk.cards.filter { item ->
            (listOf(item.name, item.creator, item.nickname) + item.tags).any { it.contains(q, ignoreCase = true) }
        }
    }
    val motion = LocalAsterMotionEnabled.current
    val interactive = !desk.busy
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().testTag("rp-library"),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 1016.dp).fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            AsterIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回剧情", desk::back)
            Text("角色库", style = MaterialTheme.typography.titleLarge, color = Ink, modifier = Modifier.weight(1f))
            Text("导入", color = AccentInk, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.clip(AsterShape.control).clickable(enabled = interactive, role = Role.Button, onClick = onImport)
                    .padding(14.dp).testTag("card-import"))
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(310.dp), modifier = Modifier.widthIn(max = 1016.dp).fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (desk.cards.isNotEmpty()) AsterTextField(
                        query, { query = it }, Modifier.fillMaxWidth().testTag("card-search"), placeholder = "搜索角色、作者或标签",
                        showClearButton = true, leadingIcon = { Icon(Icons.Rounded.Search, null, tint = MutedInk) }
                    )
                    if (desk.cards.isEmpty() && desk.unsaved == null) {
                        Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            StoryFolio(Modifier.size(148.dp, 90.dp))
                            Text("写下第一个角色", style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif),
                                color = Ink)
                            Text("从一段人物描述或一句开场白开始。同一张角色卡可以开启多段独立的剧情。",
                                style = MaterialTheme.typography.bodyLarge, color = MutedInk)
                        }
                    }
                    val draft = desk.unsaved
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AsterPillButton(if (draft == null) "创作角色卡" else "继续写草稿", desk::writeNew,
                            Modifier.weight(1f).testTag("card-create"), enabled = interactive, primary = true, icon = Icons.Rounded.EditNote)
                        if (draft != null) AsterIconButton(Icons.Rounded.DeleteOutline, "放弃新卡草稿", onDiscard, enabled = interactive)
                    }
                    draft?.takeIf { it.isNotBlank() }?.let {
                        Text("草稿  ·  $it", style = MaterialTheme.typography.bodySmall, color = AccentInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (desk.cards.isEmpty()) {
                        AsterPillButton("导入酒馆角色卡", onImport, Modifier.fillMaxWidth(), enabled = interactive, icon = Icons.Rounded.FileUpload)
                        Text("支持 JSON、PNG 和 CHARX 文件", style = MaterialTheme.typography.bodySmall, color = MutedInk)
                    } else AsterSectionLabel(if (query.isBlank()) "已保存的角色  ·  "+items.size else "搜索结果  ·  "+items.size)
                }
            }
            if (items.isEmpty() && desk.cards.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text("未找到匹配的角色", style = MaterialTheme.typography.bodyMedium, color = MutedInk)
            }
            items(items, key = { it.id }) { card ->
                Column(
                    (if (motion) Modifier.animateItem() else Modifier).fillMaxWidth().clip(AsterShape.card)
                        .background(Surface).clickable(role = Role.Button, enabled = interactive, onClickLabel = "编辑角色卡") { desk.edit(card.id) }
                        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(44.dp).background(AccentSoft, CircleShape), contentAlignment = Alignment.Center) {
                            Text(card.name.take(card.name.offsetByCodePoints(0, if (card.name.isEmpty()) 0 else 1)),
                                style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif), color = AccentInk)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(card.name, color = Ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(listOf(card.creator, card.openingCount.toString()+" 个开场").filter(String::isNotBlank).joinToString("  ·  "),
                                style = MaterialTheme.typography.labelMedium, color = MutedInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        AsterIconButton(Icons.Rounded.DeleteOutline, "从角色库删除"+card.name, { onDelete(card) }, enabled = interactive, tint = MutedInk)
                    }
                    if (card.description.isNotBlank()) Text(card.description, color = MutedInk,
                        style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (card.tags.isNotEmpty()) Text(card.tags.joinToString("  ·  "), color = AccentInk,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    HorizontalDivider(color = Hairline)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AsterPillButton("编辑", { desk.edit(card.id) }, Modifier.testTag("card-edit"), compact = true, enabled = interactive)
                        AsterPillButton("开始剧情", { onStart(card.id) }, Modifier.weight(1f).testTag("card-play"), primary = true,
                            compact = true, enabled = interactive, icon = Icons.Rounded.PlayArrow)
                    }
                }
            }
        }
    }
}
