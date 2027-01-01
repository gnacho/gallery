package app.galeria.data

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.SyncFailedException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PrivateVaultTest {
    @Test
    fun importsAndRestoresAnEncryptedMediaItem() {
        val context = RuntimeEnvironment.getApplication()
        val resolver = context.contentResolver
        val source = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "private.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        }))
        resolver.openOutputStream(source)!!.use { it.write(byteArrayOf(3, 1, 4, 1, 5)) }
        val item = MediaItem(1, source.toString(), "private.jpg", "image/jpeg", 1L)
        val vault = TestVault.open(context)

        val entry = vault.importItem(item)
        assertEquals(1, vault.entries().size)
        assertContentEquals(byteArrayOf(3, 1, 4, 1, 5), vault.openStream(entry).use { it.readBytes() })

        val restored = vault.restore(entry)

        assertContentEquals(byteArrayOf(3, 1, 4, 1, 5), resolver.openInputStream(restored)!!.use { it.readBytes() })
        assertEquals(0, vault.entries().size)
    }

    @Test
    fun entriesWithoutASessionReadOnlyThePlaintext() {
        val plain = VaultEntry(MediaItem(1, "content://media/1", "plain.jpg", "image/jpeg", 1L), "plain-name", 5L, VaultFormat.Sealed)
        assertTrue(VaultIndexStore(context).replace(listOf(plain)))
        val recorded = TestVault.open(context).importItem(sourceOf { ByteArrayInputStream(byteArrayOf(1, 2, 3)) })

        assertEquals(listOf("plain-name"), TestVault.open(context).entries(null).map { it.fileName })
        assertEquals(
            setOf("plain-name", recorded.fileName),
            TestVault.open(context).entries(TestVault.session).map { it.fileName }.toSet(),
        )
    }

    @Test
    fun restoresAnItemOfSeveralChunks() {
        val clear = ByteArray(2 * 1024 * 1024 + 77) { (it * 31).toByte() }
        val vault = TestVault.open(context)
        val entry = vault.importItem(sourceOf { ByteArrayInputStream(clear) })

        val restored = vault.restore(entry)

        assertContentEquals(clear, resolver.openInputStream(restored)!!.use { it.readBytes() })
        assertTrue(vaultFiles().isEmpty())
    }

    @Test
    fun importFailsAndDeletesTheFileWhenTheIndexCannotBeSaved() {
        withUnwritableIndex {
            val error = assertFailsWith<IOException> {
                TestVault.open(context).importItem(sourceOf { ByteArrayInputStream(byteArrayOf(1, 2)) })
            }
            assertEquals("Unable to save the vault index", error.message)
        }

        assertTrue(vaultFiles().isEmpty())
        assertTrue(TestVault.open(context).entries().isEmpty())
    }

    @Test
    fun failedImportClosesTheSourceAndLeavesNothing() {
        var closed = false
        val vault = TestVault.open(context)
        val item = sourceOf {
            object : InputStream() {
                override fun read(): Int = throw IOException("source lost")
                override fun close() { closed = true }
            }
        }

        assertEquals("source lost", assertFailsWith<IOException> { vault.importItem(item) }.message)

        assertTrue(closed)
        assertTrue(vaultFiles().isEmpty())
        assertTrue(vault.entries().isEmpty())
    }

    @Test
    fun failedRestoreKeepsTheEntryAndItsFile() {
        FakeMediaProvider.assumeFailingDevices()
        val vault = TestVault.open(context)
        val entry = vault.importItem(sourceOf { ByteArrayInputStream(byteArrayOf(1, 2, 3)) })
        val stored = File(context.filesDir, "vault2/${entry.fileName}").readBytes()
        for ((target, failure) in listOf(
            FakeMediaProvider.FullDisk to IOException::class,
            FakeMediaProvider.Unsyncable to SyncFailedException::class,
        )) {
            val media = FakeMediaProvider.install(target)

            assertEquals(failure, assertFailsWith<IOException> { vault.restore(entry) }::class)

            assertEquals(listOf("open w", "delete"), media.events)
            assertTrue(media.rows.isEmpty())
            assertEquals(listOf(entry.fileName), vault.entries().map { it.fileName })
            assertContentEquals(stored, File(context.filesDir, "vault2/${entry.fileName}").readBytes())
        }
        assertFalse(isOpen(FakeMediaProvider.FullDisk))
    }

    @Test
    fun restoreKeepsTheVaultCopyWhenTheLastSyncFails() {
        FakeMediaProvider.assumeFailingDevices()
        val entry = importThreeBytes()
        val vault = TestVault.open(context)
        val target = File.createTempFile("target", ".jpg")
        FakeMediaProvider.install(target).readTarget = FakeMediaProvider.Unsyncable

        assertFailsWith<SyncFailedException> { vault.restore(entry) }

        assertEquals(listOf(entry.fileName), vault.entries().map { it.fileName })
        assertContentEquals(byteArrayOf(1, 2, 3), vault.openStream(entry).use { it.readBytes() })
        target.delete()
    }

    @Test
    fun restoreKeepsBothCopiesWhenTheRecordCannotBeRemoved() {
        val vault = TestVault.open(context)
        val entry = vault.importItem(sourceOf { ByteArrayInputStream(byteArrayOf(1, 2, 3)) })
        withUnwritableIndex {
            val restored = vault.restore(entry)

            assertContentEquals(byteArrayOf(1, 2, 3), resolver.openInputStream(restored)!!.use { it.readBytes() })
            assertEquals(listOf(entry.fileName), vault.entries().map { it.fileName })
            assertContentEquals(byteArrayOf(1, 2, 3), vault.openStream(entry).use { it.readBytes() })
        }
    }

    @Test
    fun importWritesWhileItReads() {
        val total = 8L * 1024 * 1024
        var read = 0L
        var widestGap = 0L
        val directory = File(context.filesDir, "vault2")
        val item = sourceOf {
            object : InputStream() {
                override fun read(): Int = error("Bulk reads only")
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (read == total) return -1
                    val count = minOf(length.toLong(), total - read).toInt()
                    read += count
                    widestGap = maxOf(widestGap, read - directory.listFiles().orEmpty().sumOf { it.length() })
                    return count
                }
            }
        }

        TestVault.open(context).importItem(item)

        assertEquals(total, read)
        assertTrue(widestGap <= 2L * 1024 * 1024, "Buffered $widestGap bytes")
    }

    @Test
    fun importReadsTheOriginalWhenLocationAccessIsGranted() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_MEDIA_LOCATION)

        assertContentEquals(byteArrayOf(2), importedBytes(plain = { byteArrayOf(1) }, original = { byteArrayOf(2) }))
    }

    @Test
    fun importReadsThePlainUriWithoutLocationAccess() {
        shadowOf(context).denyPermissions(Manifest.permission.ACCESS_MEDIA_LOCATION)

        assertContentEquals(byteArrayOf(1), importedBytes(plain = { byteArrayOf(1) }, original = { byteArrayOf(2) }))
    }

    @Test
    fun importFallsBackToThePlainUriWhenTheOriginalCannotBeOpened() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_MEDIA_LOCATION)
        var attempts = 0

        val bytes = importedBytes(
            plain = { byteArrayOf(1) },
            original = {
                attempts++
                throw UnsupportedOperationException("Not a MediaStore item")
            },
        )

        assertContentEquals(byteArrayOf(1), bytes)
        assertEquals(1, attempts)
    }

    @Test
    fun importFailsWhenTheOriginalOfAMediaStoreItemCannotBeOpened() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_MEDIA_LOCATION)
        val uri = Uri.parse("content://${MediaStore.AUTHORITY}/external/images/media/5")
        var plainOpened = false
        shadowOf(resolver).registerInputStreamSupplier(uri) {
            plainOpened = true
            byteArrayOf(1).inputStream()
        }
        shadowOf(resolver).registerInputStreamSupplier(MediaStore.setRequireOriginal(uri)) {
            throw UnsupportedOperationException("No original")
        }
        val vault = TestVault.open(context)

        val error = assertFailsWith<UnsupportedOperationException> {
            vault.importItem(MediaItem(5, uri.toString(), "gps.jpg", "image/jpeg", 1L))
        }

        assertEquals("No original", error.message)
        assertFalse(plainOpened)
        assertTrue(vaultFiles().isEmpty())
        assertTrue(vault.entries().isEmpty())
    }

    @Test
    fun promotesACompleteTempFileTheIndexRefersTo() {
        val entry = importThreeBytes()
        assertTrue(fileOf(entry).renameTo(tempOf(entry)))

        val reopened = TestVault.open(context)

        assertContentEquals(byteArrayOf(1, 2, 3), reopened.openStream(entry).use { it.readBytes() })
        assertEquals(listOf(entry.fileName), vaultFiles())
    }

    @Test
    fun promotesATempFileNamedOnlyInADamagedIndex() {
        val name = "lost-name"
        val document = """[{"id":1,"uri":"u","name":"a.jpg","mime":"image/jpeg","file":"$name","imported":5}]"""
        val preferences = context.getSharedPreferences("private_vault", Context.MODE_PRIVATE)
        assertTrue(preferences.edit().putString("entries", document.dropLast(2)).commit())
        val file = File(context.filesDir, "vault2/$name")
        val temp = File(context.filesDir, "vault2/$name.tmp")
        temp.parentFile!!.mkdirs()
        temp.writeBytes(byteArrayOf(1))

        val index = VaultIndexStore(context)
        TestVault.open(context, index)
        assertEquals(listOf(name), vaultFiles())

        // Once overwritten, the damaged document still counts.
        assertTrue(index.replace(emptyList()))
        assertTrue(file.renameTo(temp))
        TestVault.open(context, index)
        assertEquals(listOf(name), vaultFiles())
    }

    @Test
    fun deletesATempFileNextToItsFinalFile() {
        val entry = importThreeBytes()
        tempOf(entry).writeBytes(byteArrayOf(9))

        val reopened = TestVault.open(context)

        assertEquals(listOf(entry.fileName), vaultFiles())
        assertContentEquals(byteArrayOf(1, 2, 3), reopened.openStream(entry).use { it.readBytes() })
    }

    @Test
    fun rollbackKeepsTheFileWhenTheRecordCannotBeRemoved() {
        val vault = TestVault.open(context)
        val entry = vault.importItem(sourceOf { ByteArrayInputStream(byteArrayOf(1, 2, 3)) })
        withUnwritableIndex {
            assertEquals(false, vault.deletePermanent(entry))
        }

        assertEquals(listOf(entry.fileName), vault.entries().map { it.fileName })
        assertContentEquals(byteArrayOf(1, 2, 3), vault.openStream(entry).use { it.readBytes() })
    }

    @Test
    fun rollbackKeepsTheFileWhenThePlaintextIndexCannotBeSaved() {
        val failing = FailingCommitContext(context).apply { this.failing = false }
        val entry = VaultEntry(MediaItem(1, "content://media/1", "a.jpg", "image/jpeg", 1L), "plain-name", 5L, VaultFormat.Sealed)
        assertTrue(VaultIndexStore(failing).replace(listOf(entry)))
        File(context.filesDir, "vault2").apply { mkdirs() }.resolve(entry.fileName).writeBytes(byteArrayOf(1, 2, 3))
        failing.failing = true

        assertEquals(false, TestVault.open(context, VaultIndexStore(failing)).deletePermanent(entry))

        assertEquals(listOf(entry.fileName), VaultIndexStore(failing).load().map { it.fileName })
        assertContentEquals(byteArrayOf(1, 2, 3), File(context.filesDir, "vault2/${entry.fileName}").readBytes())
    }

    @Test
    fun deletingAnOrphanKeepsTheFileWhenTheRecordCannotBeRemoved() {
        val fileName = "orphan-name"
        File(context.filesDir, "vault_index").apply { mkdirs() }.resolve(fileName).writeBytes(byteArrayOf(1, 2, 3))
        File(context.filesDir, "vault2").apply { mkdirs() }.resolve(fileName).writeBytes(byteArrayOf(9))
        withUnwritableIndex {
            assertEquals(false, TestVault.open(context).deleteOrphan(fileName))
        }

        assertTrue(File(context.filesDir, "vault2/$fileName").exists())
    }

    @Test
    fun aDamagedRecordOfAListedEntryIsNotAnOrphan() {
        val entry = VaultEntry(MediaItem(1, "content://media/1", "a.jpg", "image/jpeg", 1L), "plain-name", 5L, VaultFormat.Sealed)
        assertTrue(VaultIndexStore(context).replace(listOf(entry)))
        File(context.filesDir, "vault_index").apply { mkdirs() }.resolve(entry.fileName).writeBytes(byteArrayOf(1, 2, 3))

        val listing = TestVault.open(context).listing(TestVault.session)

        assertEquals(listOf(entry.fileName), listing.entries.map { it.fileName })
        assertTrue(listing.orphans.isEmpty())
    }

    @Test
    fun deletingAnOrphanKeepsTheFileOfAListedEntry() {
        val fileName = "orphan-name"
        File(context.filesDir, "vault_index").apply { mkdirs() }.resolve(fileName).writeBytes(byteArrayOf(1, 2, 3))
        val entry = VaultEntry(MediaItem(1, "content://media/1", "a.jpg", "image/jpeg", 1L), fileName, 5L, VaultFormat.Sealed)
        assertTrue(VaultIndexStore(context).replace(listOf(entry)))
        val file = File(context.filesDir, "vault2").apply { mkdirs() }.resolve(fileName).apply { writeBytes(byteArrayOf(9)) }

        assertTrue(TestVault.open(context).deleteOrphan(fileName))

        assertTrue(file.exists())
    }

    private val context = RuntimeEnvironment.getApplication()
    private val resolver = context.contentResolver

    private fun importThreeBytes(): VaultEntry =
        TestVault.open(context)
            .importItem(sourceOf { ByteArrayInputStream(byteArrayOf(1, 2, 3)) })

    private fun importedBytes(plain: () -> ByteArray, original: () -> ByteArray): ByteArray {
        val item = sourceOf { plain().inputStream() }
        shadowOf(resolver).registerInputStreamSupplier(MediaStore.setRequireOriginal(Uri.parse(item.uri))) {
            original().inputStream()
        }
        val vault = TestVault.open(context)
        return vault.openStream(vault.importItem(item)).use { it.readBytes() }
    }

    private fun fileOf(entry: VaultEntry) = File(context.filesDir, "vault2/${entry.fileName}")

    private fun tempOf(entry: VaultEntry) = File(context.filesDir, "vault2/${entry.fileName}.tmp")

    private fun vaultFiles() = File(context.filesDir, "vault2").list().orEmpty().toList()

    /** Runs [block] with the record directory unwritable, as on a full disk, and restores it afterwards. */
    private fun withUnwritableIndex(block: () -> Unit) {
        val index = File(context.filesDir, "vault_index").apply { mkdirs() }
        assertTrue(index.setWritable(false))
        assumeFalse("Running as root", index.canWrite())
        try {
            block()
        } finally {
            index.setWritable(true)
        }
    }

    private fun sourceOf(open: () -> InputStream): MediaItem {
        val uri = Uri.parse("content://incoming/source.jpg")
        shadowOf(resolver).registerInputStreamSupplier(uri, open)
        return MediaItem(1, uri.toString(), "source.jpg", "image/jpeg", 1L)
    }
}
