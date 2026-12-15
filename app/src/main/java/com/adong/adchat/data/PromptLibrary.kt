package com.adong.adchat.data

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException
import java.util.UUID

/** A local text substitution. No code, dynamic lookups or network calls. */
internal data class PromptTemplate(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val body: String = "",
    val builtIn: Boolean = false
) {
    val fields by lazy {
        pattern.findAll(body).map { it.groupValues[1].trim() }.filter(String::isNotEmpty).distinct().toList()
    }

    fun render(values: Map<String, String>): String = buildString {
        var offset = 0
        for (token in pattern.findAll(body)) {
            val name = token.groupValues[1].trim()
            val replacement = if (name.isBlank()) token.value else values[name]?.takeIf { it.isNotBlank() } ?: token.value
            append(body, offset, token.range.first)
            require(replacement.length <= MAX_RENDERED - length) { "填入后的文字过长，请缩短内容" }
            append(replacement)
            offset = token.range.last + 1
        }
        append(body, offset, body.length)
        require(length <= MAX_RENDERED) { "填入后的文字过长，请缩短内容" }
    }

    fun validate() {
        require(title.isNotBlank() && body.isNotBlank()) { "请填写标题和提示词" }
        require(title.length <= 60 && body.length <= MAX_BODY) { "标题最多 60 字，提示词最多 8000 字" }
        require(fields.size <= 8) { "每条提示词最多使用 8 个不同的填空" }
    }

    companion object {
        const val MAX_BODY = 8_000
        const val MAX_RENDERED = 64_000
        private val pattern = Regex("""\{\{([^{}\r\n]{1,32})\}\}""")
    }
}

internal val starterPrompts = listOf(
    PromptTemplate("idea", "梳理想法", "我想弄清楚「{{主题}}」。请先问我一个最重要的问题，再根据我的回答，帮我列出可以马上尝试的第一步。", true),
    PromptTemplate("rewrite", "润色文字", "请面向{{读者}}润色下面的文字。保留原意、事实和语气，不添加虚构细节。先给出改稿，再简述两处主要改动。\n\n{{原文}}", true),
    PromptTemplate("minutes", "整理纪要", "根据以下记录，分列已确定的结论、待办事项和悬而未决的问题。负责人或期限缺失时标注待确认。\n\n{{原文}}", true),
    PromptTemplate("compare", "比较方案", "我要在「{{方案一}}」和「{{方案二}}」之间选择，最在意{{考虑因素}}。请用同一组标准比较收益、限制和风险，指出还缺什么信息。", true),
    PromptTemplate("translate", "自然翻译", "翻译成{{目标语言}}，保留分段、专名和数字，尽量贴近原文的语气。只输出译文。\n\n{{原文}}", true),
    PromptTemplate("scene", "写一段开场", "以{{场景}}为背景，用{{视角}}写一段开场。让细节和人物动作交代氛围，在一个需要做选择的瞬间停笔。", true)
)

internal data class PromptCollection(
    val mine: List<PromptTemplate> = emptyList(),
    val pinned: Set<String> = emptySet()
) {
    fun filtered(query: String): List<PromptTemplate> {
        val search = query.trim()
        return (mine + starterPrompts)
            .filter { search.isEmpty() || it.title.contains(search, true) || it.body.contains(search, true) }
            .sortedByDescending { it.id in pinned }
    }

    fun put(item: PromptTemplate): PromptCollection {
        item.validate()
        require(!item.builtIn && item.id.isNotBlank() && starterPrompts.none { it.id == item.id })
        val next = listOf(item.copy(title = item.title.trim())) + mine.filterNot { it.id == item.id }
        require(next.size <= 60) { "已保存 60 条个人提示词，请先整理后再添加" }
        return copy(mine = next)
    }

    fun remove(id: String) = copy(mine = mine.filterNot { it.id == id }, pinned = pinned - id)
    fun pin(id: String) = copy(pinned = if (id in pinned) pinned - id else pinned + id)
}

/** The library never stores filled variables or the user's chat draft. */
internal class PromptLibrary(context: Context) {
    private val file = AtomicFile(context.noBackupFilesDir.resolve("aster-prompts.json"))

    fun load(): PromptCollection = synchronized(lock) {
        val raw = try {
            file.openRead().use { input -> DocumentImport.boundedBytes(input, 4 * 1024 * 1024, "提示词文件过大") }
        } catch (absent: FileNotFoundException) {
            if (file.baseFile.exists()) throw absent
            return@synchronized PromptCollection()
        }
        decode(JSONObject(raw.toString(Charsets.UTF_8)))
    }

    fun save(collection: PromptCollection) = synchronized(lock) {
        val content = encode(collection).toString().toByteArray(Charsets.UTF_8)
        require(content.size <= 4 * 1024 * 1024)
        val output = file.startWrite()
        try {
            output.write(content)
            file.finishWrite(output)
        } catch (failure: Exception) {
            file.failWrite(output)
            throw failure
        }
    }

    companion object {
        private val lock = Any()
        fun encode(collection: PromptCollection): JSONObject = JSONObject()
            .put("version", 1)
            .put("items", JSONArray().apply {
                collection.mine.forEach { item ->
                    put(JSONObject().put("id", item.id).put("title", item.title).put("body", item.body))
                }
            })
            .put("pinned", JSONArray(collection.pinned.toList()))

        fun decode(root: JSONObject): PromptCollection {
            require(root.getInt("version") == 1)
            val array = root.getJSONArray("items")
            require(array.length() <= 60)
            var result = PromptCollection()
            for (i in array.length() - 1 downTo 0) {
                val row = array.getJSONObject(i)
                val id = row.getString("id")
                require(id.length <= 64 && result.mine.none { it.id == id })
                result = result.put(PromptTemplate(id, row.getString("title"), row.getString("body")))
            }
            val pins = root.getJSONArray("pinned")
            val all = result.filtered("").mapTo(hashSetOf()) { it.id }
            return result.copy(pinned = (0 until pins.length()).map { pins.getString(it) }.filterTo(linkedSetOf()) { it in all })
        }
    }
}

/** Preserve any newer text if the composer changed while a template was open. */
internal fun promptDraft(existing: String, text: String, wrapped: String?): String =
    if (existing.isBlank() || existing == wrapped) text else existing + "\n\n" + text
