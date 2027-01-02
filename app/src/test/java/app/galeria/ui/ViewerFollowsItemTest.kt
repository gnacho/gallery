package app.galeria.ui

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.core.view.children
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import app.galeria.data.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The viewer stays on its item, not on its page number, while the list changes under it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w724dp-h784dp-xxhdpi")
class ViewerFollowsItemTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<GalleryVisualTestActivity>()

    private val photos = (0L..5L).map { media(it, "image/jpeg") }
    private var items by mutableStateOf(emptyList<MediaItem>())
    private var opened = photos[1]
    /** The list the viewer was last composed with, which is not yet [items] right after a change. */
    private var composed = emptyList<MediaItem>()
    private var closes = 0
    private val shared = mutableListOf<String>()
    private val renamed = mutableListOf<String>()
    private val duplicated = mutableListOf<String>()

    // One lambda for both activities: saved state is found by the place the content was composed from.
    private val content: @Composable () -> Unit = {
        val current = items
        SideEffect { composed = current }
        GalleryTheme(dynamicColor = false, darkTheme = true) {
            MediaViewer(
                items = current,
                initialItem = opened,
                onClose = { closes++ },
                onShare = { shared += it.single().displayName },
                onFavorite = {}, onTrash = {}, onDelete = {}, onEdit = {}, onEditVideo = {}, onDuplicate = { duplicated += it.displayName },
                onExportHdr = {},
                onRename = { item, _ -> renamed += item.displayName },
                onPrivate = {}, onMessage = {},
            )
        }
    }

    @Test
    fun theViewerSaysWhetherItsItemIsAFavorite() {
        show(*photos.toTypedArray())
        composeRule.onNodeWithContentDescription("Quitar de favoritos").assertDoesNotExist()

        composeRule.runOnUiThread { items = items.map { it.copy(isFavorite = true) } }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Quitar de favoritos").assertExists()
    }

    @Test
    fun itemStaysWhenAnotherIsInsertedBeforeIt() {
        show(photos[1], photos[2], photos[3])
        swipeTo(photos[2])

        change(photos[0], photos[1], photos[2], photos[3])

        assertShowing(photos[2])
    }

    @Test
    fun videoKeepsItsPlayerWhenAnEarlierItemIsRemoved() {
        val video = media(9, "video/mp4")
        show(photos[1], video, photos[2])
        swipeTo(video)
        val player = players().single()
        composeRule.runOnUiThread { player.seekTo(7_000) }

        change(video, photos[2])

        assertShowing(video)
        assertSame(player, players().single())
        composeRule.runOnUiThread { assertEquals(7_000, player.currentPosition) }
    }

    @Test
    fun nextItemTakesThePlaceOfARemovedOneWhenEarlierOnesLeaveToo() {
        show(photos[1], photos[2], photos[3], photos[4], photos[5])
        swipeTo(photos[2])
        swipeTo(photos[3])

        change(photos[2], photos[4], photos[5])

        assertShowing(photos[4])
    }

    @Test
    fun previousItemTakesThePlaceOfTheLastOnes() {
        show(photos[1], photos[2], photos[3], photos[4])
        swipeTo(photos[2])
        swipeTo(photos[3])
        swipeTo(photos[4])

        change(photos[1], photos[2])

        assertShowing(photos[2])
    }

    @Test
    fun noFrameShowsOrTargetsARemovedItemWhenThePageFallsOffTheList() {
        show(photos[1], photos[2], photos[3])
        swipeTo(photos[2])
        swipeTo(photos[3])

        assertEveryFrameAfterChangeShows(photos[2], photos[2])
    }

    @Test
    fun noFrameShowsOrTargetsAnotherItemWhenOneIsInsertedBeforeIt() {
        show(photos[1], photos[2], photos[3])
        swipeTo(photos[2])

        assertEveryFrameAfterChangeShows(photos[2], photos[0], photos[1], photos[2], photos[3])
    }

    @Test
    fun comparedPairStaysWhenAnItemIsInsertedBeforeIt() {
        show(photos[1], photos[2], photos[3])
        choose("Comparar con la siguiente")

        change(photos[0], photos[1], photos[2], photos[3])

        composeRule.onNodeWithContentDescription("Terminar comparación").assertExists()
        composeRule.onNode(showsItem(photos[1].displayName)).assertExists()
        assertEquals(listOf("photo-1", "photo-2"), pictures())
    }

    @Test
    fun emptyListClosesTheViewerOnce() {
        show(photos[1])

        change()

        assertEquals(1, closes)
        composeRule.onNode(showsItem(photos[1].displayName)).assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Compartir").assertDoesNotExist()
    }

    @Test
    fun itemStaysWhenTheListChangesDuringARecreation() {
        show(photos[1], photos[2], photos[3])
        swipeTo(photos[2])

        recreateWith(photos[0], photos[1], photos[2], photos[3])

        assertShowing(photos[2])
    }

    @Test
    fun slideshowWrapsAtTheEndOfAListThatShrank() {
        show(photos[1], photos[2], photos[3], photos[4])
        swipeTo(photos[2])
        choose("Presentación")

        change(photos[1], photos[2])
        composeRule.mainClock.advanceTimeBy(5_500)

        assertShowing(photos[1])
    }

    @Test
    fun slideshowIsNotOfferedWhileComparing() {
        show(photos[1], photos[2])
        choose("Comparar con la siguiente")

        composeRule.onNodeWithContentDescription("Más").performClick()

        composeRule.onNodeWithText("Duplicar").assertExists()
        composeRule.onNodeWithText("Presentación").assertDoesNotExist()
    }

    @Test
    fun comparingStopsTheSlideshow() {
        show(photos[1], photos[2], photos[3])
        choose("Presentación")
        choose("Comparar con la siguiente")
        composeRule.onNodeWithContentDescription("Terminar comparación").performClick()

        composeRule.mainClock.advanceTimeBy(9_000)

        assertShowing(photos[1])
    }

    @Test
    fun renameDialogClosesWithItsItem() {
        show(photos[1], photos[2])
        choose("Cambiar nombre")
        composeRule.onNode(hasSetTextAction()).performTextReplacement("typed")

        change(photos[2])

        composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
        assertShowing(photos[2])
        // Nor does what was typed wait for the next dialog.
        choose("Cambiar nombre")
        composeRule.onNode(hasSetTextAction() and hasText("photo-2")).assertExists()
    }

    @Test
    fun noteDialogClosesWithItsItem() {
        show(photos[1], photos[2])
        choose("Añadir nota")
        composeRule.onNode(hasSetTextAction()).performTextReplacement("typed")

        change(photos[2])

        composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
    }

    @Test
    fun renameOffersTheNameWithoutItsExtensionAndRejectsInvalidOnes() {
        show(photos[1].copy(displayName = "photo-1.jpg"))
        choose("Cambiar nombre")
        val field = composeRule.onNode(hasSetTextAction())
        field.assert(hasText("photo-1"))

        for (name in listOf("", " ", "a/b", ".hidden")) {
            field.performTextReplacement(name)
            composeRule.onNodeWithText("Aceptar").assertIsNotEnabled()
        }
        field.performTextReplacement("beach")
        composeRule.onNodeWithText("Aceptar").performClick()

        assertEquals(listOf("photo-1.jpg"), renamed)
        field.assertDoesNotExist()
    }

    @Test
    fun acceptingTheSameNameAsksForNothing() {
        show(photos[1])
        choose("Cambiar nombre")
        composeRule.onNodeWithText("Aceptar").performClick()

        composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
        assertEquals(emptyList<String>(), renamed)
    }

    @Test
    fun typedNameSurvivesARecreationButNotTheLossOfItsItem() {
        show(photos[1], photos[2])
        choose("Cambiar nombre")
        composeRule.onNode(hasSetTextAction()).performTextReplacement("typed")

        recreateWith(photos[1], photos[2])
        composeRule.onNode(hasSetTextAction()).assert(hasText("typed"))

        recreateWith(photos[2])
        composeRule.onNode(hasSetTextAction()).assertDoesNotExist()
        assertShowing(photos[2])
    }

    @Test
    fun typedNoteSurvivesARecreation() {
        show(photos[1], photos[2])
        choose("Añadir nota")
        composeRule.onNode(hasSetTextAction()).performTextReplacement("typed")

        recreateWith(photos[1], photos[2])

        composeRule.onNode(hasSetTextAction()).assert(hasText("typed"))
    }

    @Test
    fun detailsStayUnderThePhotoUntilBackClosesThem() {
        show(photos[1], photos[2])
        composeRule.onNodeWithText("Detalles").performClick()
        composeRule.onNodeWithContentDescription("Compartir").assertDoesNotExist()

        recreateWith(photos[1], photos[2])
        composeRule.onNodeWithText(photos[1].displayName).assertExists()
        val photo = composeRule.onNodeWithContentDescription(photos[1].displayName).fetchSemanticsNode().boundsInRoot
        val close = composeRule.onNodeWithContentDescription("Cerrar detalles").fetchSemanticsNode().boundsInRoot
        assertTrue("photo ends at ${photo.bottom}, details start at ${close.top}", photo.bottom <= close.top)

        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Cerrar detalles").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Compartir").assertExists()
        assertEquals(0, closes)
    }

    @Test
    fun titleIsTheDateAndNotTheName() {
        show(photos[1].copy(dateTakenMillis = 1_790_000_000_000))

        composeRule.onNodeWithText("2026", substring = true).assertExists()
        composeRule.onNodeWithText(photos[1].displayName).assertDoesNotExist()
    }

    @Test
    fun openMenuPausesTheSlideshowOnItsItem() {
        show(photos[1], photos[2], photos[3])
        choose("Presentación")
        composeRule.mainClock.advanceTimeBy(3_000)

        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.mainClock.advanceTimeBy(9_000)

        composeRule.onNode(showsItem(photos[1].displayName)).assertExists()
        composeRule.onNodeWithText("Duplicar").performClick()
        assertEquals(listOf(photos[1].displayName), duplicated)
        assertMovesOnAfterAWholeInterval()
    }

    @Test
    fun openRenameDialogPausesTheSlideshowOnItsItem() {
        show(photos[1], photos[2], photos[3])
        choose("Presentación")
        choose("Cambiar nombre")
        composeRule.onNode(hasSetTextAction()).performTextReplacement("typed")

        composeRule.mainClock.advanceTimeBy(9_000)

        composeRule.onNodeWithText("Aceptar").performClick()
        assertEquals(listOf(photos[1].displayName), renamed)
        assertMovesOnAfterAWholeInterval()
    }

    @Test
    fun openNoteDialogPausesTheSlideshow() {
        show(photos[1], photos[2], photos[3])
        choose("Presentación")
        choose("Añadir nota")

        composeRule.mainClock.advanceTimeBy(9_000)

        composeRule.onNodeWithText("Cancelar").performClick()
        assertMovesOnAfterAWholeInterval()
    }

    @Test
    fun openDetailsPauseTheSlideshow() {
        show(photos[1], photos[2], photos[3])
        choose("Presentación")
        composeRule.onNodeWithText("Detalles").performClick()

        composeRule.mainClock.advanceTimeBy(9_000)

        composeRule.onNode(showsItem(photos[2].displayName)).assertDoesNotExist()
        composeRule.onNode(showsItem(photos[3].displayName)).assertDoesNotExist()
    }

    @Test
    fun slideshowPausesBehindASystemDialog() {
        show(photos[1], photos[2], photos[3])
        choose("Presentación")

        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        composeRule.mainClock.advanceTimeBy(9_000)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        assertMovesOnAfterAWholeInterval()
    }

    @Test
    fun menuOpenedHalfwayThroughATransitionClosesWhenTheItemChanges() {
        show(photos[1], photos[2])
        choose("Presentación")
        composeRule.mainClock.autoAdvance = false
        // The second photo is composed once the transition starts, and is the current one from halfway on.
        composeRule.mainClock.advanceTimeUntil(6_000) {
            composeRule.onAllNodes(hasContentDescription(photos[2].displayName)).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(photos[1].displayName, title())

        composeRule.onNodeWithContentDescription("Más").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.mainClock.autoAdvance = true
        composeRule.mainClock.advanceTimeBy(2_000)

        composeRule.onNodeWithText("Duplicar").assertDoesNotExist()
        // On one page, not between two.
        assertShowing(photos[2])
    }

    @Test
    fun itemStaysWhenComparingEndsAfterAnotherOneLeftAndCameBack() {
        show(photos[1], photos[2], photos[3], photos[4])
        swipeTo(photos[2])
        choose("Comparar con la siguiente")

        change(photos[1], photos[3], photos[4])
        change(photos[1], photos[3], photos[2], photos[4])
        assertEquals(listOf(photos[3].displayName, photos[2].displayName), pictures())
        composeRule.onNodeWithContentDescription("Terminar comparación").performClick()

        assertShowing(photos[3])
    }

    @Test
    fun savedPageIsUsedWhenTheItemLeavesDuringARecreation() {
        show(photos[1], photos[2], photos[3], photos[4])
        swipeTo(photos[2])
        swipeTo(photos[3])

        recreateWith(photos[1], photos[2], photos[4], photos[5])

        assertShowing(photos[4])
    }

    @Test
    fun viewerOfAnItemThatIsNotInTheListClosesInsteadOfShowingAnother() {
        show(photos[1], photos[2], open = photos[5])

        assertEquals(1, closes)
        composeRule.onNode(showsItem(photos[1].displayName)).assertDoesNotExist()
    }

    private fun assertMovesOnAfterAWholeInterval() {
        composeRule.mainClock.advanceTimeBy(3_000)
        assertShowing(photos[1])
        composeRule.mainClock.advanceTimeBy(2_000)
        assertShowing(photos[2])
    }

    /**
     * Stops the clock and advances it one frame at a time, so nothing drawn between the change and idle is
     * missed. In each frame it reads the title and the pictures inside the viewport and presses Share.
     */
    private fun assertEveryFrameAfterChangeShows(expected: MediaItem, vararg updated: MediaItem) {
        composeRule.mainClock.autoAdvance = false
        val new = updated.toList()
        composeRule.runOnUiThread { items = new }
        val frames = List(40) {
            composeRule.mainClock.advanceTimeByFrame()
            shared.clear()
            composeRule.onNodeWithContentDescription("Compartir").performSemanticsAction(SemanticsActions.OnClick)
            composed to Triple(title(), shared.single(), pictures())
        }
        composeRule.mainClock.autoAdvance = true
        // From the very frame that composes the new list, not from the one after its effects.
        val changed = frames.dropWhile { it.first != new }.map { it.second }
        assertTrue("the change took ${frames.size - changed.size} frames", frames.size - changed.size <= 2)
        val wanted = Triple(expected.displayName, expected.displayName, listOf(expected.displayName))
        assertEquals(List(changed.size) { wanted }, changed)
    }

    private fun title(): String = composeRule.onNode(SemanticsMatcher.keyIsDefined(ViewerItemKey))
        .fetchSemanticsNode().config[ViewerItemKey]

    /** The pictures that are at least partly inside the viewer, from left to right. */
    private fun pictures(): List<String> {
        val width = composeRule.onRoot().fetchSemanticsNode().size.width
        return composeRule.onAllNodes(hasContentDescription("photo-", substring = true)).fetchSemanticsNodes()
            .filter { it.positionInRoot.x < width && it.positionInRoot.x + it.size.width > 0 }
            .sortedBy { it.positionInRoot.x }
            .map { it.config[SemanticsProperties.ContentDescription].single() }
    }

    private fun show(vararg shown: MediaItem, open: MediaItem = shown.first()) {
        items = shown.toList()
        opened = open
        composeRule.activityRule.scenario.onActivity { it.setContent(content = content) }
        composeRule.waitForIdle()
    }

    private fun change(vararg updated: MediaItem) {
        composeRule.runOnIdle { items = updated.toList() }
        composeRule.waitForIdle()
    }

    private fun swipeTo(item: MediaItem) {
        composeRule.onRoot().performTouchInput { swipeLeft() }
        assertShowing(item)
    }

    private fun choose(action: String) {
        composeRule.onNodeWithContentDescription("Más").performClick()
        composeRule.onNodeWithText(action).performClick()
        composeRule.waitForIdle()
    }

    private fun assertShowing(item: MediaItem) {
        composeRule.waitForIdle()
        composeRule.onNode(showsItem(item.displayName)).assertExists()
        if (item.mimeType.startsWith("image/")) {
            assertEquals(listOf(item.displayName), pictures())
        }
    }

    /** The new activity sets its content while it is created, as MainActivity does, so saved state is restored. */
    private fun recreateWith(vararg updated: MediaItem) {
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                items = updated.toList()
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
        application.registerActivityLifecycleCallbacks(callbacks)
        try {
            composeRule.activityRule.scenario.recreate()
        } finally {
            application.unregisterActivityLifecycleCallbacks(callbacks)
        }
        composeRule.waitForIdle()
    }

    private fun players(): List<Player> {
        composeRule.waitForIdle()
        val found = mutableListOf<Player>()
        composeRule.activityRule.scenario.onActivity { activity ->
            val views = ArrayDeque<View>(listOf(activity.window.decorView))
            while (views.isNotEmpty()) {
                val view = views.removeFirst()
                if (view is PlayerView) found += checkNotNull(view.player) { "PlayerView without a player" }
                if (view is ViewGroup) views += view.children
            }
        }
        return found
    }

    private fun media(id: Long, mimeType: String) = MediaItem(
        id = id,
        uri = "content://media/external/file/$id",
        displayName = "photo-$id",
        mimeType = mimeType,
        dateTakenMillis = null,
    )
}
