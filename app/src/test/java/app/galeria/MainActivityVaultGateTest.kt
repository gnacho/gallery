package app.galeria

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Parcel
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import app.galeria.data.LegacyVaultFixture
import app.galeria.data.PrivateVault
import app.galeria.data.SoftwareVaultKeystore
import app.galeria.data.TestVault
import app.galeria.data.VaultFormat
import app.galeria.ui.VaultGate
import app.galeria.ui.VaultTestSupport
import app.galeria.ui.VaultViewModel
import app.galeria.ui.unlock
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow

/** The steps to the vault in the real activity, through rotations and stops. The tests answer the prompt. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [MainActivityVaultGateTest.ShadowPrompt::class])
class MainActivityVaultGateTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()
    private val application = VaultTestSupport.application
    private val keystore = TestVault.ownKeystore()

    /** Before the activity asks for its own, which then is this one. */
    private val injection = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) {
            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    VaultTestSupport.viewModel { PrivateVault(application, keystore) } as T
            }
            ViewModelProvider(activity as ComponentActivity, factory)[VaultViewModel::class.java]
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    @Before
    fun setUp() {
        ShadowPrompt.shown.clear()
        application.registerActivityLifecycleCallbacks(injection)
        shadowOf(application.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
    }

    @After
    fun tearDown() = application.unregisterActivityLifecycleCallbacks(injection)

    @Test
    fun aSetUpSurvivesRotationsAndItsCodeIsNeverSaved() {
        val controller = start()
        val model = vaultOf(controller)
        request(model)
        rotate(controller)
        click(R.string.vault_setup_accept) { model.gate is VaultGate.SaveCode }
        val code = assertIs<VaultGate.SaveCode>(model.gate).code

        val saved = rotate(controller)
        assertFalse(contains(saved, code))
        composeRule.onNodeWithText(code).assertExists()

        click(R.string.vault_code_saved) { ShadowPrompt.shown.size == 1 }
        // The rotation takes the prompt away, and the code is back.
        assertFalse(contains(rotate(controller), code))
        waitUntil("the code") { model.gate is VaultGate.SaveCode }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(code).assertExists()

        click(R.string.vault_code_saved) { ShadowPrompt.shown.size == 2 }
        ShadowPrompt.shown.last().succeed()
        waitUntil("the vault") { model.unlocked }
    }

    @Test
    fun aTypedCodeSurvivesARotationAndIsNeverSaved() {
        TestVault.install(application)
        keystore.pairs.clear()
        val controller = start()
        val model = vaultOf(controller)
        request(model)
        val typed = TestVault.code.grouped()
        composeRule.onNode(hasSetTextAction()).performScrollTo().performTextInput(typed)

        assertFalse(contains(rotate(controller), typed))

        assertEquals(typed, model.typedCode)
        composeRule.onNodeWithText(typed).assertExists()
        composeRule.onNodeWithText(text(R.string.vault_lost_start_new)).performScrollTo()
        click(R.string.vault_lost_start_new) { model.gate is VaultGate.SetUp }
        rotate(controller)
        composeRule.onNodeWithText(text(R.string.vault_start_over_warning)).assertExists()
    }

    @Test
    fun aChangeOfCodeSurvivesARotationAndWaitsForTheOwnerAfterLeaving() {
        TestVault.install(application)
        val controller = start()
        val model = vaultOf(controller)
        composeRule.runOnUiThread {
            model.unlock()
            model.newCode()
        }
        waitUntil("the code") { model.gate is VaultGate.SaveCode }
        val code = assertIs<VaultGate.SaveCode>(model.gate).code

        assertFalse(contains(rotate(controller), code))
        composeRule.onNodeWithText(code).assertExists()
        leaveAndReturn(controller)

        assertFalse(model.unlocked)
        composeRule.onNodeWithText(code).assertDoesNotExist()
        composeRule.runOnUiThread { model.requestUnlock() }
        waitUntil("the prompt") { ShadowPrompt.shown.size == 1 }
        composeRule.onNodeWithText(code).assertDoesNotExist()
        ShadowPrompt.shown.single().succeed()
        waitUntil("the vault") { model.unlocked }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(code).assertExists()
        click(R.string.cancel) { model.gate == null }
        composeRule.onNodeWithText(code).assertDoesNotExist()
    }

    @Test
    fun leavingCancelsThePromptAndReturningAsksAgain() {
        TestVault.install(application)
        val controller = start()
        val model = vaultOf(controller)
        composeRule.runOnUiThread { model.requestUnlock() }
        waitUntil("the prompt") { ShadowPrompt.shown.size == 1 }

        controller.pause().stop()
        assertTrue(ShadowPrompt.shown.single().cancellation.isCanceled)
        assertNull(model.gate)
        controller.start().resume()

        waitUntil("another prompt") { ShadowPrompt.shown.size == 2 }
        ShadowPrompt.shown.last().succeed()
        waitUntil("the vault") { model.unlocked }
    }

    /** As if showing the prompt stopped the activity, and it came back once answered. */
    @Test
    fun aPromptThatStopsTheActivityEndsUpOpening() {
        TestVault.install(application)
        val controller = start()
        val model = vaultOf(controller)
        composeRule.runOnUiThread { model.requestUnlock() }
        waitUntil("the prompt") { ShadowPrompt.shown.size == 1 }
        controller.pause().stop().start().resume()
        waitUntil("another prompt") { ShadowPrompt.shown.size == 2 }

        controller.pause().stop()
        val second = ShadowPrompt.shown.last()
        assertFalse(second.cancellation.isCanceled)
        second.succeed()
        composeRule.waitForIdle()
        assertFalse(model.unlocked)
        controller.start().resume()

        waitUntil("the vault") { model.unlocked }
        assertEquals(2, ShadowPrompt.shown.size)
    }

    /** The dialog has a window of its own. This is the one behind it, which is what Recents shows. */
    @Test
    fun theWindowIsSecureFromTheFirstStep() {
        val controller = start()
        val model = vaultOf(controller)
        fun isSecure() = controller.get().window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        assertFalse(isSecure())

        request(model)

        assertFalse(model.unlocked)
        assertTrue(isSecure())
        click(R.string.cancel) { model.gate == null }
        waitUntil("the end of the flag") { !isSecure() }
    }

    @Test
    fun weakBiometricsNeverOpenTheVault() {
        TestVault.install(application)
        val model = vaultOf(start())

        composeRule.runOnUiThread { model.requestUnlock() }

        waitUntil("the prompt") { ShadowPrompt.shown.size == 1 }
        assertEquals(BIOMETRIC_STRONG or DEVICE_CREDENTIAL, ShadowPrompt.shown.single().authenticators)
    }

    /** No key depends on this prompt, so nothing else would refuse them. */
    @OptIn(ExperimentalStdlibApi::class)
    @Test
    fun weakBiometricsDoNotOpenTheOldVaultEither() {
        TestVault.addOld(application, VaultFormat.Legacy, LegacyVaultFixture.hexToByteArray())
        keystore.canCreate = false
        val model = vaultOf(start())
        request(model)

        click(R.string.vault_setup_accept) { ShadowPrompt.shown.size == 1 }

        val shown = ShadowPrompt.shown.single()
        assertNull(shown.crypto)
        assertEquals(BIOMETRIC_STRONG or DEVICE_CREDENTIAL, shown.authenticators)
        shown.succeed()
        waitUntil("the vault") { model.unlocked }
    }

    /** The answer waits for the activity to be back, and the activity does not come back. */
    @Test
    fun anAnswerThatNobodyWaitsForReleasesItsCipher() {
        TestVault.install(application)
        val controller = start()
        val model = vaultOf(controller)
        composeRule.runOnUiThread { model.requestUnlock() }
        waitUntil("the prompt") { ShadowPrompt.shown.size == 1 }
        controller.pause().stop().start().resume()
        waitUntil("another prompt") { ShadowPrompt.shown.size == 2 }
        controller.pause().stop()
        ShadowPrompt.shown.last().succeed()
        composeRule.waitForIdle()
        val cipher = assertNotNull(ShadowPrompt.shown.last().crypto).cipher
        assertTrue(cipher in keystore.unreleased)

        controller.destroy()

        waitUntil("the release") { cipher !in keystore.unreleased }
        assertFalse(model.unlocked)
    }

    @Test
    fun aFailedAttemptIsNotToldAnyMoreOnceAnotherOneOpensTheVault() {
        val model = vaultOf(start())
        request(model)
        click(R.string.vault_setup_accept) { model.gate is VaultGate.SaveCode }
        val folder = File(application.filesDir, "vault_keys").apply { check(mkdirs()) }
        click(R.string.vault_code_saved) { ShadowPrompt.shown.size == 1 }
        // The keys are written but not synced.
        assertTrue(folder.setReadable(false))
        assumeFalse("Running as root", folder.canRead())
        try {
            ShadowPrompt.shown.single().succeed()
            waitUntil("the doubt") { (model.gate as? VaultGate.SaveCode)?.error == R.string.vault_code_unsure && !model.preparing }
        } finally {
            folder.setReadable(true)
        }
        assertEquals(1, timesShown(R.string.vault_code_unsure))
        val pairs = keystore.pairs.toMap()
        keystore.pairs.clear()
        // In the dialog, and behind it.
        click(R.string.vault_code_saved) { timesShown(R.string.vault_code_unsure) == 2 && !model.preparing }
        keystore.pairs += pairs

        click(R.string.vault_code_saved) { ShadowPrompt.shown.size == 2 }
        ShadowPrompt.shown.last().succeed()

        waitUntil("the vault") { model.unlocked && !model.preparing }
        assertEquals(0, timesShown(R.string.vault_code_unsure))
        assertEquals(0, timesShown(R.string.vault_open_failed))
    }

    @Test
    fun aFailureToldAsAnotherAttemptStartsIsShown() {
        val model = vaultOf(start())
        request(model)
        val keyguard = shadowOf(application.getSystemService(KeyguardManager::class.java))

        // All the threads of Dispatchers.IO, so that the attempt is still going on when the screen is drawn.
        val hold = CountDownLatch(1)
        repeat(64) { CoroutineScope(Dispatchers.IO).launch { hold.await() } }
        try {
            composeRule.runOnUiThread {
                keyguard.setIsDeviceSecure(false)
                model.setUp()
                model.requestUnlock()
            }
            composeRule.waitForIdle()

            assertTrue(model.preparing)
            assertEquals(1, timesShown(R.string.vault_lock_required))
        } finally {
            hold.countDown()
        }
        waitUntil("the gate") { model.gate != null && !model.preparing }
    }

    /** It is a result, and what comes next does not make it old. */
    @Test
    fun anotherAttemptDoesNotTakeAwayWhatIsNotAFailure() {
        TestVault.install(application)
        val model = vaultOf(start())
        composeRule.runOnUiThread {
            model.unlock()
            model.newCode()
        }
        waitUntil("the code") { model.gate is VaultGate.SaveCode && !model.preparing }
        click(R.string.vault_code_saved) { timesShown(R.string.vault_code_replaced) == 1 && !model.preparing }

        composeRule.runOnUiThread {
            model.lock()
            model.requestUnlock()
        }
        waitUntil("the prompt") { ShadowPrompt.shown.size == 1 }

        assertEquals(1, timesShown(R.string.vault_code_replaced))
    }

    private fun timesShown(message: Int) = composeRule.onAllNodesWithText(text(message)).fetchSemanticsNodes().size

    private fun start(): ActivityController<MainActivity> =
        Robolectric.buildActivity(MainActivity::class.java).setup().also { composeRule.waitForIdle() }

    private fun request(model: VaultViewModel) {
        composeRule.runOnUiThread { model.requestUnlock() }
        waitUntil("the gate") { model.gate != null && !model.preparing }
        composeRule.waitForIdle()
    }

    /** Returns what the activity saves at that moment. */
    private fun rotate(controller: ActivityController<MainActivity>): Bundle {
        val saved = Bundle()
        controller.saveInstanceState(saved)
        controller.recreate()
        composeRule.waitForIdle()
        return saved
    }

    private fun leaveAndReturn(controller: ActivityController<MainActivity>) {
        controller.pause().stop()
        controller.start().resume()
        composeRule.waitForIdle()
    }

    private fun contains(saved: Bundle, text: String): Boolean {
        assertFalse(saved.isEmpty)
        val control = Bundle(saved).apply { putBundle("control", Bundle().apply { putString("text", text) }) }
        assertTrue(text in written(control), "The search does not find what is there")
        return text in written(saved)
    }

    /** The bundle as it goes to disk, read as the UTF-16 that parcels use for text, from both alignments. */
    private fun written(bundle: Bundle): String {
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(bundle)
            val bytes = parcel.marshall()
            return String(bytes, Charsets.UTF_16LE) + String(bytes, 1, bytes.size - 1, Charsets.UTF_16LE) + String(bytes)
        } finally {
            parcel.recycle()
        }
    }

    private fun click(label: Int, done: () -> Boolean) {
        composeRule.onNodeWithText(text(label)).performClick()
        waitUntil("the next step") { done() }
        composeRule.waitForIdle()
    }

    /** The prompt is shown from an effect, which only runs with the clock of the rule. */
    private fun waitUntil(what: String, condition: () -> Boolean) = VaultTestSupport.waitUntil(what) {
        composeRule.waitForIdle()
        condition()
    }

    private fun text(id: Int) = application.getString(id)

    private fun vaultOf(controller: ActivityController<MainActivity>) =
        ViewModelProvider(controller.get())[VaultViewModel::class.java]

    /** The system prompt: it only takes note of what it is asked, and reports a cancellation as the real one does. */
    @Implements(BiometricPrompt::class)
    class ShadowPrompt {
        class Shown(
            val crypto: BiometricPrompt.CryptoObject?,
            val authenticators: Int,
            val cancellation: CancellationSignal,
            private val callback: BiometricPrompt.AuthenticationCallback,
        ) {
            /** Once answered, a cancellation does nothing. */
            fun succeed() {
                cancellation.setOnCancelListener(null)
                crypto?.let { SoftwareVaultKeystore.authenticate(it.cipher!!) }
                callback.onAuthenticationSucceeded(Shadow.newInstanceOf(BiometricPrompt.AuthenticationResult::class.java))
            }
        }

        @RealObject
        private lateinit var prompt: BiometricPrompt

        @Implementation
        fun authenticate(cancel: CancellationSignal, executor: Executor, callback: BiometricPrompt.AuthenticationCallback) =
            show(null, cancel, executor, callback)

        @Implementation
        fun authenticate(
            crypto: BiometricPrompt.CryptoObject,
            cancel: CancellationSignal,
            executor: Executor,
            callback: BiometricPrompt.AuthenticationCallback,
        ) = show(crypto, cancel, executor, callback)

        private fun show(
            crypto: BiometricPrompt.CryptoObject?,
            cancel: CancellationSignal,
            executor: Executor,
            callback: BiometricPrompt.AuthenticationCallback,
        ) {
            shown += Shown(crypto, prompt.allowedAuthenticators, cancel, callback)
            cancel.setOnCancelListener {
                executor.execute { callback.onAuthenticationError(BiometricPrompt.BIOMETRIC_ERROR_CANCELED, "") }
            }
        }

        companion object {
            val shown = mutableListOf<Shown>()
        }
    }
}
