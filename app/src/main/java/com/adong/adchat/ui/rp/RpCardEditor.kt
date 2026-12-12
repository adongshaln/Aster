package com.adong.adchat.ui.rp

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.character.DepthPrompt
import com.adong.adchat.data.rp.RpCardExtensions
import com.adong.adchat.data.rp.RpConfig
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.NumberFormat

private enum class CardPage(val title: String) {
    Character("角色"), Openings("开场"), Instructions("指令"), Metadata("信息")
}

private data class EditorPanel(val page: CardPage, val focus: CardField?, val preview: Boolean)

/** No new session is created until the host receives an explicit start action. */
@Composable
internal fun RpCardEditor(
    config: RpConfig,
    onChange: (RpConfig) -> Unit,
    userName: String,
    editingSession: Boolean,
    onSave: () -> Unit,
    onStart: () -> Unit,
    onExport: () -> Unit,
    onBack: () -> Unit,
    onImport: () -> Unit,
    draftStatus: String,
    onSaveCopy: () -> Unit,
    onDiscard: () -> Unit
) {
    val motion = LocalAsterMotionEnabled.current
    val focus = LocalFocusManager.current
    val writing = remember(config.cardId) { CardWritingState() }
    val pages = rememberSaveableStateHolder()
    var page by rememberSaveable(config.cardId) { mutableStateOf(CardPage.Character) }
    var expanded by rememberSaveable(config.cardId) { mutableStateOf<CardField?>(null) }
    var preview by rememberSaveable(config.cardId) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var explainBudget by remember { mutableStateOf(false) }
    var attempted by remember { mutableStateOf(false) }
    val budget by produceState(CardBudget(0, 0, 0), config) {
        delay(180)
        value = withContext(Dispatchers.Default) { CardBudget.estimate(config) }
    }
    val error = if (attempted) config.cardValidationError() else null

    fun commit(action: () -> Unit) {
        focus.clearFocus()
        if (config.cardValidationError() == null) {
            attempted = false
            action()
        } else {
            preview = false
            expanded = null
            attempted = true
            page = CardPage.Character
        }
    }
    fun back() {
        focus.clearFocus()
        when {
            preview -> preview = false
            expanded != null -> expanded = null
            else -> onBack()
        }
    }
    fun changeSlots(values: List<String>, position: Int) {
        focus.clearFocus()
        writing.changeOpening()
        onChange(config.withGreetings(values, position))
    }
    val select: (Int) -> Unit = { changeSlots(config.openingSlots, it) }
    BackHandler(enabled = preview || expanded != null) { back() }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(asterPageBackgroundColor())
            .statusBarsPadding().navigationBarsPadding().imePadding().testTag("rp-card-editor")
    ) {
        val wide = maxWidth >= 830.dp && expanded == null
        val readingWidth = (maxWidth * .42f).coerceIn(334.dp, 520.dp)
        val panel = EditorPanel(page, expanded, preview && !wide)
        val shortWindow = maxHeight < 390.dp
        val activeField = writing.active
        val writeTools = activeField != null && !panel.preview
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp).heightIn(min = 58.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsterIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", ::back,
                    Modifier.testTag("rp-card-back"))
                Column(Modifier.weight(1f).padding(horizontal = 5.dp)) {
                    Text(
                        when {
                            panel.preview -> "试读"
                            expanded != null -> expanded?.label.orEmpty()
                            editingSession -> "编辑剧情角色"
                            config.cardId != null -> "编辑角色卡"
                            else -> "编写角色卡"
                        },
                        color = Ink, style = MaterialTheme.typography.titleLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    if (draftStatus.isNotBlank()) Text(draftStatus, color = if (draftStatus.contains("未保存")) Danger else MutedInk,
                        style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("rp-card-draft-status"))
                }
                AnimatedVisibility(
                    visible = !wide,
                    enter = if (motion) fadeIn(AsterSpring.editorial()) + expandHorizontally(AsterSpring.spatial()) else EnterTransition.None,
                    exit = if (motion) fadeOut(AsterSpring.snappy()) + shrinkHorizontally(AsterSpring.snappy()) else ExitTransition.None
                ) {
                    AsterIconButton(
                        if (preview) Icons.Rounded.Edit else Icons.Rounded.Visibility,
                        if (preview) "继续编辑" else "试读",
                        { focus.clearFocus(); preview = !preview }, Modifier.testTag("rp-card-preview-toggle"),
                        tint = if (preview) AccentInk else Ink
                    )
                }
                AsterIconButton(Icons.Rounded.MoreHoriz, "角色卡操作", { focus.clearFocus(); menu = true },
                    Modifier.testTag("rp-card-more"))
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    Column(Modifier.widthIn(max = 740.dp).fillMaxSize()) {
                        AnimatedVisibility(
                            visible = expanded == null && !panel.preview && !(shortWindow && writeTools),
                            enter = if (motion) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                            exit = if (motion) fadeOut(AsterSpring.snappy()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                        ) {
                            AsterSegmentedControl(CardPage.entries.map { it.title }, page.ordinal, { next ->
                                focus.clearFocus()
                                page = CardPage.entries[next]
                            }, Modifier.padding(horizontal = 16.dp, vertical = 6.dp).testTag("rp-card-sections"))
                        }
                        AnimatedContent(
                            targetState = panel, modifier = Modifier.weight(1f).fillMaxWidth(),
                            transitionSpec = {
                                if (!motion) (EnterTransition.None togetherWith ExitTransition.None).using(null)
                                else {
                                    val forward = targetState.page.ordinal > initialState.page.ordinal ||
                                        targetState.preview || targetState.focus != null
                                    val direction = if (forward) 1 else -1
                                    ((fadeIn(AsterSpring.editorial()) + slideInHorizontally(AsterSpring.spatial()) { direction * it / 12 }) togetherWith
                                        (fadeOut(AsterSpring.snappy()) + slideOutHorizontally(AsterSpring.snappy()) { -direction * it / 14 })).using(null)
                                }
                            }, label = "rp-card-section"
                        ) { target ->
                            when {
                                target.preview -> RpCardReadingPane(config, userName, select)
                                target.focus != null -> CardWritingField(target.focus, config, writing, onChange, null,
                                    Modifier.fillMaxSize().padding(horizontal = 22.dp))
                                else -> pages.SaveableStateProvider(target.page.name) {
                                    CardPageBody(target.page, config, onChange, writing, ::changeSlots) {
                                        focus.clearFocus()
                                        expanded = it
                                    }
                                }
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    visible = wide,
                    enter = if (motion) fadeIn(AsterSpring.editorial()) + expandHorizontally(AsterSpring.spatial()) else EnterTransition.None,
                    exit = if (motion) fadeOut(AsterSpring.snappy()) + shrinkHorizontally(AsterSpring.snappy()) else ExitTransition.None
                ) {
                    Row(Modifier.width(readingWidth)) {
                        VerticalDivider(color = Hairline)
                        RpCardReadingPane(config, userName, select)
                    }
                }
            }
            HorizontalDivider(color = Hairline)
            Box(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 740.dp).fillMaxWidth()) {
                AnimatedContent(
                    targetState = writeTools,
                    transitionSpec = {
                        if (!motion) (EnterTransition.None togetherWith ExitTransition.None).using(null)
                        else (fadeIn(AsterSpring.editorial()) togetherWith fadeOut(AsterSpring.snappy()))
                            .using(SizeTransform { _, _ -> AsterSpring.spatial() })
                    }, label = "rp-card-toolbar"
                ) { typing ->
                    if (typing) {
                        val field = activeField ?: expanded ?: CardField.Background
                        CardMacroRow(field, { token ->
                            if (writing.active == field) {
                                val value = writing.get(field, config)
                                writing.update(field, value.insertAtCursor(token), config, onChange)
                            }
                        }, {
                            focus.clearFocus()
                            expanded = null
                        })
                    } else {
                        EditorCommands(
                            editingSession, error, budget, { explainBudget = true },
                            { commit(onSave) }, { commit(onStart) }
                        )
                    }
                }
            }
        }
    }
    if (explainBudget) CardBudgetSheet(budget) { explainBudget = false }
    if (menu) AdActionSheet(
        title = "角色卡操作", subtitle = config.card.name.ifBlank { "未命名角色" },
        actions = buildList {
            if (editingSession) add(AdActionOption("copy", "另存为角色卡", "保留当前剧情，创建独立副本", Icons.Rounded.ContentCopy))
            add(AdActionOption("import", "导入角色卡", "JSON、PNG 或 CHARX", Icons.Rounded.FileUpload))
            add(AdActionOption("export", "导出角色卡", "保存到设备", Icons.Rounded.FileDownload))
            add(AdActionOption("budget", "上下文估算", "查看角色、开场和指令的占用", Icons.Rounded.DataUsage))
            add(AdActionOption("discard", "放弃草稿", icon = Icons.Rounded.DeleteOutline, destructive = true))
        },
        onAction = { choice ->
            menu = false
            when (choice.id) {
                "copy" -> commit(onSaveCopy)
                "import" -> onImport()
                "export" -> commit(onExport)
                "budget" -> explainBudget = true
                "discard" -> onDiscard()
            }
        }, onDismiss = { menu = false }
    )
}

@Composable
private fun EditorCommands(
    editingSession: Boolean, error: String?, budget: CardBudget, explain: () -> Unit,
    save: () -> Unit, start: () -> Unit
) {
    val motion = LocalAsterMotionEnabled.current
    val estimate = remember(budget) { NumberFormat.getIntegerInstance().format(budget.total) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp)) {
        AnimatedVisibility(visible = error != null,
            enter = if (motion) expandVertically(AsterSpring.spatial()) + fadeIn(AsterSpring.editorial()) else EnterTransition.None,
            exit = if (motion) shrinkVertically(AsterSpring.snappy()) + fadeOut(AsterSpring.snappy()) else ExitTransition.None) {
            Text(error.orEmpty(), Modifier.padding(top = 8.dp), color = Danger, style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.fillMaxWidth().clip(AsterShape.control).testTag("rp-card-budget")
            .clickable(role = Role.Button, onClick = rememberAsterClick(explain))
            .heightIn(min = 44.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.DataUsage, null, Modifier.size(16.dp), tint = AccentInk)
            Text("约 $estimate tokens", color = MutedInk, style = MaterialTheme.typography.labelMedium)
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(16.dp), tint = MutedInk)
            if (editingSession) Text("应用仅影响当前剧情", Modifier.weight(1f), color = MutedInk,
                style = MaterialTheme.typography.labelSmall, textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            AsterPillButton(if (editingSession) "应用修改" else "保存角色卡", save,
                modifier = Modifier.weight(1f).testTag("rp-card-save"), compact = true)
            AsterPrimaryButton(if (editingSession) "开始新剧情" else "开始剧情", start,
                modifier = Modifier.weight(1.12f).testTag("rp-card-start"))
        }
    }
}

@Composable
private fun CardPageBody(
    page: CardPage, config: RpConfig, onChange: (RpConfig) -> Unit,
    writing: CardWritingState, changeSlots: (List<String>, Int) -> Unit,
    expand: (CardField) -> Unit
) {
    val card = config.card
    val motion = LocalAsterMotionEnabled.current
    val scroll = rememberScrollState()
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).testTag("rp-card-fields")
            .padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        @Composable
        fun Field(field: CardField) {
            CardWritingField(field, config, writing, onChange, { expand(field) })
        }
        when (page) {
            CardPage.Character -> {
                AsterTextField(card.name, { onChange(config.copy(card = card.copy(name = it))) },
                    Modifier.fillMaxWidth().testTag("rp-card-name"), label = "角色或剧情名称", placeholder = "例如林知、江南渡口")
                AsterTextField(card.nickname, { onChange(config.copy(card = card.copy(nickname = it))) },
                    Modifier.fillMaxWidth().testTag("rp-card-nickname"), label = "昵称（可选）",
                    placeholder = "填写后，{{char}} 使用这个名字")
                Field(CardField.Background)
                Field(CardField.Personality)
                Field(CardField.Scene)
            }
            CardPage.Openings -> {
                CardOpenings(config, changeSlots)
                AnimatedContent(targetState = config.selectedSlot, transitionSpec = {
                    if (!motion) (EnterTransition.None togetherWith ExitTransition.None).using(null)
                    else (fadeIn(AsterSpring.editorial()) togetherWith fadeOut(AsterSpring.snappy())).using(null)
                }, label = "opening-field") { index ->
                    if (index == config.selectedSlot) Field(CardField.Opening)
                    else Text(config.openingSlots.getOrNull(index).orEmpty(), color = MutedInk,
                        style = MaterialTheme.typography.bodyLarge, maxLines = 8, overflow = TextOverflow.Ellipsis)
                }
                Text("新剧情使用选中的开场，空白项保存时忽略。已开始的对话保留原文。",
                    color = MutedInk, style = MaterialTheme.typography.bodySmall)
            }
            CardPage.Instructions -> {
                Field(CardField.Examples)
                Field(CardField.System)
                Field(CardField.After)
                Field(CardField.Depth)
                AnimatedVisibility(
                    visible = card.depthPrompt != null || writing.active == CardField.Depth,
                    enter = if (motion) expandVertically(AsterSpring.spatial()) + fadeIn(AsterSpring.editorial()) else EnterTransition.None,
                    exit = if (motion) shrinkVertically(AsterSpring.snappy()) + fadeOut(AsterSpring.snappy()) else ExitTransition.None
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        DepthPromptControls(config, onChange)
                    }
                }
            }
            CardPage.Metadata -> {
                CardMetadata(config, onChange)
                Field(CardField.Notes)
            }
        }
    }
}

@Composable
private fun CardOpenings(config: RpConfig, update: (List<String>, Int) -> Unit) {
    val slots = config.openingSlots
    val index = config.selectedSlot
    var deleting by remember { mutableStateOf(false) }
    val motion = LocalAsterMotionEnabled.current
    val strip = rememberLazyListState(initialFirstVisibleItemIndex = index)
    LaunchedEffect(index, slots.size) {
        if (motion) strip.animateScrollToItem(index) else strip.scrollToItem(index)
    }
    fun move(delta: Int) {
        val target = index + delta
        if (target in slots.indices) {
            val moved = slots.toMutableList()
            moved.add(target, moved.removeAt(index))
            update(moved, target)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), state = strip, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(slots) { position, _ ->
                AsterPillButton("开场 ${position + 1}", { update(slots, position) }, selected = index == position,
                    compact = true, modifier = Modifier.testTag("rp-card-opening-$position"))
            }
        }
        AsterIconButton(Icons.Rounded.Add, "添加开场", { update(slots + "", slots.size) },
            Modifier.testTag("rp-card-add-opening"), tint = AccentInk)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("${index + 1} / ${slots.size}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MutedInk)
        AsterIconButton(Icons.Rounded.ArrowUpward, "上移开场", { move(-1) },
            Modifier.testTag("rp-card-move-up"), enabled = index > 0)
        AsterIconButton(Icons.Rounded.ArrowDownward, "下移开场", { move(1) },
            Modifier.testTag("rp-card-move-down"), enabled = index < slots.lastIndex)
        AsterIconButton(Icons.Rounded.ContentCopy, "复制为新开场", {
            update(slots.toMutableList().apply { add(index + 1, slots[index]) }, index + 1)
        }, Modifier.testTag("rp-card-copy-opening"))
        AsterIconButton(Icons.Rounded.DeleteOutline, "删除开场", { deleting = true },
            Modifier.testTag("rp-card-delete-opening"), enabled = slots.size > 1 || slots[index].isNotEmpty())
    }
    if (deleting) AdConfirmDialog(
        title = "删除开场 ${index + 1}？",
        message = "会移除这段开场白，已有剧情中的消息会保留。",
        confirmLabel = "删除", dismissLabel = "取消", icon = Icons.Rounded.DeleteOutline,
        onConfirm = {
            deleting = false
            val rest = slots.toMutableList().apply { removeAt(index) }
            update(rest, index.coerceAtMost(rest.lastIndex).coerceAtLeast(0))
        }, onDismiss = { deleting = false }, destructive = true
    )
}

@Composable
private fun DepthPromptControls(config: RpConfig, onChange: (RpConfig) -> Unit) {
    val depth = config.card.depthPrompt ?: DepthPrompt()
    fun update(next: DepthPrompt) = onChange(config.copy(card = config.card.copy(depthPrompt = next)))
    val roles = listOf("system", "user", "assistant")
    AsterSegmentedControl(listOf("系统", "用户", "角色"), roles.indexOf(depth.role).coerceAtLeast(0),
        { update(depth.copy(role = roles[it])) })
    var input by remember { mutableStateOf(depth.depth.toString()) }
    LaunchedEffect(depth.depth) {
        if (input.isNotBlank() && input.toIntOrNull() != depth.depth) input = depth.depth.toString()
    }
    AsterTextField(
        value = input,
        onValueChange = { next ->
            val number = next.toIntOrNull()
            if (next.isEmpty() || number != null && number >= 0) {
                input = next
                update(depth.copy(depth = number ?: 0))
            }
        },
        modifier = Modifier.fillMaxWidth().testTag("rp-card-depth-position"),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
        ),
        label = "插入深度", placeholder = "0", supportingText = "0 表示放在最新消息之后。"
    )
}

@Composable
private fun CardMetadata(config: RpConfig, onChange: (RpConfig) -> Unit) {
    val card = config.card
    AsterTextField(card.creator, { onChange(config.copy(card = card.copy(creator = it))) },
        Modifier.fillMaxWidth().testTag("rp-card-creator"), label = "作者")
    AsterTextField(card.characterVersion, { onChange(config.copy(card = card.copy(characterVersion = it))) },
        Modifier.fillMaxWidth().testTag("rp-card-version"), label = "角色卡版本")
    ListField(card.tags, "标签", "多个标签用逗号分隔", tags = true) {
        onChange(config.copy(card = card.copy(tags = it)))
    }
    ListField(card.source, "来源", "每行一条，可填原作名或链接", tags = false) {
        onChange(config.copy(card = card.copy(source = it)))
    }
    val extras by produceState<Pair<Int, Int>?>(null, card.extensionsRaw) {
        value = withContext(Dispatchers.Default) {
            RpCardExtensions.scripts(card).size to RpCardExtensions.helperScriptCount(card)
        }
    }
    val (regex, helpers) = extras ?: (0 to 0)
    if (card.worldBook.entries.isNotEmpty() || card.groupOnlyGreetings.isNotEmpty() || regex + helpers > 0) {
        AsterSectionLabel("随卡保留")
        Text(listOfNotNull(
            "世界书 ${card.worldBook.entries.size} 条".takeIf { card.worldBook.entries.isNotEmpty() },
            "群聊开场 ${card.groupOnlyGreetings.size} 段".takeIf { card.groupOnlyGreetings.isNotEmpty() },
            "正则 $regex 条".takeIf { regex > 0 }, "前端脚本 $helpers 个".takeIf { helpers > 0 }
        ).joinToString(" · "), color = MutedInk, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ListField(
    values: List<String>, title: String, hint: String, tags: Boolean, change: (List<String>) -> Unit
) {
    val separator = if (tags) "，" else "\n"
    val divider = if (tags) Regex("[,，、\\n]") else Regex("\\n")
    fun parse(raw: String) = raw.split(divider).map { it.trim() }.filter { it.isNotEmpty() }
    var raw by remember { mutableStateOf(values.joinToString(separator)) }
    LaunchedEffect(values) {
        if (parse(raw) != values) raw = values.joinToString(separator)
    }
    AsterTextField(raw, {
        raw = it
        change(parse(it))
    }, Modifier.fillMaxWidth().testTag(if (tags) "rp-card-tags" else "rp-card-source"),
        label = title, placeholder = hint, singleLine = false, maxLines = if (tags) 3 else 5)
}
