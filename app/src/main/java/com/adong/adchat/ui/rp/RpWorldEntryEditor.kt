package com.adong.adchat.ui.rp

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.character.WorldBookEntry
import com.adong.adchat.data.rp.RpLorebook
import com.adong.adchat.data.rp.RpLorebookSource
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Null book starts a new book with its first entry. Null index appends to a saved book. */
internal data class RpWorldEdit(val book: RpLorebook? = null, val index: Int? = null) {
    val original = index?.let { requireNotNull(book).book.entries[it] }
}

internal data class RpEntryFields(
    val title: String = "",
    val content: String = "",
    val keys: String = "",
    val constant: Boolean = false,
    val position: Int = 1,
    val depth: String = "4",
    val order: String = "100"
) {
    constructor(entry: WorldBookEntry) : this(
        entry.comment.ifBlank { entry.entryName }, entry.content, entry.keys.joinToString("\n"),
        entry.constant, entry.position, entry.depth.toString(), entry.insertionOrder.toString()
    )

    /** Preserve opaque extension data, secondary triggers, regex commas and unedited formatting. */
    fun applyTo(original: WorldBookEntry?): WorldBookEntry {
        val prior = original ?: WorldBookEntry(keys = emptyList(), content = "")
        val words = if (keys == prior.keys.joinToString("\n")) prior.keys
            else keys.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.distinct().toList()
        require(content.isNotBlank()) { "请填写词条正文" }
        require(constant || words.isNotEmpty() || original?.let { !it.constant && it.keys.isEmpty() } == true) {
            "请填写至少一个关键词，或选择常驻"
        }
        val depthValue = if (position == 4) depth.toIntOrNull()?.takeIf { it in 0..10_000 }
            ?: error("深度应为 0 到 10000 的整数") else prior.depth
        val orderValue = order.toIntOrNull() ?: error("插入顺序应为整数")
        val named = prior.comment.isBlank() && prior.entryName.isNotBlank()
        return prior.copy(
            comment = if (named) prior.comment else title,
            entryName = if (named) title else prior.entryName,
            keys = words, content = content, constant = constant,
            position = position, depth = depthValue, insertionOrder = orderValue,
            beforeChar = if (position == prior.position) prior.beforeChar else position == 0
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RpWorldEntryEditor(
    target: RpWorldEdit,
    onDismiss: () -> Unit,
    onSave: suspend (String, WorldBookEntry?) -> Unit
) {
    val book = target.book
    val original = target.original
    var name by remember { mutableStateOf(book?.name.orEmpty()) }
    var fields by remember { mutableStateOf(original?.let { RpEntryFields(it) } ?: RpEntryFields()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val motion = LocalAsterMotionEnabled.current
    fun close() {
        scope.launch {
            if (motion) sheet.hide()
            onDismiss()
        }
    }
    fun update(next: RpEntryFields) {
        fields = next
        error = null
    }
    fun submit(remove: Boolean = false) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                onSave(name.trim(), if (remove) null else fields.applyTo(original))
                close()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "保存失败，请稍后重试"
                busy = false
            }
        }
    }

    ModalBottomSheet(
        sheetState = sheet, onDismissRequest = onDismiss,
        containerColor = LocalAsterGlass.current?.fallbackTint ?: Canvas, shape = AsterShape.sheet,
        dragHandle = { BottomSheetDefaults.DragHandle(width = 32.dp, height = 4.dp, color = Hairline) }
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            AsterSheetHeader(
                title = when {
                    book == null -> "新建世界书"
                    original == null -> "新建词条"
                    else -> "编辑词条"
                },
                subtitle = when {
                    book == null -> "写下第一条设定。保存后自动绑定本段剧情。"
                    book.source == RpLorebookSource.Card -> "修改「" + book.name + "」的共享副本，原始角色卡保留。"
                    else -> "所有使用「" + book.name + "」的对话和剧情都会同步更新。"
                },
                icon = Icons.Rounded.Public, onDismiss = { if (!busy) close() }
            )
        }
        Column(
            Modifier.fillMaxWidth().asterSheetBodyGestures().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (book == null) {
                AsterTextField(name, { name = it; error = null }, label = "世界书名称", placeholder = "例如，海岸小镇",
                    modifier = Modifier.fillMaxWidth().testTag("rp-world-book-name"))
            }
            AsterTextField(fields.title, { update(fields.copy(title = it)) }, label = "词条名称（可选）",
                placeholder = "例如，旧灯塔", modifier = Modifier.fillMaxWidth().testTag("rp-world-title"))
            AsterTextField(fields.content, { update(fields.copy(content = it)) }, label = "词条正文",
                placeholder = "这条设定被触发时，角色需要知道什么？", singleLine = false, minLines = 4, maxLines = 10,
                modifier = Modifier.fillMaxWidth().testTag("rp-world-content"))
            AsterSegmentedControl(listOf("关键词触发", "常驻"), if (fields.constant) 1 else 0,
                onSelect = { update(fields.copy(constant = it == 1)) }, modifier = Modifier.fillMaxWidth())
            RpWorldReveal(!fields.constant) {
                AsterTextField(fields.keys, { update(fields.copy(keys = it)) }, label = "触发关键词",
                    placeholder = "每行一个关键词", singleLine = false, minLines = 2, maxLines = 5,
                    modifier = Modifier.fillMaxWidth().testTag("rp-world-keys"))
            }
            Text("插入位置", style = MaterialTheme.typography.labelLarge, color = Ink)
            val positions = remember(original) {
                val basic = listOf(0, 1, 4)
                if (original == null || original.position in basic) basic else basic + original.position
            }
            AsterSegmentedControl(
                labels = positions.map { when (it) { 0 -> "角色前"; 1 -> "角色后"; 4 -> "指定深度"; else -> "保留原位" } },
                selectedIndex = positions.indexOf(fields.position),
                onSelect = { update(fields.copy(position = positions[it])) }, modifier = Modifier.fillMaxWidth()
            )
            RpWorldReveal(fields.position == 4) {
                AsterTextField(fields.depth, { update(fields.copy(depth = it)) }, label = "深度",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = "从最新消息往前数，0 表示插在末尾", modifier = Modifier.fillMaxWidth())
            }
            AsterTextField(fields.order, { update(fields.copy(order = it)) }, label = "插入顺序",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                supportingText = "数字越大，扫描时越优先", modifier = Modifier.fillMaxWidth())
            RpWorldReveal(error != null) {
                Text(error.orEmpty(), color = Danger, style = MaterialTheme.typography.bodySmall)
            }
            AsterPrimaryButton(
                if (busy) "正在保存…" else if (book == null) "保存并绑定本剧情" else "保存词条",
                { submit() }, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("rp-world-save")
            )
            if (original != null) {
                AsterPillButton("删除词条", onClick = { deleting = true }, enabled = !busy, destructive = true,
                    icon = Icons.Rounded.DeleteOutline, modifier = Modifier.fillMaxWidth())
            }
        }
    }
    if (deleting) {
        AdConfirmDialog(
            title = "删除这条设定？",
            message = "共享书库中的这条设定会被永久删除。所有绑定的对话和剧情都会受到影响。",
            confirmLabel = "删除词条", dismissLabel = "取消",
            icon = Icons.Rounded.DeleteOutline, destructive = true,
            onConfirm = { deleting = false; submit(remove = true) }, onDismiss = { deleting = false }
        )
    }
}

@Composable
private fun RpWorldReveal(visible: Boolean, content: @Composable () -> Unit) {
    val motion = LocalAsterMotionEnabled.current
    AnimatedVisibility(
        visible = visible,
        enter = if (motion) expandVertically(AsterSpring.spatial()) + fadeIn(AsterSpring.editorial()) else EnterTransition.None,
        exit = if (motion) shrinkVertically(AsterSpring.snappy()) + fadeOut(AsterSpring.fadeOutSpec()) else ExitTransition.None
    ) { content() }
}
