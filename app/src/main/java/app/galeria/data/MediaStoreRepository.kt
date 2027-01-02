package app.galeria.data

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore

private enum class MediaCollectionMode { Normal, Favorites, Trash }

class MediaStoreRepository(private val contentResolver: ContentResolver) {
    constructor(context: Context) : this(context.applicationContext.contentResolver)

    fun load(): List<MediaItem> = load(MediaCollectionMode.Normal, SortOrder.DATE_DESC)

    fun load(sortOrder: SortOrder): List<MediaItem> = load(MediaCollectionMode.Normal, sortOrder)

    fun loadFavorites(): List<MediaItem> = load(MediaCollectionMode.Favorites, SortOrder.DATE_DESC)

    fun loadTrash(): List<MediaItem> = load(MediaCollectionMode.Trash, SortOrder.DATE_DESC)

    private fun load(mode: MediaCollectionMode, sortOrder: SortOrder): List<MediaItem> = buildList {
        addAll(query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaKind.Image, mode))
        addAll(query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, MediaKind.Video, mode))
    }.distinctBy { it.uri }.let { sortMediaItems(it, sortOrder) }

    private fun query(uri: Uri, kind: MediaKind, mode: MediaCollectionMode): List<MediaItem> {
        val cursor = if (mode == MediaCollectionMode.Normal) {
            contentResolver.query(
                uri,
                MediaStoreQuery.projection,
                null,
                null,
                MediaStoreQuery.sortOrder,
            )
        } else {
            val arguments = Bundle().apply {
                val key = if (mode == MediaCollectionMode.Favorites) {
                    MediaStore.QUERY_ARG_MATCH_FAVORITE
                } else {
                    MediaStore.QUERY_ARG_MATCH_TRASHED
                }
                // MATCH_ONLY filters. MATCH_INCLUDE means "these too" and returns
                // the whole library.
                putInt(key, MediaStore.MATCH_ONLY)
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, MediaStoreQuery.sortOrder)
            }
            contentResolver.query(uri, MediaStoreQuery.projection, arguments, null)
        } ?: return emptyList()
        return cursor.use {
            buildList {
                while (it.moveToNext()) {
                    val id = it.longOrNull("_id") ?: continue
                    val mimeType = it.stringOrNull("mime_type")
                        ?: if (kind == MediaKind.Image) "image/*" else "video/*"
                    val expectedPrefix = if (kind == MediaKind.Image) "image/" else "video/"
                    if (!mimeType.startsWith(expectedPrefix)) continue
                    val isFavorite = it.longOrNull("is_favorite") == 1L
                    val isTrashed = it.longOrNull("is_trashed") == 1L
                    // The flags come from the row, never from the mode: "Empty
                    // trash" deletes what this returns, so a row that is not
                    // flagged must not get in whatever the provider answered.
                    if (mode == MediaCollectionMode.Favorites && !isFavorite) continue
                    if (mode == MediaCollectionMode.Trash && !isTrashed) continue
                    add(
                        MediaItemFactory.from(
                            MediaRecord(
                                id = id,
                                kind = kind,
                                displayName = it.stringOrNull("_display_name") ?: id.toString(),
                                mimeType = mimeType,
                                dateTakenMillis = it.positiveLongOrNull("datetaken"),
                                dateAddedSeconds = it.positiveLongOrNull("date_added"),
                                dateModifiedSeconds = it.positiveLongOrNull("date_modified"),
                                width = it.longOrNull("width")?.toInt() ?: 0,
                                height = it.longOrNull("height")?.toInt() ?: 0,
                                sizeBytes = it.longOrNull("_size") ?: 0,
                                bucketId = it.longOrNull("bucket_id") ?: 0,
                                bucketName = it.stringOrNull("bucket_display_name"),
                                durationMillis = it.positiveLongOrNull("duration"),
                                isFavorite = isFavorite,
                                isTrashed = isTrashed,
                                relativePath = it.stringOrNull("relative_path"),
                            ),
                        ),
                    )
                }
            }
        }
    }
}

private fun Cursor.longOrNull(column: String): Long? {
    val index = getColumnIndex(column)
    return if (index < 0 || isNull(index)) null else getLong(index)
}

private fun Cursor.positiveLongOrNull(column: String): Long? = longOrNull(column)?.takeIf { it > 0 }

private fun Cursor.stringOrNull(column: String): String? {
    val index = getColumnIndex(column)
    return if (index < 0 || isNull(index)) null else getString(index)
}

internal fun sortMediaItems(items: List<MediaItem>, order: SortOrder): List<MediaItem> = when (order) {
    SortOrder.DATE_DESC -> items.sortedWith(compareByDescending<MediaItem> { it.dateTakenMillis ?: Long.MIN_VALUE }.thenByDescending { it.id })
    SortOrder.DATE_ASC -> items.sortedWith(compareBy<MediaItem> { it.dateTakenMillis ?: Long.MAX_VALUE }.thenBy { it.id })
    SortOrder.NAME_ASC -> items.sortedWith(compareBy<MediaItem> { it.displayName.lowercase() }.thenBy { it.id })
}
