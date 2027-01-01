package app.galeria.data

import android.content.Context

data class PersonGroup(
    val name: String,
    val items: List<MediaItem>,
)

object PeopleOrganizer {
    fun groups(items: List<MediaItem>, assignments: Map<String, Set<String>>): List<PersonGroup> {
        return assignments.entries
            .sortedBy { it.key }
            .map { (name, uris) -> PersonGroup(name, items.filter { it.uri in uris }) }
    }
}

class PeopleStore(context: Context, preferencesName: String = "gallery_people") {
    private val preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)

    fun assignments(): Map<String, Set<String>> {
        return preferences.all.mapNotNull { (name, value) ->
            @Suppress("UNCHECKED_CAST")
            (value as? Set<String>)?.let { name to it }
        }.toMap()
    }

    fun assign(name: String, items: List<MediaItem>) {
        val cleanName = name.trim()
        if (cleanName.isEmpty() || items.isEmpty()) return
        items.forEach { assign(cleanName, it.uri) }
    }

    fun assign(name: String, uri: String) {
        preferences.edit().putStringSet(name, preferences.getStringSet(name, emptySet()).orEmpty() + uri).apply()
    }

    /** Takes [uri] out of every person. A person left with nothing goes too, as the name says something. */
    fun unassign(uri: String) {
        val editor = preferences.edit()
        assignments().filterValues { uri in it }.forEach { (name, uris) ->
            if (uris.size == 1) editor.remove(name) else editor.putStringSet(name, uris - uri)
        }
        editor.apply()
    }
}
