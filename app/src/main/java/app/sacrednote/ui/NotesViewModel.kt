package app.sacrednote.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.sacrednote.data.Note
import app.sacrednote.data.NotesRepository
import app.sacrednote.security.PasswordHasher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class NotesViewModel(app: Application) : AndroidViewModel(app) {

    data class LockConfig(val hasPassword: Boolean, val biometricEnabled: Boolean) {
        val anyLock: Boolean get() = hasPassword || biometricEnabled
    }

    private val repo = NotesRepository(app)

    private val _notes = MutableStateFlow<List<Note>>(emptyList())
    val notes: StateFlow<List<Note>> = _notes.asStateFlow()

    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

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
            )
            _lockConfigLoaded.value = true
        }
    }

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

    /** Verify against the stored hash. False when no password is set. */
    suspend fun verifyPassword(password: String): Boolean {
        val stored = repo.getSetting(SettingKeys.LOCK_PASSWORD) ?: return false
        return PasswordHasher.verify(password, stored)
    }

    object SettingKeys {
        const val LOCK_PASSWORD = "lock_password"
        const val BIOMETRIC_ENABLED = "biometric_enabled"
    }
}
