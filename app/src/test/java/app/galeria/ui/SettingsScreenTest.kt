package app.galeria.ui

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.provider.MediaStore
import android.view.ViewGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.core.view.children
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import app.galeria.GalleryViewModel
import app.galeria.MainActivity
import app.galeria.data.GallerySettings
import app.galeria.data.GallerySettingsStore
import app.galeria.ui.VaultTestSupport.waitUntil
import app.galeria.ui.ViewerSourceTest.Library
import app.galeria.ui.ViewerSourceTest.Row
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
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

/** Each option in the whole app: what it does as soon as it is touched, and what is there without it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w400dp-h800dp")
class SettingsScreenTest {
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
        if (::controller.isInitialized) composeRule.runOnUiThread { model.updateSettings(GallerySettings()) }
    }

    @Test
    fun everySwitchIsAWholeRowThatSavesWhatItShows() {
        start(Row(1))
        openSettings()
        val defaults = GallerySettings()
        mapOf(
            "Mostrar vídeos en Fotos" to defaults.copy(showVideos = false),
            "Filtro inteligente" to defaults.copy(hideSmallImages = true),
            "Girar siempre en el visor" to defaults.copy(rotateViewer = true),
            "Reproducción automática de vídeo" to defaults.copy(autoplayVideos = true),
            "Mostrar en columna" to defaults.copy(sidePanel = false),
            "Color dinámico" to defaults.copy(dynamicColor = true),
            "Recuerdos" to defaults.copy(memories = false),
            "Mostrar Privado en Álbumes" to defaults.copy(privateEntry = false),
        ).forEach { (title, changed) ->
            val row = composeRule.onNodeWithText(title).performScrollTo()
            row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).assertHeightIsAtLeast(48.dp)

            row.performClick()
            assertEquals(changed, saved(), title)
            if (title in listOf("Mostrar vídeos en Fotos", "Mostrar en columna", "Recuerdos", "Mostrar Privado en Álbumes")) {
                row.assertIsOff()
            } else {
                row.assertIsOn()
            }

            row.performClick()
            assertEquals(defaults, saved(), title)
        }
    }

    @Test
    fun theOptionsFromBeforeAreStillThere() {
        start(Row(1))
        openSettings()

        composeRule.onNodeWithText("Nombre (A-Z)").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Intervalo de presentación").assertExists()
        composeRule.onNodeWithText("No hay álbumes ocultos.").assertExists()

        assertEquals("NAME_ASC", saved().sortOrder.name)
    }

    @Test
    fun settingsStayOpenWhenThePhoneIsFolded() {
        start(Row(1))
        openSettings()

        fold("w656dp")

        composeRule.onNodeWithText("Filtro inteligente").assertExists()
    }

    @Test
    fun aboutOpensTheRepositoryAndItsIssuesInTheBrowser() {
        start(Row(1))
        openSettings()
        composeRule.onNodeWithText("Acerca de Galería").assertExists()

        for ((title, url) in listOf(
            "Licencia" to "https://github.com/gnacho/gallery/blob/main/LICENSE",
            "Código fuente" to "https://github.com/gnacho/gallery",
            "Comentarios" to "https://github.com/gnacho/gallery/issues",
        )) {
            composeRule.onNodeWithText(title).performScrollTo().performClick()
            val intent = shadowOf(controller.get()).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals(url, intent.dataString)
        }
    }

    @Test
    fun theViewerFollowsTheSystemUnlessItIsToldToRotate() {
        start(Row(1), Row(2))
        tap(1)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, controller.get().requestedOrientation)
        back()

        set { it.copy(rotateViewer = true) }
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, controller.get().requestedOrientation)
        tap(1)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR, controller.get().requestedOrientation)

        fold("w800dp")
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR, controller.get().requestedOrientation)
        back()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, controller.get().requestedOrientation)
    }

    @Test
    fun theEditorOverTheViewerDoesNotRotateByItself() {
        start(Row(1))
        set { it.copy(rotateViewer = true) }
        tap(1)

        composeRule.onNodeWithText("Editar").performClick()
        composeRule.waitForIdle()

        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, controller.get().requestedOrientation)
    }

    @Test
    fun withoutTheSidePanelAWideScreenHasTheWholeBottomBar() {
        RuntimeEnvironment.setQualifiers("+w656dp")
        start(Row(1, album = "Playa"))
        composeRule.onNodeWithContentDescription("Plegar el panel").assertExists()

        set { it.copy(sidePanel = false) }

        composeRule.onNodeWithContentDescription("Plegar el panel").assertDoesNotExist()
        // One way to search, in the bar and not also in the header.
        composeRule.onNodeWithContentDescription("Buscar").performClick()
        composeRule.onNode(hasSetTextAction()).assertExists()
        back()
        composeRule.onNodeWithTag("nav_Create").performClick()
        composeRule.onNodeWithTag("nav_Albums").performClick()
        composeRule.onNodeWithText("Favoritos").assertExists()

        set { it.copy(sidePanel = true) }

        composeRule.onNodeWithContentDescription("Plegar el panel").assertExists()
    }

    @Test
    fun videosWaitUnlessTheyAreToldToPlay() {
        start(Row(1), Row(2, video = true), Row(3))
        tap(2)
        assertFalse(playing())
        back()
        set { it.copy(autoplayVideos = true) }

        tap(2)

        assertTrue(playing())
    }

    @Test
    fun aVideoPlaysWhenItIsSwipedToAndEachTimeItComesBack() {
        start(Row(1), Row(2, video = true), Row(3))
        set { it.copy(autoplayVideos = true) }
        tap(1)

        composeRule.onRoot().performTouchInput { swipeLeft() }
        assertTrue(playing())
        composeRule.onRoot().performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onRoot().performTouchInput { swipeRight() }

        assertTrue(playing())
    }

    @Test
    fun aVideoPausedByHandStaysPausedWhenThePhoneIsFolded() {
        start(Row(2, video = true))
        set { it.copy(autoplayVideos = true) }
        tap(2)
        composeRule.runOnUiThread { player().pause() }

        fold("w656dp")

        assertFalse(playing())
    }

    @Test
    fun memoriesLeaveTheAlbumsAndComeBack() {
        start(Row(1, aged = true), Row(2))
        openAlbums()
        composeRule.onNodeWithText("Recuerdos").assertExists()

        set { it.copy(memories = false) }
        composeRule.onNodeWithText("Recuerdos").assertDoesNotExist()

        set { it.copy(memories = true) }
        composeRule.onNodeWithText("Recuerdos").assertExists()
    }

    @Test
    fun theWayToTheAnnualSummaryLeavesWithTheMemories() {
        start(Row(1))
        openAlbums()
        composeRule.onNodeWithText("Recuerdos").assertExists()

        set { it.copy(memories = false) }

        composeRule.onNodeWithText("Recuerdos").assertDoesNotExist()
    }

    @Test
    fun theHiddenPrivateEntryComesBackFromSettings() {
        start(Row(1))
        set { it.copy(privateEntry = false) }
        openAlbums()
        composeRule.onNodeWithText("Privado").assertDoesNotExist()

        openSettings()
        composeRule.onNodeWithText("Mostrar Privado en Álbumes").performScrollTo().assertIsOff().performClick()
        back()

        composeRule.onNodeWithText("Privado").assertExists()
    }

    @Test
    fun smallImagesLeavePhotosButNotTheirAlbumNorSearch() {
        start(
            Row(1, album = "Camera", side = 200, path = "DCIM/Camera/"),
            Row(2, album = "Screenshots", side = 200, path = "Pictures/Screenshots/"),
            Row(3, album = "Stickers", side = 200),
            Row(4, album = "Stickers"),
        )
        for (id in 1L..4L) assertShown(id)

        set { it.copy(hideSmallImages = true) }

        for (id in listOf(1L, 2L, 4L)) assertShown(id)
        assertHidden(3)
        composeRule.onNodeWithContentDescription("Buscar").performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("photo-3")
        composeRule.waitForIdle()
        tap(3)
        assertEquals(ViewerSource.Searchable, model.state.viewerSource)
        composeRule.onNode(showsItem("photo-3.jpg")).assertExists()
        back()
        back()
        assertNull(model.state.viewerItem)
        openAlbums()
        composeRule.onNodeWithText("Stickers").performClick()
        composeRule.waitForIdle()
        assertShown(3)
        assertShown(4)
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

    /** What the switch does, which has its own test. */
    private fun set(change: (GallerySettings) -> GallerySettings) {
        composeRule.runOnUiThread { model.updateSettings(change(model.settings)) }
        composeRule.waitForIdle()
    }

    private fun saved() = GallerySettingsStore(model.getApplication()).load()

    private fun openSettings() {
        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithText("Ajustes").performClick()
        composeRule.waitForIdle()
    }

    private fun openAlbums() {
        composeRule.onNodeWithTag("nav_Albums").performClick()
        composeRule.waitForIdle()
    }

    private fun tap(id: Long) {
        composeRule.onNodeWithContentDescription("Miniatura de photo-$id.jpg").performClick()
        composeRule.waitForIdle()
    }

    private fun back() {
        composeRule.runOnUiThread { controller.get().onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    private fun playing(): Boolean {
        composeRule.waitForIdle()
        return composeRule.runOnUiThread { player().playWhenReady }
    }

    private fun player(): Player {
        val views = ArrayDeque(listOf(controller.get().window.decorView))
        while (views.isNotEmpty()) {
            val view = views.removeFirst()
            if (view is PlayerView) return checkNotNull(view.player)
            if (view is ViewGroup) views += view.children
        }
        error("No PlayerView on screen")
    }

    private fun assertShown(id: Long) = composeRule.onNodeWithContentDescription("Miniatura de photo-$id.jpg").assertExists()

    private fun assertHidden(id: Long) = composeRule.onNodeWithContentDescription("Miniatura de photo-$id.jpg").assertDoesNotExist()
}
