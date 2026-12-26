package app.galeria.ui

import android.content.ContentProvider
import android.content.ContentValues
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.galeria.data.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.FileNotFoundException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The media URIs do not resolve here, so every page shows its placeholder, which fills the
 * viewport: the pan limit is (scale - 1) / 2 of the page size on both axes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w724dp-h784dp-xxhdpi")
class ViewerZoomTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<GalleryVisualTestActivity>()

    private val first = media(1, "image/jpeg")
    private val second = media(2, "image/jpeg")
    private var viewerSize by mutableStateOf(DpSize(724.dp, 784.dp))

    @Test
    fun pinchZoomsImage() {
        show(first, second)
        page(first).performTouchInput {
            pinch(
                start0 = center - Offset(100f, 0f),
                end0 = center - Offset(300f, 0f),
                start1 = center + Offset(100f, 0f),
                end1 = center + Offset(300f, 0f),
            )
        }
        assertEquals(3f, transform(first).scale, 0.01f)
    }

    @Test
    fun doubleTapZoomsInAndBack() {
        show(first, second)
        assertEquals(1f, transform(first).scale, 0f)
        doubleTap(first)
        assertEquals(2.5f, transform(first).scale, 0f)
        doubleTap(first)
        assertEquals(ViewerTransform(), transform(first))
    }

    @Test
    fun dragPansWithinBoundsWhileZoomed() {
        show(first, second)
        doubleTap(first)
        page(first).performTouchInput { drag(Offset(200f, 100f)) }
        val panned = transform(first)
        assertTrue("$panned", panned.offsetX > 100f && panned.offsetY > 50f)

        repeat(4) { page(first).performTouchInput { drag(Offset(width * 0.45f, height * 0.45f)) } }
        assertAtCorner(transform(first))
    }

    @Test
    fun zoomBlocksPagerUntilReset() {
        show(first, second)
        doubleTap(first)
        page(first).performTouchInput { swipeLeft() }
        assertShowing(first)
        assertEquals(2.5f, transform(first).scale, 0f)

        doubleTap(first)
        page(first).performTouchInput { swipeLeft() }
        assertShowing(second)
        assertEquals(ViewerTransform(), transform(second))

        page(second).performTouchInput { swipeRight() }
        assertShowing(first)
        assertEquals(ViewerTransform(), transform(first))
    }

    @Test
    fun slideshowWaitsWhileZoomed() {
        show(first, second)
        doubleTap(first)
        composeRule.onNodeWithText("Más").performClick()
        composeRule.onNodeWithText("Presentación").performClick()
        composeRule.mainClock.advanceTimeBy(10_000)
        assertShowing(first)

        doubleTap(first)
        composeRule.mainClock.advanceTimeBy(5_500)
        assertShowing(second)
        assertEquals(ViewerTransform(), transform(second))
    }

    @Test
    fun resizeKeepsOffsetInBounds() {
        show(first, second)
        doubleTap(first)
        repeat(4) { page(first).performTouchInput { drag(Offset(width * 0.45f, height * 0.45f)) } }
        assertAtCorner(transform(first))

        composeRule.runOnIdle { viewerSize = DpSize(400.dp, 300.dp) }
        assertEquals(2.5f, transform(first).scale, 0f)
        assertAtCorner(transform(first))
    }

    @Test
    fun pinchThatStartsAsSwipeLeavesPagerSettled() {
        show(first, second)
        page(first).performTouchInput {
            down(0, center + Offset(100f, 0f))
            repeat(5) { moveBy(0, Offset(-60f, 0f)) }
            down(1, center + Offset(100f, 0f))
            repeat(5) {
                updatePointerBy(0, Offset(-40f, 0f))
                updatePointerBy(1, Offset(40f, 0f))
                move()
            }
            up(0)
            up(1)
        }
        assertShowing(first)
        assertTrue("${transform(first)}", transform(first).isZoomed)
    }

    @Test
    fun fingerLeftAfterPinchDoesNotChangePhoto() {
        show(first, second)
        page(first).performTouchInput {
            down(0, center - Offset(200f, 0f))
            down(1, center + Offset(200f, 0f))
            // Pinching in at 1x ends unzoomed, so only the gesture itself can hold the pager back.
            repeat(5) {
                updatePointerBy(0, Offset(20f, 0f))
                updatePointerBy(1, Offset(-20f, 0f))
                move()
            }
            up(0)
            repeat(10) { moveBy(1, Offset(-width * 0.05f, 0f)) }
            up(1)
        }
        assertEquals(ViewerTransform(), transform(first))
        assertShowing(first)
    }

    @Test
    fun comparePanesZoomIndependently() {
        show(first, second)
        composeRule.onNodeWithText("Más").performClick()
        composeRule.onNodeWithText("Comparar con la siguiente").performClick()
        doubleTap(first)
        assertEquals(2.5f, transform(first).scale, 0f)
        assertEquals(ViewerTransform(), transform(second))
    }

    @Test
    fun animatedImageIsZoomable() {
        val gif = media(3, "image/gif")
        show(gif, second)
        composeRule.onNode(SemanticsMatcher.keyIsDefined(ViewerTransformKey)).performTouchInput { doubleClick() }
        composeRule.waitForIdle()
        val node = composeRule.onNode(SemanticsMatcher.keyIsDefined(ViewerTransformKey)).fetchSemanticsNode()
        assertEquals(2.5f, node.config[ViewerTransformKey].scale, 0f)
    }

    @Test
    fun swipeAtOneXChangesPhoto() {
        show(first, second)
        page(first).performTouchInput { swipeLeft() }
        assertShowing(second)
        page(second).performTouchInput { swipeRight() }
        assertShowing(first)
    }

    @Test
    fun videoPageIsNotZoomable() {
        show(media(4, "video/mp4"), second)
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(ViewerTransformKey)).assertCountEquals(0)
        // The action bar covers the speed button, so it is invoked through semantics.
        composeRule.onNodeWithText("Velocidad 1.0x").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithText("Velocidad 1.5x").assertExists()
        composeRule.onRoot().performTouchInput { swipeLeft() }
        assertShowing(second)
    }

    @Test
    fun videoKeepsItsStateWhenDraggedPastHalfAndBack() {
        show(media(4, "video/mp4"), second)
        composeRule.onNodeWithText("Velocidad 1.0x").performSemanticsAction(SemanticsActions.OnClick)
        dragPastHalfAndBack()
        composeRule.onNodeWithText("media-4").assertExists()
        composeRule.onNodeWithText("Velocidad 1.5x").assertExists()
    }

    @Test
    fun imageIsNotDecodedAgainWhenDraggedPastHalfAndBack() {
        val provider = Robolectric.setupContentProvider(CountingProvider::class.java, "media")
        show(first, second)
        drainIoDispatcher()
        assertEquals(1, provider.opened(first))
        dragPastHalfAndBack()
        drainIoDispatcher()
        assertShowing(first)
        assertTrue(provider.opened(second) > 0)
        assertEquals(1, provider.opened(first))
    }

    @Test
    fun slideshowTransitionCompletesAndWrapsAround() {
        show(first, second)
        startSlideshow()
        composeRule.mainClock.advanceTimeBy(5_500)
        assertShowing(second)
        composeRule.mainClock.advanceTimeBy(5_500)
        assertShowing(first)
    }

    @Test
    fun pinchDuringSlideshowTransitionLeavesPagerSettled() {
        zoomDuringTransition {
            pinch(
                start0 = center - Offset(100f, 0f),
                end0 = center - Offset(300f, 0f),
                start1 = center + Offset(100f, 0f),
                end1 = center + Offset(300f, 0f),
            )
        }
    }

    @Test
    fun tapThatStopsMovingPagerIsNotHalfOfADoubleTap() {
        show(first, second)
        composeRule.mainClock.autoAdvance = false
        page(first).performTouchInput { swipeLeft() }
        advanceUntilSecondPageIsVisible()
        val left = page(second).fetchSemanticsNode().positionInRoot.x
        assertTrue("the pager is not moving: $left", left > 1f)
        composeRule.onRoot().performTouchInput { doubleClick() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertNothingZoomed()
    }

    @Test
    fun cancelledPressIsNotHalfOfADoubleTap() {
        show(first, second)
        page(first).performTouchInput {
            down(center)
            advanceEventTime(30)
            cancel()
            advanceEventTime(100)
            click()
        }
        composeRule.waitForIdle()
        assertNothingZoomed()
    }

    @Test
    fun slideshowDoesNotOverrideSwipeThatIsSettling() {
        val third = media(5, "image/jpeg")
        show(first, second, third)
        composeRule.onNodeWithText("Más").performClick()
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithText("Presentación").performClick()
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        val expiry = composeRule.mainClock.currentTime + 4_000
        // Until the menu has faded out there are two roots.
        composeRule.mainClock.advanceTimeBy(1_000)

        // Lifted before half way, so the page only changes while the pager settles.
        composeRule.mainClock.advanceTimeBy(expiry - 250 - composeRule.mainClock.currentTime)
        composeRule.onRoot().performTouchInput {
            down(Offset(width * 0.9f, centerY))
            repeat(4) { moveBy(Offset(-width * 0.08f, 0f)) }
            up()
        }
        composeRule.mainClock.advanceTimeBy(expiry - composeRule.mainClock.currentTime)
        val left = page(second).fetchSemanticsNode().positionInRoot.x
        assertTrue("the pager is not settling: $left", left > 1f)
        composeRule.mainClock.advanceTimeBy(2_000)
        assertShowing(second)

        composeRule.mainClock.advanceTimeBy(4_000)
        assertShowing(third)
    }

    @Test
    fun slideshowGoesOnAfterTouchInterruptsTransition() {
        show(first, second)
        startSlideshow()
        composeRule.mainClock.autoAdvance = false
        advanceUntilSecondPageIsVisible()
        composeRule.onRoot().performTouchInput { down(center) }
        repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
        val held = page(second).fetchSemanticsNode().positionInRoot.x
        repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
        assertEquals("the touch did not stop the pager", held, page(second).fetchSemanticsNode().positionInRoot.x, 0f)
        // Back to the photo it came from, so no change of page restarts the slideshow.
        composeRule.onRoot().performTouchInput {
            repeat(8) { moveBy(Offset(width * 0.05f, 0f)) }
            advanceEventTime(500)
        }
        composeRule.onRoot().performTouchInput { up() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertShowing(first)

        composeRule.mainClock.advanceTimeBy(5_500)
        assertShowing(second)
    }

    @Test
    fun tinyPinchDoesNotLockPager() {
        show(first, second)
        page(first).performTouchInput {
            pinch(
                start0 = center - Offset(100f, 0f),
                end0 = center - Offset(101f, 0f),
                start1 = center + Offset(100f, 0f),
                end1 = center + Offset(101f, 0f),
            )
        }
        assertEquals(ViewerTransform(), transform(first))
        page(first).performTouchInput { swipeLeft() }
        assertShowing(second)
    }

    @Test
    fun quickVerticalFlicksAreNotADoubleTap() {
        show(first, second)
        page(first).performTouchInput {
            repeat(2) {
                swipe(center, center - Offset(0f, 300f), durationMillis = 60)
                advanceEventTime(100)
            }
        }
        composeRule.waitForIdle()
        assertEquals(ViewerTransform(), transform(first))
    }

    @Test
    fun offCentreDoubleTapZoomsAboutTheTap() {
        show(first, second)
        page(first).performTouchInput { doubleClick(Offset(width * 0.25f, height * 0.7f)) }
        val size = page(first).fetchSemanticsNode().size
        val zoomed = transform(first)
        assertEquals(2.5f, zoomed.scale, 0f)
        // The tapped point is 0.25 widths left and 0.2 heights below the centre, scaled by 2.5.
        assertEquals(size.width * 0.25f * 1.5f, zoomed.offsetX, 2f)
        assertEquals(size.height * -0.2f * 1.5f, zoomed.offsetY, 2f)
    }

    private fun startSlideshow() {
        composeRule.onNodeWithText("Más").performClick()
        composeRule.onNodeWithText("Presentación").performClick()
        composeRule.waitForIdle()
    }

    private fun advanceUntilSecondPageIsVisible() {
        val width = composeRule.onRoot().fetchSemanticsNode().size.width
        composeRule.mainClock.advanceTimeUntil(6_000) {
            composeRule.onAllNodes(hasContentDescription(second.displayName)).fetchSemanticsNodes()
                .any { it.positionInRoot.x < width }
        }
    }

    private fun assertNothingZoomed() {
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(ViewerTransformKey)).fetchSemanticsNodes()
            .forEach { assertEquals(ViewerTransform(), it.config[ViewerTransformKey]) }
    }

    /**
     * Returns once every decode already dispatched to Dispatchers.IO has finished: its queue is
     * FIFO and these tasks only complete when they hold all of its slots at the same time.
     */
    private fun drainIoDispatcher() {
        val slots = maxOf(64, Runtime.getRuntime().availableProcessors())
        val allHeld = CountDownLatch(slots)
        runBlocking {
            repeat(slots) {
                launch(Dispatchers.IO) {
                    allHeld.countDown()
                    check(allHeld.await(30, TimeUnit.SECONDS)) { "Dispatchers.IO did not drain" }
                }
            }
        }
    }

    private fun zoomDuringTransition(gesture: TouchInjectionScope.() -> Unit) {
        show(first, second)
        startSlideshow()
        composeRule.mainClock.autoAdvance = false
        advanceUntilSecondPageIsVisible()
        composeRule.onRoot().performTouchInput(gesture)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()

        val zoomed = composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(ViewerTransformKey))
            .fetchSemanticsNodes().single { it.config[ViewerTransformKey].isZoomed }
        assertEquals("zoomed page is not settled", 0f, zoomed.positionInRoot.x, 1f)
    }

    /** One finger that never lifts in between, with a recomposition at each end. */
    private fun dragPastHalfAndBack() {
        composeRule.onRoot().performTouchInput {
            down(Offset(width * 0.9f, centerY))
            repeat(8) { moveBy(Offset(-width * 0.1f, 0f)) }
        }
        composeRule.onNodeWithText(second.displayName).assertExists()
        composeRule.onRoot().performTouchInput {
            repeat(8) { moveBy(Offset(width * 0.1f, 0f)) }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().performTouchInput {
            advanceEventTime(500)
            up()
        }
        composeRule.waitForIdle()
    }

    /** Refuses every open, so pages keep their placeholder, and counts the attempts. */
    class CountingProvider : ContentProvider() {
        private val uris = CopyOnWriteArrayList<String>()

        fun opened(item: MediaItem): Int = uris.count { it == item.uri }

        override fun openTypedAssetFile(uri: Uri, mimeTypeFilter: String, opts: Bundle?): AssetFileDescriptor {
            // ImageDecoder asks for an image first and, when refused, for any stream.
            if (mimeTypeFilter == "image/*") uris += uri.toString()
            throw FileNotFoundException(uri.toString())
        }

        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null
        override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    }

    private fun media(id: Long, mimeType: String) = MediaItem(
        id = id,
        uri = "content://media/external/file/$id",
        displayName = "media-$id",
        mimeType = mimeType,
        dateTakenMillis = null,
    )

    private fun show(vararg items: MediaItem) {
        composeRule.setContent {
            GalleryTheme(dynamicColor = false, darkTheme = true) {
                Box(modifier = Modifier.requiredSize(viewerSize)) {
                    MediaViewer(
                        items = items.toList(),
                        initialItem = items.first(),
                        onClose = {},
                        onShare = {},
                        onFavorite = {},
                        onTrash = {},
                        onDelete = {},
                        onEdit = {},
                        onEditVideo = {},
                        onDuplicate = {},
                        onExportHdr = {},
                        onRename = { _, _ -> },
                        onPrivate = {},
                        onMessage = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun page(item: MediaItem): SemanticsNodeInteraction = composeRule.onNode(
        SemanticsMatcher.keyIsDefined(ViewerTransformKey) and
            hasAnyDescendant(hasContentDescription(item.displayName)),
    )

    private fun transform(item: MediaItem): ViewerTransform =
        page(item).fetchSemanticsNode().config[ViewerTransformKey]

    private fun doubleTap(item: MediaItem) {
        page(item).performTouchInput { doubleClick() }
        composeRule.waitForIdle()
    }

    private fun TouchInjectionScope.drag(delta: Offset) {
        down(center - delta / 2f)
        repeat(10) { moveBy(delta / 10f) }
        up()
    }

    private fun assertAtCorner(transform: ViewerTransform) {
        val size = page(first).fetchSemanticsNode().size
        assertEquals(size.width * 0.75f, transform.offsetX, 1f)
        assertEquals(size.height * 0.75f, transform.offsetY, 1f)
    }

    /** The item is the current one and its page fills the viewer, so the pager rests on it. */
    private fun assertShowing(item: MediaItem) {
        composeRule.onNodeWithText(item.displayName).assertExists()
        val left = page(item).fetchSemanticsNode().positionInRoot.x
        assertEquals("page of ${item.displayName} is not settled", 0f, left, 1f)
    }
}
