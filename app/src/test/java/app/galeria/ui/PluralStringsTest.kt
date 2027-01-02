package app.galeria.ui

import app.galeria.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PluralStringsTest {
    private fun text(id: Int, count: Int, vararg extra: Any): String =
        RuntimeEnvironment.getApplication().resources.getQuantityString(id, count, count, *extra)

    private fun assertForms(id: Int, one: String, other: String, vararg extra: Any) {
        assertEquals(one, text(id, 1, *extra))
        assertEquals(other, text(id, 2, *extra))
    }

    @Test
    @Config(qualifiers = "es")
    fun spanishCountsAgreeWithTheNumber() {
        assertForms(R.plurals.album_items, "1 elemento", "2 elementos")
        assertForms(R.plurals.located_count, "1 con ubicación", "2 con ubicación")
        // Spanish formats coordinates with a decimal comma.
        assertForms(
            R.plurals.cluster_near,
            "1 elemento cerca de 1,5000, -2,2500",
            "2 elementos cerca de 1,5000, -2,2500",
            1.5,
            -2.25,
        )
        assertForms(R.plurals.faces_count, "1 cara", "2 caras")
        assertForms(R.plurals.slideshow_seconds, "1 segundo por foto", "2 segundos por foto")
        assertForms(R.plurals.images_count, "1 foto", "2 fotos")
        assertForms(R.plurals.videos_count, "1 vídeo", "2 vídeos")
        assertForms(R.plurals.favorites_count, "1 favorito", "2 favoritos")
        assertForms(R.plurals.months_count, "1 mes", "2 meses")
        assertForms(R.plurals.days_remaining, "Queda 1 día", "Quedan 2 días")
        assertForms(R.plurals.moved_to_album, "1 elemento movido a Viajes", "2 elementos movidos a Viajes", "Viajes")
        assertEquals("0 elementos", text(R.plurals.album_items, 0))
        // No "many" item is declared, so large round numbers must fall back to "other".
        assertEquals("1000000 elementos", text(R.plurals.album_items, 1_000_000))
    }

    @Test
    @Config(qualifiers = "en")
    fun englishCountsAgreeWithTheNumber() {
        assertForms(R.plurals.album_items, "1 item", "2 items")
        assertForms(R.plurals.located_count, "1 with location", "2 with location")
        assertForms(
            R.plurals.cluster_near,
            "1 item near 1.5000, -2.2500",
            "2 items near 1.5000, -2.2500",
            1.5,
            -2.25,
        )
        assertForms(R.plurals.faces_count, "1 face", "2 faces")
        assertForms(R.plurals.slideshow_seconds, "1 second per photo", "2 seconds per photo")
        assertForms(R.plurals.images_count, "1 photo", "2 photos")
        assertForms(R.plurals.videos_count, "1 video", "2 videos")
        assertForms(R.plurals.favorites_count, "1 favorite", "2 favorites")
        assertForms(R.plurals.months_count, "1 month", "2 months")
        assertForms(R.plurals.days_remaining, "1 day left", "2 days left")
        assertForms(R.plurals.moved_to_album, "1 item moved to Viajes", "2 items moved to Viajes", "Viajes")
        assertEquals("0 items", text(R.plurals.album_items, 0))
    }
}
