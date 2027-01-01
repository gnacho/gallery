package app.galeria.data

import android.content.Context
import java.io.File
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** One entry as JSON, the same shape in the plaintext document and inside a sealed index record. */
internal fun vaultEntryToJson(entry: VaultEntry): JSONObject {
    val item = entry.item
    return JSONObject()
        .put("id", item.id)
        .put("uri", item.uri)
        .put("name", item.displayName)
        .put("mime", item.mimeType)
        .put("date", item.dateTakenMillis ?: JSONObject.NULL)
        .put("width", item.width)
        .put("height", item.height)
        .put("size", item.sizeBytes)
        .put("bucket_id", item.bucketId)
        .put("bucket", item.bucketName ?: JSONObject.NULL)
        .put("duration", item.durationMillis ?: JSONObject.NULL)
        .put("favorite", item.isFavorite)
        .put("trashed", item.isTrashed)
        .put("file", entry.fileName)
        .put("imported", entry.importedAt)
        .put("format", entry.format.id)
        .apply {
            entry.extras.note?.let { put("note", it) }
            entry.extras.album?.let { put("album", it) }
            if (entry.extras.people.isNotEmpty()) put("people", JSONArray(entry.extras.people.toList()))
        }
}

/** Parses [value] back, or throws [JSONException] for anything that is not one whole entry. */
internal fun parseVaultEntry(value: JSONObject): VaultEntry {
    val item = MediaItem(
        id = value.getLong("id"),
        uri = value.getString("uri"),
        displayName = value.getString("name"),
        mimeType = value.getString("mime"),
        dateTakenMillis = value.nullableLong("date"),
        width = value.optInt("width"),
        height = value.optInt("height"),
        sizeBytes = value.optLong("size"),
        bucketId = value.optLong("bucket_id"),
        bucketName = if (value.isNull("bucket")) null else value.optString("bucket"),
        durationMillis = value.nullableLong("duration"),
        isFavorite = value.optBoolean("favorite"),
        isTrashed = value.optBoolean("trashed"),
    )
    val fileName = value.getString("file")
    // A name with a path would reach files outside the vault.
    if (fileName in setOf("", ".", "..") || fileName != File(fileName).name) {
        throw JSONException("Invalid vault file name")
    }
    val people = value.optJSONArray("people")
    val extras = ItemExtras(
        note = if (value.has("note")) value.getString("note") else null,
        people = (0 until (people?.length() ?: 0)).mapTo(mutableSetOf()) { people!!.getString(it) },
        album = if (value.has("album")) value.getString("album") else null,
    )
    return VaultEntry(item, fileName, value.getLong("imported"), formatOf(value), extras)
}

private fun formatOf(value: JSONObject): VaultFormat {
    // Entries saved before the chunked format have no such field.
    if (!value.has("format")) return VaultFormat.Legacy
    val id = value.getInt("format")
    return VaultFormat.entries.find { it.id == id } ?: throw JSONException("Unknown vault format $id")
}

private fun JSONObject.nullableLong(key: String): Long? = if (isNull(key)) null else optLong(key)

/** The plaintext document SharedPreferences kept up to 0.1.5, and that migration turns into records. */
class VaultIndexStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("private_vault", Context.MODE_PRIVATE)

    /** Entries that can be read. Damaged ones are skipped. */
    fun load(): List<VaultEntry> = parse(preferences.getString(EntriesKey, null)).entries

    /**
     * Saves [entries] synchronously and returns whether they reached the disk. If the current document
     * is damaged, its text is kept under a separate key in the same commit that overwrites it.
     */
    fun replace(entries: List<VaultEntry>): Boolean {
        val previous = preferences.getString(EntriesKey, null)
        val preserved = preferences.getStringSet(DamagedKey, null)
        val editor = preferences.edit().putString(EntriesKey, serialize(entries))
        if (previous != null && parse(previous).damaged) {
            editor.putStringSet(DamagedKey, preserved.orEmpty() + previous)
        }
        if (editor.commit()) return true
        // A failed commit still changes the values in memory.
        preferences.edit().putString(EntriesKey, previous).putStringSet(DamagedKey, preserved).apply()
        return false
    }

    /** Whether any saved document names [fileName], including damaged ones whose entries cannot be read. */
    fun mentions(fileName: String): Boolean {
        val documents = preferences.getStringSet(DamagedKey, null).orEmpty() + preferences.getString(EntriesKey, null).orEmpty()
        return documents.any { "\"$fileName\"" in it }
    }

    /** Whether the plaintext document holds any entry in the sealed format. */
    fun hasSealed(): Boolean = load().any { it.format == VaultFormat.Sealed }

    /** Raw documents that could not be parsed, kept so their file names still count in [mentions]. */
    fun damagedDocuments(): Set<String> = preferences.getStringSet(DamagedKey, null).orEmpty()

    /** Drops [documents] from the damaged set. Returns whether the commit reached the disk. */
    fun removeDamagedDocuments(documents: Set<String>): Boolean {
        val remaining = preferences.getStringSet(DamagedKey, null).orEmpty() - documents
        if (remaining == preferences.getStringSet(DamagedKey, null).orEmpty()) return true
        return preferences.edit().putStringSet(DamagedKey, remaining).commit()
    }

    /**
     * The raw entries document when it holds entries but none can be read: migration must seal it whole instead
     * of leaving it in the clear. Null when the document is absent, empty, or has readable entries.
     */
    fun unreadableDocument(): String? {
        val document = preferences.getString(EntriesKey, null) ?: return null
        val parsed = parse(document)
        return if (parsed.entries.isEmpty() && parsed.damaged) document else null
    }

    /** Clears the entries document. Returns whether the commit reached the disk. */
    fun clearEntries(): Boolean = preferences.edit().remove(EntriesKey).commit()

    private class Parsed(val entries: List<VaultEntry>, val damaged: Boolean)

    private fun parse(document: String?): Parsed {
        if (document == null) return Parsed(emptyList(), damaged = false)
        val array = try {
            JSONArray(document)
        } catch (_: JSONException) {
            return Parsed(emptyList(), damaged = true)
        }
        val entries = (0 until array.length()).mapNotNull { index ->
            try {
                parseVaultEntry(array.getJSONObject(index))
            } catch (_: JSONException) {
                null
            }
        }
        return Parsed(entries, damaged = entries.size < array.length())
    }

    private fun serialize(entries: List<VaultEntry>): String {
        val array = JSONArray()
        entries.forEach { entry -> array.put(vaultEntryToJson(entry)) }
        return array.toString()
    }

    private companion object {
        const val EntriesKey = "entries"
        const val DamagedKey = "entries_damaged"
    }
}
