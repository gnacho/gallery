package app.galeria.ui

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.provider.MediaStore
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import app.galeria.GalleryViewModel
import app.galeria.MainActivity
import app.galeria.ui.VaultTestSupport.waitUntil
import app.galeria.ui.ViewerSourceTest.Row
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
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

/** What another app handed over is not part of the library, so a confirmed request has to read it again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w724dp-h784dp-xxhdpi")
class ExternalRefreshTest {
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
    }

    @Test
    fun favoriteTwiceEndsNotFavorite() {
        view(Row(1), Row(2))

        composeRule.onNodeWithText("Favorito").performClick()
        confirm(Row(1, favorite = true), Row(2))
        waitUntil("the favorite") { model.state.externalItems.single().isFavorite }
        composeRule.onNodeWithText("Cerrar").performClick()
        composeRule.onNodeWithText("Favorito").performClick()
        confirm(Row(1), Row(2))
        waitUntil("no favorite") { !model.state.externalItems.single().isFavorite }

        assertEquals(listOf(1, 0), library.favoriteRequests)
    }

    @Test
    fun renameShowsTheNewName() {
        view(Row(1), Row(2))

        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithText("Cambiar nombre").performClick()
        composeRule.onNode(hasSetTextAction()).performTextReplacement("beach")
        composeRule.onNodeWithText("Aceptar").performClick()
        confirm(Row(1, name = "beach.jpg"), Row(2))

        waitUntil("the new name") { model.state.externalItems.single().displayName == "beach.jpg" }
        composeRule.waitForIdle()
        composeRule.onNode(showsItem("beach.jpg")).assertExists()
        composeRule.onNode(showsItem("photo-1.jpg")).assertDoesNotExist()
    }

    @Test
    fun rowGoneClosesTheViewer() {
        view(Row(1), Row(2))

        composeRule.onNodeWithText("Favorito").performClick()
        confirm(Row(2))

        waitUntil("the viewer to close") { model.state.viewerItem == null }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Compartir").assertDoesNotExist()
    }

    @Test
    fun rowGoneMovesToTheNextItem() {
        val imported = import(1, 2, 3)

        composeRule.onNodeWithText("Favorito").performClick()
        confirm(*library.rows.filter { it.id != imported[0] }.toTypedArray())

        waitUntil("the item to leave") { model.state.externalItems.size == 2 }
        composeRule.waitForIdle()
        composeRule.onNode(showsItem("photo-${imported[1]}.jpg")).assertExists()
    }

    @Test
    fun itemRemovedWhileTheRefreshRunsDoesNotComeBack() {
        val (first, second) = import(1, 2)
        val reading = CountDownLatch(1)
        val release = CountDownLatch(1)
        library.onItemRead = { id ->
            if (id == first) {
                reading.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        library.rows = library.rows.map { if (it.id == second) it.copy(name = "beach.jpg") else it }
        composeRule.runOnUiThread { model.loadMedia() }
        waitUntil("the refresh") { reading.count == 0L }

        composeRule.runOnUiThread { model.externalRemoved(uriOf(first).toString()) }
        release.countDown()
        waitUntil("the refreshed item") { model.state.externalItems.any { it.displayName == "beach.jpg" } }

        assertEquals(listOf(second), model.state.externalItems.map { it.id })
    }

    @Test
    fun slowerEarlierRefreshDoesNotOverwriteANewerOne() {
        view(Row(1), Row(2))
        val reading = CountDownLatch(1)
        val release = CountDownLatch(1)
        val answered = CountDownLatch(1)
        library.onItemRead = {
            library.onItemRead = null
            reading.countDown()
            release.await(10, TimeUnit.SECONDS)
            answered.countDown()
        }
        composeRule.runOnUiThread { model.loadMedia() }
        waitUntil("the first refresh") { reading.count == 0L }
        library.rows = listOf(Row(1, name = "beach.jpg"), Row(2))
        composeRule.runOnUiThread { model.loadMedia() }
        waitUntil("the second refresh") { model.state.externalItems.single().displayName == "beach.jpg" }

        release.countDown()
        waitUntil("the first answer") { answered.count == 0L }
        // Nothing tells that a dropped answer was dropped, so give it time to arrive.
        repeat(100) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(2)
        }

        assertEquals("beach.jpg", model.state.externalItems.single().displayName)
    }

    @Test
    fun aReadThatFailsKeepsTheItem() = keepsAnItemThatCannotBeRead { first ->
        library.onItemRead = { if (it == first) throw SecurityException("no") }
    }

    @Test
    fun anUnansweredReadKeepsTheItem() = keepsAnItemThatCannotBeRead { library.unanswered = it }

    /** The second item is read after the first one, so its new name tells that the refresh is over. */
    private fun keepsAnItemThatCannotBeRead(breakReading: (Long) -> Unit) {
        val (first, second) = import(1, 2)
        breakReading(first)
        library.rows = library.rows.map { if (it.id == second) it.copy(name = "beach.jpg") else it }

        composeRule.runOnUiThread { model.loadMedia() }
        waitUntil("the refreshed item") { model.state.externalItems.any { it.displayName == "beach.jpg" } }

        assertEquals(listOf(first, second), model.state.externalItems.map { it.id })
    }

    private fun view(vararg rows: Row) {
        library.rows = rows.toList()
        launch(Intent(Intent.ACTION_VIEW).setDataAndType(uriOf(1), "image/jpeg"))
        waitUntil("the viewer") { model.state.viewerItem != null }
        composeRule.waitForIdle()
    }

    /** Shares photos, which are imported as new rows, and returns their ids. */
    private fun import(vararg ids: Long): List<Long> {
        library.rows = ids.map { Row(it) }
        launch(
            Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/jpeg")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(ids.map(::uriOf))),
        )
        waitUntil("the import") { model.state.viewerItem != null && !model.isLoading }
        composeRule.waitForIdle()
        return model.state.externalItems.map { it.id }
    }

    private fun launch(intent: Intent) {
        controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        composeRule.waitForIdle()
    }

    /** MediaStore holds [rows] once the system dialog confirms the last request. */
    private fun confirm(vararg rows: Row) {
        composeRule.waitForIdle()
        val request = assertNotNull(shadowOf(controller.get()).lastIntentSenderRequest)
        library.rows = rows.toList()
        composeRule.runOnUiThread {
            controller.get().activityResultRegistry.dispatchResult(request.requestCode, Activity.RESULT_OK, null)
        }
        composeRule.waitForIdle()
    }

    private fun uriOf(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
}
