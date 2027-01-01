package app.galeria.data

import android.content.ContextWrapper
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.ProviderException
import java.security.PublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalStdlibApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VaultMigrationTest {
    private val context = RuntimeEnvironment.getApplication()
    private val keystore = TestVault.ownKeystore()
    private val index = VaultIndexStore(context)
    private val records = VaultIndexRecords(context)
    private val files = VaultFileStore(context, keystore::oldKey)
    private val oldFolder = File(context.filesDir, "vault")
    private val newFolder = File(context.filesDir, "vault2")

    /** Not an Exception, so that nothing runs after it that would not run if the process had died. */
    private class Death : Error()

    @Test
    fun movesBothFormatsAndThenDeletesTheOldKey() {
        val large = ByteArray(1024 * 1024 + 5) { (it * 31).toByte() }
        val expected = mapOf(
            legacy() to "legacy vault file".encodeToByteArray(),
            chunked(large) to large,
            addOldRecord(VaultFormat.Chunked, ChunkedVaultFixture.hexToByteArray(), UUID.fromString(ChunkedVaultFixtureName)) to "chunked vault file".encodeToByteArray(),
        )
        val before = vault().entries()
        val progress = mutableListOf<Pair<Int, Int>>()

        val result = vault().migrate(TestVault.session, { true }) { number, total -> progress += number to total }

        assertTrue(result.finished)
        assertEquals(0, result.kept)
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), progress)
        val after = vault().entries()
        assertEquals(
            before.map { Triple(it.item, it.fileName, it.importedAt) }.sortedBy { it.second },
            after.map { Triple(it.item, it.fileName, it.importedAt) }.sortedBy { it.second },
        )
        assertTrue(after.all { it.format == VaultFormat.Sealed })
        for ((entry, clear) in expected) {
            // The entry from before the migration still opens, as a screen may be holding it.
            assertContentEquals(clear, read(entry))
        }
        assertTrue(oldFolder.list()!!.isEmpty())
        assertNull(keystore.old)
    }

    @Test
    fun canDieAtEveryStep() {
        val steps = mapOf<String, () -> VaultMigration>(
            "after writing the new file" to { migration(sealingKey = { throw Death() }) },
            "before the index changes" to { migration(updateIndex = { _, _ -> throw Death() }) },
            "after the index changes" to {
                migration(updateIndex = { entry, sealed -> updateIndex(entry, sealed); throw Death() })
            },
            "before the old key is deleted" to {
                migration(keystore = object : VaultKeystore by keystore {
                    override fun deleteOldKey() = throw Death()
                })
            },
        )
        for ((name, broken) in steps) {
            keystore.old = SoftwareVaultKeystore().old
            val entry = legacy()
            val second = chunked(byteArrayOf(1, 2, 3))

            assertFailsWith<Death>(name) { broken().run(TestVault.session, { true }) { _, _ -> } }

            // The new process can read everything before and after going on.
            repeat(2) {
                assertContentEquals("legacy vault file".encodeToByteArray(), read(entry), name)
                assertContentEquals(byteArrayOf(1, 2, 3), read(second), name)
                assertEquals(setOf(second.fileName, entry.fileName), vault().entries().map { it.fileName }.toSet(), name)
                assertTrue(vault().migrate(TestVault.session, { true }).finished, name)
            }
            assertTrue(oldFolder.list()!!.isEmpty(), name)
            assertEquals(setOf(entry.fileName, second.fileName), newFolder.list()!!.toSet(), name)
            assertNull(keystore.old, name)
            vault().entries().forEach { assertTrue(vault().deletePermanent(it)) }
        }
    }

    @Test
    fun filesWithoutTheOldKeyAreCountedAndKept() {
        val entry = legacy()
        keystore.old = null

        val result = vault().migrate(TestVault.session, { true })

        assertTrue(result.finished)
        assertEquals(1, result.unreadable)
        assertEquals(0, result.kept)
        assertEquals(VaultFormat.Legacy, vault().entries().single().format)
        assertContentEquals(LegacyVaultFixture.hexToByteArray(), File(oldFolder, entry.fileName).readBytes())
        assertTrue(newFolder.list().isNullOrEmpty())
    }

    @Test
    fun aKeyLostHalfwayStopsItBeforeAnythingOldIsDeleted() {
        val entry = legacy()
        TestVault.install(context)
        keystore.pairs.clear()

        assertFalse(vault().migrate(TestVault.session, { true }).finished)

        assertEquals(VaultFormat.Legacy, vault().entries().single().format)
        assertEquals(listOf(entry.fileName), oldFolder.list()!!.toList())
        assertTrue(newFolder.list()!!.isEmpty())
        assertNotNull(keystore.old)
    }

    @Test
    fun aCopyThatDoesNotReadBackIsNotUsed() {
        val entry = legacy()
        // The target says it is this vault, but wraps the keys of its files for another one.
        val other = VaultKeyFile.create(TestVault.file.keyId, keystore.pairs.values.first().public, TestVault.code)
        val session = VaultSession(
            VaultSealingKey(TestVault.file.vaultId, publicKeyOf(other)),
            privateKeyOf(TestVault.session),
        )

        assertFalse(migration().run(session, { true }) { _, _ -> }.finished)

        assertEquals(VaultFormat.Legacy, vault().entries().single().format)
        assertContentEquals("legacy vault file".encodeToByteArray(), read(entry))
        assertTrue(newFolder.list()!!.isEmpty())
    }

    /** Both copies are whole files of this vault or look like it, so only their content tells them apart. */
    @Test
    fun aCopyThatIsDamagedOrDifferentKeepsTheOldFile() {
        val entry = legacy()
        val stored = File(oldFolder, entry.fileName).readBytes()
        val different = ByteArrayOutputStream().also {
            VaultCodec().seal("another content".byteInputStream(), it, TestVault.session.sealingKey, UUID.fromString(entry.fileName))
        }.toByteArray()
        val changes = mapOf<String, (ByteArray) -> ByteArray>(
            "different" to { different },
            "damaged" to { copy -> copy.also { it[it.size - 1]++ } },
        )
        for ((name, change) in changes) {
            var changed = false
            val broken = VaultFileStore(
                object : ContextWrapper(context) {
                    // The store asks where the files are before each use, and the first after the write is to read it back.
                    override fun getFilesDir() = super.getFilesDir().also { root ->
                        val copy = File(root, "vault2/${entry.fileName}")
                        if (!changed && copy.exists()) copy.writeBytes(change(copy.readBytes())).also { changed = true }
                    }
                },
                keystore::oldKey,
            )

            assertFalse(migration(files = broken).run(TestVault.session, { true }) { _, _ -> }.finished, name)

            assertTrue(changed, name)
            assertEquals(VaultFormat.Legacy, vault().entries().single().format, name)
            assertContentEquals(stored, File(oldFolder, entry.fileName).readBytes(), name)
            assertTrue(newFolder.list()!!.isEmpty(), name)
            assertNotNull(keystore.old, name)
        }
    }

    /** The process died before deleting the old file, and the new one was damaged later. */
    @Test
    fun aLeftoverStaysIfItsNewCopyIsDamaged() {
        val entry = legacy()
        val stored = File(oldFolder, entry.fileName).readBytes()
        assertTrue(vault().migrate(TestVault.session, { true }).finished)
        keystore.old = SoftwareVaultKeystore().old
        File(oldFolder, entry.fileName).writeBytes(stored)
        val copy = File(newFolder, entry.fileName)
        val good = copy.readBytes()
        copy.writeBytes(good.copyOf().also { it[it.size - 1]++ })

        vault().migrate(TestVault.session, { true })
        assertContentEquals(stored, File(oldFolder, entry.fileName).readBytes())
        assertNotNull(keystore.old)

        copy.writeBytes(good)
        vault().migrate(TestVault.session, { true })
        assertTrue(oldFolder.list()!!.isEmpty())
        assertNull(keystore.old)
    }

    @Test
    fun aFileThatCannotBeReadNowDoesNotStopTheOthers() {
        val last = addOldRecord(VaultFormat.Legacy, LegacyVaultFixture.hexToByteArray(), importedAt = 1L)
        val unreadable = chunked(byteArrayOf(1, 2, 3), importedAt = 2L)
        val first = chunked(byteArrayOf(4), importedAt = 3L)
        // Opening it fails when its key is asked for, as with a disk error or a busy Keystore.
        var opened = 0
        val failing = VaultFileStore(context, { if (++opened == 2) throw ProviderException("Busy") else keystore.oldKey() })

        val result = migration(files = failing).run(TestVault.session, { true }) { _, _ -> }

        assertFalse(result.finished)
        assertEquals(0, result.kept + result.unreadable)
        val formats = vault().entries().associate { it.fileName to it.format }
        assertEquals(
            mapOf(first.fileName to VaultFormat.Sealed, unreadable.fileName to VaultFormat.Chunked, last.fileName to VaultFormat.Sealed),
            formats,
        )
        assertNotNull(keystore.old)
        assertContentEquals(byteArrayOf(1, 2, 3), read(unreadable))
        assertTrue(vault().migrate(TestVault.session, { true }).finished)
        assertNull(keystore.old)
    }

    /** Without room for one there is none for the next. */
    @Test
    fun aFailureToWriteStopsIt() {
        legacy()
        chunked(byteArrayOf(1))
        check(newFolder.mkdirs() && newFolder.setWritable(false))
        assumeFalse("Running as root", newFolder.canWrite())
        val numbers = mutableListOf<Int>()

        val result = try {
            migration().run(TestVault.session, { true }) { number, _ -> numbers += number }
        } finally {
            newFolder.setWritable(true)
        }

        assertFalse(result.finished)
        assertEquals(listOf(1), numbers)
        assertEquals(2, oldFolder.list()!!.size)
    }

    @Test
    fun anIndexThatCannotBeSavedKeepsBothFiles() {
        val entry = legacy()

        assertFalse(migration(updateIndex = { _, _ -> throw IOException("disk full") }).run(TestVault.session, { true }) { _, _ -> }.finished)

        assertEquals(listOf(entry.fileName), oldFolder.list()!!.toList())
        assertEquals(listOf(entry.fileName), newFolder.list()!!.toList())
        assertNotNull(keystore.old)
    }

    @Test
    fun damagedAndUnlistedFilesStayAndKeepTheOldKey() {
        val good = legacy()
        val damaged = chunked(byteArrayOf(1, 2, 3))
        File(oldFolder, damaged.fileName).run { writeBytes(readBytes().also { it[it.size - 1]++ }) }
        val stored = File(oldFolder, damaged.fileName).readBytes()
        val unlisted = File(oldFolder, UUID.randomUUID().toString()).apply { writeBytes(byteArrayOf(5)) }

        val result = vault().migrate(TestVault.session, { true })

        assertTrue(result.finished)
        assertEquals(1, result.kept)
        assertContentEquals("legacy vault file".encodeToByteArray(), read(good))
        assertContentEquals(stored, File(oldFolder, damaged.fileName).readBytes())
        assertContentEquals(byteArrayOf(5), unlisted.readBytes())
        assertNotNull(keystore.old)
        assertEquals(setOf(good.fileName), newFolder.list()!!.toSet())

        // Even alone, a file that no entry names keeps the key.
        assertTrue(vault().deletePermanent(damaged))
        vault().migrate(TestVault.session, { true })
        assertNotNull(keystore.old)
        assertTrue(unlisted.exists())
    }

    @Test
    fun stopsBetweenFilesWhenTold() {
        legacy()
        chunked(byteArrayOf(1))
        var left = 1

        val result = migration().run(TestVault.session, { left-- > 0 }) { _, _ -> }

        assertFalse(result.finished)
        assertEquals(1, vault().entries().count { it.format == VaultFormat.Sealed })
        assertEquals(1, oldFolder.list()!!.size)
        assertNotNull(keystore.old)
    }

    @Test
    fun anItemDeletedMeanwhileDoesNotComeBack() {
        val entry = legacy()
        val meanwhile = migration(updateIndex = { deleted, _ ->
            assertTrue(vault().deletePermanent(deleted))
            false
        })

        assertTrue(meanwhile.run(TestVault.session, { true }) { _, _ -> }.finished)

        assertTrue(vault().entries().isEmpty())
        assertTrue(oldFolder.list()!!.isEmpty())
        assertTrue(newFolder.list()!!.isEmpty())
    }

    @Test
    fun theOldKeyIsKeptWhileAnyRecordCannotBeRead() {
        sealedRecord()
        File(context.filesDir, "vault_index").apply { mkdirs() }.resolve("junk").writeBytes(byteArrayOf(1, 2, 3))

        assertTrue(migration().run(TestVault.session, { true }) { _, _ -> }.finished)

        // The listing did not read every record, so nothing may assume all entries are sealed.
        assertNotNull(keystore.old)
    }

    private fun publicKeyOf(file: VaultKeyFile): PublicKey {
        val stored = file.encoded()
        val encoded = stored.copyOfRange(28, 28 + ByteBuffer.wrap(stored).getInt(24))
        return KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(encoded))
    }

    private fun privateKeyOf(session: VaultSession): ByteArray {
        val plain = Cipher.getInstance("AES/GCM/NoPadding")
        val key = SecretKeySpec(ByteArray(32), "AES")
        plain.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = session.encryptPrivateKey(plain)
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, plain.iv))
            doFinal(encrypted)
        }
    }

    private fun legacy() = addOldRecord(VaultFormat.Legacy, LegacyVaultFixture.hexToByteArray())

    private fun chunked(clear: ByteArray, importedAt: Long = 7L): VaultEntry {
        val id = UUID.randomUUID()
        val stored = ByteArrayOutputStream().also { VaultCodec().encrypt(clear.inputStream(), it, keystore.old!!, id) }
        return addOldRecord(VaultFormat.Chunked, stored.toByteArray(), id, importedAt)
    }

    private fun addOldRecord(format: VaultFormat, stored: ByteArray, id: UUID = UUID.randomUUID(), importedAt: Long = 7L): VaultEntry {
        val item = MediaItem(id.leastSignificantBits, "content://media/old", "$id.jpg", "image/jpeg", 1L)
        val entry = VaultEntry(item, id.toString(), importedAt, format)
        File(context.filesDir, "vault").apply { mkdirs() }.resolve(entry.fileName).writeBytes(stored)
        // A non-sealed entry stays in the plaintext document until its file is converted.
        assertTrue(index.replace(listOf(entry) + index.load()))
        return entry
    }

    /** A sealed entry with no old-format file, so the old folder is empty. */
    private fun sealedRecord(): VaultEntry {
        val id = UUID.randomUUID()
        val entry = VaultEntry(MediaItem(id.leastSignificantBits, "content://media/old", "$id.jpg", "image/jpeg", 1L), id.toString(), 7L, VaultFormat.Sealed)
        val sealed = ByteArrayOutputStream().also {
            VaultCodec().seal("content".byteInputStream(), it, TestVault.session.sealingKey, id)
        }.toByteArray()
        File(context.filesDir, "vault2").apply { mkdirs() }.resolve(id.toString()).writeBytes(sealed)
        records.write(entry, TestVault.session.sealingKey)
        return entry
    }

    private fun vault() = TestVault.open(context, keystore = keystore)

    private fun read(entry: VaultEntry) = vault().openStream(entry, TestVault.session).use { it.readBytes() }

    private fun migration(
        updateIndex: (VaultEntry, VaultEntry) -> Boolean = ::updateIndex,
        keystore: VaultKeystore = this.keystore,
        files: VaultFileStore = this.files,
        sealingKey: () -> VaultSealingKey = { TestVault.session.sealingKey },
        isListed: (VaultEntry) -> Boolean = { entry ->
            index.load().any { it.fileName == entry.fileName && it.format == entry.format }
        },
    ) = VaultMigration(files, { vault().listing(TestVault.session) }, isListed, updateIndex, keystore, sealingKey)

    /** Writes the record, reads it back, and only then removes the plaintext entry. */
    private fun updateIndex(entry: VaultEntry, sealed: VaultEntry): Boolean {
        records.write(sealed, TestVault.session.sealingKey)
        val reread = records.read(entry.fileName, TestVault.session) ?: throw IOException("Unable to read back the vault index record")
        if (!(reread.item == sealed.item && reread.fileName == sealed.fileName && reread.importedAt == sealed.importedAt && reread.format == sealed.format)) {
            records.delete(entry.fileName)
            throw IOException("The vault index record does not match")
        }
        return index.replace(index.load().filterNot { it.fileName == entry.fileName })
    }
}
