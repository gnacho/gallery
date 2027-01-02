package app.galeria.data

import android.content.Context
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GallerySettingsStoreTest {
    @Test
    fun restoresAppearanceAndPlaybackPreferences() {
        val context = RuntimeEnvironment.getApplication()
        val expected = GallerySettings(dynamicColor = false, showVideos = false, slideshowSeconds = 8, albumGrid = AlbumGrid.SMALL)

        GallerySettingsStore(context).save(expected)

        assertEquals(expected, GallerySettingsStore(context).load())
    }

    @Test
    fun eachOptionIsKeptOnItsOwn() {
        val context = RuntimeEnvironment.getApplication()
        val defaults = GallerySettings()
        listOf(
            defaults.copy(rotateViewer = true),
            defaults.copy(sidePanel = false),
            defaults.copy(autoplayVideos = true),
            defaults.copy(memories = false),
            defaults.copy(privateEntry = false),
            defaults.copy(hideSmallImages = true),
            defaults,
        ).forEach { expected ->
            GallerySettingsStore(context).save(expected)

            assertEquals(expected, GallerySettingsStore(context).load())
        }
    }

    @Test
    fun anUpdateKeepsWhatWasChosenAndChangesNothingElse() {
        val context = RuntimeEnvironment.getApplication()
        // What the version before these options saved.
        context.getSharedPreferences("gallery_settings", Context.MODE_PRIVATE).edit().clear()
            .putBoolean("dynamic_color", true)
            .putBoolean("show_videos", false)
            .putInt("slideshow_seconds", 9)
            .putString("sort_order", "NAME_ASC")
            .putString("album_grid", "SMALL")
            .commit()

        assertEquals(
            GallerySettings(
                dynamicColor = true, showVideos = false, slideshowSeconds = 9, sortOrder = SortOrder.NAME_ASC, albumGrid = AlbumGrid.SMALL,
                rotateViewer = false, sidePanel = true, autoplayVideos = false, memories = true, privateEntry = true, hideSmallImages = false,
            ),
            GallerySettingsStore(context).load(),
        )
    }
}
