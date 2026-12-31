package app.sacrednote.data

import android.content.Context
import android.content.ContentValues
import androidx.sqlite.db.SupportSQLiteQueryBuilder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * All DB access. Raw SQL for now (tiny schema, zero codegen);
 * can graduate to Room later without touching the UI.
 */
class NotesRepository(
    context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {

    private val database by lazy { NotesDatabase(context.applicationContext) }

    suspend fun all(): List<Note> = withContext(io) {
        val query = SupportSQLiteQueryBuilder.builder("notes")
            .orderBy("is_pinned DESC, updated_at DESC")
            .create()
        database.readableDatabase.query(query).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(c.toNote())
                }
            }
        }
    }

    suspend fun get(id: Long): Note? = withContext(io) {
        val query = SupportSQLiteQueryBuilder.builder("notes")
            .selection("id = ?", arrayOf(id))
            .create()
        database.readableDatabase.query(query).use { c ->
            if (c.moveToNext()) c.toNote() else null
        }
    }

    /** Insert or update. Returns the note id. */
    suspend fun save(note: Note): Long = withContext(io) {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("title", note.title)
            put("content", note.content)
            put("is_pinned", if (note.isPinned) 1 else 0)
            put("is_favorite", if (note.isFavorite) 1 else 0)
            put("tags", Note.tagsToString(note.tags))
            put("color", note.color)
            put("created_at", note.createdAt)
            put("updated_at", now)
        }
        val db = database.writableDatabase
        if (note.id == 0L) {
            db.insert("notes", CONFLICT_NONE, values)
        } else {
            db.update("notes", CONFLICT_NONE, values, "id = ?", arrayOf(note.id))
            note.id
        }
    }

    /** Every note, unfiltered — used for export. */
    suspend fun allNotes(): List<Note> = all()

    /** Bulk insert (import). Returns how many were inserted. */
    suspend fun importNotes(notes: List<Note>): Int = withContext(io) {
        if (notes.isEmpty()) return@withContext 0
        var inserted = 0
        database.writableDatabase.beginTransaction()
        try {
            val db = database.writableDatabase
            for (note in notes) {
                val values = ContentValues().apply {
                    put("title", note.title)
                    put("content", note.content)
                    put("is_pinned", if (note.isPinned) 1 else 0)
                    put("is_favorite", if (note.isFavorite) 1 else 0)
                    put("tags", Note.tagsToString(note.tags))
                    put("color", note.color)
                    put("created_at", note.createdAt)
                    put("updated_at", if (note.updatedAt > 0) note.updatedAt else System.currentTimeMillis())
                }
                if (db.insert("notes", CONFLICT_NONE, values) != -1L) inserted++
            }
            db.setTransactionSuccessful()
        } finally {
            database.writableDatabase.endTransaction()
        }
        inserted
    }

    // ------------------------------------------------------------- settings

    suspend fun getSetting(key: String): String? = withContext(io) {
        val query = SupportSQLiteQueryBuilder.builder("settings")
            .selection("key = ?", arrayOf(key))
            .create()
        database.readableDatabase.query(query).use { c ->
            if (c.moveToNext()) c.getString(c.getColumnIndexOrThrow("value")) else null
        }
    }

    suspend fun putSetting(key: String, value: String) = withContext(io) {
        database.writableDatabase.execSQL(
            "INSERT OR REPLACE INTO settings(key, value) VALUES (?, ?)",
            arrayOf(key, value),
        )
    }

    suspend fun deleteSetting(key: String) = withContext(io) {
        database.writableDatabase.delete("settings", "key = ?", arrayOf(key))
    }

    suspend fun delete(id: Long) = withContext(io) {
        database.writableDatabase.delete("notes", "id = ?", arrayOf(id))
    }

    suspend fun setPinned(note: Note, pinned: Boolean) = withContext(io) {
        val values = ContentValues().apply {
            put("is_pinned", if (pinned) 1 else 0)
            put("updated_at", System.currentTimeMillis())
        }
        database.writableDatabase.update(
            "notes", CONFLICT_NONE, values, "id = ?", arrayOf(note.id)
        )
    }

    suspend fun setFavorite(note: Note, favorite: Boolean) = withContext(io) {
        val values = ContentValues().apply {
            put("is_favorite", if (favorite) 1 else 0)
            put("updated_at", System.currentTimeMillis())
        }
        database.writableDatabase.update(
            "notes", CONFLICT_NONE, values, "id = ?", arrayOf(note.id)
        )
    }

    private fun android.database.Cursor.toNote() = Note(
        id = getLong(getColumnIndexOrThrow("id")),
        title = getString(getColumnIndexOrThrow("title")) ?: "",
        content = getString(getColumnIndexOrThrow("content")) ?: "",
        isPinned = getInt(getColumnIndexOrThrow("is_pinned")) == 1,
        isFavorite = getInt(getColumnIndexOrThrow("is_favorite")) == 1,
        tags = Note.stringToTags(getString(getColumnIndexOrThrow("tags"))),
        color = getString(getColumnIndexOrThrow("color")) ?: "",
        createdAt = getLong(getColumnIndexOrThrow("created_at")),
        updatedAt = getLong(getColumnIndexOrThrow("updated_at")),
    )

    private companion object {
        /** SQLITE_ALGORITHM_NONE — no conflict resolution needed. */
        const val CONFLICT_NONE = 0

        /** SQLITE_CONFLICT_REPLACE — upsert for settings rows. */
        const val CONFLICT_REPLACE = 5
    }
}