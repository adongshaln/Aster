package com.adong.adchat.supermode

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.ChatImageAttachment
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun MemoryPanel(store: SuperStore, tick: Int, draft: String, crop: ChatImageAttachment?, consume: () -> Unit) {
    val context = LocalContext.current
    val notes = remember(tick) { store.notes }
    var edit by remember { mutableStateOf<Preference?>(null) }
    var delete by remember { mutableStateOf<Preference?>(null) }
    var clear by remember { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf(draft.replaceFirst(Regex("^(?:请帮我|请|帮我)?(?:记住|记一下|记得)[，：: ]*"), "").take(120)) }
    var topic by rememberSaveable { mutableStateOf(topicOf(text)) }
    var source by rememberSaveable { mutableStateOf(if (draft.isBlank()) "手动" else "对话草稿") }
    var topicChosen by rememberSaveable { mutableStateOf(false) }
    fun reset() {
        text = ""
        edit = null
        source = "手动"
        topic = Topic.Personal
        topicChosen = false
    }
    Block {
        Heading(if (edit != null) "修改记忆" else "记住一条偏好")
        Hint("只保存核对后的文字。例：奶茶喜欢古茗、三分糖、去冰。")
        Field("偏好 · 最多 120 字", text, lines = 4) {
            text = it
            if (!topicChosen) topic = topicOf(it)
        }
        Choices(Topic.entries.map { it.label }, topic.label) { label ->
            topicChosen = true
            topic = Topic.entries.first { it.label == label }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AsterPillButton("确认保存", {
                runCatching { store.save(edit?.copy(text = text, topic = topic) ?: Preference(text, topic, source)) }
                    .onSuccess { reset(); context.tip("已保存在本机") }
                    .onFailure { context.tip(it.message.orEmpty()) }
            }, primary = true, enabled = text.isNotBlank())
            if (text.isNotEmpty() || edit != null) AsterPillButton("取消", ::reset)
        }
        if (edit == null) ImageInput(false, "", crop, consume) {
            text = it
            topic = topicOf(it)
            source = if (crop == null) "选取的图片" else "星岛选区"
        }
    }
    AdToggleCard("普通对话参考记忆", "开启后，发送时最多向本轮模型提供 5 条相关或通用偏好。临时对话、项目和剧情不使用。",
        remember(tick) { store.chatMemory }, { store.chatMemory = it })
    AdToggleCard("从代办习惯学习", "每类仅在本机留存最近一次确认的方案。连续两次选同一方案时建议记住，关闭会清除候选和观察记录。",
        remember(tick) { store.learnChoices }, { store.learnChoices = it })
    remember(tick) { store.candidates() }.forEach { candidate ->
        Block {
            Heading("这两次都选了它，要记住吗？")
            Hint(candidate.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AsterPillButton("记住", {
                    runCatching { store.save(candidate) }.onSuccess { store.forgetChoices(candidate.topic) }
                        .onFailure { context.tip(it.message.orEmpty()) }
                }, primary = true)
                AsterPillButton("忽略", { store.forgetChoices(candidate.topic) })
            }
        }
    }
    AsterSectionLabel("已确认 · ${notes.size}/60")
    if (notes.isEmpty()) Hint("还没有偏好。在普通对话中输入「记住我喜欢……」也能从草稿保存。")
    notes.forEach { note ->
        Block {
            Hint("${note.topic.label} · ${note.source}")
            Text(note.text, color = Ink)
            Row {
                TextButton(onClick = {
                    edit = note
                    text = note.text
                    topic = note.topic
                    topicChosen = true
                    source = note.source
                    context.tip("在顶部修改记忆")
                }) { Text("修改") }
                TextButton(onClick = { delete = note }) { Text("忘记", color = Danger) }
            }
        }
    }
    if (notes.isNotEmpty()) TextButton(onClick = { clear = true }) { Text("清空记忆", color = Danger) }
    if (delete != null || clear) AdConfirmDialog(
        if (clear) "清空所有记忆？" else "忘记这条偏好？",
        "之后的请求不再附带这些偏好。已经发送的消息和对话记录会保留。", "忘记", "取消", Icons.Rounded.Delete,
        {
            store.forgetChoices(delete?.topic)
            store.notes = if (clear) emptyList() else store.notes.filterNot { it.id == delete?.id }
            reset()
            clear = false
            delete = null
        },
        { clear = false; delete = null }, destructive = true)
}

@Composable
internal fun ImageInput(
    shifts: Boolean, person: String, crop: ChatImageAttachment? = null, consume: () -> Unit = {},
    accept: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var image by remember { mutableStateOf(crop) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            error = ""
            try { image = readSelection(context, uri) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "无法读取，请选取 20 MB 以内的清晰图片。" }
            finally { busy = false }
        }
    }
    val pending = image
    if (pending != null) {
        val reader = remember(pending) { SuperReader(context) }
        val preview = remember(pending) { pending.bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
        preview?.let { Image(it, "即将发送的图片", Modifier.fillMaxWidth().heightIn(max = 196.dp)) }
        Hint(if (reader.destination.isBlank()) "请先配置支持图片的默认对话模型。" else
            "将图片${if (shifts && person.isNotBlank()) "和人员标识" else ""}发送给 ${reader.destination}，结果供你核对。请先遮挡敏感资料。")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AsterPillButton("发送并识别", {
                scope.launch {
                    busy = true
                    error = ""
                    try {
                        val result = reader.extract(pending, shifts, person)
                        accept(result)
                        image = null
                        consume()
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { error = "未能识别。请核对模型的图片能力，或手动填写。" }
                    finally { busy = false }
                }
            }, enabled = !busy && reader.destination.isNotBlank(), primary = true)
            AsterPillButton("移除", { image = null; error = ""; consume() }, enabled = !busy)
        }
    } else AsterPillButton(if (shifts) "选择排班图片" else "从截图提取", {
        runCatching { picker.launch("image/*") }.onFailure { context.tip("没有可用的图片选择器") }
    }, enabled = !busy, icon = Icons.Rounded.Image)
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error.isNotBlank()) Text(error, color = Danger)
}
