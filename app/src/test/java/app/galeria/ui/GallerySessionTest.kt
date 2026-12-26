package app.galeria.ui

import app.galeria.data.MediaItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GallerySessionTest {
    @Test
    fun loadedMediaBuildsTimelineAndViewerKeepsSelectedItemUntilClosed() {
        val item = MediaItem(
            id = 7,
            uri = "content://media/external/images/media/7",
            displayName = "foto.jpg",
            mimeType = "image/jpeg",
            dateTakenMillis = Instant.parse("2026-10-30T10:00:00Z").toEpochMilli(),
            width = 100,
            height = 100,
            sizeBytes = 1000,
            bucketId = 1,
            bucketName = "Camera",
        )
        val zone = ZoneId.of("Europe/Madrid")

        val loaded = GalleryNavigation.mediaLoaded(GalleryNavigation.initial(), listOf(item), zone)
        val opened = GalleryNavigation.openViewer(loaded, item)

        assertEquals(LocalDate.of(2026, 10, 30), loaded.sections.single().date)
        assertEquals(item, opened.viewerItem)
        assertNull(GalleryNavigation.closeViewer(opened).viewerItem)
    }

    @Test
    fun deniedMediaPermissionHasAnExplicitRecoverableState() {
        val denied = GalleryNavigation.permissionDenied(GalleryNavigation.initial())

        assertTrue(denied.permissionDenied)
    }

    // Media that arrives from another app is shown on top of the library and
    // must not take its place.
    @Test
    fun externalMediaOpensOverTheLibraryAndLeavesItUntouched() {
        val zone = ZoneId.of("Europe/Madrid")
        val own = MediaItem(1, "content://media/external/images/media/1", "a.jpg", "image/jpeg", 1_000L)
        val shared = MediaItem(99, "content://com.example.files/doc/9", "b.jpg", "image/jpeg", null)
        val library = GalleryNavigation.mediaLoaded(GalleryNavigation.initial(), listOf(own), zone)

        val opened = GalleryNavigation.openExternal(library, listOf(shared))

        assertEquals(shared, opened.viewerItem)
        assertEquals(listOf(shared), opened.externalItems)
        assertEquals(library.sections, opened.sections)

        val reloaded = GalleryNavigation.mediaLoaded(opened, listOf(own), zone)
        assertEquals(shared, reloaded.viewerItem)

        val closed = GalleryNavigation.closeViewer(reloaded)
        assertNull(closed.viewerItem)
        assertTrue(closed.externalItems.isEmpty())
        assertEquals(listOf(own), closed.sections.flatMap { it.items })
    }

    @Test
    fun deniedPermissionKeepsExternalMediaOpen() {
        val shared = MediaItem(99, "content://com.example.files/doc/9", "b.jpg", "image/jpeg", null)
        val opened = GalleryNavigation.openExternal(GalleryNavigation.initial(), listOf(shared))

        val denied = GalleryNavigation.permissionDenied(opened)

        assertTrue(denied.permissionDenied)
        assertEquals(shared, denied.viewerItem)
    }
}
