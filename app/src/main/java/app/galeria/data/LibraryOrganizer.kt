package app.galeria.data

data class LibraryOrganizer(
    val hiddenBuckets: Set<Long> = emptySet(),
    val privateUris: Set<String> = emptySet(),
    val customAlbums: Map<String, String> = emptyMap(),
    /** In the order they are shown. */
    val pinnedBuckets: List<Long> = emptyList(),
    /** False for pins saved before they had an order, until [orderPins] gives them one. */
    val pinsOrdered: Boolean = true,
) {
    fun visible(items: List<MediaItem>): List<MediaItem> = items.filter {
        it.bucketId !in hiddenBuckets && it.uri !in privateUris && !it.isTrashed
    }

    fun withCustomAlbums(items: List<MediaItem>): List<MediaItem> = items.map { item ->
        val album = customAlbums[item.uri]
        if (album == null) item else item.copy(bucketId = album.hashCode().toLong(), bucketName = album)
    }

    /** What the library shows, under its own albums. Both the folder of an item and its own album can be hidden. */
    fun shown(items: List<MediaItem>): List<MediaItem> = visible(withCustomAlbums(visible(items)))

    /** What can be shown or hidden: as [shown], with the hidden albums too, each under the id that hides it. */
    fun listed(items: List<MediaItem>): List<MediaItem> = items
        .filter { it.uri !in privateUris && !it.isTrashed }
        .let { kept -> kept.filter { it.bucketId in hiddenBuckets } + withCustomAlbums(kept.filter { it.bucketId !in hiddenBuckets }) }

    /** Takes [items] out of the own albums, as when their files move to another folder. */
    fun unassign(items: List<MediaItem>): LibraryOrganizer =
        copy(customAlbums = customAlbums - items.map { it.uri }.toSet())

    fun toggleHidden(bucketId: Long): LibraryOrganizer = copy(
        hiddenBuckets = if (bucketId in hiddenBuckets) hiddenBuckets - bucketId else hiddenBuckets + bucketId,
    )

    fun togglePinned(bucketId: Long): LibraryOrganizer = copy(
        pinnedBuckets = if (bucketId in pinnedBuckets) pinnedBuckets - bucketId else pinnedBuckets + bucketId,
    )

    /** Puts the pins in the order of [ids]. Those that are not in it, as the ones of hidden albums, keep their place. */
    fun orderPins(ids: List<Long>): LibraryOrganizer {
        val ordered = ids.filter { it in pinnedBuckets }.distinct()
        val next = ordered.iterator()
        return copy(pinnedBuckets = pinnedBuckets.map { if (it in ordered) next.next() else it }, pinsOrdered = true)
    }

    fun assign(items: List<MediaItem>, album: String): LibraryOrganizer {
        val cleanName = album.trim()
        require(cleanName.isNotEmpty()) { "Album name cannot be blank" }
        return copy(customAlbums = customAlbums + items.associate { it.uri to cleanName })
    }

    fun renameAlbum(oldName: String, newName: String): LibraryOrganizer {
        val cleanName = newName.trim()
        require(cleanName.isNotEmpty()) { "Album name cannot be blank" }
        val oldId = oldName.hashCode().toLong()
        return copy(
            customAlbums = customAlbums.mapValues { (_, album) -> if (album == oldName) cleanName else album },
            // The pin follows the album to its new name.
            pinnedBuckets = pinnedBuckets.map { if (it == oldId) cleanName.hashCode().toLong() else it }.distinct(),
        )
    }

    fun deleteAlbum(name: String): LibraryOrganizer = copy(
        customAlbums = customAlbums.filterValues { it != name },
        pinnedBuckets = pinnedBuckets - name.hashCode().toLong(),
    )
}
