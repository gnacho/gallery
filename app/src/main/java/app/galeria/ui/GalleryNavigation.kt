package app.galeria.ui

import androidx.annotation.StringRes
import app.galeria.R
import app.galeria.data.MediaItem
import app.galeria.data.TimelineGrouper
import app.galeria.data.TimelineSection
import java.time.ZoneId

enum class GalleryDestination(@StringRes val labelRes: Int) {
    Photos(R.string.photos),
    Albums(R.string.albums),
    Create(R.string.create),
    Memories(R.string.memories),
    ;

    /** The entry of the navigation that is marked for this destination. Memories are a part of the albums. */
    val section: GalleryDestination get() = if (this == Memories) Albums else this

    companion object {
        /** What the bottom bar and the side panel offer, in their order. */
        val navigation get() = listOf(Photos, Albums, Create)
    }
}

/** Where a viewer was opened from. It decides which list the viewer pages through, until it is closed. */
sealed interface ViewerSource {
    data object Timeline : ViewerSource
    data object Library : ViewerSource
    data object Searchable : ViewerSource
    data object Favorites : ViewerSource
    data object Trash : ViewerSource
    data object External : ViewerSource
    data object Creations : ViewerSource
    data object MotionPhotos : ViewerSource
    data class Album(val id: Long) : ViewerSource
}

data class ViewerRequest(val item: MediaItem, val source: ViewerSource)

data class GalleryUiState(
    val destination: GalleryDestination,
    val sections: List<TimelineSection> = emptyList(),
    /** The item the viewer was opened with. The one on screen now is known only to the viewer. */
    val viewerItem: MediaItem? = null,
    val viewerSource: ViewerSource = ViewerSource.Timeline,
    val permissionDenied: Boolean = false,
    /** Media another app handed over, shown on top of the library, never in its place. */
    val externalItems: List<MediaItem> = emptyList(),
)

object GalleryNavigation {
    fun initial() = GalleryUiState(GalleryDestination.Photos)

    fun select(state: GalleryUiState, destination: GalleryDestination) = state.copy(destination = destination)

    fun mediaLoaded(state: GalleryUiState, items: List<MediaItem>, zoneId: ZoneId) = state.copy(
        sections = TimelineGrouper.group(items, zoneId),
        permissionDenied = false,
    )

    // Media handed over by another app needs no library permission, so it stays open.
    fun permissionDenied(state: GalleryUiState) = state.copy(
        permissionDenied = true,
        viewerItem = state.viewerItem?.takeIf { state.viewerSource == ViewerSource.External },
    )

    fun openViewer(state: GalleryUiState, item: MediaItem, source: ViewerSource = ViewerSource.Timeline) =
        state.copy(viewerItem = item, viewerSource = source)

    fun openExternal(state: GalleryUiState, items: List<MediaItem>): GalleryUiState {
        val first = items.firstOrNull() ?: return state
        return state.copy(
            // The viewer tells its pages apart by URI, and another app may send the same one twice.
            externalItems = items.distinctBy { it.uri },
            viewerItem = first,
            viewerSource = ViewerSource.External,
        )
    }

    /**
     * What a new read of external items says, by URI: the item as it is now, or null when it is gone. Only
     * items that are still here change, so one taken out meanwhile does not come back.
     */
    fun externalRefreshed(state: GalleryUiState, read: Map<String, MediaItem?>) =
        state.copy(externalItems = state.externalItems.mapNotNull { if (it.uri in read) read[it.uri] else it })

    /** A trashed item is still a row, so reading it again does not take it out: this does. */
    fun externalRemoved(state: GalleryUiState, uri: String) =
        state.copy(externalItems = state.externalItems.filter { it.uri != uri })

    fun closeViewer(state: GalleryUiState) = state.copy(viewerItem = null, externalItems = emptyList())
}
