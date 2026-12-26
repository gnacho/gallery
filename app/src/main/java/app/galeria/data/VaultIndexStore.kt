package app.galeria.data

import android.content.Context
import java.io.File
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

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
                parseEntry(array.getJSONObject(index))
            } catch (_: JSONException) {
                null
            }
        }
        return Parsed(entries, damaged = entries.size < array.length())
    }

    private fun parseEntry(value: JSONObject): VaultEntry {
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
        return VaultEntry(item, fileName, value.getLong("imported"), formatOf(value))
    }

    private fun formatOf(value: JSONObject): VaultFormat {
        // Entries saved before the chunked format have no such field.
        if (!value.has("format")) return VaultFormat.Legacy
        val id = value.getInt("format")
        return VaultFormat.entries.find { it.id == id } ?: throw JSONException("Unknown vault format $id")
    }

    private fun serialize(entries: List<VaultEntry>): String {
        val array = JSONArray()
        entries.forEach { entry ->
            val item = entry.item
            array.put(JSONObject()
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
                .put("format", entry.format.id))
        }
        return array.toString()
    }

    private fun JSONObject.nullableLong(key: String): Long? = if (isNull(key)) null else optLong(key)

    private companion object {
        const val EntriesKey = "entries"
        const val DamagedKey = "entries_damaged"
    }
}
