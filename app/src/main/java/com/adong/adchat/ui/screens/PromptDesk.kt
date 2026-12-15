package com.adong.adchat.ui.screens

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.adong.adchat.data.*
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import com.adong.adchat.ui.theme.Surface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class PromptPage { List, Fill, Edit }

/** Hold unsaved text through configuration changes without writing chat content to a Bundle. */
internal class PromptSession(application: Application) : AndroidViewModel(application) {
    private val store = PromptLibrary(application)
    var collection by mutableStateOf<PromptCollection?>(null)
        private set
    var page by mutableStateOf(PromptPage.List)
        private set
    var query by mutableStateOf("")
    var editing by mutableStateOf(PromptTemplate())
    var original by mutableStateOf(editing)
        private set
    var fields by mutableStateOf<Map<String, String>>(emptyMap())
    var originalDraft by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var owner: String? = null

    fun prepare(chat: String?) {
        if (owner != chat) clear()
        owner = chat
        if (collection == null) access { store.load() }
    }

    fun clear() {
        page = PromptPage.List
        query = ""
        fields = emptyMap()
        originalDraft = null
        editing = PromptTemplate()
        original = editing
        error = null
        owner = null
        collection = null
    }

    fun back() {
        fields = emptyMap()
        originalDraft = null
        page = PromptPage.List
        error = null
    }

    fun fill(item: PromptTemplate, existing: String) {
        editing = item
        original = item
        originalDraft = existing.takeIf { "原文" in item.fields && it.isNotBlank() && it.length <= PromptTemplate.MAX_RENDERED }
        fields = originalDraft?.let { mapOf("原文" to it) }.orEmpty()
        page = PromptPage.Fill
        error = null
    }

    fun edit(item: PromptTemplate = PromptTemplate()) {
        original = if (item.builtIn) PromptTemplate(title = item.title, body = item.body) else item
        editing = original
        page = PromptPage.Edit
        error = null
    }

    fun save() = access(returnToList = true) { checkNotNull(collection).put(editing).also(store::save) }
    fun delete() = access(returnToList = true) { checkNotNull(collection).remove(original.id).also(store::save) }
    fun pin(id: String) = access { checkNotNull(collection).pin(id).also(store::save) }

    private fun access(returnToList: Boolean = false, operation: () -> PromptCollection) {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                collection = withContext(Dispatchers.IO) { operation() }
                if (returnToList) {
                    query = ""
                    back()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = (failure as? IllegalArgumentException)?.message ?: "提示词读写失败，请检查可用空间后重试"
            } finally {
                busy = false
            }
        }
    }
}

@Composable
internal fun PromptDesk(
    chat: String?, currentDraft: String,
    onDismiss: () -> Unit, onInsert: (String, String?) -> Unit
) {
    val session: PromptSession = viewModel()
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    LaunchedEffect(chat) { session.prepare(chat) }
    DisposableEffect(session, chat) {
        onDispose { if (activity?.isChangingConfigurations != true && !session.busy) session.clear() }
    }
    var discard by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    fun back(): Boolean {
        if (session.busy) return true
        if (session.page == PromptPage.List) return false
        if (session.page == PromptPage.Edit && session.editing != session.original) discard = true
        else session.back()
        return true
    }
    AsterPanel(onDismiss = { session.clear(); onDismiss() }, consumeBack = ::back) { finish ->
        val focus = LocalFocusManager.current
        val page = session.page
        LaunchedEffect(page) { focus.clearFocus() }
        Column(Modifier.fillMaxSize().testTag("prompt-desk")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AsterIconButton(if (page == PromptPage.List) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,
                    if (page == PromptPage.List) "关闭提示词" else "返回提示词", { if (!back()) finish {} })
                AsterScene(page, "prompts-title", Modifier.weight(1f)) { destination ->
                    Text(when (destination) {
                        PromptPage.List -> "提示词"
                        PromptPage.Edit -> if (session.collection?.mine?.any { it.id == session.original.id } == true)
                            "编辑提示词" else "新建提示词"
                        PromptPage.Fill -> session.original.title
                    }, style = MaterialTheme.typography.titleLarge, color = Ink, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp))
                }
                AsterScene(page, "prompt-action") { target ->
                    when (target) {
                        PromptPage.List -> AsterIconButton(Icons.Rounded.Add, "新建提示词", { session.edit() },
                            enabled = !session.busy && session.collection != null)
                        PromptPage.Edit -> AsterPillButton("保存", session::save, compact = true, primary = true,
                            enabled = !session.busy && session.editing.title.isNotBlank() && session.editing.body.isNotBlank())
                        PromptPage.Fill -> AsterIconButton(if (session.original.builtIn) Icons.Rounded.ContentCopy else Icons.Rounded.Edit,
                            if (session.original.builtIn) "另存模板" else "编辑提示词", { session.edit(session.original) })
                    }
                }
            }
            AsterReveal(session.error != null, label = "prompt-error") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(session.error.orEmpty(), color = Danger, modifier = Modifier.weight(1f))
                    if (session.collection == null) TextButton({ session.prepare(chat) }) { Text("重试") }
                }
            }
            AsterScene(page, "prompt-page", Modifier.fillMaxWidth().weight(1f), depth = { it.ordinal }) { target ->
                when (target) {
                    PromptPage.List -> TemplateList(session, currentDraft)
                    PromptPage.Edit -> TemplateEditor(session) { delete = true }
                    PromptPage.Fill -> TemplateFill(session) { text ->
                        val wrapped = session.originalDraft
                        focus.clearFocus()
                        finish { onInsert(text, wrapped) }
                    }
                }
            }
        }
        if (discard) AdConfirmDialog("放弃提示词修改？", "原来的提示词会保留。", "放弃修改", "继续编辑",
            Icons.Rounded.EditNote, { discard = false; session.back() }, { discard = false }, destructive = true)
        if (delete) AdConfirmDialog("删除提示词？", "已填入的聊天草稿不受影响。", "删除", "取消",
            Icons.Rounded.DeleteOutline, { delete = false; session.delete() }, { delete = false }, destructive = true)
    }
}

@Composable
private fun TemplateList(session: PromptSession, draft: String) {
    val collection = session.collection
    val motion = LocalAsterMotionEnabled.current
    val matches = remember(collection, session.query) { collection?.filtered(session.query).orEmpty() }
    Column(Modifier.fillMaxSize()) {
        AsterTextField(session.query, { session.query = it }, Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            placeholder = "搜索标题或正文", leadingIcon = { Icon(Icons.Rounded.Search, null) }, showClearButton = true)
        Text("选择后可以修改，确认填入后再发送。", style = MaterialTheme.typography.bodySmall, color = MutedInk,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp))
        if (collection == null) {
            if (session.busy) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AsterLoadingIndicator(size = 28.dp) }
            return
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
            if (matches.isEmpty()) item {
                AsterEmptyState(Icons.Rounded.Search, "没有匹配的提示词", "换个关键词，或点击右上角添加自己的提示词。")
            }
            items(matches, key = { it.id }) { item ->
                val pinned = item.id in collection.pinned
                Row(Modifier.fillMaxWidth().then(if (motion) Modifier.animateItem() else Modifier)
                    .clip(AsterShape.content).clickable(role = Role.Button, enabled = !session.busy) { session.fill(item, draft) }
                    .padding(start = 10.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.title, style = MaterialTheme.typography.titleMedium, color = Ink,
                                modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (!item.builtIn) "  我的" else "  ${item.fields.size} 处填空",
                                style = MaterialTheme.typography.labelSmall, color = AccentInk)
                        }
                        Text(item.body, style = MaterialTheme.typography.bodySmall, color = MutedInk,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    AsterIconButton(if (pinned) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        if (pinned) "取消收藏${item.title}" else "收藏${item.title}", { session.pin(item.id) },
                        enabled = !session.busy, tint = if (pinned) AccentInk else MutedInk)
                }
            }
        }
    }
}

@Composable
private fun TemplateEditor(session: PromptSession, onDelete: () -> Unit) {
    val value = session.editing
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        AsterTextField(value.title, { session.editing = session.editing.copy(title = it) }, Modifier.fillMaxWidth().testTag("prompt-title"),
            label = "标题", placeholder = "例如 每周复盘", enabled = !session.busy)
        AsterTextField(value.body, { session.editing = session.editing.copy(body = it) }, Modifier.fillMaxWidth().testTag("prompt-body"),
            singleLine = false, minLines = 6, maxLines = 14, label = "提示词", placeholder = "在这里写下你常用的要求…", enabled = !session.busy)
        Text("用 {{主题}} 留一个填空。同名填空只需填写一次。{{原文}} 会带入当前草稿，最多 8 种填空。",
            style = MaterialTheme.typography.bodySmall, color = MutedInk)
        Text("${value.body.length} / 8000 字符", color = if (value.body.length > 8_000) Danger else MutedInk,
            style = MaterialTheme.typography.labelMedium)
        if (session.collection?.mine?.any { it.id == value.id } == true) {
            AsterPillButton("删除提示词", onDelete, destructive = true, icon = Icons.Rounded.DeleteOutline, enabled = !session.busy)
        }
    }
}

@Composable
private fun TemplateFill(session: PromptSession, insert: (String) -> Unit) {
    val item = session.original
    val text = remember(item, session.fields) { runCatching { item.render(session.fields) }.getOrNull() }
    val complete = item.fields.all { !session.fields[it].isNullOrBlank() }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item.fields.forEach { field ->
                AsterTextField(session.fields[field].orEmpty(), { session.fields = session.fields + (field to it) },
                    Modifier.fillMaxWidth().testTag("prompt-field-$field"), label = field, singleLine = false,
                    minLines = if (field == "原文") 3 else 1, maxLines = 7, placeholder = "填写$field")
            }
            Text("预览", color = AccentInk, style = MaterialTheme.typography.labelLarge)
            Text(text ?: "填入后的文字过长，请缩短内容", style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.fillMaxWidth().background(Surface, AsterShape.content).padding(16.dp),
                color = if (text == null) Danger else Ink)
        }
        Text(if (session.originalDraft != null) "原草稿已带入「原文」。确认后将用预览内容替换草稿。"
            else "将添加到草稿末尾，不会自动发送。", color = MutedInk, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 10.dp))
        AsterPillButton("填入草稿", { if (text != null) insert(text) }, Modifier.fillMaxWidth().padding(bottom = 14.dp),
            enabled = complete && !text.isNullOrBlank(), primary = true)
    }
}
