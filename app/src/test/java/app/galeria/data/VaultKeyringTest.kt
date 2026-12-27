package app.galeria.data

import android.net.Uri
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertIsNot
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * What each operation on the keys leaves behind wherever it stops. A write is stopped by a directory in the
 * place of its temporary file, and what a new process would find is seen through a new [PrivateVault].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VaultKeyringTest {
    private val context = RuntimeEnvironment.getApplication()
    private val keystore = TestVault.ownKeystore()
    private val keyring = VaultKeyring(context, keystore)
    private val folder = File(context.filesDir, "vault_keys")
    private val main = File(folder, "keys")
    private val copy = File(folder, "keys.bak")

    @Test
    fun setUpWritesNothingUntilTheNewPairWorks() {
        val keys = keyring.newVault()

        assertFalse(folder.exists())
        assertIs<VaultStatus.New>(vault().status())
        assertFailsWith<VaultNotSetUpException> { vault().sealingKey() }

        keyring.commit(keys, cipher(keys.file))

        assertContentEquals(keys.file.encoded(), main.readBytes())
        assertContentEquals(main.readBytes(), copy.readBytes())
        assertIs<VaultStatus.Ready>(vault().status())
        // Also the pair of the shared test vault, which stands for one from an unfinished setup.
        assertEquals(setOf(keys.file.keyId), keystore.keyIds())
        keyring.load()!!.open(assertNotNull(keys.code))
    }

    @Test
    fun setUpStoppedBeforeTheFirstFileLeavesNoVault() {
        val keys = keyring.newVault()
        val block = block("keys")

        assertFailsWith<IOException> { keyring.commit(keys, cipher(keys.file)) }

        assertIs<VaultStatus.New>(vault().status())
        // The user may already have the code, so the same keys can be tried again.
        block.delete()
        keyring.commit(keys, cipher(keys.file))
        assertIs<VaultStatus.Ready>(vault().status())
    }

    @Test
    fun setUpStoppedBetweenTheFilesIsAWholeVault() {
        val keys = keyring.newVault()
        val block = block("keys.bak")

        // The copy is brought up to date later, so this is not a failure.
        keyring.commit(keys, cipher(keys.file))
        keyring.discard(keys)

        assertTrue(keys.file.keyId in keystore.keyIds())
        assertIs<VaultStatus.Ready>(vault().status())
        assertFalse(copy.exists())
        block.delete()
        keyring.load()
        assertContentEquals(main.readBytes(), copy.readBytes())
    }

    @Test
    fun abandonedSetUpLeavesNoPair() {
        val before = keystore.keyIds()
        keyring.discard(keyring.newVault())
        assertEquals(before, keystore.keyIds())

        keystore.canCreate = false
        assertFailsWith<Exception> { keyring.newVault() }
        assertEquals(before, keystore.keyIds())
        assertFalse(folder.exists())
    }

    @Test
    fun eitherFileIsEnoughAndRepairsTheOther() {
        TestVault.install(context)
        val good = main.readBytes()
        for (broken in listOf(main, copy)) for (damage in listOf(null, ByteArray(0), good.copyOf(good.size - 1))) {
            if (damage == null) broken.delete() else broken.writeBytes(damage)

            assertEquals(TestVault.file.keyId, keyring.load()?.keyId)

            assertContentEquals(good, main.readBytes())
            assertContentEquals(good, copy.readBytes())
        }
    }

    @Test
    fun aVaultWithoutItsKeysIsLostAndNotNew() {
        val entry = importOne()
        main.delete()
        copy.delete()
        assertNull(assertIs<VaultStatus.Lost>(vault().status()).file)

        main.writeBytes(byteArrayOf(1))
        copy.writeBytes(byteArrayOf(2))
        assertNull(assertIs<VaultStatus.Lost>(vault().status()).file)
        assertFailsWith<VaultKeyLostException> { vault().sealingKey() }

        // Also when only the index remembers it.
        main.delete()
        copy.delete()
        assertTrue(File(context.filesDir, "vault2/${entry.fileName}").delete())
        assertIs<VaultStatus.Lost>(vault().status())
    }

    @Test
    fun aLostPairDeletesNothingAndImportsAreRefused() {
        val entry = importOne()
        val before = tree()
        keystore.pairs.clear()

        assertNotNull(assertIs<VaultStatus.Lost>(vault().status()).file)
        assertFailsWith<VaultKeyLostException> { vault().importItem(entry.item) }

        assertEquals(before, tree())
    }

    @Test
    fun passingFailuresAreNotALoss() {
        TestVault.install(context)
        val busy = object : VaultKeystore by keystore {
            override fun decryptCipher(keyId: String) = throw java.security.ProviderException("Keystore busy")
        }

        assertFailsWith<java.security.ProviderException> { PrivateVault(context, busy).status() }
    }

    @Test
    fun recoveryChangesOnlyTheDeviceRecord() {
        val entry = importOne()
        val sealed = File(context.filesDir, "vault2/${entry.fileName}").readBytes()
        keystore.pairs.clear()
        val lost = assertNotNull(assertIs<VaultStatus.Lost>(vault().status()).file)
        val before = tree()

        assertFailsWith<VaultWrongCodeException> { keyring.recover(lost, VaultRecoveryCode.random()) }
        assertTrue(keystore.keyIds().isEmpty())

        val keys = keyring.recover(lost, TestVault.code)
        assertNull(keys.code)
        assertNotEquals(lost.keyId, keys.file.keyId)
        assertEquals(before, tree())

        val session = keyring.commit(keys, cipher(keys.file))

        assertIs<VaultStatus.Ready>(vault().status())
        assertContentEquals(sealed, File(context.filesDir, "vault2/${entry.fileName}").readBytes())
        assertContentEquals(byteArrayOf(1, 2, 3), vault().openStream(entry, session).use { it.readBytes() })
        assertEquals(setOf(keys.file.keyId), keystore.keyIds())
        keyring.load()!!.open(TestVault.code)
    }

    @Test
    fun recoveryCanStopAnywhereAndTheSameCodeStillWorks() {
        val entry = importOne()
        for (blocked in listOf("keys", "keys.bak", null)) {
            keystore.pairs.clear()
            // The first process dies before the prompt, and leaves a pair that no file names.
            keyring.recover(assertNotNull(keyring.load()), TestVault.code)
            assertIs<VaultStatus.Lost>(vault().status())

            // The second one, while writing.
            val keys = keyring.recover(assertNotNull(keyring.load()), TestVault.code)
            val block = blocked?.let(::block)
            val written = blocked != "keys"
            if (written) {
                keyring.commit(keys, cipher(keys.file))
            } else {
                assertFailsWith<IOException> { keyring.commit(keys, cipher(keys.file)) }
            }
            assertEquals(written, vault().status() is VaultStatus.Ready, "Blocked: $blocked")
            block?.delete()

            val file = assertNotNull(keyring.load())
            val session = file.open(TestVault.code)
            assertContentEquals(byteArrayOf(1, 2, 3), vault().openStream(entry, session).use { it.readBytes() })
            if (written) file.open(cipher(file))
        }
    }

    @Test
    fun recoveryWithoutAScreenLockChangesNothing() {
        TestVault.install(context)
        keystore.pairs.clear()
        keystore.canCreate = false
        val before = tree()

        assertFailsWith<GeneralSecurityException> { keyring.recover(TestVault.file, TestVault.code) }

        assertEquals(before, tree())
        assertTrue(keystore.keyIds().isEmpty())
    }

    @Test
    fun replacingTheCodeAlwaysLeavesOneThatWorks() {
        TestVault.install(context)
        var current = TestVault.code
        for (blocked in listOf("keys", "keys.bak", null)) {
            val keys = keyring.newCode(TestVault.session)
            val new = assertNotNull(keys.code)
            // Dying while the new code is on the screen.
            keyring.load()!!.open(current)

            val block = blocked?.let(::block)
            if (blocked != "keys") {
                keyring.replaceCode(keys)
            } else {
                assertIsNot<VaultSaveUnsureException>(assertFailsWith<IOException> { keyring.replaceCode(keys) })
            }
            block?.delete()

            val (works, doesNot) = if (blocked == "keys") current to new else new to current
            assertFailsWith<VaultWrongCodeException>("Blocked: $blocked") { keyring.load()!!.open(doesNot) }
            keyring.load()!!.open(works)
            keyring.load()!!.open(cipher(TestVault.file))
            // Loading has also taken the old code out of the copy.
            assertFailsWith<VaultWrongCodeException> { VaultKeyFile.parse(copy.readBytes()).open(doesNot) }
            current = works
        }
    }

    @Test
    fun aCodeMadeBeforeARecoveryIsNotSaved() {
        TestVault.install(context)
        val stale = keyring.newCode(TestVault.session)
        val keys = keyring.recover(TestVault.file, TestVault.code)
        keyring.commit(keys, cipher(keys.file))

        assertFailsWith<VaultKeysChangedException> { keyring.replaceCode(stale) }

        assertEquals(keys.file.keyId, keyring.load()?.keyId)
    }

    @Test
    fun aNewVaultKeepsTheKeysAndFilesOfTheLostOne() {
        val entry = importOne()
        val old = main.readBytes()
        keystore.pairs.clear()
        val archive = File(folder, "old-${TestVault.file.vaultId}")
        for (blocked in listOf("old-${TestVault.file.vaultId}", "keys")) {
            val keys = keyring.newVault()
            val block = block(blocked)
            assertFailsWith<IOException> { keyring.commit(keys, cipher(keys.file)) }
            block.delete()
            assertIs<VaultStatus.Lost>(vault().status())
            assertEquals(TestVault.file.vaultId, keyring.load()?.vaultId)
        }

        val keys = keyring.newVault()
        val session = keyring.commit(keys, cipher(keys.file))

        assertIs<VaultStatus.Ready>(vault().status())
        assertContentEquals(old, archive.readBytes())
        assertEquals(listOf(entry.fileName), vault().entries().map { it.fileName })
        assertFailsWith<VaultDamagedException> { vault().openReader(entry, session) }
        val recovered = VaultKeyFile.parse(archive.readBytes()).open(TestVault.code)
        assertContentEquals(byteArrayOf(1, 2, 3), vault().openStream(entry, recovered).use { it.readBytes() })
        assertEquals(setOf(keys.file.keyId), keystore.keyIds())
    }

    @Test
    fun damagedKeysAreKeptWhenStartingANewVault() {
        folder.mkdirs()
        main.writeBytes(byteArrayOf(1))
        val keys = keyring.newVault()
        val before = keystore.keyIds()

        keyring.commit(keys, cipher(keys.file))

        assertContentEquals(byteArrayOf(1), folder.listFiles()!!.single { it.name.startsWith("old-") }.readBytes())
        // The damaged file may name any pair.
        assertEquals(before, keystore.keyIds())
    }

    /** The rename works and making it durable does not, so nobody can say which code will be the good one. */
    @Test
    fun aCodeSavedForNowIsNeitherChangedNorUnchanged() {
        TestVault.install(context)
        val keys = keyring.newCode(TestVault.session)

        withoutListing { repeat(2) { assertFailsWith<VaultSaveUnsureException> { keyring.replaceCode(keys) } } }

        keyring.load()!!.open(assertNotNull(keys.code))
        // And trying again settles it.
        keyring.replaceCode(keys)
        assertContentEquals(keys.file.encoded(), main.readBytes())
        assertContentEquals(keys.file.encoded(), copy.readBytes())
    }

    @Test
    fun aSetUpSavedForNowCanBeTriedAgain() {
        TestVault.install(context)
        keystore.pairs.clear()
        val keys = keyring.recover(TestVault.file, TestVault.code)

        withoutListing { assertFailsWith<VaultSaveUnsureException> { keyring.commit(keys, cipher(keys.file)) } }
        keyring.discard(keys)
        assertTrue(keys.file.keyId in keystore.keyIds(), "The keys on disk still need it")

        keyring.commit(keys, cipher(keys.file))
        assertIs<VaultStatus.Ready>(vault().status())
    }

    @Test
    fun keysThatAreNotSeenToWorkAreNotWritten() {
        val keys = keyring.newVault()

        assertFailsWith<GeneralSecurityException> { keyring.commit(keys, keyring.cipher(keys.file)) }

        assertFalse(folder.exists())
        assertIs<VaultStatus.New>(vault().status())
        TestVault.install(context)
        val before = tree()
        val recovered = keyring.recover(TestVault.file, TestVault.code)
        assertFailsWith<GeneralSecurityException> { keyring.commit(recovered, keyring.cipher(recovered.file)) }
        assertEquals(before, tree())
    }

    @Test
    fun aPromptOpensTheVaultOnce() {
        TestVault.install(context)
        assertFailsWith<GeneralSecurityException> { keyring.open(keyring.cipher(TestVault.file)) }
        val cipher = cipher(TestVault.file)
        keyring.open(cipher)
        assertFailsWith<GeneralSecurityException> { keyring.open(cipher) }
    }

    /** Two screens may each be setting up a vault, or recovering the same one. */
    @Test
    fun keysMadeForAnotherStateAreNotWritten() {
        val (late, first) = List(2) { keyring.newVault() }
        val latePair = pairOf(late)
        keyring.commit(first, cipher(first.file))
        // That has deleted the other pair, which is not what this is about.
        keystore.pairs[late.file.keyId] = latePair
        assertRefused(late)

        val lost = assertNotNull(keyring.load())
        val (lateRecovery, recovery) = List(2) { keyring.recover(lost, assertNotNull(first.code)) }
        val pair = pairOf(lateRecovery)
        keyring.commit(recovery, cipher(recovery.file))
        keystore.pairs[lateRecovery.file.keyId] = pair
        assertRefused(lateRecovery)
    }

    @Test
    fun aFileThatCannotBeReadNowIsNotReplaced() {
        for ((unreadable, other) in listOf(main to copy, copy to main)) {
            TestVault.install(context)
            val newer = TestVault.file.withRecovery(TestVault.session, VaultRecoveryCode.random()).encoded()
            unreadable.writeBytes(newer)
            assertTrue(unreadable.setReadable(false))
            assumeFalse("Running as root", unreadable.canRead())

            val loaded = try {
                keyring.load()
            } finally {
                unreadable.setReadable(true)
            }

            assertContentEquals(other.readBytes(), assertNotNull(loaded).encoded())
            assertContentEquals(newer, unreadable.readBytes())
            folder.deleteRecursively()
        }
    }

    private fun assertRefused(keys: VaultNewKeys) {
        val before = tree()
        assertFailsWith<VaultKeysChangedException> { keyring.commit(keys, cipher(keys.file)) }
        assertEquals(before, tree())
    }

    private fun pairOf(keys: VaultNewKeys) = keystore.pairs.getValue(keys.file.keyId)

    /** Files can still be created and renamed in the folder of the keys, but not synced. */
    private fun withoutListing(block: () -> Unit) {
        assertTrue(folder.setReadable(false))
        assumeFalse("Running as root", folder.canRead())
        try {
            block()
        } finally {
            folder.setReadable(true)
        }
    }

    /** As after the user answers its prompt. */
    private fun cipher(file: VaultKeyFile) = SoftwareVaultKeystore.authenticate(keyring.cipher(file))

    /** As after a write of the copy that failed: only `keys` has the code that the user has now. */
    @Test
    fun theArchiveOfAVaultHasItsLatestKeys() {
        TestVault.install(context)
        val latest = keyring.newCode(TestVault.session)
        val block = block("keys.bak")
        keyring.replaceCode(latest)
        val new = keyring.newVault()

        keyring.commit(new, cipher(new.file))

        block.delete()
        val archive = File(folder, "old-${TestVault.file.vaultId}")
        assertContentEquals(latest.file.encoded(), archive.readBytes())
        VaultKeyFile.parse(archive.readBytes()).open(assertNotNull(latest.code))
    }

    @Test
    fun aFileThatNoEntryNamesIsEnoughForAVaultWithoutKeysToBeLost() {
        val left = File(context.filesDir, "vault2").apply { check(mkdirs()) }.resolve("00000000-0000-0000-0000-000000000001")
        left.writeBytes(byteArrayOf(1))

        assertNull(assertIs<VaultStatus.Lost>(vault().status()).file)
        assertTrue(left.exists())
    }

    private fun vault() = PrivateVault(context, keystore)

    private fun block(name: String) = File(folder, "$name.tmp").apply { check(mkdirs()) }

    private fun tree() = context.filesDir.walk().filter { it.isFile }.associate { it.path to it.readBytes().toList() }

    private fun importOne(): VaultEntry {
        TestVault.install(context)
        val uri = Uri.parse("content://incoming/one.jpg")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { byteArrayOf(1, 2, 3).inputStream() }
        return vault().importItem(MediaItem(1, uri.toString(), "one.jpg", "image/jpeg", 1L))
    }
}
