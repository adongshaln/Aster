package com.adong.adchat.ui.workspace

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.adong.adchat.data.*
import com.adong.adchat.ui.markdown.stripNameMarks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

internal data class WorkEntry(
    val header: WorkHeader,
    val file: ChatFileAttachment? = null,
    val image: GeneratedImage? = null
) {
    val id get() = header.id
    val kind get() = when {
        image != null -> "图片"
        file != null -> "文件"
        else -> "文稿"
    }
    val binary get() = file != null && file.encoding != "utf-8"
    val editableMime get() = if (binary || image != null) "text/plain" else header.mime
    fun attachment(version: WorkVersion): ChatFileAttachment {
        val name = if (file != null && !binary && file.name == version.title) file.name else workFileName(version.title, editableMime)
        return ChatFileAttachment(id = "work:$id:${version.number}", name = name, mimeType = editableMime,
            content = version.text)
    }
}

internal fun workFileName(title: String, mime: String): String {
    val stem = title.filter { it >= ' ' && it !in "/\\:*?\"<>|" }.trim('.',' ').take(60).ifBlank { "Aster" }
    val ext = when (mime.substringBefore(';')) {
        "text/markdown" -> "md"
        "text/html" -> "html"
        "application/json" -> "json"
        "image/svg+xml" -> "svg"
        "text/csv" -> "csv"
        "text/css" -> "css"
        "text/javascript", "application/javascript" -> "js"
        else -> "txt"
    }
    return if (stem.endsWith(".$ext", true)) stem else "$stem.$ext"
}

/** Keep generated files in their original store. Only deliberate edits create local copies. */
internal fun workCatalog(
    conversations: List<Conversation>,
    images: List<GeneratedImage>,
    saved: List<WorkHeader>
): List<WorkEntry> {
    val works = linkedMapOf<String, WorkEntry>()
    for (chat in conversations.sortedBy { it.createdAt }) {
        for (message in chat.messages) {
            if (message.isStreaming) continue
            for (file in message.generatedFiles) {
                val id = "file:${file.id}"
                works.putIfAbsent(id, WorkEntry(
                    WorkHeader(id, file.name, file.mimeType.substringBefore(';'), chat.id, message.id,
                        updatedAt = chat.updatedAt),
                    file = file
                ))
            }
            val art = message.illustration?.takeIf { it.status == IllustrationStatus.Complete && it.source.isNotBlank() }
                ?: continue
            val id = "illustration:${art.id}"
            works.putIfAbsent(id, WorkEntry(
                WorkHeader(id, art.title.ifBlank { "剧情插图" }, "text/plain", chat.id, message.id,
                    updatedAt = chat.updatedAt),
                image = GeneratedImage(id = message.id, prompt = art.prompt, source = art.source)
            ))
        }
    }
    for ((position, image) in images.withIndex()) {
        val title = image.seriesTitle.ifBlank { image.prompt.lineSequence().firstOrNull().orEmpty().take(60) }
        // Legacy IDs are based on the monotonic clock and must not be shown as calendar dates.
        val header = WorkHeader("image:${image.id}", title.ifBlank { "绘图作品" }, "text/plain",
            updatedAt = -position.toLong())
        works[header.id] = WorkEntry(header, image = image)
    }
    for (header in saved) {
        val generated = works[header.id]
        works[header.id] = generated?.copy(header = header) ?: WorkEntry(header)
    }
    return works.values.sortedByDescending { it.header.updatedAt }
}

internal enum class DraftState(val label: String) {
    Local("仅保存在本机"), Pending("正在保存草稿"), Stored("草稿已保存"), Error("草稿未保存，点按重试")
}

internal data class WorkDetail(val entry: WorkEntry, val version: WorkVersion, val unavailable: Boolean = false)

class WorkspaceViewModel(application: Application) : AndroidViewModel(application) {
    val store by lazy { WorkspaceStore.get(getApplication<Application>()) }
    private val archive = WorkArchive(application)
    internal var saved by mutableStateOf<List<WorkHeader>>(emptyList())
        private set
    internal var library by mutableStateOf(false)
        private set
    internal var query by mutableStateOf("")
    internal var libraryProjectId by mutableStateOf<String?>(null)
        private set
    internal var onlyProject by mutableStateOf(false)
    internal var projectQuery by mutableStateOf("")
    internal var projectId by mutableStateOf<String?>(null)
        private set
    internal var editingProject by mutableStateOf<WorkspaceProject?>(null)
    internal var detail by mutableStateOf<WorkDetail?>(null)
        private set
    internal var draft by mutableStateOf<WorkVersion?>(null)
        private set
    internal var draftIndex by mutableStateOf<List<WritingDraftHeader>>(emptyList())
        private set
    internal var draftStatus by mutableStateOf(DraftState.Local)
        private set
    private val drafts = WritingDrafts(application)
    private val draftLock = Mutex()
    private var draftJob: Job? = null
    private var draftId = ""
    internal var notice by mutableStateOf<String?>(null)
    internal var busy by mutableStateOf(false)
        private set
    private var loaded = false
    private var pendingExport: WorkExport? = null

    /** Prevent late IO completions from undoing the user's navigation. */
    private var navigation = 0L

    fun showProjects(query: String = "", focusProjectId: String? = null) {
        if (editingProject != null || draft != null) return
        reset()
        projectId = store.project(focusProjectId)?.id
        if (projectId != null) projectQuery = query else this.query = query
        library = false
    }

    fun showLibrary(query: String = "", focusProjectId: String? = null) {
        if (editingProject != null || draft != null) return
        reset()
        libraryProjectId = store.project(focusProjectId)?.id
        onlyProject = libraryProjectId != null
        this.query = query
        library = true
    }

    private fun reset() {
        navigation++
        projectId = null
        query = ""
        libraryProjectId = null
        onlyProject = false
        projectQuery = ""
        detail = null
    }

    internal fun openProject(id: String?) {
        if (draft != null) return
        navigation++
        detail = null
        projectId = id
        projectQuery = ""
    }

    internal fun closeWork() {
        navigation++
        detail = null
        draft = null
    }

    internal fun reloadAfterImport() {
        loaded = false
        ensureLoaded()
    }

    internal fun ensureLoaded() {
        if (!loaded && !busy) runTask {
            saved = withContext(Dispatchers.IO) { archive.index() }
            loaded = true
            draftIndex = withContext(Dispatchers.IO) { drafts.index() }
        }
    }

    internal suspend fun searchDrafts(
        index: List<WritingDraftHeader>, query: String
    ): List<WritingDraftHeader> {
        if (query.isBlank() || index.isEmpty()) return index
        return withContext(Dispatchers.IO) {
            val matches = try {
                drafts.bodyMatches(query)
            } catch (_: android.database.sqlite.SQLiteException) {
                emptySet()
            }
            index.filter { it.title.contains(query, true) || it.id in matches }
        }
    }

    internal suspend fun searchWorks(items: List<WorkEntry>, query: String): List<WorkEntry> {
        if (query.isBlank() || items.isEmpty()) return items
        return withContext(Dispatchers.IO) {
            val matches = runCatching { archive.search(query) }.getOrDefault(emptySet())
            items.filter { entry ->
                entry.header.title.contains(query, true) || entry.id in matches ||
                    entry.header.version == 0 && (
                        entry.image?.prompt?.contains(query, true) == true ||
                            entry.file?.takeIf { it.encoding == "utf-8" }?.content?.contains(query, true) == true
                    )
            }
        }
    }

    private fun runTask(block: suspend () -> Unit) {
        if (busy) {
            notice = "正在处理，请稍后再试"
            return
        }
        busy = true
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                notice = (failure as? IllegalArgumentException)?.message ?: "无法完成操作，请检查文件或设备可用空间"
            } finally {
                busy = false
            }
        }
    }

    internal fun importMaterial(uri: Uri) {
        val id = editingProject?.id ?: return
        runTask {
            val (name, text) = withContext(Dispatchers.IO) {
                DocumentImport.readContent(getApplication(), uri)
            }
            val active = editingProject?.takeIf { it.id == id } ?: return@runTask
            val material = WorkspaceMaterial(name = name, text = text, enabled = false)
            editingProject = active.copy(materials = active.materials + material)
        }
    }

    internal fun saveProject() {
        val project = editingProject ?: return
        runTask {
            withContext(Dispatchers.IO) { store.save(project) }
            editingProject = null
            query = ""
            openProject(project.id)
        }
    }

    internal fun addToProject(projectId: String, version: WorkVersion) {
        val project = store.project(projectId) ?: return
        if (project.materials.any { it.name == version.title && it.text == version.text }) {
            notice = "项目中已有这份资料"
            return
        }
        val material = WorkspaceMaterial(name = version.title, text = version.text, enabled = false)
        runTask {
            withContext(Dispatchers.IO) { store.save(project.copy(materials = project.materials + material)) }
            notice = "已添加到“${project.name}”，按需引用"
        }
    }

    fun saveMessage(conversationId: String, message: ChatMessage) {
        if (draft != null || editingProject != null) {
            notice = "请先保存或关闭正在编辑的内容"
            return
        }
        if (message.content.isBlank() || message.isStreaming) return
        showLibrary()
        val header = WorkHeader("message:$conversationId:${message.id}", "对话摘录",
            chatId = conversationId, messageId = message.id)
        val request = navigation
        runTask {
            val (result, index) = withContext(Dispatchers.IO) {
                val version = archive.read(header.id) ?: run {
                    val content = stripNameMarks(message.content).ifBlank { message.content }
                    val title = content.trimStart().lineSequence().first().trimStart('#', ' ', '*').take(40)
                    archive.save(header, title.ifBlank { header.title }, content)
                }
                version to archive.index()
            }
            if (!loaded) draftIndex = withContext(Dispatchers.IO) { drafts.index() }
            loaded = true
            saved = index
            if (request == navigation) {
                detail = WorkDetail(WorkEntry(index.first { it.id == header.id }), result)
                notice = "已收录到作品库"
            }
        }
    }

    internal fun createNote() {
        if (draft != null || editingProject != null || busy) return
        navigation++
        val item = WorkEntry(WorkHeader("note:${UUID.randomUUID()}", "", projectId = projectId ?: libraryProjectId.takeIf { onlyProject }))
        val version = WorkVersion(0, "", "", System.currentTimeMillis())
        detail = WorkDetail(item, version)
        beginWriting()
    }

    internal fun beginWriting() {
        val current = detail ?: return
        if (draft != null || busy) return
        draftId = UUID.randomUUID().toString()
        draftStatus = DraftState.Local
        draft = current.version
    }

    internal fun editWriting(value: WorkVersion) {
        if (busy || draft == null) return
        draft = value
        draftStatus = DraftState.Pending
        scheduleDraft(500)
    }

    private fun writingSnapshot(): WritingDraft? {
        val current = detail ?: return null
        val value = draft?.takeUnless { it == current.version } ?: return null
        val header = current.entry.header
        return WritingDraft(WritingDraftHeader(draftId, header.id, current.version.number,
            header.projectId, value.title, value.text.length, System.currentTimeMillis()), value.text)
    }

    /** Serialise autosave and explicit save/discard so an older write cannot resurrect a draft. */
    private suspend fun writeDraft(id: String, value: WritingDraft?): List<WritingDraftHeader> =
        withContext(Dispatchers.IO) {
            draftLock.withLock {
                if (value != null) drafts.save(value) else drafts.remove(id)
                drafts.index()
            }
        }

    internal fun flushWriting() {
        if (!busy && draft != null && draftStatus == DraftState.Pending) scheduleDraft(0)
    }

    private fun scheduleDraft(wait: Long) {
        val id = draftId
        draftJob?.cancel()
        draftJob = viewModelScope.launch {
            if (wait > 0) delay(wait)
            val snapshot = writingSnapshot()
            try {
                draftIndex = writeDraft(id, snapshot)
                draftStatus = if (snapshot == null) DraftState.Local else DraftState.Stored
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                draftStatus = DraftState.Error
            }
        }
    }

    internal fun retryWriting() {
        if (!busy && draft != null) scheduleDraft(0)
    }

    internal fun stopWriting(keep: Boolean) {
        val current = detail ?: return
        if (draft == null || busy) return
        draftJob?.cancel()
        val pending = if (keep) writingSnapshot() else null
        runTask {
            try {
                draftIndex = writeDraft(draftId, pending)
            } catch (error: Exception) {
                draftStatus = DraftState.Error
                throw error
            }
            draft = null
            if (current.entry.id.startsWith("note:") && current.version.number == 0) closeWork()
            if (pending != null) notice = "已保留在作品库的草稿中"
        }
    }

    internal fun deleteDraft(id: String) {
        if (draft != null) return
        runTask { draftIndex = writeDraft(id, null) }
    }

    internal fun resumeWriting(id: String, catalog: List<WorkEntry>) {
        if (draft != null || editingProject != null || busy) return
        val request = ++navigation
        runTask {
            val item = withContext(Dispatchers.IO) { drafts.read(id) }
            if (item == null) {
                draftIndex = withContext(Dispatchers.IO) { drafts.index() }
                notice = "草稿已移除"
                return@runTask
            }
            val h = item.header
            val entry = catalog.firstOrNull { it.id == h.workId && it.header.version == h.baseRevision }
            val base = if (entry != null && h.baseRevision > 0) {
                withContext(Dispatchers.IO) { archive.read(h.workId) }?.takeIf { it.number == h.baseRevision }
            } else null
            if (navigation != request) return@runTask
            // A newer or deleted work (or an unversioned source) must never be overwritten.
            val restore = if (base != null && entry != null) WorkDetail(entry, base) else {
                if (h.baseRevision > 0 || !h.workId.startsWith("note:")) notice = "已将草稿作为独立文稿打开，保留原作品"
                WorkDetail(WorkEntry(WorkHeader("note:${UUID.randomUUID()}", "",
                    projectId = store.project(h.projectId)?.id)), WorkVersion(0, "", "", h.changedAt))
            }
            detail = restore
            draftId = h.id
            draft = restore.version.copy(title = h.title, text = item.text)
            draftStatus = DraftState.Stored
        }
    }

    internal fun openWork(entry: WorkEntry, number: Int? = null) {
        if (draft != null || busy) return
        val request = ++navigation
        runTask {
            val next = withContext(Dispatchers.IO) {
                val stored = archive.read(entry.id, number)
                if (stored != null) return@withContext WorkDetail(entry, stored)
                val text = when {
                    entry.image != null -> entry.image.prompt
                    entry.file != null -> runCatching { workspacePreview(getApplication(), entry.file) }.getOrNull()
                    else -> null
                }
                WorkDetail(entry, WorkVersion(0, entry.header.title, text.orEmpty(), entry.header.updatedAt),
                    unavailable = text.isNullOrBlank() && entry.image == null)
            }
            if (request == navigation) detail = next
        }
    }

    internal fun saveRevision(target: WorkVersion) {
        val current = detail ?: return
        if (busy) return
        val request = navigation
        val editing = draft != null
        runTask {
            val header = current.entry.header.copy(mime = current.entry.editableMime)
            val (version, index) = withContext(Dispatchers.IO) {
                val version = archive.save(header, target.title, target.text, current.version.takeIf { it.number == 0 })
                version to archive.index()
            }
            saved = index
            loaded = true
            if (editing) {
                draftJob?.cancel()
                try {
                    draftIndex = writeDraft(draftId, null)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    draftStatus = DraftState.Error
                    notice = "版本已保存，旧草稿暂时无法移除"
                    return@runTask
                }
            }
            if (request == navigation) {
                draft = null
                detail = WorkDetail(current.entry.copy(header = index.first { it.id == header.id }), version)
                notice = "已保存版本 ${version.number}"
            }
        }
    }

    internal fun deleteWork() {
        val current = detail ?: return
        runTask {
            saved = withContext(Dispatchers.IO) {
                archive.delete(current.entry.id)
                archive.index()
            }
            if (detail == current) closeWork()
            notice = "已移除本地版本"
        }
    }

    internal fun startExport(item: WorkExport) {
        pendingExport = item
    }

    internal fun finishExport(uri: Uri?) {
        val item = pendingExport ?: return
        pendingExport = null
        if (uri == null) return
        runTask {
            withContext(Dispatchers.IO) { item.write(getApplication(), uri) }
            notice = "已导出 ${item.name}"
        }
    }

    override fun onCleared() {
        drafts.close()
        archive.close()
        super.onCleared()
    }
}
