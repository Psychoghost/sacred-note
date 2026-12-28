package app.sacrednote.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.sacrednote.data.Note
import app.sacrednote.data.NotesRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class NotesViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = NotesRepository(app)

    private val _notes = MutableStateFlow<List<Note>>(emptyList())
    val notes: StateFlow<List<Note>> = _notes.asStateFlow()

    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    init {
        refresh()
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
}
