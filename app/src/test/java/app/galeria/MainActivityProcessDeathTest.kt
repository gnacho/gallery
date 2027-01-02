package app.galeria

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.MediaStore
import android.view.ViewGroup
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.core.view.children
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import app.galeria.data.FakeMediaProvider
import app.galeria.ui.showsItem
import app.galeria.ui.VaultTestSupport.waitUntil
import app.galeria.ui.VaultViewModel
import app.galeria.ui.unlock
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * After process death the Activity comes back with its saved state and a new ViewModel store. A second
 * controller reproduces that; [ActivityController.recreate] keeps the store, as a rotation does.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w400dp-h800dp")
class MainActivityProcessDeathTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val launcher = Intent(Intent.ACTION_MAIN)
    private val received = Uri.parse("content://media/external/images/media/99")

    @Test
    fun libraryLoadsAfterProcessDeath() {
        grantAccess()
        FakeMediaProvider.install(File("/nonexistent"))
        val first = start(launcher)
        awaitLibrary(first)
        val vault = vaultOf(first.get())
        vault.unlock()

        val restored = afterProcessDeath(first, launcher)

        awaitLibrary(restored)
        assertNotSame(vault, vaultOf(restored.get()))
        assertFalse(vaultOf(restored.get()).unlocked)
    }

    @Test
    fun processDeathWithoutAccessAsksForIt() {
        val first = start(launcher)

        val restored = afterProcessDeath(first, launcher)

        val request = shadowOf(restored.get()).lastRequestedPermission
        assertNotNull(request)
        assertTrue(Manifest.permission.READ_MEDIA_IMAGES in request.requestedPermissions)
    }

    @Test
    fun processDeathAfterViewDoesNotReopenIt() {
        FakeMediaProvider.install(receivedFile())
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(received, "image/jpeg")
        val first = start(view)
        waitUntil("the viewed item") { modelOf(first).state.viewerItem != null }

        val restored = afterProcessDeath(first, view)

        waitUntil("the permission state") { modelOf(restored).state.permissionDenied }
        assertNull(modelOf(restored).state.viewerItem)
        assertNull(shadowOf(restored.get()).lastRequestedPermission)
    }

    @Test
    fun processDeathAfterEditDoesNotReopenTheEditor() {
        grantAccess()
        FakeMediaProvider.install(receivedFile())
        val edit = Intent(Intent.ACTION_EDIT).setDataAndType(received, "image/jpeg")
        val first = start(edit)
        waitUntil("the editor") { modelOf(first).requestedEditor != null }
        composeRule.onNodeWithContentDescription(text(R.string.close_editor)).assertExists()

        val restored = afterProcessDeath(first, edit)

        awaitLibrary(restored)
        assertNull(modelOf(restored).requestedEditor)
        composeRule.onNodeWithContentDescription(text(R.string.close_editor)).assertDoesNotExist()
    }

    @Test
    fun processDeathAfterShareDoesNotImportAgain() {
        grantAccess()
        val provider = FakeMediaProvider.install(File.createTempFile("imported", ".jpg"))
        provider.readTarget = receivedFile()
        val share = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, received)
        val first = start(share)
        waitUntil("the import") { modelOf(first).state.viewerItem != null && !modelOf(first).isLoading }
        assertEquals(1, provider.rows.size)

        val restored = afterProcessDeath(first, share)

        awaitLibrary(restored)
        assertNull(modelOf(restored).state.viewerItem)
        assertEquals(1, provider.rows.size)
    }

    @Test
    fun rotationDoesNotReload() {
        grantAccess()
        val provider = FakeMediaProvider.install(File("/nonexistent"))
        val controller = start(launcher)
        awaitLibrary(controller)
        val model = modelOf(controller)
        val queries = provider.queries

        controller.recreate()
        composeRule.waitForIdle()

        assertSame(model, modelOf(controller))
        awaitLibrary(controller)
        assertEquals(queries, provider.queries)
    }

    @Test
    fun rotationDuringPermissionRequestDoesNotAskAgain() {
        val controller = start(launcher)
        val model = modelOf(controller)
        assertNotNull(shadowOf(controller.get()).lastRequestedPermission)

        controller.recreate()
        composeRule.waitForIdle()

        assertSame(model, modelOf(controller))
        assertNull(shadowOf(controller.get()).lastRequestedPermission)
    }

    @Test
    fun viewerOpensTheTappedItemAfterProcessDeath() {
        val first = startWithLibrary()
        open(first, "photo-3.jpg")

        val restored = afterProcessDeath(first, launcher)
        awaitLibrary(restored)
        open(restored, "photo-1.jpg")

        composeRule.onNode(showsItem("photo-1.jpg")).assertIsDisplayed()
    }

    // The same item as before the death, so nothing about the item tells the two viewers apart.
    @Test
    fun viewerOpensTheSameItemAgainAfterSwipingAwayFromItAndProcessDeath() {
        val first = startWithLibrary()
        open(first, "photo-1.jpg")
        swipeToNext("photo-2.jpg")

        val restored = afterProcessDeath(first, launcher)
        awaitLibrary(restored)
        open(restored, "photo-1.jpg")

        composeRule.onNode(showsItem("photo-1.jpg")).assertIsDisplayed()
    }

    @Test
    fun videoStartsAtNormalSpeedAfterProcessDeath() {
        val first = startWithLibrary()
        open(first, "video.mp4")
        composeRule.onNodeWithText(speedLabel(1f)).performClick()
        composeRule.onNodeWithText(speedLabel(1.5f)).assertIsDisplayed()

        val restored = afterProcessDeath(first, launcher)
        awaitLibrary(restored)
        open(restored, "video.mp4")

        composeRule.onNodeWithText(speedLabel(1f)).assertIsDisplayed()
    }

    @Test
    fun videoStartsFromTheBeginningAndPausedAfterProcessDeath() {
        val first = startWithLibrary()
        open(first, "video.mp4")
        val before = player(first)
        composeRule.runOnUiThread {
            before.seekTo(7_000)
            before.setPlaybackSpeed(2f)
            before.play()
            assertEquals(7_000, before.currentPosition)
            assertTrue(before.playWhenReady)
        }

        val restored = afterProcessDeath(first, launcher)
        awaitLibrary(restored)
        open(restored, "video.mp4")

        val after = player(restored)
        composeRule.runOnUiThread {
            assertEquals(0, after.currentPosition)
            assertFalse(after.playWhenReady)
            assertEquals(1f, after.playbackParameters.speed)
        }
    }

    @Test
    fun compareModeIsOffAfterProcessDeath() {
        val first = startWithLibrary()
        open(first, "photo-1.jpg")
        startComparing()

        val restored = afterProcessDeath(first, launcher)
        awaitLibrary(restored)
        open(restored, "photo-1.jpg")

        composeRule.onNode(showsItem("photo-1.jpg")).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(text(R.string.end_compare)).assertDoesNotExist()
    }

    @Test
    fun rotationKeepsCompareMode() {
        val controller = startWithLibrary()
        open(controller, "photo-1.jpg")
        startComparing()

        controller.recreate()
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(text(R.string.end_compare)).assertExists()
    }

    @Test
    fun rotationKeepsTheViewerOnTheSwipedPage() {
        val controller = startWithLibrary()
        open(controller, "photo-1.jpg")
        swipeToNext("photo-2.jpg")

        controller.recreate()
        composeRule.waitForIdle()

        composeRule.onNode(showsItem("photo-2.jpg")).assertIsDisplayed()
    }

    private fun start(intent: Intent, saved: Bundle? = null): ActivityController<MainActivity> {
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent)
        if (saved == null) controller.setup() else controller.setup(saved)
        composeRule.waitForIdle()
        return controller
    }

    private fun afterProcessDeath(dead: ActivityController<MainActivity>, intent: Intent): ActivityController<MainActivity> {
        val model = modelOf(dead)
        val saved = Bundle()
        dead.pause().stop().saveInstanceState(saved).destroy()
        composeRule.waitForIdle()
        return start(intent, saved).also { assertNotSame(model, modelOf(it)) }
    }

    private fun startWithLibrary(): ActivityController<MainActivity> {
        grantAccess()
        Robolectric.setupContentProvider(SmallLibrary::class.java, MediaStore.AUTHORITY)
        return start(launcher).also {
            awaitLibrary(it)
            assertEquals(4, photos(it).size)
        }
    }

    /** What a tap on the item does. */
    private fun open(controller: ActivityController<MainActivity>, name: String) {
        composeRule.runOnUiThread { modelOf(controller).openViewer(photos(controller).single { it.displayName == name }) }
        composeRule.waitForIdle()
    }

    private fun swipeToNext(name: String) {
        composeRule.onRoot().performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNode(showsItem(name)).assertIsDisplayed()
    }

    private fun startComparing() {
        composeRule.onNodeWithContentDescription(text(R.string.more)).performClick()
        composeRule.onNodeWithText(text(R.string.compare_next)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(text(R.string.end_compare)).assertExists()
    }

    /** The player of the only video on screen. */
    private fun player(controller: ActivityController<MainActivity>): Player {
        composeRule.waitForIdle()
        val views = ArrayDeque(listOf(controller.get().window.decorView))
        while (views.isNotEmpty()) {
            val view = views.removeFirst()
            if (view is PlayerView) return checkNotNull(view.player) { "PlayerView without a player" }
            if (view is ViewGroup) views += view.children
        }
        error("No PlayerView on screen")
    }

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    private fun speedLabel(speed: Float) = RuntimeEnvironment.getApplication().getString(R.string.speed_x, speed)

    private fun photos(controller: ActivityController<MainActivity>) =
        modelOf(controller).state.sections.flatMap { it.items }

    private fun awaitLibrary(controller: ActivityController<MainActivity>) {
        waitUntil("the library") { !modelOf(controller).isLoading }
        composeRule.waitForIdle()
    }

    private fun modelOf(controller: ActivityController<MainActivity>) =
        ViewModelProvider(controller.get())[GalleryViewModel::class.java]

    private fun vaultOf(activity: MainActivity) = ViewModelProvider(activity)[VaultViewModel::class.java]

    private fun grantAccess() = shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.ACCESS_MEDIA_LOCATION,
    )

    private fun receivedFile() = File.createTempFile("received", ".jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }

    /** Three photos and an older video, with no favorites and an empty trash. */
    class SmallLibrary : ContentProvider() {
        override fun onCreate() = true

        override fun query(uri: Uri, columns: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor {
            val cursor = MatrixCursor(arrayOf("_id", "_display_name", "mime_type", "datetaken"))
            if (uri == MediaStore.Images.Media.EXTERNAL_CONTENT_URI) {
                for (number in 1..3) cursor.addRow(arrayOf<Any>(number, "photo-$number.jpg", "image/jpeg", 1_000_000L - number))
            } else {
                cursor.addRow(arrayOf<Any>(4, "video.mp4", "video/mp4", 1_000L))
            }
            return cursor
        }

        // Favorites and trash.
        override fun query(uri: Uri, columns: Array<String>?, args: Bundle?, signal: CancellationSignal?): Cursor =
            MatrixCursor(arrayOf("_id"))

        override fun getType(uri: Uri): String? = null

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0

        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    }
}
