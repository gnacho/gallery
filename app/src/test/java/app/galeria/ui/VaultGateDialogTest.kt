package app.galeria.ui

import android.app.KeyguardManager
import android.text.InputType
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import app.galeria.R
import app.galeria.data.LegacyVaultFixture
import app.galeria.data.PrivateVault
import app.galeria.data.TestVault
import app.galeria.data.VaultFormat
import app.galeria.data.VaultRecoveryCode
import app.galeria.data.VaultStatus
import app.galeria.ui.VaultTestSupport.application
import app.galeria.ui.VaultTestSupport.viewModel
import app.galeria.ui.VaultTestSupport.waitUntil
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VaultGateDialogTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<GalleryVisualTestActivity>()
    private val keystore = TestVault.ownKeystore()
    private val keyguard = shadowOf(application.getSystemService(KeyguardManager::class.java))
    private val model = viewModel { PrivateVault(application, keystore) }

    @Test
    fun setUpLeadsToTheCodeAndThenToThePrompt() {
        show()
        listOf(R.string.vault_setup_message, R.string.vault_setup_code, R.string.vault_setup_uninstall).forEach(::assertShown)
        assertNotShown(R.string.vault_setup_upgrade)
        assertNotShown(R.string.vault_start_over_warning)
        click(R.string.vault_setup_accept) { model.gate is VaultGate.SaveCode }
        composeRule.onNodeWithText(code()).assertIsDisplayed()
        assertShown(R.string.vault_code_pending)
        click(R.string.vault_code_saved) { model.gate is VaultGate.Prompt }
    }

    @Test
    fun cancellingTheExplanationCreatesNothing() {
        val pairs = keystore.keyIds()
        show()

        click(R.string.cancel) { model.gate == null }

        assertNotShown(R.string.vault_setup_title)
        assertEquals(pairs, keystore.keyIds())
        assertIs<VaultStatus.New>(vault().status())
    }

    @OptIn(ExperimentalStdlibApi::class)
    @Test
    fun oldFilesAreExplainedBeforeTheyMove() {
        TestVault.addOld(application, VaultFormat.Legacy, LegacyVaultFixture.hexToByteArray())
        show()

        assertShown(R.string.vault_setup_upgrade)
    }

    @Test
    fun cancellingTheCodeDiscardsIt() {
        val pairs = keystore.keyIds()
        show()
        click(R.string.vault_setup_accept) { model.gate is VaultGate.SaveCode }
        val code = code()

        click(R.string.cancel) { model.gate == null }

        composeRule.onNodeWithText(code).assertDoesNotExist()
        waitUntil("the unused pair to go") { keystore.keyIds() == pairs }
        assertIs<VaultStatus.New>(vault().status())
    }

    @Test
    fun changingTheCodeSaysWhichOneWorksUntilItIsConfirmed() {
        TestVault.install(application)
        composeRule.setContent { VaultGateDialog(model) }
        startChangingTheCode()
        assertShown(R.string.vault_code_new_title)
        assertShown(R.string.vault_code_replace_pending)

        click(R.string.cancel) { model.gate == null }
        file().open(TestVault.code)

        startChangingTheCode()
        val code = code()
        click(R.string.vault_code_saved) { model.gate == null }
        file().open(requireNotNull(VaultRecoveryCode.parse(code)))
        assertTrue(runCatching { file().open(TestVault.code) }.isFailure)
    }

    @Test
    fun aChangeOfCodeThatFailsKeepsTheCodeOnTheScreen() {
        TestVault.install(application)
        composeRule.setContent { VaultGateDialog(model) }
        startChangingTheCode()
        val code = code()
        val block = File(application.filesDir, "vault_keys/keys.tmp").apply { check(mkdirs()) }

        click(R.string.vault_code_saved) { codeError() != null }

        composeRule.onNodeWithText(code).assertExists()
        assertShown(R.string.vault_code_replace_failed)
        assertShown(R.string.vault_code_replace_pending)
        file().open(TestVault.code)
        block.delete()
    }

    /** Nothing on the screen may say then which code is the good one. */
    @Test
    fun aChangeOfCodeThatMayBeSavedSaysToKeepBoth() {
        TestVault.install(application)
        composeRule.setContent { VaultGateDialog(model) }
        startChangingTheCode()
        val code = code()
        val folder = File(application.filesDir, "vault_keys")
        assertTrue(folder.setReadable(false))
        assumeFalse("Running as root", folder.canRead())
        try {
            click(R.string.vault_code_saved) { codeError() != null }
        } finally {
            folder.setReadable(true)
        }

        composeRule.onNodeWithText(code).assertExists()
        assertShown(R.string.vault_code_unsure)
        assertNotShown(R.string.vault_code_replace_pending)
        assertNotShown(R.string.vault_code_replace_failed)
    }

    @Test
    fun nothingCanBePressedWhileTheKeysAreMade() {
        val slow = VaultViewModel(application, Dispatchers.IO.limitedParallelism(1)) { PrivateVault(application, keystore) }
        show(slow)
        val hold = CountDownLatch(1)
        slow.closeInBackground { hold.await() }
        try {
            button(R.string.vault_setup_accept).performClick()
            assertTrue(slow.preparing)
            button(R.string.vault_setup_accept).assertIsNotEnabled()
            button(R.string.cancel).assertIsNotEnabled()
        } finally {
            hold.countDown()
        }
        waitUntil("the code") { slow.gate is VaultGate.SaveCode && !slow.preparing }
        composeRule.waitForIdle()
        button(R.string.cancel).assertIsEnabled()
    }

    @Test
    fun aLostVaultTellsApartWhatIsWrongWithACode() {
        showLost()
        assertShown(R.string.vault_lost_message)
        button(R.string.vault_recover).assertIsNotEnabled()
        field().performTextInput("0000")
        button(R.string.vault_recover).assertIsEnabled()
        recover()
        assertOnlyError(R.string.vault_code_typo)
        // What was typed is there to be corrected, and can be read.
        field().assertTextContains("0000")

        field().performTextReplacement(VaultRecoveryCode.random().grouped())
        recover()
        assertOnlyError(R.string.vault_code_wrong)

        keyguard.setIsDeviceSecure(false)
        recover()
        assertOnlyError(R.string.vault_lock_required)

        keyguard.setIsDeviceSecure(true)
        field().performTextReplacement(TestVault.code.grouped().lowercase().replace('-', ' '))
        click(R.string.vault_recover) { model.gate is VaultGate.Prompt }
    }

    @Test
    fun cancellingALostVaultForgetsWhatWasTyped() {
        showLost()
        field().performTextInput("0000")

        click(R.string.cancel) { model.gate == null }

        assertEquals("", model.typedCode)
        assertIs<VaultStatus.Lost>(vault().status())
    }

    @Test
    fun startingOverWarnsAndCanStillBeCancelled() {
        showLost()
        val keys = File(application.filesDir, "vault_keys/keys")
        val before = keys.readBytes().toList()
        composeRule.onNodeWithText(text(R.string.vault_lost_start_new)).performScrollTo()
        click(R.string.vault_lost_start_new) { model.gate is VaultGate.SetUp }
        assertShown(R.string.vault_start_over_warning)

        click(R.string.cancel) { model.gate == null }

        assertTrue(keystore.keyIds().isEmpty())
        assertEquals(before, keys.readBytes().toList())
    }

    @Test
    fun startingOverLeadsToANewCode() {
        showLost()
        composeRule.onNodeWithText(text(R.string.vault_lost_start_new)).performScrollTo()
        click(R.string.vault_lost_start_new) { model.gate is VaultGate.SetUp }

        click(R.string.vault_setup_accept) { model.gate is VaultGate.SaveCode }

        assertShown(R.string.vault_code_pending)
    }

    @Test
    fun withoutAKeyFileThereIsNoCodeToAskFor() {
        TestVault.install(application)
        File(application.filesDir, "vault_keys").listFiles()!!.forEach { it.writeBytes(byteArrayOf(1)) }
        show()

        assertShown(R.string.vault_lost_no_keys)
        field().assertDoesNotExist()
        assertNotShown(R.string.vault_recover)
        assertShown(R.string.vault_lost_start_new)
    }

    @Test
    fun startingOverWithoutAKeyFileDoesNotSpeakOfRecovering() {
        TestVault.install(application)
        File(application.filesDir, "vault_keys").listFiles()!!.forEach { it.writeBytes(byteArrayOf(1)) }
        show()

        click(R.string.vault_lost_start_new) { model.gate is VaultGate.SetUp }

        assertShown(R.string.vault_lost_start_new)
        assertNotShown(R.string.vault_setup_title)
        assertShown(R.string.vault_start_over_no_keys)
        assertNotShown(R.string.vault_start_over_warning)
    }

    /** This activity is not secure, so the flag can only come from the dialog itself. */
    @Test
    fun theDialogKeepsItselfOutOfScreenshots() {
        show()

        assertEquals(0, composeRule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)
        val dialog = assertNotNull(ShadowDialog.getLatestDialog()?.window)
        assertTrue(dialog.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
    }

    @Test
    fun theKeyboardTakesTheCodeForAPassword() {
        showLost()
        field().performClick()
        composeRule.waitForIdle()

        val editor = EditorInfo()
        val view = (field().fetchSemanticsNode().root as ViewRootForTest).view
        assertNotNull(composeRule.runOnUiThread { view.onCreateInputConnection(editor) })

        assertEquals(InputType.TYPE_CLASS_TEXT, editor.inputType and InputType.TYPE_MASK_CLASS)
        assertEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD, editor.inputType and InputType.TYPE_MASK_VARIATION)
    }

    /** Services that are not accessibility tools do not get them. The text stays, so a screen reader reads it. */
    @Test
    fun codesAreMarkedAsSensitive() {
        show()
        click(R.string.vault_setup_accept) { model.gate is VaultGate.SaveCode }
        assertSensitive(composeRule.onNodeWithText(code()))
        click(R.string.cancel) { model.gate == null }

        TestVault.install(application)
        keystore.pairs.clear()
        composeRule.runOnUiThread { model.requestUnlock() }
        waitUntil("the loss") { model.gate is VaultGate.Lost }
        composeRule.waitForIdle()
        assertSensitive(field())
    }

    private fun showLost() {
        TestVault.install(application)
        keystore.pairs.clear()
        show()
    }

    private fun show(model: VaultViewModel = this.model) {
        keyguard.setIsDeviceSecure(true)
        composeRule.setContent { VaultGateDialog(model) }
        composeRule.runOnUiThread { model.requestUnlock() }
        waitUntil("the gate") { model.gate != null && !model.preparing }
        composeRule.waitForIdle()
    }

    private fun startChangingTheCode() {
        composeRule.runOnUiThread {
            model.unlock()
            model.newCode()
        }
        waitUntil("the code") { model.gate is VaultGate.SaveCode && !model.preparing }
        composeRule.waitForIdle()
    }

    private fun recover() {
        val before = model.gate
        click(R.string.vault_recover) { model.gate !== before }
    }

    private fun assertOnlyError(expected: Int) {
        for (id in listOf(R.string.vault_code_typo, R.string.vault_code_wrong, R.string.vault_lock_required)) {
            if (id == expected) assertShown(id) else assertNotShown(id)
        }
    }

    private fun assertSensitive(node: SemanticsNodeInteraction) =
        assertEquals(true, node.fetchSemanticsNode().config.getOrNull(SemanticsProperties.IsSensitiveData))

    // A supporting text is merged into its field.
    private fun assertShown(id: Int) = composeRule.onNodeWithText(text(id), useUnmergedTree = true).assertExists().let { }

    private fun assertNotShown(id: Int) = composeRule.onNodeWithText(text(id), useUnmergedTree = true).assertDoesNotExist()

    private fun click(label: Int, done: () -> Boolean) {
        button(label).performClick()
        waitUntil("the next step") { done() && !model.preparing }
        composeRule.waitForIdle()
    }

    private fun button(label: Int) = composeRule.onNodeWithText(text(label))

    private fun field() = composeRule.onNode(hasSetTextAction())

    private fun codeError() = (model.gate as? VaultGate.SaveCode)?.error

    private fun code() = assertIs<VaultGate.SaveCode>(model.gate).code

    private fun vault() = PrivateVault(application, keystore)

    private fun file() = assertIs<VaultStatus.Ready>(vault().status()).file

    private fun text(id: Int) = application.getString(id)
}
