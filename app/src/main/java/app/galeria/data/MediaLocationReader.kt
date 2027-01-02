package app.galeria.data

import android.content.ContentResolver
import android.net.Uri

class MediaLocationReader(
    private val resolver: ContentResolver,
    private val requireOriginal: Boolean = false,
) {
    /** Null without a location. Throws if the photo cannot be opened, which says nothing about it. */
    fun locate(item: MediaItem): Coordinates? =
        requireNotNull(resolver.openInputStream(OriginalMedia.uri(Uri.parse(item.uri), requireOriginal)))
            .use(LocationExifParser::parse)
            ?.let { Coordinates(it[0], it[1]) }

    fun read(items: List<MediaItem>): List<MediaLocation> {
        return items.mapNotNull { item ->
            if (!item.mimeType.startsWith("image/")) return@mapNotNull null
            runCatching { locate(item) }.getOrNull()?.let { MediaLocation(item, it.latitude, it.longitude) }
        }
    }
}
