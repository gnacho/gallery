package app.galeria.ui

import android.Manifest
import android.app.Activity
import android.provider.MediaStore
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import app.galeria.data.GallerySettings
import app.galeria.data.MediaItem
import app.galeria.ui.VaultTestSupport.item
import java.io.InputStream
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The requests that start in a dialog with a text field, which never gets idle at the size of [ViewerSourceTest], or in the vault. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w724dp-h784dp-xxhdpi")
class ViewerRequestsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<GalleryVisualTestActivity>()

    private lateinit var library: ViewerSourceTest.Library
    private lateinit var vault: VaultViewModel
    private val copy = CountDownLatch(1)
    private val requests = mutableListOf<Int>()
    private val registry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            requests += requestCode
        }
    }
    private val registryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = registry
    }

    @Before
    fun setUp() {
        library = Robolectric.setupContentProvider(ViewerSourceTest.Library::class.java, MediaStore.AUTHORITY)
    }

    @After
    fun endCopy() = copy.countDown()

    @Test
    fun refusedRenameShowsAMessageAndIsNotDoneByALaterRequest() {
        show(MediaItem(1, "${MediaStore.Images.Media.EXTERNAL_CONTENT_URI}/1", "photo-1.jpg", "image/jpeg", null))
        library.refusal = IllegalArgumentException("refused")
        choose("Cambiar nombre")
        composeRule.onNode(hasSetTextAction()).performTextReplacement("beach")
        composeRule.onNodeWithText("Aceptar").performClick()
        composeRule.onNodeWithText("No se pudo renombrar").assertExists()
        composeRule.onNodeWithText("Cerrar").performClick()

        library.refusal = null
        composeRule.onNodeWithText("Favorito").performClick()
        composeRule.runOnUiThread { registry.dispatchResult(requests.single(), ActivityResult(Activity.RESULT_OK, null)) }
        composeRule.waitForIdle()

        assertEquals(emptyList(), library.renamed)
    }

    @Test
    fun grantedRenameThatFailsIsNotSaidToBeDone() {
        show(MediaItem(1, "${MediaStore.Images.Media.EXTERNAL_CONTENT_URI}/1", "photo-1.jpg", "image/jpeg", null))
        choose("Cambiar nombre")
        composeRule.onNode(hasSetTextAction()).performTextReplacement("beach")
        composeRule.onNodeWithText("Aceptar").performClick()
        library.updateFailure = IllegalStateException("invalid name")

        composeRule.runOnUiThread { registry.dispatchResult(requests.single(), ActivityResult(Activity.RESULT_OK, null)) }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("No se pudo renombrar").assertExists()
        composeRule.onNodeWithText("Operación confirmada").assertDoesNotExist()
    }

    @Test
    fun renameSurvivesARecreationWhileTheSystemAsks() {
        val restoration = StateRestorationTester(composeRule)
        show(
            MediaItem(1, "${MediaStore.Images.Media.EXTERNAL_CONTENT_URI}/1", "photo-1.jpg", "image/jpeg", null),
            setContent = restoration::setContent,
        )
        choose("Cambiar nombre")
        composeRule.onNode(hasSetTextAction()).performTextReplacement("beach")
        composeRule.onNodeWithText("Aceptar").performClick()

        restoration.emulateSavedInstanceStateRestore()
        composeRule.runOnUiThread { registry.dispatchResult(requests.single(), ActivityResult(Activity.RESULT_OK, null)) }
        composeRule.waitForIdle()

        assertEquals(listOf("beach.jpg"), library.renamed.toList())
    }

    @Test
    fun moveSurvivesARecreationWhileTheSystemAsks() {
        val restoration = StateRestorationTester(composeRule)
        show(
            MediaItem(1, "${MediaStore.Images.Media.EXTERNAL_CONTENT_URI}/1", "photo-1.jpg", "image/jpeg", null),
            open = false,
            setContent = restoration::setContent,
        )
        composeRule.onNodeWithContentDescription("Miniatura de photo-1.jpg").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithText("Mover a álbum").performClick()
        composeRule.onNode(hasSetTextAction()).performTextReplacement("Playa")
        composeRule.onNodeWithText("Mover").performClick()

        restoration.emulateSavedInstanceStateRestore()
        composeRule.runOnUiThread { registry.dispatchResult(requests.single(), ActivityResult(Activity.RESULT_OK, null)) }
        composeRule.waitUntil(20_000) { library.moved.isNotEmpty() }

        assertEquals(listOf("Pictures/Playa/"), library.moved.toList())
    }

    @Test
    fun moveFromTheViewerAppliesToItsItemAfterARecreation() {
        val restoration = StateRestorationTester(composeRule)
        show(
            MediaItem(1, "${MediaStore.Images.Media.EXTERNAL_CONTENT_URI}/1", "photo-1.jpg", "image/jpeg", null),
            setContent = restoration::setContent,
        )
        choose("Mover")
        composeRule.onNode(hasSetTextAction()).performTextReplacement("Playa")

        restoration.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("Mover").performClick()
        composeRule.runOnUiThread { registry.dispatchResult(requests.single(), ActivityResult(Activity.RESULT_OK, null)) }
        composeRule.waitUntil(20_000) { library.moved.isNotEmpty() }

        assertEquals(listOf("Pictures/Playa/"), library.moved.toList())
    }

    @Test
    fun refusedMoveShowsAMessageAndIsNotDoneByALaterRequest() {
        show(MediaItem(1, "${MediaStore.Images.Media.EXTERNAL_CONTENT_URI}/1", "photo-1.jpg", "image/jpeg", null), open = false)
        composeRule.onNodeWithContentDescription("Miniatura de photo-1.jpg").performTouchInput { longClick() }
        composeRule.waitForIdle()
        library.refusal = IllegalArgumentException("refused")
        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithText("Mover a álbum").performClick()
        composeRule.onNode(hasSetTextAction()).performTextReplacement("Playa")
        composeRule.onNodeWithText("Mover").performClick()
        composeRule.onNodeWithText("No se pudo solicitar acceso de escritura").assertExists()

        library.refusal = null
        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithText("Favoritos").performClick()
        composeRule.runOnUiThread { registry.dispatchResult(requests.single(), ActivityResult(Activity.RESULT_OK, null)) }
        composeRule.waitForIdle()

        // A move would run in the background, and say so instead.
        composeRule.onNodeWithText("Operación confirmada").assertExists()
        assertEquals(emptyList(), library.moved)
    }

    @Test
    fun slideshowWaitsWhileTheItemIsCopiedToPrivate() {
        shadowOf(VaultTestSupport.application).grantPermissions(Manifest.permission.ACCESS_MEDIA_LOCATION)
        show(*Array(3) { blocked("photo-${it + 1}.jpg") })
        choose("Presentación")
        choose("Mover a privado")

        composeRule.mainClock.advanceTimeBy(9_000)

        composeRule.onNode(showsItem("photo-1.jpg")).assertExists()
    }

    /** The slideshow waits for as long as [importing] is set. No node can be found while the activity is not resumed. */
    @Test
    fun copyToPrivateLastsUntilTheSystemIsAskedAboutTheOriginals() {
        shadowOf(VaultTestSupport.application).grantPermissions(Manifest.permission.ACCESS_MEDIA_LOCATION)
        show(*Array(3) { blocked("photo-${it + 1}.jpg") })
        choose("Presentación")
        choose("Mover a privado")

        // The system is not asked until the gallery is in front again.
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        copy.countDown()
        VaultTestSupport.waitUntil("the copy") { vault.pendingImport != null && vault.operation == null }

        assertNotNull(vault.importing)
        assertEquals(emptyList(), requests)

        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitForIdle()

        assertEquals(1, requests.size)
        assertNull(vault.importing)
        composeRule.onNode(showsItem("photo-1.jpg")).assertExists()
    }

    private fun blocked(name: String) = item(name) {
        object : InputStream() {
            override fun read(): Int {
                copy.await()
                return -1
            }
        }
    }

    private fun choose(action: String) {
        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithText(action).performClick()
        composeRule.waitForIdle()
    }

    private fun show(
        vararg items: MediaItem,
        open: Boolean = true,
        setContent: (@Composable () -> Unit) -> Unit = composeRule::setContent,
    ) {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = VaultTestSupport.viewModel() as T
        }
        composeRule.runOnUiThread { vault = ViewModelProvider(composeRule.activity, factory)[VaultViewModel::class.java] }
        val loaded = GalleryNavigation.mediaLoaded(GalleryNavigation.initial(), items.toList(), ZoneId.systemDefault())
        setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) {
                GalleryApp(
                    state = if (open) GalleryNavigation.openViewer(loaded, items.first()) else loaded,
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
        }
        composeRule.waitForIdle()
    }
}
