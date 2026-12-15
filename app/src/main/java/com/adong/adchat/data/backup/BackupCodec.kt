package com.adong.adchat.data.backup

import com.adong.adchat.data.*
import com.adong.adchat.data.rp.*
import org.json.JSONObject
import java.io.InputStream

/** One length-delimited record per object or revision keeps a long version history off the JSON heap. */
internal class BackupCodec(private val conversations: ConversationStore) {
    fun write(snapshot: BackupContent, password: CharArray): ByteArray {
        snapshot.validate()
        return BackupFile.seal(password) {
            add("info", JSONObject().put("created", snapshot.createdAt))
            snapshot.chats.forEach { chat ->
                val record = conversations.encodeConversation(chat.portable(), includeStreaming = false)
                add("chat", record.putOpt("project", snapshot.links[chat.id]))
            }
            snapshot.projects.forEach {
                add("project", JSONObject(it.copy(profileId = "", model = "", skillSources = emptyList()).encode()))
            }
            snapshot.works.forEach { work ->
                val h = work.header
                add("work", JSONObject().put("id", h.id).put("mime", h.mime).putOpt("chat", h.chatId)
                    .putOpt("message", h.messageId).putOpt("project", h.projectId).put("revisions", h.version))
                work.versions.forEach { v ->
                    add("revision", JSONObject().put("number", v.number).put("created", v.createdAt)
                        .put("title", v.title).put("body", v.text))
                }
            }
            snapshot.drafts.forEach { draft ->
                val h = draft.header
                add("draft", JSONObject().put("id", h.id).put("work", h.workId)
                    .putOpt("project", h.projectId).put("base", h.baseRevision).put("title", h.title)
                    .put("text", draft.text).put("changed", h.changedAt))
            }
            snapshot.recipes.forEach { add("recipe", it.encode()) }
            snapshot.cards.forEach { add("card", it.copy(userPersona = "", presetId = null).toJson()) }
            snapshot.books.forEach { add("book", it.toJson()) }
            snapshot.sessions.forEach { add("session", it.portable().toJson()) }
            add("templates", PromptLibrary.encode(snapshot.prompts))
        }
    }

    fun read(stream: InputStream, password: CharArray): BackupContent {
        val chats = mutableListOf<Conversation>()
        val links = mutableMapOf<String, String>()
        val projects = mutableListOf<WorkspaceProject>()
        val works = mutableListOf<BackedUpWork>()
        val drafts = mutableListOf<WritingDraft>()
        val cards = mutableListOf<RpConfig>()
        val recipes = mutableListOf<StudioDraft>()
        val books = mutableListOf<RpLorebook>()
        val sessions = mutableListOf<RpSession>()
        var prompts: PromptCollection? = null
        var created: Long? = null
        var current: WorkHeader? = null
        val versions = mutableListOf<WorkVersion>()
        BackupFile.open(stream, password) { kind, value ->
            require(created != null || kind == "info")
            require(current == null || kind == "revision")
            require(prompts == null)
            when (kind) {
                "info" -> {
                    require(created == null)
                    created = value.getLong("created")
                }
                "chat" -> {
                    val chat = conversations.decodeConversation(value).portable()
                    chats.add(chat)
                    (value.opt("project") as? String)?.let { links[chat.id] = it }
                }
                "project" -> projects.add(WorkspaceProject.decode(value.toString()))
                "work" -> {
                    val count = value.getInt("revisions")
                    require(count in 1..30_000)
                    current = WorkHeader(value.getString("id"), "", value.getString("mime"),
                        value.opt("chat") as? String, (value.opt("message") as? Number)?.toLong(),
                        value.opt("project") as? String, count)
                }
                "revision" -> {
                    val h = requireNotNull(current)
                    val version = WorkVersion(value.getInt("number"), value.getString("title"),
                        value.getString("body"), value.getLong("created"))
                    versions.add(version)
                    if (versions.size == h.version) {
                        works.add(BackedUpWork(h.copy(title = version.title, updatedAt = version.createdAt), versions.toList()))
                        versions.clear()
                        current = null
                    }
                }
                "draft" -> {
                    val text = value.getString("text")
                    val header = WritingDraftHeader(value.getString("id"), value.getString("work"), value.getInt("base"),
                        value.opt("project") as? String, value.getString("title"), text.length, value.getLong("changed"))
                    drafts.add(WritingDraft(header, text))
                }
                "recipe" -> recipes.add(StudioDraft.read(value))
                "card" -> cards.add(RpConfig.fromJson(value))
                "book" -> {
                    value.getString("id")
                    books.add(RpLorebook.fromJson(value))
                }
                "session" -> {
                    value.getString("id")
                    // Do not advance the process-wide id generator with an id supplied by a file.
                    val messages = value.getJSONArray("messages")
                    for (i in 0 until messages.length()) messages.getJSONObject(i).put("id", i + 1L)
                    sessions.add(RpSession.fromJson(value).portable())
                }
                "templates" -> prompts = PromptLibrary.decode(value)
                else -> throw IllegalArgumentException("备份包含未知类型，请更新 Aster 后再试")
            }
        }
        require(current == null && created != null && prompts != null) { "备份缺少必要内容" }
        return BackupContent(chats, links, projects, works, drafts, sessions, cards, books,
            checkNotNull(prompts), checkNotNull(created), recipes).also { it.validate() }
    }
}
