package app.galeria.ui

import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import app.galeria.data.AlbumGrouper
import app.galeria.data.MediaItem
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w400dp-h800dp")
class CustomizeAlbumsScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<GalleryVisualTestActivity>()

    private val albums = AlbumGrouper.group(listOf("Uno", "Dos", "Tres", "Cuatro").mapIndexed { index, name -> media(index + 1L, name) })
    private var pinned by mutableStateOf(listOf(1L, 2L, 3L))
    private var hidden by mutableStateOf(setOf(4L))

    @Test
    fun draggingAnAlbumMovesItAndSavesOnce() {
        show()
        val from = center("Uno")
        val to = center("Tres")

        composeRule.onNodeWithText("Uno").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            repeat(10) { moveBy((to - from) / 10f) }
            up()
        }

        composeRule.runOnIdle { assertEquals(listOf(listOf(2L, 3L, 1L)), orders) }
    }

    @Test
    fun anAlbumMovesWithoutDragging() {
        show()
        assertEquals(listOf("Bajar"), actions("Uno").map { it.label })
        assertEquals(listOf("Subir"), actions("Tres").map { it.label })

        composeRule.runOnIdle { actions("Dos").first { it.label == "Subir" }.action() }

        composeRule.runOnIdle { assertEquals(listOf(2L, 1L, 3L), pinned) }
    }

    @Test
    fun albumsAreAddedRemovedAndRestored() {
        show()
        composeRule.onNodeWithContentDescription("Desanclar Dos").performClick()
        composeRule.runOnIdle { assertEquals(listOf(1L, 3L), pinned) }
        composeRule.onNodeWithContentDescription("Anclar Dos").performClick()
        composeRule.runOnIdle { assertEquals(listOf(1L, 3L, 2L), pinned) }

        composeRule.onNodeWithText("Restaurar valores por defecto").performClick()
        composeRule.onNodeWithText("Restaurar").performClick()

        composeRule.runOnIdle {
            assertEquals(emptyList(), pinned)
            assertEquals(setOf(4L), hidden)
        }
    }

    @Test
    fun aHiddenAlbumIsListedByNameAndTheTabOutlivesTheActivity() {
        show()
        composeRule.onNodeWithText("Cuatro").assertDoesNotExist()
        composeRule.onNodeWithText("Visualización de álbum").performClick()

        composeRule.activityRule.scenario.recreate()
        show()

        composeRule.onNodeWithText("Cuatro").assertIsOff().performClick()
        composeRule.runOnIdle { assertEquals(emptySet(), hidden) }
    }

    private val orders = mutableListOf<List<Long>>()

    private val content: @Composable () -> Unit = {
        GalleryTheme(dynamicColor = false, darkTheme = true) {
            CustomizeAlbumsScreen(
                albums = albums.filter { it.id !in hidden }, listed = albums, pinned = pinned, hidden = hidden,
                onTogglePin = { pinned = if (it in pinned) pinned - it else pinned + it },
                onOrder = {
                    orders += it
                    pinned = it
                },
                onRestore = { pinned = emptyList() },
                onToggleHidden = { hidden = if (it in hidden) hidden - it else hidden + it },
                onClose = {},
            )
        }
    }

    private fun show() {
        composeRule.activityRule.scenario.onActivity { it.setContent(content = content) }
        composeRule.waitForIdle()
    }

    private fun center(name: String): Offset = composeRule.onNodeWithText(name).fetchSemanticsNode().boundsInRoot.center

    private fun actions(name: String) =
        composeRule.onNodeWithText(name).fetchSemanticsNode().config[SemanticsActions.CustomActions]

    private fun media(id: Long, album: String) = MediaItem(
        id = id, uri = "content://media/external/file/$id", displayName = "photo-$id", mimeType = "image/jpeg",
        dateTakenMillis = 1_000_000L - id, bucketId = id, bucketName = album,
    )
}
