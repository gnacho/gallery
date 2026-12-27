package app.galeria.ui

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.CancellationSignal
import android.os.Looper
import android.provider.MediaStore
import android.util.Size
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import app.galeria.GalleryViewModel
import app.galeria.MainActivity
import app.galeria.ui.VaultTestSupport.waitUntil
import app.galeria.ui.ViewerSourceTest.Row
import java.io.FileNotFoundException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowContentResolver

/** Robolectric cannot decode a thumbnail from a provider, and without one the editor offers no drawing or saving. */
@Implements(ContentResolver::class)
class ThumbnailShadow : ShadowContentResolver() {
    @Implementation
    fun loadThumbnail(uri: Uri, size: Size, signal: CancellationSignal?): Bitmap =
        Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
}

/** A second edit request of another app, through the Activity that receives it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w724dp-h784dp-xxhdpi", shadows = [ThumbnailShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorItemChangeTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var library: ViewerSourceTest.Library
    private lateinit var controller: ActivityController<MainActivity>
    private val model get() = ViewModelProvider(controller.get())[GalleryViewModel::class.java]

    @Before
    fun setUp() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.ACCESS_MEDIA_LOCATION,
        )
        library = Robolectric.setupContentProvider(ViewerSourceTest.Library::class.java, MediaStore.AUTHORITY)
        library.rows = listOf(Row(1), Row(2))
    }

    @Test
    fun aSecondEditIntentOpensACleanEditor() {
        edit(1)
        click("Monocromo")
        brightness().performSemanticsAction(SemanticsActions.SetProgress) { it(40f) }
        click("Recortar")
        composeRule.onNodeWithText("Recorte 1").assertExists()
        click("Texto")
        composeRule.onNode(hasSetTextAction()).performTextReplacement("Hola")
        click("Cancelar")
        click("Dibujar")
        composeRule.onNodeWithText("Arrastra para dibujar en rojo").assertExists()
        click("Marca")
        composeRule.onNode(hasSetTextAction()).performTextReplacement("Mía")

        another(2)

        composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
        composeRule.onNodeWithText("Original").assertIsSelected()
        assertEquals(0f, brightness().fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current)
        composeRule.onNodeWithText("Recortar").assertExists()
        composeRule.onNodeWithText("Arrastra para dibujar en rojo").assertDoesNotExist()
        click("Texto")
        composeRule.onNodeWithText("Hola").assertDoesNotExist()
        click("Cancelar")
        click("Marca")
        composeRule.onNodeWithText("Mía").assertDoesNotExist()
    }

    /** The real save cannot decode here, so only its failure can be seen through the gallery. */
    @Test
    fun aSaveThatFailsAfterAnotherIntentIsShownOverTheNewEditor() {
        edit(1)
        val opening = CountDownLatch(1)
        val release = CountDownLatch(1)
        library.onOpenFile = {
            opening.countDown()
            release.await(10, TimeUnit.SECONDS)
            throw FileNotFoundException("disk gone")
        }
        click("Guardar copia")
        waitUntil("the save") { opening.count == 0L }

        another(2)
        release.countDown()

        waitUntil("the message") {
            composeRule.waitForIdle()
            composeRule.onAllNodesWithText("disk gone", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        // The notice of the gallery, not the error line that the new editor would show for its own save.
        composeRule.onNodeWithText("Cerrar").assertExists()
        assertNotNull(model.requestedEditor)
        composeRule.onNodeWithContentDescription("Cerrar editor").assertExists()
    }

    @Test
    fun aSaveEndingBeforeTheNextPhotoIsComposedDoesNotDismissIt() {
        library.locate()
        edit(1)

        saveEndsBeforeTheNextPhotoIsComposed()

        awaitText("Copia editada guardada")
        assertEquals(2L, model.requestedEditor?.id)
        composeRule.onNodeWithContentDescription("Cerrar editor").assertExists()
    }

    @Test
    fun aSaveFailingBeforeTheNextPhotoIsComposedIsShown() {
        edit(1)

        saveEndsBeforeTheNextPhotoIsComposed(FileNotFoundException("disk gone"))

        awaitText("disk gone")
        assertEquals(2L, model.requestedEditor?.id)
    }

    /** One frame later the gallery already holds the second photo, and the first editor is still there. */
    @Test
    fun aSaveEndingOneFrameAfterTheRequestDoesNotDismissTheNextPhoto() {
        library.locate()
        edit(1)

        saveEndsBeforeTheNextPhotoIsComposed(frames = 1)

        awaitText("Copia editada guardada")
        assertEquals(2L, model.requestedEditor?.id)
        composeRule.onNodeWithContentDescription("Cerrar editor").assertExists()
    }

    @Test
    fun aLateFailureWithoutAMessageIsShown() {
        edit(1)
        val release = blockSave(FileNotFoundException())

        another(2)
        release.countDown()

        awaitText("No se pudo guardar la copia")
    }

    @Test
    fun backDuringASaveKeepsTheEditorAndTheSaveIsReported() {
        library.locate()
        edit(1)
        val release = blockSave()

        composeRule.runOnUiThread { controller.get().onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Cerrar editor").assertExists()
        assertFalse(controller.get().isFinishing)
        release.countDown()

        awaitText("Copia editada guardada")
    }

    /** Starts a save that stays reading the photo until the returned latch opens. */
    private fun blockSave(failure: Exception? = null): CountDownLatch {
        val opening = CountDownLatch(1)
        val release = CountDownLatch(1)
        library.onOpenFile = {
            library.onOpenFile = null
            opening.countDown()
            release.await(10, TimeUnit.SECONDS)
            failure?.let { throw it }
        }
        click("Guardar copia")
        waitUntil("the save") { opening.count == 0L }
        return release
    }

    @Test
    fun closingTheFirstPhotoWhileTheNextIsBeingPutInItsPlaceKeepsTheRequest() {
        edit(1)

        composeRule.mainClock.autoAdvance = false
        controller.newIntent(intent(2))
        waitUntil("the request") { model.requestedEditor?.id == 2L }
        composeRule.onNodeWithContentDescription("Cerrar editor").performClick()
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()

        assertEquals(2L, model.requestedEditor?.id)
        composeRule.onNodeWithContentDescription("Cerrar editor").assertExists()
    }

    /** The second photo is already requested, but no frame has put it in the editor. */
    private fun saveEndsBeforeTheNextPhotoIsComposed(failure: Exception? = null, frames: Int = 0) {
        val release = blockSave(failure)
        composeRule.mainClock.autoAdvance = false
        controller.newIntent(intent(2))
        waitUntil("the request") { model.requestedEditor?.id == 2L }
        repeat(frames) { composeRule.mainClock.advanceTimeByFrame() }
        release.countDown()
        repeat(100) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        composeRule.mainClock.autoAdvance = true
    }

    private fun awaitText(text: String) = waitUntil(text) {
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun brightness() = composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).onFirst()

    /** Through semantics: the toolbar scrolls both ways, and a gesture misses what is scrolled away. */
    private fun click(text: String) {
        composeRule.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
    }

    private fun intent(id: Long) = Intent(Intent.ACTION_EDIT).setDataAndType(
        ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
        "image/jpeg",
    )

    private fun edit(id: Long) {
        controller = Robolectric.buildActivity(MainActivity::class.java, intent(id)).setup()
        awaitEditor(id)
    }

    private fun another(id: Long) {
        controller.newIntent(intent(id))
        awaitEditor(id)
    }

    private fun awaitEditor(id: Long) {
        waitUntil("the editor") { model.requestedEditor?.id == id && !model.isLoading }
        waitUntil("the preview") {
            composeRule.waitForIdle()
            composeRule.onAllNodesWithContentDescription("Vista previa editada").fetchSemanticsNodes().isNotEmpty()
        }
    }
}
