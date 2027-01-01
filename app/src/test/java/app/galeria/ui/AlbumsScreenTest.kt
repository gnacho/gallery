package app.galeria.ui

import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.galeria.data.MediaItem
import app.galeria.data.MediaSelection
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
        composeRule.onNodeWithText("Otros álbumes").assertDoesNotExist()

        thumbnail(3).performTouchInput { longClick() }
        composeRule.onNodeWithText("Anclar").performClick()

        composeRule.onNodeWithText("Otros álbumes").assertExists()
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

    private var sort by mutableStateOf<SortOrder?>(null)
    private var pinned by mutableStateOf(emptySet<Long>())

    private fun show() {
        composeRule.setContent {
            GalleryTheme(dynamicColor = false, darkTheme = true) {
                AlbumsScreen(
                    items = items, favoriteItems = emptyList(), trashItems = trash, expanded = true,
                    selection = MediaSelection(), onSelection = {}, onOpen = {}, onRetry = {},
                    onShare = {}, onTrash = {}, onFavorite = {}, onDelete = {}, onCreateAlbum = {},
                    onMoveToAlbum = {}, onCopyToAlbum = {}, onHideAlbum = {}, customAlbumNames = emptySet(),
                    onRenameAlbum = {}, onDeleteAlbum = {}, onPrivate = {}, onOpenPrivate = {}, onMap = {},
                    onPeople = {}, onSettings = {}, pinnedAlbums = pinned,
                    onTogglePin = { pinned = if (it in pinned) pinned - it else pinned + it },
                    albumSort = sort, onAlbumSort = { sort = it },
                )
            }
        }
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
