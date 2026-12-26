package app.galeria.data

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.file.AccessDeniedException
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class VaultFileStoreTest {
    private val context = RuntimeEnvironment.getApplication()
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
    private val store = VaultFileStore(context, key)
    private val item = MediaItem(9, "content://media/9", "secreto.jpg", "image/jpeg", 1L)
    private val directory = File(context.filesDir, "vault")

    @Test
    fun storesOnlyCipherTextAndReadsTheOriginalBytes() {
        val clear = byteArrayOf(4, 8, 15, 16, 23, 42)

        val entry = store.write(item, clear.inputStream())

        assertEquals(VaultFormat.Chunked, entry.format)
        assertArrayEquals(clear, readAll(entry))
        assertFalse(fileOf(entry).readBytes().toList().windowed(clear.size).any { it == clear.toList() })
        assertTrue(store.delete(entry))
        assertFalse(fileOf(entry).exists())
    }

    @Test
    fun roundTripsEdgeSizes() {
        for ((size, chunks) in listOf(0 to 1, Chunk to 1, Chunk + 1 to 2, 3 * Chunk + 5 to 4)) {
            val clear = bytes(size)
            val entry = store.write(item, clear.inputStream())

            assertArrayEquals("size $size", clear, readAll(entry))
            store.openReader(entry).use { assertEquals(size.toLong(), it.length) }
            assertEquals(28L + size + 28L * chunks, fileOf(entry).length())
        }
    }

    @Test
    fun readsAcrossChunkBoundariesAndStopsAtTheEnd() {
        val clear = bytes(2 * Chunk + 100)
        val entry = store.write(item, clear.inputStream())

        store.openReader(entry).use { reader ->
            for ((position, size) in listOf(0 to 10, Chunk - 5 to 10, 2 * Chunk + 90 to 10, Chunk - 1 to Chunk + 2, 7 to 1)) {
                val buffer = ByteArray(size + 4)
                assertEquals(size, reader.readAt(position.toLong(), buffer, 2, size))
                assertArrayEquals(clear.copyOfRange(position, position + size), buffer.copyOfRange(2, size + 2))
                assertEquals(0, buffer[0].toInt() or buffer[1].toInt() or buffer[size + 2].toInt() or buffer[size + 3].toInt())
            }
            val tail = ByteArray(50)
            assertEquals(10, reader.readAt(clear.size - 10L, tail, 0, 50))
            assertEquals(-1, reader.readAt(clear.size.toLong(), tail, 0, 50))
            assertEquals(-1, reader.readAt(clear.size + 5L * Chunk, tail, 0, 50))
        }
    }

    @Test
    fun randomReadTouchesOnlyTheChunksInvolved() {
        val clear = bytes(3 * Chunk)
        val entry = store.write(item, clear.inputStream())
        alter(entry) { it.flip(chunkStart(0) + 50) }

        store.openReader(entry).use { reader ->
            val buffer = ByteArray(100)
            assertEquals(100, reader.readAt(Chunk + 10L, buffer, 0, 100))
            assertArrayEquals(clear.copyOfRange(Chunk + 10, Chunk + 110), buffer)
        }
    }

    @Test
    fun flippedCipherByteFailsTheRead() {
        val entry = store.write(item, bytes(3 * Chunk).inputStream())
        alter(entry) { it.flip(chunkStart(1) + 12 + 1000) }

        assertThrows(VaultDamagedException::class.java) { readAll(entry) }
    }

    @Test
    fun damagedChunkFailsEveryTimeItIsRead() {
        val clear = bytes(3 * Chunk)
        val entry = store.write(item, clear.inputStream())
        alter(entry) { it.flip(chunkStart(1) + 12 + 1000) }

        store.openReader(entry).use { reader ->
            repeat(2) {
                val untouched = ByteArray(10)
                assertThrows(VaultDamagedException::class.java) { reader.readAt(Chunk + 0L, untouched, 0, 10) }
                assertArrayEquals(ByteArray(10), untouched)
                val good = ByteArray(10)
                assertEquals(10, reader.readAt(0, good, 0, 10))
                assertArrayEquals(clear.copyOf(10), good)
            }
        }
    }

    @Test
    fun truncatedFileFailsToOpen() {
        val entry = store.write(item, bytes(3 * Chunk).inputStream())
        alter(entry) { it.copyOf(chunkStart(2) + 5000) }

        assertThrows(VaultDamagedException::class.java) { store.openReader(entry) }
        assertThrows(VaultDamagedException::class.java) { readAll(entry) }
    }

    @Test
    fun removingTheLastChunkFailsToOpen() {
        val entry = store.write(item, bytes(3 * Chunk).inputStream())
        alter(entry) { it.copyOf(chunkStart(2)) }

        assertThrows(VaultDamagedException::class.java) { store.openReader(entry) }
        assertThrows(VaultDamagedException::class.java) { readAll(entry) }
    }

    @Test
    fun swappedChunksFailTheRead() {
        val entry = store.write(item, bytes(3 * Chunk).inputStream())
        alter(entry) {
            it.copyOf(chunkStart(0)) + it.copyOfRange(chunkStart(1), chunkStart(2)) +
                it.copyOfRange(chunkStart(0), chunkStart(1)) + it.copyOfRange(chunkStart(2), it.size)
        }

        assertThrows(VaultDamagedException::class.java) { readAll(entry) }
    }

    @Test
    fun chunkFromAnotherFileFailsTheRead() {
        val clear = bytes(3 * Chunk)
        val entry = store.write(item, clear.inputStream())
        val donor = fileOf(store.write(item, clear.inputStream())).readBytes()
        alter(entry) { donor.copyInto(it, chunkStart(1), chunkStart(1), chunkStart(2)) }

        assertThrows(VaultDamagedException::class.java) { readAll(entry) }
    }

    @Test
    fun duplicatedChunkFailsToOpen() {
        val entry = store.write(item, bytes(3 * Chunk).inputStream())
        alter(entry) { it.copyOf(chunkStart(2)) + it.copyOfRange(chunkStart(1), it.size) }

        assertUnauthentic { store.openReader(entry) }
    }

    @Test
    fun appendedChunkFailsToOpen() {
        val entry = store.write(item, bytes(2 * Chunk).inputStream())
        val original = fileOf(entry).readBytes()
        for (extra in 0..1) {
            fileOf(entry).writeBytes(original + original.copyOfRange(chunkStart(extra), chunkStart(extra + 1)))

            assertUnauthentic { store.openReader(entry) }
        }
    }

    @Test
    fun chunkPresentedAsALegacyFileFails() {
        val entry = store.write(item, bytes(100).inputStream())
        alter(entry) { it.copyOfRange(chunkStart(0), it.size) }

        assertUnauthentic { store.openReader(VaultEntry(item, entry.fileName, 1L, VaultFormat.Legacy)) }
    }

    @Test
    fun swappedFilesFailToOpen() {
        val first = store.write(item, bytes(10).inputStream())
        val second = store.write(item, bytes(20).inputStream())
        val content = fileOf(first).readBytes()
        fileOf(first).writeBytes(fileOf(second).readBytes())
        fileOf(second).writeBytes(content)

        for (entry in listOf(first, second)) {
            val error = assertThrows(VaultDamagedException::class.java) { store.openReader(entry) }
            assertEquals("Vault file belongs to another entry", error.message)
        }
    }

    @Test
    fun fileRenamedToAnotherIdFailsToOpen() {
        val entry = store.write(item, bytes(10).inputStream())
        val other = VaultEntry(item, UUID.randomUUID().toString(), 1L, VaultFormat.Chunked)
        assertTrue(fileOf(entry).renameTo(fileOf(other)))

        val error = assertThrows(VaultDamagedException::class.java) { store.openReader(other) }
        assertEquals("Vault file belongs to another entry", error.message)
    }

    @Test
    fun firstWriteSyncsTheParentDirectoryUntilItSucceedsOnce() {
        assertTrue(directory.mkdirs())
        val parent = context.filesDir
        assertTrue(parent.setReadable(false))
        assumeFalse("Running as root", parent.canRead())
        try {
            repeat(2) {
                assertThrows(AccessDeniedException::class.java) { store.write(item, bytes(10).inputStream()) }
                assertEquals(emptyList<String>(), directory.list().orEmpty().toList())
            }
            parent.setReadable(true)
            store.write(item, bytes(10).inputStream())
            parent.setReadable(false)
            store.write(item, bytes(10).inputStream())
        } finally {
            parent.setReadable(true)
        }

        assertEquals(2, directory.list().orEmpty().size)
    }

    @Test
    fun rejectsHeadersAndSizesTheFormatCannotExplain() {
        val alterations = listOf<Triple<String, String, (ByteArray) -> ByteArray>>(
            Triple("magic", "Not a chunked vault file") { it.flip(0) },
            Triple("version", "Unsupported vault file version") { it.apply { ByteBuffer.wrap(this).putInt(4, 2) } },
            Triple("huge chunk size", "Unsupported vault chunk size") { it.apply { ByteBuffer.wrap(this).putInt(8, Int.MAX_VALUE) } },
            Triple("file id", "Vault file belongs to another entry") { it.flip(12) },
            Triple("header only", "Vault file is too short") { it.copyOf(28) },
            Triple("no room for a tag", "Vault file is too short") { it.copyOf(28 + 27) },
            Triple("empty file", "Vault file is too short") { ByteArray(0) },
            Triple("empty extra chunk", "Vault file size does not match its format") { it + ByteArray(28) },
            Triple("stray byte", "Vault file size does not match its format") { it + 1 },
        )
        for ((name, message, change) in alterations) {
            val entry = store.write(item, bytes(Chunk).inputStream())
            alter(entry, change)

            val error = assertThrows(name, VaultDamagedException::class.java) { store.openReader(entry) }
            assertEquals(name, message, error.message)
            assertFalse("$name leaves the file open", isOpen(fileOf(entry)))
        }
    }

    @Test
    fun writeFailsWhenTheDirectoryCannotBeSynced() {
        store.write(item, bytes(1).inputStream()).let(store::delete)
        // Without read permission files can still be created and renamed, but the directory cannot be opened to sync it.
        assertTrue(directory.setReadable(false))
        assumeFalse("Running as root", directory.canRead())
        try {
            assertThrows(AccessDeniedException::class.java) { store.write(item, bytes(10).inputStream()) }
        } finally {
            directory.setReadable(true)
        }

        assertEquals(emptyList<String>(), directory.list().orEmpty().toList())
    }

    @Test
    fun closingTwiceIsHarmlessAndReadingAfterCloseFails() {
        val chunked = store.write(item, bytes(10).inputStream())
        for (entry in listOf(chunked, legacy(LegacyVaultFixture))) {
            val reader = store.openReader(entry)
            assertEquals(1, reader.readAt(0, ByteArray(1), 0, 1))
            assertEquals(entry.format == VaultFormat.Chunked, isOpen(fileOf(entry)))

            reader.close()
            reader.close()

            val error = assertThrows(IOException::class.java) { reader.readAt(0, ByteArray(1), 0, 1) }
            assertEquals("Vault reader is closed", error.message)
            assertFalse(isOpen(fileOf(entry)))
        }
        val stream = store.openStream(chunked)
        assertTrue(isOpen(fileOf(chunked)))
        stream.close()
        assertEquals("Vault reader is closed", assertThrows(IOException::class.java) { stream.read() }.message)
        assertFalse(isOpen(fileOf(chunked)))
    }

    @Test
    fun readsAFileWrittenByTheOldCode() {
        val clear = "legacy vault file".encodeToByteArray()
        val entry = legacy(LegacyVaultFixture)

        assertArrayEquals(clear, readAll(entry))
        store.openReader(entry).use { reader ->
            assertEquals(clear.size.toLong(), reader.length)
            val buffer = ByteArray(20)
            assertEquals(10, reader.readAt(7, buffer, 0, 20))
            assertArrayEquals(clear.copyOfRange(7, 17), buffer.copyOf(10))
            assertEquals(-1, reader.readAt(17, buffer, 0, 20))
        }
        assertEquals(0, readAll(legacy(LegacyEmptyVaultFixture)).size)
    }

    @OptIn(ExperimentalStdlibApi::class)
    @Test
    fun readsVersionOneFilesFromTheirFirstRelease() {
        val entry = VaultEntry(item, ChunkedVaultFixtureName, 1L, VaultFormat.Chunked)
        directory.mkdirs()

        fileOf(entry).writeBytes(ChunkedEmptyVaultFixture.hexToByteArray())
        assertEquals(0, readAll(entry).size)
        fileOf(entry).writeBytes(ChunkedVaultFixture.hexToByteArray())
        assertArrayEquals("chunked vault file".encodeToByteArray(), readAll(entry))
    }

    /** Rebuilds the captured file from its documented layout, with nothing from VaultCodec. */
    @OptIn(ExperimentalStdlibApi::class)
    @Test
    fun readsATwoChunkVersionOneFile() {
        val clear = ByteArray(Chunk + 5) { (it * 31).toByte() }
        val header = ChunkedVaultFixture.hexToByteArray().copyOf(28)
        val file = header + TwoChunkVaultFixtureIvs.flatMapIndexed { index, hex ->
            val iv = hex.hexToByteArray()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            cipher.updateAAD(header + ByteArray(7) + index.toByte() + index.toByte())
            (iv + cipher.doFinal(clear.copyOfRange(index * Chunk, minOf(clear.size, (index + 1) * Chunk)))).asList()
        }
        assertEquals(TwoChunkVaultFixtureSha256, MessageDigest.getInstance("SHA-256").digest(file).toHexString())
        val entry = VaultEntry(item, ChunkedVaultFixtureName, 1L, VaultFormat.Chunked)
        directory.mkdirs()
        fileOf(entry).writeBytes(file)

        assertArrayEquals(clear, readAll(entry))
    }

    @Test
    fun entryAndFileFormatMismatchFails() {
        val chunked = store.write(item, bytes(10).inputStream())
        val old = legacy(LegacyVaultFixture)

        assertThrows(VaultDamagedException::class.java) {
            readAll(VaultEntry(item, chunked.fileName, 1L, VaultFormat.Legacy))
        }
        assertThrows(VaultDamagedException::class.java) {
            readAll(VaultEntry(item, old.fileName, 1L, VaultFormat.Chunked))
        }
    }

    @Test
    fun failedWriteLeavesNoFile() {
        val source = object : InputStream() {
            private val good = ByteArrayInputStream(bytes(2 * Chunk + 1))
            override fun read(): Int = good.read()
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val count = good.read(buffer, offset, length)
                if (count < 0) throw IOException("source lost")
                return count
            }
        }

        assertEquals("source lost", assertThrows(IOException::class.java) { store.write(item, source) }.message)

        assertEquals(emptyList<String>(), directory.list().orEmpty().toList())
    }

    @Test
    fun finalNameAppearsOnlyWhenTheFileIsComplete() {
        val seen = mutableListOf<String>()
        val source = object : InputStream() {
            private val good = ByteArrayInputStream(bytes(3 * Chunk))
            override fun read(): Int = good.read()
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                // A second store, as after an activity recreation, must not sweep the write in progress.
                VaultFileStore(context, key).recoverTemps { false }
                seen += directory.list().orEmpty()
                return good.read(buffer, offset, length)
            }
        }

        val entry = store.write(item, source)

        assertTrue(seen.isNotEmpty())
        assertTrue(seen.all { it.endsWith(".tmp") })
        assertEquals(listOf(entry.fileName), directory.list().orEmpty().toList())
    }

    @Test
    fun removesStaleTempFiles() {
        val entry = store.write(item, bytes(10).inputStream())
        File(directory, "dead.tmp").writeBytes(bytes(10))

        store.recoverTemps { it == entry.fileName }

        assertEquals(listOf(entry.fileName), directory.list().orEmpty().toList())
    }

    private fun readAll(entry: VaultEntry): ByteArray = store.openStream(entry).use { it.readBytes() }

    private fun fileOf(entry: VaultEntry) = File(directory, entry.fileName)

    private fun alter(entry: VaultEntry, change: (ByteArray) -> ByteArray) =
        fileOf(entry).writeBytes(change(fileOf(entry).readBytes()))

    private fun ByteArray.flip(index: Int): ByteArray = apply { this[index] = (this[index].toInt() xor 1).toByte() }

    private fun bytes(size: Int): ByteArray = Random(size).nextBytes(size)

    private fun chunkStart(index: Int): Int = 28 + index * (Chunk + 28)

    @OptIn(ExperimentalStdlibApi::class)
    private fun legacy(hex: String): VaultEntry {
        directory.mkdirs()
        val entry = VaultEntry(item, UUID(0, hex.length.toLong()).toString(), 1L, VaultFormat.Legacy)
        fileOf(entry).writeBytes(hex.hexToByteArray())
        return entry
    }

    private fun assertUnauthentic(open: () -> Unit) =
        assertEquals("Vault file failed authentication", assertThrows(VaultDamagedException::class.java) { open() }.message)

    private companion object {
        const val Chunk = 1024 * 1024
    }
}
