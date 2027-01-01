package app.galeria.data

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VaultIndexMigrationTest {
    private val context = RuntimeEnvironment.getApplication()
    private val keystore = TestVault.ownKeystore()
    private val index = VaultIndexStore(context)
    private val records = VaultIndexRecords(context)
    private val indexDirectory = File(context.filesDir, "vault_index")
    private val item = MediaItem(1, "content://media/1", "a.jpg", "image/jpeg", 1L)

    @Test
    fun movesPlaintextEntriesIntoRecords() {
        val entry = sealedEntry()

        assertTrue(vault().migrate(TestVault.session, { true }).finished)

        assertTrue(index.load().isEmpty())
        assertEquals(listOf(entry.fileName), vault().entries().map { it.fileName })
        assertTrue(File(indexDirectory, entry.fileName).exists())
    }

    @Test
    fun dedupesAnEntryThatIsInBothPlaces() {
        val entry = sealedEntry()
        // A process died after writing the record but before removing the plaintext entry.
        records.write(entry, TestVault.session.sealingKey)

        assertEquals(listOf(entry.fileName), vault().entries().map { it.fileName })
        assertTrue(vault().migrate(TestVault.session, { true }).finished)

        assertTrue(index.load().isEmpty())
        assertEquals(listOf(entry.fileName), vault().entries().map { it.fileName })
    }

    @Test
    fun movesDamagedDocumentsIntoInvisibleRecords() {
        val document = "[{\"id\":"
        assertTrue(preferences().edit().putStringSet("entries_damaged", setOf(document)).commit())

        assertTrue(vault().migrate(TestVault.session, { true }).finished)

        assertTrue(preferences().getStringSet("entries_damaged", null).isNullOrEmpty())
        // The document survives, but not in the plaintext index, and not as a listed entry or orphan.
        assertTrue(vault().entries().isEmpty())
        assertTrue(vault().orphans().isEmpty())
        assertTrue(indexDirectory.list().orEmpty().isNotEmpty())
    }

    @Test
    fun stopsAndKeepsThePlaintextWhenAWriteFails() {
        val entry = sealedEntry()
        indexDirectory.apply { mkdirs() }.setWritable(false)
        assumeFalse("Running as root", indexDirectory.canWrite())
        try {
            assertFalse(vault().migrate(TestVault.session, { true }).finished)
        } finally {
            indexDirectory.setWritable(true)
        }

        assertEquals(listOf(entry.fileName), index.load().map { it.fileName })
        assertTrue(vault().entries().map { it.fileName }.isNotEmpty())
    }

    @Test
    fun theFileMigrationDoesNotRunWhileTheIndexMigrationCannotFinish() {
        val entry = sealedEntry()
        indexDirectory.apply { mkdirs() }.setWritable(false)
        assumeFalse("Running as root", indexDirectory.canWrite())
        try {
            assertFalse(vault().migrate(TestVault.session, { true }).finished)
        } finally {
            indexDirectory.setWritable(true)
        }

        // The sealed entry could not be written to a record, so it is still plaintext.
        assertEquals(listOf(entry.fileName), index.load().map { it.fileName })
    }

    @Test
    fun aDeletedEntryIsNotResurrected() {
        val entry = sealedEntry()
        records.write(entry, TestVault.session.sealingKey)
        assertTrue(vault().deletePermanent(entry))

        assertTrue(vault().migrate(TestVault.session, { true }).finished)

        assertTrue(vault().entries().isEmpty())
        assertTrue(index.load().isEmpty())
    }

    @Test
    fun aDamagedRecordIsRewrittenFromThePlaintext() {
        val entry = sealedEntry()
        records.write(entry, TestVault.session.sealingKey)
        val file = File(indexDirectory, entry.fileName)
        file.writeBytes(file.readBytes().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() })

        assertTrue(vault().migrate(TestVault.session, { true }).finished)

        assertTrue(index.load().isEmpty())
        assertEquals(listOf(entry.fileName), vault().entries().map { it.fileName })
    }

    @Test
    fun aRecordOfAnEarlierVaultIsRewrittenFromThePlaintext() {
        val entry = sealedEntry()
        val other = VaultSealingKey(UUID.randomUUID(), TestVault.keystore.pairs.getValue(TestVault.file.keyId).public)
        records.write(entry, other)

        assertTrue(vault().migrate(TestVault.session, { true }).finished)

        assertTrue(index.load().isEmpty())
        assertEquals(listOf(entry.fileName), vault().entries().map { it.fileName })
    }

    @Test
    fun stopsBetweenEntriesWhenTold() {
        val first = sealedEntry()
        val second = sealedEntry()
        var left = 1

        assertFalse(vault().migrate(TestVault.session, { left-- > 0 }).finished)
        assertEquals(setOf(first.fileName, second.fileName), vault().entries().map { it.fileName }.toSet())

        assertTrue(vault().migrate(TestVault.session, { true }).finished)
        assertTrue(index.load().isEmpty())
        assertEquals(setOf(first.fileName, second.fileName), vault().entries().map { it.fileName }.toSet())
    }

    @Test
    fun anUnparseableDocumentIsSealedAndNotLeftInTheClear() {
        val document = "[{\"id\":"
        assertTrue(preferences().edit().putString("entries", document).commit())

        assertTrue(vault().migrate(TestVault.session, { true }).finished)

        assertNull(preferences().getString("entries", null))
        assertTrue(preferences().getStringSet("entries_damaged", null).isNullOrEmpty())
        assertTrue(indexDirectory.list().orEmpty().isNotEmpty())
    }

    private fun vault() = TestVault.open(context, keystore = keystore)

    private fun preferences() = context.getSharedPreferences("private_vault", Context.MODE_PRIVATE)

    /** A sealed-format entry in the plaintext index, as 0.1.5 left it before its index was encrypted. */
    private fun sealedEntry(): VaultEntry {
        val entry = VaultEntry(item, UUID.randomUUID().toString(), 7L, VaultFormat.Sealed)
        val sealed = ByteArrayOutputStream().also {
            VaultCodec().seal("content".byteInputStream(), it, TestVault.session.sealingKey, UUID.fromString(entry.fileName))
        }.toByteArray()
        File(context.filesDir, "vault2").apply { mkdirs() }.resolve(entry.fileName).writeBytes(sealed)
        assertTrue(index.replace(listOf(entry) + index.load()))
        return entry
    }
}
