package com.adong.adchat.data.rp

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.adong.adchat.data.character.WorldBook
import com.adong.adchat.data.character.WorldBookEntry
import com.adong.adchat.data.character.WorldLogic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** Where a library book came from; card books are kept so the user can reuse them on other chats. */
enum class RpLorebookSource { Imported, Card, Created }

/** A named world book in the library. [book] keeps the raw entry data (macros unexpanded). */
data class RpLorebook(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val book: WorldBook,
    val source: RpLorebookSource = RpLorebookSource.Imported,
    /** Card key ([RpCardKey]) for card-sourced books, so re-imports update instead of duplicating. */
    val cardKey: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    /** Reopening a card must not overwrite edits to its shared book. */
    val edited: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("book", JSONObject(book.toJson()))
        .put("source", source.name).put("card_key", cardKey).put("updated_at", updatedAt)
        .put("edited", edited)

    companion object {
        fun fromJson(obj: JSONObject): RpLorebook = RpLorebook(
            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
            name = obj.optString("name"),
            book = WorldBook.fromJson(obj.optJSONObject("book") ?: JSONObject()),
            source = runCatching { RpLorebookSource.valueOf(obj.optString("source")) }.getOrDefault(RpLorebookSource.Imported),
            cardKey = obj.optString("card_key"),
            updatedAt = obj.optLong("updated_at"),
            edited = obj.optBoolean("edited")
        )
    }
}

/** SillyTavern world_info_character_strategy. */
enum class RpWorldStrategy { Evenly, CharacterFirst, GlobalFirst }

/**
 * World-book library + global activation (SillyTavern `selected_world_info`). One JSON file per book
 * under `filesDir/rp/lorebooks/`, plus `settings.json` for the globally enabled ids and strategy.
 * Chat books are bound per session ([RpSession.chatLorebookIds]); the card's embedded book is saved
 * here as a [RpLorebookSource.Card] book and toggled per session ([RpSession.cardBookEnabled]).
 */
class RpLorebookStore internal constructor(private val dir: File) {
    constructor(context: Context) : this(File(File(context.applicationContext.filesDir, "rp"), "lorebooks"))

    private val settingsFile = File(dir, "settings.json")
    @Volatile private var cache: List<RpLorebook>? = null
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()
    private val changeListeners = CopyOnWriteArrayList<() -> Unit>()

    fun addChangeListener(listener: () -> Unit) {
        changeListeners.addIfAbsent(listener)
    }

    fun removeChangeListener(listener: () -> Unit) {
        changeListeners.remove(listener)
    }

    private fun bumpRevision() {
        _revision.value = _revision.value + 1
        changeListeners.forEach { listener -> runCatching { listener() } }
    }

    @Synchronized
    fun list(): List<RpLorebook> = cache ?: run {
        dir.mkdirs()
        dir.listFiles { f -> f.isFile && f.name.endsWith(".json") && f.name != settingsFile.name }.orEmpty()
            .mapNotNull { runCatching { RpLorebook.fromJson(JSONObject(it.readText())) }.getOrNull() }
            .sortedByDescending { it.updatedAt }
            .also { cache = it }
    }

    fun get(id: String): RpLorebook? = list().firstOrNull { it.id == id }

    @Synchronized
    fun save(book: RpLorebook): RpLorebook {
        dir.mkdirs()
        val stamped = book.copy(updatedAt = System.currentTimeMillis())
        write(File(dir, RpStore.safeName(stamped.id) + ".json"), stamped.toJson().toString())
        cache = (list().filterNot { it.id == stamped.id } + stamped).sortedByDescending { it.updatedAt }
        bumpRevision()
        return stamped
    }

    /** Updates entry enabled flags in one atomic write, avoiding N full-file rewrites on batch toggles. */
    @Synchronized
    fun setEntriesEnabled(id: String, predicate: (index: Int, entry: WorldBookEntry) -> Boolean): RpLorebook? {
        val current = get(id) ?: return null
        var changed = false
        val updatedEntries = current.book.entries.mapIndexed { index, entry ->
            val next = predicate(index, entry)
            if (next != entry.enabled) {
                changed = true
                entry.copy(enabled = next)
            } else entry
        }
        if (!changed) return current
        return save(current.copy(book = current.book.copy(entries = updatedEntries), edited = true))
    }

    /** A stale editor must never overwrite another edit or delete the next row after a removal. */
    @Synchronized
    fun editEntry(bookId: String, index: Int?, original: WorldBookEntry?, replacement: WorldBookEntry?): RpLorebook {
        val current = get(bookId) ?: error("这本世界书已移除，请关闭后重新选择")
        val entries = current.book.entries.toMutableList()
        if (index == null) {
            require(original == null && replacement != null)
            val ids = entries.mapIndexedTo(hashSetOf()) { i, entry -> entry.uid.takeIf { it >= 0 } ?: i }
            val next = ids.maxOrNull()?.let { if (it < Int.MAX_VALUE) it + 1 else null }
                ?: generateSequence(0) { it + 1 }.first { it !in ids }
            entries.add(replacement.copy(uid = next))
        } else {
            check(original != null && entries.getOrNull(index) == original) {
                "词条已被修改，请关闭后重新打开再编辑"
            }
            if (replacement == null) entries.removeAt(index)
            else entries[index] = replacement.copy(uid = original.uid)
        }
        return save(current.copy(book = current.book.copy(entries = entries), edited = true))
    }

    fun createBook(name: String, firstEntry: WorldBookEntry): RpLorebook {
        val title = name.trim()
        require(title.isNotBlank()) { "请填写世界书名称" }
        val book = WorldBook(name = title, entries = listOf(firstEntry.copy(uid = 0)))
        return save(RpLorebook(name = title, book = book, source = RpLorebookSource.Created))
    }

    @Synchronized
    fun delete(id: String) {
        File(dir, RpStore.safeName(id) + ".json").delete()
        cache = list().filterNot { it.id == id }
        val currentSettings = settings()
        val rpGlobals = readIdSet(currentSettings, "global").toMutableSet()
        val chatGlobals = readIdSet(currentSettings, "chat_global").toMutableSet()
        val removedGlobal = rpGlobals.remove(id)
        val removedChatGlobal = chatGlobals.remove(id)
        if (removedGlobal || removedChatGlobal) {
            dir.mkdirs()
            val updated = JSONObject(currentSettings.toString())
                .put("global", JSONArray(rpGlobals.toList()))
                .put("chat_global", JSONArray(chatGlobals.toList()))
            write(settingsFile, updated.toString())
            cachedSettings = updated
            cachedSettingsStamp = settingsFile.lastModified()
        }
        bumpRevision()
    }

    /** Saves (or refreshes) the card's embedded book in the library; returns its id, or null if empty. */
    @Synchronized
    fun saveCardBook(cardKey: String, cardName: String, book: WorldBook): String? {
        if (book.entries.isEmpty() || cardKey.isBlank()) return null
        val existing = list().firstOrNull { it.source == RpLorebookSource.Card && it.cardKey == cardKey }
        if (existing != null && (existing.edited || existing.book == book)) return existing.id
        val name = book.name.ifBlank { "$cardName 的世界书" }
        return save((existing ?: RpLorebook(name = name, book = book, source = RpLorebookSource.Card, cardKey = cardKey))
            .copy(name = existing?.name ?: name, book = book)).id
    }

    fun cardBookId(cardKey: String): String? =
        list().firstOrNull { it.source == RpLorebookSource.Card && it.cardKey == cardKey }?.id

    /* ---- global activation ---- */

    @Volatile
    private var cachedSettingsStamp: Long = Long.MIN_VALUE
    @Volatile
    private var cachedSettings: JSONObject = JSONObject()

    private fun settings(): JSONObject {
        val stamp = if (settingsFile.exists()) settingsFile.lastModified() else -1L
        if (stamp == cachedSettingsStamp) return cachedSettings
        val parsed = if (stamp >= 0L) runCatching { JSONObject(settingsFile.readText()) }.getOrDefault(JSONObject()) else JSONObject()
        cachedSettings = parsed
        cachedSettingsStamp = stamp
        return parsed
    }

    private fun readIdSet(obj: JSONObject, key: String): Set<String> = obj.optJSONArray(key)?.let { a ->
        (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) }.toSet()
    }.orEmpty()

    fun globalIds(): Set<String> = readIdSet(settings(), "global")

    @Synchronized
    fun setGlobal(id: String, enabled: Boolean) {
        val ids = globalIds().toMutableSet().apply { if (enabled) add(id) else remove(id) }
        dir.mkdirs()
        val updated = JSONObject(settings().toString()).put("global", JSONArray(ids.toList()))
        write(settingsFile, updated.toString())
        cachedSettings = updated
        cachedSettingsStamp = settingsFile.lastModified()
        bumpRevision()
    }

    /** Books globally enabled for quick Chat conversations (kept strictly separate from RP's [globalIds]). */
    fun chatGlobalIds(): Set<String> = readIdSet(settings(), "chat_global")

    @Synchronized
    fun setChatGlobal(id: String, enabled: Boolean) {
        val ids = chatGlobalIds().toMutableSet().apply { if (enabled) add(id) else remove(id) }
        dir.mkdirs()
        val updated = JSONObject(settings().toString()).put("chat_global", JSONArray(ids.toList()))
        write(settingsFile, updated.toString())
        cachedSettings = updated
        cachedSettingsStamp = settingsFile.lastModified()
        bumpRevision()
    }

    /** Placement preference for Chat worldbook entries: `"before_history"` (default, cache-friendly) or `"original_depth"`. */
    fun chatPlacement(): String = settings().optString("chat_placement")
        .takeIf { it == "before_history" || it == "original_depth" }
        ?: "before_history"

    @Synchronized
    fun setChatPlacement(wire: String) {
        val safe = if (wire == "original_depth") "original_depth" else "before_history"
        dir.mkdirs()
        val updated = JSONObject(settings().toString()).put("chat_placement", safe)
        write(settingsFile, updated.toString())
        cachedSettings = updated
        cachedSettingsStamp = settingsFile.lastModified()
        bumpRevision()
    }

    /** Books active for a Chat conversation: conversation-bound books first, then chat-global books (deduplicated). */
    fun activeChatBooks(boundIds: List<String>): List<WorldBook> {
        val seen = LinkedHashSet<String>()
        fun take(id: String): WorldBook? = id.takeIf { seen.add(it) }?.let(::get)?.book
        val bound = boundIds.mapNotNull(::take)
        val global = chatGlobalIds().mapNotNull(::take)
        return bound + global
    }

    fun strategy(): RpWorldStrategy =
        runCatching { RpWorldStrategy.valueOf(settings().optString("strategy")) }.getOrDefault(RpWorldStrategy.CharacterFirst)

    @Synchronized
    fun setStrategy(strategy: RpWorldStrategy) {
        dir.mkdirs()
        val updated = JSONObject(settings().toString()).put("strategy", strategy.name)
        write(settingsFile, updated.toString())
        cachedSettings = updated
        cachedSettingsStamp = settingsFile.lastModified()
        bumpRevision()
    }

    /**
     * Books active for a session in ST scan order: chat → persona → (character, global by strategy).
     * A book listed in several places is used once, at its first position (ST skips duplicates).
     */
    fun activeBooks(session: RpSession, personaLorebook: String? = null): List<WorldBook> {
        val seen = LinkedHashSet<String>()
        fun take(id: String?): WorldBook? = id?.takeIf { seen.add(it) }?.let(::get)?.book
        val chat = session.chatLorebookIds.mapNotNull(::take)
        val persona = listOfNotNull(take(personaLorebook))
        // The card's own book: the library copy (user-edited) when saved, else the embedded one.
        val character = if (!session.cardBookEnabled) emptyList() else {
            val libraryId = cardBookId(session.cardKey)
            listOfNotNull(if (libraryId != null) take(libraryId) else session.config.card.worldBook.takeIf { it.entries.isNotEmpty() })
        }
        val global = globalIds().mapNotNull(::take)
        val rest = when (strategy()) {
            RpWorldStrategy.GlobalFirst -> global + character
            else -> character + global
        }
        return chat + persona + rest
    }

    private fun write(file: File, text: String) = RpStore.atomicWrite(file, text)

    companion object {
        private val instances = ConcurrentHashMap<String, RpLorebookStore>()

        /** Process-wide shared store so Chat and RP tabs always observe the same library and entry toggles. */
        fun shared(context: Context): RpLorebookStore {
            val dir = File(File(context.applicationContext.filesDir, "rp"), "lorebooks")
            val key = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
            return instances.computeIfAbsent(key) { RpLorebookStore(dir) }
        }

        /** Resolves a human-readable document filename from SAF before falling back to URI path segments. */
        fun resolveDocumentDisplayName(context: Context, uri: Uri, fallback: String = "lorebook.json"): String {
            val queried = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx)?.trim()?.takeIf(String::isNotBlank) else null
                    } else null
                }
            }.getOrNull()
            return queried ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf(String::isNotBlank) ?: fallback
        }

        /**
         * Merges books into one scan input. Entry uids are re-based per book so timed effects and
         * dedupe never collide even when books use large random 6-digit ST uids (e.g. 0..999,999).
         */
        fun merge(books: List<WorldBook>): WorldBook {
            if (books.isEmpty()) return WorldBook()
            if (books.size == 1) return books.first()
            val maxUid = books.asSequence()
                .flatMap { it.entries.asSequence() }
                .maxOfOrNull { it.uid.coerceAtLeast(0).toLong() } ?: 0L
            val stride = maxOf(100_000L, maxUid + 1L)
            val usedUids = HashSet<Int>()
            var fallbackSeq = 0
            val entries = books.flatMapIndexed { bookIndex, book ->
                book.entries.mapIndexed { i, entry ->
                    val baseUid = if (entry.uid >= 0) entry.uid.toLong() else i.toLong()
                    val candidateLong = bookIndex.toLong() * stride + baseUid
                    var resolved = if (candidateLong in 0L..Int.MAX_VALUE.toLong()) {
                        candidateLong.toInt()
                    } else {
                        fallbackSeq++
                    }
                    while (!usedUids.add(resolved)) {
                        resolved = fallbackSeq++
                    }
                    entry.copy(uid = resolved)
                }
            }
            val first = books.first()
            return first.copy(
                entries = entries,
                tokenBudget = books.mapNotNull { it.tokenBudget }.maxOrNull(),
                bookScanDepth = books.mapNotNull { it.bookScanDepth }.maxOrNull(),
                recursiveScanning = books.mapNotNull { it.recursiveScanning }.takeIf { it.isNotEmpty() }?.any { it }
            )
        }

        /**
         * Parses a world book file: SillyTavern native lorebook (`entries` map with key/keysecondary/
         * order/disable…) or a character_book (V2 entries array, as embedded in cards).
         */
        fun parseFile(raw: String, fallbackName: String): RpLorebook {
            val root = JSONObject(raw.trim().removePrefix("\uFEFF"))
            // A whole character card: take its embedded book.
            root.optJSONObject("data")?.optJSONObject("character_book")?.let { return parseFile(it.toString(), fallbackName) }
            val entriesNode = root.opt("entries")
            val native = entriesNode is JSONObject || (entriesNode is JSONArray && (0 until entriesNode.length())
                .any { entriesNode.optJSONObject(it)?.has("keysecondary") == true || entriesNode.optJSONObject(it)?.has("disable") == true })
            val book = if (native) parseNative(root) else parseCharacterBook(root)
            require(book.entries.isNotEmpty()) { "文件里没有世界书条目" }
            val originalName = root.optJSONObject("originalData")?.optString("name").orEmpty().trim()
            val name = root.optString("name").trim()
                .ifBlank { originalName }
                .ifBlank { fallbackName.substringBeforeLast('.').trim() }
                .ifBlank { "导入的世界书" }
            return RpLorebook(name = name, book = book.copy(name = name))
        }

        private fun parseCharacterBook(root: JSONObject): WorldBook {
            val wrapper = JSONObject().put("data", JSONObject().put("name", "x").put("description", "x").put("character_book", root))
            return com.adong.adchat.data.character.CharacterCardFile.parse(wrapper.toString().toByteArray()).rawCard.worldBook
        }

        /** SillyTavern world-info file (world-info.js entry format). */
        private fun parseNative(root: JSONObject): WorldBook {
            val node = root.opt("entries")
            val items: List<JSONObject> = when (node) {
                is JSONObject -> node.keys().asSequence().mapNotNull { node.optJSONObject(it) }.toList()
                is JSONArray -> (0 until node.length()).mapNotNull { node.optJSONObject(it) }
                else -> emptyList()
            }.sortedBy { it.optInt("displayIndex", it.optInt("uid")) }
            val entries = items.mapIndexed { index, e ->
                val logic = e.optInt("selectiveLogic", 0)
                val position = e.optInt("position", 0)
                WorldBookEntry(
                    keys = e.optJSONArray("key").strings(),
                    secondaryKeys = e.optJSONArray("keysecondary").strings(),
                    logic = WorldLogic.fromSt(logic),
                    content = e.optString("content"),
                    enabled = !e.optBoolean("disable", false),
                    constant = e.optBoolean("constant", false),
                    insertionOrder = e.optInt("order", 100),
                    beforeChar = position == 0,
                    caseSensitive = e.optBoolean("caseSensitive", false),
                    comment = e.optString("comment"),
                    uid = e.optInt("uid", index),
                    position = position,
                    depth = e.optInt("depth", 4),
                    role = e.optInt("role", 0),
                    probability = e.optInt("probability", 100),
                    useProbability = e.optBoolean("useProbability", true),
                    group = e.optString("group"),
                    groupOverride = e.optBoolean("groupOverride", false),
                    groupWeight = e.optInt("groupWeight", 100),
                    useGroupScoring = e.nullableBool("useGroupScoring"),
                    sticky = e.nullableInt("sticky"),
                    cooldown = e.nullableInt("cooldown"),
                    delay = e.nullableInt("delay"),
                    scanDepth = e.nullableInt("scanDepth"),
                    matchWholeWords = e.nullableBool("matchWholeWords"),
                    caseSensitiveOverride = e.nullableBool("caseSensitive"),
                    excludeRecursion = e.optBoolean("excludeRecursion", false),
                    preventRecursion = e.optBoolean("preventRecursion", false),
                    delayUntilRecursion = when (val d = e.opt("delayUntilRecursion")) {
                        true -> 1
                        is Number -> d.toInt().coerceAtLeast(0)
                        else -> 0
                    },
                    ignoreBudget = e.optBoolean("ignoreBudget", false),
                    matchPersonaDescription = e.optBoolean("matchPersonaDescription", false),
                    matchCharacterDescription = e.optBoolean("matchCharacterDescription", false),
                    matchCharacterPersonality = e.optBoolean("matchCharacterPersonality", false),
                    matchCharacterDepthPrompt = e.optBoolean("matchCharacterDepthPrompt", false),
                    matchScenario = e.optBoolean("matchScenario", false),
                    matchCreatorNotes = e.optBoolean("matchCreatorNotes", false),
                    outletName = e.optString("outletName"),
                    triggers = e.optJSONArray("triggers").strings(),
                    selective = e.optBoolean("selective", true),
                    selectiveLogic = logic,
                    automationId = e.optString("automationId")
                )
            }
            return WorldBook(entries = entries, recursive = false, recursiveScanning = null)
        }

        private fun JSONArray?.strings(): List<String> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).trim().takeIf(String::isNotEmpty) }

        private fun JSONObject.nullableInt(key: String): Int? =
            if (!has(key) || isNull(key)) null else (opt(key) as? Number)?.toInt()

        private fun JSONObject.nullableBool(key: String): Boolean? =
            if (!has(key) || isNull(key)) null else opt(key) as? Boolean
    }
}
