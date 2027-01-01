package app.galeria.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class GalleryNavigationTest {
    @Test
    fun startsOnPhotos() {
        assertEquals(GalleryDestination.Photos, GalleryNavigation.initial().destination)
    }

    @Test
    fun offersPhotosAlbumsAndCreate() {
        assertEquals(
            listOf(GalleryDestination.Photos, GalleryDestination.Albums, GalleryDestination.Create),
            GalleryDestination.navigation,
        )
    }

    @Test
    fun memoriesBelongToTheAlbums() {
        assertEquals(GalleryDestination.Albums, GalleryDestination.Memories.section)
    }

    @Test
    fun selectsAnotherDestination() {
        val state = GalleryNavigation.select(GalleryNavigation.initial(), GalleryDestination.Albums)

        assertEquals(GalleryDestination.Albums, state.destination)
    }
}
