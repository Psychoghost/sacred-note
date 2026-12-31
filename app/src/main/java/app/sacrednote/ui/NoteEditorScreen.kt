package app.sacrednote.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sacrednote.data.Note

/**
 * Editor for an existing or brand-new note. Saves title + content + tags;
 * pin/favorite/delete act immediately on saved notes. The back button
 * saves and leaves, same as the check icon.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    note: Note,
    onBack: () -> Unit,
    onSave: (Note) -> Unit,
    onDelete: (Note) -> Unit,
) {
    var title by rememberSaveable(note.id) { mutableStateOf(note.title) }
    var content by rememberSaveable(note.id) { mutableStateOf(note.content) }
    var tagsText by rememberSaveable(note.id) { mutableStateOf(Note.tagsToString(note.tags)) }
    var pinned by rememberSaveable(note.id) { mutableStateOf(note.isPinned) }
    var favorite by rememberSaveable(note.id) { mutableStateOf(note.isFavorite) }

    fun draft(): Note = note.copy(
        title = title.trim(),
        content = content,
        tags = Note.stringToTags(tagsText),
        isPinned = pinned,
        isFavorite = favorite,
    )

    // Back button = save + leave (same as the check icon).
    BackHandler(enabled = true) { onSave(draft()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (note.id == 0L) "New note" else "Edit note") },
                navigationIcon = {
                    IconButton(onClick = { onSave(draft()) }) {
                        Icon(Icons.Filled.Check, contentDescription = "Save")
                    }
                },
                actions = {
                    IconButton(onClick = { favorite = !favorite }) {
                        Icon(
                            if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = if (favorite) "Unfavorite" else "Favorite",
                            tint = if (favorite) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            },
                        )
                    }
                    if (note.id != 0L) {
                        IconButton(onClick = { pinned = !pinned }) {
                            Icon(
                                Icons.Filled.PushPin,
                                contentDescription = "Pin",
                                tint = if (pinned) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                },
                            )
                        }
                        IconButton(onClick = { onDelete(draft()) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Title") },
                singleLine = true,
            )
            OutlinedTextField(
                value = content,
                onValueChange = { content = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                placeholder = { Text("Take a note…") },
                minLines = 12,
            )
            OutlinedTextField(
                value = tagsText,
                onValueChange = { tagsText = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                placeholder = { Text("Tags (comma separated)") },
                singleLine = true,
                supportingText = {
                    Text("e.g. work, ideas, home — used for search and filters")
                },
            )
        }
    }
}