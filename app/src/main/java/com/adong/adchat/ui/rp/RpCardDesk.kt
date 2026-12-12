package com.adong.adchat.ui.rp

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import com.adong.adchat.data.DocumentImport
import com.adong.adchat.data.character.CharacterCardFile
import com.adong.adchat.data.rp.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A card is a reusable template. A running story owns a snapshot, never a live reference. */
internal class RpCardDesk(
    application: Application,
    private val scope: CoroutineScope
) {
    private val library by lazy { RpCardLibrary(application) }
    private val resolver = application.contentResolver
    private val lock = Mutex()
    private var pending: Job? = null
    private var editKey = NEW
    private var editingId: String? = null
    private var unreadable by mutableStateOf<String?>(null)
    val hasUnreadableDraft get() = unreadable != null
    val importingFromSavedCard get() = editor != null && editKey.startsWith("card-")
    private var revision = 0L
    private var dirty = false
    private var exportSnapshot: RpConfig? = null

    var visible by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var cards by mutableStateOf(emptyList<RpCardSummary>())
        private set
    var unsaved by mutableStateOf<String?>(null)
        private set
    var editor by mutableStateOf<RpConfig?>(null)
        private set
    var status by mutableStateOf("")
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    fun clearNotice() { notice = null }
    val editingSession get() = editingId != null

    private fun operation(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        notice = null
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = e.message?.take(160)?.takeIf(String::isNotBlank) ?: "操作未完成，请检查文件或可用空间。"
            } finally {
                busy = false
            }
        }
    }

    private suspend fun <T> access(block: RpCardLibrary.() -> T): T =
        lock.withLock { withContext(Dispatchers.IO) { library.block() } }

    private suspend fun refresh() {
        cards = access { list() }
        unsaved = try {
            access { loadDraft(NEW)?.card?.name }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            "草稿无法读取"
        }
    }

    fun openLibrary() = operation {
        visible = true
        editor = null
        editingId = null
        refresh()
    }

    private fun begin(key: String, value: RpConfig, session: String? = null, restored: Boolean = false) {
        editKey = key
        editingId = session
        editor = value
        visible = true
        status = if (restored) "已恢复草稿" else if (session != null) "仅修改当前剧情" else "本地编辑"
        dirty = false
        revision++
    }

    private suspend fun readDraft(key: String) = try {
        access { loadDraft(key) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        unreadable = key
        null
    }

    fun dismissCorrupt() { unreadable = null }
    fun discardCorrupt() = operation {
        val key = unreadable ?: return@operation
        unreadable = null
        access { clearDraft(key) }
        if (visible) refresh()
    }

    fun openSession(session: RpSession) = operation {
        val key = "session-" + session.id
        val draft = readDraft(key)
        if (hasUnreadableDraft) return@operation
        begin(key, draft?.copy(presetId = session.config.presetId, userPersona = session.config.userPersona) ?: session.config, session.id, draft != null)
    }

    fun writeNew() = operation {
        val draft = readDraft(NEW)
        if (hasUnreadableDraft) return@operation
        begin(NEW, draft ?: RpConfig(), restored = draft != null)
    }

    fun edit(id: String) = operation {
        val key = "card-" + id
        val draft = readDraft(key)
        if (hasUnreadableDraft) return@operation
        val saved = access { load(id) }
        begin(key, draft ?: requireNotNull(saved) { "角色卡已不存在" }, restored = draft != null)
    }

    fun change(config: RpConfig) {
        if (busy || editor == null) return
        editor = config
        dirty = true
        revision++
        status = "正在保存草稿"
        schedule(350)
    }

    /** Serialize debounced writes and final clears so an old write can never resurrect a draft. */
    private fun schedule(wait: Long) {
        pending?.cancel()
        val current = revision
        pending = scope.launch {
            delay(wait)
            try {
                persist(current)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (revision == current) status = "草稿未保存，请检查存储空间"
            }
        }
    }

    private suspend fun persist(current: Long) {
        if (!dirty || current != revision) return
        val value = editor ?: return
        val key = editKey
        access { saveDraft(key, value) }
        if (current == revision) {
            dirty = false
            status = "草稿已保存"
        }
    }

    fun flush() {
        if (busy || !dirty) return
        pending?.cancel()
        val current = revision
        // Get in the same queue as Save/Discard now, before the view-model scope can be cancelled.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                try {
                    persist(current)
                } catch (_: Exception) {
                    if (revision == current) status = "草稿未保存，请检查存储空间"
                }
            }
        }
    }

    fun forgetSession(sessionId: String) {
        val key = "session-" + sessionId
        if (editor != null && key == editKey) {
            pending?.cancel()
            dirty = false
            revision++
            visible = false
            editor = null
            editingId = null
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                runCatching { access { clearDraft(key) } }
                    .onFailure { notice = "剧情已删除，但角色草稿未能清理" }
            }
        }
    }

    fun back() = operation {
        if (editor == null) {
            visible = false
            return@operation
        }
        pending?.cancel()
        persist(revision)
        if (editingSession) visible = false else refresh()
        editor = null
        editingId = null
    }

    fun discardNew() = operation {
        access { clearDraft(NEW) }
        refresh()
    }

    fun discardChanges(vm: RpViewModel) = operation {
        pending?.cancel()
        val key = editKey
        val sessionId = editingId
        val base = when {
            sessionId != null -> requireNotNull(vm.activeSession?.takeIf { it.id == sessionId }?.config)
            key == NEW -> RpConfig()
            else -> requireNotNull(access { load(key.removePrefix("card-")) })
        }
        access { clearDraft(key) }
        begin(key, base, sessionId)
        status = "已撤销未应用的修改"
    }

    fun remove(id: String) = operation {
        access {
            check(remove(id)) { "角色卡已不存在" }
            clearDraft("card-" + id)
        }
        refresh()
    }

    fun importCard(vm: RpViewModel, uri: Uri) = operation {
        val previous = editor
        val bytes = withContext(Dispatchers.IO) {
            resolver.openInputStream(uri)?.use {
                DocumentImport.boundedBytes(it, CharacterCardFile.MAX_BYTES, "角色卡不能超过 32 MB")
            } ?: error("无法读取所选文件")
        }
        val imported = vm.parseCardAsync(bytes).copy(
            userPersona = previous?.userPersona.orEmpty(),
            presetId = previous?.presetId,
            // A replacement must not inherit another character's variables, book or consent.
            cardId = if (editingSession) java.util.UUID.randomUUID().toString() else null
        )
        val key = if (editingSession) editKey else NEW
        pending?.cancel()
        if (importingFromSavedCard) persist(revision)
        access { saveDraft(key, imported) }
        begin(key, imported, if (previous == null) null else editingId)
        status = "已导入，草稿已保存"
    }

    fun prepareExport(launch: (String) -> Unit) {
        val value = editor ?: return
        val error = value.cardValidationError()
        if (error != null) { notice = error; return }
        exportSnapshot = value
        launch(value.card.name.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").take(72) + ".json")
    }

    fun export(uri: Uri?) {
        val value = exportSnapshot
        exportSnapshot = null
        if (uri == null) return
        if (value == null) { notice = "请重新选择导出位置"; return }
        operation {
            access {
                val json = exportJson(value)
                val out = resolver.openOutputStream(uri, "wt") ?: error("无法写入所选位置")
                out.bufferedWriter(Charsets.UTF_8).use { it.write(json) }
            }
            notice = "已导出角色卡 JSON"
        }
    }

    fun play(vm: RpViewModel, id: String) = operation {
        val config = requireNotNull(access { load(id) }) { "读不到这张角色卡" }
        check(!vm.generating) { "请先等待当前回复完成" }
        vm.startNewSession(config)
        visible = false
        if (!vm.flushCardSession()) notice = "剧情暂未写入，请重试保存"
    }

    fun save(vm: RpViewModel, play: Boolean = false, copy: Boolean = false) = operation {
        val draft = editor ?: return@operation
        val value = draft.normalizedGreetings()
        value.cardValidationError()?.let { error(it) }
        check(!vm.generating) { "请先等待当前回复完成" }
        val sessionId = editingId
        if (sessionId != null) check(vm.activeSessionId == sessionId) { "当前剧情已变化，请重新打开角色与设定" }
        val key = editKey
        pending?.cancel()
        persist(revision)
        if (copy) {
            access { save(value, asCopy = true) }
            notice = "已另存到角色库，原剧情未变"
            return@operation
        }
        val saved = if (sessionId == null) access { save(value) } else value
        if (play || sessionId != null) {
            // Check again after suspension. Never apply this snapshot to a newly selected story.
            check(!vm.generating) { "请先等待当前回复完成" }
            if (sessionId != null) check(vm.activeSessionId == sessionId) { "原剧情已变化，草稿已保留" }
            if (play) vm.startNewSession(saved) else vm.updateActiveConfig(saved)
            val written = vm.flushCardSession()
            // Close even on failure so retrying won't create duplicate sessions.
            visible = false
            if (!written) {
                notice = "剧情暂未写入，已保留草稿。请重试保存。"
                editor = null
                editingId = null
                return@operation
            }
        }
        access { clearDraft(key) }
        dirty = false
        revision++
        if (visible) refresh()
        editor = null
        editingId = null
        if (visible) notice = "已保存到角色库"
    }

    companion object { private const val NEW = "new" }
}
