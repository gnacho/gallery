package app.galeria.ui

import app.galeria.data.MediaItem
import app.galeria.data.MediaLocation
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals

class AlbumSectionsTest {
    private val today = LocalDate.of(2027, 1, 2)
    private val old = item(1, LocalDate.of(2024, 1, 2))
    private val collage = item(2, LocalDate.of(2026, 6, 1)).copy(displayName = "Collage_1.jpg", bucketName = "Galeria")
    private val hidden = item(3, LocalDate.of(2023, 1, 2))
    private val raw = listOf(old, collage, hidden)

    @Test
    fun withNothingRealThereAreNoSections() {
        val plain = listOf(item(9, LocalDate.of(2026, 6, 1)))

        assertEquals(AlbumSections(), AlbumSections.of(plain, plain, emptyMap(), emptyList(), today, ZoneOffset.UTC))
    }

    @Test
    fun whatTheLibraryDoesNotShowIsNotInTheSections() {
        val people = mapOf("Ana" to setOf(old.uri, hidden.uri), "Luis" to setOf(hidden.uri))
        val locations = raw.map { MediaLocation(it, 40.4, -3.7) }
        // In an own album it is still a creation.
        val shown = listOf(old, collage.copy(bucketId = 5, bucketName = "Mine"))

        val sections = AlbumSections.of(shown, raw, people, locations, today, ZoneOffset.UTC)

        assertEquals(listOf(2024), sections.memories.map { it.year })
        assertEquals(mapOf("Ana" to listOf(old)), sections.people.associate { it.name to it.items })
        assertEquals(listOf(shown), sections.places.map { it.items })
        assertEquals(listOf(shown[1]), sections.creations)
    }

    @Test
    fun memoriesAreNotWorkedOutWhenTheyAreOff() {
        val sections = AlbumSections.of(raw, raw, emptyMap(), emptyList(), today, ZoneOffset.UTC, withMemories = false)

        assertEquals(emptyList(), sections.memories)
        assertEquals(listOf(collage), sections.creations)
    }

    @Test
    fun placesAreTownsAndNotCorners() {
        val locations = listOf(
            MediaLocation(old, 40.41, -3.70), MediaLocation(collage, 40.43, -3.69), MediaLocation(hidden, 41.38, 2.17),
        )

        val places = AlbumSections.of(raw, raw, emptyMap(), locations, today, ZoneOffset.UTC).places

        assertEquals(listOf(2, 1), places.map { it.items.size })
    }

    private fun item(id: Long, date: LocalDate) = MediaItem(
        id = id, uri = "content://media/$id", displayName = "photo-$id.jpg", mimeType = "image/jpeg",
        dateTakenMillis = date.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), bucketId = 1, bucketName = "Camera",
    )
}
