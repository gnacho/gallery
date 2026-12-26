package app.galeria.ui

import android.Manifest
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import app.galeria.data.GallerySettings
import app.galeria.data.MediaItem
import app.galeria.data.PrivateVault
import app.galeria.ui.VaultTestSupport.fileOf
import app.galeria.ui.VaultTestSupport.files
import app.galeria.ui.VaultTestSupport.item
import app.galeria.ui.VaultTestSupport.openVault
import app.galeria.ui.VaultTestSupport.stored
import app.galeria.ui.VaultTestSupport.viewModel
import java.io.InputStream
import java.security.ProviderException
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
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
    fun stoppingTheActivityLocks() {
        val model = show()
        unlock(model)
        assertTrue(model.unlocked)

        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)

        assertFalse(model.unlocked)
    }

    @Test
    fun recreationKeepsItUnlockedAndSecure() {
        val model = show()
        unlock(model)
        val before = composeRule.activity

        composeRule.activityRule.scenario.recreate()

        composeRule.activityRule.scenario.onActivity { recreated ->
            assertNotSame(before, recreated)
            assertSame(model, ViewModelProvider(recreated)[VaultViewModel::class.java])
            assertTrue(model.unlocked)
            recreated.setContent { Gallery(GalleryNavigation.initial()) }
        }
        composeRule.waitForIdle()
        composeRule.activityRule.scenario.onActivity { assertTrue(isSecure(it)) }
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
            onCloseViewer = {},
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
        const val Warning = "La app no tiene permiso para leer la ubicación. " +
            "Si mueves estos elementos al cofre, perderán sus datos de ubicación para siempre."
    }
}
