package app.galeria.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GalleryContentFilterTest {
    @Test
    fun hidingVideosOnlyChangesTheTimelineView() {
        val image = item(1, "image/jpeg")
        val video = item(2, "video/mp4")

        val views = GalleryContentFilter.views(listOf(image, video), showVideos = false)

        assertEquals(listOf(image, video), views.library)
        assertEquals(listOf(image), views.timeline)
        assertEquals(listOf(image, video), GalleryContentFilter.views(listOf(image, video), true).timeline)
    }

    @Test
    fun smallImagesOfOtherAppsOnlyLeaveTheTimelineAndOnlyWhenAsked() {
        val photo = image("DCIM/Camera/", 4000, 3000)
        val sticker = image("Pictures/Stickers/", 512, 512)
        val items = listOf(photo, sticker)

        assertEquals(items, GalleryContentFilter.views(items, showVideos = true).timeline)
        val filtered = GalleryContentFilter.views(items, showVideos = true, hideSmallImages = true)
        assertEquals(listOf(photo), filtered.timeline)
        assertEquals(items, filtered.searchable)
        assertEquals(items, filtered.library)
    }

    @Test
    fun smallIsUpToTheLimitOnBothSides() {
        assertSmall(true, image("Download/", 512, 512))
        assertSmall(true, image("Download/", 1, 1))
        assertSmall(false, image("Download/", 513, 512))
        assertSmall(false, image("Download/", 512, 513))
        // A long strip is not an icon.
        assertSmall(false, image("Download/", 100, 2000))
    }

    @Test
    fun theCameraTheScreenshotsAndThisAppAreNeverFiltered() {
        listOf(
            "DCIM/Camera/", "dcim/100MEDIA/", "DCIM/Screenshots/", "Pictures/Screenshots/", "Pictures/screenshots/Browser/", "Pictures/Galeria/",
        ).forEach { assertSmall(false, image(it, 100, 100)) }
        // Only by the whole name of the folder.
        listOf("Pictures/NotScreenshots/", "Pictures/DCIM/", "Download/Galeria/", "/").forEach { assertSmall(true, image(it, 100, 100)) }
    }

    @Test
    fun whatCannotBeToldStays() {
        assertSmall(false, image("Download/", 0, 0))
        assertSmall(false, image("Download/", 100, 0))
        assertSmall(false, image(null, 100, 100))
        assertSmall(false, image("Download/", 100, 100).copy(mimeType = "video/mp4"))
    }

    private fun assertSmall(expected: Boolean, item: MediaItem) =
        assertEquals("$item", expected, GalleryContentFilter.isSmallFromAnotherApp(item))

    private fun image(path: String?, width: Int, height: Int) =
        item(path.hashCode().toLong(), "image/jpeg").copy(width = width, height = height, relativePath = path)

    private fun item(id: Long, mimeType: String) = MediaItem(
        id = id,
        uri = "content://media/$id",
        displayName = "$id",
        mimeType = mimeType,
        dateTakenMillis = id,
        width = 1,
        height = 1,
        sizeBytes = 1,
        bucketId = 1,
        bucketName = "Camera",
        durationMillis = null,
    )
}
