package app.galeria.data

import kotlin.test.assertEquals
import org.junit.Test

class LibraryOrganizerShownTest {
    private val items = listOf(
        MediaItem(1, "content://m/1", "a.jpg", "image/jpeg", 1L, bucketId = 10, bucketName = "Camera"),
        MediaItem(2, "content://m/2", "b.jpg", "image/jpeg", 2L, bucketId = 20, bucketName = "Other"),
    )

    @Test
    fun aHiddenOwnAlbumIsNotShown() {
        val organizer = LibraryOrganizer(customAlbums = mapOf("content://m/1" to "Mine"), hiddenBuckets = setOf("Mine".hashCode().toLong()))

        assertEquals(listOf(2L), organizer.shown(items).map { it.id })
    }

    @Test
    fun anItemOfAHiddenFolderStaysHidden() {
        val organizer = LibraryOrganizer(customAlbums = mapOf("content://m/1" to "Mine"), hiddenBuckets = setOf(10L))

        assertEquals(listOf(2L), organizer.shown(items).map { it.id })
    }

    @Test
    fun movedItemsLeaveTheirOwnAlbum() {
        val organizer = LibraryOrganizer(customAlbums = mapOf("content://m/1" to "Mine", "content://m/2" to "Mine"))

        assertEquals(mapOf("content://m/2" to "Mine"), organizer.unassign(items.take(1)).customAlbums)
    }
}
