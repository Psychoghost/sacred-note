package app.sacrednote.data

/**
 * A single note. [id] == 0 means "not yet saved" (new note).
 *
 * [tags] are stored as a single comma-separated TEXT column (tiny schema,
 * no join table) — see [tagsToString] / [stringToTags].
 */
data class Note(
    val id: Long = 0,
    val title: String = "",
    val content: String = "",
    val isPinned: Boolean = false,
    val isFavorite: Boolean = false,
    val tags: List<String> = emptyList(),
    val color: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    /** Instance convenience; see companion for the static version. */
    fun tagsToString(): String = tagsToString(tags)

    companion object {
        fun tagsToString(tags: List<String>): String =
            tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(",")

        fun stringToTags(raw: String?): List<String> =
            raw?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.distinct()
                ?: emptyList()
    }
}