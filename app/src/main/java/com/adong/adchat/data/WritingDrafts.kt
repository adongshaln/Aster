package com.adong.adchat.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** One record per edit session. Distinct drafts of the same text must never evict each other. */
internal data class WritingDraftHeader(
    val id: String,
    val workId: String,
    val baseRevision: Int,
    val projectId: String?,
    val title: String,
    val characters: Int,
    val changedAt: Long
)

internal data class WritingDraft(val header: WritingDraftHeader, val text: String)

/** Separate from the immutable work history. A 5.x client can still read and append revisions. */
internal class WritingDrafts(context: Context) : SQLiteOpenHelper(
    context, context.noBackupFilesDir.resolve("aster-writing.db").absolutePath, null, 1
), java.io.Closeable {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE drafts (
            id TEXT PRIMARY KEY NOT NULL, work TEXT NOT NULL, base INTEGER NOT NULL,
            project TEXT, title TEXT NOT NULL, body TEXT NOT NULL,
            characters INTEGER NOT NULL, changed INTEGER NOT NULL)""")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private fun android.database.Cursor.header() = WritingDraftHeader(
        getString(0), getString(1), getInt(2), getString(3), getString(4), getInt(5), getLong(6)
    )

    fun index(): List<WritingDraftHeader> = readableDatabase.rawQuery(
        "SELECT id,work,base,project,title,characters,changed FROM drafts ORDER BY changed DESC,id", null
    ).use { cursor ->
        buildList { while (cursor.moveToNext()) add(cursor.header()) }
    }

    /** Match directly in SQLite, without copying full unsent documents into the search surface. */
    fun bodyMatches(query: String): Set<String> {
        if (query.isBlank()) return emptySet()
        return readableDatabase.rawQuery(
            "SELECT id FROM drafts WHERE instr(lower(body), lower(?)) > 0", arrayOf(query)
        ).use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) } }
    }

    fun read(id: String): WritingDraft? = readableDatabase.rawQuery(
        "SELECT id,work,base,project,title,characters,changed,body FROM drafts WHERE id=?", arrayOf(id)
    ).use { cursor ->
        if (cursor.moveToFirst()) WritingDraft(cursor.header(), cursor.getString(7)) else null
    }

    fun save(draft: WritingDraft) {
        val h = draft.header
        require(h.id.isNotBlank() && h.workId.isNotBlank() && h.baseRevision >= 0)
        require(h.title.length <= 512 && draft.text.length <= 400_000) { "请精简标题或把长文拆成多份" }
        writableDatabase.replaceOrThrow("drafts", null, ContentValues().apply {
            put("id", h.id)
            put("work", h.workId)
            put("base", h.baseRevision)
            put("project", h.projectId)
            put("title", h.title)
            put("body", draft.text)
            put("characters", draft.text.length)
            put("changed", h.changedAt)
        })
    }

    fun remove(id: String) {
        writableDatabase.delete("drafts", "id=?", arrayOf(id))
    }
}
