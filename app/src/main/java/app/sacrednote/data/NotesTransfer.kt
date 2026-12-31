package app.sacrednote.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import app.sacrednote.security.BackupCrypto
import org.json.JSONArray
import org.json.JSONObject
import java.util.zip.ZipInputStream

/**
 * Import/export for notes.
 *
 * Import accepts:
 * - **Google Keep Takeout** — both shapes:
 *   - classic `notes.json` (array of note objects, or a whole Takeout `.zip`)
 *   - the newer per-note export: one `.json` per note (plus `.html` sidecars)
 * - Plain `.txt` / `.md` / `.html` files (filename becomes the title)
 * - A Sacred Note export JSON (round-trip backup) — plaintext or an
 *   encrypted [BackupCrypto] envelope (password supplied by the caller)
 *
 * Export writes a Sacred Note JSON bundle, optionally wrapped in an
 * encrypted envelope when a backup password is given.
 */
object NotesTransfer {

    const val EXPORT_APP_ID = "sacred-note"
    const val EXPORT_VERSION = 1

    private const val TAG = "***"

    data class ImportResult(
        val notes: List<Note>,
        val errors: List<String>,
    )

    // ---------------------------------------------------------------- import

    suspend fun import(
        context: Context,
        uris: List<Uri>,
        password: String? = null,
    ): ImportResult {
        val notes = mutableListOf<Note>()
        val errors = mutableListOf<String>()
        for (uri in uris) {
            val name = displayName(context, uri).lowercase()
            try {
                when {
                    name.endsWith(".zip") -> importZip(context, uri, notes, errors, password)
                    name.endsWith(".json") -> importJson(context.readText(uri), notes, errors, password = password)
                    else -> {
                        val text = context.readText(uri)
                        val trimmed = text.trimStart('\uFEFF')
                        when {
                            trimmed.startsWith("{") || trimmed.startsWith("[") ->
                                importJson(text, notes, errors, password = password)
                            name.endsWith(".html") || name.endsWith(".htm") ->
                                notes += Note(
                                    title = titleFromFileName(name),
                                    content = htmlToText(text),
                                )
                            else -> notes += Note(
                                title = titleFromFileName(name),
                                content = text,
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "import failed for $name", e)
                errors += "${displayName(context, uri)}: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        Log.i(TAG, "import done: ${notes.size} notes, ${errors.size} errors")
        return ImportResult(notes, errors)
    }

    private fun importZip(
        context: Context,
        uri: Uri,
        notes: MutableList<Note>,
        errors: MutableList<String>,
        password: String? = null,
    ) {
        val bytes = context.appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: run {
                errors.add("Could not open archive")
                return
            }
        // Pre-pass: remember base names of per-note .json files so their .html
        // sidecars (redundant copies of the same note) can be skipped.
        val jsonBases = mutableSetOf<String>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val base = (entry.name ?: "").substringAfterLast('/').lowercase()
                if (base.substringAfterLast('.') == "json") {
                    jsonBases += base.substringBeforeLast('.')
                }
                zip.closeEntry()
            }
        }
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val entryName = entry.name ?: ""
                val base = entryName.substringAfterLast('/').lowercase()
                val leaf = base.substringAfterLast('.')
                when {
                        // Classic Takeout: Takeout/Keep/notes.json (array of notes).
                        base == "notes.json" ->
                            importJson(zip.readEntry(zip, entry.size)?.toString(Charsets.UTF_8) ?: "", notes, errors, password = password)
                        // Newer Keep export: one .json per note (plus .html sidecars).
                        // Also tolerate a notes.json nested under any Keep folder.
                        leaf == "json" ->
                            importJson(
                                zip.readEntry(zip, entry.size)?.toString(Charsets.UTF_8) ?: "",
                                notes,
                                errors,
                                lenient = true,
                                password = password,
                            )
                        leaf == "txt" || leaf == "md" -> {
                            val text = zip.readEntry(zip, entry.size)?.toString(Charsets.UTF_8) ?: ""
                            notes.add(
                                Note(
                                    title = base.substringBeforeLast('.'),
                                    content = text,
                                ),
                            )
                        }
                        // .html sidecar of an imported .json — redundant, skip.
                        leaf == "html" || leaf == "htm" -> {
                            if (base.substringBeforeLast('.') !in jsonBases) {
                                val text = zip.readEntry(zip, entry.size)?.toString(Charsets.UTF_8) ?: ""
                                notes.add(
                                    Note(
                                        title = base.substringBeforeLast('.'),
                                        content = htmlToText(text),
                                    ),
                                )
                            }
                        }
                }
                zip.closeEntry()
            }
        }
    }

    /**
     * Parse Keep / Sacred Note JSON.
     *
     * [lenient] (zip per-note files): a JSON document that holds no notes at all
     * is skipped silently instead of raising an error — Takeout archives may
     * contain metadata JSONs that aren't notes.
     */
    private fun importJson(
        text: String,
        notes: MutableList<Note>,
        errors: MutableList<String>,
        lenient: Boolean = false,
        password: String? = null,
    ) {
        val trimmed = text.trimStart('\uFEFF').trim()

        // Encrypted Sacred Note backup envelope.
        if (BackupCrypto.isEnvelope(trimmed)) {
            if (password == null) {
                error("Encrypted backup — password required")
            }
            val inner = BackupCrypto.decrypt(trimmed, password)
            importJson(inner, notes, errors, lenient = lenient)
            return
        }

        val parsed: Any = when {
            trimmed.startsWith('[') -> JSONArray(trimmed)
            trimmed.startsWith('{') -> JSONObject(trimmed)
            else -> if (lenient) return else error("Not JSON")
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
                    isFavorite = o.optBoolean("isFavorite"),
                    tags = Note.stringToTags(o.optString("tags")),
                    color = o.optString("color"),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
                )
            }
            return
        }

        // A single note object (newer Keep per-note export shape).
        if (parsed is JSONObject && parsed.optJSONArray("notes") == null && looksLikeKeepNote(parsed)) {
            addKeepNote(parsed, notes)
            return
        }

        // Classic Keep Takeout notes.json: array of notes, or {"notes": [...]}.
        val arr = when (parsed) {
            is JSONArray -> parsed
            is JSONObject -> parsed.optJSONArray("notes") ?: JSONArray()
            else -> JSONArray()
        }
        if (arr.length() == 0) {
            if (lenient) return
            error("No notes found in JSON")
        }

        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            addKeepNote(o, notes)
        }
    }

    private fun looksLikeKeepNote(o: JSONObject): Boolean =
        o.has("textContent") || o.has("listContent") || o.has("checkboxItems") ||
            o.has("description") || o.has("annotations") || o.has("title")

    /** Add one Keep note (shared by array + single-object paths). */
    private fun addKeepNote(o: JSONObject, notes: MutableList<Note>) {
        if (o.optBoolean("isTrashed")) return
        notes += Note(
            title = o.optString("title").ifBlank { o.optString("titleText") }.trim(),
            content = keepContent(o),
            isPinned = o.optBoolean("isPinned"),
            tags = keepTags(o),
            color = keepColor(o.optString("color")),
            createdAt = keepTimestampMs(o, "createdTimestampMs", "createdTimestampUsec"),
            updatedAt = keepTimestampMs(o, "userEditedTimestampUmt", "userEditedTimestampUsec"),
        )
    }

    /**
     * Keep export labels -> Sacred Note tags. Older exports use a plain
     * string array; newer ones use objects with a `name` field.
     */
    private fun keepTags(o: JSONObject): List<String> {
        val arr = o.optJSONArray("labels") ?: return emptyList()
        val tags = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            when (val item = arr.opt(i)) {
                is String -> if (item.isNotBlank()) tags += item.trim()
                is JSONObject -> {
                    val name = item.optString("name").trim()
                    if (name.isNotEmpty()) tags += name
                }
            }
        }
        return tags.distinct()
    }

    /**
     * Keep timestamps come in two flavours across export generations:
     * `*Ms`/`*Umt` (milliseconds) and `*Usec` (microseconds). Convert µs → ms.
     */
    private fun keepTimestampMs(o: JSONObject, msKey: String, usecKey: String): Long {
        val ms = o.optLong(msKey, 0L)
        if (ms > 0) return ms
        val usec = o.optLong(usecKey, 0L)
        if (usec > 0) return usec / 1000
        return System.currentTimeMillis()
    }

    /** Keep notes store content in several shapes; pick the richest one. */
    private fun keepContent(o: JSONObject): String {
        val text = o.optString("textContent").takeIf { it.isNotBlank() }

        val list = o.optJSONArray("listContent") ?: o.optJSONArray("checkboxItems")
        if (list != null && list.length() > 0) {
            val sb = StringBuilder()
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val itemText = item.optString("text").trim()
                if (itemText.isEmpty()) continue
                val mark = if (item.optBoolean("isChecked")) "☑ " else "☐ "
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(mark).append(itemText)
            }
            if (sb.isNotEmpty()) {
                if (text != null) sb.insert(0, "$text\n\n")
                return sb.toString()
            }
        }

        // Web-link / drawing annotation cards (title + description + url).
        val annotations = o.optJSONArray("annotations")
        if (annotations != null && annotations.length() > 0) {
            val sb = StringBuilder()
            for (i in 0 until annotations.length()) {
                val a = annotations.optJSONObject(i) ?: continue
                val title = a.optString("title").trim()
                val desc = a.optString("description").trim()
                val url = a.optString("url").trim()
                if (title.isEmpty() && desc.isEmpty() && url.isEmpty()) continue
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append("🔗")
                if (title.isNotEmpty()) sb.append(' ').append(title)
                if (desc.isNotEmpty()) {
                    if (title.isNotEmpty()) sb.append(" — ")
                    sb.append(desc)
                }
                if (url.isNotEmpty()) {
                    if (title.isNotEmpty() || desc.isNotEmpty()) sb.append('\n')
                    sb.append(url)
                }
            }
            if (sb.isNotEmpty()) {
                if (text != null) sb.insert(0, "$text\n\n")
                return sb.toString()
            }
        }

        return text ?: o.optString("description")
    }

    private fun keepColor(color: String): String =
        if (color.equals("DEFAULT", ignoreCase = true)) "" else color.lowercase()

    // ---------------------------------------------------------------- export

    /** True when [text] is an encrypted Sacred Note envelope. */
    fun isEncryptedExport(text: String): Boolean = BackupCrypto.isEnvelope(text)

    /**
     * Plaintext Sacred Note JSON bundle; when [password] is non-null the
     * bundle is wrapped in an encrypted [BackupCrypto] envelope.
     */
    fun exportJson(notes: List<Note>, password: String? = null): String {
        val arr = JSONArray()
        for (note in notes) {
            arr.put(
                JSONObject().apply {
                    put("title", note.title)
                    put("content", note.content)
                    put("isPinned", note.isPinned)
                    put("isFavorite", note.isFavorite)
                    put("tags", note.tagsToString())
                    put("color", note.color)
                    put("createdAt", note.createdAt)
                    put("updatedAt", note.updatedAt)
                }
            )
        }
        val bundle = JSONObject()
            .apply {
                put("app", EXPORT_APP_ID)
                put("version", EXPORT_VERSION)
                put("exportedAt", System.currentTimeMillis())
                put("notes", arr)
            }
            .toString(2)
        return if (password != null) BackupCrypto.encrypt(bundle, password) else bundle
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

    private fun titleFromFileName(loweredName: String): String =
        loweredName.substringBeforeLast('.').ifBlank { "Imported note" }

    /**
     * Read one zip entry. [size] comes from the local header and may be wrong
     * (0 or -1) for streamed entries with data descriptors — in that case read
     * to end-of-entry instead of trusting the header.
     */
    private fun ZipInputStream.readEntry(zip: ZipInputStream, size: Long): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var remaining = if (size > 0) size else Long.MAX_VALUE
        while (remaining > 0) {
            val n = read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n <= 0) break
            out.write(buf, 0, n)
            if (size > 0) remaining -= n
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }

    /** Minimal HTML → text for Keep's .html sidecar exports. */
    private fun htmlToText(html: String): String {
        var s = html
        // <br> and block-close tags → newlines; <li> → bullet.
        s = s.replace(Regex("(?i)<br\\s*/?>"), "\n")
        s = s.replace(Regex("(?i)</(p|div|h[1-6]|li|tr)>"), "\n")
        s = s.replace(Regex("(?i)<li[^>]*>"), "• ")
        s = s.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), "")
        s = s.replace(Regex("<[^>]+>"), "")
        s = s.replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
        // Collapse runs of blank lines.
        return s.lines().joinToString("\n") { it.trim() }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }
}