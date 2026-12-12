package com.adong.adchat.data.rp

import android.content.Context
import androidx.compose.runtime.Immutable
import com.adong.adchat.data.character.CharacterCardExport
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Small enough for browsing without parsing the character book, scripts or greetings. */
@Immutable
data class RpCardSummary(
    val id: String,
    val name: String,
    val nickname: String = "",
    val description: String = "",
    val tags: List<String> = emptyList(),
    val updatedAt: Long = 0,
    val openingCount: Int = 0,
    val creator: String = ""
) {
    internal fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("nickname", nickname)
        .put("description", description).put("tags", JSONArray(tags))
        .put("updated_at", updatedAt).put("opening_count", openingCount).put("creator", creator)

    internal companion object {
        fun fromJson(obj: JSONObject) = RpCardSummary(
            id = obj.getString("id"),
            name = obj.getString("name"),
            nickname = obj.optString("nickname"),
            description = obj.optString("description"),
            tags = obj.optJSONArray("tags")?.let { tags ->
                (0 until tags.length()).mapNotNull { tags.opt(it) as? String }
            }.orEmpty(),
            updatedAt = obj.getLong("updated_at"),
            openingCount = obj.optInt("opening_count"),
            creator = obj.optString("creator")
        )
    }
}

/**
 * Blocking file store. A single atomic rename commits the summary (line 1) and full snapshot
 * (line 2) together. Existing sessions embed an independent copy and never depend on these files.
 * The caller owns debounce and runs disk operations on Dispatchers.IO.
 */
class RpCardLibrary internal constructor(root: File) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "rp"))

    private val cards = File(root, "cards")
    private val drafts = File(root, "card-drafts")

    fun list(): List<RpCardSummary> = synchronized(lock) {
        cards.listFiles().orEmpty().asSequence()
            .filter { it.isFile && it.extension == "jsonl" && RpCardKey.validId(it.nameWithoutExtension) }
            .mapNotNull { file ->
                runCatching {
                    file.bufferedReader().use { reader ->
                        val summary = RpCardSummary.fromJson(JSONObject(requireNotNull(reader.readLine())))
                        summary.takeIf { it.id == file.nameWithoutExtension }
                    }
                }.getOrNull()
            }
            .sortedWith(compareByDescending<RpCardSummary> { it.updatedAt }.thenBy { it.id })
            .toList()
    }

    fun load(id: String): RpConfig? = synchronized(lock) {
        if (!RpCardKey.validId(id)) return null
        val file = cardFile(id)
        if (!file.isFile) return null
        file.bufferedReader().use { reader ->
            val header = JSONObject(requireNotNull(reader.readLine()))
            check(header.getString("id") == id) { "角色卡目录与文件不匹配" }
            val config = RpConfig.fromJson(JSONObject(requireNotNull(reader.readLine())))
            check(config.cardId == id) { "角色卡内容与文件不匹配" }
            config.withoutBindings()
        }
    }

    fun save(config: RpConfig, asCopy: Boolean = false): RpConfig = synchronized(lock) {
        val id = if (asCopy) UUID.randomUUID().toString() else config.cardId ?: UUID.randomUUID().toString()
        require(RpCardKey.validId(id)) { "无法识别角色卡编号" }
        val saved = config.forPublication().copy(cardId = id)
        val card = saved.card
        val summary = RpCardSummary(
            id = id, name = card.name, nickname = card.nickname,
            description = card.description.ifBlank { card.personality.ifBlank { card.scenario } }
                .take(160).trimEnd { it.isHighSurrogate() },
            tags = card.tags,
            updatedAt = System.currentTimeMillis(),
            openingCount = saved.openings.size,
            creator = card.creator
        )
        RpStore.atomicWrite(cardFile(id), summary.toJson().toString() + "\n" + saved.snapshot())
        saved
    }

    fun remove(id: String): Boolean = synchronized(lock) {
        RpCardKey.validId(id) && cardFile(id).delete()
    }

    fun saveDraft(key: String, config: RpConfig) = synchronized(lock) {
        // Incomplete fields, the chosen tab and empty greeting slots are user input too.
        RpStore.atomicWrite(draftFile(key), config.withoutBindings().snapshot())
    }

    fun loadDraft(key: String): RpConfig? = synchronized(lock) {
        val file = draftFile(key)
        if (!file.isFile) return null
        RpConfig.fromJson(JSONObject(file.readText())).withoutBindings()
    }

    fun clearDraft(key: String) = synchronized(lock) {
        val file = draftFile(key)
        check(!file.exists() || file.delete()) { "无法删除角色卡草稿" }
    }

    fun exportJson(config: RpConfig): String = CharacterCardExport.toJson(config.forPublication().card)

    private fun RpConfig.forPublication(): RpConfig {
        cardValidationError()?.let { throw IllegalArgumentException(it) }
        return withoutBindings().copy(card = card.copy(name = card.name.trim(), nickname = card.nickname.trim()))
            .normalizedGreetings()
    }

    private fun RpConfig.withoutBindings() = copy(userPersona = "", presetId = null)

    private fun RpConfig.snapshot(): String = toJson().apply {
        remove("user_persona")
        remove("preset_id")
    }.toString()

    private fun cardFile(id: String) = File(cards, "$id.jsonl")
    private fun draftFile(key: String): File {
        require(key.isNotBlank()) { "缺少草稿来源" }
        return File(drafts, sha256(key) + ".json")
    }

    private companion object {
        // Also serialize across activity/view model instances sharing the same temp filename.
        val lock = Any()
    }
}
