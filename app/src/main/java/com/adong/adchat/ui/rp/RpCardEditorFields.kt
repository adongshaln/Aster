package com.adong.adchat.ui.rp

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.character.DepthPrompt
import com.adong.adchat.data.rp.RpConfig
import com.adong.adchat.ui.components.AsterIconButton
import com.adong.adchat.ui.components.AsterPillButton
import com.adong.adchat.ui.theme.*

internal enum class CardField(val tag: String, val label: String, val hint: String) {
    Background("description", "背景与世界观", "写下角色的经历、外貌、身份与关系，或从这个世界的规则开始。"),
    Personality("personality", "性格", "说话的语气、习惯、内心的矛盾…"),
    Scene("scenario", "场景", "此时此地，角色和你正在经历什么？"),
    Opening("opening", "开场白", "写下角色发出的第一条消息。也可以留空，由你先说话。"),
    Examples("examples", "示例对话", "<START>\n{{user}}: 你还记得这里吗？\n{{char}}: 当然，那棵树是我们一起种的。"),
    System("system", "角色系统提示", "保留预设原文时插入 {{original}}，再补充角色要求。"),
    After("after", "历史后指令", "放在聊天记录之后，提醒模型续写时需要注意什么。"),
    Depth("depth", "深度提示", "写入指定位置的提示，留空时不注入。"),
    Notes("notes", "作者备注", "写给读者的介绍、使用建议或创作说明。");

    fun read(config: RpConfig): String = with(config.card) {
        when (this@CardField) {
            Background -> description
            Personality -> personality
            Scene -> scenario
            Opening -> config.openingSlots[config.selectedSlot]
            Examples -> mesExample
            System -> systemPrompt
            After -> postHistory
            Depth -> depthPrompt?.prompt.orEmpty()
            Notes -> creatorNotes
        }
    }

    fun replace(config: RpConfig, text: String): RpConfig {
        if (this == Opening) {
            val slots = config.openingSlots.toMutableList()
            slots[config.selectedSlot] = text
            return config.withGreetings(slots, config.selectedSlot)
        }
        val card = config.card
        return config.copy(card = when (this) {
            Background -> card.copy(description = text)
            Personality -> card.copy(personality = text)
            Scene -> card.copy(scenario = text)
            Examples -> card.copy(mesExample = text)
            System -> card.copy(systemPrompt = text)
            After -> card.copy(postHistory = text)
            Depth -> card.copy(depthPrompt = (card.depthPrompt ?: DepthPrompt()).copy(prompt = text))
            Notes -> card.copy(creatorNotes = text)
            Opening -> error("Opening is handled as a set above")
        })
    }
}

internal val RpConfig.openingSlots: List<String>
    get() = openings.ifEmpty {
        if (opening.isNotEmpty()) listOf(opening) else card.greetings.ifEmpty { listOf("") }
    }

internal val RpConfig.selectedSlot: Int get() = openingIndex.coerceIn(0, openingSlots.lastIndex)

/** Selection and IME composition are transient. Text is always written directly to the host's draft. */
@Stable
internal class CardWritingState {
    var active by mutableStateOf<CardField?>(null)
    private val values = mutableStateMapOf<CardField, TextFieldValue>()
    private var owner: FocusRequester? = null

    fun get(field: CardField, config: RpConfig): TextFieldValue {
        val text = field.read(config)
        return values[field]?.takeIf { it.text == text } ?: TextFieldValue(text, TextRange(text.length))
    }

    fun update(field: CardField, next: TextFieldValue, config: RpConfig, onChange: (RpConfig) -> Unit) {
        values[field] = next
        if (field.read(config) != next.text) onChange(field.replace(config, next.text))
    }

    fun focus(field: CardField, requester: FocusRequester, enabled: Boolean) {
        if (enabled) {
            active = field
            owner = requester
        } else if (owner === requester) {
            owner = null
            active = null
            values[field]?.let { values[field] = it.copy(composition = null) }
        }
    }

    fun changeOpening() {
        values.remove(CardField.Opening)
    }
}

internal fun TextFieldValue.insertAtCursor(insertion: String): TextFieldValue {
    val start = selection.min
    return TextFieldValue(text.replaceRange(start, selection.max, insertion), TextRange(start + insertion.length))
}

@Composable
internal fun CardWritingField(
    field: CardField,
    config: RpConfig,
    state: CardWritingState,
    onChange: (RpConfig) -> Unit,
    expand: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val full = expand == null
    val requester = remember { FocusRequester() }
    val focused = state.active == field
    val value = state.get(field, config)
    val motion = LocalAsterMotionEnabled.current
    val stroke by animateColorAsState(
        if (focused) Accent.copy(alpha = .75f) else Hairline.copy(alpha = .7f),
        animationSpec = AsterSpring.motion(motion) { AsterSpring.editorial() }, label = "card-field-border"
    )
    if (full) LaunchedEffect(requester) { requester.requestFocus() }
    Column(modifier.fillMaxWidth()) {
        if (!full) Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(field.label, style = MaterialTheme.typography.titleMedium, color = Ink, modifier = Modifier.weight(1f))
            if (value.text.isNotEmpty()) Text("${value.text.length} 字符", color = MutedInk,
                style = MaterialTheme.typography.labelSmall)
            AsterIconButton(Icons.Rounded.OpenInFull, "专注编辑${field.label}", requireNotNull(expand),
                modifier = Modifier.testTag("rp-card-expand-${field.tag}"), tint = MutedInk)
        }
        val frame = if (full) Modifier.weight(1f).padding(vertical = 12.dp)
            else Modifier.background(Surface, AsterShape.content).border(1.dp, stroke, AsterShape.content).padding(14.dp)
        val lines = when (field) {
            CardField.Background -> 5
            CardField.Opening -> 8
            CardField.Examples -> 4
            else -> 3
        }
        BasicTextField(
            value = value,
            onValueChange = { state.update(field, it, config, onChange) },
            modifier = Modifier.fillMaxWidth().then(frame)
                .focusRequester(requester)
                .onFocusChanged { state.focus(field, requester, it.isFocused) }
                .testTag(if (full) "rp-card-focus" else "rp-card-${field.tag}")
                .semantics { contentDescription = field.label },
            minLines = if (full) 1 else lines,
            maxLines = if (full) Int.MAX_VALUE else lines + 4,
            cursorBrush = SolidColor(Accent),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink),
            decorationBox = { input ->
                Box(Modifier.fillMaxWidth()) {
                    if (value.text.isEmpty()) Text(field.hint, color = MutedInk, style = MaterialTheme.typography.bodyLarge)
                    input()
                }
            }
        )
    }
}

@Composable
internal fun CardMacroRow(field: CardField, insert: (String) -> Unit, done: () -> Unit) {
    val options = remember(field) {
        buildList {
            add("{{char}}")
            add("{{user}}")
            if (field == CardField.Examples) add("<START>")
            if (field == CardField.System || field == CardField.After) add("{{original}}")
            if (field != CardField.Notes) {
                add("{{time}}")
                add("{{date}}")
                add("{{persona}}")
            }
        }
    }
    Row(Modifier.fillMaxWidth().testTag("rp-card-macros"), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(vertical = 5.dp, horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { macro ->
                AsterPillButton(macro, { insert(if (macro == "<START>") "<START>\n" else macro) },
                    compact = true, modifier = Modifier.testTag("rp-card-macro-" + macro.trim('{', '}', '<', '>')))
            }
        }
        AsterIconButton(Icons.Rounded.Check, "完成输入", done, tint = AccentInk)
    }
}
