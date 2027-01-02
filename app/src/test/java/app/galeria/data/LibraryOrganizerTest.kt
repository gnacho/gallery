package app.galeria.data

import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryOrganizerTest {
    @Test
    fun hidesBucketsAndPrivateItemsFromTheNormalTimeline() {
        val visible = MediaItemFactory.from(MediaRecord(id = 1, kind = MediaKind.Image, bucketId = 10))
        val hidden = MediaItemFactory.from(MediaRecord(id = 2, kind = MediaKind.Image, bucketId = 20))
        val private = MediaItemFactory.from(MediaRecord(id = 3, kind = MediaKind.Image, bucketId = 10))
        val organizer = LibraryOrganizer(
            hiddenBuckets = setOf(20),
            privateUris = setOf(private.uri),
        )

        assertEquals(listOf(visible), organizer.visible(listOf(visible, hidden, private)))
    }

    @Test
    fun renamesAndDeletesCustomAlbumsWithoutDeletingTheirMedia() {
        val first = MediaItemFactory.from(MediaRecord(id = 1, kind = MediaKind.Image, bucketId = 10, bucketName = "Camera"))
        val second = MediaItemFactory.from(MediaRecord(id = 2, kind = MediaKind.Image, bucketId = 20, bucketName = "Download"))
        val organizer = LibraryOrganizer().assign(listOf(first, second), "Viajes")

        val renamed = organizer.renameAlbum("Viajes", "Escapadas")
        assertEquals(listOf("Escapadas", "Escapadas"), renamed.withCustomAlbums(listOf(first, second)).map { it.bucketName })

        val deleted = renamed.deleteAlbum("Escapadas")
        assertEquals(emptyMap(), deleted.customAlbums)
        assertEquals(listOf("Camera", "Download"), deleted.withCustomAlbums(listOf(first, second)).map { it.bucketName })
    }

    @Test
    fun assignsItemsToCustomAlbumsWithoutMovingTheirFiles() {
        val first = MediaItemFactory.from(MediaRecord(id = 1, kind = MediaKind.Image, bucketId = 10, bucketName = "Camera"))
        val second = MediaItemFactory.from(MediaRecord(id = 2, kind = MediaKind.Image, bucketId = 20, bucketName = "Download"))
        val organizer = LibraryOrganizer(customAlbums = mapOf(first.uri to "Viajes", second.uri to "Viajes"))

        val albums = AlbumGrouper.group(organizer.withCustomAlbums(listOf(first, second)))

        assertEquals(1, albums.size)
        assertEquals("Viajes", albums.single().name)
        assertEquals(2, albums.single().count)
    }

    @Test
    fun aPinFollowsItsAlbumWhenRenamedAndGoesWhenDeleted() {
        val organizer = LibraryOrganizer(customAlbums = mapOf("uri" to "Viaje"))
            .togglePinned("Viaje".hashCode().toLong())

        val renamed = organizer.renameAlbum("Viaje", "Sierra")

        assertEquals(listOf("Sierra".hashCode().toLong()), renamed.pinnedBuckets)
        assertEquals(emptyList(), renamed.deleteAlbum("Sierra").pinnedBuckets)
    }

    @Test
    fun aRenamedAlbumKeepsItsPlaceAmongThePins() {
        val trip = "Viaje".hashCode().toLong()
        val organizer = LibraryOrganizer(customAlbums = mapOf("uri" to "Viaje"), pinnedBuckets = listOf(1, trip, 2))

        assertEquals(listOf(1L, "Sierra".hashCode().toLong(), 2L), organizer.renameAlbum("Viaje", "Sierra").pinnedBuckets)
    }

    @Test
    fun aNewPinGoesLast() {
        assertEquals(listOf(5L, 1L, 3L), LibraryOrganizer(pinnedBuckets = listOf(5, 1)).togglePinned(3).pinnedBuckets)
    }

    @Test
    fun orderingThePinsLeavesTheOnesThatAreNotOnScreenInTheirPlace() {
        val organizer = LibraryOrganizer(pinnedBuckets = listOf(1, 9, 2, 3), pinsOrdered = false)

        val ordered = organizer.orderPins(listOf(3, 7, 1, 2))

        assertEquals(listOf(3L, 9L, 1L, 2L), ordered.pinnedBuckets)
        assertEquals(true, ordered.pinsOrdered)
    }

    @Test
    fun hiddenAlbumsAreListedButPrivateAndTrashedItemsAreNot() {
        fun item(id: Long, bucket: Long) = MediaItemFactory.from(MediaRecord(id = id, kind = MediaKind.Image, bucketId = bucket))
        val shown = item(1, 10)
        val hidden = item(2, 20)
        val private = item(3, 10)
        val trashed = item(4, 10).copy(isTrashed = true)
        val own = item(5, 10)
        val organizer = LibraryOrganizer(
            hiddenBuckets = setOf(20, "Viaje".hashCode().toLong()),
            privateUris = setOf(private.uri),
            customAlbums = mapOf(own.uri to "Viaje", hidden.uri to "Viaje"),
        )

        val listed = organizer.listed(listOf(shown, hidden, private, trashed, own))

        // An item of a hidden folder is under the folder, which is what hides it.
        assertEquals(
            mapOf(shown.uri to 10L, hidden.uri to 20L, own.uri to "Viaje".hashCode().toLong()),
            listed.associate { it.uri to it.bucketId },
        )
    }
}
