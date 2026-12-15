package com.adong.adchat.data.backup

import com.adong.adchat.data.*
import com.adong.adchat.data.rp.*
import org.json.JSONObject
import java.util.UUID

internal enum class BackupSection(val title: String, val detail: String) {
    Chats("对话记录", "问答、思考、标签、引用与生成的文本文件"),
    Writing("项目和文稿", "项目、文稿版本、写作草稿与创作配方"),
    Roleplay("剧情与角色", "剧情消息、候选回复、已保存的角色卡和世界书"),
    Prompts("提示词", "个人模板和收藏标记")
}

internal data class BackedUpWork(val header: WorkHeader, val versions: List<WorkVersion>)

internal data class BackupContent(
    val chats: List<Conversation> = emptyList(),
    val links: Map<String, String> = emptyMap(),
    val projects: List<WorkspaceProject> = emptyList(),
    val works: List<BackedUpWork> = emptyList(),
    val drafts: List<WritingDraft> = emptyList(),
    val sessions: List<RpSession> = emptyList(),
    val cards: List<RpConfig> = emptyList(),
    val books: List<RpLorebook> = emptyList(),
    val prompts: PromptCollection = PromptCollection(),
    val createdAt: Long = System.currentTimeMillis(),
    val recipes: List<StudioDraft> = emptyList()
) {
    val counts get() = listOf(
        "对话" to chats.size, "项目" to projects.size, "文稿" to works.size,
        "写作草稿" to drafts.size, "创作配方" to recipes.size, "剧情" to sessions.size, "角色卡" to cards.size,
        "世界书" to books.size, "个人提示词" to prompts.mine.size, "提示词收藏" to prompts.pinned.size
    ).filter { it.second > 0 }

    fun validate() {
        require(counts.isNotEmpty()) { "所选范围暂无可备份的内容" }
        fun ids(values: List<String>) = require(values.distinct().size == values.size && values.all {
            it.isNotBlank() && it.length <= 256
        }) { "备份中有重复或无效的记录编号" }
        require(recipes.size <= 24 && recipes.all { it.prompt.isNotBlank() && it.prompt.length <= 16_000 &&
            it.style.length <= 64 && it.size.length <= 32 })
        ids(chats.map { it.id })
        ids(projects.map { it.id })
        ids(works.map { it.header.id })
        ids(drafts.map { it.header.id })
        ids(sessions.map { it.id })
        ids(cards.map { it.cardId.orEmpty() })
        ids(books.map { it.id })
        cards.forEach { card -> require(card.cardValidationError() == null) { "备份包含不完整的角色卡" } }
        projects.forEach { p ->
            require(p.name.isNotBlank() && p.materials.all { it.name.isNotBlank() && it.text.isNotBlank() })
            ids(p.materials.map { it.id })
        }
        works.forEach { work ->
            require(work.versions.isNotEmpty() && work.versions.size == work.header.version)
            work.versions.forEachIndexed { i, v ->
                require(v.number == i + 1 && v.text.isNotBlank() && v.text.length <= 400_000 && v.title.isNotBlank())
            }
        }
        drafts.forEach { require(it.text.length <= 400_000 && it.header.title.length <= 512 && it.header.baseRevision >= 0) }
        chats.forEach { chat ->
            require(chat.messages.none { it.isStreaming }) { "请等当前回复结束再备份" }
            require(chat.messages.all { it.role == "user" || it.role == "assistant" || it.role == "system" })
            require(chat.messages.distinctBy { it.id }.size == chat.messages.size)
        }
    }

    /**
     * Resolve every imported reference against records from this file only. Nothing can bind to
     * an existing project, credential, tool, card permission, local file or document-provider URI.
     */
    fun independentCopies(): BackupContent {
        validate()
        fun uuid() = UUID.randomUUID().toString()
        val projectIds = projects.associate { it.id to uuid() }
        val chatIds = chats.associate { it.id to uuid() }
        val messageIds = mutableMapOf<Pair<String, Long>, Long>()
        val cardIds = cards.associate { it.cardId!! to uuid() }
        val cardKeys = sessions.map { it.cardKey }.filter { it.isNotBlank() }.distinct()
            .associateWith { old -> cardIds[old.removePrefix("card:")] ?: uuid() }
        val bookIds = books.associate { it.id to uuid() }
        val workIds = works.associate { it.header.id to "note:${uuid()}" }
        val promptIds = prompts.mine.associate { it.id to uuid() }
        val fileIds = mutableMapOf<String, String>()
        val copies = chats.map { chat ->
            chat.portable().let { item ->
                item.copy(id = chatIds.getValue(item.id), lorebookIds = item.lorebookIds.mapNotNull(bookIds::get),
                    messages = item.messages.map { m ->
                        val id = ChatMessageIds.next()
                        messageIds[item.id to m.id] = id
                        m.copy(id = id, generatedFiles = m.generatedFiles.map { file ->
                            file.copy(id = fileIds.getOrPut(file.id, ::uuid))
                        }, references = m.references.map { it.copy(id = uuid()) })
                    })
            }
        }
        return copy(
            chats = copies,
            projects = projects.map { project ->
                project.copy(id = projectIds.getValue(project.id), profileId = "", model = "", skillSources = emptyList(),
                    lorebookIds = project.lorebookIds.mapNotNull(bookIds::get),
                    materials = project.materials.map { it.copy(id = uuid(), enabled = false) })
            },
            links = links.mapNotNull { (chat, project) ->
                val c = chatIds[chat] ?: return@mapNotNull null
                val p = projectIds[project] ?: return@mapNotNull null
                c to p
            }.toMap(),
            works = works.map { work ->
                val h = work.header
                val sourceId = h.chatId?.let { c -> h.messageId?.let { messageIds[c to it] } }
                work.copy(header = h.copy(id = workIds.getValue(h.id), projectId = projectIds[h.projectId],
                    chatId = chatIds[h.chatId], messageId = sourceId))
            },
            drafts = drafts.map { draft ->
                val h = draft.header
                draft.copy(header = h.copy(id = uuid(), projectId = projectIds[h.projectId],
                    workId = workIds[h.workId] ?: "note:${uuid()}", baseRevision = if (h.workId in workIds) h.baseRevision else 0))
            },
            cards = cards.map { it.copy(cardId = cardIds.getValue(it.cardId!!), presetId = null, userPersona = "") },
            books = books.map { book ->
                val key = (cardIds[book.cardKey.removePrefix("card:")] ?: cardKeys[book.cardKey])?.let { "card:$it" }
                book.copy(id = bookIds.getValue(book.id), cardKey = key.orEmpty(),
                    source = if (key == null) RpLorebookSource.Imported else book.source)
            },
            sessions = sessions.map { session ->
                val portable = session.portable()
                portable.copy(id = uuid(),
                    config = portable.config.copy(cardId = cardKeys[session.cardKey], presetId = null),
                    chatLorebookIds = session.chatLorebookIds.mapNotNull(bookIds::get),
                    messages = portable.messages.map { it.copy(id = RpIds.next()) })
            },
            prompts = PromptCollection(
                prompts.mine.map { it.copy(id = promptIds.getValue(it.id)) },
                prompts.pinned.mapNotNullTo(linkedSetOf()) { id ->
                    promptIds[id] ?: id.takeIf { starterPrompts.any { prompt -> prompt.id == id } }
                }
            )
        )
    }
}

internal fun Conversation.portable(): Conversation = copy(
    profileId = "", model = "", illustrationsEnabled = false,
    messages = messages.map { message ->
        // Rebuilding the usage ledger from the restored messages would count old requests twice.
        message.copy(attachments = emptyList(), illustration = null, requestSelection = null, usage = null,
            references = message.references.filter { it.encoding == "utf-8" },
            generatedFiles = message.generatedFiles.filter { it.encoding == "utf-8" },
            toolActivities = emptyList())
    }
)

internal fun RpSession.portable(): RpSession = copy(
    profileId = "", model = "", cardRegexAllowed = null, cardScriptsAllowed = null,
    injectionEnabled = false, memoryEnabled = false, personaId = null, config = config.copy(presetId = null),
    metadata = JSONObject(), timedWorldInfo = JSONObject(), messages = messages.map { message ->
        val notes = JSONObject().apply { if (message.bookmarked) put("aster_bookmark", true) }
        message.copy(extra = notes, swipes = message.swipes.map { it.copy(usage = null) })
    }
)
