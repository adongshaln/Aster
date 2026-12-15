package com.adong.adchat.data.backup

import android.content.Context
import com.adong.adchat.data.*
import com.adong.adchat.data.rp.*
import java.io.InputStream

/** Blocking operations for the transfer screen. Read the chat snapshot on Main before entering IO. */
internal class BackupRepository(context: Context, private val roleplay: RpStore) {
    private val app = context.applicationContext
    private val conversations = ConversationStore(app)
    private val codec = BackupCodec(conversations)
    private val projects get() = WorkspaceStore.get(app)
    private val books get() = RpLorebookStore.shared(app)
    private val cards = RpCardLibrary(app)
    private val prompts = PromptLibrary(app)

    fun collect(sections: Set<BackupSection>, chats: List<Conversation>): BackupContent {
        val writing = BackupSection.Writing in sections
        val rp = BackupSection.Roleplay in sections
        val selectedChats = if (BackupSection.Chats in sections) chats else emptyList()
        val links = if (writing) selectedChats.mapNotNull { chat ->
            projects.projectFor(chat.id)?.let { chat.id to it.id }
        }.toMap() else emptyMap()
        val works = if (writing) WorkArchive(app).use { archive ->
            archive.index().map { header ->
                val versions = (1..header.version).map { revision ->
                    checkNotNull(archive.read(header.id, revision)) { "有文稿版本未能读取" }
                }
                BackedUpWork(header, versions)
            }
        } else emptyList()
        val drafts = if (writing) WritingDrafts(app).use { archive ->
            archive.index().map { checkNotNull(archive.read(it.id)) }
        } else emptyList()
        val sessions = if (rp) {
            roleplay.flush()
            check(!roleplay.saveFailed.value)
            roleplay.readForBackup()
        } else emptyList()
        return BackupContent(
            chats = selectedChats, links = links, works = works, drafts = drafts,
            projects = if (writing) projects.projects.toList() else emptyList(),
            sessions = sessions,
            recipes = if (writing) StudioShelf.readSaved(app) else emptyList(),
            cards = if (rp) cards.list().map { checkNotNull(cards.load(it.id)) } else emptyList(),
            books = if (rp) books.list() else emptyList(),
            prompts = if (BackupSection.Prompts in sections) prompts.load() else PromptCollection()
        ).also { it.validate() }
    }

    fun export(snapshot: BackupContent, password: CharArray) = codec.write(snapshot, password)
    fun preview(input: InputStream, password: CharArray) = codec.read(input, password)

    /**
     * Only generated ids reach a store. On failure undo those additions in reverse order.
     * Do not apply an older snapshot over existing files, including unreadable conversations.
     */
    fun restore(snapshot: BackupContent): BackupContent = synchronized(importLock) {
        val items = snapshot.independentCopies()
        val merged = if (items.prompts == PromptCollection()) null else mergePrompts(prompts.load(), items.prompts)
        val previousRecipes = if (items.recipes.isNotEmpty()) StudioShelf.readSaved(app) else emptyList()
        val nextRecipes = (items.recipes + previousRecipes).distinct()
        require(nextRecipes.size <= 24) { "合并后创作配方超过 24 份，请先整理本机配方" }
        if (items.sessions.isNotEmpty()) {
            roleplay.flush()
            check(!roleplay.isClosed && !roleplay.saveFailed.value)
            val existing = roleplay.readForBackup().mapTo(hashSetOf()) { it.id }
            require(items.sessions.none { it.id in existing })
        }
        val undo = mutableListOf<() -> Unit>()
        WorkArchive(app).use { archive ->
            WritingDrafts(app).use { writing ->
                try {
                    for (item in items.works) {
                        archive.insertCopy(item.header, item.versions)
                        undo += { archive.delete(item.header.id) }
                    }
                    for (item in items.drafts) {
                        check(writing.read(item.header.id) == null)
                        writing.save(item)
                        undo += { writing.remove(item.header.id) }
                    }
                    for (project in items.projects) {
                        check(projects.project(project.id) == null)
                        projects.save(project)
                        undo += { projects.delete(project.id) }
                    }
                    items.links.forEach { (chat, project) -> projects.bind(chat, project) }
                    for (item in items.books) {
                        check(books.get(item.id) == null)
                        books.save(item)
                        undo += { books.delete(item.id) }
                    }
                    for (item in items.cards) {
                        val id = checkNotNull(item.cardId)
                        check(cards.load(id) == null)
                        cards.save(item)
                        undo += { cards.remove(id) }
                    }
                    if (items.sessions.isNotEmpty()) {
                        undo += {
                            items.sessions.forEach { roleplay.delete(it.id) }
                            roleplay.flush()
                            check(!roleplay.saveFailed.value)
                        }
                        items.sessions.forEach(roleplay::save)
                        roleplay.flush()
                        check(!roleplay.isClosed && !roleplay.saveFailed.value)
                    }
                    conversations.appendCopies(items.chats)
                    undo += { items.chats.forEach { conversations.deleteConversationFile(it.id) } }
                    if (nextRecipes != previousRecipes) {
                        undo += { StudioShelf.replaceSaved(app, previousRecipes) }
                        StudioShelf.replaceSaved(app, nextRecipes)
                    }
                    if (merged != null) prompts.save(merged)
                } catch (failure: Exception) {
                    for (remove in undo.asReversed()) {
                        try { remove() } catch (cleanup: Exception) { failure.addSuppressed(cleanup) }
                    }
                    throw failure
                }
            }
        }
        items
    }

    companion object {
        private val importLock = Any()

        internal fun mergePrompts(existing: PromptCollection, imported: PromptCollection): PromptCollection {
            var next = existing
            for (item in imported.mine.asReversed()) next = next.put(item)
            return next.copy(pinned = existing.pinned + imported.pinned)
        }
    }
}
