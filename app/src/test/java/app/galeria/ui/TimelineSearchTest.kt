package app.galeria.ui

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import app.galeria.data.MediaItem
import app.galeria.data.MediaSelection
import app.galeria.data.SearchHistory
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w724dp-h784dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TimelineSearchTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<GalleryVisualTestActivity>()

    private val names = listOf("alpha-1.jpg", "alpha-2.jpg", "beta-3.jpg")
    private val items = names.mapIndexed { index, name ->
        MediaItem(
            id = index + 1L,
            uri = "content://media/external/images/media/${index + 1L}",
            displayName = name,
            mimeType = "image/jpeg",
            dateTakenMillis = 1_792_934_400_000L - index * 1_000L,
            width = 1200,
            height = 900,
            sizeBytes = 250_000,
            bucketId = 17,
            bucketName = "Camera",
        )
    }
    private var selection by mutableStateOf(MediaSelection())
    private var history by mutableStateOf(SearchHistory())
    private val opened = mutableListOf<String>()

    // Either description, so that only the test about the description depends on it.
    private val searchButton = hasContentDescription("Buscar") or hasContentDescription("Cerrar búsqueda")
    private val field = SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)

    @Test
    fun closingTheBarShowsEverythingAgain() {
        composeRule.setContent(timeline)
        search("alpha")
        assertShown("alpha-1.jpg", "alpha-2.jpg")

        composeRule.onNode(searchButton).performClick()

        composeRule.onNode(field).assertDoesNotExist()
        assertShown(*names.toTypedArray())
    }

    @Test
    fun reopeningStartsEmptyAndOffersTheHistory() {
        composeRule.setContent(timeline)
        search("alpha")
        composeRule.onNode(field).performImeAction()
        composeRule.onNode(searchButton).performClick()

        composeRule.onNode(searchButton).performClick()

        assertEquals("", fieldText())
        assertEquals(listOf("alpha"), history.entries)
        // A tap on the history would filter too, so it is not offered while items are selected.
        thumbnail("beta-3.jpg").performTouchInput { longClick() }
        composeRule.onNodeWithText("alpha").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Cancelar selección").performClick()
        composeRule.onNodeWithText("alpha").performClick()
        assertEquals("alpha", fieldText())
        assertShown("alpha-1.jpg", "alpha-2.jpg")
    }

    @Test
    fun selectingAResultKeepsTheFieldAndTheResults() {
        composeRule.setContent(timeline)
        search("alpha")

        thumbnail("alpha-1.jpg").performTouchInput { longClick() }

        assertEquals(setOf(1L), selection.ids)
        composeRule.onNode(field).assertIsNotEnabled()
        assertEquals("alpha", fieldText())
        assertShown("alpha-1.jpg", "alpha-2.jpg")
        composeRule.onNodeWithContentDescription("Seleccionar todo").performClick()
        composeRule.runOnIdle { assertEquals(setOf(1L, 2L), selection.ids) }

        composeRule.onNodeWithContentDescription("Cancelar selección").performClick()

        composeRule.onNode(field).assertIsEnabled()
        assertEquals("alpha", fieldText())
        assertShown("alpha-1.jpg", "alpha-2.jpg")
    }

    @Test
    fun recreationKeepsTheSearchAndClosingItStillClears() {
        composeRule.setContent(timeline)
        search("alpha")

        recreate()

        assertEquals("alpha", fieldText())
        assertShown("alpha-1.jpg", "alpha-2.jpg")
        composeRule.onNode(searchButton).performClick()
        assertShown(*names.toTypedArray())
    }

    @Test
    fun aSavedQueryWithTheBarClosedDoesNotFilter() {
        composeRule.setContent(timeline)
        search("alpha")

        var closed = 0
        recreate { saved -> closed = closeSavedBar(saved) }

        assertEquals(1, closed)
        composeRule.onNode(field).assertDoesNotExist()
        assertShown(*names.toTypedArray())
        composeRule.onNode(searchButton).performClick()
        assertEquals("", fieldText())
        assertShown(*names.toTypedArray())
    }

    @Test
    fun selectingOffersCompareOnlyForTwoAndEnlargeOpensWithoutLosingTheSelection() {
        composeRule.setContent(timeline)
        composeRule.onNodeWithContentDescription("Ampliar alpha-1.jpg").assertDoesNotExist()

        thumbnail("alpha-1.jpg").performTouchInput { longClick() }

        composeRule.onNodeWithText("1 elemento seleccionado").assertExists()
        composeRule.onNodeWithText("Comparar").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("Ampliar beta-3.jpg").performClick()
        composeRule.runOnIdle {
            assertEquals(listOf("beta-3.jpg"), opened)
            assertEquals(setOf(1L), selection.ids)
        }
        thumbnail("alpha-2.jpg").performClick()
        composeRule.onNodeWithText("Comparar").assertIsEnabled()
        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithText("Detalles").assertDoesNotExist()
        composeRule.onNodeWithText("Mover a álbum").assertExists()
    }

    @Test
    fun theButtonSaysWhatItDoes() {
        composeRule.setContent(timeline)
        composeRule.onNodeWithContentDescription("Buscar").performClick()
        composeRule.onNodeWithContentDescription("Buscar").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Cerrar búsqueda").performClick()
        composeRule.onNodeWithContentDescription("Buscar").assertExists()
    }

    @Test
    fun closingTheBarInsideAnAlbumShowsEverythingAgain() {
        composeRule.setContent {
            GalleryTheme(dynamicColor = false, darkTheme = true) {
                AlbumsScreen(
                    items = emptyList(), favoriteItems = items, trashItems = emptyList(), expanded = true,
                    selection = selection, onSelection = { selection = it }, onOpen = {}, onRetry = {},
                    onShare = {}, onTrash = {}, onFavorite = {}, onDelete = {}, onCreateAlbum = {},
                    onMoveToAlbum = {}, onCopyToAlbum = {}, onHideAlbum = {}, customAlbumNames = emptySet(),
                    onRenameAlbum = {}, onDeleteAlbum = {}, onPrivate = {}, onOpenPrivate = {}, onMap = {},
                    onPeople = {}, onSettings = {},
                )
            }
        }
        composeRule.onNodeWithText("Favoritos").performClick()
        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithText("Buscar").performClick()
        composeRule.onNode(field).performTextInput("alpha")
        assertShown("alpha-1.jpg", "alpha-2.jpg")

        composeRule.onNode(searchButton).performClick()

        assertShown(*names.toTypedArray())
    }

    // One lambda for both activities: Compose finds the saved state by the place the content was composed from.
    private val timeline: @Composable () -> Unit = {
        GalleryTheme(dynamicColor = false, darkTheme = true) {
            TimelineScreen(
                title = "Fotos", items = items, expanded = true, selection = selection, history = history,
                onHistory = { history = it }, onSelection = { selection = it }, onOpen = { opened += it.displayName }, onRetry = {},
                onShare = {}, onTrash = {}, onFavorite = {}, onDelete = {}, onCreateAlbum = {},
                onMoveToAlbum = {}, onCopyToAlbum = {}, onPrivate = {}, onMap = {}, onPeople = {}, onSettings = {},
            )
        }
    }

    private fun search(text: String) {
        composeRule.onNode(searchButton).performClick()
        composeRule.onNode(field).performTextInput(text)
    }

    private fun fieldText() = composeRule.onNode(field).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun thumbnail(name: String) = composeRule.onNodeWithContentDescription("Miniatura de $name")

    private fun assertShown(vararg expected: String) {
        names.forEach { name ->
            if (name in expected) thumbnail(name).assertExists() else thumbnail(name).assertDoesNotExist()
        }
    }

    /** Destroys the activity and restores a new one from its saved bundle, which [onSaved] may change in between. */
    private fun recreate(onSaved: (Bundle) -> Unit = {}) {
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            // Compose reads its saved state when the content is set, so it is set while the activity is created.
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) =
                (activity as ComponentActivity).setContent(content = timeline)
            // ComponentActivity adds the Compose state after the plain "saved" callback, so only this one sees it.
            override fun onActivityPostSaveInstanceState(activity: Activity, outState: Bundle) = onSaved(outState)
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        val application = RuntimeEnvironment.getApplication()
        application.registerActivityLifecycleCallbacks(callbacks)
        try {
            composeRule.activityRule.scenario.recreate()
        } finally {
            application.unregisterActivityLifecycleCallbacks(callbacks)
        }
        composeRule.waitForIdle()
    }

    /** Turns the saved "bar is open" into "closed", the state older versions could save. Returns how many it changed. */
    @Suppress("DEPRECATION", "UNCHECKED_CAST")
    private fun closeSavedBar(bundle: Bundle): Int = bundle.keySet().sumOf { key ->
        when (val value = bundle.get(key)) {
            is Bundle -> closeSavedBar(value)
            is ArrayList<*> -> {
                val open = value.indices.filter { (value[it] as? MutableState<*>)?.value == true }
                open.forEach { (value as ArrayList<Any?>)[it] = mutableStateOf(false) }
                open.size
            }
            else -> 0
        }
    }
}
