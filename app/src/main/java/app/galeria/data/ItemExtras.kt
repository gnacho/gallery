package app.galeria.data

import android.content.Context

/** What the app keeps about an item outside MediaStore, by its URI. */
data class ItemExtras(
    val note: String? = null,
    val people: Set<String> = emptySet(),
    val album: String? = null,
) {
    val isEmpty: Boolean get() = note == null && people.isEmpty() && album == null
}

class ItemExtrasStore(context: Context) {
    private val notes = MediaNotesStore(context)
    private val people = PeopleStore(context)
    private val organizer = LibraryOrganizerStore(context)

    fun read(uri: String): ItemExtras = ItemExtras(
        note = notes.all()[uri],
        people = people.assignments().filterValues { uri in it }.keys,
        album = organizer.load().customAlbums[uri],
    )

    fun write(uri: String, extras: ItemExtras) {
        extras.note?.let { notes.set(uri, it) }
        extras.people.forEach { people.assign(it, uri) }
        extras.album?.let { album ->
            val current = organizer.load()
            organizer.save(current.copy(customAlbums = current.customAlbums + (uri to album)))
        }
    }

    fun remove(uri: String) {
        notes.set(uri, "")
        people.unassign(uri)
        val current = organizer.load()
        if (uri in current.customAlbums) organizer.save(current.copy(customAlbums = current.customAlbums - uri))
    }
}
