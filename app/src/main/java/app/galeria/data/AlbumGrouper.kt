package app.galeria.data

data class AlbumSummary(
    val id: Long,
    val name: String,
    val cover: MediaItem,
    val count: Int,
    val items: List<MediaItem>,
)

object AlbumGrouper {
    fun group(items: List<MediaItem>, unnamedAlbumName: String = "Sin álbum"): List<AlbumSummary> = items
        .sortedWith(compareByDescending<MediaItem> { it.dateTakenMillis ?: Long.MIN_VALUE }.thenByDescending { it.id })
        .groupBy { it.bucketId }
        .map { (bucketId, albumItems) ->
            AlbumSummary(
                id = bucketId,
                name = albumItems.first().bucketName ?: unnamedAlbumName,
                cover = albumItems.first(),
                count = albumItems.size,
                items = albumItems,
            )
        }
        .sortedByDescending { it.cover.dateTakenMillis ?: Long.MIN_VALUE }
}

/** The albums of [ids], in that order. */
fun List<AlbumSummary>.pinned(ids: List<Long>): List<AlbumSummary> = ids.mapNotNull { id -> firstOrNull { it.id == id } }
