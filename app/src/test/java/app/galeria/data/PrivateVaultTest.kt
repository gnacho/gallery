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
import javax.crypto.spec.SecretKeySpec
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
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
        val key = SecretKeySpec(ByteArray(32) { (31 - it).toByte() }, "AES")
        val vault = PrivateVault(context, VaultFileStore(context, key), VaultIndexStore(context))

        val entry = vault.importItem(item)
        assertEquals(1, vault.entries().size)
        assertContentEquals(byteArrayOf(3, 1, 4, 1, 5), vault.openStream(entry).use { it.readBytes() })

        val restored = vault.restore(entry)

        assertContentEquals(byteArrayOf(3, 1, 4, 1, 5), resolver.openInputStream(restored)!!.use { it.readBytes() })
        assertEquals(0, vault.entries().size)
    }

    @Test
    fun restoresAnItemOfSeveralChunks() {
        val clear = ByteArray(2 * 1024 * 1024 + 77) { (it * 31).toByte() }
        val vault = PrivateVault(context, VaultFileStore(context, key), VaultIndexStore(context))
        val entry = vault.importItem(sourceOf { ByteArrayInputStream(clear) })

        val restored = vault.restore(entry)

        assertContentEquals(clear, resolver.openInputStream(restored)!!.use { it.readBytes() })
        assertTrue(vaultFiles().isEmpty())
    }

    @Test
    fun importFailsAndDeletesTheFileWhenTheIndexCannotBeSaved() {
        val index = VaultIndexStore(FailingCommitContext(context))
        val vault = PrivateVault(context, VaultFileStore(context, key), index)

        val error = assertFailsWith<IOException> {
            vault.importItem(sourceOf { ByteArrayInputStream(byteArrayOf(1, 2)) })
        }
        assertEquals("Unable to save the vault index", error.message)

        assertTrue(vaultFiles().isEmpty())
        assertTrue(vault.entries().isEmpty())
    }

    @Test
    fun failedImportClosesTheSourceAndLeavesNothing() {
        var closed = false
        val vault = PrivateVault(context, VaultFileStore(context, key), VaultIndexStore(context))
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
        val vault = PrivateVault(context, VaultFileStore(context, key), VaultIndexStore(context))
        val entry = vault.importItem(sourceOf { ByteArrayInputStream(byteArrayOf(1, 2, 3)) })
        val stored = File(context.filesDir, "vault/${entry.fileName}").readBytes()
        for ((target, failure) in listOf(
            FakeMediaProvider.FullDisk to IOException::class,
            FakeMediaProvider.Unsyncable to SyncFailedException::class,
        )) {
            val media = FakeMediaProvider.install(target)

            assertEquals(failure, assertFailsWith<IOException> { vault.restore(entry) }::class)

            assertEquals(listOf("open w", "delete"), media.events)
            assertTrue(media.rows.isEmpty())
            assertEquals(listOf(entry.fileName), vault.entries().map { it.fileName })
            assertContentEquals(stored, File(context.filesDir, "vault/${entry.fileName}").readBytes())
        }
        assertFalse(isOpen(FakeMediaProvider.FullDisk))
    }

    @Test
    fun restoreKeepsTheVaultCopyWhenTheLastSyncFails() {
        FakeMediaProvider.assumeFailingDevices()
        val entry = importThreeBytes()
        val vault = PrivateVault(context, VaultFileStore(context, key), VaultIndexStore(context))
        val target = File.createTempFile("target", ".jpg")
        FakeMediaProvider.install(target).readTarget = FakeMediaProvider.Unsyncable

        assertFailsWith<SyncFailedException> { vault.restore(entry) }

        assertEquals(listOf(entry.fileName), vault.entries().map { it.fileName })
        assertContentEquals(byteArrayOf(1, 2, 3), vault.openStream(entry).use { it.readBytes() })
        target.delete()
    }

    @Test
    fun restoreKeepsBothCopiesWhenTheIndexCannotBeSaved() {
        val failing = FailingCommitContext(context).apply { this.failing = false }
        val vault = PrivateVault(context, VaultFileStore(context, key), VaultIndexStore(failing))
        val entry = vault.importItem(sourceOf { ByteArrayInputStream(byteArrayOf(1, 2, 3)) })
        failing.failing = true

        val restored = vault.restore(entry)

        assertContentEquals(byteArrayOf(1, 2, 3), resolver.openInputStream(restored)!!.use { it.readBytes() })
        assertEquals(listOf(entry.fileName), vault.entries().map { it.fileName })
        assertContentEquals(byteArrayOf(1, 2, 3), vault.openStream(entry).use { it.readBytes() })
    }

    @Test
    fun importWritesWhileItReads() {
        val total = 8L * 1024 * 1024
        var read = 0L
        var widestGap = 0L
        val directory = File(context.filesDir, "vault")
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

        PrivateVault(context, VaultFileStore(context, key), VaultIndexStore(context)).importItem(item)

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
        val vault = PrivateVault(context, VaultFileStore(context, key), VaultIndexStore(context))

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

        val reopened = PrivateVault(context, VaultFileStore(context, key), VaultIndexStore(context))

        assertContentEquals(byteArrayOf(1, 2, 3), reopened.openStream(entry).use { it.readBytes() })
        assertEquals(listOf(entry.fileName), vaultFiles())
    }

    @Test
    fun promotesATempFileNamedOnlyInADamagedIndex() {
        val entry = importThreeBytes()
        assertTrue(fileOf(entry).renameTo(tempOf(entry)))
        val preferences = context.getSharedPreferences("private_vault", Context.MODE_PRIVATE)
        val document = requireNotNull(preferences.getString("entries", null))
        assertTrue(preferences.edit().putString("entries", document.dropLast(2)).commit())

        val index = VaultIndexStore(context)
        PrivateVault(context, VaultFileStore(context, key), index)
        assertEquals(listOf(entry.fileName), vaultFiles())

        // Once overwritten, the damaged document still counts.
        assertTrue(index.replace(emptyList()))
        assertTrue(fileOf(entry).renameTo(tempOf(entry)))
        PrivateVault(context, VaultFileStore(context, key), index)
        assertEquals(listOf(entry.fileName), vaultFiles())
    }

    @Test
    fun deletesATempFileNextToItsFinalFile() {
        val entry = importThreeBytes()
        tempOf(entry).writeBytes(byteArrayOf(9))

        val reopened = PrivateVault(context, VaultFileStore(context, key), VaultIndexStore(context))

        assertEquals(listOf(entry.fileName), vaultFiles())
        assertContentEquals(byteArrayOf(1, 2, 3), reopened.openStream(entry).use { it.readBytes() })
    }

    @Test
    fun rollbackKeepsTheFileWhenTheIndexCannotBeSaved() {
        val failing = FailingCommitContext(context).apply { this.failing = false }
        val vault = PrivateVault(context, VaultFileStore(context, key), VaultIndexStore(failing))
        val entry = vault.importItem(sourceOf { ByteArrayInputStream(byteArrayOf(1, 2, 3)) })
        failing.failing = true

        assertEquals(false, vault.deletePermanent(entry))

        assertEquals(listOf(entry.fileName), vault.entries().map { it.fileName })
        assertContentEquals(byteArrayOf(1, 2, 3), vault.openStream(entry).use { it.readBytes() })
    }

    private val context = RuntimeEnvironment.getApplication()
    private val resolver = context.contentResolver
    private val key = SecretKeySpec(ByteArray(32) { (31 - it).toByte() }, "AES")

    private fun importThreeBytes(): VaultEntry =
        PrivateVault(context, VaultFileStore(context, key), VaultIndexStore(context))
            .importItem(sourceOf { ByteArrayInputStream(byteArrayOf(1, 2, 3)) })

    private fun importedBytes(plain: () -> ByteArray, original: () -> ByteArray): ByteArray {
        val item = sourceOf { plain().inputStream() }
        shadowOf(resolver).registerInputStreamSupplier(MediaStore.setRequireOriginal(Uri.parse(item.uri))) {
            original().inputStream()
        }
        val vault = PrivateVault(context, VaultFileStore(context, key), VaultIndexStore(context))
        return vault.openStream(vault.importItem(item)).use { it.readBytes() }
    }

    private fun fileOf(entry: VaultEntry) = File(context.filesDir, "vault/${entry.fileName}")

    private fun tempOf(entry: VaultEntry) = File(context.filesDir, "vault/${entry.fileName}.tmp")

    private fun vaultFiles() = File(context.filesDir, "vault").list().orEmpty().toList()

    private fun sourceOf(open: () -> InputStream): MediaItem {
        val uri = Uri.parse("content://incoming/source.jpg")
        shadowOf(resolver).registerInputStreamSupplier(uri, open)
        return MediaItem(1, uri.toString(), "source.jpg", "image/jpeg", 1L)
    }
}
