package app.galeria.ui

import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.galeria.data.AlbumGrid
import app.galeria.data.MediaItem
import app.galeria.data.MediaSelection
import app.galeria.data.PersonGroup
import app.galeria.data.SortOrder
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An open album shows what the library has now, not what it had when the album was opened. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w724dp-h784dp-xxhdpi")
class AlbumsScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<GalleryVisualTestActivity>()

    private val beach = listOf(media(1, "Playa"), media(2, "Playa"))
    private val city = media(3, "Ciudad")
    private var items by mutableStateOf(beach + city)
    private var trash by mutableStateOf(listOf(media(4, "Playa").copy(isTrashed = true)))

    @Test
    fun openAlbumDropsAnItemThatLeft() {
        show()
        thumbnail(1).performClick()
        thumbnail(2).assertExists()

        composeRule.runOnIdle { items = listOf(beach[0], city) }

        thumbnail(1).assertExists()
        thumbnail(2).assertDoesNotExist()
        composeRule.onNodeWithText("Álbumes").assertDoesNotExist()
    }

    @Test
    fun openAlbumWithoutItemsGoesBackToTheAlbums() {
        show()
        thumbnail(1).performClick()
        composeRule.onNodeWithText("Álbumes").assertDoesNotExist()

        composeRule.runOnIdle { items = listOf(city) }

        composeRule.onNodeWithText("Álbumes").assertExists()
        composeRule.onNodeWithText("Ciudad").assertExists()
        thumbnail(1).assertDoesNotExist()

        // Closed, not hidden: the album does not open by itself when it has items again.
        composeRule.runOnIdle { items = beach + city }
        composeRule.onNodeWithText("Álbumes").assertExists()
    }

    @Test
    fun emptiedTrashGoesBackToTheAlbums() {
        show()
        composeRule.onNodeWithText("Eliminados recientemente").performClick()
        composeRule.onNodeWithText("Vaciar papelera").assertExists()

        composeRule.runOnIdle { trash = emptyList() }

        composeRule.onNodeWithText("Vaciar papelera").assertDoesNotExist()
        composeRule.onNodeWithText("Álbumes").assertExists()
    }

    @Test
    fun trashThatIsAlreadyEmptyStillOpens() {
        trash = emptyList()
        show()

        composeRule.onNodeWithText("Eliminados recientemente").performClick()

        composeRule.onNodeWithText("Álbumes").assertDoesNotExist()
    }

    @Test
    fun longPressPinsAnAlbumAndTheOthersGoBelow() {
        show()
        composeRule.onNodeWithText("Otros").assertDoesNotExist()

        thumbnail(3).performTouchInput { longClick() }
        composeRule.onNodeWithText("Anclar").performClick()

        composeRule.onNodeWithText("Otros").assertExists()
        thumbnail(3).performTouchInput { longClick() }
        composeRule.onNodeWithText("Desanclar").assertExists()
    }

    @Test
    fun theSortButtonOfAnAlbumReordersIt() {
        show()
        thumbnail(1).performClick()
        composeRule.onNodeWithContentDescription("Ordenar").performClick()

        composeRule.onNodeWithText("Más antiguos primero").performClick()

        composeRule.runOnIdle { assertEquals(SortOrder.DATE_ASC, sort) }
        val newer = thumbnail(1).fetchSemanticsNode().positionInRoot.x
        val older = thumbnail(2).fetchSemanticsNode().positionInRoot.x
        assertTrue(older < newer)
    }

    @Test
    fun theBackButtonOfAnAlbumGoesBackToTheAlbums() {
        show()
        thumbnail(1).performClick()

        composeRule.onNodeWithContentDescription("Volver").performClick()

        composeRule.onNodeWithText("Álbumes").assertExists()
    }

    @Test
    fun thePinnedAlbumsFollowTheirOrder() {
        pinned = listOf(city.bucketId, beach[0].bucketId)
        show()

        assertTrue(x("Ciudad") < x("Playa"))
        composeRule.runOnIdle { pinned = pinned.reversed() }
        assertTrue(x("Playa") < x("Ciudad"))
    }

    @Test
    fun onlyTheSectionsWithContentsAreThere() {
        show()
        listOf("Personas", "Lugares", "Creaciones", "Otros").forEach { composeRule.onNodeWithText(it).assertDoesNotExist() }

        composeRule.runOnIdle { sections = AlbumSections(people = listOf(PersonGroup("Ana", beach))) }

        composeRule.onNodeWithText("Ana").assertExists()
        composeRule.onNodeWithText("Personas").performClick()
        composeRule.runOnIdle { assertEquals(listOf("people"), opened) }
        composeRule.onNodeWithText("Creaciones").assertDoesNotExist()
    }

    @Test
    fun theArrowOfTheCreationsOpensThemAll() {
        sections = AlbumSections(creations = beach)
        show()

        composeRule.onNodeWithText("Creaciones").performClick()

        composeRule.onNodeWithText("Álbumes").assertDoesNotExist()
        composeRule.onNodeWithText("Creaciones").assertExists()
        composeRule.onNodeWithContentDescription("Volver").performClick()
        composeRule.onNodeWithText("Álbumes").assertExists()
    }

    @Test
    fun theRestOfTheAlbumsOpensAndOutlivesTheActivity() {
        pinned = listOf(city.bucketId)
        show()
        composeRule.onNodeWithText("Otros").performClick()
        composeRule.onNodeWithText("Álbumes").assertDoesNotExist()
        composeRule.onNodeWithText("Playa").assertExists()

        composeRule.activityRule.scenario.recreate()
        show()

        composeRule.onNodeWithText("Álbumes").assertDoesNotExist()
        composeRule.onNodeWithText("Playa").assertExists()
    }

    @Test
    fun theMenuChangesTheGrid() {
        show()
        val before = x("Ciudad") - x("Playa")
        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithContentDescription("Cuadrícula pequeña").performClick()

        composeRule.runOnIdle { assertEquals(AlbumGrid.SMALL, grid) }
        assertTrue(x("Ciudad") - x("Playa") < before)
    }

    private val opened = mutableListOf<String>()

    private fun x(text: String) = composeRule.onNodeWithText(text).fetchSemanticsNode().positionInRoot.x

    private var sort by mutableStateOf<SortOrder?>(null)
    private var pinned by mutableStateOf(emptyList<Long>())
    private var sections by mutableStateOf(AlbumSections())
    private var grid by mutableStateOf(AlbumGrid.LARGE)

    // One lambda for both activities: Compose finds the saved state by the place the content was composed from.
    private val content: @Composable () -> Unit = {
        GalleryTheme(dynamicColor = false, darkTheme = true) {
            AlbumsScreen(
                items = items, favoriteItems = emptyList(), trashItems = trash, expanded = true,
                selection = MediaSelection(), onSelection = {}, onOpen = {}, onRetry = {},
                onShare = {}, onTrash = {}, onFavorite = {}, onDelete = {}, onCreateAlbum = {},
                onMoveToAlbum = {}, onCopyToAlbum = {}, onHideAlbum = {}, customAlbumNames = emptySet(),
                onRenameAlbum = {}, onDeleteAlbum = {}, onPrivate = {}, onOpenPrivate = {}, onMap = {},
                onPeople = { opened += "people" }, onSettings = {}, pinnedAlbums = pinned,
                onTogglePin = { pinned = if (it in pinned) pinned - it else pinned + it },
                albumSort = sort, onAlbumSort = { sort = it },
                sections = sections, grid = grid, onGrid = { grid = it },
            )
        }
    }

    private fun show() {
        composeRule.activityRule.scenario.onActivity { it.setContent(content = content) }
        composeRule.waitForIdle()
    }

    private fun thumbnail(id: Long) = composeRule.onNodeWithContentDescription("Miniatura de photo-$id")

    private fun media(id: Long, album: String) = MediaItem(
        id = id,
        uri = "content://media/external/file/$id",
        displayName = "photo-$id",
        mimeType = "image/jpeg",
        dateTakenMillis = 1_000_000L - id,
        bucketId = album.hashCode().toLong(),
        bucketName = album,
    )
}
