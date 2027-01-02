package app.galeria.data

import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaSearchTest {
    private val items = listOf(
        MediaItem(1, "content://media/1", "Puesta de sol.jpg", "image/jpeg", 1_704_067_200_000, bucketName = "Cámara"),
        MediaItem(2, "content://media/2", "clip.mp4", "video/mp4", 1_704_067_200_000, bucketName = "Playa"),
        MediaItem(3, "content://media/3", "documento.webp", "image/webp", null, bucketName = "Descargas"),
    )

    @Test
    fun matchesLocalNotesWithoutChangingResultOrder() {
        val notes = mapOf(
            "content://media/3" to "Factura del hotel en Córdoba, viaje de trabajo",
            "content://media/1" to "Viaje en familia",
        )
        assertEquals(listOf(3L), MediaSearch.filter(items, "cordoba", notes = notes).map { it.id })
        assertEquals(listOf(3L), MediaSearch.filter(items, "viaje hotel", notes = notes).map { it.id })
        assertEquals(listOf(1L, 3L), MediaSearch.filter(items, "viaje", notes = notes).map { it.id })
        assertEquals(listOf(1L, 2L, 3L), MediaSearch.filter(items, "", notes = notes).map { it.id })
    }

    @Test
    fun normalizesAccentsAndMatchesNamesAlbumsMimeTypesAndYears() {
        assertEquals(listOf(1L), MediaSearch.filter(items, "  PUESTA ").map { it.id })
        assertEquals(listOf(2L), MediaSearch.filter(items, "playa").map { it.id })
        assertEquals(listOf(2L), MediaSearch.filter(items, "video/mp4").map { it.id })
        assertEquals(listOf(1L, 2L), MediaSearch.filter(items, "2024").map { it.id })
        assertEquals(items, MediaSearch.filter(items, "   "))
    }

    @Test
    fun findsPeopleByName() {
        val people = mapOf("Lucía" to setOf("content://media/2", "content://media/3"), "Ana" to setOf("content://media/3"))

        val index = MediaSearch.index(items, ZoneOffset.UTC, people = people)

        assertEquals(listOf(2L, 3L), index.find("lucia").map { it.id })
        assertEquals(listOf(3L), index.find("ana lucía").map { it.id })
        assertEquals(listOf(2L), index.find("lucía playa").map { it.id })
        assertEquals(emptyList<Long>(), index.find("lucía cámara").map { it.id })
    }

    @Test
    fun findsTownsInTheLanguageOfTheAppAndInTheirOwn() {
        val towns = MediaSearch.towns(
            listOf(
                LocationCluster(51.5, -0.1, listOf(items[0]), Place(1, "Londres", "London")),
                LocationCluster(37.9, -4.8, listOf(items[2]), Place(2, "Córdoba")),
                LocationCluster(0.0, 0.0, listOf(items[1])),
            ),
        )
        val index = MediaSearch.index(items, ZoneOffset.UTC)

        assertEquals(listOf(1L), index.find("londres", towns).map { it.id })
        assertEquals(listOf(1L), index.find("london 2024", towns).map { it.id })
        assertEquals(listOf(3L), index.find("cordoba", towns).map { it.id })
        assertEquals(emptyList<Long>(), index.find("londres playa", towns).map { it.id })
        assertEquals(emptyList<Long>(), index.find("londres").map { it.id })
    }

    @Test
    fun findsDatesAsTheyAreWritten() {
        // January 1st, 2024.
        val spanish = MediaSearch.index(items, ZoneOffset.UTC, locale = Locale.forLanguageTag("es-ES"))
        for (query in listOf("enero", "1 de enero", "enero 2024", "ENERO de 2024", "1/1/2024", "01/01/2024", "2024-01-01")) {
            assertEquals(query, listOf(1L, 2L), spanish.find(query).map { it.id })
        }
        assertEquals(emptyList<Long>(), spanish.find("febrero").map { it.id })

        val english = MediaSearch.index(items, ZoneOffset.UTC, locale = Locale.US)
        assertEquals(listOf(1L, 2L), english.find("January 1, 2024").map { it.id })
    }
}
