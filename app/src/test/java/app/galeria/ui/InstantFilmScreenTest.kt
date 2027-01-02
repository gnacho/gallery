package app.galeria.ui

import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import app.galeria.data.InstantFilm
import app.galeria.data.InstantTemplate
import app.galeria.data.MediaItem
import app.galeria.ui.VaultTestSupport.waitUntil
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w656dp-h700dp-xxhdpi", shadows = [ThumbnailShadow::class, NoMagnifierShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InstantFilmScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<GalleryVisualTestActivity>()

    private val items = (1L..2L).map { MediaItem(it, "content://media/external/images/media/$it", "photo-$it.jpg", "image/jpeg", it) }
    private val saved = mutableListOf<Bitmap>()

    @Test
    fun theWrittenTextOutlivesARecreationAndIsSavedAsSeen() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            GalleryTheme(dynamicColor = false, darkTheme = true) {
                InstantFilmScreen(items = items, saving = false, onSave = { saved += it }, onClose = {})
            }
        }
        click("Noche")
        click("Texto")
        composeRule.onNode(hasSetTextAction()).performTextReplacement("Verano")
        restoration.emulateSavedInstanceStateRestore()
        click("Aplicar")
        restoration.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("Quitar texto").assertExists()

        waitUntil("the print") { runCatching { composeRule.onNodeWithText("Guardar").assertIsEnabled() }.isSuccess }
        click("Guardar")

        val photos = InstantFilm.load(composeRule.activity.contentResolver, items)
        assertTrue(saved.single().sameAs(InstantFilm.render(photos, InstantTemplate.NIGHT, text = "Verano")))
    }

    private fun click(text: String) {
        composeRule.onNodeWithText(text).performClick()
        composeRule.waitForIdle()
    }
}
