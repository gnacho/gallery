package app.galeria.ui

import android.provider.MediaStore
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.galeria.data.MediaItem
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w724dp-h784dp-xxhdpi")
class VideoEditorScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<GalleryVisualTestActivity>()

    /** The export never ends here, so the screen stays saving. */
    @Test
    fun backDuringASaveDoesNotLeave() {
        val library = Robolectric.setupContentProvider(ViewerSourceTest.Library::class.java, MediaStore.AUTHORITY)
        library.rows = listOf(ViewerSourceTest.Row(1, video = true))
        var closed = 0
        composeRule.setContent { VideoEditorScreen(item = video, onClose = { closed++ }, onSaved = {}) }
        composeRule.onNodeWithText("Guardar recorte como copia").performClick()
        composeRule.onNodeWithContentDescription("Cerrar editor de vídeo").assertIsNotEnabled()

        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()

        assertEquals(0, closed)
        assertFalse(composeRule.activity.isFinishing)
    }

    private val video = MediaItem(
        1, "content://media/external/video/media/1", "clip.mp4", "video/mp4", null, durationMillis = 10_000,
    )
}
