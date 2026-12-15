package com.adong.adchat.ui.rp

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.adong.adchat.data.ContextTokenEstimate
import com.adong.adchat.data.character.ProsePresenter
import com.adong.adchat.data.character.ThoughtParser
import com.adong.adchat.data.character.mapProseLiterals
import com.adong.adchat.data.character.imageLabels
import com.adong.adchat.ui.markdown.ReadingKind
import com.adong.adchat.ui.markdown.containsCjkOrFullwidth
import com.adong.adchat.ui.markdown.readingInline
import com.adong.adchat.ui.markdown.structuredMessageParts
import com.adong.adchat.ui.screens.PROPER_NAME_TAG
import com.adong.adchat.ui.screens.ReadableText
import com.adong.adchat.data.rp.RpConfig
import com.adong.adchat.data.rp.RpPersona
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

internal data class CardBudget(val character: Long, val opening: Long, val instructions: Long) {
    val total get() = character + opening + instructions
    companion object {
        fun estimate(config: RpConfig): CardBudget {
            fun count(vararg parts: String) = parts.sumOf { ContextTokenEstimate.text(it).toLong() }
            val card = config.card
            val selected = config.normalizedGreetings().opening
            return CardBudget(
                count(card.macroName, card.description, card.personality, card.scenario),
                count(selected),
                count(card.mesExample, card.systemPrompt, card.postHistory, card.depthPrompt?.prompt.orEmpty())
            )
        }
    }
}

@Composable
internal fun CardBudgetSheet(budget: CardBudget, dismiss: () -> Unit) {
    val format = NumberFormat.getIntegerInstance()
    AsterOptionsSheet("角色卡上下文", "预计 ${format.format(budget.total)} tokens", dismiss) {
        listOf("角色与场景" to budget.character, "当前开场" to budget.opening, "示例与指令" to budget.instructions)
            .forEach { (name, tokens) ->
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), color = Ink, style = MaterialTheme.typography.bodyMedium)
                    Text(format.format(tokens), color = MutedInk, style = MaterialTheme.typography.labelLarge)
                }
                AsterProgressBar(progress = tokens.toFloat() / budget.total.coerceAtLeast(1))
            }
        Text("按卡片原文估算，未计入预设、世界书、身份、历史消息和宏展开。实际用量取决于模型与本轮设置。",
            Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall, color = MutedInk)
    }
}

private val previewMacro = Regex(
    """\{\{(char|user|time|date|persona|description|personality|scenario|charVersion|char_version)\}\}|<(USER|BOT|CHAR)>""",
    RegexOption.IGNORE_CASE
)
private val heading = Regex("""(?m)^#{1,6}[\t ]+([^\n]+)$""")
private const val PREVIEW_LIMIT = 100_000

internal data class CardReading(val text: AnnotatedString, val shortened: Boolean)

/** No WebView, scripts, variable writes, random macros or remote requests during offline reading. */
internal fun cardReading(
    input: String, config: RpConfig, userName: String, bodyLimit: Int = PREVIEW_LIMIT
): CardReading {
    val card = config.card
    val charName = card.macroName.ifBlank { "角色" }
    val user = userName.ifBlank { RpPersona.DEFAULT_NAME }
    val now = Date()
    val safeNames = mapOf(
        "char" to charName, "bot" to charName, "user" to user,
        "date" to DateFormat.getDateInstance(DateFormat.LONG).format(now),
        "time" to DateFormat.getTimeInstance(DateFormat.SHORT).format(now),
        "charversion" to card.characterVersion, "char_version" to card.characterVersion
    )
    val fields = mapOf(
        "description" to card.description, "personality" to card.personality, "scenario" to card.scenario,
        "persona" to config.userPersona
    )
    var shortened = input.length > PREVIEW_LIMIT
    var remaining = PREVIEW_LIMIT
    val builder = AnnotatedString.Builder()

    // A field can in turn use {{char}} and {{user}}, but cannot recursively expand other fields.
    fun substitute(raw: String, fieldAllowed: Boolean): String = buildString {
        fun emit(value: String) {
            if (value.length > remaining) shortened = true
            val end = minOf(remaining, value.length)
            append(value, 0, end)
            remaining -= end
        }
        var cursor = 0
        for (match in previewMacro.findAll(raw)) {
            if (remaining == 0) { shortened = true; break }
            emit(raw.substring(cursor, match.range.first))
            val key = match.groupValues[1].ifBlank { match.groupValues[2] }.lowercase()
            val field = fields[key]?.takeIf { fieldAllowed && it.isNotBlank() }
            if (field != null) append(substitute(field.take(PREVIEW_LIMIT), false))
            else emit(safeNames[key] ?: match.value)
            cursor = match.range.last + 1
        }
        emit(raw.substring(cursor))
    }

    fun prose(value: String, title: Boolean = false) {
        val formatted = readingInline(value)
        val base = builder.length
        val length = minOf(PREVIEW_LIMIT - base, formatted.text.length)
        if (length < formatted.text.length) shortened = true
        if (length <= 0) return
        builder.append(formatted.text, 0, length)
        if (title) builder.addStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 1.2.em), base, builder.length)
        for (range in formatted.ranges) {
            val start = base + range.start
            val end = base + minOf(range.end, length)
            if (end <= start) continue
            val style = when (range.kind) {
                ReadingKind.Name -> {
                    builder.addStringAnnotation(PROPER_NAME_TAG, formatted.text.substring(range.start, end - base), start, end)
                    SpanStyle(fontWeight = FontWeight.Medium)
                }
                ReadingKind.Bold -> SpanStyle(fontWeight = FontWeight.Bold)
                ReadingKind.StrongEmphasis, ReadingKind.Emphasis -> {
                    val cjk = containsCjkOrFullwidth(formatted.text.substring(range.start, end - base))
                    SpanStyle(
                        fontWeight = if (range.kind == ReadingKind.StrongEmphasis) FontWeight.Bold else if (cjk) FontWeight.Medium else null,
                        fontStyle = if (cjk) null else FontStyle.Italic
                    )
                }
                ReadingKind.Code -> SpanStyle(fontFamily = FontFamily.Monospace)
                ReadingKind.Strike -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                ReadingKind.Link, ReadingKind.Citation -> SpanStyle(textDecoration = TextDecoration.Underline)
            }
            builder.addStyle(style, start, end)
        }
    }

    // Trim a candidate excerpt only after separating hidden planning from its visible reply.
    val body = ThoughtParser.split(input.take(PREVIEW_LIMIT)).body
    val limit = bodyLimit.coerceIn(0, PREVIEW_LIMIT)
    if (body.length > limit) shortened = true
    for (part in structuredMessageParts(body.take(limit))) {
        val language = part.fence?.language.orEmpty().lowercase()
        if (language.isNotEmpty() && language != "html" && language != "htm") {
            if (builder.length in 1 until PREVIEW_LIMIT) builder.append("\n")
            val start = builder.length
            if (part.content.length > PREVIEW_LIMIT - start) shortened = true
            builder.append(part.content, 0, minOf(part.content.length, PREVIEW_LIMIT - start))
            if (builder.length > start) builder.addStyle(SpanStyle(fontFamily = FontFamily.Monospace), start, builder.length)
            continue
        }
        val expanded = mapProseLiterals(part.content) { raw ->
            imageLabels(substitute(raw.replace("<START>", "\n", ignoreCase = true), true))
        }
        val markdown = ProsePresenter.inertMarkdown(expanded)
        if (markdown.isNotEmpty() && builder.length in 1 until PREVIEW_LIMIT) builder.append("\n")
        var cursor = 0
        for (match in heading.findAll(markdown)) {
            prose(markdown.substring(cursor, match.range.first))
            prose(match.groupValues[1], true)
            cursor = match.range.last + 1
        }
        prose(markdown.substring(cursor))
    }
    return CardReading(builder.toAnnotatedString(), shortened)
}

@Composable
internal fun RpCardReadingPane(
    config: RpConfig,
    userName: String,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val slots = config.openingSlots
    val index = config.selectedSlot
    val card = config.card
    val title = card.macroName.ifBlank { "未命名角色" }
    val raw = slots[index]
    val motion = LocalAsterMotionEnabled.current
    val fallback = listOf(card.description, card.personality, card.scenario).firstOrNull { it.isNotBlank() }
    val text = raw.ifBlank { fallback.orEmpty() }
    Column(modifier.fillMaxSize().testTag("rp-card-preview")) {
        Row(Modifier.padding(horizontal = 18.dp).fillMaxWidth().heightIn(min = 58.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(if (raw.isBlank()) "角色试读" else "开场试读", style = MaterialTheme.typography.titleMedium,
                color = Ink, modifier = Modifier.weight(1f))
            if (slots.size > 1) {
                AsterIconButton(Icons.Rounded.ChevronLeft, "上一个开场", { onSelect((index + slots.lastIndex) % slots.size) })
                Text("${index + 1} / ${slots.size}", style = MaterialTheme.typography.labelLarge, color = MutedInk)
                AsterIconButton(Icons.Rounded.ChevronRight, "下一个开场", { onSelect((index + 1) % slots.size) })
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = Hairline)
        AnimatedContent(
            targetState = index,
            transitionSpec = {
                if (!motion) (EnterTransition.None togetherWith ExitTransition.None).using(null)
                else {
                    val sign = if (targetState > initialState) 1 else -1
                    ((fadeIn(AsterSpring.editorial()) + slideInHorizontally(AsterSpring.spatial()) { sign * it / 10 }) togetherWith
                        (fadeOut(AsterSpring.snappy()) + slideOutHorizontally(AsterSpring.snappy()) { -sign * it / 10 })).using(null)
                }
            }, modifier = Modifier.weight(1f), label = "opening-reading"
        ) { position ->
            // Each opening owns its preview. Keep the outgoing one still while its page slides out.
            val preview by produceState<CardReading?>(null, position, config, userName) {
                if (position != index) return@produceState
                if (value != null) delay(120)
                value = withContext(Dispatchers.Default) { cardReading(text, config, userName) }
            }
            val rendered = preview
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item { Text(title, color = Ink, style = MaterialTheme.typography.headlineMedium) }
                if (raw.isBlank() && fallback != null) item {
                    Text("这个开场还没有内容，先试读角色设定。", color = MutedInk, style = MaterialTheme.typography.bodySmall)
                }
                if (rendered == null) item { AsterLoadingIndicator(size = 18.dp) }
                else if (rendered.text.isBlank()) item {
                    Text(if (text.isBlank()) "写下角色背景或开场白，就能在这里试读。" else "没有可离线显示的文字。",
                        color = MutedInk, style = MaterialTheme.typography.bodyLarge)
                } else {
                    val chunks = (rendered.text.length + 4999) / 5000
                    items(chunks) { chunk ->
                        val start = chunk * 5000
                        ReadableText(rendered.text.subSequence(start, (start + 5000).coerceAtMost(rendered.text.length)),
                            color = Ink, style = MaterialTheme.typography.bodyLarge, selectable = true,
                            modifier = Modifier.testTag("rp-card-preview-$chunk"))
                    }
                }
                if (rendered?.shortened == true) item {
                    Text("试读只显示前 10 万字符，原文完整保留。", color = MutedInk, style = MaterialTheme.typography.bodySmall)
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Shield, null, tint = MutedInk, modifier = Modifier.size(16.dp))
                        Text("离线试读 · 关闭脚本、正则和外部资源", style = MaterialTheme.typography.labelSmall, color = MutedInk)
                    }
                }
            }
        }
    }
}
