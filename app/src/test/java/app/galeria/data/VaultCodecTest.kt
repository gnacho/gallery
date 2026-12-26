package app.galeria.data

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.ProviderException
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultCodecTest {
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")

    @OptIn(ExperimentalStdlibApi::class)
    @Test
    fun decryptsLegacyPayloadAndDetectsTampering() {
        val codec = VaultCodec()
        val stored = LegacyVaultFixture.hexToByteArray()
        val payload = VaultPayload(stored.copyOfRange(0, 12), stored.copyOfRange(12, stored.size))

        assertArrayEquals("legacy vault file".encodeToByteArray(), codec.decrypt(payload, key))
        payload.cipherText[0] = (payload.cipherText[0].toInt() xor 1).toByte()
        assertThrows(AEADBadTagException::class.java) { codec.decrypt(payload, key) }
    }

    @Test
    fun encryptionReadsAtMostTwoChunksAhead() {
        val total = 32L * 1024 * 1024
        var read = 0L
        var written = 0L
        var widestGap = 0L
        val source = object : InputStream() {
            override fun read(): Int = error("Bulk reads only")
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (read == total) return -1
                val count = minOf(length.toLong(), total - read).toInt()
                read += count
                widestGap = maxOf(widestGap, read - written)
                return count
            }
        }
        val target = object : OutputStream() {
            override fun write(value: Int) { written++ }
            override fun write(buffer: ByteArray, offset: Int, length: Int) { written += length }
        }

        VaultCodec().encrypt(source, target, key, UUID(1, 2))

        assertEquals(total, read)
        assertTrue("Buffered $widestGap bytes", widestGap <= 2L * 1024 * 1024)
    }

    @Test
    fun keystoreRuntimeFailuresAreIoErrorsAndNotDamage() {
        val busy = object : SecretKey {
            override fun getAlgorithm() = "AES"
            override fun getFormat() = "RAW"
            override fun getEncoded(): ByteArray = throw ProviderException("Keystore busy")
        }
        val codec = VaultCodec()
        val id = UUID(1, 2)
        val file = File.createTempFile("vault", null)
        file.outputStream().use { codec.encrypt(byteArrayOf(1).inputStream(), it, key, id) }

        val reading = assertThrows(IOException::class.java) { codec.openChunked(file, busy, id) }
        val writing = assertThrows(IOException::class.java) {
            codec.encrypt(byteArrayOf(1).inputStream(), OutputStream.nullOutputStream(), busy, id)
        }

        for (error in listOf(reading, writing)) {
            assertEquals(IOException::class.java, error.javaClass)
            assertEquals("Keystore busy", error.cause?.message)
        }
        file.delete()
    }
}

/**
 * "legacy vault file" as stored by the single-ciphertext VaultFileStore.write that shipped before the
 * chunked format, with the key 00 01 02 .. 1f. Captured from that code, not rebuilt here.
 */
internal const val LegacyVaultFixture =
    "1d8f4c43c8fad536861bc1abd1f89983d5d5d3db1cfd750f07dc86c37ba6ad2d032dcb5d04e1cfba81f2928996"

/** An empty file stored by the same old code and key. */
internal const val LegacyEmptyVaultFixture = "f8a047cda93edee781531eae9c5926b9523a1adb78c17810862f368f"

/** Name, and so file id, of the version 1 fixtures. Same key as the legacy ones. */
internal const val ChunkedVaultFixtureName = "00112233-4455-6677-8899-aabbccddeeff"

/** An empty file, captured from the first code that wrote version 1. */
internal const val ChunkedEmptyVaultFixture =
    "47564c54000000010010000000112233445566778899aabbccddeeff" +
        "5e2f6f3f0100e20a5e64ce3cc9a114a23638f85542e0a506867483cf"

/** "chunked vault file", captured from the same code. */
internal const val ChunkedVaultFixture =
    "47564c54000000010010000000112233445566778899aabbccddeeff" +
        "1f9a0db98181b8a1da0477b552961d1877ea082b614623b3ccfd2b07d6ea38175ac1c34eca5620498171560c7d06"

/** IVs and SHA-256 of a two-chunk file captured from the same code: byte i of its content is i * 31, 1 MiB + 5 bytes. */
internal val TwoChunkVaultFixtureIvs = listOf("ae0f35b31b3900b22997f1d9", "54630e6fc7e3ba944285818a")
internal const val TwoChunkVaultFixtureSha256 = "6fbeeccffa298fcf6a069c0528cc1482ed3bb8aedd6bdb626f9d88783fd0677e"
