package com.adong.adchat.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Atomic per-conversation file persistence under `filesDir/conversations/`:
 * - `index.json`: versioned metadata summary & ordering
 * - `<safeId>.json`: complete JSON for a single conversation
 * - `recovery.json`: in-flight stream recovery checkpoint
 *
 * Legacy SharedPreferences blobs (`adchat_conversations` / `conversations_v1` and
 * `adchat_stream_recovery` / `active_stream_v1`) are migrated once with full write + read-back
 * verification before the old keys are removed.
 */
class ConversationStore internal constructor(
    private val dir: File,
    private val prefs: SharedPreferences,
    private val recoveryPrefs: SharedPreferences
) {
    constructor(context: Context) : this(
        dir = File(context.applicationContext.filesDir, DIR_NAME),
        prefs = context.applicationContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE),
        recoveryPrefs = context.applicationContext.getSharedPreferences(LEGACY_RECOVERY_PREFS_NAME, Context.MODE_PRIVATE)
    )

    private val dirLock: Any = lockFor(dir)
    private val lastSavedSignatureById = ConcurrentHashMap<String, String>()
    private val lastSavedSnapshotById = ConcurrentHashMap<String, Conversation>()
    @Volatile private var lastIndexSignature: String? = null
    @Volatile var unreadableFileCount: Int = 0
        private set

    @SuppressLint("ApplySharedPref")
    fun load(): List<Conversation> = synchronized(dirLock) {
        unreadableFileCount = 0
        val migrationFallback = migrateLegacyConversationsIfNeeded()
        migrateLegacyRecoveryIfNeeded()

        val loadedById = linkedMapOf<String, Conversation>()
        val loadedRawSignatureById = hashMapOf<String, String>()
        listConversationFiles().forEach { file ->
            val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            val decoded = raw?.let { runCatching { decodeConversation(JSONObject(it)) }.getOrNull() }
            if (raw == null || decoded == null || decoded.id.isBlank()) {
                // A missing row in memory is not a deletion request. Keep the original for recovery.
                unreadableFileCount++
                return@forEach
            }
            val previous = loadedById[decoded.id]
            if (previous == null || decoded.updatedAt >= previous.updatedAt) {
                loadedById[decoded.id] = decoded
                loadedRawSignatureById[decoded.id] = sha256Hex(raw)
            }
        }
        // Keep any legacy conversations in memory if a previous migration failed verification.
        migrationFallback.forEach { fallback ->
            if (fallback.id.isNotBlank() && fallback.id !in loadedById) {
                loadedById[fallback.id] = fallback
            }
        }

        val stored = loadedById.values.toMutableList()
        var indexDirty = false

        val recovery = readRecoveryConversation(loadedById)
        if (recovery != null) {
            val index = stored.indexOfFirst { it.id == recovery.id }
            val existing = stored.getOrNull(index)
            val stableMessages = existing?.messages?.associateBy { it.id }.orEmpty()
            val restored = recovery.copy(
                messages = recovery.messages.map { message ->
                    val stable = stableMessages[message.id]?.takeIf { it.content == message.content }
                    if (stable?.illustration != null) message.copy(illustration = stable.illustration) else message
                },
                title = existing?.title ?: recovery.title,
                createdAt = existing?.createdAt ?: recovery.createdAt,
                pinned = existing?.pinned ?: recovery.pinned,
                archived = existing?.archived ?: recovery.archived,
                favorite = existing?.favorite ?: recovery.favorite,
                tags = existing?.tags ?: recovery.tags,
                illustrationsEnabled = existing?.illustrationsEnabled ?: recovery.illustrationsEnabled,
                lorebookIds = existing?.lorebookIds ?: recovery.lorebookIds
            )
            var recoveryMerged = false
            if (existing == null) {
                stored += restored
                recoveryMerged = true
            } else if (restored.updatedAt > existing.updatedAt) {
                stored[index] = restored
                recoveryMerged = true
            }
            if (recoveryMerged) {
                val persisted = runCatching {
                    val encoded = encodeConversation(restored, includeStreaming = false).toString()
                    atomicWrite(conversationFile(restored.id), encoded)
                    loadedRawSignatureById[restored.id] = sha256Hex(encoded)
                    indexDirty = true
                }.isSuccess
                if (persisted) {
                    clearRecoveryInternal()
                }
            } else {
                clearRecoveryInternal()
            }
        }

        val deduped = dedupeIds(stored)
        deduped.forEachIndexed { idx, conversation ->
            val before = stored[idx]
            if (conversation !== before) {
                runCatching {
                    val encoded = encodeConversation(conversation, includeStreaming = false).toString()
                    atomicWrite(conversationFile(conversation.id), encoded)
                    loadedRawSignatureById[conversation.id] = sha256Hex(encoded)
                    indexDirty = true
                }
            }
        }

        val sorted = deduped.sortedByDescending { it.updatedAt }
        if (indexDirty || (sorted.isNotEmpty() && !indexFile().isFile)) {
            runCatching { writeIndex(sorted) }
        }

        lastSavedSnapshotById.clear()
        lastSavedSignatureById.clear()
        sorted.forEach { conversation ->
            lastSavedSnapshotById[conversation.id] = conversation
            loadedRawSignatureById[conversation.id]?.let { sig ->
                lastSavedSignatureById[conversation.id] = sig
            }
        }
        sorted
    }

    @SuppressLint("ApplySharedPref")
    fun save(
        conversations: List<Conversation>,
        clearRecoveryMessageId: Long? = null,
        deletedIds: Set<String> = emptySet()
    ) = synchronized(dirLock) {
        val retained = selectRetainedConversations(conversations)
        var anyFileChanged = false

        retained.forEach { conversation ->
            if (conversation.id.isBlank()) return@forEach
            val file = conversationFile(conversation.id)
            if (writeConversationIfDirty(conversation, file)) {
                anyFileChanged = true
            }
        }

        val retainedIds = retained.mapTo(HashSet(retained.size)) { it.id }
        // Never infer deletion from absence. A failed decode, incomplete snapshot or a large
        // history must not silently remove files. An undo in the same snapshot takes precedence.
        for (id in deletedIds) {
            if (id.isBlank() || id in retainedIds) continue
            val file = conversationFile(id)
            if (file.exists()) {
                check(file.delete()) { "无法删除对话文件" }
                anyFileChanged = true
            }
            clearRecoveryForConversationInternal(id)
        }
        lastSavedSnapshotById.keys.retainAll(retainedIds)
        lastSavedSignatureById.keys.retainAll(retainedIds)

        val sorted = retained.sortedByDescending { it.updatedAt }
        if (anyFileChanged || !indexFile().isFile || hasIndexChanged(sorted)) {
            writeIndex(sorted)
        }

        if (clearRecoveryMessageId != null && recoveryMessageIdInternal() == clearRecoveryMessageId) {
            clearRecoveryInternal()
        }
    }

    /** Imported identities are always new. Preserve every pre-existing file and index row. */
    internal fun appendCopies(copies: List<Conversation>) = synchronized(dirLock) {
        if (copies.isEmpty()) return@synchronized
        val files = copies.map { conversationFile(it.id) }
        require(files.distinct().size == copies.size && files.none { it.exists() })
        val summaries = readOrRebuildIndexSummaries()
        try {
            copies.forEachIndexed { index, chat -> writeConversationIfDirty(chat, files[index]) }
            writeIndexSummaries((summaries + copies.map(::summaryOf)).sortedByDescending { it.updatedAt })
        } catch (failure: Exception) {
            files.forEach { it.delete() }
            copies.forEach {
                lastSavedSnapshotById.remove(it.id)
                lastSavedSignatureById.remove(it.id)
            }
            throw failure
        }
    }

    /** Atomically writes one conversation file (skipping disk I/O if unchanged) and updates `index.json`. */
    fun saveConversation(conversation: Conversation) = synchronized(dirLock) {
        if (conversation.id.isBlank()) return@synchronized
        val file = conversationFile(conversation.id)
        val changed = writeConversationIfDirty(conversation, file)
        val summaries = readOrRebuildIndexSummaries().toMutableList()
        val updatedSummary = summaryOf(conversation)
        val existingIdx = summaries.indexOfFirst { it.id == conversation.id }
        val summaryChanged = if (existingIdx >= 0) {
            val prev = summaries[existingIdx]
            summaries[existingIdx] = updatedSummary
            prev != updatedSummary
        } else {
            summaries += updatedSummary
            true
        }
        if (changed || summaryChanged || !indexFile().isFile) {
            writeIndexSummaries(summaries.sortedByDescending { it.updatedAt })
        }
    }

    /** Deletes a single conversation file, updates `index.json`, and clears any matching recovery checkpoint. */
    @SuppressLint("ApplySharedPref")
    fun deleteConversationFile(id: String) = synchronized(dirLock) {
        if (id.isBlank()) return@synchronized
        val file = conversationFile(id)
        if (file.exists()) {
            file.delete()
        }
        lastSavedSnapshotById.remove(id)
        lastSavedSignatureById.remove(id)
        clearRecoveryForConversationInternal(id)

        val summaries = readOrRebuildIndexSummaries().filterNot { it.id == id }
        if (indexFile().isFile || summaries.isNotEmpty()) {
            writeIndexSummaries(summaries.sortedByDescending { it.updatedAt })
        }
    }

    @SuppressLint("ApplySharedPref")
    fun saveStreamRecovery(conversation: Conversation) = synchronized(dirLock) {
        // This runs on Dispatchers.IO and atomically persists a paid partial response
        // before acknowledging the checkpoint to the streaming loop.
        // Once the user turn is durable, subsequent checkpoints need only the partial reply.
        // Until then retain the full transcript so a kill before the first save is recoverable.
        val stable = lastSavedSnapshotById[conversation.id]
        val previous = conversation.messages.getOrNull(conversation.messages.lastIndex - 1)
        val last = conversation.messages.lastOrNull()
        val compact = stable != null && previous != null && last?.isInterrupted == true && last.role == "assistant" &&
            stable.messages.size == conversation.messages.size - 1 &&
            stable.messages.lastOrNull()?.let { it.id == previous.id && it.content == previous.content } == true &&
            lastSavedSignatureById.containsKey(conversation.id) && conversationFile(conversation.id).isFile
        val encoded = if (compact) {
            encodeConversation(conversation.copy(messages = listOf(requireNotNull(last))), includeStreaming = true)
                .put("baseMessageId", requireNotNull(previous).id).toString()
        } else encodeConversation(conversation, includeStreaming = true).toString()
        atomicWrite(recoveryFile(), encoded)
        if (recoveryPrefs.contains(RECOVERY_KEY)) {
            recoveryPrefs.edit().remove(RECOVERY_KEY).commit()
        }
    }

    /** Clears both the new `recovery.json` and legacy `adchat_stream_recovery` if they match [conversationId]. */
    @SuppressLint("ApplySharedPref")
    fun clearRecoveryForConversation(conversationId: String) = synchronized(dirLock) {
        clearRecoveryForConversationInternal(conversationId)
    }

    /** Unconditionally clears both new and legacy recovery checkpoints. */
    @SuppressLint("ApplySharedPref")
    fun clearRecovery() = synchronized(dirLock) {
        clearRecoveryInternal()
    }

    internal fun conversationFile(id: String): File = File(dir, safeFileName(id))

    internal fun indexFile(): File = File(dir, INDEX_FILE)

    internal fun recoveryFile(): File = File(dir, RECOVERY_FILE)

    private fun writeConversationIfDirty(conversation: Conversation, file: File): Boolean {
        val prevSnapshot = lastSavedSnapshotById[conversation.id]
        if (prevSnapshot != null && prevSnapshot == conversation && file.isFile) {
            return false
        }
        val encoded = encodeConversation(conversation, includeStreaming = false).toString()
        val signature = sha256Hex(encoded)
        if (lastSavedSignatureById[conversation.id] == signature && file.isFile) {
            lastSavedSnapshotById[conversation.id] = conversation
            return false
        }
        atomicWrite(file, encoded)
        lastSavedSignatureById[conversation.id] = signature
        lastSavedSnapshotById[conversation.id] = conversation
        return true
    }

    @SuppressLint("ApplySharedPref")
    private fun migrateLegacyConversationsIfNeeded(): List<Conversation> {
        val legacyRaw = prefs.getString(KEY, null) ?: return emptyList()
        if (legacyRaw.isBlank()) {
            prefs.edit().remove(KEY).commit()
            return emptyList()
        }
        val array = runCatching { JSONArray(legacyRaw) }.getOrNull() ?: run {
            unreadableFileCount++
            return emptyList()
        }
        var hasUnreadableEntry = false
        val expectedById = linkedMapOf<String, Conversation>()
        for (i in 0 until array.length()) {
            val decoded = runCatching { decodeConversation(array.getJSONObject(i)) }.getOrNull()
                ?.takeIf { it.id.isNotBlank() }
            if (decoded == null) {
                hasUnreadableEntry = true
                continue
            }
            val prev = expectedById[decoded.id]
            if (prev == null || decoded.updatedAt >= prev.updatedAt) {
                expectedById[decoded.id] = decoded
            }
        }
        if (hasUnreadableEntry) unreadableFileCount++
        if (expectedById.isEmpty()) {
            if (array.length() == 0) {
                prefs.edit().remove(KEY).commit()
            }
            return emptyList()
        }

        dir.mkdirs()
        var allOk = true
        expectedById.forEach { (id, conversation) ->
            val file = conversationFile(id)
            val alreadyValid = file.isFile && readValidConversation(file)?.id == id
            if (!alreadyValid) {
                val writeResult = runCatching {
                    val encoded = encodeConversation(conversation, includeStreaming = false).toString()
                    atomicWrite(file, encoded)
                }
                if (writeResult.isFailure) {
                    allOk = false
                }
            }
        }

        if (allOk) {
            val allOnDisk = listConversationFiles().mapNotNull(::readValidConversation)
            val indexWrite = runCatching { writeIndex(allOnDisk.sortedByDescending { it.updatedAt }) }
            if (indexWrite.isFailure) {
                allOk = false
            }
        }

        // Strict read-back verification before touching the legacy SharedPreferences blob.
        if (allOk) {
            for (id in expectedById.keys) {
                val verified = readValidConversation(conversationFile(id))
                if (verified == null || verified.id != id) {
                    allOk = false
                    break
                }
            }
        }
        if (allOk) {
            val verifiedIndexIds = readIndexIds()
            if (verifiedIndexIds == null || !verifiedIndexIds.containsAll(expectedById.keys)) {
                allOk = false
            }
        }

        return if (allOk) {
            val editor = prefs.edit()
            if (hasUnreadableEntry) editor.putString("${KEY}_unreadable_${System.currentTimeMillis()}", legacyRaw)
            editor.remove(KEY).commit()
            emptyList()
        } else {
            expectedById.values.toList()
        }
    }

    @SuppressLint("ApplySharedPref")
    private fun migrateLegacyRecoveryIfNeeded() {
        val legacyRaw = recoveryPrefs.getString(RECOVERY_KEY, null) ?: return
        if (legacyRaw.isBlank()) {
            recoveryPrefs.edit().remove(RECOVERY_KEY).commit()
            return
        }
        val legacyRecovery = runCatching { decodeConversation(JSONObject(legacyRaw)) }
            .getOrNull()
            ?.takeIf { it.id.isNotBlank() && it.messages.isNotEmpty() }
        if (legacyRecovery == null) {
            unreadableFileCount++
            recoveryPrefs.edit().putString("${RECOVERY_KEY}_unreadable_${System.currentTimeMillis()}", legacyRaw)
                .remove(RECOVERY_KEY).commit()
            return
        }

        val target = recoveryFile()
        val existingNew = readValidConversation(target)?.takeIf { it.messages.isNotEmpty() }
        val shouldWrite = existingNew == null || legacyRecovery.updatedAt > existingNew.updatedAt
        val migratedOk = runCatching {
            if (shouldWrite) {
                atomicWrite(target, encodeConversation(legacyRecovery, includeStreaming = true).toString())
            }
            val verified = readValidConversation(target)
            verified != null && verified.messages.isNotEmpty() &&
                (if (shouldWrite) verified.id == legacyRecovery.id && verified.messages.size == legacyRecovery.messages.size else true)
        }.getOrDefault(false)

        if (migratedOk) {
            recoveryPrefs.edit().remove(RECOVERY_KEY).commit()
        }
    }

    private fun readRecoveryConversation(stored: Map<String, Conversation>): Conversation? {
        val file = recoveryFile()
        if (file.isFile) {
            val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()?.takeIf { it.isNotBlank() }
            val json = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
            val parsed = json?.let { runCatching { decodeConversation(it) }.getOrNull() }
                ?.takeIf { it.id.isNotBlank() && it.messages.isNotEmpty() }
            if (parsed == null) {
                preserveUnreadableRecovery(file)
            } else if (json?.has("baseMessageId") == true) {
                val existing = stored[parsed.id]
                val partial = parsed.messages.singleOrNull()?.takeIf { it.isInterrupted && it.role == "assistant" }
                when {
                    partial != null && existing?.messages?.any { it.id == partial.id } == true -> {
                        // A crash after committing the final answer but before cleanup.
                        clearRecoveryInternal()
                        return null
                    }
                    partial != null && existing != null && existing.messages.lastOrNull()?.id == json.optLong("baseMessageId", Long.MIN_VALUE) ->
                        return existing.copy(
                            messages = existing.messages + partial,
                            updatedAt = maxOf(existing.updatedAt + 1L, parsed.updatedAt)
                        )
                    else -> {
                        preserveUnreadableRecovery(file)
                        return null
                    }
                }
            } else {
                val existing = stored[parsed.id]
                val partial = parsed.messages.last().takeIf { it.isInterrupted && it.role == "assistant" }
                if (partial != null && existing != null) {
                    // Completion can be durable even if checkpoint cleanup was interrupted.
                    // Message identity takes precedence over a wall clock that moved backwards.
                    if (existing.messages.any { it.id == partial.id }) {
                        clearRecoveryInternal()
                        return null
                    }
                    // A full checkpoint may have raced the first save of its user turn.
                    // Keep newer tags, title, routing and other edits on that same prefix.
                    if (existing.messages.size == parsed.messages.size - 1 &&
                        existing.messages.indices.all { index ->
                            val saved = existing.messages[index]
                            val candidate = parsed.messages[index]
                            saved.id == candidate.id && saved.role == candidate.role && saved.content == candidate.content
                        }) {
                        return existing.copy(
                            messages = existing.messages + partial,
                            updatedAt = maxOf(existing.updatedAt + 1L, parsed.updatedAt)
                        )
                    }
                }
                return parsed
            }
        }
        val legacyRaw = recoveryPrefs.getString(RECOVERY_KEY, null)?.takeIf { it.isNotBlank() } ?: return null
        val parsed = runCatching { decodeConversation(JSONObject(legacyRaw)) }
            .getOrNull()
            ?.takeIf { it.messages.isNotEmpty() }
        if (parsed == null) {
            clearRecoveryInternal()
        }
        return parsed
    }

    private fun preserveUnreadableRecovery(file: File) {
        unreadableFileCount++
        file.renameTo(File(dir, "recovery-${System.currentTimeMillis()}.bak"))
    }

    private fun recoveryMessageIdInternal(): Long? {
        val fileRaw = recoveryFile().takeIf { it.isFile }
            ?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
            ?.takeIf { it.isNotBlank() }
        val raw = fileRaw ?: recoveryPrefs.getString(RECOVERY_KEY, null)?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            val messages = JSONObject(raw).optJSONArray("messages") ?: return@runCatching null
            if (messages.length() == 0) return@runCatching null
            messages.optJSONObject(messages.length() - 1)?.optLong("id")
        }.getOrNull()
    }

    @SuppressLint("ApplySharedPref")
    private fun clearRecoveryInternal() {
        val file = recoveryFile()
        if (file.exists()) {
            file.delete()
        }
        if (recoveryPrefs.contains(RECOVERY_KEY)) {
            recoveryPrefs.edit().remove(RECOVERY_KEY).commit()
        }
    }

    @SuppressLint("ApplySharedPref")
    private fun clearRecoveryForConversationInternal(conversationId: String) {
        val file = recoveryFile()
        if (file.isFile) {
            val matchesFile = runCatching {
                JSONObject(file.readText(Charsets.UTF_8)).optString("id") == conversationId
            }.getOrDefault(false)
            if (matchesFile) {
                file.delete()
            }
        }
        val legacyRaw = recoveryPrefs.getString(RECOVERY_KEY, null)?.takeIf { it.isNotBlank() }
        if (legacyRaw != null) {
            val matchesLegacy = runCatching {
                JSONObject(legacyRaw).optString("id") == conversationId
            }.getOrDefault(false)
            if (matchesLegacy) {
                recoveryPrefs.edit().remove(RECOVERY_KEY).commit()
            }
        }
    }

    private fun dedupeIds(conversations: List<Conversation>): List<Conversation> {
        conversations.forEach { conversation ->
            conversation.messages.forEach { message ->
                ChatMessageIds.observe(message.id)
            }
        }
        return conversations.map { conversation ->
            val seen = HashSet<Long>(conversation.messages.size)
            if (conversation.messages.all { seen.add(it.id) }) {
                conversation
            } else {
                val unique = HashSet<Long>(conversation.messages.size)
                val fixed = conversation.messages.map { message ->
                    if (unique.add(message.id)) {
                        message
                    } else {
                        message.copy(id = ChatMessageIds.next()).also { unique.add(it.id) }
                    }
                }
                conversation.copy(messages = fixed)
            }
        }
    }

    private fun listConversationFiles(): List<File> =
        dir.listFiles { file ->
            file.isFile &&
                file.name.endsWith(".json") &&
                file.name != INDEX_FILE &&
                file.name != RECOVERY_FILE
        }.orEmpty().toList()

    private fun readValidConversation(file: File): Conversation? {
        if (!file.isFile) return null
        return runCatching {
            decodeConversation(JSONObject(file.readText(Charsets.UTF_8)))
        }.getOrNull()?.takeIf { it.id.isNotBlank() }
    }

    private fun selectRetainedConversations(conversations: List<Conversation>): List<Conversation> {
        val deduplicated = linkedMapOf<String, Conversation>()
        conversations.forEach { conversation ->
            if (conversation.id.isNotBlank()) {
                deduplicated[conversation.id] = conversation
            }
        }
        return deduplicated.values.toList()
    }

    private data class IndexSummary(
        val id: String,
        val fileName: String,
        val title: String,
        val createdAt: Long,
        val updatedAt: Long,
        val pinned: Boolean,
        val archived: Boolean,
        val favorite: Boolean,
        val messageCount: Int
    )

    private fun summaryOf(conversation: Conversation) = IndexSummary(
        id = conversation.id,
        fileName = safeFileName(conversation.id),
        title = conversation.title,
        createdAt = conversation.createdAt,
        updatedAt = conversation.updatedAt,
        pinned = conversation.pinned,
        archived = conversation.archived,
        favorite = conversation.favorite,
        messageCount = conversation.messages.count { !it.isStreaming }
    )

    private fun encodeIndex(summaries: List<IndexSummary>): String = JSONObject()
        .put("version", INDEX_VERSION)
        .put("items", JSONArray().apply {
            summaries.forEach { item ->
                put(JSONObject()
                    .put("id", item.id)
                    .put("fileName", item.fileName)
                    .put("title", item.title)
                    .put("createdAt", item.createdAt)
                    .put("updatedAt", item.updatedAt)
                    .put("pinned", item.pinned)
                    .put("archived", item.archived)
                    .put("favorite", item.favorite)
                    .put("messageCount", item.messageCount))
            }
        })
        .toString()

    private fun hasIndexChanged(conversations: List<Conversation>): Boolean {
        val encoded = encodeIndex(conversations.map(::summaryOf))
        return sha256Hex(encoded) != lastIndexSignature
    }

    private fun writeIndex(conversations: List<Conversation>) {
        writeIndexSummaries(conversations.map(::summaryOf))
    }

    private fun writeIndexSummaries(summaries: List<IndexSummary>) {
        val encoded = encodeIndex(summaries)
        val signature = sha256Hex(encoded)
        if (signature == lastIndexSignature && indexFile().isFile) return
        atomicWrite(indexFile(), encoded)
        lastIndexSignature = signature
    }

    private fun readIndexIds(): Set<String>? = runCatching<Set<String>?> {
        val file = indexFile()
        if (!file.isFile) return@runCatching null
        val root = JSONObject(file.readText(Charsets.UTF_8))
        if (root.optInt("version", 0) != INDEX_VERSION) return@runCatching null
        val items = root.optJSONArray("items") ?: return@runCatching null
        buildSet {
            for (i in 0 until items.length()) {
                val id = items.optJSONObject(i)?.optString("id").orEmpty()
                if (id.isNotBlank()) add(id)
            }
        }
    }.getOrNull()

    private fun readOrRebuildIndexSummaries(): List<IndexSummary> {
        val file = indexFile()
        if (file.isFile) {
            val parsed = runCatching {
                val root = JSONObject(file.readText(Charsets.UTF_8))
                val items = root.optJSONArray("items") ?: JSONArray()
                buildList {
                    for (i in 0 until items.length()) {
                        val obj = items.optJSONObject(i) ?: continue
                        val id = obj.optString("id")
                        if (id.isBlank()) continue
                        add(IndexSummary(
                            id = id,
                            fileName = obj.optString("fileName").ifBlank { safeFileName(id) },
                            title = obj.optString("title"),
                            createdAt = obj.optLong("createdAt"),
                            updatedAt = obj.optLong("updatedAt"),
                            pinned = obj.optBoolean("pinned"),
                            archived = obj.optBoolean("archived"),
                            favorite = obj.optBoolean("favorite"),
                            messageCount = obj.optInt("messageCount")
                        ))
                    }
                }
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return listConversationFiles().mapNotNull(::readValidConversation).map(::summaryOf)
    }

    internal fun decodeConversation(item: JSONObject): Conversation {
        // An empty draft is encoded as []. A missing or malformed field must never be
        // interpreted as an empty conversation and written over the damaged original.
        val messagesJson = item.getJSONArray("messages")
        val messages = buildList {
            for (j in 0 until messagesJson.length()) {
                val message = messagesJson.getJSONObject(j)
                require(message.optString("role").isNotBlank()) { "缺少消息角色" }
                val messageId = if (message.has("id") && !message.isNull("id")) {
                    message.optLong("id")
                } else {
                    ChatMessageIds.next()
                }
                add(ChatMessage(
                    id = messageId,
                    role = message.optString("role"),
                    content = message.optString("content"),
                    reasoning = message.optString("reasoning"),
                    previousContent = message.optString("previousContent"),
                    previousReasoning = message.optString("previousReasoning"),
                    requestProtocol = message.optString("requestProtocol"),
                    reasoningEffort = message.optString("reasoningEffort"),
                    requestWebSearchEnabled = message.optBoolean("requestWebSearchEnabled").takeIf { message.has("requestWebSearchEnabled") && !message.isNull("requestWebSearchEnabled") },
                    requestFileCreationEnabled = message.optBoolean("requestFileCreationEnabled").takeIf { message.has("requestFileCreationEnabled") && !message.isNull("requestFileCreationEnabled") },
                    delegatedSearchProfileName = message.optString("delegatedSearchProfileName"),
                    delegatedSearchModel = message.optString("delegatedSearchModel"),
                    xSearchEnabled = message.optBoolean("xSearchEnabled").takeIf { message.has("xSearchEnabled") && !message.isNull("xSearchEnabled") },
                    isContinuation = message.optBoolean("isContinuation"),
                    attachments = decodeAttachments(message.optJSONArray("attachments")),
                    isError = message.optBoolean("isError"),
                    failedBeforeDispatch = message.optBoolean("failedBeforeDispatch"),
                    isStreaming = false,
                    isInterrupted = message.optBoolean("isInterrupted"),
                    isStopped = message.optBoolean("isStopped"),
                    isRecovering = false,
                    streamRecoveryCount = message.optInt("streamRecoveryCount"),
                    profileName = message.optString("profileName"),
                    model = message.optString("model"),
                    usage = message.optJSONObject("usage")?.let(::decodeUsage),
                    citations = decodeCitations(message.optJSONArray("citations")),
                    references = decodeGeneratedFiles(message.optJSONArray("references")),
                    requestSelection = message.optJSONObject("requestSelection")?.let(ChatRequestSelection::decode),
                    generatedFiles = decodeGeneratedFiles(message.optJSONArray("generatedFiles")),
                    toolActivities = decodeToolActivities(message.optJSONArray("toolActivities")),
                    illustration = decodeChatIllustration(message.optJSONObject("illustration"))
                ))
            }
        }
        return Conversation(
            id = item.optString("id"),
            title = item.optString("title").ifBlank { "\u672a\u547d\u540d\u5bf9\u8bdd" },
            messages = messages,
            createdAt = item.optLong("createdAt", System.currentTimeMillis()),
            updatedAt = item.optLong("updatedAt", System.currentTimeMillis()),
            profileId = item.optString("profileId"),
            model = item.optString("model"),
            titleSummarized = item.optBoolean("titleSummarized"),
            pinned = item.optBoolean("pinned"),
            archived = item.optBoolean("archived"),
            favorite = item.optBoolean("favorite"),
            illustrationsEnabled = item.optBoolean("illustrationsEnabled"),
            lorebookIds = item.optJSONArray("lorebookIds")?.let { arr ->
                buildList {
                    for (index in 0 until arr.length()) {
                        arr.optString(index).trim().takeIf(String::isNotBlank)?.let(::add)
                    }
                }.distinct()
            }.orEmpty(),
            tags = item.optJSONArray("tags")?.let { tags ->
                buildList {
                    for (index in 0 until tags.length()) {
                        tags.optString(index).trim().takeIf(String::isNotBlank)?.let(::add)
                    }
                }.map { it.take(MAX_TAG_LENGTH) }.distinct().take(MAX_TAGS)
            }.orEmpty()
        )
    }

    internal fun encodeConversation(conversation: Conversation, includeStreaming: Boolean): JSONObject = JSONObject()
        .put("id", conversation.id)
        .put("title", conversation.title)
        .put("createdAt", conversation.createdAt)
        .put("updatedAt", conversation.updatedAt)
        .put("profileId", conversation.profileId)
        .put("model", conversation.model)
        .put("titleSummarized", conversation.titleSummarized)
        .put("pinned", conversation.pinned)
        .put("archived", conversation.archived)
        .put("favorite", conversation.favorite)
        .put("illustrationsEnabled", conversation.illustrationsEnabled)
        .put("lorebookIds", JSONArray(conversation.lorebookIds.distinct()))
        .put("tags", JSONArray(conversation.tags.map { it.take(MAX_TAG_LENGTH) }.take(MAX_TAGS)))
        .put("messages", JSONArray().apply {
            conversation.messages.filter { includeStreaming || !it.isStreaming }.forEach { message ->
                put(JSONObject()
                    .put("id", message.id)
                    .put("role", message.role)
                    .put("content", message.content)
                    .put("reasoning", message.reasoning)
                    .put("previousContent", message.previousContent)
                    .put("previousReasoning", message.previousReasoning)
                    .put("requestProtocol", message.requestProtocol)
                    .put("reasoningEffort", message.reasoningEffort)
                    .put("requestWebSearchEnabled", message.requestWebSearchEnabled)
                    .put("requestFileCreationEnabled", message.requestFileCreationEnabled)
                    .put("delegatedSearchProfileName", message.delegatedSearchProfileName)
                    .put("delegatedSearchModel", message.delegatedSearchModel)
                    .put("xSearchEnabled", message.xSearchEnabled)
                    .put("isContinuation", message.isContinuation)
                    .put("attachments", encodeAttachments(message.attachments))
                    .put("isError", message.isError)
                    .apply { if (message.failedBeforeDispatch) put("failedBeforeDispatch", true) }
                    .put("isInterrupted", message.isInterrupted)
                    .put("isStopped", message.isStopped)
                    .put("streamRecoveryCount", message.streamRecoveryCount)
                    .put("profileName", message.profileName)
                    .put("model", message.model)
                    .put("usage", message.usage?.let(::encodeUsage))
                    .put("citations", encodeCitations(message.citations))
                    .put("references", encodeGeneratedFiles(message.references))
                    .put("requestSelection", message.requestSelection?.encode())
                    .put("generatedFiles", encodeGeneratedFiles(message.generatedFiles))
                    .put("toolActivities", encodeToolActivities(message.toolActivities))
                    .put("illustration", message.illustration?.toJson()))
            }
        })

    private fun encodeCitations(citations: List<ChatCitation>): JSONArray = JSONArray().apply {
        citations.forEach { citation ->
            put(JSONObject()
                .put("title", citation.title)
                .put("url", citation.url)
                .put("startIndex", citation.startIndex)
                .put("endIndex", citation.endIndex))
        }
    }

    private fun decodeCitations(array: JSONArray?): List<ChatCitation> = buildList {
        if (array == null) return@buildList
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val url = item.optString("url").takeIf(String::isNotBlank) ?: continue
            add(ChatCitation(
                title = item.optString("title").ifBlank { url },
                url = url,
                startIndex = item.optInt("startIndex").takeIf { item.has("startIndex") && !item.isNull("startIndex") },
                endIndex = item.optInt("endIndex").takeIf { item.has("endIndex") && !item.isNull("endIndex") }
            ))
        }
    }

    private fun encodeGeneratedFiles(files: List<ChatFileAttachment>): JSONArray = JSONArray().apply {
        files.forEach { file ->
            put(JSONObject()
                .put("id", file.id)
                .put("name", file.name)
                .put("mimeType", file.mimeType)
                .put("content", file.content)
                .put("encoding", file.encoding))
        }
    }

    private fun decodeGeneratedFiles(array: JSONArray?): List<ChatFileAttachment> = buildList {
        if (array == null) return@buildList
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            add(ChatFileAttachment(
                id = item.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                name = item.optString("name").ifBlank { "document.txt" },
                mimeType = item.optString("mimeType").ifBlank { "text/plain" },
                content = item.optString("content"),
                encoding = item.optString("encoding", "utf-8")
            ))
        }
    }

    private fun encodeToolActivities(activities: List<ChatToolActivity>): JSONArray = JSONArray().apply {
        activities.forEach { activity ->
            put(JSONObject()
                .put("id", activity.id)
                .put("name", activity.name)
                .put("label", activity.label)
                .put("status", activity.status))
        }
    }

    private fun decodeToolActivities(array: JSONArray?): List<ChatToolActivity> = buildList {
        if (array == null) return@buildList
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            add(ChatToolActivity(
                id = item.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                name = item.optString("name"),
                label = item.optString("label"),
                status = item.optString("status").ifBlank { TOOL_STATUS_COMPLETED }
            ))
        }
    }

    internal companion object {
        const val LEGACY_PREFS_NAME = "adchat_conversations"
        const val LEGACY_RECOVERY_PREFS_NAME = "adchat_stream_recovery"
        const val KEY = "conversations_v1"
        const val RECOVERY_KEY = "active_stream_v1"
        const val DIR_NAME = "conversations"
        const val INDEX_FILE = "index.json"
        const val RECOVERY_FILE = "recovery.json"
        const val INDEX_VERSION = 1
        private const val MAX_TAGS = 5
        private const val MAX_TAG_LENGTH = 24
        private val SAFE_SIMPLE_ID = Regex("^[A-Za-z0-9_-]{1,80}$")
        private val RESERVED_NAMES = setOf("index", "recovery")
        private val dirLocks = ConcurrentHashMap<String, Any>()

        private fun lockFor(dir: File): Any {
            val key = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
            return dirLocks.computeIfAbsent(key) { Any() }
        }

        internal fun safeFileName(id: String): String {
            if (SAFE_SIMPLE_ID.matches(id) && id.lowercase() !in RESERVED_NAMES) {
                return "$id.json"
            }
            val prefix = id.replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').take(24).ifBlank { "id" }
            return "conv_${prefix}_${sha256Hex(id).take(16)}.json"
        }

        internal fun sha256Hex(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            val chars = CharArray(digest.size * 2)
            val hex = "0123456789abcdef"
            for (i in digest.indices) {
                val b = digest[i].toInt() and 0xff
                chars[i * 2] = hex[b ushr 4]
                chars[i * 2 + 1] = hex[b and 0x0f]
            }
            return String(chars)
        }

        /** Writes via sibling `.tmp` + `fd.sync()` + atomic `renameTo` so readers never observe torn files. */
        internal fun atomicWrite(file: File, content: String) {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            val bytes = content.toByteArray(Charsets.UTF_8)
            FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            check(temp.renameTo(file)) { "无法原子写入 ${file.name}" }
        }
    }
}
