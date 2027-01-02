package app.galeria.data

import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** With the real list, so that it also checks the files in the assets. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es")
class PlaceNamesTest {
    private fun at(latitude: Double, longitude: Double) =
        PlaceNames.get(RuntimeEnvironment.getApplication()).nearest(latitude, longitude)?.name

    @Test
    fun namesTownsInSpanish() {
        assertEquals("Sevilla", at(37.3861, -5.9926))
        assertEquals("Lisboa", at(38.7139, -9.1394))
        assertEquals("Londres", at(51.5007, -0.1246))
        assertEquals("San Sebastián", at(43.3183, -1.9812))
        assertEquals("Nueva York", at(40.7128, -74.0060))
    }

    @Test
    @Config(qualifiers = "fr")
    fun namesTownsInTheLanguageOfTheApp() {
        assertEquals("Séville", at(37.3861, -5.9926))
        assertEquals("Lisbonne", at(38.7139, -9.1394))
    }

    @Test
    @Config(qualifiers = "ja")
    fun aLanguageWithoutNamesUsesTheOnesOfTheList() {
        assertEquals("Madrid", at(40.4168, -3.7038))
    }

    @Test
    fun theEdgeOfACityIsNotTheVillageNextToIt() {
        // Barajas airport, and the center of a town beside Madrid.
        assertEquals("Madrid", at(40.4722, -3.6400))
        assertEquals("Getafe", at(40.3057, -3.7329))
    }

    @Test
    fun nothingIsCloseInTheSeaOrOutOfTheWorld() {
        assertNull(at(35.0, -40.0))
        assertNull(at(90.0, 0.0))
        assertNull(at(-90.0, 180.0))
        assertNull(at(Double.NaN, 0.0))
        assertNull(at(120.0, 0.0))
    }

    @Test
    fun photosOfATownGoTogetherAndTheRestByCell() {
        val item = MediaItem(1, "content://media/images/1", "a.jpg", "image/jpeg", 1)
        fun photo(id: Long, latitude: Double, place: Place?) = MediaLocation(item.copy(id = id), latitude, 0.0, place)
        val groups = LocationGrouper.groupByPlace(
            listOf(photo(1, 10.0, Place(1, "A")), photo(2, 10.4, Place(1, "A")), photo(3, 10.0, Place(2, "A")), photo(4, 10.0, null)),
            10,
        )
        assertEquals(listOf(listOf(1L, 2L), listOf(3L), listOf(4L)), groups.map { group -> group.items.map { it.id } })
        assertEquals(listOf("A", "A", null), groups.map { it.place?.name })
    }
}
