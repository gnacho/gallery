package app.galeria.ui

import android.widget.Magnifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import app.galeria.data.CropSpec
import app.galeria.data.FrameStyle
import app.galeria.data.ImageEditState
import app.galeria.data.ImageFilter
import app.galeria.data.MediaItem
import app.galeria.data.StrokeShape
import app.galeria.ui.VaultTestSupport.waitUntil
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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
    private var closed = 0
    private val savedInBackground = mutableListOf<Throwable?>()

    @After
    fun endSave() = release.countDown()

    @Test
    @Config(qualifiers = "es-w320dp-h718dp-xxhdpi")
    fun aSaveButtonWithoutRoomForItsNameLeavesUndoAlone() {
        RuntimeEnvironment.setFontScale(1.6f)
        show()
        composeRule.onNodeWithContentDescription("Guardar").assertIsEnabled()
        assertUndoBeside("Cerrar editor", "Deshacer")
    }

    @Test
    @Config(qualifiers = "es-w320dp-h718dp-xxhdpi")
    fun aSaveButtonWithRoomHasItsName() {
        RuntimeEnvironment.setFontScale(1.15f)
        show()
        composeRule.onNodeWithText("Guardar").assertIsEnabled()
        assertUndoBeside("Cerrar editor", "Deshacer")
    }

    /** Only the empty margin of the icon may go under the back button. */
    private fun assertUndoBeside(back: String, undo: String) {
        val end = composeRule.onNodeWithContentDescription(back).getUnclippedBoundsInRoot().right
        val start = composeRule.onNodeWithContentDescription(undo).getUnclippedBoundsInRoot().left
        assertTrue(start + 12.dp >= end, "Undo starts at $start and the back button ends at $end")
    }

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
        composeRule.onNodeWithText("Guardar").assertIsEnabled()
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
        // The preview with the first stroke is still on its way when the second one starts.
        preview.performTouchInput {
            swipe(percentOffset(0.3f, 0.7f), percentOffset(0.7f, 0.7f))
            down(percentOffset(0.3f, 0.3f))
            moveTo(percentOffset(0.5f, 0.5f))
        }
        settle()
        preview.performTouchInput {
            moveTo(percentOffset(0.7f, 0.7f))
            up()
        }
        composeRule.waitForIdle()
        save()

        assertEquals(2, saves.single().second.drawings.size)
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
        click("Guardar")

        waitUntil("the message") {
            composeRule.waitForIdle()
            composeRule.onAllNodesWithText("No se pudo guardar la copia").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun leavingAsksOnlyWhenThereAreChanges() {
        show()
        composeRule.onNodeWithContentDescription("Cerrar editor").performClick()
        composeRule.waitForIdle()
        assertEquals(1, closed)

        click("Filtros")
        click("Sepia")
        composeRule.onNodeWithContentDescription("Cerrar editor").performClick()
        composeRule.onNodeWithText("¿Descartar cambios?").assertExists()
        click("Cancelar")
        assertEquals(1, closed)

        composeRule.onNodeWithContentDescription("Cerrar editor").performClick()
        click("Descartar")
        assertEquals(2, closed)
    }

    @Test
    fun theEditTheToolAndTheDialogSurviveARecreation() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent { Editor() }
        awaitPreview()
        click("Dibujar")
        drag()
        click("Filtros")
        click("Sepia")
        click("Recortar")
        click("1:1")
        composeRule.onNodeWithContentDescription("Cerrar editor").performClick()

        restoration.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("¿Descartar cambios?").assertExists()
        click("Cancelar")
        composeRule.onNodeWithText("1:1").assertIsSelected()
        waitUntil("the crop") {
            composeRule.waitForIdle()
            composeRule.onAllNodesWithContentDescription("Borde superior").fetchSemanticsNodes().isNotEmpty()
        }
        save()
        val state = saves.single().second
        assertEquals(1, state.drawings.size)
        assertEquals(ImageFilter.SEPIA, state.filter)
        assertEquals(CropSpec(0.125f, 0f, 0.875f, 1f), state.crop)
    }

    @Test
    fun anAdjustmentGoesBackToZeroWithItsButton() {
        show()
        click("Sombras")
        slide("Sombras", 40f)
        save()
        assertEquals(40f, saves.last().second.shadows)

        awaitEnabledSave()
        composeRule.onNodeWithContentDescription("Restablecer: Sombras").performClick()
        save()
        assertEquals(ImageEditState(), saves.last().second)
    }

    @Test
    fun aCornerAndAScreenReaderResizeTheCrop() {
        show()
        click("Recortar")
        waitUntil("the crop") {
            composeRule.waitForIdle()
            composeRule.onAllNodesWithContentDescription("Borde superior").fetchSemanticsNodes().isNotEmpty()
        }
        val corner = composeRule.onNodeWithContentDescription("Esquina superior izquierda").fetchSemanticsNode()
        val center = corner.boundsInRoot.center
        composeRule.onRoot().performTouchInput { swipe(center, center + Offset(300f, 300f)) }
        composeRule.waitForIdle()
        save()
        val dragged = requireNotNull(saves.last().second.crop)
        assertTrue(dragged.left > 0.05f && dragged.top > 0.05f, "$dragged")
        assertEquals(1f, dragged.right, 0.001f)
        assertEquals(1f, dragged.bottom, 0.001f)

        awaitEnabledSave()
        composeRule.runOnUiThread {
            composeRule.onNodeWithContentDescription("Borde derecho").fetchSemanticsNode()
                .config[SemanticsActions.CustomActions].first { it.label == "Reducir recorte" }.action()
        }
        save()
        assertEquals(1f - (dragged.right - dragged.left) * 0.05f, requireNotNull(saves.last().second.crop).right, 0.001f)
    }

    @Test
    fun undoAndRedoGoOverEveryTool() {
        show()
        composeRule.onNodeWithContentDescription("Deshacer").assertIsNotEnabled()
        click("Dibujar")
        drag()
        click("Filtros")
        click("Sepia")
        click("Ajustar")
        slide("Brillo", 30f)
        press("Deshacer")
        press("Deshacer")
        save()
        assertEquals(ImageFilter.ORIGINAL to 1, saves.last().second.run { filter to drawings.size })

        awaitEnabledSave()
        press("Rehacer")
        press("Rehacer")
        composeRule.onNodeWithContentDescription("Rehacer").assertIsNotEnabled()
        save()
        assertEquals(ImageFilter.SEPIA to 30f, saves.last().second.run { filter to brightness })

        awaitEnabledSave()
        click("Restablecer")
        press("Deshacer")
        save()
        assertEquals(ImageFilter.SEPIA, saves.last().second.filter)
    }

    @Test
    fun aShapeWithItsColorAndTheEraserSurviveARecreation() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent { Editor() }
        awaitPreview()
        click("Dibujar")
        press("Flecha")
        click("Color")
        press("Azul")
        drag()
        click("Goma")

        restoration.emulateSavedInstanceStateRestore()
        awaitPreview()

        composeRule.onNodeWithText("Goma").assertIsSelected()
        drag()
        click("Formas")
        composeRule.onNodeWithContentDescription("Flecha").assertIsSelected()
        press("Deshacer")
        press("Rehacer")
        save()
        val (arrow, eraser) = saves.single().second.drawings
        assertEquals(StrokeShape.ARROW to EditorColor.BLUE.argb, arrow.shape to arrow.color)
        assertTrue(eraser.eraser && !arrow.eraser)
    }

    @Test
    fun aTextIsAddedMovedChangedAndDeleted() {
        show()
        click("Texto")
        click("Añadir texto")
        composeRule.onNode(hasSetTextAction()).performTextReplacement("Hola")
        click("Añadir")
        press("Amarillo")
        composeRule.onNodeWithContentDescription("Vista previa editada")
            .performTouchInput { swipe(center, center + Offset(width * 0.2f, 0f)) }
        settle()
        click("Editar")
        composeRule.onNode(hasSetTextAction()).performTextReplacement("Adiós")
        click("Aplicar")
        save()
        val text = saves.last().second.texts.single()
        assertEquals("Adiós" to EditorColor.YELLOW.argb, text.text to text.color)
        assertTrue(text.x > 0.6f && abs(text.y - 0.5f) < 0.02f, "$text")

        awaitEnabledSave()
        composeRule.runOnUiThread {
            composeRule.onNodeWithContentDescription("Adiós").fetchSemanticsNode()
                .config[SemanticsActions.CustomActions].first { it.label == "Mover hacia arriba" }.action()
        }
        composeRule.waitForIdle()
        save()
        assertTrue(saves.last().second.texts.single().y < text.y)

        awaitEnabledSave()
        click("Borrar")
        save()
        assertEquals(emptyList(), saves.last().second.texts)
    }

    @Test
    fun twoFingersScaleAndTurnASticker() {
        show()
        click("Pegatina")
        click("⭐")
        composeRule.onNodeWithContentDescription("Vista previa editada").performTouchInput {
            down(0, center - Offset(60f, 0f))
            down(1, center + Offset(60f, 0f))
            for (step in 1..10) {
                moveTo(0, center - Offset(60f - 6f * step, 12f * step))
                moveTo(1, center + Offset(60f - 6f * step, 12f * step))
            }
            up(0)
            up(1)
        }
        settle()
        save()
        val sticker = saves.single().second.texts.single()
        assertTrue(sticker.sticker)
        assertEquals(90f, sticker.rotation, 2f)
        assertEquals(0.5f, sticker.sizeFraction, 0.02f)
        assertEquals(0.5f, sticker.x, 0.02f)
    }

    @Test
    fun aFrameAndABlurAreChosenAndTakenAway() {
        show()
        click("Marco")
        click("Doble")
        click("Desenfoque")
        click("Lineal")
        slide("Intensidad", 80f)
        drag()
        save()
        val state = saves.last().second
        assertEquals(FrameStyle.DOUBLE, state.border?.style)
        val blur = requireNotNull(state.blur)
        assertTrue(blur.linear && blur.x > 0.7f, "$blur")
        assertEquals(0.8f, blur.intensity, 0.001f)

        awaitEnabledSave()
        click("Ninguno")
        click("Marco")
        click("Sin marco")
        save()
        assertEquals(ImageEditState(), saves.last().second)
    }

    private fun press(description: String) {
        composeRule.onNodeWithContentDescription(description).performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
    }

    private fun slide(label: String, value: Float) {
        composeRule.onNode(hasContentDescription(label) and SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
        composeRule.waitForIdle()
    }

    private fun awaitEnabledSave() = waitUntil("the end of the save") {
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Guardar").fetchSemanticsNodes().isNotEmpty()
    }

    /** Saves the first photo, moves on to the second, edits it and only then lets the save end. */
    private fun saveWhileTheItemChanges() {
        blocked = first
        show()
        click("Guardar")
        waitUntil("the save") { saves.size == 1 }
        change()
        click("Filtros")
        click("Monocromo")

        release.countDown()

        waitUntil("the report") {
            composeRule.waitForIdle()
            saved + savedInBackground.size > 0
        }
    }

    private fun show() {
        composeRule.setContent { Editor() }
        awaitPreview()
    }

    @Composable
    private fun Editor() = EditorScreen(
        item = item,
        onClose = { closed++ },
        onSaved = { saved++ },
        onSavedInBackground = { savedInBackground += it },
        save = { edited, state ->
            saves += edited to state
            if (edited == blocked) release.await(10, TimeUnit.SECONDS)
            if (edited == first) failure?.let { throw it }
        },
    )

    private fun change() {
        composeRule.runOnUiThread { item = second }
        awaitPreview()
    }

    private fun save() {
        val count = saves.size
        click("Guardar")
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
