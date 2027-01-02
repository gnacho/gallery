package app.galeria.ui

import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.galeria.data.MediaItem
import app.galeria.ui.VaultTestSupport.waitUntil
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-w400dp-h800dp")
class CleanupScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<GalleryVisualTestActivity>()

    private val large = listOf(file(1, 60), file(2, 90))
    private var items by mutableStateOf(large + file(3, 1))
    private val cleanup = CleanupViewModel(RuntimeEnvironment.getApplication())
    private val trashed = mutableListOf<List<Long>>()

    @Test
    fun nothingIsSearchedUntilAskedFor() {
        show()
        composeRule.onNodeWithText("Search").assertExists()
        assertEquals(null, cleanup.result)
    }

    @Test
    fun largeFilesAreChosenByHandAndLeaveWhenTheyAreGone() {
        show()
        search()
        composeRule.onNodeWithText("2 files, 150.00 MB").performClick()
        composeRule.onNodeWithText("0 selected, 0 B").assertExists()
        composeRule.onNodeWithText("Move to trash").assertIsNotEnabled()

        composeRule.onNodeWithText("90.00 MB").performClick()
        composeRule.onNodeWithText("1 selected, 90.00 MB").assertExists()
        composeRule.onNodeWithText("Move to trash").performClick()
        composeRule.runOnIdle { assertEquals(listOf(listOf(2L)), trashed) }

        composeRule.runOnIdle { items = items.filter { it.id != 2L } }
        composeRule.onNodeWithText("0 selected, 0 B").assertExists()
        assertTrue(composeRule.onAllNodesWithText("90.00 MB").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun withoutTheLocationPermissionFilesAreNotCompared() {
        show()
        search()
        composeRule.onNodeWithText("Comparing files needs access to the location of your photos").assertExists()
    }

    private fun search() {
        composeRule.onNodeWithText("Search").performClick()
        waitUntil("the result") { cleanup.result != null }
    }

    private fun show() {
        composeRule.runOnUiThread {
            composeRule.activity.setContent {
                GalleryTheme {
                    CleanupScreen(cleanup, items, { files -> trashed += files.map { it.id } }, {}, {})
                }
            }
        }
    }

    private fun file(id: Long, megabytes: Long) = MediaItem(
        id, "content://media/external/video/media/$id", "$id.mp4", "video/mp4", id, sizeBytes = megabytes * 1024 * 1024,
        bucketName = "Camera",
    )
}
