package app.galeria.data

import android.content.Context
import org.json.JSONObject

class LibraryOrganizerStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("library_organization", Context.MODE_PRIVATE)

    fun load(): LibraryOrganizer {
        val customJson = JSONObject(preferences.getString("custom_albums", "{}") ?: "{}")
        val customAlbums = buildMap {
            customJson.keys().forEach { key -> put(key, customJson.getString(key)) }
        }
        // Before the pins had an order they were only a set.
        val pinnedOrder = preferences.getString("pinned_order", null)
        return LibraryOrganizer(
            hiddenBuckets = preferences.getStringSet("hidden_buckets", emptySet()).orEmpty().mapNotNullTo(mutableSetOf()) {
                it.toLongOrNull()
            },
            privateUris = preferences.getStringSet("private_uris", emptySet()).orEmpty(),
            customAlbums = customAlbums,
            pinnedBuckets = (pinnedOrder?.split(",") ?: preferences.getStringSet("pinned_buckets", emptySet()).orEmpty().sorted())
                .mapNotNull { it.toLongOrNull() },
            pinsOrdered = pinnedOrder != null || preferences.getStringSet("pinned_buckets", emptySet()).isNullOrEmpty(),
        )
    }

    fun save(organizer: LibraryOrganizer) {
        val customJson = JSONObject()
        organizer.customAlbums.forEach { (uri, album) -> customJson.put(uri, album) }
        preferences.edit()
            .putStringSet("hidden_buckets", organizer.hiddenBuckets.mapTo(mutableSetOf()) { it.toString() })
            .putStringSet("private_uris", organizer.privateUris)
            .putString("custom_albums", customJson.toString())
            .putStringSet("pinned_buckets", organizer.pinnedBuckets.mapTo(mutableSetOf()) { it.toString() })
            .apply { if (organizer.pinsOrdered) putString("pinned_order", organizer.pinnedBuckets.joinToString(",")) }
            .apply()
    }
}
