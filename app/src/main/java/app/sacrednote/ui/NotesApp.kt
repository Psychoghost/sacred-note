package app.sacrednote.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.sacrednote.data.Note

/**
 * App root. Shows the note list (search + filter chips), the read-only
 * note view when [viewing] is non-null, the editor when [editing] is
 * non-null, or the unified Settings screen. The ⋮ menu holds a single
 * Settings entry; import/export live inside Settings alongside the
 * app-lock controls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesApp(
    viewModel: NotesViewModel = viewModel(),
    onImport: () -> Unit,
    onExport: () -> Unit,
) {
    val notes by viewModel.notes.collectAsState()
    val filtered by viewModel.filteredNotes.collectAsState()
    val allTags by viewModel.allTags.collectAsState()
    val query by viewModel.searchQuery.collectAsState()
    val filter by viewModel.filter.collectAsState()

    var editing by remember { mutableStateOf<Note?>(null) }
    var viewing by remember { mutableStateOf<Note?>(null) }
    var editorKey by remember { mutableStateOf(0) }
    var settingsOpen by remember { mutableStateOf(false) }
    var searchVisible by remember { mutableStateOf(false) }

    val snackbar = remember { SnackbarHostState() }

    // Import/export results are posted by the activity-level launchers and
    // may arrive while the lock screen is showing (the picker backgrounded
    // the app). Show them here once NotesApp is composed again.
    val message by viewModel.message.collectAsState()
    LaunchedEffect(message) {
        val msg = message ?: return@LaunchedEffect
        snackbar.showSnackbar(msg)
        viewModel.consumeMessage()
    }

    val current = editing
    if (current != null) {
        key(editorKey) {
            NoteEditorScreen(
                note = current,
                onBack = { editing = null; viewModel.refresh() },
                onSave = { note ->
                    viewModel.upsert(note)
                    editing = null
                },
                onDelete = { note ->
                    viewModel.delete(note)
                    editing = null
                },
            )
        }
        return
    }

    // Read-only view of a tapped note; [live] keeps it in sync with the DB.
    val viewed = viewing
    if (viewed != null) {
        val live = notes.firstOrNull { it.id == viewed.id } ?: viewed
        NoteViewScreen(
            note = live,
            onBack = { viewing = null },
            onEdit = { editorKey++; editing = live },
            onTogglePin = { viewModel.togglePin(live) },
            onToggleFavorite = { viewModel.toggleFavorite(live) },
            onDelete = {
                viewModel.delete(live)
                viewing = null
            },
        )
        return
    }

    if (settingsOpen) {
        SettingsScreen(
            viewModel = viewModel,
            snackbar = snackbar,
            onBack = { settingsOpen = false },
            onImport = onImport,
            onExport = onExport,
        )
        // Settings owns its own Scaffold + snackbar host.
        return
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Notes") },
                    actions = {
                        IconButton(onClick = {
                            searchVisible = !searchVisible
                            if (!searchVisible) viewModel.setSearchQuery("")
                        }) {
                            Icon(
                                if (searchVisible) Icons.Filled.Close else Icons.Filled.Search,
                                contentDescription = if (searchVisible) "Close search" else "Search",
                            )
                        }
                        IconButton(onClick = { settingsOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Settings")
                        }
                    },
                )
                if (searchVisible) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = viewModel::setSearchQuery,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        placeholder = { Text("Search notes…") },
                        singleLine = true,
                    )
                }
                if (allTags.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = filter is NoteFilter.All,
                            onClick = { viewModel.setFilter(NoteFilter.All) },
                            label = { Text("All") },
                        )
                        FilterChip(
                            selected = filter is NoteFilter.Favorites,
                            onClick = { viewModel.setFilter(NoteFilter.Favorites) },
                            label = { Text("★ Favorites") },
                        )
                        allTags.forEach { tag ->
                            FilterChip(
                                selected = filter == NoteFilter.Tag(tag),
                                onClick = {
                                    viewModel.setFilter(
                                        if (filter == NoteFilter.Tag(tag)) NoteFilter.All
                                        else NoteFilter.Tag(tag)
                                    )
                                },
                                label = { Text(tag) },
                            )
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                editorKey++
                editing = Note()
            }) {
                Icon(Icons.Filled.Add, contentDescription = "New note")
            }
        },
    ) { padding ->
        if (notes.isEmpty() && !viewModel.loading.collectAsState().value) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(
                    "No notes yet.\nTap + to write one,\nor ⋮ → Settings → Import notes\n(Keep Takeout, txt, md).",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { it.id }) { note ->
                    NoteCard(
                        note = note,
                        onClick = { viewing = note },
                        onTogglePin = { viewModel.togglePin(note) },
                        onToggleFavorite = { viewModel.toggleFavorite(note) },
                    )
                }
                if (filtered.isEmpty()) {
                    item {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "Nothing matches.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteCard(
    note: Note,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                if (note.title.isNotBlank()) {
                    Text(
                        note.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    note.content.ifBlank { "Empty note" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (note.tags.isNotEmpty()) {
                    Text(
                        note.tags.joinToString("  "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    if (note.isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = if (note.isFavorite) "Unfavorite" else "Favorite",
                    tint = if (note.isFavorite) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    },
                )
            }
            IconButton(onClick = onTogglePin) {
                Icon(
                    Icons.Filled.PushPin,
                    contentDescription = if (note.isPinned) "Unpin" else "Pin",
                    tint = if (note.isPinned) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    },
                )
            }
        }
    }
}