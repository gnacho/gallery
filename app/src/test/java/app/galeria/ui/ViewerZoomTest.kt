package app.galeria.ui

import android.app.Activity
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.view.children
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import app.galeria.data.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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
    private var fontScale by mutableStateOf(1f)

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
        composeRule.onNodeWithText("Velocidad 1.0x").performTouchInput { click() }
        composeRule.onNodeWithText("Velocidad 1.5x").assertExists()
        composeRule.onRoot().performTouchInput { swipeLeft() }
        assertShowing(second)
    }

    @Test
    fun speedControlTakesARealTapInPortrait() = assertSpeedControlTakesARealTap(DpSize(411.dp, 784.dp))

    @Test
    fun speedControlTakesARealTapInLandscape() = assertSpeedControlTakesARealTap(DpSize(724.dp, 360.dp))

    @Test
    fun playerAndSpeedControlStayAboveTheActionBar() {
        show(media(4, "video/mp4"), second)
        assertPlayerAndSpeedControlAboveTheActionBar()

        composeRule.runOnIdle { viewerSize = DpSize(724.dp, 360.dp) }
        assertPlayerAndSpeedControlAboveTheActionBar()

        val before = actionBarTop()
        composeRule.runOnIdle { fontScale = 2f }
        composeRule.waitForIdle()
        assertTrue("the bar did not grow", actionBarTop() < before)
        assertPlayerAndSpeedControlAboveTheActionBar()
    }

    @Test
    fun playerAndSpeedControlStayAboveTheActionBarAfterRecreation() {
        val video = media(4, "video/mp4")
        val content: @Composable () -> Unit = { Viewer(listOf(first, video)) }
        composeRule.activityRule.scenario.onActivity { it.setContent(content = content) }
        composeRule.waitForIdle()
        page(first).performTouchInput { swipeLeft() }
        assertPlayerAndSpeedControlAboveTheActionBar()

        recreate(content) { viewerSize = DpSize(724.dp, 360.dp) }

        // Still on the video, which is not the first page: the state survived.
        composeRule.onNodeWithText(video.displayName).assertExists()
        assertPlayerAndSpeedControlAboveTheActionBar()
    }

    @Test
    fun videoSpeedSurvivesRecreation() {
        val video = media(4, "video/mp4")
        val content: @Composable () -> Unit = { Viewer(listOf(first, video)) }
        composeRule.activityRule.scenario.onActivity { it.setContent(content = content) }
        composeRule.waitForIdle()
        page(first).performTouchInput { swipeLeft() }
        setDoubleSpeed()
        val before = players().single()
        assertEquals(2f, speedOf(before), 0f)

        recreate(content)

        composeRule.onNodeWithText(video.displayName).assertExists()
        composeRule.onNodeWithText("Velocidad 2.0x").assertExists()
        val after = players().single()
        assertNotSame("the player was not recreated", before, after)
        assertEquals(2f, speedOf(after), 0f)
    }

    @Test
    fun anotherVideoOnTheSamePageStartsAtNormalSpeed() {
        val video = media(4, "video/mp4")
        val other = media(6, "video/mp4")
        var items by mutableStateOf(listOf(video, second))
        composeRule.setContent { Viewer(items) }
        composeRule.waitForIdle()
        setDoubleSpeed()
        composeRule.onRoot().performTouchInput { swipeLeft() }
        assertShowing(second)

        composeRule.runOnIdle { items = listOf(other, second) }
        composeRule.onRoot().performTouchInput { swipeRight() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(other.displayName).assertExists()
        composeRule.onNodeWithText("Velocidad 1.0x").assertExists()
        assertEquals(1f, speedOf(players().single()), 0f)
    }

    @Test
    fun comparedVideosKeepTheirOwnSpeed() {
        show(media(4, "video/mp4"), media(6, "video/mp4"))
        startComparing()
        composeRule.onAllNodes(hasText("Velocidad 1.0x"))[0].performTouchInput { click() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Velocidad 1.5x").assertExists()
        composeRule.onNodeWithText("Velocidad 1.0x").assertExists()
        // Left pane first.
        assertEquals(listOf(1.5f, 1f), players().map(::speedOf))
    }

    @Test
    fun seekIsReadBackWithoutPlayableMedia() {
        show(media(4, "video/mp4"), second)
        val player = players().single()
        start(player, positionMillis = 7_000)
        assertPlayback(player, 7_000, playing = true)
        waitForSourceError(player)
        assertPlayback(player, 7_000, playing = true)
    }

    @Test
    fun playingVideoSurvivesRecreation() {
        val content = showForRecreation(media(4, "video/mp4"), second)
        val before = players().single()
        start(before, positionMillis = 7_000, speed = 2f)

        recreate(content)

        val after = players().single()
        assertNotSame("the player was not recreated", before, after)
        assertPlayback(after, 7_000, playing = true, speed = 2f)
    }

    @Test
    fun pausedVideoKeepsItsPositionAcrossRecreation() {
        val content = showForRecreation(media(4, "video/mp4"), second)
        val before = players().single()
        composeRule.runOnUiThread { before.seekTo(7_000) }

        recreate(content)

        assertPlayback(players().single(), 7_000, playing = false)
    }

    @Test
    fun compareModeSurvivesRecreation() {
        val left = media(4, "video/mp4")
        val content = showForRecreation(first, left, media(6, "video/mp4"))
        page(first).performTouchInput { swipeLeft() }
        startComparing()
        val before = players()
        start(before[0], positionMillis = 7_000, speed = 2f)
        composeRule.runOnUiThread { before[1].seekTo(3_000) }

        recreate(content)

        composeRule.onNodeWithContentDescription("Terminar comparación").assertExists()
        composeRule.onNodeWithText(left.displayName).assertExists()
        val after = players()
        assertEquals(listOf("4", "6"), after.map(::mediaIdOf))
        assertPlayback(after[0], 7_000, playing = true, speed = 2f)
        assertPlayback(after[1], 3_000, playing = false)
    }

    @Test
    fun compareModeIsNotRestoredForAnotherItem() {
        var items = listOf(first, second)
        // The same content both times: saved values are found by their place in the composition.
        val content: @Composable () -> Unit = { Viewer(items) }
        composeRule.activityRule.scenario.onActivity { it.setContent(content = content) }
        startComparing()
        composeRule.onNodeWithContentDescription("Terminar comparación").assertExists()

        items = listOf(media(7, "image/jpeg"), second)
        recreate(content)

        composeRule.onNodeWithContentDescription("Terminar comparación").assertDoesNotExist()
    }

    @Test
    fun compareIsNotOfferedForASingleItem() {
        show(first)
        composeRule.onNodeWithText("Más").performClick()
        composeRule.onNodeWithText("Duplicar").assertExists()
        composeRule.onNodeWithText("Comparar con la siguiente").assertDoesNotExist()
    }

    @Test
    fun compareIsOfferedOnlyWhileThereIsANextItem() {
        show(first, second)
        startComparing()
        composeRule.onNodeWithText("Más").performClick()
        composeRule.onNodeWithText("Duplicar").assertExists()
        composeRule.onNodeWithText("Comparar con la siguiente").assertDoesNotExist()
        composeRule.onNodeWithText("Duplicar").performClick()

        composeRule.onNodeWithContentDescription("Terminar comparación").performClick()
        page(first).performTouchInput { swipeLeft() }
        assertShowing(second)
        composeRule.onNodeWithText("Más").performClick()
        composeRule.onNodeWithText("Duplicar").assertExists()
        composeRule.onNodeWithText("Comparar con la siguiente").assertDoesNotExist()
    }

    @Test
    fun compareModeEndsWhenOnlyOneItemIsLeft() {
        var items by mutableStateOf(listOf(first, second))
        composeRule.setContent { Viewer(items, initialItem = first) }
        startComparing()

        composeRule.runOnIdle { items = listOf(second) }
        assertNotComparing()
        assertShowing(second)

        // Dropped, not hidden: a list that grows again does not bring it back.
        composeRule.runOnIdle { items = listOf(second, media(7, "image/jpeg")) }
        assertNotComparing()
    }

    @Test
    fun compareModeEndsWhenTheCurrentPageBecomesTheLast() {
        val third = media(7, "image/jpeg")
        var items by mutableStateOf(listOf(first, second, third))
        composeRule.setContent { Viewer(items, initialItem = first) }
        page(first).performTouchInput { swipeLeft() }
        startComparing()

        composeRule.runOnIdle { items = listOf(first, third) }
        assertNotComparing()
        assertShowing(third)
        composeRule.onNodeWithText(first.displayName).assertDoesNotExist()
    }

    @Test
    fun compareModeEndsWhenTheCurrentPageFallsOffTheList() {
        val third = media(7, "image/jpeg")
        val fourth = media(8, "image/jpeg")
        var items by mutableStateOf(listOf(first, second, third, fourth))
        composeRule.setContent { Viewer(items, initialItem = first) }
        page(first).performTouchInput { swipeLeft() }
        page(second).performTouchInput { swipeLeft() }
        startComparing()

        // Page 2 of a list that now has pages 0 and 1, and the initial item is not the last one.
        composeRule.runOnIdle { items = listOf(first, fourth) }
        assertNotComparing()
        assertShowing(fourth)
        // The pager is inside the list: one swipe back reaches the previous item.
        page(fourth).performTouchInput { swipeRight() }
        assertShowing(first)
    }

    @Test
    fun stoppingPausesTheVideo() {
        show(media(4, "video/mp4"), second)
        val player = players().single()
        start(player, positionMillis = 7_000)

        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertPlayback(player, 7_000, playing = false)

        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        assertSame(player, players().single())
        assertPlayback(player, 7_000, playing = false)
    }

    @Test
    fun videoStoppedBeforeRecreationComesBackPaused() {
        val content = showForRecreation(media(4, "video/mp4"), second)
        start(players().single(), positionMillis = 7_000)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        recreate(content)

        assertPlayback(players().single(), 7_000, playing = false)
    }

    @Test
    fun videoPausesWhenItIsNoLongerTheCurrentPage() {
        show(media(4, "video/mp4"), second)
        val player = players().single()
        start(player, positionMillis = 7_000)
        dragPastHalfAndBack()
        assertSame(player, players().single())
        assertPlayback(player, 7_000, playing = false)
    }

    @Test
    fun anotherVideoOnTheSamePageStartsFromTheBeginning() {
        val video = media(4, "video/mp4")
        var items by mutableStateOf(listOf(video, second))
        composeRule.setContent { Viewer(items) }
        val before = players().single()
        start(before, positionMillis = 7_000, speed = 2f)
        composeRule.onRoot().performTouchInput { swipeLeft() }
        assertShowing(second)
        composeRule.onRoot().performTouchInput { swipeRight() }
        val back = players().single()
        assertNotSame("the player was not released", before, back)
        assertPlayback(back, 7_000, playing = false, speed = 2f)

        composeRule.onRoot().performTouchInput { swipeLeft() }
        assertShowing(second)
        composeRule.runOnIdle { items = listOf(media(6, "video/mp4"), second) }
        composeRule.onRoot().performTouchInput { swipeRight() }

        val other = players().single()
        assertEquals("6", mediaIdOf(other))
        assertPlayback(other, 0, playing = false)
    }

    @Test
    fun speedLabelFollowsThePlayer() {
        show(media(4, "video/mp4"), second)
        val player = players().single()
        // What the speed menu of the player does.
        composeRule.runOnUiThread { player.setPlaybackSpeed(1.25f) }
        composeRule.onNodeWithText("Velocidad 1.25x").performTouchInput { click() }
        composeRule.onNodeWithText("Velocidad 1.5x").assertExists()
        assertEquals(1.5f, speedOf(player), 0f)
    }

    @Test
    fun speedControlIsReachableInBothComparePanes() {
        show(media(4, "video/mp4"), first, media(6, "video/mp4"))
        startComparing()
        assertPlayerAndSpeedControlAboveTheActionBar()
        composeRule.onNodeWithText("Velocidad 1.0x").performTouchInput { click() }
        composeRule.onNodeWithText("Velocidad 1.5x").assertExists()

        composeRule.onNodeWithContentDescription("Terminar comparación").performClick()
        composeRule.onRoot().performTouchInput { swipeLeft() }
        assertShowing(first)
        startComparing()
        assertPlayerAndSpeedControlAboveTheActionBar()
        composeRule.onNodeWithText("Velocidad 1.0x").performTouchInput { click() }
        composeRule.onNodeWithText("Velocidad 1.5x").assertExists()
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

    private fun assertSpeedControlTakesARealTap(size: DpSize) {
        viewerSize = size
        show(media(4, "video/mp4"), second)
        composeRule.onNodeWithText("Velocidad 1.0x").performTouchInput { click() }
        composeRule.onNodeWithText("Velocidad 1.5x").assertExists()
    }

    private fun setDoubleSpeed() {
        composeRule.onNodeWithText("Velocidad 1.0x").performTouchInput { click() }
        composeRule.onNodeWithText("Velocidad 1.5x").performTouchInput { click() }
        composeRule.onNodeWithText("Velocidad 2.0x").assertExists()
    }

    /** The new activity sets its content while it is created, as MainActivity does, so saved state is restored. */
    private fun recreate(content: @Composable () -> Unit, onCreate: () -> Unit = {}) {
        val rotated = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                onCreate()
                (activity as ComponentActivity).setContent(content = content)
            }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        val application = RuntimeEnvironment.getApplication()
        application.registerActivityLifecycleCallbacks(rotated)
        try {
            composeRule.activityRule.scenario.recreate()
        } finally {
            application.unregisterActivityLifecycleCallbacks(rotated)
        }
        composeRule.waitForIdle()
    }

    /** The players on screen, from left to right. */
    private fun players(): List<Player> {
        composeRule.waitForIdle()
        var players = emptyList<Player>()
        composeRule.activityRule.scenario.onActivity { activity ->
            players = playerViews(activity.window.decorView)
                .sortedBy { view -> IntArray(2).also(view::getLocationInWindow)[0] }
                .map { checkNotNull(it.player) { "PlayerView without a player" } }
        }
        return players
    }

    private fun speedOf(player: Player): Float {
        var speed = 0f
        composeRule.runOnUiThread { speed = player.playbackParameters.speed }
        return speed
    }

    /** Seeks instead of playing up to there: without decodable media the position never advances. */
    private fun start(player: Player, positionMillis: Long, speed: Float = 1f) = composeRule.runOnUiThread {
        player.seekTo(positionMillis)
        player.setPlaybackSpeed(speed)
        player.play()
    }

    private fun assertPlayback(player: Player, positionMillis: Long, playing: Boolean, speed: Float = 1f) =
        composeRule.runOnUiThread {
            assertEquals("position", positionMillis, player.currentPosition)
            assertEquals("playWhenReady", playing, player.playWhenReady)
            assertEquals("speed", speed, player.playbackParameters.speed, 0f)
        }

    private fun mediaIdOf(player: Player): String? {
        var id: String? = null
        composeRule.runOnUiThread { id = player.currentMediaItem?.localConfiguration?.uri?.lastPathSegment }
        return id
    }

    private fun waitForSourceError(player: Player) = composeRule.waitUntil(30_000) {
        var failed = false
        composeRule.runOnUiThread { failed = player.playerError != null }
        failed
    }

    private fun showForRecreation(vararg items: MediaItem): @Composable () -> Unit {
        val content: @Composable () -> Unit = { Viewer(items.toList()) }
        composeRule.activityRule.scenario.onActivity { it.setContent(content = content) }
        composeRule.waitForIdle()
        return content
    }

    private fun startComparing() {
        composeRule.onNodeWithText("Más").performClick()
        composeRule.onNodeWithText("Comparar con la siguiente").performClick()
        composeRule.waitForIdle()
    }

    private fun assertPlayerAndSpeedControlAboveTheActionBar() {
        composeRule.waitForIdle()
        val node = composeRule.onNodeWithText("Velocidad 1.0x").fetchSemanticsNode()
        // The touch target, taller than the button that is drawn.
        val speed = node.touchBoundsInRoot.translate(node.positionInWindow - node.positionInRoot)
        var playerBottom = 0
        composeRule.activityRule.scenario.onActivity { activity ->
            val player = playerView(activity.window.decorView)
            val location = IntArray(2).also(player::getLocationInWindow)
            assertTrue("the player has no height", player.height > 0)
            playerBottom = location[1] + player.height
        }
        assertTrue("player ends at $playerBottom, speed starts at ${speed.top}", playerBottom <= speed.top + 1f)
        assertTrue("speed ends at ${speed.bottom}, bar at ${actionBarTop()}", speed.bottom <= actionBarTop() + 1f)
    }

    /** The bar ends where the viewer does and has the same padding above its actions as below them. */
    private fun actionBarTop(): Float {
        val actions = listOf("Compartir", "Recortar", "Editar", "Más")
            .flatMap { composeRule.onAllNodes(hasText(it)).fetchSemanticsNodes() }
            .map { it.boundsInWindow }
        val viewerBottom = composeRule.onNodeWithTag(VIEWER_TAG).fetchSemanticsNode().boundsInWindow.bottom
        return actions.minOf { it.top } - (viewerBottom - actions.maxOf { it.bottom })
    }

    private fun playerView(root: View): PlayerView =
        checkNotNull(playerViews(root).firstOrNull()) { "No PlayerView on screen" }

    private fun playerViews(root: View): List<PlayerView> {
        val found = mutableListOf<PlayerView>()
        val views = ArrayDeque(listOf(root))
        while (views.isNotEmpty()) {
            val view = views.removeFirst()
            if (view is PlayerView) found += view
            if (view is ViewGroup) views += view.children
        }
        return found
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
        composeRule.setContent { Viewer(items.toList()) }
        composeRule.waitForIdle()
    }

    private fun assertNotComparing() {
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Terminar comparación").assertDoesNotExist()
    }

    @Composable
    private fun Viewer(items: List<MediaItem>, initialItem: MediaItem = items.first()) {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            GalleryTheme(dynamicColor = false, darkTheme = true) {
                Box(modifier = Modifier.requiredSize(viewerSize).testTag(VIEWER_TAG)) {
                    MediaViewer(
                        items = items,
                        initialItem = initialItem,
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

    private companion object {
        const val VIEWER_TAG = "viewer"
    }
}
