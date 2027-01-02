package app.galeria.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import app.galeria.GalleryViewModel
import app.galeria.MainActivity
import app.galeria.PickerActivity
import app.galeria.data.GallerySettings
import app.galeria.data.LibraryOrganizer
import app.galeria.data.LibraryOrganizerStore
import app.galeria.data.MediaItem
import app.galeria.data.PeopleStore
import app.galeria.ui.VaultTestSupport.waitUntil
import app.galeria.ui.ViewerSourceTest.Library
import app.galeria.ui.ViewerSourceTest.Row
import java.util.concurrent.CountDownLatch
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.After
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

/** Create and Search in the whole app, also when folding recreates it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w400dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CreateAndSearchTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var library: Library
    private lateinit var controller: ActivityController<MainActivity>
    private val model get() = ViewModelProvider(controller.get())[GalleryViewModel::class.java]
    private val work get() = ViewModelProvider(controller.get())[CreationWork::class.java]

    private val photos = (1L..3L).map { MediaItem(it, uriOf(it).toString(), "photo-$it.jpg", "image/jpeg", it) }

    @Before
    fun setUp() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.ACCESS_MEDIA_LOCATION,
        )
        library = Robolectric.setupContentProvider(Library::class.java, MediaStore.AUTHORITY)
    }

    /** The settings of one test reach the next one: every model gets the application of the first test. */
    @After
    fun resetSettings() {
        if (::controller.isInitialized) composeRule.runOnUiThread { model.updateSettings(GallerySettings()) }
    }

    @Test
    fun searchTakesTheScreenOutlivesFoldingAndBackReturnsToThePhotos() {
        start(Row(1, album = "Playa"), Row(2, album = "Ciudad"))
        search("playa")
        composeRule.onNodeWithTag("nav_Create").assertDoesNotExist()
        assertShown(1)
        assertHidden(2)

        for (width in listOf("w656dp", "w400dp")) {
            fold(width)

            composeRule.onNodeWithText("playa").assertExists()
            assertShown(1)
            assertHidden(2)
        }
        back()

        assertFalse(controller.get().isFinishing)
        assertShown(1)
        assertShown(2)
        composeRule.onNodeWithTag("nav_Create").assertExists()
        // The next one starts again.
        composeRule.onNodeWithContentDescription("Buscar").performClick()
        composeRule.onNodeWithText("Fotos, personas, lugares…").assertExists()
    }

    @Test
    fun searchStartsInTheHeaderOfAnUnfoldedScreen() {
        RuntimeEnvironment.setQualifiers("+w656dp")
        start(Row(1, album = "Playa"), Row(2, album = "Ciudad"))

        search("ciudad")

        assertShown(2)
        assertHidden(1)
    }

    @Test
    fun hiddenAlbumsAreNotFoundNorSuggested() {
        val application = RuntimeEnvironment.getApplication()
        LibraryOrganizerStore(application).save(LibraryOrganizer().toggleHidden("Secreto".hashCode().toLong()))
        PeopleStore(application).assign("Lucía", uriOf(2).toString())
        PeopleStore(application).assign("Ana", uriOf(1).toString())
        start(Row(1, album = "Playa"), Row(2, album = "Secreto"))
        composeRule.onNodeWithContentDescription("Buscar").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Playa").assertExists()
        composeRule.onNodeWithText("Ana").assertExists()
        composeRule.onNodeWithText("Secreto").assertDoesNotExist()
        composeRule.onNodeWithText("Lucía").assertDoesNotExist()
        composeRule.onNode(hasSetTextAction()).performTextInput("photo")
        assertShown(1)
        assertHidden(2)
    }

    @Test
    fun eachCreationAsksForTheItemsItTakes() {
        start(Row(1), Row(2, video = true))
        composeRule.onNodeWithTag("nav_Create").performClick()

        for (creation in Creation.entries) {
            composeRule.onNodeWithText(controller.get().getString(creation.labelRes)).performScrollTo().performClick()
            composeRule.waitForIdle()

            val request = assertNotNull(shadowOf(controller.get()).nextStartedActivityForResult, creation.name)
            val intent = request.intent
            assertEquals(PickerActivity::class.java.name, intent.component?.className)
            assertEquals(creation.mimeType, intent.type)
            assertEquals(creation.count.last > 1, intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
            assertEquals(creation.count.first, intent.getIntExtra(PickerActivity.EXTRA_FEWEST, 0))
            assertEquals(creation.count.last, intent.getIntExtra(PickerActivity.EXTRA_MOST, 0))
            assertEquals(true, intent.getBooleanExtra(PickerActivity.EXTRA_ONLY_SHOWN, false))
            answer(request.requestCode, null)
        }
        assertNull(work.running)
    }

    @Test
    fun pickedPhotosOpenTheBatchWhoseEditOutlivesFolding() {
        openBatch()
        composeRule.onNodeWithText("Guardar").assertIsNotEnabled()
        composeRule.onNodeWithText("Filtros").performClick()
        composeRule.onNodeWithText("Sepia").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Foto siguiente").performClick()
        composeRule.waitForIdle()

        for (width in listOf("w656dp", "w400dp")) {
            fold(width)

            composeRule.onNodeWithText("2 de 3").assertExists()
            composeRule.onNodeWithText("Guardar").assertIsEnabled()
        }
        back()
        composeRule.onNodeWithText("Descartar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_Create").assertExists()
    }

    @Test
    fun aRunningBatchOutlivesFoldingAndReportsWhatFailed() {
        openBatch()
        val gate = CountDownLatch(1)
        composeRule.runOnUiThread {
            work.startBatch(photos) {
                if (it.id == 2L) {
                    gate.await()
                    error("unreadable")
                }
            }
        }
        waitUntil("the first photo") { work.batch?.done == 1 }
        fold("w656dp")
        composeRule.onNodeWithText("Guardando copias").assertExists()

        gate.countDown()
        waitUntil("the batch") { work.batch?.finished == true }
        awaitLibrary()

        composeRule.onNodeWithText("2 copias guardadas en Pictures/Galeria").assertExists()
        composeRule.onNodeWithText("1 foto no se pudo guardar:").assertExists()
        composeRule.onNodeWithText("photo-2.jpg").assertExists()
        fold("w400dp")
        composeRule.onNodeWithText("photo-2.jpg").assertExists()
        composeRule.onNodeWithText("Cerrar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_Create").assertExists()
    }

    @Test
    fun cancellingTheBatchSaysHowManyWereLeft() {
        openBatch()
        val gate = CountDownLatch(1)
        composeRule.runOnUiThread { work.startBatch(photos) { gate.await() } }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Cancelar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Cancelando…").assertIsNotEnabled()
        gate.countDown()
        waitUntil("the batch") { work.batch?.finished == true }
        awaitLibrary()

        composeRule.onNodeWithText("1 copia guardada en Pictures/Galeria").assertExists()
        composeRule.onNodeWithText("2 fotos sin procesar").assertExists()
    }

    @Test
    fun theInstantPhotoKeepsItsOptionsWhenFolding() {
        start(Row(1), Row(2))
        pick(Creation.INSTANT, 1, 2)
        composeRule.onNodeWithText("Noche").performClick()
        composeRule.onNodeWithText("Fecha").performClick()

        for (width in listOf("w656dp", "w400dp")) {
            fold(width)

            composeRule.onNodeWithText("Noche").assertIsSelected()
            composeRule.onNodeWithText("Fecha").assertIsSelected()
        }
        composeRule.onNodeWithText("Tira").assertExists()
        back()
        composeRule.onNodeWithTag("nav_Create").assertExists()
    }

    @Test
    fun aTemplateOfCreateOpensChosenAndAsksForThePhotosItTakes() {
        start(Row(1), Row(2))
        composeRule.onNodeWithTag("nav_Create").performClick()
        composeRule.onNodeWithText("Tira").performScrollTo().performClick()
        composeRule.waitForIdle()
        val request = assertNotNull(shadowOf(controller.get()).nextStartedActivityForResult)
        assertEquals(4, request.intent.getIntExtra(PickerActivity.EXTRA_MOST, 0))
        // The picker can be open while the phone is folded.
        fold("w656dp")
        answer(request.requestCode, Intent().apply { clipData = ClipData.newRawUri(null, uriOf(1)) })

        composeRule.onNodeWithText("Tira").assertIsSelected()
        composeRule.onNodeWithText("Noche").performClick()
        fold("w400dp")
        composeRule.onNodeWithText("Noche").assertIsSelected()
        back()

        // Without a template it starts with the first one, as before.
        pick(Creation.INSTANT, 1)
        composeRule.onNodeWithText("Clásica").assertIsSelected()
    }

    @Test
    fun aTemplateUsesWhatIsSelectedOnlyIfItTakesAll() {
        start(*(1L..5L).map { Row(it) }.toTypedArray())
        composeRule.onNodeWithContentDescription("Miniatura de photo-1.jpg").performTouchInput { longClick() }
        composeRule.onNodeWithContentDescription("Seleccionar todo").performClick()
        composeRule.onNodeWithText("Crear").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Tira").performScrollTo().performClick()
        composeRule.waitForIdle()
        val request = assertNotNull(shadowOf(controller.get()).nextStartedActivityForResult)
        answer(request.requestCode, null)
        composeRule.onNodeWithText("Noche").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertNull(shadowOf(controller.get()).nextStartedActivityForResult)
        composeRule.onNodeWithText("Noche").assertIsSelected()
    }

    @Test
    fun whatIsSelectedGoesStraightToTheCreationThatTakesIt() {
        start(Row(1), Row(2), Row(3))
        composeRule.onNodeWithContentDescription("Miniatura de photo-1.jpg").performTouchInput { longClick() }
        composeRule.onNodeWithContentDescription("Miniatura de photo-3.jpg").performClick()
        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithText("Editar varias").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("1 de 2").assertExists()
        assertNull(shadowOf(controller.get()).nextStartedActivityForResult)
        back()
        composeRule.onNodeWithText("2 seleccionados").assertExists()
    }

    @Test
    fun aVideoThatIsBeingTrimmedOutlivesFolding() {
        start(Row(1), Row(2, video = true))
        pick(Creation.TRIM, 2)
        composeRule.onNodeWithTag("nav_Create").assertDoesNotExist()

        fold("w656dp")

        composeRule.onNodeWithTag("nav_Create").assertDoesNotExist()
    }

    private fun start(vararg rows: Row) {
        library.rows = rows.toList()
        controller = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN)).setup()
        awaitLibrary()
    }

    private fun awaitLibrary() {
        waitUntil("the library") { !model.isLoading }
        composeRule.waitForIdle()
    }

    private fun fold(width: String) {
        RuntimeEnvironment.setQualifiers("+$width")
        controller.recreate()
        awaitLibrary()
    }

    private fun openBatch() {
        start(Row(1), Row(2), Row(3), Row(4))
        pick(Creation.BATCH, 1, 2, 3)
        composeRule.onNodeWithText("1 de 3").assertExists()
    }

    private fun pick(creation: Creation, vararg ids: Long) {
        composeRule.onNodeWithTag("nav_Create").performClick()
        composeRule.onNodeWithText(controller.get().getString(creation.labelRes)).performScrollTo().performClick()
        composeRule.waitForIdle()
        val uris = ids.map { uriOf(it, creation == Creation.TRIM) }
        val clip = ClipData.newRawUri(null, uris.first())
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        val request = assertNotNull(shadowOf(controller.get()).nextStartedActivityForResult)
        answer(request.requestCode, Intent().apply { clipData = clip })
    }

    private fun answer(requestCode: Int, data: Intent?) {
        composeRule.runOnUiThread {
            controller.get().activityResultRegistry
                .dispatchResult(requestCode, if (data == null) Activity.RESULT_CANCELED else Activity.RESULT_OK, data)
        }
        composeRule.waitForIdle()
    }

    private fun search(text: String) {
        composeRule.onNodeWithContentDescription("Buscar").performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput(text)
        composeRule.waitForIdle()
    }

    private fun back() {
        composeRule.runOnUiThread { controller.get().onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    private fun uriOf(id: Long, video: Boolean = false): Uri = ContentUris.withAppendedId(
        if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id,
    )

    private fun assertShown(id: Long) = composeRule.onNodeWithContentDescription("Miniatura de photo-$id.jpg").assertExists()

    private fun assertHidden(id: Long) = composeRule.onNodeWithContentDescription("Miniatura de photo-$id.jpg").assertDoesNotExist()
}
