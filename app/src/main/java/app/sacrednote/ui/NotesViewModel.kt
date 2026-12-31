package app.sacrednote.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.sacrednote.data.Note
import app.sacrednote.data.NotesRepository
import app.sacrednote.security.KeyManager
import app.sacrednote.security.PasswordHasher
import app.sacrednote.security.RecoveryCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Which list filter is active (list header chips: All / Favorites / a tag). */
sealed class NoteFilter {
    data object All : NoteFilter()
    data object Favorites : NoteFilter()
    data class Tag(val name: String) : NoteFilter()
}

class NotesViewModel(app: Application) : AndroidViewModel(app) {

    data class LockConfig(
        val hasPassword: Boolean,
        val biometricEnabled: Boolean,
        val hasRecovery: Boolean = false,
        /** Ask for a password on export to encrypt the backup file (default on). */
        val backupAskPassword: Boolean = true,
    ) {
        val anyLock: Boolean get() = hasPassword || biometricEnabled
    }

    private val repo = NotesRepository(app)
    // `app` alone resolves to the root package name inside app.sacrednote.ui.
    private val appContext: Application = app

    private val _notes = MutableStateFlow<List<Note>>(emptyList())
    val notes: StateFlow<List<Note>> = _notes.asStateFlow()

    /** Live search query (title/content/tags, case-insensitive). */
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    /** Active list filter chip. */
    private val _filter = MutableStateFlow<NoteFilter>(NoteFilter.All)
    val filter: StateFlow<NoteFilter> = _filter.asStateFlow()

    fun setSearchQuery(query: String) { _searchQuery.value = query }
    fun setFilter(filter: NoteFilter) { _filter.value = filter }

    /** Notes after the search query + active filter. Keeps repo ordering
     *  (pinned first); only narrows what's shown. */
    val filteredNotes: StateFlow<List<Note>> =
        combine(_notes, _searchQuery, _filter) { notes, query, filter ->
            val q = query.trim().lowercase()
            notes.filter { note ->
                val matchesFilter = when (filter) {
                    NoteFilter.All -> true
                    NoteFilter.Favorites -> note.isFavorite
                    is NoteFilter.Tag -> note.tags.any { it.equals(filter.name, ignoreCase = true) }
                }
                val matchesQuery = q.isEmpty() ||
                    note.title.lowercase().contains(q) ||
                    note.content.lowercase().contains(q) ||
                    note.tags.any { it.lowercase().contains(q) }
                matchesFilter && matchesQuery
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Distinct tags across all notes, sorted — for the filter chips. */
    val allTags: StateFlow<List<String>> =
        _notes
            .combine(_searchQuery) { notes, _ ->
                notes.flatMap { it.tags }.map { it.trim() }.filter { it.isNotEmpty() }
                    .distinct().sortedBy { it.lowercase() }
            }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /** Import/export in flight (shared with the activity-level launchers). */
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    fun setBusy(value: Boolean) { _busy.value = value }

    /** One-shot result message for the snackbar. Lives here (not in the
     *  composable) because the import can finish while the lock screen is
     *  showing and NotesApp isn't composed yet. */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun postMessage(text: String) { _message.value = text }
    fun consumeMessage() { _message.value = null }

    private val _lockConfig = MutableStateFlow(LockConfig(false, false))
    val lockConfig: StateFlow<LockConfig> = _lockConfig.asStateFlow()

    /** True once the lock config has actually been read from the DB.
     *  The default (false, false) is indistinguishable from "no lock", so
     *  the cold-start gate needs this flag, not just the value. */
    private val _lockConfigLoaded = MutableStateFlow(false)
    val lockConfigLoaded: StateFlow<Boolean> = _lockConfigLoaded.asStateFlow()

    init {
        refresh()
        refreshLockConfig()
    }

    fun refresh() {
        viewModelScope.launch {
            _notes.value = repo.all()
            _loading.value = false
        }
    }

    fun upsert(note: Note, onSaved: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val id = repo.save(note)
            onSaved(id)
            refresh()
        }
    }

    fun delete(note: Note) {
        viewModelScope.launch {
            repo.delete(note.id)
            refresh()
        }
    }

    fun togglePin(note: Note) {
        viewModelScope.launch {
            repo.setPinned(note, !note.isPinned)
            refresh()
        }
    }

    fun toggleFavorite(note: Note) {
        viewModelScope.launch {
            repo.setFavorite(note, !note.isFavorite)
            refresh()
        }
    }

    /** Bulk import (Keep Takeout / txt / md / own export). Returns inserted count. */
    suspend fun importNotes(notes: List<Note>): Int {
        val inserted = repo.importNotes(notes)
        refresh()
        return inserted
    }

    /** All notes for export. */
    suspend fun exportAll(): List<Note> = repo.allNotes()

    // ----------------------------------------------------------- app lock

    fun refreshLockConfig() {
        viewModelScope.launch {
            _lockConfig.value = LockConfig(
                hasPassword = repo.getSetting(SettingKeys.LOCK_PASSWORD) != null,
                biometricEnabled = repo.getSetting(SettingKeys.BIOMETRIC_ENABLED) == "1",
                hasRecovery = recoveryStored(),
                backupAskPassword = repo.getSetting(SettingKeys.BACKUP_ASK_PASSWORD) != "0",
            )
            _lockConfigLoaded.value = true
        }
    }

    private suspend fun recoveryStored(): Boolean =
        repo.getSetting(SettingKeys.RECOVERY_SALT) != null &&
            repo.getSetting(SettingKeys.RECOVERY_CHECK) != null &&
            repo.getSetting(SettingKeys.RECOVERY_KEY) != null

    suspend fun setPassword(password: String) {
        repo.putSetting(SettingKeys.LOCK_PASSWORD, PasswordHasher.hash(password))
        refreshLockConfig()
    }

    suspend fun removePassword() {
        repo.deleteSetting(SettingKeys.LOCK_PASSWORD)
        refreshLockConfig()
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        repo.putSetting(SettingKeys.BIOMETRIC_ENABLED, if (enabled) "1" else "0")
        refreshLockConfig()
    }

    /** Toggle the export-encryption prompt (Settings row). */
    suspend fun setBackupAskPassword(enabled: Boolean) {
        repo.putSetting(SettingKeys.BACKUP_ASK_PASSWORD, if (enabled) "1" else "0")
        refreshLockConfig()
    }

    /** Verify against the stored hash. False when no password is set. */
    suspend fun verifyPassword(password: String): Boolean {
        val stored = repo.getSetting(SettingKeys.LOCK_PASSWORD) ?: return false
        return PasswordHasher.verify(password, stored)
    }

    // -------------------------------------------------------- recovery code

    /**
     * The recovery code, generated on first use: sealed by the Keystore
     * master key in app-private storage, and the DB key wrapped with a
     * code-derived key in the encrypted settings table. Existing code is
     * kept (idempotent) — use [regenerateRecoveryCode] to invalidate.
     */
    suspend fun ensureRecoveryCode(): String = with(appContext) {
        KeyManager.readRecoveryCode(this)?.takeIf { recoveryStored() }
            ?: run {
                val code = RecoveryCode.generate()
                val wrapped = RecoveryCode.wrap(KeyManager.databaseKey(this), code)
                KeyManager.sealRecoveryCode(this, code)
                repo.putSetting(SettingKeys.RECOVERY_SALT, wrapped.salt)
                repo.putSetting(SettingKeys.RECOVERY_CHECK, wrapped.check)
                repo.putSetting(SettingKeys.RECOVERY_KEY, wrapped.key)
                refreshLockConfig()
                code
            }
    }

    /** Re-show the stored code (Settings, while the app is unlocked). */
    suspend fun revealRecoveryCode(): String? = with(appContext) {
        KeyManager.readRecoveryCode(this)?.takeIf { recoveryStored() }
    }

    /** Fresh code; old codes stop working. Returns the new code. */
    suspend fun regenerateRecoveryCode(): String = with(appContext) {
        KeyManager.deleteRecoveryCode(this)
        repo.deleteSetting(SettingKeys.RECOVERY_SALT)
        repo.deleteSetting(SettingKeys.RECOVERY_CHECK)
        repo.deleteSetting(SettingKeys.RECOVERY_KEY)
        ensureRecoveryCode()
    }

    /** Lock-screen recovery: does [code] match the stored check? */
    suspend fun verifyRecoveryCode(code: String): Boolean {
        val salt = repo.getSetting(SettingKeys.RECOVERY_SALT) ?: return false
        val check = repo.getSetting(SettingKeys.RECOVERY_CHECK) ?: return false
        return RecoveryCode.verify(code, salt, check)
    }

    /**
     * Lock-screen recovery, final step: verify the code once more, then set
     * a fresh password. The DB key itself is untouched — the lock password
     * is a gate, not key material.
     */
    suspend fun completeRecovery(code: String, newPassword: String): Boolean {
        if (!verifyRecoveryCode(code)) return false
        setPassword(newPassword)
        return true
    }

    object SettingKeys {
        const val LOCK_PASSWORD = "lock_password"
        const val BIOMETRIC_ENABLED = "biometric_enabled"
        const val RECOVERY_SALT = "recovery_salt"
        const val RECOVERY_CHECK = "recovery_check"
        const val RECOVERY_KEY = "recovery_key"
        const val BACKUP_ASK_PASSWORD = "backup_ask_password"
    }
}
