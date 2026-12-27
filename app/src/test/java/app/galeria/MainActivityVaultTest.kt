package app.galeria

import android.view.WindowManager
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import app.galeria.ui.VaultViewModel
import app.galeria.ui.unlock
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainActivityVaultTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun stoppingTheActivityLocks() {
        val model = vaultOf(composeRule.activity)
        composeRule.runOnUiThread { model.unlock() }
        composeRule.waitForIdle()
        assertTrue(model.unlocked)

        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)

        assertFalse(model.unlocked)
    }

    @Test
    fun stoppingBeforeTheFirstCompositionLocks() {
        // Never made visible, so its content is not composed.
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start()
        val model = vaultOf(controller.get())
        model.unlock()

        controller.stop()

        assertFalse(model.unlocked)
        controller.destroy()
    }

    @Test
    fun recreationKeepsItUnlockedAndSecure() {
        val before = composeRule.activity
        val model = vaultOf(before)
        composeRule.runOnUiThread { model.unlock() }
        composeRule.waitForIdle()

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        composeRule.activityRule.scenario.onActivity { recreated ->
            assertNotSame(before, recreated)
            assertSame(model, vaultOf(recreated))
            assertTrue(model.unlocked)
            assertTrue(recreated.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        }
    }

    private fun vaultOf(activity: MainActivity) = ViewModelProvider(activity)[VaultViewModel::class.java]
}
