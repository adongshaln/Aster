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

    internal fun ensureLoaded() {
        if (!loaded && !busy) runTask {
            saved = withContext(Dispatchers.IO) { archive.index() }
            loaded = true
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
            loaded = true
            saved = index
            if (request == navigation) {
                detail = WorkDetail(WorkEntry(index.first { it.id == header.id }), result)
                notice = "已收录到作品库"
            }
        }
    }

    internal fun createNote() {
        val item = WorkEntry(WorkHeader("note:${UUID.randomUUID()}", "", projectId = projectId ?: libraryProjectId.takeIf { onlyProject }))
        val version = WorkVersion(0, "", "", System.currentTimeMillis())
        detail = WorkDetail(item, version)
        draft = version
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
        val request = navigation
        runTask {
            val header = current.entry.header.copy(mime = current.entry.editableMime)
            val (version, index) = withContext(Dispatchers.IO) {
                val version = archive.save(header, target.title, target.text, current.version.takeIf { it.number == 0 })
                version to archive.index()
            }
            saved = index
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
        archive.close()
        super.onCleared()
    }
}
