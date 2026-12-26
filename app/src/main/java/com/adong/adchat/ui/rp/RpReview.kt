package com.adong.adchat.ui.rp

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.character.*
import com.adong.adchat.data.rp.RpMessage
import com.adong.adchat.data.rp.RpReadingContext
import com.adong.adchat.data.rp.RpReadingNames
import com.adong.adchat.data.rp.RpSession
import com.adong.adchat.drawerReadingText
import com.adong.adchat.highlightFind
import com.adong.adchat.searchExcerpt
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.*

internal data class RpIndexEntry(val messageId: Long, val number: Int, val name: String,
    val body: String, val bookmarked: Boolean, val user: Boolean, val hidden: Boolean)

/** No card macros, script engines or remote resources run when searching an unopened session. */
internal fun RpMessage.reviewText(names: RpReadingNames): String {
    if (isError) return errorText.ifBlank { content }
    if ('<' !in content && '＜' !in content) return drawerReadingText(names.display(content))
    val source = names.display(if (isUser) content else ThoughtParser.split(content, false).body)
    return drawerReadingText(ProsePresentation(blocks = ProsePresenter.nativeBlocks(source)).visibleBody())
}

internal suspend fun findStoryMatch(
    session: RpSession, query: String, context: RpReadingContext = RpReadingContext()
): com.adong.adchat.DrawerMessageMatch? {
    val needle = query.trim().replace(Regex("\\s+"), " ")
    if (needle.isEmpty()) return null
    val names = context.names(session)
    for (message in session.messages.asReversed()) {
        currentCoroutineContext().ensureActive()
        val raw = message.content
        if (' ' !in needle && '<' !in raw && '＜' !in raw && '*' !in raw && "{{" !in raw &&
            !raw.contains(needle, ignoreCase = true) && !message.isError) continue
        val preview = message.reviewText(names)
        com.adong.adchat.matchSnippet(message.id, message.role, preview, needle)?.let { return it }
    }
    return null
}

internal suspend fun RpSession.reviewEntries(context: RpReadingContext = RpReadingContext()): List<RpIndexEntry> {
    val names = context.names(this)
    return messages.mapIndexed { i, message ->
        currentCoroutineContext().ensureActive()
        val name = message.name.ifBlank { if (message.isUser) "你" else names.character }
        RpIndexEntry(message.id, i + 1, name, message.reviewText(names), message.bookmarked, message.isUser, message.hidden)
    }
}

internal enum class ReviewFilter(val label: String) { All("全部"), Marks("书签"), User("我的发言"), Character("角色回复") }

internal fun List<RpIndexEntry>.matchReview(query: String, filter: ReviewFilter): List<RpIndexEntry> {
    val key = query.trim()
    return filter { entry ->
        val included = when (filter) {
            ReviewFilter.All -> true
            ReviewFilter.Marks -> entry.bookmarked
            ReviewFilter.User -> entry.user
            ReviewFilter.Character -> !entry.user
        }
        included && (key.isBlank() || entry.name.contains(key, true) || entry.body.contains(key, true))
    }
}

internal fun String.excerptFor(term: String, limit: Int = 110): String {
    searchExcerpt(term.trim(), limit)?.let { return it.text }
    if (length <= limit) return this
    var end = limit.coerceAtLeast(1) - 1
    if (end > 0 && this[end - 1].isHighSurrogate()) end--
    return take(end) + "…"
}

@Composable
internal fun RpReview(vm: RpViewModel, session: RpSession, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(ReviewFilter.All) }
    val list = rememberLazyListState()
    val motion = LocalAsterMotionEnabled.current
    val context = vm.readingContext
    val entries by produceState<List<RpIndexEntry>?>(null, session, context) {
        value = withContext(Dispatchers.Default) { session.reviewEntries(context) }
    }
    val results by produceState(emptyList<RpIndexEntry>(), entries, query, selected) {
        if (query.isNotBlank()) delay(90L)
        val needle = query
        val filter = selected
        value = withContext(Dispatchers.Default) { entries.orEmpty().matchReview(needle, filter) }
    }
    LaunchedEffect(query, selected) { list.scrollToItem(0) }

    AsterPanel(onDismiss = onClose) { finish ->
        val focus = LocalFocusManager.current
        Column(Modifier.fillMaxSize().testTag("rp-review")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AsterIconButton(Icons.Rounded.Close, "关闭回看", { finish {} })
                Text("回看剧情", style = MaterialTheme.typography.titleLarge, color = Ink,
                    modifier = Modifier.weight(1f).padding(horizontal = 5.dp))
                Text("${results.size} 条", style = MaterialTheme.typography.labelLarge,
                    color = MutedInk, modifier = Modifier.padding(end = 12.dp))
            }
            AsterTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 18.dp)
                .testTag("rp-review-search"), placeholder = "搜索台词、旁白或发言人", showClearButton = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) })
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                ReviewFilter.entries.forEach { option ->
                    AsterPillButton(option.label, { selected = option }, compact = true, selected = selected == option)
                }
            }
            HorizontalDivider(color = Hairline)
            AsterReveal(entries == null, label = "rp-review-busy") {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = AccentInk, trackColor = Hairline)
            }
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                if (entries != null && results.isEmpty()) item {
                    val marks = selected == ReviewFilter.Marks && query.isBlank()
                    AsterEmptyState(if (marks) Icons.Rounded.BookmarkBorder else Icons.Rounded.Search,
                        if (marks) "还没有书签" else "没有找到这句话",
                        if (marks) "在全部消息里点按书签，或长按正文添加。" else "试试更短的关键词，或换个筛选范围。")
                }
                items(results, key = { it.messageId }) { entry ->
                    val mark by animateColorAsState(if (entry.bookmarked) AccentSoft else Canvas,
                        AsterSpring.motion(motion) { AsterSpring.snappy() }, label = "bookmark-paper")
                    Row(Modifier.fillMaxWidth().then(if (motion) Modifier.animateItem() else Modifier)
                        .padding(vertical = 2.dp).clip(AsterShape.content).background(mark).clickable(role = Role.Button) {
                            focus.clearFocus()
                            finish { vm.jumpTo(session.id, entry.messageId) }
                        }.padding(start = 10.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val suffix = if (entry.hidden) " · 已隐藏" else ""
                            Text("第 ${entry.number} 条 · ${entry.name}$suffix", style = MaterialTheme.typography.labelLarge,
                                color = if (entry.user) MutedInk else AccentInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val excerpt = entry.body.excerptFor(query).ifBlank { "仅含状态栏或折叠内容" }
                            Text(highlightFind(excerpt, query), color = Ink,
                                style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                        AsterIconButton(if (entry.bookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            if (entry.bookmarked) "移除第 ${entry.number} 条书签" else "标记第 ${entry.number} 条",
                            { vm.bookmark(entry.messageId) }, enabled = !vm.generating, tint = if (entry.bookmarked) AccentInk else MutedInk)
                    }
                }
            }
        }
    }
}
