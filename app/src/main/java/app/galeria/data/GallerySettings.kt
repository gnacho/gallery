package app.galeria.data

import android.content.Context

enum class SortOrder { DATE_DESC, DATE_ASC, NAME_ASC }

/** How big the covers of the albums are, by the columns they take on a narrow screen. A wide one has one more. */
enum class AlbumGrid(val columns: Int) { HUGE(1), LARGE(2), MEDIUM(3), SMALL(4) }

data class GallerySettings(
    val dynamicColor: Boolean = false,
    val showVideos: Boolean = true,
    val slideshowSeconds: Int = 4,
    val sortOrder: SortOrder = SortOrder.DATE_DESC,
    val albumGrid: AlbumGrid = AlbumGrid.LARGE,
    /** The viewer turns with the sensor, also while the system has the rotation locked. */
    val rotateViewer: Boolean = false,
    /** On a wide screen. Without it the bottom bar is there too. */
    val sidePanel: Boolean = true,
    val autoplayVideos: Boolean = false,
    val memories: Boolean = true,
    /** Only its entry in the albums: the vault itself does not know about this. */
    val privateEntry: Boolean = true,
    val hideSmallImages: Boolean = false,
)

class GallerySettingsStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("gallery_settings", Context.MODE_PRIVATE)

    fun load() = GallerySettings(
        dynamicColor = preferences.getBoolean("dynamic_color", false),
        showVideos = preferences.getBoolean("show_videos", true),
        slideshowSeconds = preferences.getInt("slideshow_seconds", 4).coerceIn(2, 15),
        sortOrder = runCatching { SortOrder.valueOf(preferences.getString("sort_order", SortOrder.DATE_DESC.name)!!) }
            .getOrDefault(SortOrder.DATE_DESC),
        albumGrid = AlbumGrid.entries.firstOrNull { it.name == preferences.getString("album_grid", null) } ?: AlbumGrid.LARGE,
        rotateViewer = preferences.getBoolean("rotate_viewer", false),
        sidePanel = preferences.getBoolean("side_panel", true),
        autoplayVideos = preferences.getBoolean("autoplay_videos", false),
        memories = preferences.getBoolean("memories", true),
        privateEntry = preferences.getBoolean("private_entry", true),
        hideSmallImages = preferences.getBoolean("hide_small_images", false),
    )

    fun save(settings: GallerySettings) {
        preferences.edit()
            .putBoolean("dynamic_color", settings.dynamicColor)
            .putBoolean("show_videos", settings.showVideos)
            .putInt("slideshow_seconds", settings.slideshowSeconds.coerceIn(2, 15))
            .putString("sort_order", settings.sortOrder.name)
            .putString("album_grid", settings.albumGrid.name)
            .putBoolean("rotate_viewer", settings.rotateViewer)
            .putBoolean("side_panel", settings.sidePanel)
            .putBoolean("autoplay_videos", settings.autoplayVideos)
            .putBoolean("memories", settings.memories)
            .putBoolean("private_entry", settings.privateEntry)
            .putBoolean("hide_small_images", settings.hideSmallImages)
            .apply()
    }
}
