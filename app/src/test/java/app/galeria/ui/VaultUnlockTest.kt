package app.galeria.ui

import android.app.KeyguardManager
import android.os.Looper
import app.galeria.R
import app.galeria.data.LegacyVaultFixture
import app.galeria.data.PrivateVault
import app.galeria.data.SoftwareVaultKeystore
import app.galeria.data.TestVault
import app.galeria.data.entries
import app.galeria.data.VaultFormat
import app.galeria.data.VaultKeyFile
import app.galeria.data.VaultRecoveryCode
import app.galeria.data.VaultStatus
import app.galeria.ui.VaultTestSupport.application
import app.galeria.ui.VaultTestSupport.files
import app.galeria.ui.VaultTestSupport.item
import app.galeria.ui.VaultTestSupport.viewModel
import app.galeria.ui.VaultTestSupport.waitUntil
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.coroutines.CoroutineContext
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** From the request to open the vault to the open vault, with the tests answering the prompt. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VaultUnlockTest {
    private val keystore = TestVault.ownKeystore()
    private val keyguard = shadowOf(application.getSystemService(KeyguardManager::class.java))
    private val model = viewModel { PrivateVault(application, keystore) }

    @Before
    fun hasAScreenLock() = keyguard.setIsDeviceSecure(true)

    @Test
    fun setUpExplainsShowsTheCodeAsksAndOpens() {
        model.requestUnlock()
        waitUntil("the explanation") { model.gate == VaultGate.SetUp(VaultSetUp.Empty) }
        assertEquals(TestVault.ownKeystore().keyIds(), keystore.keyIds())
        model.setUp()
        val code = shownCode()
        model.codeSaved()
        val prompt = prompt()
        assertIs<VaultStatus.New>(vault().status())
        assertFalse(model.unlocked)

        model.answer(prompt)

        waitUntil("the vault") { model.unlocked && model.content is VaultContent.Loaded }
        assertNull(model.gate)
        val file = assertIs<VaultStatus.Ready>(vault().status()).file
        file.open(assertNotNull(VaultRecoveryCode.parse(code)))
    }

    @Test
    fun cancellingThePromptOfASetUpGoesBackToTheSameCode() {
        model.requestUnlock()
        waitUntil("the explanation") { model.gate == VaultGate.SetUp(VaultSetUp.Empty) }
        model.setUp()
        val code = shownCode()
        model.codeSaved()

        model.promptFailed(prompt())

        assertEquals(code, shownCode())
        val pairs = keystore.keyIds().size
        model.cancelGate()
        assertNull(model.gate)
        waitUntil("the unused pair to go") { keystore.keyIds().size == pairs - 1 }
        assertIs<VaultStatus.New>(vault().status())
    }

    @Test
    fun anExistingVaultOnlyAsks() {
        TestVault.install(application)
        model.requestUnlock()
        val prompt = prompt()

        model.promptFailed(prompt)
        assertFalse(model.unlocked)
        // Too late: it has already failed.
        model.answer(prompt)
        assertFalse(model.unlocked)

        model.requestUnlock()
        model.answer(prompt())
        waitUntil("the vault") { model.unlocked }
    }

    @Test
    fun aLockCancelsThePromptAndTheReturnAsksAgain() {
        TestVault.install(application)
        model.requestUnlock()
        val left = prompt()

        model.lock()

        assertTrue(left.cancellation.isCanceled)
        assertTrue(model.askOnReturn)
        // The system may have answered just before.
        model.answer(left)
        waitUntil("the release") { left.cipher !in keystore.unreleased }
        assertFalse(model.unlocked)

        model.returned()
        assertFalse(model.askOnReturn)
        model.answer(prompt())
        waitUntil("the vault") { model.unlocked }
    }

    /** If it is the prompt that stops the activity on some device, it locks every time it is shown. */
    @Test
    fun aPromptThatStopsTheActivityOpensTheVaultAtTheSecondOne() {
        TestVault.install(application)
        model.requestUnlock()
        prompt()
        model.lock()
        model.returned()
        val second = prompt()

        model.lock()
        assertFalse(second.cancellation.isCanceled)
        assertFalse(model.askOnReturn)
        model.answer(second)
        waitUntil("the vault") { model.unlocked }

        // Only that one: from now on, leaving cancels again.
        model.lock()
        model.requestUnlock()
        val next = prompt()
        model.lock()
        assertTrue(next.cancellation.isCanceled)
    }

    @Test
    fun leavingThePromptOfASetUpGoesBackToTheSameCode() {
        model.requestUnlock()
        waitUntil("the explanation") { model.gate == VaultGate.SetUp(VaultSetUp.Empty) }
        model.setUp()
        val code = shownCode()
        model.codeSaved()
        val left = prompt()

        model.lock()

        assertTrue(left.cancellation.isCanceled)
        assertFalse(model.askOnReturn)
        assertEquals(code, shownCode())
        model.codeSaved()
        model.answer(prompt())
        waitUntil("the vault") { model.unlocked }
    }

    @Test
    fun leavingThePromptOfARecoveryAsksAgainWithoutTheCode() {
        TestVault.install(application)
        keystore.pairs.clear()
        model.requestUnlock()
        waitUntil("the loss") { model.gate is VaultGate.Lost }
        model.typeCode(TestVault.code.grouped())
        model.recover(model.typedCode)
        prompt()

        model.lock()
        model.returned()
        // This one the user cancels, and what was typed is still there.
        model.promptFailed(prompt())
        assertIs<VaultGate.Lost>(model.gate)
        assertEquals(TestVault.code.grouped(), model.typedCode)
        waitUntil("the unused pair to go") { keystore.keyIds().isEmpty() }

        model.recover(model.typedCode)
        model.answer(prompt())
        waitUntil("the vault") { model.unlocked }
        assertEquals("", model.typedCode)
    }

    @Test
    fun anOperationThatIsGoneAsksAgain() {
        TestVault.install(application)
        keystore.dropsOperations = true
        model.requestUnlock()
        val first = prompt()
        keystore.dropsOperations = false

        model.answer(first)

        val second = prompt()
        assertEquals(R.string.vault_prompt_expired, model.event?.message)
        assertFalse(model.unlocked)
        model.answer(second)
        waitUntil("the vault") { model.unlocked }
    }

    @Test
    fun anOperationThatIsGoneDoesNotLoseTheCodeOfASetUp() {
        model.requestUnlock()
        waitUntil("the explanation") { model.gate == VaultGate.SetUp(VaultSetUp.Empty) }
        model.setUp()
        val code = shownCode()
        keystore.dropsOperations = true
        model.codeSaved()
        val first = prompt()
        keystore.dropsOperations = false

        model.answer(first)
        model.answer(prompt())

        waitUntil("the vault") { model.unlocked }
        keyFile().open(assertNotNull(VaultRecoveryCode.parse(code)))
    }

    /** Any other failure is not the prompt's, so asking again would not help. */
    @Test
    fun anotherFailureToOpenDoesNotAskAgain() {
        TestVault.install(application)
        val right = keystore.pairs.getValue(TestVault.file.keyId)
        keystore.create(TestVault.file.keyId)
        while (keystore.pairs.getValue(TestVault.file.keyId) === right) keystore.create(TestVault.file.keyId)
        model.requestUnlock()

        model.answer(prompt())

        waitUntil("the failure") { model.event?.message == R.string.vault_open_failed }
        assertNull(model.gate)
        assertFalse(model.unlocked)
    }

    /** While its own keys work, a code opens nothing. */
    @Test
    fun aWorkingVaultCannotBeRecovered() {
        TestVault.install(application)
        val pairs = keystore.keyIds()

        model.recover(TestVault.code.grouped())
        assertFalse(model.preparing)
        assertNull(model.gate)

        // Nor if it works again by the time the code is typed.
        val pair = keystore.pairs.getValue(TestVault.file.keyId)
        keystore.pairs.remove(TestVault.file.keyId)
        model.requestUnlock()
        waitUntil("the loss") { model.gate is VaultGate.Lost }
        keystore.pairs[TestVault.file.keyId] = pair
        model.recover(TestVault.code.grouped())
        waitUntil("the refusal") { lostError() == R.string.vault_recover_failed }
        assertEquals(pairs, keystore.keyIds())
    }

    @Test
    @OptIn(ExperimentalStdlibApi::class)
    fun oldFilesWithoutTheirKeyAreSaidToBeUnreadableAndKept() {
        val old = addLegacy()
        TestVault.install(application)
        keystore.old = null
        model.requestUnlock()

        model.answer(prompt())

        waitUntil("the result") { model.event?.message == R.string.vault_migration_no_key }
        val file = File(application.filesDir, "vault/${old.fileName}")
        assertContentEquals(LegacyVaultFixture.hexToByteArray(), file.readBytes())
        assertEquals(VaultFormat.Legacy, vault().entries().single().format)
        var picture: VaultPicture? = null
        CoroutineScope(Dispatchers.Main).launch { picture = model.image(old, 100) }
        waitUntil("the picture") { picture != null }
        assertEquals(VaultFailure.KeyMissing, assertIs<VaultPicture.Failed>(picture).failure)
    }

    @Test
    fun aMigrationThatEndsAtOnceIsStillToldAndLeavesNoProgress() {
        addLegacy()
        TestVault.install(application)
        keystore.old = null
        // Done before the caller gets to suspend, so the caller goes on ahead of all that was posted meanwhile.
        val atOnce = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) = thread { block.run() }.join()
        }
        val model = VaultViewModel(application, atOnce) { PrivateVault(application, keystore) }
        model.requestUnlock()
        waitUntil("the prompt") { model.gate is VaultGate.Prompt }

        model.answer(assertNotNull(model.takePrompt()))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(R.string.vault_migration_no_key, model.event?.message)
        assertNull(model.migration)
    }

    @Test
    fun aLockAfterThePromptWins() {
        TestVault.install(application)
        val gate = CountDownLatch(1)
        // The reading of the key file, which comes between the answer and the open vault, waits here.
        val slow = VaultViewModel(application, Dispatchers.IO.limitedParallelism(1)) { PrivateVault(application, keystore) }
        slow.requestUnlock()
        val prompt = prompt(slow)
        slow.closeInBackground { gate.await() }

        slow.answer(prompt)
        slow.lock()
        gate.countDown()

        // The next request is only accepted once the previous unlock has ended.
        waitUntil("the next prompt") {
            slow.requestUnlock()
            slow.gate is VaultGate.Prompt
        }
        assertFalse(slow.unlocked)
    }

    @Test
    fun aPromptNotShownYetIsDroppedByALock() {
        TestVault.install(application)
        model.requestUnlock()
        waitUntil("the prompt") { model.gate is VaultGate.Prompt }

        model.lock()

        assertNull(model.gate)
        assertNull(model.takePrompt())
    }

    @Test
    fun unusedPromptsReleaseTheirCipher() {
        TestVault.install(application)
        model.requestUnlock()
        val prompt = prompt()
        val cipher = assertNotNull(prompt.cipher)
        // Checking the state of the vault has left none behind.
        assertEquals(setOf(cipher), keystore.unreleased.toSet())

        model.promptFailed(prompt)

        waitUntil("the release") { cipher !in keystore.unreleased }
    }

    @Test
    fun aLostVaultOpensWithItsCode() {
        TestVault.install(application)
        keystore.pairs.clear()
        model.requestUnlock()
        waitUntil("the loss") { model.gate is VaultGate.Lost }
        assertTrue(assertIs<VaultGate.Lost>(model.gate).recoverable)

        model.recover("0000")
        assertEquals(R.string.vault_code_typo, lostError())
        model.recover(VaultRecoveryCode.random().grouped())
        waitUntil("the answer") { lostError() == R.string.vault_code_wrong }
        assertTrue(keystore.keyIds().isEmpty())

        keyguard.setIsDeviceSecure(false)
        model.recover(TestVault.code.grouped())
        assertEquals(R.string.vault_lock_required, lostError())
        assertTrue(keystore.keyIds().isEmpty())

        keyguard.setIsDeviceSecure(true)
        model.recover(TestVault.code.grouped().lowercase())
        model.answer(prompt())
        waitUntil("the vault") { model.unlocked }
        assertIs<VaultStatus.Ready>(vault().status())
    }

    @Test
    fun aLostVaultCanBeLeftBehind() {
        TestVault.install(application)
        keystore.pairs.clear()
        model.requestUnlock()
        waitUntil("the loss") { model.gate is VaultGate.Lost }

        model.startNewVault()
        assertEquals(VaultGate.SetUp(VaultSetUp.StartOver), model.gate)
        model.cancelGate()
        assertIs<VaultStatus.Lost>(vault().status())

        model.requestUnlock()
        waitUntil("the loss") { model.gate is VaultGate.Lost }
        model.startNewVault()
        model.setUp()
        shownCode()
        model.codeSaved()
        model.answer(prompt())
        waitUntil("the vault") { model.unlocked }
        assertTrue(assertIs<VaultStatus.Ready>(vault().status()).file.vaultId != TestVault.file.vaultId)
    }

    @Test
    fun theCodeChangesOnlyWhenTheNewOneIsSaved() {
        TestVault.install(application)
        model.newCode()
        assertNull(model.gate)
        model.unlock()
        waitUntil("the list") { model.content is VaultContent.Loaded }
        model.newCode()
        shownCode()
        model.cancelGate()
        keyFile().open(TestVault.code)
        assertTrue(TestVault.file.keyId in keystore.keyIds())

        model.newCode()
        val code = shownCode()
        model.codeSaved()

        waitUntil("the change") { model.event?.message == R.string.vault_code_replaced }
        assertNull(model.gate)
        keyFile().open(assertNotNull(VaultRecoveryCode.parse(code)))
        assertTrue(runCatching { keyFile().open(TestVault.code) }.isFailure)
    }

    @Test
    fun openingMovesTheOldFiles() {
        val old = addLegacy()
        TestVault.install(application)
        model.requestUnlock()

        model.answer(prompt())

        waitUntil("the migration") { keystore.old == null && model.migration == null }
        waitUntil("the new list") {
            (model.content as? VaultContent.Loaded)?.entries?.singleOrNull()?.format == VaultFormat.Sealed
        }
        assertEquals(setOf(old.fileName), files())
        assertNull(model.event)
    }

    @Test
    fun withoutNewKeysTheOldFilesStillOpenAfterAPrompt() {
        val old = addLegacy()
        keystore.canCreate = false
        model.requestUnlock()
        waitUntil("the explanation") { model.gate == VaultGate.SetUp(VaultSetUp.Upgrade) }
        model.setUp()
        val prompt = prompt()
        assertNull(prompt.cipher)
        assertFalse(model.unlocked)

        model.answer(prompt)

        waitUntil("the vault") { model.unlocked && model.content is VaultContent.Loaded }
        model.openReader(old).use { assertEquals(17, it.length) }
        assertNotNull(keystore.old)
    }

    @Test
    fun importsWhileLockedAndExplainsWhatIsMissing() {
        val item = item("a.jpg") { byteArrayOf(1, 2, 3).inputStream() }
        model.import(listOf(item))
        waitUntil("the explanation") { model.gate == VaultGate.SetUp(VaultSetUp.Empty) && model.operation == null }
        assertNull(model.pendingImport)
        model.cancelGate()

        TestVault.install(application)
        model.import(listOf(item))
        waitUntil("the import") { model.pendingImport != null && model.operation == null }
        assertFalse(model.unlocked)
        assertEquals(1, files().size)
        model.takePendingImport()
        model.deleteRequestFinished(confirmed = true)

        keystore.pairs.clear()
        model.import(listOf(item))
        waitUntil("the refusal") { model.event?.message == R.string.vault_import_lost }
        assertNull(model.pendingImport)
        assertEquals(1, files().size)
    }

    /** The originals are deleted next, so by then the vault must still be possible to open. */
    @Test
    fun aKeyLostDuringAnImportUndoesIt() {
        TestVault.install(application)
        val item = item("a.jpg") {
            keystore.pairs.clear()
            byteArrayOf(1, 2, 3).inputStream()
        }

        model.import(listOf(item))

        waitUntil("the refusal") { model.event?.message == R.string.vault_import_lost }
        assertNull(model.pendingImport)
        assertTrue(files().isEmpty())
        assertTrue(vault().entries().isEmpty())
    }

    @Test
    fun aSecondRequestDoesNotTakeAwayAPromptOfASetUp() {
        val code = codeOfASetUp()
        model.codeSaved()
        val prompt = prompt()

        model.requestUnlock()

        assertFalse(model.preparing)
        model.answer(prompt)
        waitUntil("the vault") { model.unlocked }
        keyFile().open(code)
    }

    @Test
    fun nothingIsCancelledWhileItsWorkRuns() {
        val slow = SlowModel()
        slow.model.requestUnlock()
        waitUntil("the explanation") { slow.model.gate is VaultGate.SetUp && !slow.model.preparing }
        slow.duringWork({ setUp() }) {
            cancelGate()
            assertIs<VaultGate.SetUp>(gate)
        }
        val code = shownCode(slow.model)
        slow.model.codeSaved()
        slow.model.answer(prompt(slow.model))
        waitUntil("the vault") { slow.model.unlocked && slow.model.content is VaultContent.Loaded }

        slow.model.newCode()
        val newCode = shownCode(slow.model)
        slow.duringWork({ codeSaved() }) {
            cancelGate()
            assertIs<VaultGate.SaveCode>(gate)
        }
        assertEquals(R.string.vault_code_replaced, slow.model.event?.message)
        keyFile().open(parsed(newCode))
        assertFails { keyFile().open(parsed(code)) }

        slow.model.lock()
        keystore.pairs.clear()
        slow.model.requestUnlock()
        waitUntil("the loss") { slow.model.gate is VaultGate.Lost && !slow.model.preparing }
        slow.duringWork({ recover(newCode) }) {
            cancelGate()
            assertIs<VaultGate.Lost>(gate)
        }
        slow.model.answer(prompt(slow.model))
        waitUntil("the vault") { slow.model.unlocked }
    }

    @Test
    fun aLockHidesAChangeOfCodeUntilTheOwnerIsBack() {
        TestVault.install(application)
        openWithAPrompt()
        model.newCode()
        val code = shownCode()

        model.lock()

        assertNull(model.gate)
        model.codeSaved()
        assertFalse(model.preparing)
        keyFile().open(TestVault.code)
        // Not even failing to authenticate shows it.
        model.requestUnlock()
        model.promptFailed(prompt())
        assertNull(model.gate)

        openWithAPrompt()
        assertEquals(code, shownCode())
        assertTrue(assertIs<VaultGate.SaveCode>(model.gate).replacing)
        model.codeSaved()
        waitUntil("the change") { model.event?.message == R.string.vault_code_replaced }
        keyFile().open(parsed(code))
        assertFails { keyFile().open(TestVault.code) }
    }

    @Test
    fun aCodeStillBeingMadeWhenTheVaultLocksIsNeverShown() {
        TestVault.install(application)
        val slow = SlowModel()
        slow.model.unlock()
        waitUntil("the list") { slow.model.content is VaultContent.Loaded }

        slow.duringWork({ newCode() }) { lock() }

        assertNull(slow.model.gate)
        slow.model.unlock()
        waitUntil("the list") { slow.model.content is VaultContent.Loaded }
        assertNull(slow.model.gate)
        keyFile().open(TestVault.code)
    }

    @Test
    fun aCodeBeingSavedWhenTheVaultLocksIsSaved() {
        TestVault.install(application)
        val slow = SlowModel()
        slow.model.unlock()
        waitUntil("the list") { slow.model.content is VaultContent.Loaded }
        slow.model.newCode()
        val code = shownCode(slow.model)

        slow.duringWork({ codeSaved() }) { lock() }

        assertNull(slow.model.gate)
        assertEquals(R.string.vault_code_replaced, slow.model.event?.message)
        keyFile().open(parsed(code))
    }

    /** Each way in which saving a code can fail, against the code that opens the vault then. */
    @Test
    fun whatIsSaidAboutACodeIsTrue() {
        TestVault.install(application)
        openWithAPrompt()
        val folder = File(application.filesDir, "vault_keys")
        var current = TestVault.code

        model.newCode()
        val refused = parsed(shownCode())
        val block = File(folder, "keys.tmp").apply { check(mkdirs()) }
        model.codeSaved()
        waitUntil("the failure") { codeError() == R.string.vault_code_replace_failed }
        keyFile().open(current)
        assertFails { keyFile().open(refused) }
        block.delete()
        model.codeSaved()
        waitUntil("the change") { model.event?.message == R.string.vault_code_replaced }
        keyFile().open(refused)
        current = refused
        model.eventShown()

        model.newCode()
        val withoutCopy = parsed(shownCode())
        val copyBlock = File(folder, "keys.bak.tmp").apply { check(mkdirs()) }
        model.codeSaved()
        waitUntil("the change") { model.event?.message == R.string.vault_code_replaced }
        assertFails { keyFile().open(current) }
        keyFile().open(withoutCopy)
        copyBlock.delete()
        model.eventShown()

        model.newCode()
        val unsure = parsed(shownCode())
        assertTrue(folder.setReadable(false))
        assumeFalse("Running as root", folder.canRead())
        try {
            model.codeSaved()
            waitUntil("the doubt") { codeError() == R.string.vault_code_unsure }
        } finally {
            folder.setReadable(true)
        }
        // A lock does not lose the warning.
        model.lock()
        openWithAPrompt()
        waitUntil("the doubt") { codeError() == R.string.vault_code_unsure }
        assertNull(model.event)
        model.codeSaved()
        waitUntil("the change") { model.event?.message == R.string.vault_code_replaced }
        keyFile().open(unsure)
    }

    @Test
    fun aSetUpThatMayBeSavedSaysSoAndCanGoOn() {
        val code = codeOfASetUp()
        val folder = File(application.filesDir, "vault_keys").apply { check(mkdirs()) }
        model.codeSaved()
        val prompt = prompt()
        assertTrue(folder.setReadable(false))
        assumeFalse("Running as root", folder.canRead())
        try {
            model.answer(prompt)
            waitUntil("the doubt") { codeError() == R.string.vault_code_unsure }
        } finally {
            folder.setReadable(true)
        }
        assertFalse(model.unlocked)

        model.codeSaved()
        model.answer(prompt())
        waitUntil("the vault") { model.unlocked }
        keyFile().open(code)
    }

    @Test
    fun aSetUpFinishedByAnotherScreenIsNotReplaced() {
        codeOfASetUp()
        model.codeSaved()
        val prompt = prompt()
        TestVault.install(application)

        model.answer(prompt)

        waitUntil("the refusal") { model.event?.message == R.string.vault_open_failed && !model.preparing }
        assertNull(model.gate)
        assertEquals(TestVault.file.vaultId, keyFile().vaultId)
        openWithAPrompt()
    }

    @Test
    fun aLockLeavesNothingToReadWith() {
        val old = addLegacy()
        TestVault.install(application)
        // So that the old file stays old.
        val pairs = keystore.pairs.toMap()
        keystore.pairs.clear()
        model.unlock()
        waitUntil("the end of the migration") { model.event?.message == R.string.vault_migration_paused }
        keystore.pairs += pairs
        val new = vault().importItem(item("a.jpg") { byteArrayOf(1, 2, 3).inputStream() })
        for (entry in listOf(old, new)) model.openReader(entry).close()

        model.lock()

        for (entry in listOf(old, new)) assertFailsWith<IOException> { model.openReader(entry) }
        model.newCode()
        assertFalse(model.preparing)
        assertNull(model.gate)
    }

    @Test
    fun anImportIsUndoneIfTheVaultIsAnotherOneAtItsEnd() {
        TestVault.install(application)
        val other = VaultKeyFile.create(TestVault.file.keyId, keystore.pairs.getValue(TestVault.file.keyId).public, TestVault.code)
        val item = item("a.jpg") {
            File(application.filesDir, "vault_keys").listFiles()!!.forEach { it.writeBytes(other.encoded()) }
            byteArrayOf(1, 2, 3).inputStream()
        }

        model.import(listOf(item))

        waitUntil("the refusal") { model.event?.message == R.string.import_vault_failed }
        assertNull(model.pendingImport)
        assertTrue(files().isEmpty())
    }

    /** The first prompt of a setup is cancelled by leaving, so it is the second one that can stay without an answer. */
    @Test
    fun aPromptOfASetUpThatIsNeverAnsweredGivesTheCodeBack() {
        val code = codeOfASetUp()
        model.codeSaved()
        prompt()
        model.lock()
        model.codeSaved()
        val ignored = prompt()
        model.lock()
        assertNull(model.gate)

        model.requestUnlock()

        assertEquals(code.grouped(), shownCode())
        assertTrue(ignored.cancellation.isCanceled)
        // The answer to the cancellation changes nothing.
        model.promptFailed(ignored)
        assertEquals(code.grouped(), shownCode())
        model.codeSaved()
        model.answer(prompt())
        waitUntil("the vault") { model.unlocked }
        keyFile().open(code)
    }

    @Test
    fun aPromptOfARecoveryThatIsNeverAnsweredGivesTheTypedCodeBack() {
        TestVault.install(application)
        keystore.pairs.clear()
        model.requestUnlock()
        waitUntil("the loss") { model.gate is VaultGate.Lost }
        model.typeCode(TestVault.code.grouped())
        model.recover(model.typedCode)
        prompt()
        model.lock()
        model.returned()
        prompt()
        model.lock()

        model.requestUnlock()

        assertTrue(assertIs<VaultGate.Lost>(model.gate).recoverable)
        assertEquals(TestVault.code.grouped(), model.typedCode)
        model.recover(model.typedCode)
        model.answer(prompt())
        waitUntil("the vault") { model.unlocked }
    }

    @Test
    fun aLateFailureOfAnEarlierPromptDoesNotEndTheOneThatIsUp() {
        codeOfASetUp()
        model.codeSaved()
        val left = prompt()
        model.lock()
        model.codeSaved()
        val current = prompt()

        model.promptFailed(left)

        assertNull(model.gate)
        model.answer(current)
        waitUntil("the vault") { model.unlocked }
    }

    @Test
    fun aPromptNotShownYetReleasesItsCipherWhenTheVaultLocks() {
        TestVault.install(application)
        model.requestUnlock()
        waitUntil("the prompt") { model.gate is VaultGate.Prompt }
        assertEquals(1, keystore.unreleased.size)

        model.lock()

        waitUntil("the release") { keystore.unreleased.isEmpty() }
    }

    /** What the old key opened was another vault, so it does not get around the loss of this one. */
    @Test
    fun aLostVaultIsNotOpenedWithTheOldKey() {
        TestVault.install(application)
        vault().importItem(item("a.jpg") { byteArrayOf(1, 2, 3).inputStream() })
        keystore.pairs.clear()
        keystore.canCreate = false
        model.requestUnlock()
        waitUntil("the loss") { model.gate is VaultGate.Lost }
        model.startNewVault()

        model.setUp()

        waitUntil("the failure") { model.event?.message == R.string.vault_setup_failed && !model.preparing }
        assertNull(model.gate)
    }

    /** Nothing uses it any more. Only its absence from memory can be checked, as nothing else depends on it. */
    @Test
    fun theCodeOfASetUpIsForgottenOnceTheVaultOpens() {
        codeOfASetUp()
        model.codeSaved()
        model.answer(prompt())
        waitUntil("the vault") { model.unlocked }

        val kept = VaultViewModel::class.java.getDeclaredField("newKeys").apply { isAccessible = true }.get(model)

        assertNull(kept)
    }

    @Test
    fun aChangeOfCodeThatFailsDuringALockStaysHidden() {
        TestVault.install(application)
        val slow = SlowModel()
        slow.model.unlock()
        waitUntil("the list") { slow.model.content is VaultContent.Loaded }
        slow.model.newCode()
        val code = shownCode(slow.model)
        val block = File(application.filesDir, "vault_keys/keys.tmp").apply { check(mkdirs()) }

        slow.duringWork({ codeSaved() }) { lock() }

        assertNull(slow.model.gate)
        block.delete()
        slow.model.unlock()
        assertEquals(code, shownCode(slow.model))
        assertEquals(R.string.vault_code_replace_failed, assertIs<VaultGate.SaveCode>(slow.model.gate).error)
    }

    @Test
    fun aSetUpThatMayBeSavedKeepsSayingSo() {
        codeOfASetUp()
        makeTheSetUpUnsure()

        model.codeSaved()
        model.promptFailed(prompt())
        assertEquals(R.string.vault_code_unsure, codeError())

        model.codeSaved()
        prompt()
        model.lock()
        assertEquals(R.string.vault_code_unsure, codeError())

        model.codeSaved()
        waitUntil("the prompt") { model.gate is VaultGate.Prompt }
        model.lock()
        assertEquals(R.string.vault_code_unsure, codeError())
    }

    @Test
    fun theDoubtOfASetUpDoesNotReachTheNextOne() {
        codeOfASetUp()
        makeTheSetUpUnsure()
        model.cancelGate()
        // Giving them up looks at both files first, and that completes the copy.
        val folder = File(application.filesDir, "vault_keys")
        waitUntil("the copy") { File(folder, "keys.bak").exists() }
        // As if the write had been lost.
        assertTrue(folder.deleteRecursively())

        codeOfASetUp()

        assertNull(codeError())
    }

    /** The dialog stays the same then, so the failure has to be told in another way. */
    @Test
    fun aRetryOfAnUnsureSetUpThatFailsIsTold() {
        val code = codeOfASetUp()
        val pairs = keystore.pairs.toMap()
        keystore.pairs.clear()
        model.codeSaved()
        waitUntil("the failure") { codeError() == R.string.vault_setup_failed && !model.preparing }
        // The dialog has changed, which is enough.
        assertNull(model.event)
        keystore.pairs += pairs
        makeTheSetUpUnsure()
        model.eventShown()

        keystore.pairs.clear()
        model.codeSaved()

        // Not the message that the doubt itself left on the screen, which would look the same.
        waitUntil("the failure") { model.event?.message == R.string.vault_code_unsure && !model.preparing }
        assertEquals(R.string.vault_code_unsure, codeError())
        keystore.pairs += pairs
        model.codeSaved()
        model.answer(prompt())
        waitUntil("the vault") { model.unlocked }
        keyFile().open(code)
    }

    /** By then the new code may be the only one that works. */
    @Test
    fun aChangeOfCodeThatMayBeSavedKeepsSayingSoAndTellsItsRetries() {
        TestVault.install(application)
        openWithAPrompt()
        model.newCode()
        val code = parsed(shownCode())
        makeTheChangeUnsure()
        assertNull(model.event)

        withoutReadingTheKeys {
            model.codeSaved()
            waitUntil("the failure") { !model.preparing }
            assertEquals(R.string.vault_code_unsure, codeError())
            assertEquals(R.string.vault_code_unsure, model.event?.message)
        }

        model.codeSaved()
        waitUntil("the change") { model.event?.message == R.string.vault_code_replaced }
        keyFile().open(code)
    }

    @Test
    fun theDoubtOfACodeDoesNotReachTheNextOne() {
        TestVault.install(application)
        openWithAPrompt()
        model.newCode()
        val unsure = shownCode()
        makeTheChangeUnsure()
        model.cancelGate()

        model.newCode()

        assertTrue(unsure != shownCode())
        assertNull(codeError())
    }

    @Test
    fun aNewCodeThatCannotBeMadeLeavesTheVaultOpen() {
        TestVault.install(application)
        openWithAPrompt()

        withoutReadingTheKeys {
            model.newCode()
            waitUntil("the failure") { model.event != null && !model.preparing }
        }

        assertEquals(R.string.vault_code_replace_failed, model.event?.message)
        assertTrue(model.unlocked)
        assertNull(model.gate)
        model.newCode()
        shownCode()
    }

    @Test
    fun aPromptThatIsNeverAnsweredReleasesItsCipher() {
        val code = codeOfASetUp()
        model.codeSaved()
        prompt()
        model.lock()
        model.codeSaved()
        val ignored = prompt()
        model.lock()
        assertTrue(ignored.cipher in keystore.unreleased)

        model.requestUnlock()

        waitUntil("the release") { ignored.cipher !in keystore.unreleased }
        // Whatever the system says about it later changes nothing.
        model.promptFailed(ignored)
        model.answer(ignored)
        assertEquals(code.grouped(), shownCode())
        model.codeSaved()
        model.answer(prompt())
        waitUntil("the vault") { model.unlocked }
    }

    @Test
    fun aCodeChangesAlthoughAnotherScreenHasRecoveredTheVault() {
        TestVault.install(application)
        openWithAPrompt()
        model.newCode()
        val code = parsed(shownCode())
        val other = vault().keys
        val recovered = other.recover(TestVault.file, TestVault.code)
        other.commit(recovered, SoftwareVaultKeystore.authenticate(other.cipher(recovered.file)))

        model.codeSaved()

        waitUntil("the change") { model.event?.message == R.string.vault_code_replaced }
        assertEquals(recovered.file.keyId, keyFile().keyId)
        keyFile().open(code)
        assertFails { keyFile().open(TestVault.code) }
    }

    @Test
    fun aCodeForAVaultThatAnotherScreenReplacedLeadsToTheNewOne() {
        TestVault.install(application)
        openWithAPrompt()
        model.newCode()
        shownCode()
        replaceTheVault()

        model.codeSaved()

        waitUntil("the refusal") { model.event?.message == R.string.vault_code_vault_replaced && !model.preparing }
        assertNull(model.gate)
        assertFalse(model.unlocked)
        changeTheCode()
    }

    @Test
    fun aCodeAskedForInAVaultThatAnotherScreenReplacedLeadsToTheNewOne() {
        TestVault.install(application)
        openWithAPrompt()
        replaceTheVault()

        model.newCode()

        waitUntil("the refusal") { model.event?.message == R.string.vault_code_vault_replaced && !model.preparing }
        assertFalse(model.unlocked)
        changeTheCode()
    }

    @Test
    fun startingOverWithoutAKeyFileIsToldApart() {
        TestVault.install(application)
        File(application.filesDir, "vault_keys").listFiles()!!.forEach { it.writeBytes(byteArrayOf(1)) }
        model.requestUnlock()
        waitUntil("the loss") { model.gate is VaultGate.Lost }

        model.startNewVault()

        assertEquals(VaultGate.SetUp(VaultSetUp.StartOverWithoutKeys), model.gate)
    }

    /** All its work waits in a single line, which [duringWork] holds. */
    private inner class SlowModel {
        val model = VaultViewModel(application, Dispatchers.IO.limitedParallelism(1)) { PrivateVault(application, keystore) }

        /** Starts [work], does [meanwhile] before any of it runs, and waits for its end. */
        fun duringWork(work: VaultViewModel.() -> Unit, meanwhile: VaultViewModel.() -> Unit) {
            val hold = CountDownLatch(1)
            model.closeInBackground { hold.await() }
            try {
                model.work()
                assertTrue(model.preparing)
                model.meanwhile()
            } finally {
                hold.countDown()
            }
            waitUntil("the end of the work") { !model.preparing }
        }
    }

    private fun codeOfASetUp(): VaultRecoveryCode {
        model.requestUnlock()
        waitUntil("the explanation") { model.gate == VaultGate.SetUp(VaultSetUp.Empty) }
        model.setUp()
        return parsed(shownCode())
    }

    /** Answers its prompt when the new keys can be written but not synced. */
    private fun makeTheSetUpUnsure() {
        val folder = File(application.filesDir, "vault_keys").apply { check(mkdirs()) }
        model.codeSaved()
        val prompt = prompt()
        assertTrue(folder.setReadable(false))
        assumeFalse("Running as root", folder.canRead())
        try {
            model.answer(prompt)
            waitUntil("the doubt") { codeError() == R.string.vault_code_unsure && !model.preparing }
        } finally {
            folder.setReadable(true)
        }
    }

    /** The new code is written but not synced. */
    private fun makeTheChangeUnsure() {
        val folder = File(application.filesDir, "vault_keys")
        assertTrue(folder.setReadable(false))
        assumeFalse("Running as root", folder.canRead())
        try {
            model.codeSaved()
            waitUntil("the doubt") { codeError() == R.string.vault_code_unsure && !model.preparing }
        } finally {
            folder.setReadable(true)
        }
    }

    /** Both files are there during [block], but reading them fails. */
    private fun withoutReadingTheKeys(block: () -> Unit) {
        val files = listOf("keys", "keys.bak").map { File(application.filesDir, "vault_keys/$it") }
        val contents = files.map { it.readBytes() }
        files.forEach { check(it.delete() && it.mkdir()) }
        try {
            block()
        } finally {
            files.zip(contents) { file, bytes ->
                check(file.delete())
                file.writeBytes(bytes)
            }
        }
    }

    private fun replaceTheVault() {
        val other = vault().keys
        val new = other.newVault()
        other.commit(new, SoftwareVaultKeystore.authenticate(other.cipher(new.file)))
    }

    private fun changeTheCode() {
        openWithAPrompt()
        model.newCode()
        val code = parsed(shownCode())
        model.codeSaved()
        waitUntil("the change") { model.event?.message == R.string.vault_code_replaced }
        keyFile().open(code)
    }

    private fun openWithAPrompt() {
        model.requestUnlock()
        model.answer(prompt())
        waitUntil("the vault") { model.unlocked && model.content is VaultContent.Loaded }
    }

    /** As the system and then the activity do. A prompt answered late or twice is not authenticated again. */
    private fun VaultViewModel.answer(prompt: VaultGate.Prompt) {
        prompt.cipher?.let { runCatching { SoftwareVaultKeystore.authenticate(it) } }
        promptSucceeded(prompt)
    }

    private fun parsed(code: String) = assertNotNull(VaultRecoveryCode.parse(code))

    private fun codeError() = (model.gate as? VaultGate.SaveCode)?.error

    private fun vault() = PrivateVault(application, keystore)

    private fun keyFile() = assertIs<VaultStatus.Ready>(vault().status()).file

    private fun lostError() = (model.gate as? VaultGate.Lost)?.error

    private fun shownCode(model: VaultViewModel = this.model): String {
        waitUntil("the code") { model.gate is VaultGate.SaveCode && !model.preparing }
        return assertIs<VaultGate.SaveCode>(model.gate).code
    }

    /** As the activity does: takes the prompt, so that the system has it now. */
    private fun prompt(model: VaultViewModel = this.model): VaultGate.Prompt {
        waitUntil("the prompt") { model.gate is VaultGate.Prompt }
        return assertNotNull(model.takePrompt())
    }

    @OptIn(ExperimentalStdlibApi::class)
    private fun addLegacy() = TestVault.addOld(application, VaultFormat.Legacy, LegacyVaultFixture.hexToByteArray())
}
