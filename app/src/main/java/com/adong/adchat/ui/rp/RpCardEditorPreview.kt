package com.adong.adchat.ui.rp

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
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
import com.adong.adchat.data.rp.RpConfig
import com.adong.adchat.data.rp.RpPersona
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor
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
    """\{\{(char|user|time|date|persona|description|personality|scenario|charVersion)\}\}|<(USER|BOT|CHAR)>""",
    RegexOption.IGNORE_CASE
)
private val htmlMarkup = Regex("""(?i)</?[a-z][a-z0-9:-]*(?:\s|/?>)""")
private val strong = Regex("""\*\*([^*\n]+)\*\*|__([^_\n]+)__|\*([^*\n]+)\*""")
private val heading = Regex("""(?m)^#{1,4}[\t ]+([^\n]+)$""")
private val media = Regex("""!\[([^\]\n]*)]\(([^)\n]+)\)""")
private const val PREVIEW_LIMIT = 100_000

internal data class CardReading(val text: AnnotatedString, val shortened: Boolean)

/**
 * Native, inert rendering. Don't pass imported prose through the chat renderer (remote images),
 * a WebView or the full macro runtime (variables, dice and scripts). Only text and spans survive.
 */
internal fun cardReading(input: String, config: RpConfig, userName: String): CardReading {
    val card = config.card
    val charName = card.macroName.ifBlank { "角色" }
    val user = userName.ifBlank { RpPersona.DEFAULT_NAME }
    val now = Date()
    val source = input.take(PREVIEW_LIMIT)
        .replace(Regex("(?i)<user>"), "{{user}}")
        .replace(Regex("(?i)<(?:bot|char)>"), "{{char}}")
        .replace(media) { it.groupValues[1].ifBlank { "〔图片〕" } }
        .replace("<START>", "\n", ignoreCase = true)
        .replace(Regex("(?im)^\\x60{3}(?:html|htm)?[ \\t]*$"), "")
    val builder = AnnotatedString.Builder()
    var shortened = input.length > PREVIEW_LIMIT
    var newLine = true

    fun append(value: String) {
        val remaining = PREVIEW_LIMIT - builder.length
        if (value.length > remaining) shortened = true
        val part = value.take(remaining)
        if (part.isNotEmpty()) {
            builder.append(part)
            newLine = part.last() == '\n'
        }
    }
    fun breakLine() { if (!newLine) append("\n") }

    fun substitute(raw: String) {
        var cursor = 0
        for (match in previewMacro.findAll(raw)) {
            if (builder.length >= PREVIEW_LIMIT) {
                shortened = true
                return
            }
            append(raw.substring(cursor, match.range.first))
            append(when (match.groupValues[1].lowercase()) {
                "char" -> charName
                "user" -> user
                "date" -> DateFormat.getDateInstance(DateFormat.LONG).format(now)
                "time" -> DateFormat.getTimeInstance(DateFormat.SHORT).format(now)
                "persona" -> config.userPersona.ifBlank { match.value }
                "description" -> card.description
                "personality" -> card.personality
                "scenario" -> card.scenario
                "charversion" -> card.characterVersion
                else -> match.value
            })
            cursor = match.range.last + 1
        }
        append(raw.substring(cursor))
    }
    fun prose(value: String) {
        var cursor = 0
        for (match in strong.findAll(value)) {
            substitute(value.substring(cursor, match.range.first))
            val start = builder.length
            substitute(match.groupValues.drop(1).first { it.isNotEmpty() })
            val style = if (match.groupValues[3].isNotEmpty()) SpanStyle(fontStyle = FontStyle.Italic)
                else SpanStyle(fontWeight = FontWeight.Bold)
            builder.addStyle(style, start, builder.length)
            cursor = match.range.last + 1
        }
        substitute(value.substring(cursor))
    }

    if (htmlMarkup.containsMatchIn(source)) {
        val body = Jsoup.parseBodyFragment(source).body()
        body.select("script,style,link,meta,iframe,object,embed,svg,canvas,template,video,audio,noscript").remove()
        val starts = mutableMapOf<Node, Int>()
        NodeTraversor.traverse(object : NodeVisitor {
            override fun head(node: Node, depth: Int) {
                if (node is TextNode) {
                    prose(node.wholeText)
                } else if (node is Element) {
                    if (node.isBlock) breakLine()
                    starts[node] = builder.length
                    when (node.normalName()) {
                        "li" -> append("• ")
                        "br" -> append("\n")
                        "img" -> append(node.attr("alt").ifBlank { "〔图片〕" })
                    }
                }
            }
            override fun tail(node: Node, depth: Int) {
                if (node !is Element) return
                val start = starts.remove(node) ?: return
                val style = when (node.normalName()) {
                    "b", "strong", "summary", "th" -> SpanStyle(fontWeight = FontWeight.Bold)
                    "h1", "h2", "h3", "h4" -> SpanStyle(fontSize = 1.2.em, fontWeight = FontWeight.Bold)
                    "i", "em", "blockquote" -> SpanStyle(fontStyle = FontStyle.Italic)
                    "code", "pre" -> SpanStyle(fontFamily = FontFamily.Monospace)
                    "u" -> SpanStyle(textDecoration = TextDecoration.Underline)
                    "del", "s" -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                    else -> null
                }
                if (style != null && builder.length > start) builder.addStyle(style, start, builder.length)
                if (node.normalName() == "td" || node.normalName() == "th") append("  ")
                if (node.isBlock) breakLine()
            }
        }, body)
    } else {
        var cursor = 0
        for (match in heading.findAll(source)) {
            prose(source.substring(cursor, match.range.first))
            val start = builder.length
            prose(match.groupValues[1])
            builder.addStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 1.2.em), start, builder.length)
            cursor = match.range.last + 1
        }
        prose(source.substring(cursor))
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
                        SelectionContainer {
                            Text(rendered.text.subSequence(start, (start + 5000).coerceAtMost(rendered.text.length)),
                                color = Ink, style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.testTag("rp-card-preview-$chunk"))
                        }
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
