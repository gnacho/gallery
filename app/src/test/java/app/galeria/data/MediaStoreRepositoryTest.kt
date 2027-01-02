package app.galeria.data

import android.content.ContentProvider
import android.content.ContentValues
import android.os.Bundle
import android.os.CancellationSignal
import org.robolectric.shadows.ShadowContentResolver
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaStoreRepositoryTest {
    @Test
    fun readsImageMetadataFromMediaStore() {
        val context = RuntimeEnvironment.getApplication()
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "sample.jpg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Camera/")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE)
            put(MediaStore.Images.Media.DATE_ADDED, 456L)
            put(MediaStore.Images.Media.DATE_TAKEN, 123_000L)
            put(MediaStore.Images.Media.WIDTH, 640)
            put(MediaStore.Images.Media.HEIGHT, 480)
            put(MediaStore.Images.Media.SIZE, 42_000L)
            put(MediaStore.Images.Media.BUCKET_ID, 99L)
            put(MediaStore.Images.Media.BUCKET_DISPLAY_NAME, "Camera")
        }
        val inserted = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        assertNotNull(inserted)

        val items = MediaStoreRepository(context).load()

        assertEquals(1, items.size)
        assertEquals("sample.jpg", items.single().displayName)
        assertEquals(123_000L, items.single().dateTakenMillis)
        assertEquals(640, items.single().width)
        assertEquals("Camera", items.single().bucketName)
        assertEquals("Camera/", items.single().relativePath)
    }

    @Test
    fun mergesVideosBeforeOlderImagesAndKeepsDuration() {
        val context = RuntimeEnvironment.getApplication()
        val image = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "older.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE)
            put(MediaStore.Images.Media.DATE_TAKEN, 1_000L)
        }
        val video = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "newer.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO)
            put(MediaStore.Video.Media.DATE_TAKEN, 2_000L)
            put(MediaStore.Video.Media.DURATION, 9_000L)
        }
        assertNotNull(context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, image))
        assertNotNull(context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, video))

        val items = MediaStoreRepository(context).load()

        assertEquals(listOf("newer.mp4", "older.jpg"), items.map { it.displayName })
        assertEquals("video/mp4", items.first().mimeType)
        assertEquals(9_000L, items.first().durationMillis)
    }

    @Test
    fun queriesBothImageAndVideoCollections() {
        val provider = RecordingMediaProvider()
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)

        MediaStoreRepository(resolver).load()

        assertEquals(
            listOf(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            ),
            provider.queries,
        )
    }
    @Test
    fun queriesFavoritesAndTrashWithMediaStoreMatchArguments() {
        val provider = RecordingMediaProvider()
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)

        MediaStoreRepository(resolver).loadFavorites()
        MediaStoreRepository(resolver).loadTrash()

        assertEquals(4, provider.queryBundles.size)
        assert(provider.queryBundles.take(2).all {
            it.getInt(MediaStore.QUERY_ARG_MATCH_FAVORITE) == MediaStore.MATCH_ONLY
        })
        assert(provider.queryBundles.drop(2).all {
            it.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED) == MediaStore.MATCH_ONLY
        })
    }

    // MATCH_INCLUDE means "these too", so a provider answering it returns the
    // whole library. Whatever comes back, only flagged rows may reach the
    // Favorites and Trash albums: "Empty trash" deletes what Trash lists.
    @Test
    fun favoritesAndTrashNeverContainUnflaggedRows() {
        val provider = RecordingMediaProvider(
            rows = listOf(
                MediaRow(id = 1, favorite = false, trashed = false),
                MediaRow(id = 2, favorite = true, trashed = false),
                MediaRow(id = 3, favorite = false, trashed = true),
            ),
        )
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)

        val favorites = MediaStoreRepository(resolver).loadFavorites()
        val trash = MediaStoreRepository(resolver).loadTrash()

        assertEquals(listOf(2L), favorites.map { it.id }.distinct())
        assertEquals(listOf(3L), trash.map { it.id }.distinct())
        assert(favorites.all { it.isFavorite && !it.isTrashed })
        assert(trash.all { it.isTrashed })
    }
}

private class MediaRow(val id: Long, val favorite: Boolean, val trashed: Boolean)

private class RecordingMediaProvider(private val rows: List<MediaRow> = emptyList()) : ContentProvider() {
    val queries = mutableListOf<Uri>()
    val queryBundles = mutableListOf<Bundle>()

    override fun onCreate() = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        queries += uri
        return MatrixCursor(projection ?: MediaStoreQuery.projection)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        queryArgs: Bundle?,
        cancellationSignal: CancellationSignal?,
    ): Cursor {
        queryBundles += queryArgs ?: Bundle()
        val columns = projection ?: MediaStoreQuery.projection
        val isVideo = uri == MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        return MatrixCursor(columns).apply {
            // Deliberately ignores the match arguments, like a provider that
            // was asked to "include" rather than to filter.
            rows.forEach { row ->
                val values = mapOf<String, Any?>(
                    "_id" to row.id,
                    "_display_name" to "${row.id}",
                    "mime_type" to if (isVideo) "video/mp4" else "image/jpeg",
                    "is_favorite" to if (row.favorite) 1 else 0,
                    "is_trashed" to if (row.trashed) 1 else 0,
                )
                addRow(columns.map { values[it] })
            }
        }
    }

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0
}
