package app.galeria.data

import android.app.PendingIntent
import android.content.ContentResolver
import android.net.Uri
import android.provider.MediaStore

/**
 * Whether the item is a row of MediaStore. Another app can hand over one that is not, of which only the bytes can
 * be read: nothing here can change, move or delete it.
 */
val MediaItem.isInMediaStore: Boolean get() = Uri.parse(uri).isInMediaStore

val Uri.isInMediaStore: Boolean get() = authority == MediaStore.AUTHORITY

/** MediaStore may refuse any of these with an exception, such as for an item that is not one of its rows. */
object MediaStoreRequests {
    fun trash(resolver: ContentResolver, items: List<MediaItem>, trashed: Boolean = true): PendingIntent =
        MediaStore.createTrashRequest(resolver, items.uris(), trashed)

    fun delete(resolver: ContentResolver, items: List<MediaItem>): PendingIntent =
        MediaStore.createDeleteRequest(resolver, items.uris())

    fun favorite(resolver: ContentResolver, items: List<MediaItem>, favorite: Boolean = true): PendingIntent =
        MediaStore.createFavoriteRequest(resolver, items.uris(), favorite)

    fun write(resolver: ContentResolver, items: List<MediaItem>): PendingIntent =
        MediaStore.createWriteRequest(resolver, items.uris())

    private fun List<MediaItem>.uris(): Collection<Uri> = map { Uri.parse(it.uri) }
}
