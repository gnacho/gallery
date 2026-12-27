package app.galeria

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.os.Parcel
import android.provider.MediaStore
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.ViewModelProvider
import app.galeria.ui.VaultTestSupport.waitUntil
import kotlin.math.abs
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

/** What a dead process saved for its viewer is dropped, and does not pile up in every later save. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w400dp-h800dp")
class ViewerSavedStateTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Test
    fun savedStateDoesNotGrowWhenEveryProcessDiesWithTheViewerOpen() {
        val sizes = sizesOfDeaths { true }

        // The first has nothing from an earlier process, so the comparison starts at the second.
        assertStable(sizes.drop(1))
    }

    @Test
    fun leftoverOfAViewerThatIsNotReopenedStaysConstant() {
        val sizes = sizesOfDeaths { death -> death == 0 }

        assertStable(sizes.drop(1))
    }

    @Test
    fun savedStateDoesNotGrowWhenTheViewerIsReopenedOnlySometimes() {
        val sizes = sizesOfDeaths { death -> death % 2 == 0 }

        assertStable(sizes.drop(2).filterIndexed { index, _ -> index % 2 == 0 })
        assertStable(sizes.drop(1).filterIndexed { index, _ -> index % 2 == 0 })
    }

    /** A few bytes of difference are a number or a key that is written with another length. */
    private fun assertStable(sizes: List<Int>) =
        assertTrue(sizes.all { abs(it - sizes.first()) < 512 }, "bytes saved by each process: $sizes")

    /** The bytes saved by each of eight processes, one restored from the other, that die one after the other. */
    private fun sizesOfDeaths(opensViewer: (Int) -> Boolean): List<Int> {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.ACCESS_MEDIA_LOCATION,
        )
        Robolectric.setupContentProvider(MainActivityProcessDeathTest.SmallLibrary::class.java, MediaStore.AUTHORITY)
        var saved: Bundle? = null
        val sizes = List(8) { death ->
            val controller = start(saved)
            if (opensViewer(death)) openVideo(controller)
            val state = Bundle()
            controller.pause().stop().saveInstanceState(state).destroy()
            composeRule.waitForIdle()
            saved = state
            sizeOf(state)
        }
        println("WP57 saved bytes: $sizes")
        return sizes
    }

    private fun start(saved: Bundle?): ActivityController<MainActivity> {
        val controller = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN))
        if (saved == null) controller.setup() else controller.setup(saved)
        composeRule.waitForIdle()
        waitUntil("the library") { !modelOf(controller).isLoading }
        composeRule.waitForIdle()
        return controller
    }

    private fun openVideo(controller: ActivityController<MainActivity>) {
        composeRule.runOnUiThread {
            val model = modelOf(controller)
            model.openViewer(model.state.sections.flatMap { it.items }.single { it.displayName == "video.mp4" })
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("video.mp4").assertIsDisplayed()
    }

    private fun modelOf(controller: ActivityController<MainActivity>) =
        ViewModelProvider(controller.get())[GalleryViewModel::class.java]

    private fun sizeOf(bundle: Bundle): Int {
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(bundle)
            return parcel.dataSize()
        } finally {
            parcel.recycle()
        }
    }
}
