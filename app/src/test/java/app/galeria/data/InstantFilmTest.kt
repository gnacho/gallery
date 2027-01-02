package app.galeria.data

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InstantFilmTest {
    private val colors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW, Color.CYAN)

    @Test
    fun everyTemplateShowsEachOfItsPhotos() {
        for (template in InstantTemplate.entries) {
            for (count in template.photos) {
                val photos = List(count) { photo(colors[it % colors.size]) }

                val print = InstantFilm.render(photos, template, width = WIDTH)

                assertEquals(WIDTH, print.width)
                val seen = pixels(print).toSet()
                photos.indices.forEach { assertTrue(colors[it % colors.size] in seen, "$template, $count photos, photo $it") }
                // The paper is seen around them.
                assertTrue(template.paper in seen, "$template, $count photos")
            }
        }
    }

    @Test
    fun aSinglePrintKeepsTheMiddleOfThePhotoAndRoomToWrite() {
        // Red in the middle, with blue sides that a square leaves out.
        val wide = photo(Color.BLUE, 400, 100).apply {
            for (x in 150 until 250) for (y in 0 until height) setPixel(x, y, Color.RED)
        }

        val print = InstantFilm.render(listOf(wide), InstantTemplate.CLASSIC, width = WIDTH)

        assertTrue(print.height > print.width)
        assertEquals(Color.RED, print.getPixel(WIDTH / 2, WIDTH / 2))
        assertTrue(Color.BLUE !in pixels(print))
        assertEquals(InstantTemplate.CLASSIC.paper, print.getPixel(WIDTH / 2, print.height - 4))
    }

    @Test
    fun datesAndTextAreWrittenOnlyWhenGiven() {
        for (template in InstantTemplate.entries) {
            for (count in 1..2) {
                val photos = List(count) { photo(colors[it]) }
                val plain = InstantFilm.render(photos, template, width = WIDTH)
                val dated = InstantFilm.render(photos, template, dates = List(count) { "2 ene 2027" }, width = WIDTH)
                val named = InstantFilm.render(photos, template, text = "Playa", width = WIDTH)
                val both = InstantFilm.render(photos, template, List(count) { "2 ene 2027" }, "Playa", WIDTH)

                assertEquals(4, listOf(plain, dated, named, both).map { pixels(it).toList() }.toSet().size, "$template, $count photos")
            }
        }
    }

    @Test
    fun aLongTextStaysInsideThePaper() {
        val print = InstantFilm.render(listOf(photo(Color.RED)), InstantTemplate.CLASSIC, text = "Una tarde larguísima ".repeat(5), width = WIDTH)

        for (y in 0 until print.height) {
            assertEquals(InstantTemplate.CLASSIC.paper, print.getPixel(1, y))
            assertEquals(InstantTemplate.CLASSIC.paper, print.getPixel(WIDTH - 2, y))
        }
        assertNotEquals(1, (0 until WIDTH).map { print.getPixel(it, print.height - WIDTH / 10) }.toSet().size)
    }

    @Test
    fun aStripTakesFourPhotosAtMost() {
        assertFailsWith<IllegalArgumentException> {
            InstantFilm.render(List(5) { photo(Color.RED) }, InstantTemplate.STRIP, width = WIDTH)
        }
    }

    private fun photo(color: Int, width: Int = 120, height: Int = 90) =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun pixels(bitmap: Bitmap) =
        IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }

    private companion object {
        const val WIDTH = 400
    }
}
