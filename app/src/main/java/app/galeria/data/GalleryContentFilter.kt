package app.galeria.data

data class LibraryViews(
    val library: List<MediaItem>,
    /** What search finds: the small images that [timeline] leaves out are still there for whoever looks for them. */
    val searchable: List<MediaItem>,
    val timeline: List<MediaItem>,
)

object GalleryContentFilter {
    /** The longest side of a small image, in pixels: icons, thumbnails and stickers, which are 512 x 512. */
    const val SMALL_SIDE = 512

    fun views(items: List<MediaItem>, showVideos: Boolean, hideSmallImages: Boolean = false): LibraryViews {
        val searchable = if (showVideos) items else items.filter { !it.mimeType.startsWith("video/") }
        return LibraryViews(
            library = items,
            searchable = searchable,
            timeline = if (hideSmallImages) searchable.filterNot(::isSmallFromAnotherApp) else searchable,
        )
    }

    /** By the folder the image is really in. Without its size or its folder there is no telling, and it stays. */
    fun isSmallFromAnotherApp(item: MediaItem): Boolean {
        val folders = item.relativePath?.lowercase()?.split('/') ?: return false
        return item.mimeType.startsWith("image/") &&
            item.width in 1..SMALL_SIDE && item.height in 1..SMALL_SIDE &&
            // The camera and some screenshots, the rest of the screenshots, and what this app saves.
            folders.first() != "dcim" && "screenshots" !in folders && folders.take(2) != listOf("pictures", "galeria")
    }
}
