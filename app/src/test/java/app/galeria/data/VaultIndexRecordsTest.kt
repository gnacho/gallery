package app.galeria.data

import java.io.File
import java.io.IOException
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VaultIndexRecordsTest {
    private val context = RuntimeEnvironment.getApplication()
    private val directory = File(context.filesDir, "vault_index")
    private val records = VaultIndexRecords(context)

    private val item = MediaItem(
        id = 4,
        uri = "content://media/4",
        displayName = "secreto.mp4",
        mimeType = "video/mp4",
        dateTakenMillis = 1234L,
        width = 1920,
        height = 1080,
        sizeBytes = 9000L,
        bucketId = 7L,
        bucketName = "Camera",
        durationMillis = 5000L,
        isFavorite = true,
    )

    @Test
    fun roundTripsAnEntry() {
        val entry = entry(1L)
        records.write(entry, TestVault.session.sealingKey)

        val listed = records.list(TestVault.session).entries.single()
        assertEquals(entry.item, listed.item)
        assertEquals(entry.fileName, listed.fileName)
        assertEquals(entry.importedAt, listed.importedAt)
        assertEquals(entry.format, listed.format)
    }

    @Test
    fun listsNewestFirst() {
        val older = entry(1L)
        val newer = entry(2L)
        records.write(older, TestVault.session.sealingKey)
        records.write(newer, TestVault.session.sealingKey)

        assertEquals(listOf(newer.fileName, older.fileName), TestVault.open(context).listing(TestVault.session).entries.map { it.fileName })
    }

    @Test
    fun aTamperedRecordIsADamagedOrphan() {
        val entry = entry(1L)
        records.write(entry, TestVault.session.sealingKey)
        val file = File(directory, entry.fileName)
        file.writeBytes(file.readBytes().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() })

        val listing = records.list(TestVault.session)
        assertTrue(listing.entries.isEmpty())
        assertEquals(listOf(VaultOrphan(entry.fileName, earlierVault = false)), listing.orphans)
    }

    @Test
    fun aFileThatIsNotARecordIsADamagedOrphan() {
        File(directory, "junk").apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1, 2, 3)) }

        val listing = records.list(TestVault.session)
        assertTrue(listing.entries.isEmpty())
        assertEquals(listOf(VaultOrphan("junk", earlierVault = false)), listing.orphans)
    }

    @Test
    fun aRecordOfAnotherVaultIsAnEarlierVaultOrphan() {
        val entry = entry(1L)
        val other = VaultSealingKey(UUID.randomUUID(), TestVault.keystore.pairs.getValue(TestVault.file.keyId).public)
        records.write(entry, other)

        val listing = records.list(TestVault.session)
        assertTrue(listing.entries.isEmpty())
        assertEquals(listOf(VaultOrphan(entry.fileName, earlierVault = true)), listing.orphans)
    }

    @Test
    fun anOpaqueRecordIsInvisible() {
        records.writeOpaque("[broken", TestVault.session.sealingKey)

        val listing = records.list(TestVault.session)
        assertTrue(listing.entries.isEmpty())
        assertTrue(listing.orphans.isEmpty())
    }

    @Test
    fun aTransientReadFailureIsNotADeletableOrphan() {
        val entry = entry(1L)
        records.write(entry, TestVault.session.sealingKey)
        val busy = VaultIndexRecords(context, codec = object : VaultCodec() {
            override fun openRecord(bytes: ByteArray, session: VaultSession, fileName: String): ByteArray =
                throw IOException("busy")
        })

        val listing = busy.list(TestVault.session)
        assertTrue(listing.entries.isEmpty())
        assertTrue(listing.orphans.isEmpty())
    }

    @Test
    fun knowsItsNameWithoutASession() {
        val entry = entry(1L)
        assertTrue(!records.byName(entry.fileName))
        records.write(entry, TestVault.session.sealingKey)
        assertTrue(records.byName(entry.fileName))
        records.delete(entry.fileName)
        assertTrue(!records.byName(entry.fileName))
    }

    @Test
    fun deletesTemporaryRecords() {
        val temp = File(directory, "entry.tmp").apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1)) }

        records.recoverTemps()

        assertTrue(!temp.exists())
    }

    @Test
    fun aTemporaryFileIsNotAnOrphan() {
        File(directory, "entry.tmp").apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1)) }

        val listing = records.list(TestVault.session)

        assertTrue(listing.entries.isEmpty())
        assertTrue(listing.orphans.isEmpty())
    }

    @Test
    fun recoverTempsKeepsATempThatIsBeingWritten() {
        val temp = File(directory, "entry.tmp").apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1)) }
        VaultIndexRecords.activeTemps += temp.path
        try {
            records.recoverTemps()

            assertTrue(temp.exists())
        } finally {
            VaultIndexRecords.activeTemps -= temp.path
        }
    }

    @Test
    fun aTruncatedRecordIsADamagedOrphanAtAnyLength() {
        val good = entry(1L)
        val cut = entry(2L)
        records.write(good, TestVault.session.sealingKey)
        records.write(cut, TestVault.session.sealingKey)
        val file = File(directory, cut.fileName)
        val bytes = file.readBytes()

        for (size in listOf(0, 10, 44, 200, 427, 428, 430, 439, 445, bytes.size - 1)) {
            file.writeBytes(bytes.copyOf(size))

            val listing = records.list(TestVault.session)

            assertEquals("$size", listOf(good.fileName), listing.entries.map { it.fileName })
            assertEquals("$size", listOf(cut.fileName), listing.orphans.map { it.fileName })
        }
    }

    @Test
    fun aRecordWithInvalidJsonIsADamagedOrphan() {
        val entry = entry(1L)
        records.write(entry, TestVault.session.sealingKey)
        val damaged = VaultIndexRecords(context, codec = object : VaultCodec() {
            override fun openRecord(bytes: ByteArray, session: VaultSession, fileName: String): ByteArray =
                "[broken".encodeToByteArray()
        })

        val listing = damaged.list(TestVault.session)

        assertTrue(listing.entries.isEmpty())
        assertEquals(listOf(VaultOrphan(entry.fileName, earlierVault = false)), listing.orphans)
    }

    @Test
    fun aFailedSyncOnARewriteKeepsTheRecord() {
        val entry = entry(1L)
        records.write(entry, TestVault.session.sealingKey)
        assertTrue(directory.setReadable(false))
        assumeFalse("Running as root", directory.canRead())
        try {
            assertThrows(IOException::class.java) { records.write(entry, TestVault.session.sealingKey) }
        } finally {
            directory.setReadable(true)
        }

        // The rewrite replaced the record; a failed sync must not have removed the only copy.
        assertEquals(listOf(entry.fileName), records.list(TestVault.session).entries.map { it.fileName })
    }

    @Test
    fun anUncreatableDirectoryIsAnIoErrorNotAStateError() {
        directory.delete()
        directory.writeBytes(byteArrayOf(1)) // vault_index is a file now, so it cannot become a directory.

        val error = assertThrows(IOException::class.java) {
            records.write(entry(1L), TestVault.session.sealingKey)
        }

        assertEquals("Unable to create the vault index directory", error.message)
        directory.delete()
    }

    private fun entry(importedAt: Long) =
        VaultEntry(item, UUID.randomUUID().toString(), importedAt, VaultFormat.Sealed)
}
