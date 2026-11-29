package com.adong.adchat.data.story

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StoryDatabaseWalTest {

    @Test
    fun onConfigureEnablesWalNormalSyncAndForeignKeys() {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(StoryDatabase.DATABASE_NAME)
        val helper = StoryDatabase(context)
        try {
            val db = helper.writableDatabase
            assertTrue("StoryDatabase must enable WAL mode", db.isWriteAheadLoggingEnabled)

            val journalMode = db.rawQuery("PRAGMA journal_mode", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                cursor.getString(0).lowercase()
            }
            assertEquals("wal", journalMode)

            // Under WAL, SQLiteConnectionPool routes plain rawQuery to a read-only pool connection
            // while PRAGMA synchronous is per-connection on the primary writer. Query inside a
            // transaction to observe the primary writer connection configured by onConfigure().
            db.beginTransaction()
            val synchronous = try {
                db.rawQuery("PRAGMA synchronous", null).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    cursor.getInt(0)
                }
            } finally {
                db.endTransaction()
            }
            // SQLite PRAGMA synchronous = NORMAL corresponds to 1.
            assertEquals(1, synchronous)

            val foreignKeys = db.rawQuery("PRAGMA foreign_keys", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                cursor.getInt(0)
            }
            assertEquals(1, foreignKeys)
        } finally {
            helper.close()
        }
    }
}
