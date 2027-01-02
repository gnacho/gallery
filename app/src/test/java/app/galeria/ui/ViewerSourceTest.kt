package app.galeria.ui

import kotlin.test.assertFalse
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import android.app.Application
import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.ViewModelProvider
import app.galeria.GalleryViewModel
import app.galeria.MainActivity
import app.galeria.data.GallerySettings
import app.galeria.data.MediaDetailsReader
import app.galeria.data.MediaItem
import app.galeria.ui.VaultTestSupport.waitUntil
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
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
import org.robolectric.shadows.ShadowActivity

/** The viewer pages through the list it was opened from, whatever happens to its items afterwards. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w400dp-h800dp")
class ViewerSourceTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var library: Library
    private lateinit var controller: ActivityController<MainActivity>
    private val model get() = ViewModelProvider(controller.get())[GalleryViewModel::class.java]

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
        if (!::controller.isInitialized) return
        composeRule.runOnUiThread { model.updateSettings(GallerySettings()) }
        // So does what was read of the photos, which are others with the same names.
        File(model.getApplication<Application>().noBackupFilesDir, "photo-locations").delete()
    }

    @Test
    fun favoriteOpenedFromPhotosPagesThroughAllPhotos() {
        start(Row(1, favorite = true), Row(2), Row(3, favorite = true))
        tap(1)

        swipeTo(2)
        swipeTo(3)
    }

    @Test
    fun unfavoritedItemGivesItsPlaceToTheNextFavorite() {
        start(Row(1, favorite = true), Row(2), Row(3, favorite = true), Row(4, favorite = true))
        openAlbum("Favoritos")
        tap(1)

        reload(Row(1), Row(2), Row(3, favorite = true), Row(4, favorite = true))

        assertShowing(3)
        swipeTo(4)
    }

    @Test
    fun restoredItemGivesItsPlaceToTheNextInTheTrash() {
        start(Row(1), Row(2), Row(5, trashed = true), Row(6, trashed = true))
        openAlbum("Papelera")
        tap(5)

        reload(Row(1), Row(2), Row(5), Row(6, trashed = true))

        assertShowing(6)
    }

    @Test
    fun itemOpenedFromAnAlbumPagesThroughThatAlbum() {
        start(Row(1, album = "Playa"), Row(2, album = "Ciudad"), Row(3, album = "Playa"))
        openAlbums()
        // The cover of the album, and then the first photo in it.
        tap(1)
        tap(1)

        swipeTo(3)
    }

    @Test
    fun albumThatLosesItsLastItemClosesItsViewer() {
        start(Row(1, album = "Playa"), Row(2, album = "Ciudad"))
        openAlbums()
        tap(1)
        tap(1)
        assertShowing(1)

        reload(Row(2, album = "Ciudad"))

        assertNull(model.state.viewerItem)
        composeRule.onNodeWithContentDescription("Compartir").assertDoesNotExist()
    }

    @Test
    fun editorReturnsToTheItemItWasOpenedFrom() {
        start(Row(1), Row(2), Row(3))
        tap(1)
        swipeTo(2)
        swipeTo(3)

        composeRule.onNodeWithText("Editar").performClick()
        composeRule.onNodeWithContentDescription("Cerrar editor").performClick()

        assertShowing(3)
    }

    @Test
    fun videoEditorReturnsToTheVideoItWasOpenedFrom() {
        start(Row(1), Row(2), Row(3, video = true))
        tap(1)
        swipeTo(2)
        swipeTo(3)

        composeRule.onNodeWithText("Recortar").performClick()
        composeRule.onNodeWithContentDescription("Cerrar editor de vídeo").performClick()

        assertShowing(3)
    }

    @Test
    fun photoEditorReturnsToTheFavoritesItWasOpenedFrom() {
        start(Row(1, favorite = true), Row(2), Row(3, favorite = true))
        openAlbum("Favoritos")
        tap(1)

        editPhoto()

        assertShowing(1)
        swipeTo(3)
    }

    @Test
    fun photoEditorReturnsToTheTrashItWasOpenedFrom() {
        start(Row(1), Row(5, trashed = true), Row(6, trashed = true))
        openAlbum("Papelera")
        tap(5)

        editPhoto()

        assertShowing(5)
        swipeTo(6)
    }

    @Test
    fun videoEditorReturnsToTheFavoritesItWasOpenedFrom() {
        start(Row(1, video = true, favorite = true), Row(2), Row(3, favorite = true))
        openAlbum("Favoritos")
        tap(1)

        trimVideo()

        assertShowing(1)
        swipeTo(3)
    }

    @Test
    fun videoEditorReturnsToTheAlbumItWasOpenedFrom() {
        start(Row(1, video = true, album = "Playa"), Row(2, album = "Ciudad"), Row(3, album = "Playa"))
        openAlbums()
        // The cover of the album, and then the video in it.
        tap(1)
        tap(1)

        trimVideo()

        assertShowing(1)
        swipeTo(3)
    }

    @Test
    fun editorWhoseItemLeftReturnsToTheGrid() {
        start(Row(1), Row(2), Row(3))
        tap(2)
        composeRule.onNodeWithText("Editar").performClick()

        reload(Row(1), Row(3))
        composeRule.onNodeWithContentDescription("Cerrar editor").performClick()

        assertGrid()
    }

    @Test
    fun editRequestOfAnotherAppReturnsToTheGridWhenTheOpenedItemLeft() {
        start(Row(1), Row(2), Row(3))
        tap(2)
        reload(Row(1), Row(3))
        assertShowing(3)

        editFromAnotherApp(1)

        assertGrid()
    }

    @Test
    fun editRequestOfAnotherAppReturnsToTheGridAfterASwipe() {
        start(Row(1), Row(2), Row(3))
        tap(1)
        swipeTo(2)

        editFromAnotherApp(3)

        assertGrid()
    }

    @Test
    fun photoOpenedFromTheMapNeverSwipesIntoHiddenVideos() {
        library.locate()
        startWithoutVideos(Row(1), Row(2, video = true), Row(3))
        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithText("Mapa").performClick()
        val thumbnail = hasContentDescription("Miniatura de photo-1.jpg")
        waitUntil("the map") {
            composeRule.waitForIdle()
            composeRule.onAllNodes(thumbnail).fetchSemanticsNodes().isNotEmpty()
        }
        tap(1)

        swipeTo(3)
    }

    @Test
    fun hiddenVideoOpensFromMemoriesAndStaysInItsListWhenItLeaves() {
        val rows = arrayOf(Row(1, aged = true), Row(2, video = true, aged = true), Row(3, video = true, aged = true), Row(4, aged = true))
        startWithoutVideos(*rows)
        openMemories()
        tap(2)
        assertShowing(2)

        // The list was chosen when the video was opened, so it still has the other hidden video.
        reload(rows[0], rows[2], rows[3])

        assertShowing(3)
        swipeTo(4)
    }

    @Test
    fun photoOpenedFromMemoriesStaysInItsListWhenItLeaves() {
        val rows = arrayOf(Row(1, aged = true), Row(2, video = true, aged = true), Row(3, aged = true))
        startWithoutVideos(*rows)
        openMemories()
        tap(1)

        reload(rows[1], rows[2])

        assertShowing(3)
    }

    @Test
    fun slideshowWaitsForTheMoveToPrivateToBeConfirmed() {
        start(Row(1), Row(2), Row(3))
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.ACCESS_MEDIA_LOCATION)
        tap(1)
        choose("Presentación")
        choose("Mover a privado")

        composeRule.mainClock.advanceTimeBy(9_000)
        composeRule.onNodeWithText("Cancelar").performClick()

        assertShowing(1)
    }

    @Test
    fun viewerOfAnotherAppClosesWhenTheDeletionIsConfirmedAfterARecreation() {
        library.rows = listOf(Row(1), Row(2))
        launch(Intent(Intent.ACTION_VIEW).setDataAndType(uriOf(1), "image/jpeg"))
        waitUntil("the viewer") { model.state.viewerItem != null }
        choose("Borrar definitivamente")
        val request = lastRequest()

        controller.recreate()
        library.rows = listOf(Row(2))
        answer(Activity.RESULT_OK, request)

        assertNull(model.state.viewerItem)
    }

    @Test
    fun viewerOfAnotherAppKeepsAnItemThatIsRestored() {
        library.rows = listOf(Row(1), Row(5, trashed = true))
        launch(Intent(Intent.ACTION_VIEW).setDataAndType(uriOf(5), "image/jpeg"))
        waitUntil("the viewer") { model.state.viewerItem != null }

        composeRule.onNodeWithContentDescription("Restaurar").performClick()
        library.rows = listOf(Row(1), Row(5))
        answer(Activity.RESULT_OK)

        assertShowing(5)
    }

    @Test
    fun viewerOfAnotherAppClosesWhenItsOnlyItemIsDeleted() {
        library.rows = listOf(Row(1), Row(2))
        launch(Intent(Intent.ACTION_VIEW).setDataAndType(uriOf(1), "image/jpeg"))
        waitUntil("the viewer") { model.state.viewerItem != null }

        choose("Borrar definitivamente")
        library.rows = listOf(Row(2))
        answer(Activity.RESULT_OK)

        assertNull(model.state.viewerItem)
        composeRule.onNodeWithContentDescription("Compartir").assertDoesNotExist()
    }

    @Test
    fun viewerOfAnotherAppMovesToTheNextItemOnlyWhenTheTrashRequestIsConfirmed() {
        library.rows = listOf(Row(1), Row(2), Row(3))
        launch(share(1, 2, 3))
        waitUntil("the import") { model.state.viewerItem != null && !model.isLoading }
        val imported = model.state.externalItems.map { it.id }
        assertShowing(imported[0])

        composeRule.onNodeWithContentDescription("Borrar").performClick()
        answer(Activity.RESULT_CANCELED)
        assertShowing(imported[0])

        composeRule.onNodeWithText("Cerrar").performClick()
        composeRule.onNodeWithText("Favorito").performClick()
        answer(Activity.RESULT_OK)
        assertShowing(imported[0])

        composeRule.onNodeWithText("Cerrar").performClick()
        composeRule.onNodeWithContentDescription("Borrar").performClick()
        answer(Activity.RESULT_OK)
        assertShowing(imported[1])
    }

    @Test
    fun itemOutsideMediaStoreOffersOnlyWhatReadsIt() {
        openDocument()

        assertActions(
            offered = listOf("Compartir", "Editar", "Detalles", "Más"),
            missing = listOf("Favorito", "Borrar"),
        )
        composeRule.onNodeWithContentDescription("Más").performClick()
        assertActions(
            offered = READING_ACTIONS,
            missing = listOf("Mover", "Cambiar nombre", "Mover a privado", "Borrar definitivamente"),
        )
    }

    @Test
    fun itemOfMediaStoreFromAnotherAppOffersEverything() {
        openFromAnotherApp(uriOf(1))

        assertActions(listOf("Compartir", "Favorito", "Editar", "Borrar", "Detalles", "Más"), emptyList())
        composeRule.onNodeWithContentDescription("Más").performClick()
        assertActions(READING_ACTIONS + listOf("Mover", "Cambiar nombre", "Mover a privado", "Borrar definitivamente"), emptyList())
    }

    @Test
    fun videoOfMediaStoreFromAnotherAppOffersEverything() {
        library.rows = listOf(Row(1, video = true), Row(2))
        openFromAnotherApp(ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, 1), "video/mp4")

        assertActions(listOf("Favorito", "Recortar", "Borrar"), emptyList())
        composeRule.onNodeWithContentDescription("Más").performClick()
        assertActions(listOf("Mover", "Cambiar nombre", "Mover a privado", "Borrar definitivamente"), emptyList())
    }

    @Test
    fun detailsOfAnItemOutsideMediaStoreAreReadFromItsOwnUri() {
        val documents = openDocument()

        // The thumbnail for the histogram cannot be decoded here, but it comes after the metadata.
        runCatching { MediaDetailsReader.read(RuntimeEnvironment.getApplication(), assertNotNull(model.state.viewerItem)) }

        assertEquals(emptyList(), documents.refused)
    }

    @Test
    fun requestsRefusedByMediaStoreShowAMessage() {
        openFromAnotherApp(uriOf(1))

        for (error in listOf(IllegalArgumentException("refused"), SecurityException("refused"))) {
            library.refusal = error
            composeRule.onNodeWithText("Favorito").performClick()
            assertRefused("No se pudo pedir permiso")
            composeRule.onNodeWithContentDescription("Borrar").performClick()
            assertRefused("No se pudo pedir permiso")
            choose("Borrar definitivamente")
            assertRefused("No se pudo pedir permiso")
        }
        assertShowing(1)
    }

    @Test
    fun requestRefusedForASelectionShowsAMessage() {
        start(Row(1), Row(2))
        composeRule.onNodeWithContentDescription("Miniatura de photo-1.jpg").performTouchInput { longClick() }
        composeRule.waitForIdle()

        library.refusal = IllegalArgumentException("refused")
        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithText("Favoritos").performClick()

        assertRefused("No se pudo pedir permiso")
    }

    @Test
    fun refusedRequestIsNotFinishedByTheAnswerToALaterOne() {
        openFromAnotherApp(uriOf(1))
        library.refusal = IllegalArgumentException("refused")
        choose("Borrar definitivamente")
        assertRefused("No se pudo pedir permiso")

        library.refusal = null
        composeRule.onNodeWithText("Favorito").performClick()
        answer(Activity.RESULT_OK)

        assertShowing(1)
    }

    @Test
    fun itemsOfAnotherAppOpenAtTheFirstOneOverAnOpenViewer() {
        start(Row(1), Row(2), Row(3))
        tap(1)
        swipeTo(2)
        swipeTo(3)

        controller.newIntent(share(1, 2, 3))
        waitUntil("the import") { model.state.externalItems.isNotEmpty() && !model.isLoading }
        composeRule.waitForIdle()

        assertShowing(model.state.externalItems.first().id)
    }

    @Test
    fun itemHandedOverTwiceIsShownOnce() {
        val item = MediaItem(1, uriOf(1).toString(), "photo-1.jpg", "image/jpeg", null)

        val opened = GalleryNavigation.openExternal(GalleryNavigation.initial(), listOf(item, item))

        assertEquals(listOf(item), opened.externalItems)
    }

    private fun start(vararg rows: Row) {
        library.rows = rows.toList()
        launch(Intent(Intent.ACTION_MAIN))
        awaitLibrary()
    }

    private fun startWithoutVideos(vararg rows: Row) {
        start(*rows)
        composeRule.runOnUiThread { model.updateSettings(model.settings.copy(showVideos = false)) }
        composeRule.waitForIdle()
    }

    private fun editFromAnotherApp(id: Long) {
        controller.newIntent(Intent(Intent.ACTION_EDIT).setDataAndType(uriOf(id), "image/jpeg"))
        waitUntil("the editor") { model.requestedEditor != null }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Cerrar editor").performClick()
        composeRule.waitForIdle()
    }

    private fun editPhoto() {
        composeRule.onNodeWithText("Editar").performClick()
        composeRule.onNodeWithContentDescription("Cerrar editor").performClick()
    }

    private fun trimVideo() {
        composeRule.onNodeWithText("Recortar").performClick()
        composeRule.onNodeWithContentDescription("Cerrar editor de vídeo").performClick()
    }

    private fun openFromAnotherApp(uri: Uri, mimeType: String = "image/jpeg") {
        if (library.rows.isEmpty()) library.rows = listOf(Row(1), Row(2))
        launch(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeType))
        waitUntil("the viewer") { model.state.viewerItem != null }
        composeRule.waitForIdle()
    }

    /** Opens a photo of a provider that is not MediaStore, as a file manager does. */
    private fun openDocument(): Documents {
        val documents = Robolectric.setupContentProvider(Documents::class.java, DOCUMENTS)
        openFromAnotherApp(Uri.parse("content://$DOCUMENTS/document/1"))
        return documents
    }

    private fun assertActions(offered: List<String>, missing: List<String>) {
        offered.forEach { composeRule.onNode(hasText(it) or hasContentDescription(it)).assertExists() }
        missing.forEach { composeRule.onNode(hasText(it) or hasContentDescription(it)).assertDoesNotExist() }
    }

    private fun assertRefused(message: String) {
        composeRule.waitForIdle()
        composeRule.onNodeWithText(message).assertExists()
        composeRule.onNodeWithText("Cerrar").performClick()
        composeRule.waitForIdle()
    }

    private fun assertGrid() {
        composeRule.waitForIdle()
        assertNull(model.state.viewerItem)
        composeRule.onNodeWithContentDescription("Compartir").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Miniatura de photo-1.jpg").assertExists()
    }

    private fun launch(intent: Intent) {
        controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        composeRule.waitForIdle()
    }

    private fun reload(vararg rows: Row) {
        library.rows = rows.toList()
        composeRule.runOnUiThread { model.loadMedia() }
        awaitLibrary()
    }

    private fun awaitLibrary() {
        waitUntil("the library") { !model.isLoading }
        composeRule.waitForIdle()
    }

    private fun openAlbums() {
        composeRule.onNodeWithTag("nav_Albums").performClick()
        composeRule.waitForIdle()
    }

    private fun openMemories() {
        openAlbums()
        composeRule.onNodeWithText("Recuerdos").performClick()
        composeRule.waitForIdle()
    }

    private fun openAlbum(name: String) {
        openAlbums()
        composeRule.onNodeWithText(name).performClick()
        composeRule.waitForIdle()
    }

    private fun tap(id: Long) {
        composeRule.onNodeWithContentDescription("Miniatura de photo-$id.jpg").performClick()
        composeRule.waitForIdle()
    }

    private fun swipeTo(id: Long) {
        composeRule.onRoot().performTouchInput { swipeLeft() }
        assertShowing(id)
    }

    private fun assertShowing(id: Long) {
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Compartir").assertExists()
        composeRule.onNode(showsItem("photo-$id.jpg")).assertExists()
    }

    private fun choose(action: String) {
        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithText(action).performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun backLeavesSettingsAndPeopleButNotTheApp() {
        start(Row(1))
        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithText("Ajustes").performClick()
        composeRule.waitForIdle()

        back()

        assertFalse(controller.get().isFinishing)
        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithText("Personas").performClick()
        composeRule.waitForIdle()

        back()

        assertFalse(controller.get().isFinishing)
        composeRule.onNodeWithContentDescription("Miniatura de photo-1.jpg").assertExists()
    }

    @Test
    fun backFromCreatingWithASelectionReturnsToTheOpenAlbum() {
        start(Row(1, album = "Playa"), Row(2, album = "Ciudad"))
        openAlbum("Playa")
        composeRule.onNodeWithContentDescription("Miniatura de photo-1.jpg").performTouchInput { longClick() }
        composeRule.onNodeWithText("Crear").performClick()
        composeRule.waitForIdle()

        back()

        composeRule.onNodeWithText("1 seleccionado").assertExists()
        composeRule.onNodeWithText("Ciudad").assertDoesNotExist()
    }

    @Test
    fun closingTheViewerReturnsToTheOpenAlbum() {
        start(Row(1, album = "Playa"), Row(2, album = "Ciudad"))
        openAlbum("Playa")
        tap(1)

        back()

        composeRule.onNodeWithContentDescription("Miniatura de photo-1.jpg").assertExists()
        composeRule.onNodeWithText("Ciudad").assertDoesNotExist()
    }

    @Test
    fun anOpenAlbumOutlivesFoldingAndUnfolding() {
        start(Row(1, album = "Playa"), Row(2, album = "Ciudad"))
        openAlbum("Playa")

        for (width in listOf("w700dp", "w400dp")) {
            RuntimeEnvironment.setQualifiers("+$width")
            controller.recreate()
            awaitLibrary()

            composeRule.onNodeWithContentDescription("Volver").assertExists()
            composeRule.onNodeWithContentDescription("Miniatura de photo-1.jpg").assertExists()
        }
    }

    @Test
    fun creationOpenedFromTheAlbumsPagesThroughTheCreations() {
        start(Row(1, album = "Galeria", name = "Collage_1.jpg"), Row(2, album = "Galeria"), Row(3, album = "Galeria", name = "Edicion_3.jpg"))
        openAlbum("Creaciones")
        composeRule.onNodeWithContentDescription("Miniatura de photo-2.jpg").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Miniatura de Collage_1.jpg").performClick()
        composeRule.waitForIdle()

        composeRule.onRoot().performTouchInput { swipeLeft() }
        composeRule.waitForIdle()

        composeRule.onNode(showsItem("Edicion_3.jpg")).assertExists()
    }

    @Test
    fun closingTheViewerKeepsTheSearch() {
        start(Row(1), Row(2))
        composeRule.onNodeWithContentDescription("Buscar").performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("photo-1")
        tap(1)

        back()

        composeRule.onNodeWithContentDescription("Miniatura de photo-1.jpg").assertExists()
        composeRule.onNodeWithContentDescription("Miniatura de photo-2.jpg").assertDoesNotExist()
    }

    @Test
    fun theTrashOffersNoAlbumActions() {
        start(Row(1), Row(5, trashed = true))
        openAlbum("Papelera")
        composeRule.onNodeWithContentDescription("Miniatura de photo-5.jpg").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Cancelar selección").assertExists()

        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Borrar definitivamente").assertExists()
        composeRule.onNodeWithText("Crear álbum").assertDoesNotExist()
        composeRule.onNodeWithText("Mover a álbum").assertDoesNotExist()
        composeRule.onNodeWithText("Copiar a álbum").assertDoesNotExist()
    }

    private fun back() {
        composeRule.runOnUiThread { controller.get().onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    private fun lastRequest(): ShadowActivity.IntentSenderRequest {
        composeRule.waitForIdle()
        return assertNotNull(shadowOf(controller.get()).lastIntentSenderRequest)
    }

    /** What the system dialog reports back about the last request. */
    private fun answer(result: Int, request: ShadowActivity.IntentSenderRequest = lastRequest()) {
        composeRule.runOnUiThread {
            controller.get().activityResultRegistry.dispatchResult(request.requestCode, result, null)
        }
        composeRule.waitForIdle()
        awaitLibrary()
    }

    private fun share(vararg ids: Long) = Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/jpeg")
        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(ids.map(::uriOf)))

    private fun uriOf(id: Long) = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

    data class Row(
        val id: Long,
        val album: String = "Playa",
        val favorite: Boolean = false,
        val trashed: Boolean = false,
        val video: Boolean = false,
        /** Taken on this day some years ago, so it is a memory. Four, because this day can be a February 29. */
        val aged: Boolean = false,
        val name: String = "photo-$id.jpg",
        /** The width and the height. */
        val side: Int = 4000,
        val path: String = "Pictures/$album/",
    )

    /** A MediaStore, the newest first by id, that can be changed while the app runs. */
    class Library : ContentProvider() {
        @Volatile
        var rows = emptyList<Row>()

        /** What MediaStore throws instead of building a consent request. */
        @Volatile
        var refusal: RuntimeException? = null
        val renamed = mutableListOf<String>()
        /** What an update ends in, once access has been granted. */
        @Volatile
        var updateFailure: RuntimeException? = null
        val moved = mutableListOf<String>()
        /** The favorite value of each consent request for one. */
        val favoriteRequests = mutableListOf<Int>()

        /** Runs once the answer about one item is built, before it is handed out. */
        @Volatile
        var onItemRead: ((Long) -> Unit)? = null

        @Volatile
        var onOpenFile: ((Uri) -> Unit)? = null

        /** The item whose query gets no cursor, as from a provider that died. */
        @Volatile
        var unanswered: Long? = null

        override fun onCreate() = true

        /** Gives every photo the same place. */
        fun locate() {
            val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
            photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            ExifInterface(photo).apply { setLatLong(40.4, -3.7) }.saveAttributes()
        }

        override fun query(uri: Uri, columns: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor? {
            val id = uri.lastPathSegment?.toLongOrNull()
            if (id != null && id == unanswered) return null
            return cursor(uri, rows.filter { if (id == null) !it.trashed else it.id == id })
                .also { if (id != null) onItemRead?.invoke(id) }
        }

        override fun query(uri: Uri, columns: Array<String>?, args: Bundle?, signal: CancellationSignal?): Cursor? = when {
            args?.containsKey(MediaStore.QUERY_ARG_MATCH_FAVORITE) == true -> cursor(uri, rows.filter { it.favorite && !it.trashed })
            args?.containsKey(MediaStore.QUERY_ARG_MATCH_TRASHED) == true -> cursor(uri, rows.filter { it.trashed })
            else -> query(uri, columns, null, null, null)
        }

        private fun cursor(uri: Uri, rows: List<Row>) = MatrixCursor(
            arrayOf(
                "_id", "_display_name", "mime_type", "datetaken", "bucket_id", "bucket_display_name", "is_favorite", "is_trashed",
                "width", "height", "relative_path",
            ),
        ).apply {
            val video = uri.toString().startsWith(MediaStore.Video.Media.EXTERNAL_CONTENT_URI.toString())
            val memory = LocalDate.now().minusYears(4).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            for (row in rows.filter { it.video == video }) {
                addRow(
                    arrayOf<Any>(
                        row.id, row.name, if (row.video) "video/mp4" else "image/jpeg",
                        (if (row.aged) memory else 1_000_000L) - row.id, row.album.hashCode(), row.album,
                        if (row.favorite) 1 else 0, if (row.trashed) 1 else 0, row.side, row.side, row.path,
                    ),
                )
            }
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri = synchronized(this) {
            val id = maxOf(100, (rows.maxOfOrNull { it.id } ?: 0) + 1)
            rows = rows + Row(id)
            ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            onOpenFile?.invoke(uri)
            return ParcelFileDescriptor.open(photo, ParcelFileDescriptor.parseMode(mode))
        }

        /** Builds the consent requests. */
        override fun call(method: String, arg: String?, extras: Bundle?) = Bundle().apply {
            refusal?.let { throw it }
            @Suppress("DEPRECATION")
            extras?.keySet()?.mapNotNull { extras.get(it) as? ContentValues }
                ?.mapNotNull { it.getAsInteger(MediaStore.MediaColumns.IS_FAVORITE) }
                ?.let(favoriteRequests::addAll)
            putParcelable("result", PendingIntent.getActivity(context, 0, Intent(method), PendingIntent.FLAG_IMMUTABLE))
        }

        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int {
            updateFailure?.let { throw it }
            values?.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)?.let(renamed::add)
            values?.getAsString(MediaStore.MediaColumns.RELATIVE_PATH)?.let(moved::add)
            return 1
        }

        override fun getType(uri: Uri): String? = null
        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    }

    /** Lets only the exact URI it gave out be read, like the grant that comes with it. */
    class Documents : ContentProvider() {
        val refused = mutableListOf<Uri>()

        override fun onCreate() = true

        override fun query(uri: Uri, columns: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor =
            MatrixCursor(arrayOf("_display_name", "mime_type")).apply { addRow(arrayOf("photo-1.jpg", "image/jpeg")) }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (uri.query != null) {
                refused += uri
                throw SecurityException("No grant for $uri")
            }
            return ParcelFileDescriptor.open(photo, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun getType(uri: Uri) = "image/jpeg"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    }

    private companion object {
        const val DOCUMENTS = "com.example.documents"
        val READING_ACTIONS = listOf(
            "Presentación", "Usar como fondo", "Imprimir", "Guardar como UltraHDR", "Abrir con", "Duplicar", "Añadir nota", "Copiar",
        )

        /** The bytes of every item. */
        val photo: File = File.createTempFile("photo", ".jpg")
    }
}
