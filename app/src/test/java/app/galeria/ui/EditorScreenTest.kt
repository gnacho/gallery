package app.galeria.ui

import android.widget.Magnifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import app.galeria.data.ImageEditState
import app.galeria.data.ImageFilter
import app.galeria.data.MediaItem
import app.galeria.ui.VaultTestSupport.waitUntil
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** The loupe of a stroke copies pixels of a window, which fails at random here and takes the test with it. */
@Implements(Magnifier::class)
class NoMagnifierShadow {
    @Implementation
    fun show(x: Float, y: Float) = Unit

    @Implementation
    fun show(x: Float, y: Float, magnifierX: Float, magnifierY: Float) = Unit
}

/** The editor when the item under it changes, with a save that the test controls. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w724dp-h784dp-xxhdpi", shadows = [ThumbnailShadow::class, NoMagnifierShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<GalleryVisualTestActivity>()

    private val first = photo(1)
    private val second = photo(2)
    private var item by mutableStateOf(first)
    private val saves = CopyOnWriteArrayList<Pair<MediaItem, ImageEditState>>()
    private val release = CountDownLatch(1)
    private var failure: IOException? = null
    private var blocked: MediaItem? = null
    private var saved = 0
    private val savedInBackground = mutableListOf<Throwable?>()

    @After
    fun endSave() = release.countDown()

    @Test
    fun strokesDoNotReachTheNextPhoto() {
        show()
        click("Dibujar")
        drag()
        click("Mosaico")
        drag()
        save()
        assertEquals(1, saves.single().second.drawings.size)
        assertEquals(1, saves.single().second.mosaics.size)

        change()
        save()

        assertEquals(second to ImageEditState(), saves.last())
    }

    @Test
    fun aSaveFinishingAfterTheItemChangedLeavesTheNewEditorAlone() {
        failure = IOException("disk full")
        saveWhileTheItemChanges()

        composeRule.onNodeWithText("disk full").assertDoesNotExist()
        composeRule.onNodeWithText("Guardar copia").assertIsEnabled()
        assertEquals(0, saved)
        save()
        assertEquals(ImageFilter.MONO, saves.last().second.filter)
    }

    @Test
    fun liftingTheFingerAfterTheMagnifierIsShownSavesTheStroke() {
        show()
        click("Dibujar")
        val preview = composeRule.onNodeWithContentDescription("Vista previa editada")
        preview.performTouchInput {
            down(percentOffset(0.3f, 0.3f))
            moveTo(percentOffset(0.5f, 0.5f))
        }
        composeRule.waitForIdle()
        preview.performTouchInput { up() }
        composeRule.waitForIdle()
        save()

        assertEquals(1, saves.single().second.drawings.size)
    }

    @Test
    fun aStrokeSurvivesAPreviewThatArrivesWhileItIsDrawn() {
        show()
        click("Dibujar")
        val preview = composeRule.onNodeWithContentDescription("Vista previa editada")
        preview.performTouchInput {
            down(percentOffset(0.3f, 0.3f))
            moveTo(percentOffset(0.5f, 0.5f))
        }
        click("Monocromo")
        settle()
        preview.performTouchInput {
            moveTo(percentOffset(0.7f, 0.7f))
            up()
        }
        composeRule.waitForIdle()
        save()

        assertEquals(1, saves.single().second.drawings.size)
    }

    @Test
    fun aSaveFinishingAfterTheItemChangedIsStillReported() {
        saveWhileTheItemChanges()

        assertEquals(listOf<Throwable?>(null), savedInBackground)
        assertEquals(0, saved)
    }

    @Test
    fun aSaveFailingAfterTheItemChangedIsStillReported() {
        failure = IOException("disk full")
        saveWhileTheItemChanges()

        assertEquals(listOf<Throwable?>(failure), savedInBackground)
    }

    @Test
    fun aSaveFailingWithoutAMessageIsShownInTheEditor() {
        failure = IOException()
        show()
        click("Guardar copia")

        waitUntil("the message") {
            composeRule.waitForIdle()
            composeRule.onAllNodesWithText("No se pudo guardar la copia").fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Saves the first photo, moves on to the second, edits it and only then lets the save end. */
    private fun saveWhileTheItemChanges() {
        blocked = first
        show()
        click("Guardar copia")
        waitUntil("the save") { saves.size == 1 }
        change()
        click("Monocromo")

        release.countDown()

        waitUntil("the report") {
            composeRule.waitForIdle()
            saved + savedInBackground.size > 0
        }
    }

    private fun show() {
        composeRule.setContent {
            EditorScreen(
                item = item,
                onClose = {},
                onSaved = { saved++ },
                onSavedInBackground = { savedInBackground += it },
                save = { edited, state ->
                    saves += edited to state
                    if (edited == blocked) release.await(10, TimeUnit.SECONDS)
                    if (edited == first) failure?.let { throw it }
                },
            )
        }
        awaitPreview()
    }

    private fun change() {
        composeRule.runOnUiThread { item = second }
        awaitPreview()
    }

    private fun save() {
        val count = saves.size
        click("Guardar copia")
        waitUntil("the save") { saves.size == count + 1 }
    }

    private fun awaitPreview() = waitUntil("the preview") {
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription("Vista previa editada").fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(text: String) {
        composeRule.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
    }

    private fun drag() {
        composeRule.onNodeWithContentDescription("Vista previa editada")
            .performTouchInput { swipe(percentOffset(0.3f, 0.3f), percentOffset(0.7f, 0.7f)) }
        settle()
    }

    /**
     * A change renders the preview again, off the test clock, and nothing tells that it has arrived,
     * so give it time.
     */
    private fun settle() {
        repeat(50) {
            composeRule.waitForIdle()
            Thread.sleep(10)
        }
    }

    private fun photo(id: Long) = MediaItem(id, "content://media/external/images/media/$id", "photo-$id.jpg", "image/jpeg", null)
}
