package app.galeria.data

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CleanupTest {
    private val now = 1_800_000_000_000L
    private val day = 24L * 60 * 60 * 1000

    private fun item(
        id: Long,
        size: Long = 10,
        taken: Long? = id,
        favorite: Boolean = false,
        path: String = "DCIM/Camera/",
        mimeType: String = "image/jpeg",
    ) = MediaItem(
        id, "content://media/external/images/media/$id", "$id.jpg", mimeType, taken,
        sizeBytes = size, isFavorite = favorite, relativePath = path,
    )

    private fun List<List<MediaItem>>.ids() = map { copies -> copies.map { it.id } }

    @Test
    fun onlyFilesOfTheSameSizeAreRead() {
        val items = listOf(item(1, 10), item(2, 20), item(3, 10), item(4, 0), item(5, 0))
        assertEquals(listOf(listOf(1L, 3L)), Cleanup.sameSize(items).ids())
    }

    @Test
    fun theSameSizeWithOtherContentIsNotADuplicate() {
        val content = mapOf(1L to "a", 2L to "b", 3L to "a", 4L to "c", 5L to null, 6L to null)
        assertEquals(listOf(listOf(1L, 3L)), Cleanup.duplicates(listOf((1L..6L).map { item(it) })) { content[it.id] }.ids())
    }

    @Test
    fun theFavoriteIsKeptAndThenTheOldest() {
        val copies = listOf(item(1, taken = 5), item(2, taken = 3), item(3, taken = null), item(4, taken = 9, favorite = true))
        val duplicates = Cleanup.duplicates(listOf(copies)) { "same" }
        assertEquals(listOf(listOf(4L, 2L, 1L, 3L)), duplicates.ids())
        assertEquals(setOf(copies[0].uri, copies[1].uri, copies[2].uri), Cleanup.suggested(duplicates))
    }

    @Test
    fun favoritesAreNeverSuggested() {
        val duplicates = listOf(listOf(item(1, favorite = true), item(2, favorite = true), item(3)))
        assertEquals(setOf(item(3).uri), Cleanup.suggested(duplicates))
    }

    @Test
    fun oneCopyAlwaysStays() {
        val duplicates = listOf(listOf(item(1), item(2)), listOf(item(3), item(4), item(5)))
        val all = duplicates.flatten()
        assertEquals(listOf(2L, 4L, 5L), Cleanup.deletable(all, duplicates, all.map { it.uri }.toSet()).map { it.id })
        // Any other one can be the one that stays.
        assertEquals(listOf(1L), Cleanup.deletable(all, duplicates, setOf(item(1).uri)).map { it.id })
    }

    @Test
    fun aRequestHasALimit() {
        val items = (1L..1_500L).map { item(it) }
        assertEquals(items.take(Cleanup.MAX_REQUEST), Cleanup.deletable(items, emptyList(), items.map { it.uri }.toSet()))
    }

    @Test
    fun largeFilesStartAtTheLimit() {
        val limit = Cleanup.LARGE_BYTES
        assertEquals(
            listOf(3L, 2L),
            Cleanup.large(listOf(item(1, limit - 1), item(2, limit), item(3, limit + 1))).map { it.id },
        )
    }

    @Test
    fun onlyOldScreenshotsAreSuggested() {
        val limit = now - Cleanup.SCREENSHOT_DAYS * day
        val items = listOf(
            item(1, taken = limit, path = "Pictures/Screenshots/"),
            item(2, taken = limit - 1, path = "Pictures/Screenshots/"),
            item(3, taken = limit - day, path = "DCIM/Screenshots/"),
            item(4, taken = limit - day, path = "DCIM/Camera/"),
            item(5, taken = null, path = "Pictures/Screenshots/"),
            item(6, taken = limit - day, path = "Pictures/Screenshots/", favorite = true),
            item(7, taken = limit - day, path = "Movies/Screenshots/", mimeType = "video/mp4"),
        )
        assertEquals(listOf(3L, 2L), Cleanup.oldScreenshots(items, now).map { it.id })
    }

    @Test
    fun whatIsGoneOrHasChangedLeavesTheResult() {
        val result = CleanupResult(
            duplicates = listOf(listOf(item(1), item(2)), listOf(item(3), item(4), item(5))),
            large = listOf(item(6), item(7)),
            screenshots = listOf(item(8)),
        )
        val left = result.within(listOf(item(1), item(3), item(5), item(6, size = 11), item(7)))
        assertEquals(listOf(listOf(3L, 5L)), left.duplicates.ids())
        assertEquals(listOf(7L), left.large.map { it.id })
        assertTrue(left.screenshots.isEmpty())
    }

    @Test
    fun theDigestIsOfTheWholeOriginal() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        fun digest(id: Long, bytes: ByteArray): String? {
            shadowOf(resolver).registerInputStream(
                OriginalMedia.uri(Uri.parse(item(id).uri), withLocation = true), bytes.inputStream(),
            )
            return Cleanup.digest(resolver, item(id)) {}
        }
        val bytes = ByteArray(600_000) { it.toByte() }
        val first = digest(1, bytes)
        assertEquals(first, digest(2, bytes.copyOf()))
        assertNotEquals(first, digest(3, bytes.copyOf().also { it[it.lastIndex] = 0 }))
        // Only the plain file can be opened, with its location blanked.
        shadowOf(resolver).registerInputStream(Uri.parse(item(4).uri), bytes.inputStream())
        shadowOf(resolver).registerInputStreamSupplier(OriginalMedia.uri(Uri.parse(item(4).uri), true)) { error("refused") }
        assertNull(Cleanup.digest(resolver, item(4)) {})
    }
}
