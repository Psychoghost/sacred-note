package app.sacrednote.data

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import app.sacrednote.security.KeyManager
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * SQLCipher-backed database. The 32-byte DB key from [KeyManager] becomes
 * the passphrase; every page in the file is AES-256 encrypted.
 *
 * The framework SQLiteOpenHelper has no Factory constructor on modern
 * android.jar, so we build the helper directly through SQLCipher's
 * [SupportOpenHelperFactory].
 */
class NotesDatabase(context: Context) {

    private val appContext = context.applicationContext

    init {
        // SupportOpenHelperFactory does not load the native library itself on
        // 4.6.x — without this, SQLiteConnection.nativeOpen throws
        // UnsatisfiedLinkError on first database open.
        System.loadLibrary("sqlcipher")
    }

    private val openHelper: SupportSQLiteOpenHelper =
        SupportOpenHelperFactory(KeyManager.databaseKey(appContext))
            .create(
                // Configuration.Builder's ctor is internal in 2.7.x, but the
                // primary constructor itself is public — call it directly.
                SupportSQLiteOpenHelper.Configuration(
                    appContext,
                    DB_NAME,
                    object : SupportSQLiteOpenHelper.Callback(SCHEMA_VERSION) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL(
                                """
                                CREATE TABLE notes (
                                    id          INTEGER PRIMARY KEY AUTOINCREMENT,
                                    title       TEXT    NOT NULL DEFAULT '',
                                    content     TEXT    NOT NULL DEFAULT '',
                                    is_pinned   INTEGER NOT NULL DEFAULT 0,
                                    is_favorite INTEGER NOT NULL DEFAULT 0,
                                    tags        TEXT    NOT NULL DEFAULT '',
                                    color       TEXT    NOT NULL DEFAULT '',
                                    created_at  INTEGER NOT NULL,
                                    updated_at  INTEGER NOT NULL
                                )
                                """.trimIndent()
                            )
                            db.execSQL("CREATE INDEX idx_notes_updated ON notes(updated_at DESC)")
                            db.execSQL(
                                """
                                CREATE TABLE settings (
                                    key   TEXT PRIMARY KEY,
                                    value TEXT NOT NULL
                                )
                                """.trimIndent()
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) {
                            // v2: settings table (app lock: password hash, biometric flag).
                            if (oldVersion < 2) {
                                db.execSQL(
                                    """
                                    CREATE TABLE settings (
                                        key   TEXT PRIMARY KEY,
                                        value TEXT NOT NULL
                                    )
                                    """.trimIndent()
                                )
                            }
                            // v3: favorites + tags (v0.5.0 batch).
                            if (oldVersion < 3) {
                                db.execSQL(
                                    "ALTER TABLE notes ADD COLUMN is_favorite INTEGER NOT NULL DEFAULT 0"
                                )
                                db.execSQL(
                                    "ALTER TABLE notes ADD COLUMN tags TEXT NOT NULL DEFAULT ''"
                                )
                            }
                        }
                    },
                    false, // useNoBackupDirectory
                    false, // allowDataLossOnRecovery
                )
            )

    val readableDatabase: SupportSQLiteDatabase
        get() = openHelper.readableDatabase

    val writableDatabase: SupportSQLiteDatabase
        get() = openHelper.writableDatabase

    fun close() {
        openHelper.close()
    }

    companion object {
        private const val DB_NAME = "notes.db"
        private const val SCHEMA_VERSION = 3
    }
}