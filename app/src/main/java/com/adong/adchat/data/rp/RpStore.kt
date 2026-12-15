package com.adong.adchat.data.rp

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** One row of the session index (listing without decoding every chat). */
data class RpSessionSummary(val id: String, val title: String, val updatedAt: Long, val messageCount: Int)

/**
 * File-per-session persistence: `<root>/sessions/<id>.json` plus `<root>/sessions/index.json`, written
 * atomically (temp + rename) on a single background thread. [save] is debounced per session; [flush]
 * blocks until everything queued is on disk. Streaming generations call [checkpoint] so a killed
 * process keeps the partial reply as an interrupted swipe. The legacy SharedPreferences blob
 * (`aster_rp_sessions`) is migrated once on first [loadAll] and then removed.
 */
class RpStore internal constructor(
    private val root: File,
    private val legacy: android.content.SharedPreferences?,
    private val debounceMs: Long = 400,
    private val checkpointIntervalMs: Long = 1_500
) {
    constructor(context: Context) : this(
        File(context.applicationContext.filesDir, "rp"),
        context.applicationContext.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
    )

    private val dir = File(root, "sessions")
    private val executor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "rp-store").apply { isDaemon = true }
    }
    private val lock = Any()
    private val pending = LinkedHashMap<String, RpSession>()
    private val deleted = LinkedHashSet<String>()
    private val pendingDrafts = linkedMapOf<String, String>()
    private val writeFailed = MutableStateFlow(false)
    val saveFailed = writeFailed.asStateFlow()
    private var indexDirty = false
    private var retryCount = 0
    private val migrationIncomplete = MutableStateFlow(false)
    val legacyRetained = migrationIncomplete.asStateFlow()
    private val index = LinkedHashMap<String, RpSessionSummary>()
    private var scheduled: ScheduledFuture<*>? = null
    private val lastCheckpoint = HashMap<String, Long>()
    @Volatile private var closed = false

    internal val isClosed: Boolean get() = closed && executor.isShutdown

    /** Loads every session (newest first), migrating legacy storage once. Blocking: call off the main thread. */
    fun loadAll(): List<RpSession> {
        migrateLegacy()
        val sessions = dir.listFiles { file -> file.isFile && file.name.endsWith(".json") && file.name != INDEX }
            .orEmpty()
            .mapNotNull { file ->
                runCatching { RpSession.fromJson(JSONObject(file.readText())) }.getOrNull()?.takeIf { it.id.isNotBlank() }
            }
            .sortedByDescending { it.updatedAt }
        synchronized(lock) {
            sessions.forEach { if (it.id !in deleted) index.putIfAbsent(it.id, it.summary()) }
        }
        return sessions
    }

    internal fun readForBackup(): List<RpSession> {
        val data = loadAll()
        val files = dir.listFiles { file -> file.isFile && file.name.endsWith(".json") && file.name != INDEX }
        require(!migrationIncomplete.value && (files != null || !dir.exists()) && data.size == files.orEmpty().size) {
            "部分剧情未能读取，请先检查存档，或只选择其他资料"
        }
        return data
    }

    suspend fun load(): List<RpSession> = withContext(Dispatchers.IO) { loadAll() }

    /** Index rows as last written; cheap listing without decoding chats. */
    fun listIndex(): List<RpSessionSummary> = runCatching {
        val array = JSONArray(File(dir, INDEX).readText())
        (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.let {
                RpSessionSummary(it.optString("id"), it.optString("title"), it.optLong("updated_at"), it.optInt("count"))
            }
        }
    }.getOrDefault(emptyList())

    fun loadSession(id: String): RpSession? = runCatching {
        RpSession.fromJson(JSONObject(sessionFile(id).readText()))
    }.getOrNull()

    /** Drafts are small independent files. Keystrokes must never re-serialize the full chat or
     * overwrite a newer streaming checkpoint. */
    fun saveDraft(id: String, text: String) {
        synchronized(lock) {
            if (closed || id in deleted) return
            pendingDrafts[id] = text
            schedule(debounceMs)
        }
    }

    fun loadDraft(id: String): String = synchronized(lock) { pendingDrafts[id] }
        ?: runCatching { draftFile(id).readText() }.getOrDefault("")

    fun retrySave() {
        synchronized(lock) {
            retryCount = 0
            schedule(0)
        }
    }

    /** Queues a debounced write of [session]. Safe to call on every state change from the main thread. */
    fun save(session: RpSession) {
        synchronized(lock) {
            if (closed) return
            deleted.remove(session.id)
            pending[session.id] = session
            index[session.id] = session.summary()
            schedule(debounceMs)
        }
    }

    /** Legacy bulk API: saves each session and deletes files of sessions no longer present. */
    fun save(sessions: List<RpSession>) {
        synchronized(lock) {
            if (closed) return
            val keep = sessions.map { it.id }.toSet()
            index.keys.filterNot { it in keep }.forEach { delete(it) }
        }
        sessions.forEach(::save)
    }

    fun delete(id: String) {
        synchronized(lock) {
            if (closed) return
            pending.remove(id)
            pendingDrafts[id] = ""
            index.remove(id)
            lastCheckpoint.remove(id)
            deleted += id
            schedule(0)
        }
    }

    /**
     * Persists the in-flight reply on top of [base] as an interrupted swipe, throttled to one write per
     * interval. The in-memory session is not changed; the final [save] overwrites the checkpoint.
     */
    fun checkpoint(base: RpSession, reply: RpPendingReply, force: Boolean = false) {
        if (reply.content.isBlank() || closed) return
        val now = System.currentTimeMillis()
        synchronized(lock) {
            if (closed) return
            val last = lastCheckpoint[base.id] ?: 0L
            if (!force && now - last < checkpointIntervalMs) return
            lastCheckpoint[base.id] = now
        }
        save(RpChatOps.checkpoint(base, reply, now))
    }

    /** Blocks until every queued write and delete has hit the disk. */
    fun flush() {
        val flushTask = synchronized(lock) {
            if (closed) return
            scheduled?.cancel(false)
            scheduled = null
            // close() also takes this lock first. It cannot shut down the worker between
            // checking closed and enqueuing a lifecycle flush.
            executor.submit { drain() }
        }
        flushTask.get()
    }

    /** Flushes pending disk writes and shuts down the background writer thread. Idempotent. */
    fun close() {
        val shouldClose = synchronized(lock) {
            if (closed) false else {
                closed = true
                scheduled?.cancel(false)
                scheduled = null
                true
            }
        }
        if (!shouldClose) return
        try {
            if (!executor.isShutdown) {
                runCatching { executor.submit { drain() }.get() }
            }
        } finally {
            executor.shutdown()
        }
    }

    suspend fun flushAsync() = withContext(Dispatchers.IO) { flush() }

    private fun schedule(delayMs: Long) {
        if (closed || executor.isShutdown) return
        val current = scheduled
        if (current != null && !current.isDone && delayMs > 0) return
        current?.cancel(false)
        scheduled = executor.schedule({ drain() }, delayMs, TimeUnit.MILLISECONDS)
    }

    private fun drain() {
        val writes: List<RpSession>
        val removals: List<String>
        val drafts: Map<String, String>
        val rows: List<RpSessionSummary>?
        synchronized(lock) {
            writes = pending.values.toList()
            removals = deleted.toList()
            drafts = pendingDrafts.toMap()
            pending.clear()
            deleted.clear()
            pendingDrafts.clear()
            rows = if (writes.isNotEmpty() || removals.isNotEmpty() || indexDirty) {
                index.values.sortedByDescending { it.updatedAt }
            } else null
            scheduled = null
        }
        val failed = writes.filter { session ->
            runCatching { atomicWrite(sessionFile(session.id), session.toJson().toString()) }.isFailure
        }
        val failedRemovals = removals.filterNot { removeFile(sessionFile(it)) }
        val failedDrafts = drafts.filter { (id, text) ->
            // Do not lose the user's original draft if the corresponding sent message failed to save.
            if (text.isEmpty()) failed.any { it.id == id } || !removeFile(draftFile(id))
            else runCatching { atomicWrite(draftFile(id), text) }.isFailure
        }
        val indexFailed = rows != null && (failed.isNotEmpty() || failedRemovals.isNotEmpty() || runCatching {
            atomicWrite(File(dir, INDEX), JSONArray(rows.map {
                JSONObject().put("id", it.id).put("title", it.title).put("updated_at", it.updatedAt).put("count", it.messageCount)
            }).toString())
        }.isFailure)
        synchronized(lock) {
            // A user may have saved a newer version or deleted the session during the failed write.
            failed.forEach { if (it.id !in deleted) pending.putIfAbsent(it.id, it) }
            failedRemovals.forEach { if (it !in pending) deleted += it }
            failedDrafts.forEach { (id, text) -> pendingDrafts.putIfAbsent(id, text) }
            indexDirty = indexFailed
            writeFailed.value = indexFailed || failedDrafts.isNotEmpty()
            if (!writeFailed.value) retryCount = 0
            else if (retryCount < 3) schedule(1_000L shl retryCount++)
        }
    }

    private fun removeFile(file: File): Boolean =
        runCatching { !file.exists() || file.delete() }.getOrDefault(false)

    private fun migrateLegacy() {
        val prefs = legacy ?: return
        val raw = prefs.getString(LEGACY_KEY, null) ?: return
        val array = runCatching { JSONArray(raw) }.getOrNull()
        if (array == null) {
            migrationIncomplete.value = true
            return
        }
        var complete = true
        val seen = mutableSetOf<String>()
        for (i in 0 until array.length()) {
            val verified = runCatching {
                val item = array.getJSONObject(i)
                val id = item.getString("id")
                require(id.isNotBlank() && seen.add(id))
                val messages = item.getJSONArray("messages")
                val session = RpSession.fromJson(item)
                require(session.messages.size == messages.length())
                val file = sessionFile(id)
                if (!file.exists()) atomicWrite(file, session.toJson().toString())
                val stored = JSONObject(file.readText())
                require(stored.getString("id") == id)
                require(stored.getJSONArray("messages").length() >= messages.length())
                RpSession.fromJson(stored)
            }.isSuccess
            if (!verified) complete = false
        }
        migrationIncomplete.value = !complete || !prefs.edit().remove(LEGACY_KEY).commit()
    }

    private fun draftFile(id: String) = File(File(root, "drafts"), safeName(id) + ".txt")

    private fun sessionFile(id: String) = File(dir, safeName(id) + ".json")

    private fun RpSession.summary() = RpSessionSummary(id, title, updatedAt, messages.size)

    companion object {
        private const val LEGACY_PREFS = "aster_rp_sessions"
        private const val LEGACY_KEY = "sessions"
        private const val INDEX = "index.json"

        internal fun safeName(id: String): String = id.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "_" }

        /** Writes via a sibling temp file and rename so readers never see a torn file. */
        internal fun atomicWrite(file: File, text: String) {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.outputStream().use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            // Never delete the last known-good file if the filesystem rejects replacement.
            check(temp.renameTo(file)) { "无法写入 ${file.name}" }
        }
    }
}
