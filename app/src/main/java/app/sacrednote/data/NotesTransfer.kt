package app.sacrednote.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.util.zip.ZipInputStream

/**
 * Import/export for notes.
 *
 * Import accepts:
 * - **Google Keep Takeout** `notes.json` (or a whole Takeout `.zip` containing it)
 * - Plain `.txt` / `.md` files (one note per file, filename becomes the title)
 * - A Sacred Note export JSON (round-trip backup)
 *
 * Export writes a Sacred Note JSON bundle.
 */
object NotesTransfer {

    const val EXPORT_APP_ID = "sacred-note"
    const val EXPORT_VERSION = 1

    data class ImportResult(
        val notes: List<Note>,
        val errors: List<String>,
    )

    // ---------------------------------------------------------------- import

    suspend fun import(context: Context, uris: List<Uri>): ImportResult {
        val notes = mutableListOf<Note>()
        val errors = mutableListOf<String>()
        for (uri in uris) {
            val name = displayName(context, uri).lowercase()
            try {
                when {
                    name.endsWith(".zip") -> importZip(context, uri, notes, errors)
                    name.endsWith(".json") -> importJson(context.readText(uri), notes, errors)
                    else -> {
                        val text = context.readText(uri)
                        val trimmed = text.trimStart()
                        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                            importJson(text, notes, errors)
                        } else {
                            notes += Note(
                                title = name.substringBeforeLast('.'),
                                content = text,
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                errors += "${displayName(context, uri)}: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        return ImportResult(notes, errors)
    }

    private fun importZip(
        context: Context,
        uri: Uri,
        notes: MutableList<Note>,
        errors: MutableList<String>,
    ) {
        context.appContext.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val entryName = entry.name ?: ""
                    val base = entryName.substringAfterLast('/').lowercase()
                    val leaf = base.substringAfterLast('.')
                    val size = if (entry.size > 50L * 1024 * 1024) null else entry.size
                    when {
                        base == "notes.json" || (leaf == "json" && base.contains("keep")) -> {
                            importJson(zip.readBytes(size)?.toString(Charsets.UTF_8) ?: "", notes, errors)
                        }
                        leaf == "txt" || leaf == "md" -> {
                            val text = zip.readBytes(size)?.toString(Charsets.UTF_8) ?: ""
                            notes.add(
                                Note(
                                    title = base.substringBeforeLast('.'),
                                    content = text,
                                ),
                            )
                        }
                    }
                    zip.closeEntry()
                }
            }
        } ?: errors.add("Could not open archive")
    }

    private fun importJson(text: String, notes: MutableList<Note>, errors: MutableList<String>) {
        val trimmed = text.trim()
        val parsed: Any = when {
            trimmed.startsWith('[') -> JSONArray(trimmed)
            trimmed.startsWith('{') -> JSONObject(trimmed)
            else -> error("Not JSON")
        }

        // Sacred Note round-trip export.
        if (parsed is JSONObject && parsed.optString("app") == EXPORT_APP_ID) {
            val arr = parsed.optJSONArray("notes") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                notes += Note(
                    title = o.optString("title"),
                    content = o.optString("content"),
                    isPinned = o.optBoolean("isPinned"),
                    color = o.optString("color"),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
                )
            }
            return
        }

        // Google Keep Takeout notes.json (array of note objects).
        val arr = when (parsed) {
            is JSONArray -> parsed
            is JSONObject -> parsed.optJSONArray("notes") ?: JSONArray()
            else -> JSONArray()
        }
        if (arr.length() == 0) error("No notes found in JSON")

        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("isTrashed")) continue
            notes += Note(
                title = o.optString("title").trim(),
                content = keepContent(o),
                isPinned = o.optBoolean("isPinned"),
                color = keepColor(o.optString("color")),
                createdAt = o.optLong("createdTimestampMs", System.currentTimeMillis()),
                updatedAt = o.optLong("userEditedTimestampUmt", System.currentTimeMillis()),
            )
        }
    }

    /** Keep notes store content in several shapes; pick the richest one. */
    private fun keepContent(o: JSONObject): String {
        o.optString("textContent").takeIf { it.isNotBlank() }?.let { return it }

        val list = o.optJSONArray("listContent") ?: o.optJSONArray("checkboxItems")
        if (list != null && list.length() > 0) {
            val sb = StringBuilder()
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val text = item.optString("text").trim()
                if (text.isEmpty()) continue
                val mark = if (item.optBoolean("isChecked")) "☑ " else "☐ "
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(mark).append(text)
            }
            if (sb.isNotEmpty()) return sb.toString()
        }

        return o.optString("description")
    }

    private fun keepColor(color: String): String =
        if (color.equals("DEFAULT", ignoreCase = true)) "" else color.lowercase()

    // ---------------------------------------------------------------- export

    fun exportJson(notes: List<Note>): String {
        val arr = JSONArray()
        for (note in notes) {
            arr.put(
                JSONObject().apply {
                    put("title", note.title)
                    put("content", note.content)
                    put("isPinned", note.isPinned)
                    put("color", note.color)
                    put("createdAt", note.createdAt)
                    put("updatedAt", note.updatedAt)
                }
            )
        }
        return JSONObject()
            .apply {
                put("app", EXPORT_APP_ID)
                put("version", EXPORT_VERSION)
                put("exportedAt", System.currentTimeMillis())
                put("notes", arr)
            }
            .toString(2)
    }

    // ---------------------------------------------------------------- helpers

    private val Context.appContext: Context get() = applicationContext

    private fun Context.readText(uri: Uri): String =
        appContext.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: error("Could not open file")

    private fun displayName(context: Context, uri: Uri): String {
        var name: String? = null
        runCatching {
            context.appContext.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) name = c.getString(idx)
            }
        }
        return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "import"
    }

    private fun ZipInputStream.readBytes(size: Long?): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var remaining = size ?: Long.MAX_VALUE
        while (remaining > 0) {
            val n = read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n <= 0) break
            out.write(buf, 0, n)
            remaining -= n
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }
}