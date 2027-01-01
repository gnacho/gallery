package app.galeria.data

data class LibraryOrganizer(
    val hiddenBuckets: Set<Long> = emptySet(),
    val privateUris: Set<String> = emptySet(),
    val customAlbums: Map<String, String> = emptyMap(),
    val pinnedBuckets: Set<Long> = emptySet(),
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

    /** Takes [items] out of the own albums, as when their files move to another folder. */
    fun unassign(items: List<MediaItem>): LibraryOrganizer =
        copy(customAlbums = customAlbums - items.map { it.uri }.toSet())

    fun toggleHidden(bucketId: Long): LibraryOrganizer = copy(
        hiddenBuckets = if (bucketId in hiddenBuckets) hiddenBuckets - bucketId else hiddenBuckets + bucketId,
    )

    fun togglePinned(bucketId: Long): LibraryOrganizer = copy(
        pinnedBuckets = if (bucketId in pinnedBuckets) pinnedBuckets - bucketId else pinnedBuckets + bucketId,
    )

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
            pinnedBuckets = if (oldId in pinnedBuckets) pinnedBuckets - oldId + cleanName.hashCode().toLong() else pinnedBuckets,
        )
    }

    fun deleteAlbum(name: String): LibraryOrganizer = copy(
        customAlbums = customAlbums.filterValues { it != name },
        pinnedBuckets = pinnedBuckets - name.hashCode().toLong(),
    )
}
