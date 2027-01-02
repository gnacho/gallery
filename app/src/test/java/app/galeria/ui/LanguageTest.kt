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
class LanguageTest {
    private fun assertLanguage(name: String, settings: String, items: String) {
        val resources = RuntimeEnvironment.getApplication().resources
        assertEquals(name, resources.getString(R.string.app_name))
        assertEquals(settings, resources.getString(R.string.settings))
        assertEquals(items, resources.getQuantityString(R.plurals.album_items, 2, 2))
    }

    @Test
    @Config(qualifiers = "es-rES")
    fun spanishFromSpainIsSpanish() = assertLanguage("Galería", "Ajustes", "2 elementos")

    @Test
    @Config(qualifiers = "es-rMX")
    fun spanishFromElsewhereIsSpanish() = assertLanguage("Galería", "Ajustes", "2 elementos")

    @Test
    @Config(qualifiers = "en-rUS")
    fun englishIsEnglish() = assertLanguage("Gallery", "Settings", "2 items")

    @Test
    @Config(qualifiers = "fr-rFR")
    fun aLanguageWithoutTranslationIsEnglish() = assertLanguage("Gallery", "Settings", "2 items")
}
