package app.sacrednote.data

/**
 * A single note. [id] == 0 means "not yet saved" (new note).
 */
data class Note(
    val id: Long = 0,
    val title: String = "",
    val content: String = "",
    val isPinned: Boolean = false,
    val color: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)
