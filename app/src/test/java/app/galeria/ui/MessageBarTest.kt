package app.galeria.ui

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w724dp-h784dp-xxhdpi")
class MessageBarTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<GalleryVisualTestActivity>()

    private var dismissals = 0

    @Test
    fun aConfirmationGoesAwayOnItsOwn() {
        show(fades = true)
        composeRule.mainClock.advanceTimeBy(3_000)
        assertEquals(0, dismissals)

        composeRule.mainClock.advanceTimeBy(2_000)

        assertEquals(1, dismissals)
    }

    @Test
    fun anyOtherMessageWaitsToBeClosed() {
        show(fades = false)

        composeRule.mainClock.advanceTimeBy(60_000)

        assertEquals(0, dismissals)
        composeRule.onNodeWithText("Aviso").assertExists()
    }

    private fun show(fades: Boolean) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent { MessageBar("Aviso", fades, onDismiss = { dismissals++ }) }
        composeRule.mainClock.advanceTimeByFrame()
    }
}
