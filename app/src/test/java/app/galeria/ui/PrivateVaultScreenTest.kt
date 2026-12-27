package app.galeria.ui

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.WindowManager
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.galeria.data.GallerySettings
import app.galeria.data.MediaItem
import app.galeria.data.PrivateVault
import app.galeria.data.isOpen
import app.galeria.ui.VaultTestSupport.fileOf
import app.galeria.ui.VaultTestSupport.files
import app.galeria.ui.VaultTestSupport.item
import app.galeria.ui.VaultTestSupport.openVault
import app.galeria.ui.VaultTestSupport.stored
import app.galeria.ui.VaultTestSupport.storedInAnEarlierVault
import app.galeria.ui.VaultTestSupport.viewModel
import app.galeria.ui.VaultTestSupport.waitUntil
import java.io.InputStream
import java.security.ProviderException
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w724dp-h784dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PrivateVaultScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<GalleryVisualTestActivity>()

    private val gate = CountDownLatch(1)

    /** The request codes launched so far. Nothing is answered until a test does it. */
    private val requests = mutableListOf<Int>()
    private var launchError: RuntimeException? = null
    private val registry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            requests += requestCode
            launchError?.let { throw it }
        }
    }
    private val registryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = registry
    }
    private var viewerCloses = 0

    @After
    fun releaseBlockedSources() = gate.countDown()

    @Test
    fun windowIsSecureOnlyWhileTheVaultIsShown() {
        stored("a.jpg", bytes = ByteArray(300))
        val model = show()
        assertFalse(isSecure())

        unlock(model)
        waitForText("a.jpg")
        assertTrue(isSecure())
        composeRule.runOnUiThread { model.openPreview((model.content as VaultContent.Loaded).entries.single()) }
        composeRule.onNodeWithContentDescription("Cerrar").assertExists()
        assertTrue(isSecure())
        composeRule.onNodeWithContentDescription("Cerrar").performClick()
        composeRule.onNodeWithContentDescription("Salir del cofre").performClick()

        composeRule.waitUntil(5_000) { !isSecure() }
        assertFalse(model.unlocked)
        composeRule.onNodeWithText("a.jpg").assertDoesNotExist()
    }

    @Test
    fun windowIsSecureBeforeTheContentIsDrawn() {
        var secure by mutableStateOf(false)
        // Composing comes before any drawing, and an effect would come after composing.
        val whenComposed = mutableListOf<Boolean>()
        composeRule.setContent {
            SecureWindow(secure)
            if (secure) whenComposed += isSecure()
        }

        composeRule.runOnIdle { secure = true }
        composeRule.waitForIdle()

        assertTrue(whenComposed.isNotEmpty())
        assertTrue(whenComposed.all { it })
    }

    @Test
    fun stoppingClosesTheVideoWithoutRecomposing() {
        val entry = stored("a.mp4", "video/mp4", ByteArray(300))
        val model = show()
        unlock(model)
        // The thumbnail opens the file too, but only until it fails.
        waitForText("No se puede mostrar este formato")
        composeRule.runOnUiThread { model.openPreview(entry) }
        waitUntilIdleAnd { isOpen(fileOf(entry)) }

        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)

        waitUntil("the file to be closed") { !isOpen(fileOf(entry)) }
        // This activity does not lock, so the preview has not left the screen.
        assertNotNull(model.preview)
    }

    @Test
    fun recreationDoesNotRelease() {
        var releases = 0
        composeRule.setContent { ReleaseOnStop(Unit) { releases++ } }
        composeRule.waitForIdle()

        composeRule.activityRule.scenario.recreate()

        assertEquals(0, releases)
    }

    @Test
    fun droppingTheMediaEmptiesThePlayer() {
        composeRule.runOnUiThread {
            val player = ExoPlayer.Builder(composeRule.activity).build()
            player.setMediaItem(androidx.media3.common.MediaItem.fromUri("vault:test"))
            player.prepare()
            assertEquals(Player.STATE_BUFFERING, player.playbackState)

            player.dropMedia()

            assertEquals(Player.STATE_IDLE, player.playbackState)
            assertEquals(0, player.mediaItemCount)
            player.release()
        }
    }

    @Test
    fun confirmedDeleteRequestKeepsTheVaultCopies() {
        val model = importFromTheViewer()
        val request = requests.single()

        answer(request, Activity.RESULT_OK)

        waitForText("Movido al cofre privado")
        assertEquals(1, files().size)
        assertEquals(1, viewerCloses)
        assertAccepts(model)
    }

    @Test
    fun cancelledDeleteRequestRollsBackTheVaultCopies() {
        val model = importFromTheViewer()

        answer(requests.single(), Activity.RESULT_CANCELED)

        waitForText("Operación cancelada. No se movió ningún elemento")
        assertTrue(files().isEmpty())
        assertEquals(0, viewerCloses)
        assertAccepts(model)
    }

    @Test
    fun deleteRequestThatCannotBeLaunchedRollsBack() {
        launchError = IllegalStateException("cannot launch")
        val model = moveFromTheViewer()

        waitForText("No se pudo solicitar el borrado de los originales")

        assertEquals(1, requests.size)
        assertTrue(files().isEmpty())
        assertAccepts(model)
    }

    @Test
    fun resultsOfOtherRequestsDoNotTouchTheVault() {
        val model = importFromTheViewer()
        val vaultRequest = requests.single()

        for ((result, text) in listOf(
            Activity.RESULT_CANCELED to "Operación cancelada",
            Activity.RESULT_OK to "Operación confirmada",
        )) {
            val launched = requests.size
            composeRule.onNodeWithText("Favorito").performClick()
            composeRule.waitForIdle()
            assertNotEquals(vaultRequest, requests.last())
            assertEquals(launched + 1, requests.size)
            answer(requests.last(), result)
            waitForText(text)
            assertEquals(1, files().size)
            // Still waiting for its own answer.
            composeRule.runOnUiThread { model.import(listOf(blocked("c.jpg"))) }
            waitForText("Espera a que termine la operación del cofre")
            // The message covers the buttons of the viewer.
            composeRule.onNodeWithText("Cerrar").performClick()
        }

        answer(vaultRequest, Activity.RESULT_OK)
        waitForText("Movido al cofre privado")
        assertEquals(1, files().size)
    }

    @Test
    fun damagedItemShowsItsMessage() {
        val entry = stored("a.jpg", bytes = ByteArray(300))
        fileOf(entry).outputStream().use { it.write(ByteArray(360)) }
        val model = show()
        unlock(model)
        waitForText("El archivo está dañado y no se puede abrir")

        composeRule.runOnUiThread { model.openPreview(entry) }

        waitForText("El archivo está dañado y no se puede abrir")
        composeRule.onNodeWithText("Reintentar").assertDoesNotExist()
        assertEquals(setOf(entry.fileName), files())
    }

    @Test
    fun anItemOfAnEarlierVaultSaysSoAndCanOnlyBeDeleted() {
        val entry = storedInAnEarlierVault("a.jpg")
        val model = show()
        unlock(model)
        waitForText(EarlierVault)
        composeRule.onNodeWithText("a.jpg").assertExists()
        composeRule.onNodeWithText("Restaurar").assertDoesNotExist()

        composeRule.runOnUiThread { model.openPreview(entry) }
        waitForText(EarlierVault)
        composeRule.onNodeWithText("Restaurar").assertDoesNotExist()
        composeRule.onNodeWithText("Reintentar").assertDoesNotExist()

        composeRule.onNodeWithContentDescription("Cerrar").performClick()
        composeRule.onNodeWithText("Borrar").performClick()
        composeRule.onNodeWithText("Borrar definitivamente").assertExists()
        assertEquals(setOf(entry.fileName), files())
        composeRule.onAllNodesWithText("Borrar").onLast().performClick()
        waitUntilIdleAnd { files().isEmpty() }
    }

    @Test
    fun aVideoOfAnEarlierVaultSaysSoAndIsNotRestored() {
        val entry = storedInAnEarlierVault("a.mp4", "video/mp4")
        val model = show()
        unlock(model)
        waitForText(EarlierVault)
        composeRule.onNodeWithText("Restaurar").assertDoesNotExist()

        composeRule.runOnUiThread { model.openPreview(entry) }

        waitForText(EarlierVault)
        composeRule.onNodeWithText("Restaurar").assertDoesNotExist()
    }

    @Test
    fun listThatCannotBeReadOffersARetry() {
        stored("a.jpg")
        var broken = true
        val model = show { if (broken) throw ProviderException("Keystore busy") else openVault() }
        unlock(model)
        waitForText("El cofre no se puede abrir ahora. No se ha borrado nada.")

        broken = false
        composeRule.onNodeWithText("Reintentar").performClick()

        waitForText("a.jpg")
    }

    @Test
    fun unreadableItemOffersARetry() {
        val entry = stored("a.jpg")
        val file = fileOf(entry)
        val bytes = file.readBytes()
        assertTrue(file.delete())
        val model = show()
        unlock(model)
        composeRule.runOnUiThread { model.openPreview(entry) }
        waitForText("No se puede abrir ahora. Inténtalo más tarde")

        file.writeBytes(bytes)
        composeRule.onNodeWithText("Reintentar").performClick()

        // The three stored bytes are not an image, so reading them ends in the other message.
        waitForText("No se puede mostrar este formato")
    }

    /** What this phone cannot show, or not now, may still be of use in the gallery. */
    @Test
    fun anItemThatCannotBeShownCanBeRestoredFromTheViewer() {
        val unsupported = stored("a.jpg")
        val unreadable = stored("b.jpg")
        assertTrue(fileOf(unreadable).delete())
        val model = show()
        unlock(model)

        for ((entry, message) in listOf(
            unsupported to "No se puede mostrar este formato",
            unreadable to "No se puede abrir ahora. Inténtalo más tarde",
        )) {
            composeRule.runOnUiThread { model.openPreview(entry) }
            composeRule.onNodeWithContentDescription("Cerrar").assertExists()
            waitForText(message)
            composeRule.onNodeWithText("Restaurar").assertIsEnabled()
        }
    }

    @Test
    fun busyDisablesRestoreAndDelete() {
        stored("a.jpg")
        val model = show()
        unlock(model)
        waitForText("a.jpg")
        composeRule.onNodeWithText("Restaurar").assertIsEnabled()
        composeRule.onNodeWithText("Borrar").assertIsEnabled()

        composeRule.runOnUiThread { model.import(listOf(blocked("b.mp4"))) }

        composeRule.onNodeWithText("Restaurar").assertIsNotEnabled()
        composeRule.onNodeWithText("Borrar").assertIsNotEnabled()
        composeRule.onNodeWithText("Moviendo al cofre privado (1 de 1)…").assertExists()
    }

    @Test
    fun missingLocationPermissionWarnsBeforeImporting() {
        val model = show(viewing = blocked("b.jpg"))

        moveToPrivate()
        composeRule.onNodeWithText(Warning).assertExists()
        assertNull(model.operation)
        composeRule.onNodeWithText("Cancelar").performClick()
        composeRule.onNodeWithText(Warning).assertDoesNotExist()
        assertNull(model.operation)

        moveToPrivate()
        composeRule.onNodeWithText("Mover").performClick()
        composeRule.onNodeWithText(Warning).assertDoesNotExist()
        assertEquals<VaultOperation?>(VaultOperation.Importing(1, 1), model.operation)
    }

    @Test
    fun grantedLocationPermissionImportsWithoutWarning() {
        shadowOf(VaultTestSupport.application).grantPermissions(Manifest.permission.ACCESS_MEDIA_LOCATION)
        val model = show(viewing = blocked("b.jpg"))

        moveToPrivate()

        composeRule.onNodeWithText(Warning).assertDoesNotExist()
        assertEquals<VaultOperation?>(VaultOperation.Importing(1, 1), model.operation)
    }

    /** Moves the viewed item to the vault and waits until the system is asked about its original. */
    private fun importFromTheViewer(): VaultViewModel {
        val model = moveFromTheViewer()
        assertEquals(1, files().size)
        return model
    }

    private fun moveFromTheViewer(): VaultViewModel {
        Robolectric.setupContentProvider(ConsentProvider::class.java, MediaStore.AUTHORITY)
        shadowOf(VaultTestSupport.application).grantPermissions(Manifest.permission.ACCESS_MEDIA_LOCATION)
        val model = show(viewing = item("b.jpg") { byteArrayOf(1, 2, 3).inputStream() })
        moveToPrivate()
        waitUntilIdleAnd { requests.isNotEmpty() }
        return model
    }

    private fun answer(request: Int, result: Int) {
        composeRule.runOnUiThread { assertTrue(registry.dispatchResult(request, ActivityResult(result, null))) }
        composeRule.waitForIdle()
    }

    /** No request is outstanding any more. */
    private fun assertAccepts(model: VaultViewModel) {
        composeRule.runOnUiThread { model.import(listOf(blocked("c.jpg"))) }
        assertEquals<VaultOperation?>(VaultOperation.Importing(1, 1), model.operation)
    }

    private fun moveToPrivate() {
        composeRule.onNodeWithText("Más").performClick()
        composeRule.onNodeWithText("Mover a privado").performClick()
    }

    private fun show(viewing: MediaItem? = null, open: () -> PrivateVault = ::openVault): VaultViewModel {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = viewModel(open) as T
        }
        val model = composeRule.runOnUiThread {
            ViewModelProvider(composeRule.activity, factory)[VaultViewModel::class.java]
        }
        val initial = GalleryNavigation.mediaLoaded(GalleryNavigation.initial(), listOfNotNull(viewing), ZoneId.of("Europe/Madrid"))
        composeRule.setContent { Gallery(if (viewing == null) initial else GalleryNavigation.openViewer(initial, viewing)) }
        composeRule.waitForIdle()
        return model
    }

    @Composable
    private fun Gallery(state: GalleryUiState) = GalleryTheme(dynamicColor = false, darkTheme = true) {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) { Content(state) }
    }

    @Composable
    private fun Content(state: GalleryUiState) {
        GalleryApp(
            state = state,
            settings = GallerySettings(dynamicColor = false),
            onSettings = {},
            favoriteItems = emptyList(),
            trashItems = emptyList(),
            isLoading = false,
            loadError = null,
            onDestination = {},
            onOpen = {},
            onCloseViewer = { viewerCloses++ },
            onRetry = {},
            onReload = {},
        )
    }

    private fun unlock(model: VaultViewModel) {
        composeRule.runOnUiThread { model.unlock() }
        composeRule.waitForIdle()
    }

    private fun waitForText(text: String) =
        composeRule.waitUntil(10_000) { composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    /** For conditions that do not look at the screen, which would run the main looper by itself. */
    private fun waitUntilIdleAnd(condition: () -> Boolean) = composeRule.waitUntil(10_000) {
        composeRule.waitForIdle()
        condition()
    }

    private fun isSecure(activity: GalleryVisualTestActivity = composeRule.activity) =
        activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    private fun blocked(name: String) = item(name) {
        object : InputStream() {
            override fun read(): Int {
                gate.await()
                return -1
            }
        }
    }

    private companion object {
        const val EarlierVault = "Es de un cofre anterior. Esta app ya no puede abrirlo"
        const val Warning = "La app no tiene permiso para leer la ubicación. " +
            "Si mueves estos elementos al cofre, perderán sus datos de ubicación para siempre."
    }
}

/** Answers the MediaStore calls that build a consent request. */
internal class ConsentProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?) = Bundle().apply {
        putParcelable("result", PendingIntent.getActivity(VaultTestSupport.application, 0, Intent(method), PendingIntent.FLAG_IMMUTABLE))
    }

    override fun query(uri: Uri, columns: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}
